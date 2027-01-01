use crate::transcribe::Cue;
use fxtranslate::cache::Cache;
use fxtranslate::fetch::NetworkFetch;
use fxtranslate::loader::load_translation;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::thread;
use std::time::Duration;

pub struct TranslateLang {
    pub code: &'static str,
    pub name_en: &'static str,
    pub label_en: &'static str,
    pub label_ar: &'static str,
}

pub const TRANSLATE_LANGS: &[TranslateLang] = &[
    TranslateLang { code: "ar", name_en: "Arabic", label_en: "Arabic (AR)", label_ar: "العربية (AR)" },
    TranslateLang { code: "en", name_en: "English", label_en: "English (EN)", label_ar: "الإنجليزية (EN)" },
    TranslateLang { code: "tr", name_en: "Turkish", label_en: "Turkish (TR)", label_ar: "التركية (TR)" },
    TranslateLang { code: "fr", name_en: "French", label_en: "French (FR)", label_ar: "الفرنسية (FR)" },
    TranslateLang { code: "de", name_en: "German", label_en: "German (DE)", label_ar: "الألمانية (DE)" },
    TranslateLang { code: "es", name_en: "Spanish", label_en: "Spanish (ES)", label_ar: "الإسبانية (ES)" },
    TranslateLang { code: "it", name_en: "Italian", label_en: "Italian (IT)", label_ar: "الإيطالية (IT)" },
    TranslateLang { code: "pt", name_en: "Portuguese", label_en: "Portuguese (PT)", label_ar: "البرتغالية (PT)" },
    TranslateLang { code: "ru", name_en: "Russian", label_en: "Russian (RU)", label_ar: "الروسية (RU)" },
    TranslateLang { code: "uk", name_en: "Ukrainian", label_en: "Ukrainian (UK)", label_ar: "الأوكرانية (UK)" },
    TranslateLang { code: "fa", name_en: "Persian", label_en: "Persian (FA)", label_ar: "الفارسية (FA)" },
    TranslateLang { code: "id", name_en: "Indonesian", label_en: "Indonesian (ID)", label_ar: "الإندونيسية (ID)" },
    TranslateLang { code: "pl", name_en: "Polish", label_en: "Polish (PL)", label_ar: "البولندية (PL)" },
    TranslateLang { code: "nl", name_en: "Dutch", label_en: "Dutch (NL)", label_ar: "الهولندية (NL)" },
    TranslateLang { code: "cs", name_en: "Czech", label_en: "Czech (CS)", label_ar: "التشيكية (CS)" },
    TranslateLang { code: "sv", name_en: "Swedish", label_en: "Swedish (SV)", label_ar: "السويدية (SV)" },
    TranslateLang { code: "da", name_en: "Danish", label_en: "Danish (DA)", label_ar: "الدنماركية (DA)" },
    TranslateLang { code: "nb", name_en: "Norwegian", label_en: "Norwegian (NB)", label_ar: "النرويجية (NB)" },
    TranslateLang { code: "fi", name_en: "Finnish", label_en: "Finnish (FI)", label_ar: "الفنلندية (FI)" },
    TranslateLang { code: "hu", name_en: "Hungarian", label_en: "Hungarian (HU)", label_ar: "المجرية (HU)" },
    TranslateLang { code: "el", name_en: "Greek", label_en: "Greek (EL)", label_ar: "اليونانية (EL)" },
    TranslateLang { code: "he", name_en: "Hebrew", label_en: "Hebrew (HE)", label_ar: "العبرية (HE)" },
    TranslateLang { code: "vi", name_en: "Vietnamese", label_en: "Vietnamese (VI)", label_ar: "الفيتنامية (VI)" },
    TranslateLang { code: "zh", name_en: "Chinese", label_en: "Chinese (ZH)", label_ar: "الصينية (ZH)" },
    TranslateLang { code: "ja", name_en: "Japanese", label_en: "Japanese (JA)", label_ar: "اليابانية (JA)" },
    TranslateLang { code: "ko", name_en: "Korean", label_en: "Korean (KO)", label_ar: "الكورية (KO)" },
    TranslateLang { code: "bg", name_en: "Bulgarian", label_en: "Bulgarian (BG)", label_ar: "البلغارية (BG)" },
    TranslateLang { code: "hr", name_en: "Croatian", label_en: "Croatian (HR)", label_ar: "الكرواتية (HR)" },
    TranslateLang { code: "ro", name_en: "Romanian", label_en: "Romanian (RO)", label_ar: "الرومانية (RO)" },
    TranslateLang { code: "sk", name_en: "Slovak", label_en: "Slovak (SK)", label_ar: "السلوفاكية (SK)" },
    TranslateLang { code: "sl", name_en: "Slovenian", label_en: "Slovenian (SL)", label_ar: "السلوفينية (SL)" },
    TranslateLang { code: "sr", name_en: "Serbian", label_en: "Serbian (SR)", label_ar: "الصربية (SR)" },
    TranslateLang { code: "et", name_en: "Estonian", label_en: "Estonian (ET)", label_ar: "الإستونية (ET)" },
    TranslateLang { code: "lt", name_en: "Lithuanian", label_en: "Lithuanian (LT)", label_ar: "الليتوانية (LT)" },
    TranslateLang { code: "lv", name_en: "Latvian", label_en: "Latvian (LV)", label_ar: "اللاتفية (LV)" },
    TranslateLang { code: "ca", name_en: "Catalan", label_en: "Catalan (CA)", label_ar: "القطلونية (CA)" },
];

#[derive(Clone, Debug, Serialize)]
pub struct TranslateLangItem {
    pub code: String,
    pub label_en: String,
    pub label_ar: String,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(default)]
pub struct TranslateOptions {
    pub engine: String,
    pub target_lang: String,
    pub ai_provider: String,
    pub ai_base_url: String,
    pub ai_model: String,
    pub ai_api_key: String,
    pub ai_context: String,
}

impl Default for TranslateOptions {
    fn default() -> Self {
        Self {
            engine: "google".to_string(),
            target_lang: "ar".to_string(),
            ai_provider: "gemini".to_string(),
            ai_base_url: "https://generativelanguage.googleapis.com/v1beta/openai".to_string(),
            ai_model: "gemini-2.5-flash".to_string(),
            ai_api_key: String::new(),
            ai_context: String::new(),
        }
    }
}

pub fn translate_catalog() -> Vec<TranslateLangItem> {
    TRANSLATE_LANGS
        .iter()
        .map(|l| TranslateLangItem {
            code: l.code.to_string(),
            label_en: l.label_en.to_string(),
            label_ar: l.label_ar.to_string(),
        })
        .collect()
}

pub fn normalize_fx_code(code: &str) -> String {
    let lower = code.trim().to_ascii_lowercase().replace('_', "-");
    let base = lower.split('-').next().unwrap_or(&lower);
    match base {
        "no" => "nb".to_string(),
        "yue" => "zh".to_string(),
        other => other.to_string(),
    }
}

fn lang_display_name(code: &str) -> String {
    let norm = normalize_fx_code(code);
    TRANSLATE_LANGS
        .iter()
        .find(|l| l.code == norm)
        .map(|l| l.name_en.to_string())
        .unwrap_or_else(|| norm.to_uppercase())
}

fn ends_sentence(text: &str) -> bool {
    let trimmed = text
        .trim()
        .trim_end_matches(['"', '\'', '”', '’', '»', ')', ']', '}']);
    let Some(last) = trimmed.chars().last() else {
        return true;
    };
    matches!(last, '.' | '!' | '?' | '…' | '؟' | '。' | '！' | '？')
}

/// Groups consecutive incomplete subtitle cues into fuller sentences so languages
/// like Turkish (SOV verb-final) are translated with intact clauses.
fn group_cues_into_sentences(cues: &[Cue]) -> Vec<Vec<usize>> {
    let mut groups: Vec<Vec<usize>> = Vec::new();
    let mut cur: Vec<usize> = Vec::new();
    let mut cur_chars: usize = 0;

    for (idx, cue) in cues.iter().enumerate() {
        let len = cue.text.trim().chars().count();
        if let Some(&prev_idx) = cur.last() {
            let prev = &cues[prev_idx];
            let gap = cue.start - prev.end;
            let should_join = !ends_sentence(&prev.text)
                && gap <= 1.1
                && cur.len() < 3
                && cur_chars + len + 1 < 200;
            if !should_join {
                groups.push(std::mem::take(&mut cur));
                cur_chars = 0;
            }
        }
        cur.push(idx);
        cur_chars += len + if cur.len() > 1 { 1 } else { 0 };
    }
    if !cur.is_empty() {
        groups.push(cur);
    }
    groups
}

/// Redistributes a translated multi-cue sentence back across the original cue slots
/// proportionally to source cue character lengths without dropping words.
fn split_translation_proportionally(translated: &str, weights: &[usize]) -> Vec<String> {
    let count = weights.len();
    if count == 0 {
        return Vec::new();
    }
    let clean = translated.trim();
    if count == 1 || clean.is_empty() {
        return vec![clean.to_string(); count];
    }
    let words: Vec<&str> = clean.split_whitespace().collect();
    if words.is_empty() {
        return vec![String::new(); count];
    }
    if words.len() <= count {
        let mut out = vec![String::new(); count];
        for (i, w) in words.into_iter().enumerate() {
            out[i] = w.to_string();
        }
        return out;
    }

    let safe_weights: Vec<usize> = weights.iter().map(|&w| w.max(1)).collect();
    let total_w: usize = safe_weights.iter().sum();
    let total_words = words.len();
    let mut out = Vec::with_capacity(count);
    let mut cursor = 0usize;
    let mut cum_w = 0usize;

    for (i, w) in safe_weights.iter().enumerate() {
        cum_w += *w;
        let remaining_slots = count - 1 - i;
        let target_end = if i == count - 1 {
            total_words
        } else {
            let ideal = ((cum_w as f64 / total_w as f64) * total_words as f64).round() as usize;
            let min_end = cursor + 1;
            let max_end = total_words.saturating_sub(remaining_slots);
            ideal.clamp(min_end, max_end)
        };
        out.push(words[cursor..target_end].join(" "));
        cursor = target_end;
    }
    out
}

fn clean_single_line(text: &str) -> String {
    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn google_request(agent: &ureq::Agent, src: &str, trg: &str, query: &str) -> Result<String, String> {
    let url = format!(
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl={src}&tl={trg}&dt=t"
    );
    let mut last_err = String::new();
    for attempt in 0..2 {
        let resp = agent
            .post(&url)
            .set("User-Agent", "Mozilla/5.0")
            .send_form(&[("q", query)]);
        match resp {
            Ok(r) => {
                let body = r
                    .into_string()
                    .map_err(|e| format!("Failed reading Google Translate response: {e}"))?;
                let val: serde_json::Value = serde_json::from_str(&body)
                    .map_err(|e| format!("Invalid Google Translate JSON: {e}"))?;
                let Some(outer) = val.get(0).and_then(|v| v.as_array()) else {
                    return Err("Unexpected Google Translate payload format.".to_string());
                };
                let mut combined = String::new();
                for seg in outer {
                    if let Some(s) = seg.get(0).and_then(|v| v.as_str()) {
                        combined.push_str(s);
                    }
                }
                return Ok(combined);
            }
            Err(e) => {
                last_err = format!("Google Translate request failed: {e}");
                if attempt == 0 {
                    thread::sleep(Duration::from_millis(1200));
                }
            }
        }
    }
    Err(last_err)
}

fn translate_google(
    cues: &[Cue],
    src: &str,
    trg: &str,
    cancel: &AtomicBool,
    on_progress: &mut impl FnMut(f32, &str, Vec<(usize, String)>),
) -> Result<(Vec<String>, String), String> {
    let route = format!("Google: {src} → {trg}");
    on_progress(5.0, &format!("Starting {route}..."), Vec::new());

    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(30))
        .build();
    let groups = group_cues_into_sentences(cues);
    let group_texts: Vec<String> = groups
        .iter()
        .map(|g| {
            g.iter()
                .map(|&idx| clean_single_line(&cues[idx].text))
                .filter(|s| !s.is_empty())
                .collect::<Vec<_>>()
                .join(" ")
        })
        .collect();

    let mut results = vec![String::new(); cues.len()];
    let total_groups = groups.len();
    let mut g_idx = 0usize;

    while g_idx < total_groups {
        if cancel.load(Ordering::Relaxed) {
            return Err("Translation cancelled.".to_string());
        }

        let start = g_idx;
        let mut chars = 0usize;
        while g_idx < total_groups && (g_idx - start) < 16 {
            let next_len = group_texts[g_idx].chars().count() + 1;
            if g_idx > start && chars + next_len > 1600 {
                break;
            }
            chars += next_len;
            g_idx += 1;
        }
        let end = g_idx;

        let batch_joined = group_texts[start..end].join("\n");
        let translated_batch = if batch_joined.trim().is_empty() {
            vec![String::new(); end - start]
        } else {
            let raw = google_request(&agent, src, trg, &batch_joined)?;
            let lines: Vec<String> = raw.split('\n').map(|s| s.trim().to_string()).collect();
            if lines.len() == (end - start) {
                lines
            } else {
                // Fallback per-group inside this batch so line alignment never shifts.
                let mut individual = Vec::with_capacity(end - start);
                for text in &group_texts[start..end] {
                    if cancel.load(Ordering::Relaxed) {
                        return Err("Translation cancelled.".to_string());
                    }
                    if text.trim().is_empty() {
                        individual.push(String::new());
                    } else {
                        let one = google_request(&agent, src, trg, text)?;
                        individual.push(clean_single_line(&one));
                    }
                }
                individual
            }
        };

        let mut updates = Vec::new();
        for (offset, tr_sentence) in translated_batch.into_iter().enumerate() {
            let grp = &groups[start + offset];
            let weights: Vec<usize> = grp
                .iter()
                .map(|&idx| clean_single_line(&cues[idx].text).chars().count().max(1))
                .collect();
            let pieces = split_translation_proportionally(&tr_sentence, &weights);
            for (&cue_idx, piece) in grp.iter().zip(pieces.into_iter()) {
                results[cue_idx] = piece.clone();
                updates.push((cues[cue_idx].id, piece));
            }
        }

        let done = end;
        let pct = 5.0 + (done as f32 / total_groups.max(1) as f32) * 95.0;
        on_progress(
            pct,
            &format!("Translating ({route}): {done} / {total_groups} sentences"),
            updates,
        );
        if g_idx < total_groups {
            thread::sleep(Duration::from_millis(100));
        }
    }

    Ok((results, route))
}

fn resolve_ai_preset(provider: &str, base_url: &str, model: &str) -> (String, String, bool) {
    let (def_url, def_model, requires_key) = match provider.trim().to_ascii_lowercase().as_str() {
        "gemini" => (
            "https://generativelanguage.googleapis.com/v1beta/openai",
            "gemini-2.5-flash",
            true,
        ),
        "openai" => ("https://api.openai.com/v1", "gpt-4o-mini", true),
        "deepseek" => ("https://api.deepseek.com/v1", "deepseek-chat", true),
        "groq" => (
            "https://api.groq.com/openai/v1",
            "llama-3.3-70b-versatile",
            true,
        ),
        "ollama" => ("http://127.0.0.1:11434/v1", "qwen2.5:7b", false),
        "lmstudio" => ("http://127.0.0.1:1234/v1", "local-model", false),
        _ => ("", "", false),
    };
    let final_url = if base_url.trim().is_empty() {
        def_url.to_string()
    } else {
        base_url.trim().to_string()
    };
    let final_model = if model.trim().is_empty() {
        def_model.to_string()
    } else {
        model.trim().to_string()
    };
    (final_url, final_model, requires_key)
}

fn parse_ai_numbered_lines(content: &str) -> HashMap<usize, String> {
    let mut map = HashMap::new();
    for raw_line in content.lines() {
        let mut line = raw_line.trim();
        if line.is_empty() || line.starts_with("```") {
            continue;
        }
        // Strip leading bold markers like **[12]**
        if let Some(rest) = line.strip_prefix("**") {
            line = rest;
        }
        if let Some(rest) = line.strip_prefix('[') {
            if let Some(end_bracket) = rest.find(']') {
                let id_str = rest[..end_bracket].trim();
                if let Ok(id) = id_str.parse::<usize>() {
                    let mut text = rest[end_bracket + 1..].trim();
                    text = text.strip_prefix("**").unwrap_or(text).trim();
                    text = text.strip_prefix(':').unwrap_or(text).trim();
                    text = text.strip_prefix('-').unwrap_or(text).trim();
                    if !text.is_empty() {
                        map.insert(id, text.to_string());
                        continue;
                    }
                }
            }
        }
        // Handle "12) text", "12. text", or "12: text"
        let digits_len = line.chars().take_while(|c| c.is_ascii_digit()).count();
        if digits_len > 0 {
            let id_str = &line[..digits_len];
            let after = &line[digits_len..];
            if let Some(sep) = after.chars().next() {
                if matches!(sep, ')' | '.' | ':') {
                    if let Ok(id) = id_str.parse::<usize>() {
                        let text = after[sep.len_utf8()..].trim();
                        if !text.is_empty() {
                            map.insert(id, text.to_string());
                        }
                    }
                }
            }
        }
    }
    map
}

fn ai_chat_completion(
    agent: &ureq::Agent,
    endpoint: &str,
    model: &str,
    api_key: &str,
    system_prompt: &str,
    user_prompt: &str,
) -> Result<String, String> {
    let payload = serde_json::json!({
        "model": model,
        "temperature": 0.2,
        "messages": [
            { "role": "system", "content": system_prompt },
            { "role": "user", "content": user_prompt }
        ]
    });
    let body = serde_json::to_string(&payload).map_err(|e| format!("Failed encoding JSON: {e}"))?;

    let mut req = agent
        .post(endpoint)
        .set("Content-Type", "application/json");
    let key = api_key.trim();
    if !key.is_empty() {
        req = req.set("Authorization", &format!("Bearer {key}"));
    }

    let resp = req.send_string(&body).map_err(|err| match err {
        ureq::Error::Status(code, r) => {
            let detail = r.into_string().unwrap_or_default();
            let snippet: String = detail.chars().take(240).collect();
            format!("AI API HTTP {code}: {snippet}")
        }
        ureq::Error::Transport(t) => format!("AI API connection failed: {t}"),
    })?;

    let raw = resp
        .into_string()
        .map_err(|e| format!("Failed reading AI API response: {e}"))?;
    let val: serde_json::Value =
        serde_json::from_str(&raw).map_err(|e| format!("Invalid AI API JSON: {e}"))?;
    val.pointer("/choices/0/message/content")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
        .ok_or_else(|| "AI API response missing choices[0].message.content.".to_string())
}

fn translate_ai(
    cues: &[Cue],
    src: &str,
    trg: &str,
    opts: &TranslateOptions,
    cancel: &AtomicBool,
    on_progress: &mut impl FnMut(f32, &str, Vec<(usize, String)>),
) -> Result<(Vec<String>, String), String> {
    let (base_url, model, requires_key) =
        resolve_ai_preset(&opts.ai_provider, &opts.ai_base_url, &opts.ai_model);
    if base_url.trim().is_empty() {
        return Err("AI Base URL is empty. Select a provider preset or enter a URL.".to_string());
    }
    if model.trim().is_empty() {
        return Err("AI model name is empty.".to_string());
    }
    if requires_key && opts.ai_api_key.trim().is_empty() {
        return Err(format!(
            "API key required for {}. Enter a key in AI Settings, or switch to Ollama / LM Studio / Google.",
            opts.ai_provider
        ));
    }

    let trimmed_base = base_url.trim_end_matches('/');
    let endpoint = if trimmed_base.ends_with("/chat/completions") {
        trimmed_base.to_string()
    } else {
        format!("{trimmed_base}/chat/completions")
    };

    let src_name = lang_display_name(src);
    let trg_name = lang_display_name(trg);
    let mut system_prompt = format!(
        "You are a professional audiovisual subtitle translator from {src_name} to {trg_name}.\n\
         Translate naturally and idiomatically for spoken dialogue. Keep gender, pronouns, tone, \
         and verb tense consistent across consecutive lines (especially when a verb appears in the next line, as in Turkish).\n\
         Strict output format: return ONLY one line per subtitle cue formatted exactly as:\n\
         [ID] translated line\n\
         Keep the exact numeric IDs provided. Do not merge or skip lines. Do not add markdown, explanations, or extra text."
    );
    let ctx = opts.ai_context.trim();
    if !ctx.is_empty() {
        system_prompt.push_str("\n\nContext & Glossary:\n");
        system_prompt.push_str(ctx);
    }

    let route = format!("AI ({model}): {src} → {trg}");
    on_progress(5.0, &format!("Starting {route}..."), Vec::new());

    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(120))
        .build();

    let total = cues.len();
    let batch_size = 30usize;
    let mut results = vec![String::new(); total];

    for (bi, chunk) in cues.chunks(batch_size).enumerate() {
        if cancel.load(Ordering::Relaxed) {
            return Err("Translation cancelled.".to_string());
        }
        let batch_start = bi * batch_size;
        let mut user_prompt = String::new();
        if batch_start > 0 {
            let ctx_start = batch_start.saturating_sub(2);
            user_prompt.push_str("Previous context (do NOT output these):\n");
            for prev in &cues[ctx_start..batch_start] {
                user_prompt.push_str(&format!("[{}] {}\n", prev.id, clean_single_line(&prev.text)));
            }
            user_prompt.push('\n');
        }
        user_prompt.push_str("Translate these subtitle lines:\n");
        for cue in chunk {
            user_prompt.push_str(&format!("[{}] {}\n", cue.id, clean_single_line(&cue.text)));
        }

        let content = ai_chat_completion(
            &agent,
            &endpoint,
            &model,
            &opts.ai_api_key,
            &system_prompt,
            &user_prompt,
        )?;
        let mut parsed = parse_ai_numbered_lines(&content);

        // One targeted retry if the model skipped any cue IDs in this batch.
        let missing: Vec<&Cue> = chunk.iter().filter(|c| !parsed.contains_key(&c.id)).collect();
        if !missing.is_empty() && !cancel.load(Ordering::Relaxed) {
            let mut retry_prompt = String::from("Translate ONLY these missing subtitle lines:\n");
            for cue in &missing {
                retry_prompt.push_str(&format!("[{}] {}\n", cue.id, clean_single_line(&cue.text)));
            }
            if let Ok(retry_content) = ai_chat_completion(
                &agent,
                &endpoint,
                &model,
                &opts.ai_api_key,
                &system_prompt,
                &retry_prompt,
            ) {
                for (id, txt) in parse_ai_numbered_lines(&retry_content) {
                    parsed.entry(id).or_insert(txt);
                }
            }
        }

        let mut updates = Vec::with_capacity(chunk.len());
        for (offset, cue) in chunk.iter().enumerate() {
            let text = parsed
                .remove(&cue.id)
                .unwrap_or_else(|| clean_single_line(&cue.text));
            results[batch_start + offset] = text.clone();
            updates.push((cue.id, text));
        }

        let done = (batch_start + chunk.len()).min(total);
        let pct = 5.0 + (done as f32 / total.max(1) as f32) * 95.0;
        on_progress(
            pct,
            &format!("Translating ({route}): {done} / {total}"),
            updates,
        );
    }

    Ok((results, route))
}

fn translate_offline(
    cues: &[Cue],
    src: &str,
    trg: &str,
    cache_dir: &Path,
    cancel: &AtomicBool,
    on_progress: &mut impl FnMut(f32, &str, Vec<(usize, String)>),
) -> Result<(Vec<String>, String), String> {
    on_progress(
        5.0,
        &format!("Loading offline translation model ({src} → {trg})..."),
        Vec::new(),
    );

    let cache = Cache::with_root(cache_dir.to_path_buf());
    let fetch = NetworkFetch::new();
    let engine = load_translation(&fetch, &cache, src, trg)
        .map_err(|e| format!("Failed to load fxtranslate model ({src} → {trg}): {e}"))?;

    let route = match engine.pivot() {
        Some(p) => format!("Offline: {src} → {p} → {trg}"),
        None => format!("Offline: {src} → {trg}"),
    };

    on_progress(15.0, &format!("Translating ({route})..."), Vec::new());

    let groups = group_cues_into_sentences(cues);
    let total_groups = groups.len();
    let mut results = vec![String::new(); cues.len()];
    let chunk_groups = 6usize;

    for (bi, g_chunk) in groups.chunks(chunk_groups).enumerate() {
        if cancel.load(Ordering::Relaxed) {
            return Err("Translation cancelled.".to_string());
        }
        let mut updates = Vec::new();
        for grp in g_chunk {
            let joined = grp
                .iter()
                .map(|&idx| clean_single_line(&cues[idx].text))
                .filter(|s| !s.is_empty())
                .collect::<Vec<_>>()
                .join(" ");
            let translated = if joined.is_empty() {
                String::new()
            } else {
                engine.translate_long(&joined)
            };
            let weights: Vec<usize> = grp
                .iter()
                .map(|&idx| clean_single_line(&cues[idx].text).chars().count().max(1))
                .collect();
            let pieces = split_translation_proportionally(&translated, &weights);
            for (&cue_idx, piece) in grp.iter().zip(pieces.into_iter()) {
                results[cue_idx] = piece.clone();
                updates.push((cues[cue_idx].id, piece));
            }
        }
        let done = ((bi + 1) * chunk_groups).min(total_groups);
        let pct = 15.0 + (done as f32 / total_groups.max(1) as f32) * 85.0;
        on_progress(
            pct,
            &format!("Translating ({route}): {done} / {total_groups} sentences"),
            updates,
        );
    }

    Ok((results, route))
}

pub fn translate_cues(
    cues: &[Cue],
    src_lang: &str,
    opts: &TranslateOptions,
    cache_dir: &Path,
    cancel: &AtomicBool,
    mut on_progress: impl FnMut(f32, &str, Vec<(usize, String)>),
) -> Result<(Vec<String>, String), String> {
    let src = normalize_fx_code(src_lang);
    let trg = normalize_fx_code(&opts.target_lang);
    if src == trg {
        return Err(format!(
            "Source and target languages are identical ({src})."
        ));
    }
    if cues.is_empty() {
        return Ok((Vec::new(), String::new()));
    }

    match opts.engine.trim().to_ascii_lowercase().as_str() {
        "ai" => translate_ai(cues, &src, &trg, opts, cancel, &mut on_progress),
        "offline" | "fxtranslate" => {
            translate_offline(cues, &src, &trg, cache_dir, cancel, &mut on_progress)
        }
        _ => translate_google(cues, &src, &trg, cancel, &mut on_progress),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mk_cue(id: usize, start: f32, end: f32, text: &str) -> Cue {
        Cue {
            id,
            start,
            end,
            text: text.to_string(),
            translation: None,
        }
    }

    #[test]
    fn test_normalize_fx_code() {
        assert_eq!(normalize_fx_code("TR"), "tr");
        assert_eq!(normalize_fx_code("ar-SA"), "ar");
        assert_eq!(normalize_fx_code("no"), "nb");
        assert_eq!(normalize_fx_code("yue_HK"), "zh");
    }

    #[test]
    fn test_group_cues_into_sentences_turkish_sov() {
        let cues = vec![
            mk_cue(1, 0.0, 1.5, "Ölmeden önce canını alayım diye"),
            mk_cue(2, 1.7, 2.8, "yalvaracaksın."),
            mk_cue(3, 3.0, 4.2, "Beni dinle!"),
            mk_cue(4, 6.0, 7.0, "Geciktik"),
            mk_cue(5, 9.0, 10.0, "ama yetiştik."),
        ];
        let groups = group_cues_into_sentences(&cues);
        assert_eq!(groups, vec![vec![0, 1], vec![2], vec![3], vec![4]]);
    }

    #[test]
    fn test_split_translation_proportionally() {
        let parts = split_translation_proportionally("سوف تتوسل حتى آخذ حياتك قبل موتك", &[30, 12]);
        assert_eq!(parts.len(), 2);
        assert!(!parts[0].is_empty());
        assert!(!parts[1].is_empty());
        assert_eq!(
            format!("{} {}", parts[0], parts[1]),
            "سوف تتوسل حتى آخذ حياتك قبل موتك"
        );
        let single = split_translation_proportionally("مرحبا", &[10]);
        assert_eq!(single, vec!["مرحبا".to_string()]);
    }

    #[test]
    fn test_parse_ai_numbered_lines() {
        let raw = "```\n[1] مرحباً بك\n**[2]** كيف حالك؟\n3) أنا بخير\n4. شكراً لك\n```";
        let map = parse_ai_numbered_lines(raw);
        assert_eq!(map.get(&1).map(String::as_str), Some("مرحباً بك"));
        assert_eq!(map.get(&2).map(String::as_str), Some("كيف حالك؟"));
        assert_eq!(map.get(&3).map(String::as_str), Some("أنا بخير"));
        assert_eq!(map.get(&4).map(String::as_str), Some("شكراً لك"));
    }
}
