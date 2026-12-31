use crate::ProtocolError;

const WS: u8 = 0xFE;
const INV: u8 = 0xFF;

/// Compile-time lookup table mapping ASCII bytes to hex nibbles (0..15), whitespace (0xFE), or invalid (0xFF).
pub static HEX_LUT: [u8; 256] = {
    let mut t = [INV; 256];
    let mut i = 0u8;
    loop {
        match i {
            b'0'..=b'9' => t[i as usize] = i - b'0',
            b'A'..=b'F' => t[i as usize] = i - b'A' + 10,
            b'a'..=b'f' => t[i as usize] = i - b'a' + 10,
            b' ' | b'\t' => t[i as usize] = WS,
            _ => {}
        }
        if i == 255 {
            break;
        }
        i += 1;
    }
    t
};

const HEX_UPPER: &[u8; 16] = b"0123456789ABCDEF";

#[inline]
pub const fn encode_hex_byte(b: u8) -> [u8; 2] {
    [
        HEX_UPPER[((b >> 4) & 0x0F) as usize],
        HEX_UPPER[(b & 0x0F) as usize],
    ]
}

/// Formats an OBD/UDS binary PDU into an ASCII-Hex ELM327 command with optional expected-line hint (`010C1\r`).
pub fn format_obd_cmd(
    pdu: &[u8],
    expected_lines: Option<u8>,
    out: &mut [u8; 32],
) -> Result<usize, ProtocolError> {
    let hint_len = usize::from(matches!(expected_lines, Some(1..=15)));
    let needed = pdu.len() * 2 + hint_len + 1;
    if needed > out.len() {
        return Err(ProtocolError::BufferTooSmall);
    }
    let mut pos = 0usize;
    for &b in pdu {
        let pair = encode_hex_byte(b);
        out[pos] = pair[0];
        out[pos + 1] = pair[1];
        pos += 2;
    }
    if let Some(n @ 1..=15) = expected_lines {
        out[pos] = HEX_UPPER[n as usize];
        pos += 1;
    }
    out[pos] = b'\r';
    pos += 1;
    Ok(pos)
}

/// Parses an ELM327 line with `ATH1` enabled (with or without spaces):
/// - 11-bit CAN header: 3 hex chars (e.g. `7E804410C1A98` or `7E8 04 41 0C 1A 98`)
/// - 29-bit CAN header: 8 hex chars (e.g. `18DAF11004410C1A98`)
/// Returns `(can_id, payload_byte_len)` written into `out_bytes` with zero heap allocations.
pub fn parse_elm_hex_line(
    line: &[u8],
    extended_hdr: bool,
    out_bytes: &mut [u8],
) -> Result<(u32, usize), ProtocolError> {
    let hdr_nibbles = if extended_hdr { 8 } else { 3 };
    let mut idx = 0usize;
    let mut can_id = 0u32;
    let mut hdr_count = 0usize;

    while idx < line.len() && hdr_count < hdr_nibbles {
        let v = HEX_LUT[line[idx] as usize];
        idx += 1;
        if v == WS {
            continue;
        }
        if v == INV {
            return Err(ProtocolError::InvalidHex);
        }
        can_id = (can_id << 4) | u32::from(v);
        hdr_count += 1;
    }

    if hdr_count < hdr_nibbles {
        return Err(ProtocolError::InvalidFrame);
    }

    let mut byte_len = 0usize;
    let mut hi: Option<u8> = None;

    while idx < line.len() {
        let v = HEX_LUT[line[idx] as usize];
        idx += 1;
        if v == WS {
            continue;
        }
        if v == INV {
            return Err(ProtocolError::InvalidHex);
        }
        match hi {
            None => hi = Some(v),
            Some(h) => {
                if byte_len >= out_bytes.len() {
                    return Err(ProtocolError::BufferTooSmall);
                }
                out_bytes[byte_len] = (h << 4) | v;
                byte_len += 1;
                hi = None;
            }
        }
    }

    if hi.is_some() {
        return Err(ProtocolError::InvalidHex);
    }

    Ok((can_id, byte_len))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_11bit_compact_and_spaced_lines() {
        let mut out = [0u8; 16];
        let (id1, len1) = parse_elm_hex_line(b"7E804410C1A98", false, &mut out).unwrap();
        assert_eq!(id1, 0x7E8);
        assert_eq!(&out[..len1], &[0x04, 0x41, 0x0C, 0x1A, 0x98]);

        let (id2, len2) = parse_elm_hex_line(b"7E8 04 41 0C 1A 98", false, &mut out).unwrap();
        assert_eq!(id2, 0x7E8);
        assert_eq!(&out[..len2], &[0x04, 0x41, 0x0C, 0x1A, 0x98]);
    }

    #[test]
    fn parses_29bit_header_line() {
        let mut out = [0u8; 16];
        let (id, len) = parse_elm_hex_line(b"18DAF110034100BE", true, &mut out).unwrap();
        assert_eq!(id, 0x18DAF110);
        assert_eq!(&out[..len], &[0x03, 0x41, 0x00, 0xBE]);
    }

    #[test]
    fn formats_command_with_expected_line_hint() {
        let mut cmd = [0u8; 32];
        let n = format_obd_cmd(&[0x01, 0x0C], Some(1), &mut cmd).unwrap();
        assert_eq!(&cmd[..n], b"010C1\r");
    }
}
