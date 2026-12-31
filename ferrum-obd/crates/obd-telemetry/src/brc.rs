//! Byte-exact Car Scanner `.BRC` v2 binary reader & writer (Whitepaper §11.1.2).

use std::collections::HashMap;
use std::io::{self, Read, Write};

pub const BRC_MAGIC: &str = "CARSCANNERRECORD";
pub const BRC_VERSION: u32 = 2;
pub const MARKER_SENSOR_DEF: u32 = 0x00D5_6190;
pub const MARKER_DATA_POINT: u32 = 0x0127_4350;
pub const MARKER_GPS_DATA: u32 = 0x1F76_FB5C;
/// .NET DateTime ticks at 1970-01-01T00:00:00Z
pub const DOTNET_TICKS_UNIX_EPOCH: i64 = 621_355_968_000_000_000;

#[derive(Debug, Clone, PartialEq)]
pub struct BrcHeader {
    pub version: u32,
    pub vin: String,
    pub car_name: String,
    pub profile: String,
    pub adapter: String,
    pub start_ticks: i64,
}

impl BrcHeader {
    pub fn start_unix_ms(&self) -> i64 {
        (self.start_ticks - DOTNET_TICKS_UNIX_EPOCH) / 10_000
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct BrcSensorDef {
    pub sensor_id: u32,
    pub full_name: String,
    pub short_name: String,
    pub unit_id: u32,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum BrcEventRef<'a> {
    SensorDef {
        sensor_id: u32,
        full_name: &'a str,
        short_name: &'a str,
        unit_id: u32,
    },
    DataPoint {
        rel_time_sec: f64,
        sensor_id: u32,
        value: f64,
    },
    GpsData {
        rel_time_sec: f64,
        latitude: f64,
        longitude: f64,
    },
}

fn write_7bit_str<W: Write>(w: &mut W, s: &str) -> io::Result<()> {
    let bytes = s.as_bytes();
    let mut len = bytes.len();
    loop {
        let mut byte = (len & 0x7F) as u8;
        len >>= 7;
        if len != 0 {
            byte |= 0x80;
        }
        w.write_all(&[byte])?;
        if len == 0 {
            break;
        }
    }
    w.write_all(bytes)
}

/// Zero-alloc streaming writer for Car Scanner `.BRC` v2 files.
pub struct BrcWriter<W: Write> {
    writer: W,
}

impl<W: Write> BrcWriter<W> {
    pub fn create(mut writer: W, header: &BrcHeader) -> io::Result<Self> {
        write_7bit_str(&mut writer, BRC_MAGIC)?;
        writer.write_all(&header.version.to_le_bytes())?;
        write_7bit_str(&mut writer, &header.vin)?;
        write_7bit_str(&mut writer, &header.car_name)?;
        write_7bit_str(&mut writer, &header.profile)?;
        write_7bit_str(&mut writer, &header.adapter)?;
        writer.write_all(&header.start_ticks.to_le_bytes())?;
        Ok(Self { writer })
    }

    pub fn write_sensor_def(
        &mut self,
        sensor_id: u32,
        full_name: &str,
        short_name: &str,
        unit_id: u32,
    ) -> io::Result<()> {
        self.writer.write_all(&MARKER_SENSOR_DEF.to_le_bytes())?;
        self.writer.write_all(&sensor_id.to_le_bytes())?;
        write_7bit_str(&mut self.writer, full_name)?;
        write_7bit_str(&mut self.writer, short_name)?;
        self.writer.write_all(&unit_id.to_le_bytes())
    }

    pub fn write_data_point(
        &mut self,
        rel_time_sec: f64,
        sensor_id: u32,
        value: f64,
    ) -> io::Result<()> {
        let mut frame = [0u8; 24];
        frame[0..4].copy_from_slice(&MARKER_DATA_POINT.to_le_bytes());
        frame[4..12].copy_from_slice(&rel_time_sec.to_le_bytes());
        frame[12..16].copy_from_slice(&sensor_id.to_le_bytes());
        frame[16..24].copy_from_slice(&value.to_le_bytes());
        self.writer.write_all(&frame)
    }

    pub fn write_gps(
        &mut self,
        rel_time_sec: f64,
        latitude: f64,
        longitude: f64,
    ) -> io::Result<()> {
        let mut frame = [0u8; 28];
        frame[0..4].copy_from_slice(&MARKER_GPS_DATA.to_le_bytes());
        frame[4..12].copy_from_slice(&rel_time_sec.to_le_bytes());
        frame[12..20].copy_from_slice(&latitude.to_le_bytes());
        frame[20..28].copy_from_slice(&longitude.to_le_bytes());
        self.writer.write_all(&frame)
    }

    pub fn flush(&mut self) -> io::Result<()> {
        self.writer.flush()
    }

    pub fn into_inner(self) -> W {
        self.writer
    }
}

#[derive(Debug, Default)]
pub struct BrcSummary {
    pub header: Option<BrcHeader>,
    pub sensors: HashMap<u32, BrcSensorDef>,
    pub data_points: u64,
    pub gps_points: u64,
    pub min_rel_sec: f64,
    pub max_rel_sec: f64,
    pub resync_skips: u64,
}

fn read_7bit_str_from_slice(buf: &[u8], pos: &mut usize) -> Option<String> {
    let mut len = 0usize;
    let mut shift = 0u32;
    while *pos < buf.len() {
        let b = buf[*pos];
        *pos += 1;
        len |= usize::from(b & 0x7F) << shift;
        if (b & 0x80) == 0 {
            break;
        }
        shift += 7;
        if shift >= 28 {
            return None;
        }
    }
    if *pos + len > buf.len() {
        return None;
    }
    let s = String::from_utf8_lossy(&buf[*pos..*pos + len]).into_owned();
    *pos += len;
    Some(s)
}

/// Streams a `.BRC` v2 file in constant memory (`64 KB` sliding buffer) without loading the entire file onto the heap.
pub fn inspect_brc_stream<R: Read>(mut reader: R) -> io::Result<BrcSummary> {
    let mut buf = vec![0u8; 65_536];
    let mut filled = 0usize;
    let mut eof = false;

    while filled < 4096 && !eof {
        let n = reader.read(&mut buf[filled..])?;
        if n == 0 {
            eof = true;
        } else {
            filled += n;
        }
    }

    let mut pos = 0usize;
    let magic = read_7bit_str_from_slice(&buf[..filled], &mut pos)
        .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "missing BRC magic"))?;
    if !magic.contains(BRC_MAGIC) {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "invalid CARSCANNERRECORD magic",
        ));
    }
    if pos + 4 > filled {
        return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "missing version"));
    }
    let version = u32::from_le_bytes(buf[pos..pos + 4].try_into().unwrap());
    pos += 4;
    let vin = read_7bit_str_from_slice(&buf[..filled], &mut pos).unwrap_or_default();
    let car_name = read_7bit_str_from_slice(&buf[..filled], &mut pos).unwrap_or_default();
    let profile = read_7bit_str_from_slice(&buf[..filled], &mut pos).unwrap_or_default();
    let adapter = read_7bit_str_from_slice(&buf[..filled], &mut pos).unwrap_or_default();
    if pos + 8 > filled {
        return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "missing ticks"));
    }
    let start_ticks = i64::from_le_bytes(buf[pos..pos + 8].try_into().unwrap());
    pos += 8;

    let mut summary = BrcSummary {
        header: Some(BrcHeader {
            version,
            vin,
            car_name,
            profile,
            adapter,
            start_ticks,
        }),
        min_rel_sec: f64::INFINITY,
        max_rel_sec: 0.0,
        ..Default::default()
    };

    loop {
        // Keep at least 1024 bytes buffered ahead unless at EOF
        if filled - pos < 1024 && !eof {
            let remain = filled - pos;
            buf.copy_within(pos..filled, 0);
            pos = 0;
            filled = remain;
            while filled < buf.len() && !eof {
                let n = reader.read(&mut buf[filled..])?;
                if n == 0 {
                    eof = true;
                } else {
                    filled += n;
                }
            }
        }

        if pos + 4 > filled {
            break;
        }
        let marker = u32::from_le_bytes(buf[pos..pos + 4].try_into().unwrap());
        match marker {
            MARKER_SENSOR_DEF => {
                let mut cur = pos + 4;
                if cur + 4 > filled {
                    break;
                }
                let sensor_id = u32::from_le_bytes(buf[cur..cur + 4].try_into().unwrap());
                cur += 4;
                let Some(full_name) = read_7bit_str_from_slice(&buf[..filled], &mut cur) else {
                    pos += 1;
                    summary.resync_skips += 1;
                    continue;
                };
                let Some(short_name) = read_7bit_str_from_slice(&buf[..filled], &mut cur) else {
                    pos += 1;
                    summary.resync_skips += 1;
                    continue;
                };
                if cur + 4 > filled {
                    break;
                }
                let unit_id = u32::from_le_bytes(buf[cur..cur + 4].try_into().unwrap());
                cur += 4;
                summary.sensors.insert(
                    sensor_id,
                    BrcSensorDef {
                        sensor_id,
                        full_name,
                        short_name,
                        unit_id,
                    },
                );
                pos = cur;
            }
            MARKER_DATA_POINT => {
                if pos + 24 > filled {
                    break;
                }
                let rel_time_sec =
                    f64::from_le_bytes(buf[pos + 4..pos + 12].try_into().unwrap());
                let _sid = u32::from_le_bytes(buf[pos + 12..pos + 16].try_into().unwrap());
                let _val = f64::from_le_bytes(buf[pos + 16..pos + 24].try_into().unwrap());
                summary.data_points += 1;
                if rel_time_sec.is_finite() && rel_time_sec >= 0.0 {
                    summary.min_rel_sec = summary.min_rel_sec.min(rel_time_sec);
                    summary.max_rel_sec = summary.max_rel_sec.max(rel_time_sec);
                }
                pos += 24;
            }
            MARKER_GPS_DATA => {
                if pos + 28 > filled {
                    break;
                }
                let rel_time_sec =
                    f64::from_le_bytes(buf[pos + 4..pos + 12].try_into().unwrap());
                let lat = f64::from_le_bytes(buf[pos + 12..pos + 20].try_into().unwrap());
                let lon = f64::from_le_bytes(buf[pos + 20..pos + 28].try_into().unwrap());
                if lat != 0.0 || lon != 0.0 {
                    summary.gps_points += 1;
                }
                if rel_time_sec.is_finite() && rel_time_sec >= 0.0 {
                    summary.min_rel_sec = summary.min_rel_sec.min(rel_time_sec);
                    summary.max_rel_sec = summary.max_rel_sec.max(rel_time_sec);
                }
                pos += 28;
            }
            _ => {
                pos += 1;
                summary.resync_skips += 1;
            }
        }
    }

    Ok(summary)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::Path;

    #[test]
    fn roundtrip_brc_v2_binary() {
        let mut bytes = Vec::new();
        let hdr = BrcHeader {
            version: BRC_VERSION,
            vin: "93YBSR7RHCJ923018".into(),
            car_name: "Sandero".into(),
            profile: "Renault/Dacia 1.0 B4D".into(),
            adapter: "FerrumOBD".into(),
            start_ticks: DOTNET_TICKS_UNIX_EPOCH + 1_700_000_000_000 * 10_000,
        };
        let mut w = BrcWriter::create(&mut bytes, &hdr).unwrap();
        w.write_sensor_def(0x0C, "Engine RPM", "RPM", 6).unwrap();
        w.write_data_point(0.25, 0x0C, 820.0).unwrap();
        w.write_gps(0.30, -23.55052, -46.633308).unwrap();
        w.flush().unwrap();

        let summary = inspect_brc_stream(std::io::Cursor::new(&bytes)).unwrap();
        let parsed_hdr = summary.header.unwrap();
        assert_eq!(parsed_hdr.vin, "93YBSR7RHCJ923018");
        assert_eq!(summary.sensors.len(), 1);
        assert_eq!(summary.data_points, 1);
        assert_eq!(summary.gps_points, 1);
    }

    #[test]
    fn parses_real_repo_sample_brc_header_and_stream() {
        // Locate `2018-10-15 08-01-45.brc` at repo root relative to CARGO_MANIFEST_DIR
        let sample_path = Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("..")
            .join("..")
            .join("..")
            .join("2018-10-15 08-01-45.brc");
        if !sample_path.exists() {
            return;
        }
        let file = std::fs::File::open(sample_path).unwrap();
        let limited = io::Read::take(file, 65_536);
        let summary = inspect_brc_stream(limited).unwrap();
        let hdr = summary.header.unwrap();
        assert_eq!(hdr.vin, "93YBSR7RHCJ923018");
        assert!(hdr.profile.contains("Sandero II"));
        assert!(!summary.sensors.is_empty());
        assert!(summary.gps_points > 0);
    }
}
