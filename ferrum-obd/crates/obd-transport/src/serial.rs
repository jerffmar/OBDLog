use crate::{PromptFramer, RawByteTransport, TransportError};
use tokio::io::AsyncWriteExt;
use tokio_serial::{SerialPortBuilderExt, SerialStream};

/// USB/UART serial ELM327/STN transport sharing `PromptFramer` with TCP.
pub struct SerialElmTransport {
    stream: SerialStream,
    framer: PromptFramer,
}

impl SerialElmTransport {
    pub fn open(port: &str, baud_rate: u32) -> Result<Self, TransportError> {
        let stream = tokio_serial::new(port, baud_rate)
            .open_native_async()
            .map_err(|_| TransportError::InvalidConfig)?;
        Ok(Self {
            stream,
            framer: PromptFramer::new(),
        })
    }
}

impl RawByteTransport for SerialElmTransport {
    async fn write_all(&mut self, buf: &[u8]) -> Result<(), TransportError> {
        self.stream.write_all(buf).await?;
        self.stream.flush().await?;
        Ok(())
    }

    async fn read_until_prompt<'a>(
        &mut self,
        rx_buf: &'a mut [u8],
        timeout_ms: u16,
    ) -> Result<&'a [u8], TransportError> {
        self.framer
            .read_until_prompt(&mut self.stream, rx_buf, timeout_ms)
            .await
    }

    async fn drain_rx(&mut self) -> Result<(), TransportError> {
        self.framer.drain_rx(&mut self.stream).await
    }
}
