use core::sync::atomic::{AtomicU32, AtomicU64, Ordering};

pub const FLAG_VALID: u32 = 1 << 0;
pub const FLAG_VIRTUAL: u32 = 1 << 1;
pub const FLAG_STALE: u32 = 1 << 2;
pub const FLAG_UNSUPPORTED: u32 = 1 << 3;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SensorSnapshot {
    pub value: f32,
    pub timestamp_ms: u64,
    pub flags: u32,
}

/// Safe lock-free SeqLock slot (`#![forbid(unsafe_code)]`, zero heap).
pub struct AtomicSensorSlot {
    seq: AtomicU32,
    value_bits: AtomicU32,
    timestamp_ms: AtomicU64,
    flags: AtomicU32,
}

impl AtomicSensorSlot {
    pub const fn new() -> Self {
        Self {
            seq: AtomicU32::new(0),
            value_bits: AtomicU32::new(0),
            timestamp_ms: AtomicU64::new(0),
            flags: AtomicU32::new(0),
        }
    }

    pub fn write(&self, value: f32, timestamp_ms: u64, flags: u32) {
        let s = self.seq.load(Ordering::Relaxed);
        self.seq.store(s.wrapping_add(1), Ordering::Release);
        self.value_bits.store(value.to_bits(), Ordering::Relaxed);
        self.timestamp_ms.store(timestamp_ms, Ordering::Relaxed);
        self.flags.store(flags, Ordering::Relaxed);
        self.seq.store(s.wrapping_add(2), Ordering::Release);
    }

    pub fn read(&self) -> Option<SensorSnapshot> {
        for _ in 0..8 {
            let s1 = self.seq.load(Ordering::Acquire);
            if s1 & 1 == 1 {
                core::hint::spin_loop();
                continue;
            }
            let bits = self.value_bits.load(Ordering::Relaxed);
            let ts = self.timestamp_ms.load(Ordering::Relaxed);
            let flags = self.flags.load(Ordering::Relaxed);
            core::sync::atomic::fence(Ordering::Acquire);
            let s2 = self.seq.load(Ordering::Relaxed);
            if s1 == s2 {
                if (flags & FLAG_VALID) == 0 {
                    return None;
                }
                return Some(SensorSnapshot {
                    value: f32::from_bits(bits),
                    timestamp_ms: ts,
                    flags,
                });
            }
        }
        None
    }
}

impl Default for AtomicSensorSlot {
    fn default() -> Self {
        Self::new()
    }
}

/// Fixed-capacity Last Value Cache storing up to `N` concurrent live sensors.
pub struct SensorTable<const N: usize> {
    slots: [AtomicSensorSlot; N],
}

impl<const N: usize> Default for SensorTable<N> {
    fn default() -> Self {
        Self::new()
    }
}

impl<const N: usize> SensorTable<N> {
    pub const fn new() -> Self {
        Self {
            slots: [const { AtomicSensorSlot::new() }; N],
        }
    }

    #[inline]
    pub fn write(&self, sensor_id: u16, value: f32, timestamp_ms: u64, flags: u32) {
        let idx = usize::from(sensor_id);
        if idx < N {
            self.slots[idx].write(value, timestamp_ms, flags);
        }
    }

    #[inline]
    pub fn read(&self, sensor_id: u16) -> Option<SensorSnapshot> {
        let idx = usize::from(sensor_id);
        if idx < N {
            self.slots[idx].read()
        } else {
            None
        }
    }
}

/// Fixed-size shared variable bank supporting Car Scanner's `SetVar`, `SetVarOnce`, and `GetVar`.
pub struct SharedVarBank<const VARS: usize> {
    values: [f32; VARS],
    initialized: [bool; VARS],
}

impl<const VARS: usize> Default for SharedVarBank<VARS> {
    fn default() -> Self {
        Self::new()
    }
}

impl<const VARS: usize> SharedVarBank<VARS> {
    pub const fn new() -> Self {
        Self {
            values: [0.0; VARS],
            initialized: [false; VARS],
        }
    }

    pub fn set_var(&mut self, slot: u8, val: f32) {
        let idx = usize::from(slot);
        if idx < VARS {
            self.values[idx] = val;
            self.initialized[idx] = true;
        }
    }

    pub fn set_var_once(&mut self, slot: u8, val: f32) {
        let idx = usize::from(slot);
        if idx < VARS && !self.initialized[idx] {
            self.values[idx] = val;
            self.initialized[idx] = true;
        }
    }

    pub fn get_var(&self, slot: u8, default: f32) -> f32 {
        let idx = usize::from(slot);
        if idx < VARS && self.initialized[idx] {
            self.values[idx]
        } else {
            default
        }
    }
}
