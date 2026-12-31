//! What Kotlin can call: one function for all of the core's. See core/src/lib.rs for what
//! goes in and comes out.

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::jbyteArray;
use rusttube_core as core;
use std::ptr::null_mut;

type Function = unsafe extern "C" fn(*const u8, usize) -> core::Bytes;

fn function(name: &str) -> Option<Function> {
    Some(match name {
        "request" => core::rt_request,
        "feed" => core::rt_feed,
        "mine" => core::rt_mine,
        "shorts" => core::rt_shorts,
        "script" => core::rt_script,
        "app" => core::rt_app,
        "code" => core::rt_code,
        "key" => core::rt_key,
        "stamp" => core::rt_stamp,
        "history" => core::rt_history,
        "report" => core::rt_report,
        "votes" => core::rt_votes,
        "captions" => core::rt_captions,
        "pauses" => core::rt_pauses,
        "plan" => core::rt_plan,
        "standing" => core::rt_standing,
        "comments" => core::rt_comments,
        "written" => core::rt_written,
        "newest" => core::rt_newest,
        "saves" => core::rt_saves,
        "saved" => core::rt_saved,
        "watch" => core::rt_watch,
        "player" => core::rt_player,
        "master" => core::rt_master,
        "quality" => core::rt_quality,
        "pieces" => core::rt_pieces,
        "pictures" => core::rt_pictures,
        "logo" => core::rt_logo,
        "mix" => core::rt_mix,
        "starts" => core::rt_starts,
        "fresh" => core::rt_fresh,
        "suggestions" => core::rt_suggestions,
        "visitor" => core::rt_visitor,
        "theme" => core::rt_theme,
        "seed" => core::rt_seed,
        "issue" => core::rt_issue,
        "glow" => core::rt_glow,
        _ => return None,
    })
}

/// Nothing comes back if it did not work out.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_trapnewz_rusttube_Core_call<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    name: JString<'a>,
    input: JByteArray<'a>,
) -> jbyteArray {
    let answer = (|| {
        let name: String = env.get_string(&name).ok()?.into();
        let input = env.convert_byte_array(&input).ok()?;
        // SAFETY: `input` lives until the function is done.
        let bytes = unsafe { function(&name)?(input.as_ptr(), input.len()) };
        if bytes.data.is_null() {
            return None;
        }
        // SAFETY: the core promises `len` bytes there, and takes them back afterwards.
        let array = unsafe {
            let array =
                env.byte_array_from_slice(std::slice::from_raw_parts(bytes.data, bytes.len));
            core::rt_free(bytes);
            array
        };
        array.ok()
    })();
    answer.map_or(null_mut(), |array| array.into_raw())
}
