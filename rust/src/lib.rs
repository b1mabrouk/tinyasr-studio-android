mod models;
mod transcribe;
mod translate;

use jni::objects::{JClass, JFloatArray, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jstring, JNI_TRUE};
use jni::JNIEnv;
use models::language_catalog_status;
use serde::Serialize;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use transcribe::{
    build_subtitle_output, format_srt_mode, format_txt_mode, format_vtt_mode,
    run_transcription_pcm, Cue, ExportMode,
};
use translate::{translate_catalog, translate_cues, TranslateOptions};

static CANCEL_FLAG: AtomicBool = AtomicBool::new(false);

#[derive(Serialize)]
struct Envelope<T: Serialize> {
    ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    data: Option<T>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error: Option<String>,
}

#[derive(Serialize)]
struct TranslatePayload {
    translations: Vec<String>,
    route: String,
}

fn ok_json<T: Serialize>(data: T) -> String {
    serde_json::to_string(&Envelope {
        ok: true,
        data: Some(data),
        error: None,
    })
    .unwrap_or_else(|e| err_json(&format!("JSON serialization error: {e}")))
}

fn err_json(msg: &str) -> String {
    serde_json::to_string(&Envelope::<()> {
        ok: false,
        data: None,
        error: Some(msg.to_string()),
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"Internal JSON error"}"#.to_string())
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn get_string(env: &mut JNIEnv, js: &JString) -> Result<String, String> {
    if js.is_null() {
        return Ok(String::new());
    }
    env.get_string(js)
        .map(|s| s.into())
        .map_err(|e| format!("Invalid JNI string: {e}"))
}

/// Calls Kotlin callback `onProgress(percent: Float, message: String)` inside a bounded
/// JNI local frame so long transcriptions never overflow the 512-ref local table.
fn emit_progress(env: &mut JNIEnv, cb: &JObject, pct: f32, msg: &str) {
    if cb.is_null() {
        return;
    }
    let _ = env.with_local_frame(16, |env| {
        if let Ok(jmsg) = env.new_string(msg) {
            let _ = env.call_method(
                cb,
                "onProgress",
                "(FLjava/lang/String;)V",
                &[JValue::Float(pct), JValue::Object(&jmsg)],
            );
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
        }
        Ok::<(), jni::errors::Error>(())
    });
}

fn format_subtitle_inner(cues_json: &str, format: &str, variant: &str) -> Result<String, String> {
    let cues: Vec<Cue> =
        serde_json::from_str(cues_json).map_err(|e| format!("Invalid cues JSON: {e}"))?;
    let mode = ExportMode::from_str_lossy(variant);
    let out = match format.trim().to_ascii_lowercase().as_str() {
        "vtt" => format_vtt_mode(&cues, mode),
        "txt" => format_txt_mode(&cues, mode),
        "json" => serde_json::to_string_pretty(&cues).map_err(|e| e.to_string())?,
        _ => format_srt_mode(&cues, mode),
    };
    Ok(out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeCancel(
    _env: JNIEnv,
    _class: JClass,
) {
    CANCEL_FLAG.store(true, Ordering::SeqCst);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeLanguageCatalog(
    mut env: JNIEnv,
    _class: JClass,
    models_dir: JString,
) -> jstring {
    let res = catch_unwind(AssertUnwindSafe(|| {
        let dir = get_string(&mut env, &models_dir)?;
        let catalog = language_catalog_status(Path::new(&dir));
        Ok::<String, String>(ok_json(catalog))
    }));
    let out = match res {
        Ok(Ok(j)) => j,
        Ok(Err(e)) => err_json(&e),
        Err(_) => err_json("Panic in nativeLanguageCatalog"),
    };
    to_jstring(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeTranslateCatalog(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = match catch_unwind(|| ok_json(translate_catalog())) {
        Ok(j) => j,
        Err(_) => err_json("Panic in nativeTranslateCatalog"),
    };
    to_jstring(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeParseSubtitle(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
    title: JString,
) -> jstring {
    let res = catch_unwind(AssertUnwindSafe(|| {
        let raw = get_string(&mut env, &content)?;
        let t = get_string(&mut env, &title)?;
        let parsed = build_subtitle_output(
            &raw,
            if t.trim().is_empty() {
                "subtitle".to_string()
            } else {
                t
            },
            None,
        )?;
        Ok::<String, String>(ok_json(parsed))
    }));
    let out = match res {
        Ok(Ok(j)) => j,
        Ok(Err(e)) => err_json(&e),
        Err(_) => err_json("Panic in nativeParseSubtitle"),
    };
    to_jstring(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeFormatSubtitle(
    mut env: JNIEnv,
    _class: JClass,
    cues_json: JString,
    format: JString,
    variant: JString,
) -> jstring {
    let res = catch_unwind(AssertUnwindSafe(|| {
        let cj = get_string(&mut env, &cues_json)?;
        let fmt = get_string(&mut env, &format)?;
        let var = get_string(&mut env, &variant)?;
        let text = format_subtitle_inner(&cj, &fmt, &var)?;
        Ok::<String, String>(ok_json(text))
    }));
    let out = match res {
        Ok(Ok(j)) => j,
        Ok(Err(e)) => err_json(&e),
        Err(_) => err_json("Panic in nativeFormatSubtitle"),
    };
    to_jstring(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeTranscribePcm(
    mut env: JNIEnv,
    _class: JClass,
    pcm: JFloatArray,
    lang: JString,
    beam: jint,
    threads: jint,
    hotwords: JString,
    smart_merge: jboolean,
    models_dir: JString,
    title: JString,
    media_path: JString,
    callback: JObject,
) -> jstring {
    CANCEL_FLAG.store(false, Ordering::SeqCst);
    let res = catch_unwind(AssertUnwindSafe(|| {
        let len = env
            .get_array_length(&pcm)
            .map_err(|e| format!("Failed reading PCM length: {e}"))? as usize;
        if len == 0 {
            return Err("Audio buffer is empty.".to_string());
        }
        let mut samples = vec![0f32; len];
        env.get_float_array_region(&pcm, 0, &mut samples)
            .map_err(|e| format!("Failed copying PCM buffer: {e}"))?;

        let lang_s = get_string(&mut env, &lang)?;
        let hotwords_s = get_string(&mut env, &hotwords)?;
        let models_dir_s = get_string(&mut env, &models_dir)?;
        let title_s = get_string(&mut env, &title)?;
        let media_path_s = get_string(&mut env, &media_path)?;
        let media_opt = if media_path_s.trim().is_empty() {
            None
        } else {
            Some(media_path_s)
        };

        let output = run_transcription_pcm(
            &samples,
            &lang_s,
            beam.max(1) as usize,
            threads.max(1) as usize,
            &hotwords_s,
            smart_merge == JNI_TRUE,
            Path::new(&models_dir_s),
            if title_s.trim().is_empty() {
                "media".to_string()
            } else {
                title_s
            },
            media_opt,
            &CANCEL_FLAG,
            |pct, msg| {
                emit_progress(&mut env, &callback, pct, msg);
            },
        )?;
        Ok::<String, String>(ok_json(output))
    }));
    let out = match res {
        Ok(Ok(j)) => j,
        Ok(Err(e)) => err_json(&e),
        Err(_) => err_json("Panic in nativeTranscribePcm"),
    };
    to_jstring(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tinyasr_studio_NativeBridge_nativeTranslateCues(
    mut env: JNIEnv,
    _class: JClass,
    cues_json: JString,
    src_lang: JString,
    options_json: JString,
    cache_dir: JString,
    callback: JObject,
) -> jstring {
    CANCEL_FLAG.store(false, Ordering::SeqCst);
    let res = catch_unwind(AssertUnwindSafe(|| {
        let cj = get_string(&mut env, &cues_json)?;
        let src = get_string(&mut env, &src_lang)?;
        let oj = get_string(&mut env, &options_json)?;
        let cdir = get_string(&mut env, &cache_dir)?;

        let cues: Vec<Cue> =
            serde_json::from_str(&cj).map_err(|e| format!("Invalid cues JSON: {e}"))?;
        let opts: TranslateOptions =
            serde_json::from_str(&oj).map_err(|e| format!("Invalid translate options: {e}"))?;

        let (translations, route) = translate_cues(
            &cues,
            &src,
            &opts,
            Path::new(&cdir),
            &CANCEL_FLAG,
            |pct, msg, _updates| {
                emit_progress(&mut env, &callback, pct, msg);
            },
        )?;
        Ok::<String, String>(ok_json(TranslatePayload {
            translations,
            route,
        }))
    }));
    let out = match res {
        Ok(Ok(j)) => j,
        Ok(Err(e)) => err_json(&e),
        Err(_) => err_json("Panic in nativeTranslateCues"),
    };
    to_jstring(&mut env, &out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_envelope_and_subtitle_roundtrip() {
        let srt = "1\n00:00:01,000 --> 00:00:03,000\nMerhaba dünya!\n";
        let out = build_subtitle_output(srt, "test".to_string(), None).expect("parse ok");
        assert_eq!(out.cues.len(), 1);
        let cues_json = serde_json::to_string(&out.cues).unwrap();
        let vtt = format_subtitle_inner(&cues_json, "vtt", "original").expect("format vtt");
        assert!(vtt.starts_with("WEBVTT\n\n"));
        assert!(vtt.contains("Merhaba dünya!"));
        let env_str = ok_json(out);
        assert!(env_str.contains("\"ok\":true"));
    }

    #[test]
    fn test_catalogs_non_empty() {
        let tmp = std::env::temp_dir().join("tinyasr_android_test_models");
        let langs = language_catalog_status(&tmp);
        assert!(langs.len() > 70);
        let tr = translate_catalog();
        assert!(tr.len() >= 30);
    }
}
