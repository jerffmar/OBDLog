use crate::{RawByteTransport, TransportError};

/// Deterministic zero-allocation scripted transport for protocol unit tests and hot-path alloc audits.
pub struct ScriptedRingTransport<const N: usize> {
    responses: [&'static [u8]; N],
    count: usize,
    cursor: usize,
    loop_responses: bool,
    pub last_tx: [u8; 64],
    pub last_tx_len: usize,
    pub tx_count: usize,
}

impl<const N: usize> ScriptedRingTransport<N> {
    pub const fn new(responses: [&'static [u8]; N], count: usize, loop_responses: bool) -> Self {
        Self {
            responses,
            count,
            cursor: 0,
            loop_responses,
            last_tx: [0u8; 64],
            last_tx_len: 0,
            tx_count: 0,
        }
    }

    pub fn last_tx_bytes(&self) -> &[u8] {
        &self.last_tx[..self.last_tx_len]
    }
}

impl<const N: usize> RawByteTransport for ScriptedRingTransport<N> {
    async fn write_all(&mut self, buf: &[u8]) -> Result<(), TransportError> {
        let len = buf.len().min(self.last_tx.len());
        self.last_tx[..len].copy_from_slice(&buf[..len]);
        self.last_tx_len = len;
        self.tx_count += 1;
        Ok(())
    }

    async fn read_until_prompt<'a>(
        &mut self,
        rx_buf: &'a mut [u8],
        _timeout_ms: u16,
    ) -> Result<&'a [u8], TransportError> {
        if self.count == 0 {
            return Err(TransportError::Timeout);
        }
        let idx = if self.loop_responses {
            let cur = self.cursor % self.count;
            self.cursor += 1;
            cur
        } else {
            if self.cursor >= self.count {
                return Err(TransportError::Timeout);
            }
            let cur = self.cursor;
            self.cursor += 1;
            cur
        };

        let raw = self.responses[idx];
        let trimmed_len = raw.iter().position(|&b| b == b'>').unwrap_or(raw.len());
        if trimmed_len > rx_buf.len() {
            return Err(TransportError::BufferOverflow);
        }
        rx_buf[..trimmed_len].copy_from_slice(&raw[..trimmed_len]);
        Ok(&rx_buf[..trimmed_len])
    }

    async fn drain_rx(&mut self) -> Result<(), TransportError> {
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use crate::PromptFramer;
    use tokio::io::AsyncWriteExt;

    #[tokio::test]
    async fn prompt_framer_preserves_residual_bytes() {
        let (mut client, mut server) = tokio::io::duplex(256);
        server.write_all(b"OK\r\r>ELM327 v1.4b\r\r>").await.unwrap();
        drop(server);

        let mut framer = PromptFramer::new();
        let mut buf = [0u8; 128];

        let first = framer.read_until_prompt(&mut client, &mut buf, 200).await.unwrap();
        assert_eq!(first, b"OK\r\r");

        let second = framer.read_until_prompt(&mut client, &mut buf, 200).await.unwrap();
        assert_eq!(second, b"ELM327 v1.4b\r\r");
    }
}
