//! Thin JNI surface for the Android app.
//!
//! Every method takes and returns JSON strings so the Kotlin side stays small
//! and the binding never needs a code generator. Errors are signalled by
//! throwing a `RuntimeException` with the Rust error message.

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

fn to_string(env: &mut JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn throw(env: &mut JNIEnv, message: &str) -> jstring {
    let _ = env.throw_new("java/lang/RuntimeException", message);
    std::ptr::null_mut()
}

#[no_mangle]
pub extern "system" fn Java_dev_m3vpn_core_NativeCore_version(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let mut env = env;
    to_string(&mut env, crate::VERSION.to_string())
}

#[no_mangle]
pub extern "system" fn Java_dev_m3vpn_core_NativeCore_parseSubscription(
    env: JNIEnv,
    _class: JClass,
    body: JString,
) -> jstring {
    let mut env = env;
    let body: String = match env.get_string(&body) {
        Ok(value) => value.into(),
        Err(error) => return throw(&mut env, &error.to_string()),
    };
    match crate::parse::parse_subscription_json(&body) {
        Ok(json) => to_string(&mut env, json),
        Err(error) => throw(&mut env, &error),
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_m3vpn_core_NativeCore_buildConfig(
    env: JNIEnv,
    _class: JClass,
    server_config: JString,
) -> jstring {
    let mut env = env;
    let server_config: String = match env.get_string(&server_config) {
        Ok(value) => value.into(),
        Err(error) => return throw(&mut env, &error.to_string()),
    };
    let parsed: serde_json::Value = match serde_json::from_str(&server_config) {
        Ok(value) => value,
        Err(error) => return throw(&mut env, &error.to_string()),
    };
    match crate::config::build_config_from_server(&parsed) {
        Ok(config) => match serde_json::to_string(&config) {
            Ok(json) => to_string(&mut env, json),
            Err(error) => throw(&mut env, &error.to_string()),
        },
        Err(error) => throw(&mut env, &error),
    }
}

/// Whether this build carries the native library; used by the Kotlin side to
/// decide whether to enable connect controls. Not `#[cfg]`-gated so it also
/// links on host builds used by unit tests.
#[no_mangle]
pub extern "system" fn Java_dev_m3vpn_core_NativeCore_hasNative(
    _env: JNIEnv,
    _class: JClass,
) -> jni::sys::jboolean {
    jni::sys::JNI_TRUE
}
