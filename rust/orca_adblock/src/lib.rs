use std::collections::{HashMap, HashSet};
use std::ffi::OsString;
use std::fs;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};
use std::ptr;
use std::sync::{Mutex, MutexGuard};

use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

const MAX_COSMETIC_CACHE_ENTRIES: usize = 16;
const MAX_COSMETIC_INPUT_BYTES: usize = 200 * 1024;
const MAX_SELECTOR_BYTES: usize = 500;

struct EngineState {
    engine: Engine,
    cosmetic_exceptions: HashMap<String, HashSet<String>>,
}

// Engine may not be Send; it is only ever touched while holding the Mutex, so this is sound.
unsafe impl Send for EngineState {}

static ENGINE: Mutex<Option<EngineState>> = Mutex::new(None);

fn lock_engine() -> MutexGuard<'static, Option<EngineState>> {
    match ENGINE.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    }
}

fn to_jboolean(value: bool) -> jboolean {
    if value {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

fn read_jstring(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Option<String> {
    if value.is_null() {
        return None;
    }
    env.get_string(value).ok().map(String::from)
}

fn return_jstring(env: &mut JNIEnv<'_>, text: &str) -> jstring {
    match env.new_string(text) {
        Ok(jstr) => jstr.into_raw(),
        Err(_) => ptr::null_mut(),
    }
}

fn is_safe_hide_selector(sel: &str) -> bool {
    let s = sel.trim();
    if s.is_empty() || s.len() > MAX_SELECTOR_BYTES {
        return false;
    }
    if s.contains('\n') || s.contains('\r') || s.contains('{') || s.contains('}') {
        return false;
    }
    let lower = s.to_ascii_lowercase();
    if lower.contains(":style(")
        || lower.contains("+js(")
        || lower.contains(":xpath(")
        || lower.contains(":matches-path(")
        || lower.contains("</")
    {
        return false;
    }
    true
}

fn normalize_request_type(raw: &str) -> &'static str {
    match raw.trim().to_ascii_lowercase().as_str() {
        "document" => "document",
        "subdocument" => "subdocument",
        "script" => "script",
        "stylesheet" => "stylesheet",
        "image" => "image",
        "font" => "font",
        "media" => "media",
        "xhr" => "xhr",
        _ => "other",
    }
}

fn collect_txt_files(dir: &Path) -> std::io::Result<Vec<PathBuf>> {
    let mut files = Vec::new();
    for entry in fs::read_dir(dir)? {
        let entry = entry?;
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let is_txt = path
            .extension()
            .and_then(|ext| ext.to_str())
            .map(|ext| ext.eq_ignore_ascii_case("txt"))
            .unwrap_or(false);
        let is_sources_doc = path
            .file_name()
            .and_then(|name| name.to_str())
            .map(|name| name.eq_ignore_ascii_case("sources.txt"))
            .unwrap_or(false);
        if is_txt && !is_sources_doc {
            files.push(path);
        }
    }
    files.sort();
    Ok(files)
}

fn build_dat_bytes(lists_dir: &Path) -> Option<Vec<u8>> {
    let files = collect_txt_files(lists_dir).ok()?;
    if files.is_empty() {
        return None;
    }

    let mut filter_set = FilterSet::new(false);
    for path in files {
        let raw = fs::read(&path).ok()?;
        let text = String::from_utf8_lossy(&raw).into_owned();
        filter_set.add_filter_list(text, ParseOptions::default());
    }

    let engine = Engine::new_with_filter_set(filter_set);
    let serialized = engine.serialize();
    drop(engine);

    if serialized.is_empty() {
        None
    } else {
        Some(serialized)
    }
}

fn build_to_file(lists_dir: &Path, out_dat: &Path) -> bool {
    let Some(bytes) = build_dat_bytes(lists_dir) else {
        return false;
    };

    if let Some(parent) = out_dat.parent() {
        if !parent.as_os_str().is_empty() && fs::create_dir_all(parent).is_err() {
            return false;
        }
    }

    let mut tmp_os = OsString::from(out_dat.as_os_str());
    tmp_os.push(".tmp");
    let tmp_path = PathBuf::from(tmp_os);

    if fs::write(&tmp_path, &bytes).is_err() {
        let _ = fs::remove_file(&tmp_path);
        return false;
    }

    if fs::rename(&tmp_path, out_dat).is_err() {
        let _ = fs::remove_file(&tmp_path);
        return false;
    }

    true
}

fn load_from_file(dat_path: &Path) -> bool {
    let Ok(bytes) = fs::read(dat_path) else {
        return false;
    };

    let mut engine = Engine::default();
    if engine.deserialize(&bytes).is_err() {
        return false;
    }

    let mut guard = lock_engine();
    *guard = Some(EngineState {
        engine,
        cosmetic_exceptions: HashMap::new(),
    });
    true
}

fn url_cosmetic_for_state(state: &mut EngineState, url: &str) -> String {
    let trimmed = url.trim();
    if trimmed.is_empty() || trimmed.len() > MAX_COSMETIC_INPUT_BYTES {
        return String::new();
    }

    let res = state.engine.url_cosmetic_resources(trimmed);
    if state.cosmetic_exceptions.len() >= MAX_COSMETIC_CACHE_ENTRIES
        && !state.cosmetic_exceptions.contains_key(trimmed)
    {
        state.cosmetic_exceptions.clear();
    }
    state
        .cosmetic_exceptions
        .insert(trimmed.to_string(), res.exceptions);

    let mut out = String::new();
    out.push(if res.generichide { '0' } else { '1' });

    let mut selectors: Vec<String> = res
        .hide_selectors
        .into_iter()
        .filter(|sel| is_safe_hide_selector(sel))
        .collect();
    selectors.sort();

    for sel in selectors {
        out.push('\n');
        out.push_str(sel.trim());
    }
    out
}

fn generic_selectors_for_state(
    state: &EngineState,
    page_url: &str,
    classes: &str,
    ids: &str,
) -> String {
    let trimmed_url = page_url.trim();
    if trimmed_url.is_empty()
        || trimmed_url.len() > MAX_COSMETIC_INPUT_BYTES
        || classes.len() > MAX_COSMETIC_INPUT_BYTES
        || ids.len() > MAX_COSMETIC_INPUT_BYTES
    {
        return String::new();
    }

    let class_tokens: Vec<&str> = classes
        .lines()
        .map(|line| line.trim())
        .filter(|line| !line.is_empty())
        .collect();
    let id_tokens: Vec<&str> = ids
        .lines()
        .map(|line| line.trim())
        .filter(|line| !line.is_empty())
        .collect();

    if class_tokens.is_empty() && id_tokens.is_empty() {
        return String::new();
    }

    let empty_exceptions = HashSet::new();
    let exceptions = state
        .cosmetic_exceptions
        .get(trimmed_url)
        .unwrap_or(&empty_exceptions);

    let selectors = state
        .engine
        .hidden_class_id_selectors(class_tokens, id_tokens, exceptions);

    let mut out = String::new();
    for sel in selectors {
        if !is_safe_hide_selector(&sel) {
            continue;
        }
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(sel.trim());
    }
    out
}

fn check_request(engine: &Engine, url: &str, source_url: &str, request_type: &str) -> bool {
    let trimmed_url = url.trim();
    if trimmed_url.is_empty() {
        return false;
    }
    let effective_source = if source_url.trim().is_empty() {
        trimmed_url
    } else {
        source_url.trim()
    };
    let normalized_type = normalize_request_type(request_type);

    let Ok(request) = Request::new(trimmed_url, effective_source, normalized_type, "GET") else {
        return false;
    };
    engine.check_network_request(&request).should_block()
}

#[no_mangle]
pub extern "system" fn Java_com_orca_browser_RustBridge_nativeBuild(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    lists_dir: JString<'_>,
    out_dat: JString<'_>,
) -> jboolean {
    let ok = catch_unwind(AssertUnwindSafe(|| {
        let Some(lists_path) = read_jstring(&mut env, &lists_dir) else {
            return false;
        };
        let Some(out_path) = read_jstring(&mut env, &out_dat) else {
            return false;
        };
        build_to_file(Path::new(&lists_path), Path::new(&out_path))
    }))
    .unwrap_or(false);
    to_jboolean(ok)
}

#[no_mangle]
pub extern "system" fn Java_com_orca_browser_RustBridge_nativeLoad(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    dat_path: JString<'_>,
) -> jboolean {
    let ok = catch_unwind(AssertUnwindSafe(|| {
        let Some(path) = read_jstring(&mut env, &dat_path) else {
            return false;
        };
        load_from_file(Path::new(&path))
    }))
    .unwrap_or(false);
    to_jboolean(ok)
}

#[no_mangle]
pub extern "system" fn Java_com_orca_browser_RustBridge_nativeCheck(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    url: JString<'_>,
    source_url: JString<'_>,
    request_type: JString<'_>,
) -> jboolean {
    let blocked = catch_unwind(AssertUnwindSafe(|| {
        let Some(url_str) = read_jstring(&mut env, &url) else {
            return false;
        };
        let Some(source_str) = read_jstring(&mut env, &source_url) else {
            return false;
        };
        let Some(type_str) = read_jstring(&mut env, &request_type) else {
            return false;
        };

        let guard = lock_engine();
        match guard.as_ref() {
            Some(state) => check_request(&state.engine, &url_str, &source_str, &type_str),
            None => false,
        }
    }))
    .unwrap_or(false);
    to_jboolean(blocked)
}

#[no_mangle]
pub extern "system" fn Java_com_orca_browser_RustBridge_nativeUrlCosmetic(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    url: JString<'_>,
) -> jstring {
    let output = catch_unwind(AssertUnwindSafe(|| {
        let Some(url_str) = read_jstring(&mut env, &url) else {
            return String::new();
        };
        if url_str.len() > MAX_COSMETIC_INPUT_BYTES {
            return String::new();
        }
        let mut guard = lock_engine();
        match guard.as_mut() {
            Some(state) => url_cosmetic_for_state(state, &url_str),
            None => String::new(),
        }
    }))
    .unwrap_or_default();
    return_jstring(&mut env, &output)
}

#[no_mangle]
pub extern "system" fn Java_com_orca_browser_RustBridge_nativeGenericSelectors(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    page_url: JString<'_>,
    classes: JString<'_>,
    ids: JString<'_>,
) -> jstring {
    let output = catch_unwind(AssertUnwindSafe(|| {
        let Some(url_str) = read_jstring(&mut env, &page_url) else {
            return String::new();
        };
        let Some(classes_str) = read_jstring(&mut env, &classes) else {
            return String::new();
        };
        let Some(ids_str) = read_jstring(&mut env, &ids) else {
            return String::new();
        };
        let guard = lock_engine();
        match guard.as_ref() {
            Some(state) => generic_selectors_for_state(state, &url_str, &classes_str, &ids_str),
            None => String::new(),
        }
    }))
    .unwrap_or_default();
    return_jstring(&mut env, &output)
}

#[no_mangle]
pub extern "system" fn Java_com_orca_browser_RustBridge_nativeUnload(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) {
    let _ = catch_unwind(AssertUnwindSafe(|| {
        let mut guard = lock_engine();
        *guard = None;
    }));
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn normalize_request_type_accepts_known_and_falls_back_to_other() {
        assert_eq!(normalize_request_type("document"), "document");
        assert_eq!(normalize_request_type("subdocument"), "subdocument");
        assert_eq!(normalize_request_type("SCRIPT"), "script");
        assert_eq!(normalize_request_type(" stylesheet "), "stylesheet");
        assert_eq!(normalize_request_type("image"), "image");
        assert_eq!(normalize_request_type("font"), "font");
        assert_eq!(normalize_request_type("media"), "media");
        assert_eq!(normalize_request_type("xhr"), "xhr");
        assert_eq!(normalize_request_type("other"), "other");
        assert_eq!(normalize_request_type("unknown"), "other");
        assert_eq!(normalize_request_type(""), "other");
    }

    #[test]
    fn build_and_check_round_trip() {
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let root = std::env::temp_dir().join(format!("orca_adblock_test_{}", stamp));
        let lists_dir = root.join("lists");
        let dat_path = root.join("engine.dat");

        fs::create_dir_all(&lists_dir).unwrap();
        fs::write(
            lists_dir.join("01.txt"),
            "||ads.example.com^\n@@||allowed.ads.example.com^\n",
        )
        .unwrap();
        // Non-.txt files must be ignored cleanly.
        fs::write(lists_dir.join("notes.md"), "not a filter list").unwrap();

        assert!(build_to_file(&lists_dir, &dat_path));
        assert!(dat_path.is_file());

        let bytes = fs::read(&dat_path).unwrap();
        let mut engine = Engine::default();
        assert!(engine.deserialize(&bytes).is_ok());

        assert!(check_request(
            &engine,
            "https://ads.example.com/banner.js",
            "https://news.example.org/article",
            "script"
        ));
        assert!(!check_request(
            &engine,
            "https://allowed.ads.example.com/banner.js",
            "https://news.example.org/article",
            "script"
        ));
        assert!(!check_request(
            &engine,
            "https://news.example.org/app.js",
            "https://news.example.org/article",
            "script"
        ));

        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn safe_selector_filter_skips_procedural_and_long_rules() {
        assert!(is_safe_hide_selector(".ad-banner"));
        assert!(is_safe_hide_selector("#cookie-consent > div"));
        assert!(!is_safe_hide_selector(""));
        assert!(!is_safe_hide_selector(".ad:style(display:none)"));
        assert!(!is_safe_hide_selector("##+js(abort-on-property-read)"));
        assert!(!is_safe_hide_selector(".bad{color:red}"));
        let too_long = "a".repeat(MAX_SELECTOR_BYTES + 1);
        assert!(!is_safe_hide_selector(&too_long));
    }

    #[test]
    fn cosmetic_url_and_generic_selectors_respect_exceptions_and_generichide() {
        let mut filter_set = FilterSet::new(false);
        filter_set.add_filter_list(
            concat!(
                "example.com###page-banner\n",
                "##.generic-ad\n",
                "###cookie-wall\n",
                "example.com#@#.generic-ad\n",
                "@@||nogeneric.example.org^$generichide\n",
            )
            .to_string(),
            ParseOptions::default(),
        );
        let mut state = EngineState {
            engine: Engine::new_with_filter_set(filter_set),
            cosmetic_exceptions: HashMap::new(),
        };

        let page_res = url_cosmetic_for_state(&mut state, "https://example.com/news");
        assert!(page_res.starts_with("1\n"));
        assert!(page_res.contains("#page-banner"));

        let generic = generic_selectors_for_state(
            &state,
            "https://example.com/news",
            "generic-ad\nnormal-box",
            "cookie-wall",
        );
        assert!(!generic.contains(".generic-ad"));
        assert!(generic.contains("#cookie-wall"));

        let gh_res = url_cosmetic_for_state(&mut state, "https://nogeneric.example.org/");
        assert!(gh_res.starts_with('0'));
    }
}
