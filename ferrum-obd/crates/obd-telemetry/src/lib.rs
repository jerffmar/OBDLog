//! Telemetry ring buffer with backpressure decimation, CRC32 `.tlog` spooling,
//! VictoriaMetrics Line Protocol, Car Scanner `.BRC v2` streaming reader/writer,
//! and native `AutoMetrics / OBDLog` upload & batch sync formatters.

pub mod brc;
pub mod obdlog_sync;

use core::fmt::Write as _;

#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct TelemetrySample {
    pub timestamp_ms: u64,
    pub sensor_id: u16,
    pub flags: u16,
    pub value: f32,
}

const _: () = assert!(core::mem::size_of::<TelemetrySample>() == 16);

/// Zero-heap ring buffer with backpressure tracking and drop-oldest policy when I/O stalls.
pub struct FixedSampleRing<const CAP: usize> {
    buf: [TelemetrySample; CAP],
    head: usize,
    tail: usize,
    len: usize,
    pub total_pushed: u64,
    pub dropped_backpressure: u64,
}

impl<const CAP: usize> Default for FixedSampleRing<CAP> {
    fn default() -> Self {
        Self::new()
    }
}

impl<const CAP: usize> FixedSampleRing<CAP> {
    pub const fn new() -> Self {
        Self {
            buf: [TelemetrySample {
                timestamp_ms: 0,
                sensor_id: 0,
                flags: 0,
                value: 0.0,
            }; CAP],
            head: 0,
            tail: 0,
            len: 0,
            total_pushed: 0,
            dropped_backpressure: 0,
        }
    }

    pub fn len(&self) -> usize {
        self.len
    }

    pub fn is_empty(&self) -> bool {
        self.len == 0
    }

    pub fn push_drop_oldest(&mut self, sample: TelemetrySample) {
        self.total_pushed += 1;
        if self.len == CAP {
            self.head = (self.head + 1) % CAP;
            self.len -= 1;
            self.dropped_backpressure += 1;
        }
        self.buf[self.tail] = sample;
        self.tail = (self.tail + 1) % CAP;
        self.len += 1;
    }

    pub fn pop(&mut self) -> Option<TelemetrySample> {
        if self.len == 0 {
            return None;
        }
        let s = self.buf[self.head];
        self.head = (self.head + 1) % CAP;
        self.len -= 1;
        Some(s)
    }
}

/// Binary `.tlog` spooler writing CRC32-protected blocks (`b"FOBD"` + `count: u16` + `crc32: u32` + samples).
pub struct BinarySpoolWriter<W: std::io::Write> {
    writer: W,
    block_buf: [u8; 4096],
    count: usize,
}

impl<W: std::io::Write> BinarySpoolWriter<W> {
    pub fn new(writer: W) -> Self {
        Self {
            writer,
            block_buf: [0u8; 4096],
            count: 0,
        }
    }

    pub fn write_sample(&mut self, sample: &TelemetrySample) -> std::io::Result<()> {
        const HEADER_LEN: usize = 10; // "FOBD" (4) + count (2) + crc32 (4)
        const MAX_SAMPLES: usize = (4096 - HEADER_LEN) / 16;
        if self.count >= MAX_SAMPLES {
            self.flush_block()?;
        }
        let off = HEADER_LEN + self.count * 16;
        self.block_buf[off..off + 8].copy_from_slice(&sample.timestamp_ms.to_le_bytes());
        self.block_buf[off + 8..off + 10].copy_from_slice(&sample.sensor_id.to_le_bytes());
        self.block_buf[off + 10..off + 12].copy_from_slice(&sample.flags.to_le_bytes());
        self.block_buf[off + 12..off + 16].copy_from_slice(&sample.value.to_le_bytes());
        self.count += 1;
        Ok(())
    }

    pub fn flush_block(&mut self) -> std::io::Result<()> {
        if self.count == 0 {
            return Ok(());
        }
        const HEADER_LEN: usize = 10;
        let payload_end = HEADER_LEN + self.count * 16;
        let crc = crc32fast::hash(&self.block_buf[HEADER_LEN..payload_end]);

        self.block_buf[..4].copy_from_slice(b"FOBD");
        self.block_buf[4..6].copy_from_slice(&(self.count as u16).to_le_bytes());
        self.block_buf[6..10].copy_from_slice(&crc.to_le_bytes());
        self.writer.write_all(&self.block_buf[..payload_end])?;
        self.writer.flush()?;
        self.count = 0;
        Ok(())
    }

    pub fn into_inner(mut self) -> std::io::Result<W> {
        self.flush_block()?;
        Ok(self.writer)
    }
}

/// Verifies and counts valid `.tlog` blocks in a slice.
pub fn verify_tlog_blocks(bytes: &[u8]) -> Result<usize, &'static str> {
    let mut pos = 0usize;
    let mut total_samples = 0usize;
    while pos < bytes.len() {
        if pos + 10 > bytes.len() {
            return Err("truncated tlog block header");
        }
        if &bytes[pos..pos + 4] != b"FOBD" {
            return Err("invalid tlog magic");
        }
        let count = u16::from_le_bytes([bytes[pos + 4], bytes[pos + 5]]) as usize;
        let expected_crc = u32::from_le_bytes([
            bytes[pos + 6],
            bytes[pos + 7],
            bytes[pos + 8],
            bytes[pos + 9],
        ]);
        let payload_start = pos + 10;
        let payload_end = payload_start + count * 16;
        if payload_end > bytes.len() {
            return Err("truncated tlog payload");
        }
        let actual_crc = crc32fast::hash(&bytes[payload_start..payload_end]);
        if actual_crc != expected_crc {
            return Err("tlog CRC32 mismatch");
        }
        total_samples += count;
        pos = payload_end;
    }
    Ok(total_samples)
}

/// Formats a batch of samples into VictoriaMetrics / InfluxDB Line Protocol reusing `out`.
pub fn format_influx_line_batch(
    vehicle_id: &str,
    samples: &[TelemetrySample],
    out: &mut String,
) {
    out.clear();
    for s in samples {
        let _ = writeln!(
            out,
            "obd_sensor,veh={vehicle_id},sid={:#06x} value={:.4} {}",
            s.sensor_id,
            s.value,
            s.timestamp_ms.saturating_mul(1_000_000)
        );
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ring_backpressure_and_tlog_crc_roundtrip() {
        let mut ring = FixedSampleRing::<2>::new();
        ring.push_drop_oldest(TelemetrySample {
            timestamp_ms: 1,
            sensor_id: 0x0C,
            flags: 1,
            value: 800.0,
        });
        ring.push_drop_oldest(TelemetrySample {
            timestamp_ms: 2,
            sensor_id: 0x0D,
            flags: 1,
            value: 40.0,
        });
        ring.push_drop_oldest(TelemetrySample {
            timestamp_ms: 3,
            sensor_id: 0x05,
            flags: 1,
            value: 90.0,
        });
        assert_eq!(ring.dropped_backpressure, 1);

        let mut buf = Vec::new();
        let mut writer = BinarySpoolWriter::new(&mut buf);
        while let Some(s) = ring.pop() {
            writer.write_sample(&s).unwrap();
        }
        writer.flush_block().unwrap();
        assert_eq!(verify_tlog_blocks(&buf).unwrap(), 2);
    }
}
