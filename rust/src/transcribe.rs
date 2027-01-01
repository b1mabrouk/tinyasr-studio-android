use crate::models::{detect_language, ensure_model_for_lang, ensure_vad};
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ExportMode {
    Original,
    Translated,
    Bilingual,
}

impl ExportMode {
    pub fn from_str_lossy(s: &str) -> Self {
        match s.trim().to_ascii_lowercase().as_str() {
            "translated" | "tr" | "target" => Self::Translated,
            "bilingual" | "both" | "dual" => Self::Bilingual,
            _ => Self::Original,
        }
    }
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct WordItem {
    pub word: String,
    pub start: f32,
    pub end: f32,
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct Cue {
    pub id: usize,
    pub start: f32,
    pub end: f32,
    pub text: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub translation: Option<String>,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct TranscribeStats {
    pub title: String,
    pub source_path: Option<String>,
    pub media_path: Option<String>,
    pub audio_duration_s: f64,
    pub load_time_s: f64,
    pub decode_time_s: f64,
    pub realtime_factor: f64,
    pub detected_lang: String,
    pub detected_prob: Option<f32>,
    pub cues_count: usize,
    pub words_count: usize,
    pub threads: usize,
    pub beam: usize,
    pub smart_merge: bool,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct TranscribeOutput {
    pub stats: TranscribeStats,
    pub cues: Vec<Cue>,
    #[serde(default)]
    pub words: Vec<WordItem>,
}

fn ends_sentence(word: &str) -> bool {
    let trimmed = word.trim_end_matches(['"', '\'', ')', ']', '»', '”']);
    trimmed.ends_with(['.', '?', '!', '…', '؟', '。', '？', '！'])
}

fn merge_piece_words(piece: Vec<tinyasr::Word>) -> Vec<WordItem> {
    let mut words: Vec<WordItem> = Vec::new();
    for w in piece {
        let t = w.text.as_str();
        if t.trim().is_empty() {
            continue;
        }
        if w.join {
            if let Some(prev) = words.last_mut() {
                prev.word.push_str(t);
                prev.end = prev.end.max(w.end);
                continue;
            }
        }
        words.push(WordItem {
            word: t.trim().to_string(),
            start: w.start,
            end: w.end,
        });
    }
    words
}

pub fn segment_words_into_cues(words: &[WordItem], start_id: usize) -> Vec<Cue> {
    const MAX_CHARS: usize = 48;
    const MAX_WORDS: usize = 8;
    const MAX_DUR: f32 = 4.0;
    const PAUSE_THRESH: f32 = 0.28;

    let mut cues: Vec<Cue> = Vec::new();
    let mut cur: Vec<&WordItem> = Vec::new();
    let mut next_id = start_id;

    let flush = |cur: &mut Vec<&WordItem>, cues: &mut Vec<Cue>, next_id: &mut usize| {
        if cur.is_empty() {
            return;
        }
        let text = cur
            .iter()
            .map(|w| w.word.as_str())
            .collect::<Vec<_>>()
            .join(" ");
        if !text.is_empty() {
            let start = cur.first().unwrap().start;
            let end = cur.last().unwrap().end.max(start + 0.3);
            cues.push(Cue {
                id: *next_id,
                start,
                end,
                text,
                translation: None,
            });
            *next_id += 1;
        }
        cur.clear();
    };

    for w in words {
        if !cur.is_empty() {
            let prev_end = cur.last().unwrap().end;
            let gap = w.start - prev_end;
            let cur_len: usize = cur.iter().map(|x| x.word.chars().count() + 1).sum();
            let proj_len = cur_len + w.word.chars().count();
            let proj_dur = w.end - cur.first().unwrap().start;

            if gap >= PAUSE_THRESH
                || proj_len > MAX_CHARS
                || cur.len() >= MAX_WORDS
                || proj_dur > MAX_DUR
            {
                flush(&mut cur, &mut cues, &mut next_id);
            }
        }
        cur.push(w);
        if ends_sentence(&w.word) {
            flush(&mut cur, &mut cues, &mut next_id);
        }
    }
    flush(&mut cur, &mut cues, &mut next_id);
    cues
}

pub fn merge_short_cues(mut cues: Vec<Cue>) -> Vec<Cue> {
    if cues.is_empty() {
        return cues;
    }

    for i in 1..cues.len() {
        if cues[i].start < cues[i - 1].end {
            let new_prev_end = (cues[i].start - 0.01).max(cues[i - 1].start + 0.1);
            cues[i - 1].end = new_prev_end;
            if cues[i].start < cues[i - 1].end {
                cues[i].start = cues[i - 1].end + 0.01;
                if cues[i].end <= cues[i].start {
                    cues[i].end = cues[i].start + 0.2;
                }
            }
        }
    }

    let can_merge = |a: &Cue, b: &Cue| -> bool {
        if a.text.starts_with('-') || b.text.starts_with('-') {
            return false;
        }
        if ends_sentence(&a.text) {
            return false;
        }
        let gap = b.start - a.end;
        if !(0.0..=0.35).contains(&gap) {
            return false;
        }
        let dur_a = a.end - a.start;
        let words_a = a.text.split_whitespace().count();
        if !(dur_a <= 0.65 || words_a <= 2) {
            return false;
        }
        let combined_chars = a.text.chars().count() + 1 + b.text.chars().count();
        let combined_dur = b.end - a.start;
        combined_chars <= 52 && combined_dur <= 4.2
    };

    for _ in 0..2 {
        let mut merged: Vec<Cue> = Vec::with_capacity(cues.len());
        let mut i = 0;
        while i < cues.len() {
            let mut cur = cues[i].clone();
            if i + 1 < cues.len() && can_merge(&cur, &cues[i + 1]) {
                cur.end = cues[i + 1].end;
                cur.text.push(' ');
                cur.text.push_str(&cues[i + 1].text);
                i += 2;
            } else {
                i += 1;
            }
            merged.push(cur);
        }
        cues = merged;
    }

    for (idx, c) in cues.iter_mut().enumerate() {
        c.id = idx + 1;
    }
    cues
}

fn cue_text_for_mode(c: &Cue, mode: ExportMode) -> String {
    let tr = c.translation.as_deref().map(str::trim).unwrap_or("");
    match mode {
        ExportMode::Original => c.text.clone(),
        ExportMode::Translated => {
            if tr.is_empty() {
                c.text.clone()
            } else {
                tr.to_string()
            }
        }
        ExportMode::Bilingual => {
            if tr.is_empty() {
                c.text.clone()
            } else {
                format!("{tr}\n{}", c.text)
            }
        }
    }
}

pub fn format_ts_srt(sec: f32) -> String {
    let ms = (sec.max(0.0) * 1000.0).round() as u64;
    let h = ms / 3_600_000;
    let m = (ms % 3_600_000) / 60_000;
    let s = (ms % 60_000) / 1000;
    let ms_rem = ms % 1000;
    format!("{h:02}:{m:02}:{s:02},{ms_rem:03}")
}

pub fn format_ts_vtt(sec: f32) -> String {
    let ms = (sec.max(0.0) * 1000.0).round() as u64;
    let h = ms / 3_600_000;
    let m = (ms % 3_600_000) / 60_000;
    let s = (ms % 60_000) / 1000;
    let ms_rem = ms % 1000;
    format!("{h:02}:{m:02}:{s:02}.{ms_rem:03}")
}

pub fn format_srt_mode(cues: &[Cue], mode: ExportMode) -> String {
    let mut out = String::with_capacity(cues.len() * 64);
    for (i, c) in cues.iter().enumerate() {
        if i > 0 {
            out.push('\n');
        }
        out.push_str(&format!(
            "{}\n{} --> {}\n{}\n",
            c.id,
            format_ts_srt(c.start),
            format_ts_srt(c.end),
            cue_text_for_mode(c, mode)
        ));
    }
    out
}

pub fn format_vtt_mode(cues: &[Cue], mode: ExportMode) -> String {
    let mut out = String::with_capacity(cues.len() * 64 + 16);
    out.push_str("WEBVTT\n\n");
    for (i, c) in cues.iter().enumerate() {
        if i > 0 {
            out.push('\n');
        }
        out.push_str(&format!(
            "{} --> {}\n{}\n",
            format_ts_vtt(c.start),
            format_ts_vtt(c.end),
            cue_text_for_mode(c, mode)
        ));
    }
    out
}

pub fn format_txt_mode(cues: &[Cue], mode: ExportMode) -> String {
    cues.iter()
        .map(|c| cue_text_for_mode(c, mode))
        .collect::<Vec<_>>()
        .join("\n")
}

pub fn parse_timestamp_secs(token: &str) -> Option<f32> {
    let first = token.split_whitespace().next()?.trim();
    if first.is_empty() {
        return None;
    }
    let norm = first.replace(',', ".");
    let parts: Vec<&str> = norm.split(':').collect();
    match parts.as_slice() {
        [hh, mm, ss] => {
            let h: f32 = hh.parse().ok()?;
            let m: f32 = mm.parse().ok()?;
            let s: f32 = ss.parse().ok()?;
            if m >= 60.0 || s >= 60.0 || h < 0.0 || m < 0.0 || s < 0.0 {
                return None;
            }
            Some(h * 3600.0 + m * 60.0 + s)
        }
        [mm, ss] => {
            let m: f32 = mm.parse().ok()?;
            let s: f32 = ss.parse().ok()?;
            if s >= 60.0 || m < 0.0 || s < 0.0 {
                return None;
            }
            Some(m * 60.0 + s)
        }
        _ => None,
    }
}

fn strip_basic_subtitle_tags(line: &str) -> String {
    let mut out = String::with_capacity(line.len());
    let chars: Vec<char> = line.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '{' {
            if let Some(end_off) = chars[i + 1..].iter().position(|&c| c == '}') {
                let inner: String = chars[i + 1..i + 1 + end_off].iter().collect();
                if inner.starts_with('\\') {
                    i += end_off + 2;
                    continue;
                }
            }
        }
        if ch == '<' {
            if let Some(end_off) = chars[i + 1..].iter().position(|&c| c == '>') {
                let raw_tag: String = chars[i + 1..i + 1 + end_off].iter().collect();
                let tag = raw_tag.trim().trim_start_matches('/').to_ascii_lowercase();
                let name = tag.split_whitespace().next().unwrap_or("");
                let name = name.split('.').next().unwrap_or("");
                if matches!(name, "i" | "b" | "u" | "font" | "c" | "v" | "lang") {
                    i += end_off + 2;
                    continue;
                }
            }
        }
        out.push(ch);
        i += 1;
    }
    out
}

pub fn parse_subtitle_content(raw: &str) -> Result<Vec<Cue>, String> {
    let normalized = raw
        .trim_start_matches('\u{FEFF}')
        .replace("\r\n", "\n")
        .replace('\r', "\n");
    let lines: Vec<&str> = normalized.split('\n').collect();
    let mut cues: Vec<Cue> = Vec::new();
    let mut i = 0usize;

    while i < lines.len() {
        let line = lines[i].trim();
        if line.is_empty() {
            i += 1;
            continue;
        }
        if line.starts_with("WEBVTT")
            || line.starts_with("NOTE")
            || line == "STYLE"
            || line == "REGION"
        {
            i += 1;
            while i < lines.len() && !lines[i].trim().is_empty() {
                i += 1;
            }
            continue;
        }
        if line.chars().all(|c| c.is_ascii_digit())
            && i + 1 < lines.len()
            && lines[i + 1].contains("-->")
        {
            i += 1;
            continue;
        }
        if let Some((left, right)) = line.split_once("-->") {
            let (Some(start), Some(raw_end)) =
                (parse_timestamp_secs(left), parse_timestamp_secs(right))
            else {
                i += 1;
                continue;
            };
            let end = raw_end.max(start + 0.05);
            i += 1;
            let mut text_lines: Vec<String> = Vec::new();
            while i < lines.len() {
                let tline = lines[i].trim();
                if tline.is_empty() || tline.contains("-->") {
                    break;
                }
                if tline.chars().all(|c| c.is_ascii_digit())
                    && i + 1 < lines.len()
                    && lines[i + 1].contains("-->")
                {
                    break;
                }
                let cleaned = strip_basic_subtitle_tags(tline).trim().to_string();
                if !cleaned.is_empty() {
                    text_lines.push(cleaned);
                }
                i += 1;
            }
            let text = text_lines.join("\n");
            if !text.is_empty() {
                cues.push(Cue {
                    id: cues.len() + 1,
                    start,
                    end,
                    text,
                    translation: None,
                });
            }
        } else {
            i += 1;
        }
    }

    if cues.is_empty() {
        return Err("No valid subtitle cues found in file.".to_string());
    }
    Ok(cues)
}

pub fn detect_text_language(cues: &[Cue]) -> String {
    let mut arabic = 0usize;
    let mut persian_hint = 0usize;
    let mut cyrillic = 0usize;
    let mut ukrainian_hint = 0usize;
    let mut greek = 0usize;
    let mut hebrew = 0usize;
    let mut hangul = 0usize;
    let mut kana = 0usize;
    let mut cjk = 0usize;

    let mut sample = String::new();
    for cue in cues.iter().take(60) {
        sample.push_str(&cue.text);
        sample.push(' ');
        for ch in cue.text.chars() {
            match ch {
                '\u{0600}'..='\u{06FF}' | '\u{FB50}'..='\u{FDFF}' | '\u{FE70}'..='\u{FEFF}' => {
                    arabic += 1;
                    if matches!(ch, 'پ' | 'چ' | 'ژ' | 'گ') {
                        persian_hint += 1;
                    }
                }
                '\u{0400}'..='\u{04FF}' => {
                    cyrillic += 1;
                    if matches!(ch, 'ї' | 'Ї' | 'є' | 'Є' | 'ґ' | 'Ґ') {
                        ukrainian_hint += 1;
                    }
                }
                '\u{0370}'..='\u{03FF}' => greek += 1,
                '\u{0590}'..='\u{05FF}' => hebrew += 1,
                '\u{AC00}'..='\u{D7AF}' => hangul += 1,
                '\u{3040}'..='\u{30FF}' => kana += 1,
                '\u{4E00}'..='\u{9FFF}' => cjk += 1,
                _ => {}
            }
        }
    }

    if arabic >= 5 {
        return if persian_hint >= 2 { "fa" } else { "ar" }.to_string();
    }
    if cyrillic >= 5 {
        return if ukrainian_hint >= 2 { "uk" } else { "ru" }.to_string();
    }
    if greek >= 5 {
        return "el".to_string();
    }
    if hebrew >= 5 {
        return "he".to_string();
    }
    if hangul >= 4 {
        return "ko".to_string();
    }
    if kana >= 4 {
        return "ja".to_string();
    }
    if cjk >= 4 {
        return "zh".to_string();
    }

    let mut tr_score = 0usize;
    let mut fr_score = 0usize;
    let mut de_score = 0usize;
    let mut es_score = 0usize;

    for ch in sample.chars() {
        match ch {
            'ğ' | 'Ğ' | 'ş' | 'Ş' | 'ı' | 'İ' => tr_score += 4,
            'ç' | 'Ç' => {
                tr_score += 1;
                fr_score += 1;
            }
            'ö' | 'Ö' | 'ü' | 'Ü' => {
                tr_score += 1;
                de_score += 1;
            }
            'é' | 'É' => {
                fr_score += 1;
                es_score += 1;
            }
            'è' | 'È' | 'ê' | 'Ê' | 'à' | 'À' | 'ù' | 'Ù' | 'œ' | 'Œ' => fr_score += 2,
            'ß' => de_score += 4,
            'ä' | 'Ä' => de_score += 2,
            'ñ' | 'Ñ' | '¿' | '¡' => es_score += 4,
            'á' | 'Á' | 'í' | 'Í' | 'ó' | 'Ó' | 'ú' | 'Ú' => es_score += 1,
            _ => {}
        }
    }

    for word in sample
        .split(|c: char| !c.is_alphabetic())
        .filter(|w| !w.is_empty())
    {
        let lw = word.to_lowercase();
        match lw.as_str() {
            "bir" | "ve" | "bu" | "için" | "değil" | "ama" | "ben" | "sen" | "var" | "yok"
            | "mi" | "mı" | "değilsin" => tr_score += 2,
            "les" | "des" | "est" | "pour" | "pas" | "dans" | "une" => fr_score += 2,
            "der" | "die" | "das" | "und" | "nicht" | "ich" | "ein" => de_score += 2,
            "que" | "los" | "las" | "por" | "para" | "una" | "con" => es_score += 2,
            _ => {}
        }
    }

    let scores = [
        ("tr", tr_score),
        ("fr", fr_score),
        ("de", de_score),
        ("es", es_score),
    ];
    let (best_lang, best_score) = scores
        .into_iter()
        .max_by_key(|&(_, s)| s)
        .unwrap_or(("en", 0));
    if best_score >= 4 {
        best_lang.to_string()
    } else {
        "en".to_string()
    }
}

#[allow(dead_code)]
pub fn load_subtitle_file(path: &Path) -> Result<TranscribeOutput, String> {
    if !path.is_file() {
        return Err(format!("Subtitle file not found: {}", path.display()));
    }
    let bytes = fs::read(path).map_err(|e| format!("Failed to read subtitle file: {e}"))?;
    let raw = String::from_utf8(bytes)
        .unwrap_or_else(|e| String::from_utf8_lossy(e.as_bytes()).into_owned());
    let title = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("subtitle")
        .to_string();
    build_subtitle_output(&raw, title, Some(path.to_string_lossy().to_string()))
}

pub fn build_subtitle_output(
    raw: &str,
    title: String,
    source_path: Option<String>,
) -> Result<TranscribeOutput, String> {
    let cues = parse_subtitle_content(raw)?;
    let words_count: usize = cues.iter().map(|c| c.text.split_whitespace().count()).sum();
    let audio_duration_s = cues.iter().map(|c| c.end).fold(0.0f32, f32::max) as f64;
    let detected_lang = detect_text_language(&cues);

    let stats = TranscribeStats {
        title,
        source_path,
        media_path: None,
        audio_duration_s,
        load_time_s: 0.0,
        decode_time_s: 0.0,
        realtime_factor: 0.0,
        detected_lang,
        detected_prob: None,
        cues_count: cues.len(),
        words_count,
        threads: 0,
        beam: 0,
        smart_merge: false,
    };

    Ok(TranscribeOutput {
        stats,
        cues,
        words: Vec::new(),
    })
}

#[allow(clippy::too_many_arguments)]
pub fn run_transcription_pcm(
    samples: &[f32],
    lang: &str,
    beam: usize,
    threads: usize,
    hotwords: &str,
    smart_merge: bool,
    models_dir: &Path,
    title: String,
    media_path: Option<String>,
    cancel: &AtomicBool,
    mut on_progress: impl FnMut(f32, &str),
) -> Result<TranscribeOutput, String> {
    if samples.is_empty() {
        return Err("No audio samples provided.".to_string());
    }
    fs::create_dir_all(models_dir)
        .map_err(|e| format!("Failed to create models dir: {e}"))?;

    let audio_duration_s = samples.len() as f64 / tinyasr::SAMPLE_RATE as f64;

    // 1. Ensure VAD model
    let vad_path = ensure_vad(models_dir, cancel, &mut |pct, msg| {
        on_progress(5.0 + pct * 0.1, msg);
    })?;

    if cancel.load(Ordering::Relaxed) {
        return Err("Cancelled.".to_string());
    }

    // 2. Resolve language (auto-detect via tinylid if requested)
    let (resolved_lang, detected_prob) = if lang.trim().eq_ignore_ascii_case("auto") {
        let (code, prob) = detect_language(models_dir, &vad_path, samples, cancel, &mut |pct, msg| {
            on_progress(15.0 + pct * 0.1, msg);
        })?;
        on_progress(25.0, &format!("Detected: {code} ({:.0}%)", prob * 100.0));
        (code, Some(prob))
    } else {
        (lang.trim().to_string(), None)
    };

    if cancel.load(Ordering::Relaxed) {
        return Err("Cancelled.".to_string());
    }

    // 3. Ensure language model
    let (asr_path, final_lang) =
        ensure_model_for_lang(models_dir, &resolved_lang, cancel, &mut |pct, msg| {
            on_progress(26.0 + pct * 0.14, msg);
        })?;

    if cancel.load(Ordering::Relaxed) {
        return Err("Cancelled.".to_string());
    }

    // 4. Load models
    on_progress(41.0, &format!("Loading model ({final_lang})..."));
    let threads = threads.max(1);
    let beam = if beam == 1 { 1 } else { tinyasr::DEFAULT_BEAM };

    let t_load = Instant::now();
    let mut models = tinyasr::Models::load_file(&asr_path, &vad_path)
        .map_err(|e| format!("Failed to load models: {e}"))?;
    models.set_threads(threads);
    let load_time_s = t_load.elapsed().as_secs_f64();

    let mut tr = tinyasr::Transcription::new(&models, &final_lang, beam)
        .map_err(|e| format!("Failed to start transcription: {e}"))?;

    let phrases: Vec<&str> = hotwords
        .split([',', '،', '\n'])
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .collect();
    if !phrases.is_empty() {
        tr.set_context_phrases(&phrases, tinyasr::DEFAULT_CONTEXT_SCORE);
    }

    // 5. Stream transcription in 8-second chunks
    on_progress(
        43.0,
        &format!("Transcribing ({final_lang} • {threads} threads • Beam {beam})..."),
    );

    let t_decode = Instant::now();
    let chunk_size = tinyasr::SAMPLE_RATE as usize * 8;
    let total_samples = samples.len();
    let mut processed = 0usize;
    let mut all_words: Vec<WordItem> = Vec::new();
    let mut all_cues: Vec<Cue> = Vec::new();

    for chunk in samples.chunks(chunk_size) {
        if cancel.load(Ordering::Relaxed) {
            return Err("Cancelled.".to_string());
        }
        tr.push(chunk);
        processed += chunk.len();
        while let Some(piece) = tr.next() {
            let words = merge_piece_words(piece);
            if !words.is_empty() {
                let cues = segment_words_into_cues(&words, all_cues.len() + 1);
                all_words.extend(words);
                all_cues.extend(cues);
            }
        }
        let frac = processed as f32 / total_samples.max(1) as f32;
        let elapsed = t_decode.elapsed().as_secs_f64();
        let audio_done = processed as f64 / tinyasr::SAMPLE_RATE as f64;
        let rtf = if elapsed > 0.05 {
            audio_done / elapsed
        } else {
            0.0
        };
        on_progress(
            43.0 + frac * 55.0,
            &format!(
                "Transcribing {:.0}% ({audio_done:.0}s / {audio_duration_s:.0}s) • {rtf:.1}×",
                frac * 100.0
            ),
        );
    }

    tr.finish();
    while let Some(piece) = tr.next() {
        let words = merge_piece_words(piece);
        if !words.is_empty() {
            let cues = segment_words_into_cues(&words, all_cues.len() + 1);
            all_words.extend(words);
            all_cues.extend(cues);
        }
    }

    let decode_time_s = t_decode.elapsed().as_secs_f64();
    let realtime_factor = if decode_time_s > 0.0 {
        audio_duration_s / decode_time_s
    } else {
        0.0
    };

    if smart_merge {
        all_cues = merge_short_cues(all_cues);
    }

    let stats = TranscribeStats {
        title,
        source_path: media_path.clone(),
        media_path,
        audio_duration_s,
        load_time_s,
        decode_time_s,
        realtime_factor,
        detected_lang: final_lang,
        detected_prob,
        cues_count: all_cues.len(),
        words_count: all_words.len(),
        threads,
        beam,
        smart_merge,
    };

    on_progress(100.0, "Done.");

    Ok(TranscribeOutput {
        stats,
        cues: all_cues,
        words: all_words,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_format_timestamps() {
        assert_eq!(format_ts_srt(3661.234), "01:01:01,234");
        assert_eq!(format_ts_vtt(3661.234), "01:01:01.234");
        assert_eq!(format_ts_srt(-1.0), "00:00:00,000");
    }

    #[test]
    fn test_merge_short_cues_and_overlap() {
        let raw = vec![
            Cue { id: 1, start: 1.0, end: 1.3, text: "He".to_string(), translation: None },
            Cue { id: 2, start: 1.32, end: 1.62, text: "must".to_string(), translation: None },
            Cue { id: 3, start: 1.65, end: 2.8, text: "know the truth.".to_string(), translation: None },
            Cue { id: 4, start: 3.0, end: 3.5, text: "Wait.".to_string(), translation: None },
            Cue { id: 5, start: 3.4, end: 4.5, text: "Stop right there!".to_string(), translation: None },
        ];
        let merged = merge_short_cues(raw);
        assert_eq!(merged.len(), 3);
        assert_eq!(merged[0].text, "He must know the truth.");
        assert_eq!(merged[1].text, "Wait.");
        assert!(merged[1].end <= merged[2].start);
    }

    #[test]
    fn test_vtt_and_bilingual_export() {
        let cues = vec![Cue {
            id: 1,
            start: 0.5,
            end: 1.5,
            text: "Hello".to_string(),
            translation: Some("مرحباً".to_string()),
        }];
        let vtt = format_vtt_mode(&cues, ExportMode::Original);
        assert!(vtt.starts_with("WEBVTT\n\n"));
        assert!(vtt.contains("00:00:00.500 --> 00:00:01.500\nHello"));
        let srt_bi = format_srt_mode(&cues, ExportMode::Bilingual);
        assert!(srt_bi.contains("مرحباً\nHello"));
        let srt_tr = format_srt_mode(&cues, ExportMode::Translated);
        assert!(srt_tr.contains("مرحباً"));
        assert!(!srt_tr.contains("Hello"));
    }

    #[test]
    fn test_parse_srt_and_vtt() {
        let srt = "\u{FEFF}1\r\n00:00:01,500 --> 00:00:03,200\r\n<i>İlk satır</i>\r\n{\\an8}İkinci satır\r\n\r\n2\r\n00:00:04,000 --> 00:00:06,100\r\nBitti.\r\n";
        let cues = parse_subtitle_content(srt).expect("valid srt");
        assert_eq!(cues.len(), 2);
        assert_eq!(cues[0].id, 1);
        assert!((cues[0].start - 1.5).abs() < 0.01);
        assert_eq!(cues[0].text, "İlk satır\nİkinci satır");
        assert_eq!(cues[1].text, "Bitti.");

        let vtt = "WEBVTT\n\nNOTE ignore this comment\n\n01:02.500 --> 01:05.000 align:start position:10%\n<v Speaker>Hello world!\n\n01:06.000 --> 01:08.250\nSecond line.\n";
        let vcues = parse_subtitle_content(vtt).expect("valid vtt");
        assert_eq!(vcues.len(), 2);
        assert!((vcues[0].start - 62.5).abs() < 0.01);
        assert_eq!(vcues[0].text, "Hello world!");
        assert_eq!(vcues[1].text, "Second line.");
    }

    #[test]
    fn test_detect_text_language() {
        let mk = |t: &str| {
            vec![Cue {
                id: 1,
                start: 0.0,
                end: 2.0,
                text: t.to_string(),
                translation: None,
            }]
        };
        assert_eq!(
            detect_text_language(&mk("Ölmeden önce canını alayım diye yalvaracaksın, değil mi?")),
            "tr"
        );
        assert_eq!(detect_text_language(&mk("مرحباً بكم في هذا الفيديو الجديد")), "ar");
        assert_eq!(
            detect_text_language(&mk("Bonjour, c'est une très bonne journée pour les tests.")),
            "fr"
        );
        assert_eq!(
            detect_text_language(&mk("Hello everyone, welcome back to the channel.")),
            "en"
        );
    }
}
