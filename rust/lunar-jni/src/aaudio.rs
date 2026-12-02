#![allow(non_snake_case, dead_code)]

use std::ffi::c_void;
use std::ptr;

#[cfg(target_os = "android")]
use libloading::{Library, Symbol};

pub const AAUDIO_OK: i32 = 0;
pub const AAUDIO_DIRECTION_OUTPUT: i32 = 0;
pub const AAUDIO_FORMAT_PCM_I16: i32 = 1;
pub const AAUDIO_FORMAT_PCM_FLOAT: i32 = 2;
pub const AAUDIO_SHARING_MODE_SHARED: i32 = 0;
pub const AAUDIO_PERFORMANCE_MODE_NONE: i32 = 10;
pub const AAUDIO_PERFORMANCE_MODE_POWER_SAVING: i32 = 11;
pub const AAUDIO_CALLBACK_RESULT_CONTINUE: i32 = 0;
pub const AAUDIO_CALLBACK_RESULT_STOP: i32 = 1;

pub type AAudioDataCallback = extern "C" fn(
    stream: *mut c_void,
    user_data: *mut c_void,
    audio_data: *mut c_void,
    num_frames: i32,
) -> i32;

pub struct AAudioHandle {
    #[cfg(target_os = "android")]
    _lib: Library,
    stream: *mut c_void,
    pub sample_rate: u32,
    pub channels: u32,
    pub is_float: bool,
    fn_request_start: unsafe extern "C" fn(*mut c_void) -> i32,
    fn_request_pause: unsafe extern "C" fn(*mut c_void) -> i32,
    fn_request_stop: unsafe extern "C" fn(*mut c_void) -> i32,
    fn_close: unsafe extern "C" fn(*mut c_void) -> i32,
}

unsafe impl Send for AAudioHandle {}

#[cfg(target_os = "android")]
impl AAudioHandle {
    pub unsafe fn open(
        sample_rate: u32,
        channels: u32,
        callback: AAudioDataCallback,
        user_data: *mut c_void,
    ) -> Result<Self, String> {
        let lib = Library::new("libaaudio.so")
            .map_err(|e| format!("libaaudio.so unavailable: {e}"))?;

        let create_builder: Symbol<unsafe extern "C" fn(*mut *mut c_void) -> i32> =
            lib.get(b"AAudio_createStreamBuilder").map_err(|e| e.to_string())?;
        let delete_builder: Symbol<unsafe extern "C" fn(*mut c_void) -> i32> =
            lib.get(b"AAudioStreamBuilder_delete").map_err(|e| e.to_string())?;
        let set_dir: Symbol<unsafe extern "C" fn(*mut c_void, i32)> =
            lib.get(b"AAudioStreamBuilder_setDirection").map_err(|e| e.to_string())?;
        let set_rate: Symbol<unsafe extern "C" fn(*mut c_void, i32)> =
            lib.get(b"AAudioStreamBuilder_setSampleRate").map_err(|e| e.to_string())?;
        let set_ch: Symbol<unsafe extern "C" fn(*mut c_void, i32)> =
            lib.get(b"AAudioStreamBuilder_setChannelCount").map_err(|e| e.to_string())?;
        let set_fmt: Symbol<unsafe extern "C" fn(*mut c_void, i32)> =
            lib.get(b"AAudioStreamBuilder_setFormat").map_err(|e| e.to_string())?;
        let set_perf: Symbol<unsafe extern "C" fn(*mut c_void, i32)> =
            lib.get(b"AAudioStreamBuilder_setPerformanceMode").map_err(|e| e.to_string())?;
        let set_share: Symbol<unsafe extern "C" fn(*mut c_void, i32)> =
            lib.get(b"AAudioStreamBuilder_setSharingMode").map_err(|e| e.to_string())?;
        let set_cb: Symbol<unsafe extern "C" fn(*mut c_void, AAudioDataCallback, *mut c_void)> =
            lib.get(b"AAudioStreamBuilder_setDataCallback").map_err(|e| e.to_string())?;
        let open_stream: Symbol<unsafe extern "C" fn(*mut c_void, *mut *mut c_void) -> i32> =
            lib.get(b"AAudioStreamBuilder_openStream").map_err(|e| e.to_string())?;

        let get_rate: Symbol<unsafe extern "C" fn(*mut c_void) -> i32> =
            lib.get(b"AAudioStream_getSampleRate").map_err(|e| e.to_string())?;
        let get_ch: Symbol<unsafe extern "C" fn(*mut c_void) -> i32> =
            lib.get(b"AAudioStream_getChannelCount").map_err(|e| e.to_string())?;
        let get_fmt: Symbol<unsafe extern "C" fn(*mut c_void) -> i32> =
            lib.get(b"AAudioStream_getFormat").map_err(|e| e.to_string())?;

        let fn_request_start = *lib
            .get::<unsafe extern "C" fn(*mut c_void) -> i32>(b"AAudioStream_requestStart")
            .map_err(|e| e.to_string())?;
        let fn_request_pause = *lib
            .get::<unsafe extern "C" fn(*mut c_void) -> i32>(b"AAudioStream_requestPause")
            .map_err(|e| e.to_string())?;
        let fn_request_stop = *lib
            .get::<unsafe extern "C" fn(*mut c_void) -> i32>(b"AAudioStream_requestStop")
            .map_err(|e| e.to_string())?;
        let fn_close = *lib
            .get::<unsafe extern "C" fn(*mut c_void) -> i32>(b"AAudioStream_close")
            .map_err(|e| e.to_string())?;

        let mut builder: *mut c_void = ptr::null_mut();
        let rc = create_builder(&mut builder);
        if rc != AAUDIO_OK || builder.is_null() {
            return Err(format!("AAudio_createStreamBuilder failed: {rc}"));
        }

        set_dir(builder, AAUDIO_DIRECTION_OUTPUT);
        set_rate(builder, sample_rate as i32);
        set_ch(builder, channels as i32);
        set_fmt(builder, AAUDIO_FORMAT_PCM_FLOAT);
        set_perf(builder, AAUDIO_PERFORMANCE_MODE_POWER_SAVING);
        set_share(builder, AAUDIO_SHARING_MODE_SHARED);
        set_cb(builder, callback, user_data);

        let mut stream: *mut c_void = ptr::null_mut();
        let open_rc = open_stream(builder, &mut stream);
        delete_builder(builder);

        if open_rc != AAUDIO_OK || stream.is_null() {
            return Err(format!("AAudioStreamBuilder_openStream failed: {open_rc}"));
        }

        let actual_rate = get_rate(stream).max(8000) as u32;
        let actual_ch = get_ch(stream).max(1) as u32;
        let actual_fmt = get_fmt(stream);

        Ok(Self {
            _lib: lib,
            stream,
            sample_rate: actual_rate,
            channels: actual_ch,
            is_float: actual_fmt == AAUDIO_FORMAT_PCM_FLOAT,
            fn_request_start,
            fn_request_pause,
            fn_request_stop,
            fn_close,
        })
    }

    pub fn start(&self) -> bool {
        unsafe { (self.fn_request_start)(self.stream) == AAUDIO_OK }
    }

    pub fn pause(&self) -> bool {
        unsafe { (self.fn_request_pause)(self.stream) == AAUDIO_OK }
    }

    pub fn stop(&self) -> bool {
        unsafe { (self.fn_request_stop)(self.stream) == AAUDIO_OK }
    }
}

#[cfg(not(target_os = "android"))]
impl AAudioHandle {
    pub unsafe fn open(
        _sample_rate: u32,
        _channels: u32,
        _callback: AAudioDataCallback,
        _user_data: *mut c_void,
    ) -> Result<Self, String> {
        Err("AAudio is Android-only".to_string())
    }
    pub fn start(&self) -> bool { false }
    pub fn pause(&self) -> bool { false }
    pub fn stop(&self) -> bool { false }
}

impl Drop for AAudioHandle {
    fn drop(&mut self) {
        if !self.stream.is_null() {
            unsafe {
                (self.fn_request_stop)(self.stream);
                (self.fn_close)(self.stream);
            }
            self.stream = ptr::null_mut();
        }
    }
}
