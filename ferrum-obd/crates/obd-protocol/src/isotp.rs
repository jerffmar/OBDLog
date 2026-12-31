use crate::ProtocolError;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ReassemblyState {
    Idle,
    Collecting,
}

/// Zero-heap ISO 15765-2 (ISO-TP) reassembler supporting Single Frame, First Frame,
/// Consecutive Frames (with strict SN check), and optional CAN Extended Addressing (CEA).
pub struct IsoTpReassembler {
    buf: [u8; 4095],
    total_len: u16,
    cursor: u16,
    expected_sn: u8,
    rx_id: Option<u32>,
    state: ReassemblyState,
}

impl Default for IsoTpReassembler {
    fn default() -> Self {
        Self::new()
    }
}

impl IsoTpReassembler {
    pub const fn new() -> Self {
        Self {
            buf: [0u8; 4095],
            total_len: 0,
            cursor: 0,
            expected_sn: 0,
            rx_id: None,
            state: ReassemblyState::Idle,
        }
    }

    pub fn reset(&mut self) {
        self.total_len = 0;
        self.cursor = 0;
        self.expected_sn = 0;
        self.rx_id = None;
        self.state = ReassemblyState::Idle;
    }

    /// Feeds one CAN payload (up to 8 bytes) into the reassembler.
    /// When a complete SDU is assembled, returns `Ok(Some((rx_can_id, sdu_slice)))`.
    pub fn push_frame<'a>(
        &'a mut self,
        can_id: u32,
        raw_frame: &[u8],
        cea_prefix: Option<u8>,
    ) -> Result<Option<(u32, &'a [u8])>, ProtocolError> {
        let frame = match cea_prefix {
            Some(expected_ta) => {
                if raw_frame.is_empty() || raw_frame[0] != expected_ta {
                    return Ok(None);
                }
                &raw_frame[1..]
            }
            None => raw_frame,
        };

        if frame.is_empty() {
            return Err(ProtocolError::InvalidFrame);
        }

        let pci = frame[0];
        let pci_type = pci >> 4;

        match pci_type {
            // Single Frame (0x0N)
            0x0 => {
                self.reset();
                let dl = usize::from(pci & 0x0F);
                if dl == 0 || dl > 7 || frame.len() < 1 + dl {
                    return Err(ProtocolError::InvalidFrame);
                }
                self.buf[..dl].copy_from_slice(&frame[1..1 + dl]);
                self.total_len = dl as u16;
                Ok(Some((can_id, &self.buf[..dl])))
            }
            // First Frame (0x1N NN)
            0x1 => {
                if frame.len() < 3 {
                    self.reset();
                    return Err(ProtocolError::InvalidFrame);
                }
                let dl = (usize::from(pci & 0x0F) << 8) | usize::from(frame[1]);
                if dl < 7 || dl > self.buf.len() {
                    self.reset();
                    return Err(ProtocolError::IsoTpLengthOverflow);
                }
                let avail = frame.len() - 2;
                let copy_len = avail.min(dl);
                self.buf[..copy_len].copy_from_slice(&frame[2..2 + copy_len]);
                self.total_len = dl as u16;
                self.cursor = copy_len as u16;
                self.expected_sn = 1;
                self.rx_id = Some(can_id);
                self.state = ReassemblyState::Collecting;

                if self.cursor >= self.total_len {
                    let len = usize::from(self.total_len);
                    self.state = ReassemblyState::Idle;
                    Ok(Some((can_id, &self.buf[..len])))
                } else {
                    Ok(None)
                }
            }
            // Consecutive Frame (0x2N)
            0x2 => {
                if self.state != ReassemblyState::Collecting {
                    return Err(ProtocolError::InvalidFrame);
                }
                if self.rx_id != Some(can_id) {
                    // Interleaved frame from another ECU; ignore without corrupting active assembly.
                    return Ok(None);
                }
                let sn = pci & 0x0F;
                if sn != self.expected_sn {
                    let expected = self.expected_sn;
                    self.reset();
                    return Err(ProtocolError::IsoTpSequenceMismatch { expected, got: sn });
                }
                self.expected_sn = (self.expected_sn + 1) & 0x0F;

                let rem = usize::from(self.total_len - self.cursor);
                let avail = frame.len() - 1;
                let copy_len = avail.min(rem);
                let start = usize::from(self.cursor);
                self.buf[start..start + copy_len].copy_from_slice(&frame[1..1 + copy_len]);
                self.cursor += copy_len as u16;

                if self.cursor >= self.total_len {
                    let len = usize::from(self.total_len);
                    self.state = ReassemblyState::Idle;
                    Ok(Some((can_id, &self.buf[..len])))
                } else {
                    Ok(None)
                }
            }
            // Flow Control (0x3N) observed on bus -> ignore
            0x3 => Ok(None),
            _ => Err(ProtocolError::InvalidFrame),
        }
    }

    pub fn last_sdu(&self) -> &[u8] {
        &self.buf[..usize::from(self.total_len)]
    }
}

/// Strips the positive-response Service ID (`request_pdu[0] + 0x40`) and echoed PID/DID prefix
/// per Whitepaper §5.1, returning the pure payload bytes `A, B, C, ...`.
pub fn strip_service_echo<'a>(
    sdu: &'a [u8],
    request_pdu: &[u8],
) -> Result<&'a [u8], ProtocolError> {
    if sdu.is_empty() || request_pdu.is_empty() {
        return Err(ProtocolError::InvalidFrame);
    }

    // UDS / KWP Negative Response: 7F [SID] [NRC]
    if sdu[0] == 0x7F && sdu.len() >= 3 {
        let sid = sdu[1];
        let nrc = sdu[2];
        if matches!(nrc, 0x33 | 0x35 | 0x36) {
            return Err(ProtocolError::SecurityGatewayBlocked { sid, nrc });
        }
        return Err(ProtocolError::Elm(crate::ElmErrorKind::NegativeResponse {
            sid,
            nrc,
        }));
    }

    let expected_sid = request_pdu[0].wrapping_add(0x40);
    if sdu[0] != expected_sid {
        return Err(ProtocolError::ServiceMismatch {
            expected_sid,
            got_sid: sdu[0],
        });
    }

    let echo_len = request_pdu.len();
    if sdu.len() < echo_len {
        return Err(ProtocolError::InvalidFrame);
    }
    if echo_len > 1 && sdu[1..echo_len] != request_pdu[1..] {
        return Err(ProtocolError::InvalidFrame);
    }

    Ok(&sdu[echo_len..])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reassembles_vin_multiframe_isotp() {
        let mut iso = IsoTpReassembler::new();
        // VIN "93YBSR7RHCJ923018" -> 49 02 01 + 17 bytes = 20 bytes (0x14)
        assert!(iso
            .push_frame(0x7E8, &[0x10, 0x14, 0x49, 0x02, 0x01, b'9', b'3', b'Y'], None)
            .unwrap()
            .is_none());
        assert!(iso
            .push_frame(0x7E8, &[0x21, b'B', b'S', b'R', b'7', b'R', b'H', b'C'], None)
            .unwrap()
            .is_none());
        let (id, sdu) = iso
            .push_frame(0x7E8, &[0x22, b'J', b'9', b'2', b'3', b'0', b'1', b'8'], None)
            .unwrap()
            .unwrap();
        assert_eq!(id, 0x7E8);
        assert_eq!(sdu.len(), 20);
        let payload = strip_service_echo(sdu, &[0x09, 0x02]).unwrap();
        assert_eq!(&payload[1..], b"93YBSR7RHCJ923018");
    }

    #[test]
    fn rejects_sequence_mismatch() {
        let mut iso = IsoTpReassembler::new();
        iso.push_frame(0x7E8, &[0x10, 0x10, 0x62, 0xF4, 0x0C, 1, 2, 3], None)
            .unwrap();
        let err = iso
            .push_frame(0x7E8, &[0x22, 4, 5, 6, 7, 8, 9, 10], None)
            .unwrap_err();
        assert_eq!(err, ProtocolError::IsoTpSequenceMismatch { expected: 1, got: 2 });
    }

    #[test]
    fn strips_service_echo_per_whitepaper_example() {
        let sdu = [0x41, 0x0C, 0x0C, 0x9C];
        let payload = strip_service_echo(&sdu, &[0x01, 0x0C]).unwrap();
        assert_eq!(payload, &[0x0C, 0x9C]);
    }
}
