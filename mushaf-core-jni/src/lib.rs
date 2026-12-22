//! Android bridge to `mushaf-core`. No mushaf logic lives here: it opens the
//! data root, hands method/path/body to `mushaf_core::api::handle_api` and
//! returns what comes back.
//!
//! Java side (`com.mushaf.reader.core.MushafCore`):
//!   long   open(String dataRoot)                     -> 0 on failure
//!   String call(long h, String method, String path, String body)
//!          -> {"status":200,"body":"..."} or {"status":0,"error":"..."}
//!   void   close(long h)
//!   String version()

use jni::objects::{JClass, JString};
use jni::sys::{jlong, jstring};
use jni::JNIEnv;
use mushaf_core::api::handle_api;
use mushaf_core::Store;
use std::collections::HashSet;
use std::path::Path;
use std::sync::Mutex;

// Live handles. A stale handle must answer "closed", never read freed memory.
static LIVE: Mutex<Option<HashSet<u64>>> = Mutex::new(None);

fn live_mark(h: u64) {
    let mut g = LIVE.lock().unwrap();
    g.get_or_insert_with(HashSet::new).insert(h);
}

fn live_drop(h: u64) -> bool {
    let mut g = LIVE.lock().unwrap();
    g.get_or_insert_with(HashSet::new).remove(&h)
}

fn live_has(h: u64) -> bool {
    let g = LIVE.lock().unwrap();
    g.as_ref().map(|s| s.contains(&h)).unwrap_or(false)
}

struct Handle {
    store: Store,
}

fn jstr(env: &mut JNIEnv, s: String) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

// A 200 comes back as the body itself, so the shell gets the JSON directly.
// Anything else comes back as {"status":N,"error":"..."} and never as a body.
fn reply(env: &mut JNIEnv, status: u16, body: &str) -> jstring {
    if status == 200 {
        return jstr(env, body.to_string());
    }
    jstr(
        env,
        format!(
            "{{\"status\":{},\"error\":\"{}\"}}",
            status,
            mushaf_core::api::esc(body)
        ),
    )
}

fn fail(env: &mut JNIEnv, error: &str) -> jstring {
    jstr(env, format!("{{\"status\":0,\"error\":\"{}\"}}", mushaf_core::api::esc(error)))
}

#[no_mangle]
pub extern "system" fn Java_com_mushaf_reader_core_MushafCore_open<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    root: JString<'l>,
) -> jlong {
    let path: String = match env.get_string(&root) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };
    match Store::open(Path::new(&path)) {
        Ok(store) => {
            let h = Box::into_raw(Box::new(Handle { store })) as jlong;
            live_mark(h as u64);
            h
        }
        Err(_) => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mushaf_reader_core_MushafCore_call<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    method: JString<'l>,
    path: JString<'l>,
    body: JString<'l>,
) -> jstring {
    if handle == 0 || !live_has(handle as u64) {
        return fail(&mut env, "closed");
    }
    let h = unsafe { &*(handle as *const Handle) };
    let m: String = match env.get_string(&method) {
        Ok(s) => s.into(),
        Err(_) => return fail(&mut env, "method"),
    };
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return fail(&mut env, "path"),
    };
    let b: String = match env.get_string(&body) {
        Ok(s) => s.into(),
        Err(_) => String::new(),
    };
    let (status, bytes) = handle_api(&h.store, &m, &p, b.as_bytes());
    reply(&mut env, status, &String::from_utf8_lossy(&bytes))
}

#[no_mangle]
pub extern "system" fn Java_com_mushaf_reader_core_MushafCore_close<'l>(
    _env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) {
    if handle != 0 && live_drop(handle as u64) {
        unsafe {
            drop(Box::from_raw(handle as *mut Handle));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mushaf_reader_core_MushafCore_version<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    jstr(
        &mut env,
        format!(
            "{{\"core\":\"{}\",\"version\":\"{}\",\"arch\":\"{}\"}}",
            mushaf_core::CORE,
            mushaf_core::VERSION,
            std::env::consts::ARCH
        ),
    )
}
