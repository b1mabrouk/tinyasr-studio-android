use flate2::read::GzDecoder;
use serde::Serialize;
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};

const BASE_URL: &str = "https://raw.githubusercontent.com/dkaraush/tinyasr/main/models";
const VAD_FILE: &str = "silero_vad.onnx";
const LID_FILE: &str = "tinylid.bin";
const MIN_VALID_BYTES: u64 = 100 * 1024;

pub struct LangSpec {
    pub code: &'static str,
    pub label_en: &'static str,
    pub label_ar: &'static str,
    pub model_file: &'static str,
    pub approx_mb: u32,
}

/// Complete catalog covering all 37 tinyasr INT4 model packs plus automatic language detection.
pub const LANG_SPECS: &[LangSpec] = &[
    LangSpec { code: "auto", label_en: "Auto-detect (tinylid)", label_ar: "كشف تلقائي للغة (tinylid)", model_file: LID_FILE, approx_mb: 4 },
    LangSpec { code: "en", label_en: "English (EN)", label_ar: "الإنجليزية (EN)", model_file: "en-es-it-pt.tzf", approx_mb: 31 },
    LangSpec { code: "ar", label_en: "Arabic (AR)", label_ar: "العربية (AR)", model_file: "ar.tzf", approx_mb: 30 },
    LangSpec { code: "tr", label_en: "Turkish (TR)", label_ar: "التركية (TR)", model_file: "tr-az.tzf", approx_mb: 30 },
    LangSpec { code: "fr", label_en: "French (FR)", label_ar: "الفرنسية (FR)", model_file: "fr-de.tzf", approx_mb: 31 },
    LangSpec { code: "de", label_en: "German (DE)", label_ar: "الألمانية (DE)", model_file: "fr-de.tzf", approx_mb: 31 },
    LangSpec { code: "es", label_en: "Spanish (ES)", label_ar: "الإسبانية (ES)", model_file: "en-es-it-pt.tzf", approx_mb: 31 },
    LangSpec { code: "it", label_en: "Italian (IT)", label_ar: "الإيطالية (IT)", model_file: "en-es-it-pt.tzf", approx_mb: 31 },
    LangSpec { code: "pt", label_en: "Portuguese (PT)", label_ar: "البرتغالية (PT)", model_file: "en-es-it-pt.tzf", approx_mb: 31 },
    LangSpec { code: "ru", label_en: "Russian (RU)", label_ar: "الروسية (RU)", model_file: "en-ru-uk.tzf", approx_mb: 32 },
    LangSpec { code: "uk", label_en: "Ukrainian (UK)", label_ar: "الأوكرانية (UK)", model_file: "en-ru-uk.tzf", approx_mb: 32 },
    LangSpec { code: "zh", label_en: "Chinese (ZH)", label_ar: "الصينية (ZH)", model_file: "zh.tzf", approx_mb: 36 },
    LangSpec { code: "yue", label_en: "Cantonese (YUE)", label_ar: "الكانتونية (YUE)", model_file: "yue.tzf", approx_mb: 38 },
    LangSpec { code: "ja", label_en: "Japanese (JA)", label_ar: "اليابانية (JA)", model_file: "ja.tzf", approx_mb: 37 },
    LangSpec { code: "ko", label_en: "Korean (KO)", label_ar: "الكورية (KO)", model_file: "ko.tzf", approx_mb: 36 },
    LangSpec { code: "fa", label_en: "Persian (FA)", label_ar: "الفارسية (FA)", model_file: "fa.tzf", approx_mb: 34 },
    LangSpec { code: "hi", label_en: "Hindi (HI)", label_ar: "الهندية (HI)", model_file: "hi-mr-ur.tzf", approx_mb: 30 },
    LangSpec { code: "ur", label_en: "Urdu (UR)", label_ar: "الأردية (UR)", model_file: "hi-mr-ur.tzf", approx_mb: 30 },
    LangSpec { code: "mr", label_en: "Marathi (MR)", label_ar: "الماراثية (MR)", model_file: "hi-mr-ur.tzf", approx_mb: 30 },
    LangSpec { code: "id", label_en: "Indonesian (ID)", label_ar: "الإندونيسية (ID)", model_file: "id-ms.tzf", approx_mb: 30 },
    LangSpec { code: "ms", label_en: "Malay (MS)", label_ar: "الملايوية (MS)", model_file: "id-ms.tzf", approx_mb: 30 },
    LangSpec { code: "vi", label_en: "Vietnamese (VI)", label_ar: "الفيتنامية (VI)", model_file: "vi.tzf", approx_mb: 35 },
    LangSpec { code: "th", label_en: "Thai (TH)", label_ar: "التايلاندية (TH)", model_file: "th-lo.tzf", approx_mb: 35 },
    LangSpec { code: "lo", label_en: "Lao (LO)", label_ar: "اللاوية (LO)", model_file: "th-lo.tzf", approx_mb: 35 },
    LangSpec { code: "pl", label_en: "Polish (PL)", label_ar: "البولندية (PL)", model_file: "pl-cs-sk.tzf", approx_mb: 30 },
    LangSpec { code: "cs", label_en: "Czech (CS)", label_ar: "التشيكية (CS)", model_file: "pl-cs-sk.tzf", approx_mb: 30 },
    LangSpec { code: "sk", label_en: "Slovak (SK)", label_ar: "السلوفاكية (SK)", model_file: "pl-cs-sk.tzf", approx_mb: 30 },
    LangSpec { code: "nl", label_en: "Dutch (NL)", label_ar: "الهولندية (NL)", model_file: "nl-sv-no-da-is-af.tzf", approx_mb: 36 },
    LangSpec { code: "sv", label_en: "Swedish (SV)", label_ar: "السويدية (SV)", model_file: "nl-sv-no-da-is-af.tzf", approx_mb: 36 },
    LangSpec { code: "no", label_en: "Norwegian (NO)", label_ar: "النرويجية (NO)", model_file: "nl-sv-no-da-is-af.tzf", approx_mb: 36 },
    LangSpec { code: "da", label_en: "Danish (DA)", label_ar: "الدنماركية (DA)", model_file: "nl-sv-no-da-is-af.tzf", approx_mb: 36 },
    LangSpec { code: "is", label_en: "Icelandic (IS)", label_ar: "الآيسلندية (IS)", model_file: "nl-sv-no-da-is-af.tzf", approx_mb: 36 },
    LangSpec { code: "af", label_en: "Afrikaans (AF)", label_ar: "الأفريقانية (AF)", model_file: "nl-sv-no-da-is-af.tzf", approx_mb: 36 },
    LangSpec { code: "hu", label_en: "Hungarian (HU)", label_ar: "المجرية (HU)", model_file: "hu-fi-et.tzf", approx_mb: 36 },
    LangSpec { code: "fi", label_en: "Finnish (FI)", label_ar: "الفنلندية (FI)", model_file: "hu-fi-et.tzf", approx_mb: 36 },
    LangSpec { code: "et", label_en: "Estonian (ET)", label_ar: "الإستونية (ET)", model_file: "hu-fi-et.tzf", approx_mb: 36 },
    LangSpec { code: "el", label_en: "Greek (EL)", label_ar: "اليونانية (EL)", model_file: "el.tzf", approx_mb: 34 },
    LangSpec { code: "he", label_en: "Hebrew (HE)", label_ar: "العبرية (HE)", model_file: "he.tzf", approx_mb: 36 },
    LangSpec { code: "ro", label_en: "Romanian (RO)", label_ar: "الرومانية (RO)", model_file: "ro-sq.tzf", approx_mb: 35 },
    LangSpec { code: "sq", label_en: "Albanian (SQ)", label_ar: "الألبانية (SQ)", model_file: "ro-sq.tzf", approx_mb: 35 },
    LangSpec { code: "bg", label_en: "Bulgarian (BG)", label_ar: "البلغارية (BG)", model_file: "bg-sr-hr-bs-sl-mk.tzf", approx_mb: 35 },
    LangSpec { code: "sr", label_en: "Serbian (SR)", label_ar: "الصربية (SR)", model_file: "bg-sr-hr-bs-sl-mk.tzf", approx_mb: 35 },
    LangSpec { code: "hr", label_en: "Croatian (HR)", label_ar: "الكرواتية (HR)", model_file: "bg-sr-hr-bs-sl-mk.tzf", approx_mb: 35 },
    LangSpec { code: "bs", label_en: "Bosnian (BS)", label_ar: "البوسنية (BS)", model_file: "bg-sr-hr-bs-sl-mk.tzf", approx_mb: 35 },
    LangSpec { code: "sl", label_en: "Slovenian (SL)", label_ar: "السلوفينية (SL)", model_file: "bg-sr-hr-bs-sl-mk.tzf", approx_mb: 35 },
    LangSpec { code: "mk", label_en: "Macedonian (MK)", label_ar: "المقدونية (MK)", model_file: "bg-sr-hr-bs-sl-mk.tzf", approx_mb: 35 },
    LangSpec { code: "az", label_en: "Azerbaijani (AZ)", label_ar: "الأذربيجانية (AZ)", model_file: "tr-az.tzf", approx_mb: 30 },
    LangSpec { code: "uz", label_en: "Uzbek (UZ)", label_ar: "الأوزبكية (UZ)", model_file: "uz.tzf", approx_mb: 33 },
    LangSpec { code: "kk", label_en: "Kazakh (KK)", label_ar: "الكازاخستانية (KK)", model_file: "kk-ky.tzf", approx_mb: 36 },
    LangSpec { code: "ky", label_en: "Kyrgyz (KY)", label_ar: "القيرغيزية (KY)", model_file: "kk-ky.tzf", approx_mb: 36 },
    LangSpec { code: "tg", label_en: "Tajik (TG)", label_ar: "الطاجيكية (TG)", model_file: "tg.tzf", approx_mb: 35 },
    LangSpec { code: "tk", label_en: "Turkmen (TK)", label_ar: "التركمانية (TK)", model_file: "tk.tzf", approx_mb: 35 },
    LangSpec { code: "tt", label_en: "Tatar (TT)", label_ar: "التترية (TT)", model_file: "tt-ba.tzf", approx_mb: 36 },
    LangSpec { code: "ba", label_en: "Bashkir (BA)", label_ar: "الباشكيرية (BA)", model_file: "tt-ba.tzf", approx_mb: 36 },
    LangSpec { code: "ku-Kurmanji", label_en: "Kurdish Kurmanji", label_ar: "الكردية (كرمانجي)", model_file: "ku.tzf", approx_mb: 35 },
    LangSpec { code: "ku-Sorani", label_en: "Kurdish Sorani", label_ar: "الكردية (سوراني)", model_file: "ku.tzf", approx_mb: 35 },
    LangSpec { code: "bn", label_en: "Bengali (BN)", label_ar: "البنغالية (BN)", model_file: "bn.tzf", approx_mb: 34 },
    LangSpec { code: "ta", label_en: "Tamil (TA)", label_ar: "التاميلية (TA)", model_file: "ta-te-kn-ml.tzf", approx_mb: 37 },
    LangSpec { code: "te", label_en: "Telugu (TE)", label_ar: "التيلوغوية (TE)", model_file: "ta-te-kn-ml.tzf", approx_mb: 37 },
    LangSpec { code: "kn", label_en: "Kannada (KN)", label_ar: "الكانادا (KN)", model_file: "ta-te-kn-ml.tzf", approx_mb: 37 },
    LangSpec { code: "ml", label_en: "Malayalam (ML)", label_ar: "المالايالامية (ML)", model_file: "ta-te-kn-ml.tzf", approx_mb: 37 },
    LangSpec { code: "gu", label_en: "Gujarati (GU)", label_ar: "الغوجاراتية (GU)", model_file: "gu-bn-pa-si-or-as.tzf", approx_mb: 36 },
    LangSpec { code: "pa", label_en: "Punjabi (PA)", label_ar: "البنجابية (PA)", model_file: "gu-bn-pa-si-or-as.tzf", approx_mb: 36 },
    LangSpec { code: "si", label_en: "Sinhala (SI)", label_ar: "السنهالية (SI)", model_file: "gu-bn-pa-si-or-as.tzf", approx_mb: 36 },
    LangSpec { code: "or", label_en: "Odia (OR)", label_ar: "الأوديا (OR)", model_file: "gu-bn-pa-si-or-as.tzf", approx_mb: 36 },
    LangSpec { code: "as", label_en: "Assamese (AS)", label_ar: "الآسامية (AS)", model_file: "gu-bn-pa-si-or-as.tzf", approx_mb: 36 },
    LangSpec { code: "am", label_en: "Amharic (AM)", label_ar: "الأمهرية (AM)", model_file: "am.tzf", approx_mb: 35 },
    LangSpec { code: "my", label_en: "Burmese (MY)", label_ar: "البورمية (MY)", model_file: "my.tzf", approx_mb: 34 },
    LangSpec { code: "km", label_en: "Khmer (KM)", label_ar: "الخميرية (KM)", model_file: "en-km.tzf", approx_mb: 29 },
    LangSpec { code: "ka", label_en: "Georgian (KA)", label_ar: "الجورجية (KA)", model_file: "ka-hy.tzf", approx_mb: 35 },
    LangSpec { code: "hy", label_en: "Armenian (HY)", label_ar: "الأرمنية (HY)", model_file: "ka-hy.tzf", approx_mb: 35 },
    LangSpec { code: "lt", label_en: "Lithuanian (LT)", label_ar: "الليتوانية (LT)", model_file: "lt-lv.tzf", approx_mb: 35 },
    LangSpec { code: "lv", label_en: "Latvian (LV)", label_ar: "اللاتفية (LV)", model_file: "lt-lv.tzf", approx_mb: 35 },
    LangSpec { code: "be", label_en: "Belarusian (BE)", label_ar: "البيلاروسية (BE)", model_file: "be.tzf", approx_mb: 35 },
    LangSpec { code: "mn", label_en: "Mongolian (MN)", label_ar: "المنغولية (MN)", model_file: "mn.tzf", approx_mb: 35 },
];

#[derive(Clone, Debug, Serialize)]
pub struct LangStatus {
    pub code: String,
    pub label_en: String,
    pub label_ar: String,
    pub model_file: String,
    pub approx_mb: u32,
    pub cached: bool,
}

pub fn find_lang_spec(code: &str) -> Option<&'static LangSpec> {
    let norm = code.trim().to_ascii_lowercase().replace('_', "-");
    if let Some(exact) = LANG_SPECS
        .iter()
        .find(|s| s.code.to_ascii_lowercase() == norm)
    {
        return Some(exact);
    }
    if norm == "ku" {
        return LANG_SPECS.iter().find(|s| s.code == "ku-Kurmanji");
    }
    let base = norm.split('-').next().unwrap_or(&norm);
    LANG_SPECS
        .iter()
        .find(|s| s.code.to_ascii_lowercase().split('-').next() == Some(base))
}

pub fn is_cached(models_dir: &Path, filename: &str) -> bool {
    let p = models_dir.join(filename);
    fs::metadata(&p)
        .map(|m| m.is_file() && m.len() >= MIN_VALID_BYTES)
        .unwrap_or(false)
}

pub fn total_cached_bytes(models_dir: &Path) -> u64 {
    fs::read_dir(models_dir)
        .ok()
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|e| e.metadata().ok().filter(|m| m.is_file()).map(|m| m.len()))
        .sum()
}

pub fn language_catalog_status(models_dir: &Path) -> Vec<LangStatus> {
    LANG_SPECS
        .iter()
        .map(|s| LangStatus {
            code: s.code.to_string(),
            label_en: s.label_en.to_string(),
            label_ar: s.label_ar.to_string(),
            model_file: s.model_file.to_string(),
            approx_mb: s.approx_mb,
            cached: is_cached(models_dir, s.model_file),
        })
        .collect()
}

pub fn ensure_vad(
    models_dir: &Path,
    cancel: &AtomicBool,
    on_progress: &mut dyn FnMut(f32, &str),
) -> Result<PathBuf, String> {
    ensure_file(models_dir, VAD_FILE, cancel, on_progress)
}

pub fn ensure_model_for_lang(
    models_dir: &Path,
    lang: &str,
    cancel: &AtomicBool,
    on_progress: &mut dyn FnMut(f32, &str),
) -> Result<(PathBuf, String), String> {
    let spec = find_lang_spec(lang)
        .filter(|s| s.code != "auto")
        .ok_or_else(|| format!("Unsupported language: {lang}"))?;
    let path = ensure_file(models_dir, spec.model_file, cancel, on_progress)?;
    Ok((path, spec.code.to_string()))
}

pub fn ensure_file(
    models_dir: &Path,
    filename: &str,
    cancel: &AtomicBool,
    on_progress: &mut dyn FnMut(f32, &str),
) -> Result<PathBuf, String> {
    fs::create_dir_all(models_dir).map_err(|e| format!("Failed to create models dir: {e}"))?;
    let final_path = models_dir.join(filename);
    if is_cached(models_dir, filename) {
        return Ok(final_path);
    }

    let url = format!("{BASE_URL}/{filename}.gz");
    let gz_tmp = models_dir.join(format!("{filename}.gz.tmp"));
    let raw_tmp = models_dir.join(format!("{filename}.tmp"));

    on_progress(0.0, &format!("Downloading model {filename}..."));

    let resp = ureq::get(&url)
        .set("User-Agent", "TinyASR-Studio/0.1")
        .call()
        .map_err(|e| format!("Failed to download {filename}: {e}"))?;

    let total_bytes: u64 = resp
        .header("Content-Length")
        .and_then(|s| s.parse().ok())
        .unwrap_or(0);

    let mut reader = resp.into_reader();
    let mut out =
        File::create(&gz_tmp).map_err(|e| format!("Failed to create temp download file: {e}"))?;
    let mut buf = vec![0u8; 64 * 1024];
    let mut downloaded: u64 = 0;

    loop {
        if cancel.load(Ordering::Relaxed) {
            drop(out);
            let _ = fs::remove_file(&gz_tmp);
            return Err("Cancelled.".to_string());
        }
        let n = reader
            .read(&mut buf)
            .map_err(|e| format!("Download read error ({filename}): {e}"))?;
        if n == 0 {
            break;
        }
        out.write_all(&buf[..n])
            .map_err(|e| format!("Download write error ({filename}): {e}"))?;
        downloaded += n as u64;
        if total_bytes > 0 {
            let pct = (downloaded as f32 / total_bytes as f32) * 100.0;
            on_progress(
                pct.min(99.0),
                &format!(
                    "Downloading {filename}: {:.1} / {:.1} MB ({pct:.0}%)",
                    downloaded as f64 / (1024.0 * 1024.0),
                    total_bytes as f64 / (1024.0 * 1024.0)
                ),
            );
        } else {
            on_progress(
                50.0,
                &format!(
                    "Downloading {filename}: {:.1} MB",
                    downloaded as f64 / (1024.0 * 1024.0)
                ),
            );
        }
    }
    out.flush()
        .map_err(|e| format!("Failed to flush {filename}: {e}"))?;
    drop(out);

    on_progress(95.0, &format!("Extracting {filename}..."));
    let gz_file =
        File::open(&gz_tmp).map_err(|e| format!("Failed to open downloaded archive: {e}"))?;
    let mut decoder = GzDecoder::new(gz_file);
    let mut raw_file =
        File::create(&raw_tmp).map_err(|e| format!("Failed to create model file: {e}"))?;
    std::io::copy(&mut decoder, &mut raw_file)
        .map_err(|e| format!("Failed to decompress {filename}: {e}"))?;
    raw_file
        .flush()
        .map_err(|e| format!("Failed to save {filename}: {e}"))?;
    drop(raw_file);
    drop(decoder);

    let _ = fs::remove_file(&gz_tmp);
    let _ = fs::remove_file(&final_path);
    fs::rename(&raw_tmp, &final_path).map_err(|e| format!("Failed to finalize {filename}: {e}"))?;

    on_progress(100.0, &format!("Ready: {filename}"));
    Ok(final_path)
}

pub fn detect_language(
    models_dir: &Path,
    vad_path: &Path,
    samples: &[f32],
    cancel: &AtomicBool,
    on_progress: &mut dyn FnMut(f32, &str),
) -> Result<(String, f32), String> {
    let lid_path = ensure_file(models_dir, LID_FILE, cancel, on_progress)?;
    if cancel.load(Ordering::Relaxed) {
        return Err("Cancelled.".to_string());
    }
    on_progress(50.0, "Detecting spoken language (tinylid)...");
    let lid_bytes =
        fs::read(&lid_path).map_err(|e| format!("Failed to read tinylid model: {e}"))?;
    let vad_bytes = fs::read(vad_path).map_err(|e| format!("Failed to read VAD model: {e}"))?;

    let mut lid = tinyasr::lid::Model::from_bytes(&lid_bytes)
        .map_err(|e| format!("Failed to load tinylid: {e}"))?;
    lid.set_vad(&vad_bytes)
        .map_err(|e| format!("Failed to attach VAD to tinylid: {e}"))?;

    let allowed: Vec<&str> = LANG_SPECS
        .iter()
        .filter(|s| s.code != "auto")
        .map(|s| s.code.split('-').next().unwrap_or(s.code))
        .collect();

    let snippet_len = samples.len().min(16_000 * 90);
    match lid.detect(&samples[..snippet_len], &allowed) {
        Some((code, prob)) => {
            let mapped = find_lang_spec(&code)
                .map(|s| s.code.to_string())
                .unwrap_or(code);
            Ok((mapped, prob))
        }
        None => Err(
            "Could not detect clear speech for auto-language detection. Please select a language manually."
                .to_string(),
        ),
    }
}
