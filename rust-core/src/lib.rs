use std::cmp::min;
use std::f64::consts::PI;
use std::panic::{catch_unwind, AssertUnwindSafe};

use serde::{Deserialize, Serialize};

const SAMPLE_RATE_DEFAULT: i32 = 16_000;
const FRAME_SIZE: usize = 512;
const HOP_SIZE: usize = 256;
const TARGET_FREQS: [f64; 8] = [120.0, 200.0, 320.0, 500.0, 800.0, 1300.0, 2100.0, 3200.0];

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ParsedIntent {
    pub intent: String,
    pub target: Option<String>,
    pub message: Option<String>,
    pub duration_seconds: Option<u64>,
    pub needs_confirmation: bool,
}

/// Lowercases input, replaces punctuation with spaces, and collapses whitespace.
pub fn normalize_text(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut prev_space = true;
    for ch in input.chars() {
        let lower = ch.to_ascii_lowercase();
        if lower.is_ascii_alphanumeric() {
            out.push(lower);
            prev_space = false;
        } else if !prev_space {
            out.push(' ');
            prev_space = true;
        }
    }
    if out.ends_with(' ') {
        out.pop();
    }
    out
}

/// Computes Levenshtein edit distance between two strings (Unicode-safe via chars).
pub fn levenshtein_distance(a: &str, b: &str) -> usize {
    let a_chars: Vec<char> = a.chars().collect();
    let b_chars: Vec<char> = b.chars().collect();
    if a_chars == b_chars {
        return 0;
    }
    if a_chars.is_empty() {
        return b_chars.len();
    }
    if b_chars.is_empty() {
        return a_chars.len();
    }

    let mut prev: Vec<usize> = (0..=b_chars.len()).collect();
    let mut curr = vec![0usize; b_chars.len() + 1];

    for (i, &ac) in a_chars.iter().enumerate() {
        curr[0] = i + 1;
        for (j, &bc) in b_chars.iter().enumerate() {
            let cost = usize::from(ac != bc);
            curr[j + 1] = min(min(curr[j] + 1, prev[j + 1] + 1), prev[j] + cost);
        }
        std::mem::swap(&mut prev, &mut curr);
    }
    prev[b_chars.len()]
}

/// Computes similarity between 0.0 and 1.0 using exact, prefix, substring, token, and edit distance scoring.
pub fn similarity_score(query: &str, candidate: &str) -> f64 {
    let q = normalize_text(query);
    let c = normalize_text(candidate);
    if q.is_empty() || c.is_empty() {
        return 0.0;
    }
    if q == c {
        return 1.0;
    }
    if c.starts_with(&q) || q.starts_with(&c) {
        return 0.92;
    }
    if c.contains(&q) || q.contains(&c) {
        return 0.86;
    }

    let q_tokens: Vec<&str> = q.split(' ').collect();
    let c_tokens: Vec<&str> = c.split(' ').collect();
    let token_overlap = q_tokens
        .iter()
        .filter(|qt| {
            c_tokens
                .iter()
                .any(|ct| ct == *qt || (qt.len() >= 3 && levenshtein_distance(qt, ct) <= 1))
        })
        .count();

    if token_overlap > 0 {
        let max_tokens = q_tokens.len().max(c_tokens.len()) as f64;
        let ratio = token_overlap as f64 / max_tokens;
        if ratio >= 0.5 {
            return 0.78 + ratio * 0.15;
        }
    }

    let max_len = q.chars().count().max(c.chars().count()) as f64;
    let dist = levenshtein_distance(&q, &c) as f64;
    (1.0 - dist / max_len).clamp(0.0, 1.0)
}

/// Returns the index of the best matching candidate above `threshold`, or -1 if none match.
pub fn best_match_index(query: &str, candidates: &[String], threshold: f64) -> i32 {
    if query.trim().is_empty() || candidates.is_empty() {
        return -1;
    }
    let mut best_idx: i32 = -1;
    let mut best_score: f64 = threshold;
    for (idx, cand) in candidates.iter().enumerate() {
        let score = similarity_score(query, cand);
        if score >= best_score && (best_idx == -1 || score > best_score) {
            best_score = score;
            best_idx = idx as i32;
        }
    }
    best_idx
}

/// Extracts a compact normalized 11-float acoustic voice fingerprint from 16-bit mono PCM audio.
/// Uses 8 Goertzel spectral band ratios + zero-crossing rate + pitch proxy + voiced frame ratio.
pub fn extract_voice_signature(pcm: &[i16], sample_rate: i32) -> Vec<f32> {
    let sr = if sample_rate > 0 {
        sample_rate as f64
    } else {
        SAMPLE_RATE_DEFAULT as f64
    };
    let dim = TARGET_FREQS.len() + 3;
    if pcm.len() < FRAME_SIZE {
        return vec![0.0; dim];
    }

    let mut band_energy = [0.0f64; 8];
    let mut zcr_sum = 0.0f64;
    let mut pitch_sum = 0.0f64;
    let mut voiced_frames = 0usize;
    let mut total_frames = 0usize;

    let mut offset = 0usize;
    while offset + FRAME_SIZE <= pcm.len() {
        let mut energy = 0.0f64;
        let mut crossings = 0usize;
        for i in 0..FRAME_SIZE {
            let s = pcm[offset + i] as f64 / 32768.0;
            energy += s * s;
            if i > 0 {
                let prev = pcm[offset + i - 1];
                let curr = pcm[offset + i];
                if (prev >= 0 && curr < 0) || (prev < 0 && curr >= 0) {
                    crossings += 1;
                }
            }
        }
        let rms = (energy / FRAME_SIZE as f64).sqrt();
        if rms > 0.015 {
            voiced_frames += 1;
            zcr_sum += crossings as f64 / FRAME_SIZE as f64;
            for (b, &freq) in TARGET_FREQS.iter().enumerate() {
                let k = (0.5 + (FRAME_SIZE as f64 * freq) / sr)
                    .floor()
                    .clamp(1.0, (FRAME_SIZE / 2 - 1) as f64);
                let omega = (2.0 * PI * k) / FRAME_SIZE as f64;
                let coeff = 2.0 * omega.cos();
                let mut q1 = 0.0f64;
                let mut q2 = 0.0f64;
                for i in 0..FRAME_SIZE {
                    let s = pcm[offset + i] as f64 / 32768.0;
                    let q0 = coeff * q1 - q2 + s;
                    q2 = q1;
                    q1 = q0;
                }
                let power = q1 * q1 + q2 * q2 - q1 * q2 * coeff;
                band_energy[b] += power.abs().sqrt();
            }
            let est_hz = (crossings as f64 * sr) / (2.0 * FRAME_SIZE as f64);
            pitch_sum += est_hz.clamp(60.0, 500.0) / 500.0;
        }
        total_frames += 1;
        offset += HOP_SIZE;
    }

    let mut vec = vec![0.0f32; dim];
    let band_sum: f64 = band_energy.iter().sum::<f64>().max(1e-6);
    for i in 0..TARGET_FREQS.len() {
        vec[i] = (band_energy[i] / band_sum) as f32;
    }
    let denom = voiced_frames.max(1) as f64;
    vec[TARGET_FREQS.len()] = (zcr_sum / denom) as f32;
    vec[TARGET_FREQS.len() + 1] = (pitch_sum / denom) as f32;
    vec[TARGET_FREQS.len() + 2] =
        (voiced_frames as f64 / total_frames.max(1) as f64).clamp(0.0, 1.0) as f32;

    l2_normalize(&mut vec);
    vec
}

pub fn cosine_similarity(a: &[f32], b: &[f32]) -> f32 {
    if a.is_empty() || a.len() != b.len() {
        return 0.0;
    }
    let mut dot = 0.0f64;
    let mut na = 0.0f64;
    let mut nb = 0.0f64;
    for (&x, &y) in a.iter().zip(b.iter()) {
        if !x.is_finite() || !y.is_finite() {
            return 0.0;
        }
        let xf = x as f64;
        let yf = y as f64;
        dot += xf * yf;
        na += xf * xf;
        nb += yf * yf;
    }
    let denom = (na * nb).sqrt();
    if denom < 1e-8 {
        0.0
    } else {
        (dot / denom).clamp(0.0, 1.0) as f32
    }
}

pub fn matches_owner(enrolled: &[f32], pcm: &[i16], sample_rate: i32, threshold: f32) -> bool {
    if enrolled.is_empty() {
        return true;
    }
    let sr = if sample_rate > 0 {
        sample_rate
    } else {
        SAMPLE_RATE_DEFAULT
    };
    if pcm.len() < (sr / 4) as usize {
        return false;
    }
    let candidate = extract_voice_signature(pcm, sr);
    cosine_similarity(enrolled, &candidate) >= threshold
}

fn l2_normalize(vec: &mut [f32]) {
    let norm = vec
        .iter()
        .map(|&x| (x as f64) * (x as f64))
        .sum::<f64>()
        .sqrt()
        .max(1e-6) as f32;
    for v in vec.iter_mut() {
        *v /= norm;
    }
}

/// Lightweight rule-based intent classifier for cross-platform reuse.
pub fn classify_command(raw: &str) -> ParsedIntent {
    let trimmed = raw.trim();
    let lower = normalize_text(trimmed);

    if matches!(
        lower.as_str(),
        "yes" | "yeah" | "yep" | "sure" | "ok" | "okay" | "confirm" | "send" | "send it" | "do it"
    ) {
        return ParsedIntent {
            intent: "confirm_yes".to_string(),
            target: None,
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if matches!(
        lower.as_str(),
        "no" | "nope" | "cancel" | "never mind" | "nevermind" | "dont"
    ) {
        return ParsedIntent {
            intent: "confirm_no".to_string(),
            target: None,
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if lower.contains("what can you do") || lower == "help" {
        return ParsedIntent {
            intent: "help".to_string(),
            target: None,
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if lower == "call" || lower == "make a call" {
        return ParsedIntent {
            intent: "call".to_string(),
            target: None,
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if let Some(rest) = lower
        .strip_prefix("call ")
        .or_else(|| lower.strip_prefix("dial "))
    {
        return ParsedIntent {
            intent: "call".to_string(),
            target: Some(rest.trim().to_string()),
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if let Some(rest) = lower
        .strip_prefix("text ")
        .or_else(|| lower.strip_prefix("sms "))
        .or_else(|| lower.strip_prefix("message "))
    {
        let mut parts = rest.splitn(2, ' ');
        let target = parts.next().map(|s| s.trim().to_string());
        let body = parts
            .next()
            .map(|s| {
                s.trim()
                    .trim_start_matches("saying ")
                    .trim_start_matches("that ")
                    .to_string()
            })
            .filter(|s| !s.is_empty());
        return ParsedIntent {
            intent: "sms".to_string(),
            target,
            message: body,
            duration_seconds: None,
            needs_confirmation: true,
        };
    }

    if lower.contains("timer") {
        let duration = parse_duration_seconds(&lower);
        return ParsedIntent {
            intent: "timer".to_string(),
            target: None,
            message: None,
            duration_seconds: duration,
            needs_confirmation: false,
        };
    }

    if lower.contains("flashlight") || lower.contains("torch") {
        let mode = if lower.contains("off") {
            "off"
        } else if lower.contains("on") {
            "on"
        } else {
            "toggle"
        };
        return ParsedIntent {
            intent: "torch".to_string(),
            target: Some(mode.to_string()),
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if lower.contains("weather") || lower.contains("rain tomorrow") {
        let city = lower
            .split("weather in ")
            .nth(1)
            .or_else(|| lower.split("weather for ").nth(1))
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        return ParsedIntent {
            intent: "weather".to_string(),
            target: city,
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if let Some(rest) = lower.strip_prefix("play ") {
        return ParsedIntent {
            intent: "media_play".to_string(),
            target: Some(rest.trim().trim_start_matches("some ").to_string()),
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if let Some(rest) = lower.strip_prefix("open ") {
        if let Some((app, media)) = rest.split_once(" and play ") {
            return ParsedIntent {
                intent: "open_and_play".to_string(),
                target: Some(app.trim().to_string()),
                message: Some(media.trim().to_string()),
                duration_seconds: None,
                needs_confirmation: false,
            };
        }
        return ParsedIntent {
            intent: "open_app".to_string(),
            target: Some(rest.trim().to_string()),
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if lower.starts_with("navigate") || lower.starts_with("directions to") {
        let dest = lower
            .strip_prefix("navigate to ")
            .or_else(|| lower.strip_prefix("navigate "))
            .or_else(|| lower.strip_prefix("directions to "))
            .map(|s| s.trim().to_string());
        return ParsedIntent {
            intent: "navigate".to_string(),
            target: dest,
            message: None,
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if lower.contains("list") && (lower.contains("make ") || lower.contains("create ") || lower.contains("add ")) {
        return ParsedIntent {
            intent: "list".to_string(),
            target: None,
            message: Some(trimmed.to_string()),
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    if lower.starts_with("take a note") || lower.starts_with("make a note") || lower.starts_with("save a note") {
        return ParsedIntent {
            intent: "note".to_string(),
            target: None,
            message: Some(trimmed.to_string()),
            duration_seconds: None,
            needs_confirmation: false,
        };
    }

    ParsedIntent {
        intent: "unknown".to_string(),
        target: None,
        message: Some(trimmed.to_string()),
        duration_seconds: None,
        needs_confirmation: false,
    }
}

fn parse_duration_seconds(normalized: &str) -> Option<u64> {
    let tokens: Vec<&str> = normalized.split(' ').collect();
    for pair in tokens.windows(2) {
        if let Ok(num) = pair[0].parse::<u64>() {
            let unit = pair[1];
            if unit.starts_with("hour") || unit == "hr" || unit == "hrs" {
                return Some(num * 3600);
            } else if unit.starts_with("min") {
                return Some(num * 60);
            } else if unit.starts_with("sec") {
                return Some(num);
            }
        }
    }
    None
}

// ============================================================================
// JNI Exports for com.echo.assistant.nativecore.EchoRustBridge
// ============================================================================

#[allow(non_snake_case)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeNormalize<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    input: jni::objects::JString<'local>,
) -> jni::sys::jstring {
    catch_unwind(AssertUnwindSafe(|| {
        let s = match env.get_string(&input) {
            Ok(val) => String::from(val),
            Err(_) => return std::ptr::null_mut(),
        };
        let norm = normalize_text(&s);
        match env.new_string(norm) {
            Ok(jstr) => jstr.into_raw(),
            Err(_) => std::ptr::null_mut(),
        }
    }))
    .unwrap_or(std::ptr::null_mut())
}

#[allow(non_snake_case)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeSimilarity<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    query: jni::objects::JString<'local>,
    candidate: jni::objects::JString<'local>,
) -> jni::sys::jdouble {
    catch_unwind(AssertUnwindSafe(|| {
        let q = match env.get_string(&query) {
            Ok(val) => String::from(val),
            Err(_) => return 0.0,
        };
        let c = match env.get_string(&candidate) {
            Ok(val) => String::from(val),
            Err(_) => return 0.0,
        };
        similarity_score(&q, &c)
    }))
    .unwrap_or(0.0)
}

#[allow(non_snake_case)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeBestMatchIndex<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    query: jni::objects::JString<'local>,
    candidates_json: jni::objects::JString<'local>,
    threshold: jni::sys::jdouble,
) -> jni::sys::jint {
    catch_unwind(AssertUnwindSafe(|| {
        let q = match env.get_string(&query) {
            Ok(val) => String::from(val),
            Err(_) => return -1,
        };
        let json_str = match env.get_string(&candidates_json) {
            Ok(val) => String::from(val),
            Err(_) => return -1,
        };
        let candidates: Vec<String> = match serde_json::from_str(&json_str) {
            Ok(list) => list,
            Err(_) => return -1,
        };
        best_match_index(&q, &candidates, threshold)
    }))
    .unwrap_or(-1)
}

#[allow(non_snake_case, unused_mut)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeExtractVoiceSignature<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    pcm_array: jni::objects::JShortArray<'local>,
    sample_rate: jni::sys::jint,
) -> jni::sys::jfloatArray {
    catch_unwind(AssertUnwindSafe(|| {
        let len = match env.get_array_length(&pcm_array) {
            Ok(n) if n >= 0 => n as usize,
            _ => return std::ptr::null_mut(),
        };
        let mut buf = vec![0i16; len];
        if len > 0 && env.get_short_array_region(&pcm_array, 0, &mut buf).is_err() {
            return std::ptr::null_mut();
        }
        let sig = extract_voice_signature(&buf, sample_rate);
        let out = match env.new_float_array(sig.len() as i32) {
            Ok(arr) => arr,
            Err(_) => return std::ptr::null_mut(),
        };
        if env.set_float_array_region(&out, 0, &sig).is_err() {
            return std::ptr::null_mut();
        }
        out.into_raw()
    }))
    .unwrap_or(std::ptr::null_mut())
}

#[allow(non_snake_case, unused_mut)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeCosineSimilarity<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    vec_a: jni::objects::JFloatArray<'local>,
    vec_b: jni::objects::JFloatArray<'local>,
) -> jni::sys::jfloat {
    catch_unwind(AssertUnwindSafe(|| {
        let la = match env.get_array_length(&vec_a) {
            Ok(n) if n >= 0 => n as usize,
            _ => return 0.0,
        };
        let lb = match env.get_array_length(&vec_b) {
            Ok(n) if n >= 0 => n as usize,
            _ => return 0.0,
        };
        if la != lb || la == 0 {
            return 0.0;
        }
        let mut a = vec![0f32; la];
        let mut b = vec![0f32; lb];
        if env.get_float_array_region(&vec_a, 0, &mut a).is_err()
            || env.get_float_array_region(&vec_b, 0, &mut b).is_err()
        {
            return 0.0;
        }
        cosine_similarity(&a, &b)
    }))
    .unwrap_or(0.0)
}

#[allow(non_snake_case)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeClassifyCommandJson<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
    raw_command: jni::objects::JString<'local>,
) -> jni::sys::jstring {
    catch_unwind(AssertUnwindSafe(|| {
        let text = match env.get_string(&raw_command) {
            Ok(val) => String::from(val),
            Err(_) => return std::ptr::null_mut(),
        };
        let parsed = classify_command(&text);
        let json = serde_json::to_string(&parsed).unwrap_or_else(|_| "{}".to_string());
        match env.new_string(json) {
            Ok(jstr) => jstr.into_raw(),
            Err(_) => std::ptr::null_mut(),
        }
    }))
    .unwrap_or(std::ptr::null_mut())
}

#[allow(non_snake_case, unused_mut)]
#[no_mangle]
pub extern "system" fn Java_com_echo_assistant_nativecore_EchoRustBridge_nativeVersion<'local>(
    mut env: jni::JNIEnv<'local>,
    _class: jni::objects::JClass<'local>,
) -> jni::sys::jstring {
    match env.new_string(env!("CARGO_PKG_VERSION")) {
        Ok(jstr) => jstr.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn synth_sine(freq_hz: f64, sample_rate: i32, duration_ms: usize) -> Vec<i16> {
        let total = (sample_rate as usize * duration_ms) / 1000;
        (0..total)
            .map(|i| {
                let t = i as f64 / sample_rate as f64;
                ((2.0 * PI * freq_hz * t).sin() * 14_000.0) as i16
            })
            .collect()
    }

    #[test]
    fn normalize_strips_punctuation_and_collapses_spaces() {
        assert_eq!(normalize_text("  Hey, Echo!!  Call Mom... "), "hey echo call mom");
    }

    #[test]
    fn fuzzy_matching_handles_typos() {
        let contacts = vec![
            "Sarah Jenkins".to_string(),
            "Mom".to_string(),
            "Alex Rivera".to_string(),
        ];
        assert_eq!(best_match_index("Sara Jenkns", &contacts, 0.58), 0);
        assert_eq!(best_match_index("Completely Different", &contacts, 0.58), -1);
    }

    #[test]
    fn voice_signature_matches_same_tone_and_separates_different_tone() {
        let low_a = synth_sine(180.0, 16_000, 600);
        let low_b = synth_sine(185.0, 16_000, 600);
        let high = synth_sine(2100.0, 16_000, 600);

        let sig_a = extract_voice_signature(&low_a, 16_000);
        let sig_b = extract_voice_signature(&low_b, 16_000);
        let sig_high = extract_voice_signature(&high, 16_000);

        assert_eq!(sig_a.len(), 11);
        let same_score = cosine_similarity(&sig_a, &sig_b);
        let diff_score = cosine_similarity(&sig_a, &sig_high);
        assert!(same_score > 0.90, "expected high self similarity, got {same_score}");
        assert!(diff_score < same_score, "expected different pitch to score lower");
        assert!(matches_owner(&sig_a, &low_b, 16_000, 0.85));
        assert!(!matches_owner(&sig_a, &high, 16_000, 0.90));
    }

    #[test]
    fn classifies_core_commands_accurately() {
        let call = classify_command("Call Mom");
        assert_eq!(call.intent, "call");
        assert_eq!(call.target.as_deref(), Some("mom"));

        let sms = classify_command("Text Sarah I'm on my way");
        assert_eq!(sms.intent, "sms");
        assert!(sms.needs_confirmation);
        assert_eq!(sms.target.as_deref(), Some("sarah"));

        let timer = classify_command("Set a timer for 10 minutes");
        assert_eq!(timer.intent, "timer");
        assert_eq!(timer.duration_seconds, Some(600));

        let open_play = classify_command("Open Spotify and play jazz");
        assert_eq!(open_play.intent, "open_and_play");
        assert_eq!(open_play.target.as_deref(), Some("spotify"));
        assert_eq!(open_play.message.as_deref(), Some("jazz"));

        let weather = classify_command("What's the weather in Tokyo?");
        assert_eq!(weather.intent, "weather");
        assert_eq!(weather.target.as_deref(), Some("tokyo"));

        let torch = classify_command("Turn on torch");
        assert_eq!(torch.intent, "torch");
        assert_eq!(torch.target.as_deref(), Some("on"));

        assert_eq!(classify_command("yes").intent, "confirm_yes");
        assert_eq!(classify_command("cancel").intent, "confirm_no");
        assert_eq!(classify_command("Explain quantum entanglement").intent, "unknown");
    }
}
