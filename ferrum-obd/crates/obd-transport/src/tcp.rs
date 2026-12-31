use crate::{PromptFramer, RawByteTransport, TransportError};
use tokio::io::AsyncWriteExt;
use tokio::net::TcpStream;

/// TCP/Wi-Fi ELM327 transport with `TCP_NODELAY` enabled to prevent Nagle stalls on short AT commands.
pub struct TcpElmTransport {
    stream: TcpStream,
    framer: PromptFramer,
}

impl TcpElmTransport {
    pub fn from_stream(stream: TcpStream) -> Result<Self, TransportError> {
        stream.set_nodelay(true)?;
        Ok(Self {
            stream,
            framer: PromptFramer::new(),
        })
    }

    pub async fn connect(addr: &str) -> Result<Self, TransportError> {
        let stream = TcpStream::connect(addr).await?;
        Self::from_stream(stream)
    }
}

impl RawByteTransport for TcpElmTransport {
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
