//! Stable C-ABI plugin contract inspired by AndrOBD for dynamic `.so`/`.dll` extensions
//! without Binder/AIDL IPC overhead.

use core::ffi::c_char;

pub const FERRUM_PLUGIN_ABI_VERSION: u32 = 1;

#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct RawPluginSample {
    pub timestamp_ms: u64,
    pub sensor_id: u16,
    pub flags: u16,
    pub value: f32,
}

#[repr(C)]
pub struct PluginVTable {
    pub abi_version: u32,
    pub name: *const c_char,
    pub init: extern "C" fn() -> i32,
    pub on_samples: extern "C" fn(ptr: *const RawPluginSample, len: usize),
    pub on_dtc: extern "C" fn(code_5bytes: *const u8),
    pub shutdown: extern "C" fn(),
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sample_abi_layout_is_16_bytes() {
        assert_eq!(core::mem::size_of::<RawPluginSample>(), 16);
        assert_eq!(FERRUM_PLUGIN_ABI_VERSION, 1);
    }
}
