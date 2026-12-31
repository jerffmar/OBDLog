use crate::hex::HEX_LUT;
use crate::ProtocolError;

const WS: u8 = 0xFE;
const INV: u8 = 0xFF;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BusFraming {
    CanIsoTp11Bit,
    CanIsoTp29Bit,
    KlineKwp2000,
    LegacyIso9141OrJ1850,
}

fn decode_hex_bytes(line: &[u8], out: &mut [u8]) -> Result<usize, ProtocolError> {
    let mut len = 0usize;
    let mut hi: Option<u8> = None;
    for &b in line {
        let v = HEX_LUT[b as usize];
        if v == WS {
            continue;
        }
        if v == INV {
            return Err(ProtocolError::InvalidHex);
        }
        match hi {
            None => hi = Some(v),
            Some(h) => {
                if len >= out.len() {
                    return Err(ProtocolError::BufferTooSmall);
                }
                out[len] = (h << 4) | v;
                len += 1;
                hi = None;
            }
        }
    }
    if hi.is_some() {
        return Err(ProtocolError::InvalidHex);
    }
    Ok(len)
}

/// Parses one K-Line (ISO 14230-2 KWP2000 / ISO 9141-2) or J1850 line with `ATH1` enabled.
/// Strips the 3-byte header (or 4-byte extended KWP header) + trailing checksum byte,
/// returning `(src_ecu_addr, sdu_len)` written into `out_sdu` with 0 heap allocations.
pub fn parse_kline_frame(
    line: &[u8],
    framing: BusFraming,
    scratch: &mut [u8; 264],
    out_sdu: &mut [u8],
) -> Result<(u8, usize), ProtocolError> {
    let byte_len = decode_hex_bytes(line, scratch)?;
    if byte_len < 5 {
        return Err(ProtocolError::InvalidFrame);
    }

    let fmt = scratch[0];
    let src_ecu = scratch[2];
    let cs_expected = scratch[byte_len - 1];
    let cs_actual = scratch[..byte_len - 1]
        .iter()
        .fold(0u8, |acc, &b| acc.wrapping_add(b));

    match framing {
        BusFraming::KlineKwp2000 => {
            if cs_actual != cs_expected {
                return Err(ProtocolError::ChecksumMismatch);
            }
            let sdu_slice = if (fmt & 0xC0) != 0 {
                let len_in_fmt = usize::from(fmt & 0x3F);
                if len_in_fmt > 0 {
                    let end = 3 + len_in_fmt;
                    if end != byte_len - 1 {
                        return Err(ProtocolError::InvalidFrame);
                    }
                    &scratch[3..end]
                } else {
                    if byte_len < 6 {
                        return Err(ProtocolError::InvalidFrame);
                    }
                    let explicit_len = usize::from(scratch[3]);
                    let end = 4 + explicit_len;
                    if explicit_len == 0 || end != byte_len - 1 {
                        return Err(ProtocolError::InvalidFrame);
                    }
                    &scratch[4..end]
                }
            } else {
                // Header without embedded length (e.g. 0x00 tgt src len_byte ...) or legacy fallback
                &scratch[3..byte_len - 1]
            };

            if sdu_slice.is_empty() || sdu_slice.len() > out_sdu.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            out_sdu[..sdu_slice.len()].copy_from_slice(sdu_slice);
            Ok((src_ecu, sdu_slice.len()))
        }
        BusFraming::LegacyIso9141OrJ1850 => {
            // ISO 9141-2 always uses sum-mod-256 checksum; J1850 uses CRC-8 (skip mod-256 check if J1850 fmt)
            let is_iso9141 = matches!(fmt, 0x48 | 0x68 | 0x80..=0xFF);
            if is_iso9141 && cs_actual != cs_expected {
                return Err(ProtocolError::ChecksumMismatch);
            }
            let sdu_slice = &scratch[3..byte_len - 1];
            if sdu_slice.is_empty() || sdu_slice.len() > out_sdu.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            out_sdu[..sdu_slice.len()].copy_from_slice(sdu_slice);
            Ok((src_ecu, sdu_slice.len()))
        }
        BusFraming::CanIsoTp11Bit | BusFraming::CanIsoTp29Bit => Err(ProtocolError::InvalidFrame),
    }
}

/// Zero-heap accumulator for multi-line K-Line responses (such as Mode `09 02` 5-frame VIN).
pub struct KlineMultiLineAssembler {
    buf: [u8; 256],
    len: usize,
    src_ecu: u8,
}

impl Default for KlineMultiLineAssembler {
    fn default() -> Self {
        Self::new()
    }
}

impl KlineMultiLineAssembler {
    pub const fn new() -> Self {
        Self {
            buf: [0u8; 256],
            len: 0,
            src_ecu: 0,
        }
    }

    pub fn reset(&mut self) {
        self.len = 0;
        self.src_ecu = 0;
    }

    pub fn push_sdu(&mut self, src_ecu: u8, sdu: &[u8]) -> Result<(), ProtocolError> {
        if self.len == 0 {
            self.src_ecu = src_ecu;
            if sdu.len() > self.buf.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            self.buf[..sdu.len()].copy_from_slice(sdu);
            self.len = sdu.len();
            return Ok(());
        }
        // Multi-line Mode 09 02 K-Line response repeats `49 02 <frame_idx> <4 data bytes>`
        if sdu.len() >= 4 && self.len >= 3 && sdu[0] == 0x49 && sdu[1] == self.buf[1] {
            let chunk = &sdu[3..];
            if self.len + chunk.len() > self.buf.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            self.buf[self.len..self.len + chunk.len()].copy_from_slice(chunk);
            self.len += chunk.len();
            Ok(())
        } else {
            // Replace with latest SDU if not a continuation line
            if sdu.len() > self.buf.len() {
                return Err(ProtocolError::BufferTooSmall);
            }
            self.buf[..sdu.len()].copy_from_slice(sdu);
            self.len = sdu.len();
            self.src_ecu = src_ecu;
            Ok(())
        }
    }

    pub fn sdu(&self) -> Option<(u8, &[u8])> {
        if self.len == 0 {
            None
        } else {
            Some((self.src_ecu, &self.buf[..self.len]))
        }
    }

    pub fn last_sdu(&self) -> &[u8] {
        &self.buf[..self.len]
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_renault_ems3132_kwp2000_frames_and_rejects_bad_checksum() {
        let mut scratch = [0u8; 264];
        let mut out = [0u8; 256];

        // 84 F1 7A 41 0C 0C 9C -> sum = 0x2E4 -> 0xE4
        let (src, len) = parse_kline_frame(
            b"84F17A410C0C9CE4",
            BusFraming::KlineKwp2000,
            &mut scratch,
            &mut out,
        )
        .unwrap();
        assert_eq!(src, 0x7A);
        assert_eq!(&out[..len], &[0x41, 0x0C, 0x0C, 0x9C]);

        // Extended length byte (`0x80` format -> explicit len byte `0x09`)
        // 80 F1 7A 09 61 A0 0D 48 24 81 01 54 1C -> sum = 0x460 -> 0x60
        let (src2, len2) = parse_kline_frame(
            b"80 F1 7A 09 61 A0 0D 48 24 81 01 54 1C 60",
            BusFraming::KlineKwp2000,
            &mut scratch,
            &mut out,
        )
        .unwrap();
        assert_eq!(src2, 0x7A);
        assert_eq!(len2, 9);
        assert_eq!(&out[..2], &[0x61, 0xA0]);

        // Corrupt checksum
        let err = parse_kline_frame(
            b"84F17A410C0C9CE5",
            BusFraming::KlineKwp2000,
            &mut scratch,
            &mut out,
        )
        .unwrap_err();
        assert_eq!(err, ProtocolError::ChecksumMismatch);

        // ISO 9141-2 frame: 48 6B 10 41 0C 0C 9C -> sum = 0x48+0x6B+0x10+0x41+0x0C+0x0C+0x9C = 0x1B8 -> 0xB8
        let (src3, len3) = parse_kline_frame(
            b"48 6B 10 41 0C 0C 9C B8",
            BusFraming::LegacyIso9141OrJ1850,
            &mut scratch,
            &mut out,
        )
        .unwrap();
        assert_eq!(src3, 0x10);
        assert_eq!(&out[..len3], &[0x41, 0x0C, 0x0C, 0x9C]);
    }
}
