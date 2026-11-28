use anyhow::Result;
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use tracing_appender::non_blocking::WorkerGuard;
use tracing_subscriber::{layer::SubscriberExt, util::SubscriberInitExt, EnvFilter};

/// Buffers formatted log lines and redacts secrets before they reach the file.
struct RedactingWriter<W: Write> {
    inner: W,
    pending: Vec<u8>,
}

impl<W: Write> RedactingWriter<W> {
    fn new(inner: W) -> Self {
        Self {
            inner,
            pending: Vec::new(),
        }
    }

    fn write_line(&mut self, bytes: &[u8]) -> io::Result<()> {
        let line = String::from_utf8_lossy(bytes);
        self.inner.write_all(crate::redact::text(&line).as_bytes())
    }
}

impl<W: Write> Write for RedactingWriter<W> {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        self.pending.extend_from_slice(buf);
        let mut consumed = 0;
        while let Some(offset) = self.pending[consumed..]
            .iter()
            .position(|byte| *byte == b'\n')
        {
            let end = consumed + offset + 1;
            let line = self.pending[consumed..end].to_vec();
            self.write_line(&line)?;
            consumed = end;
        }
        if consumed > 0 {
            self.pending.drain(..consumed);
        }
        Ok(buf.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        if !self.pending.is_empty() {
            let pending = std::mem::take(&mut self.pending);
            self.write_line(&pending)?;
        }
        self.inner.flush()
    }
}

pub struct LoggingGuard {
    pub _guard: WorkerGuard,
    pub dir: PathBuf,
}

pub fn init(dir: &Path) -> Result<LoggingGuard> {
    std::fs::create_dir_all(dir)?;
    let appender = tracing_appender::rolling::daily(dir, "m3vpn.log");
    let (writer, guard) = tracing_appender::non_blocking(RedactingWriter::new(appender));
    let filter = EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info"));

    let result = tracing_subscriber::registry()
        .with(filter)
        .with(
            tracing_subscriber::fmt::layer()
                .with_writer(writer)
                .with_ansi(false),
        )
        .try_init();

    if let Err(error) = result {
        eprintln!("tracing already initialized: {error}");
    }

    Ok(LoggingGuard {
        _guard: guard,
        dir: dir.to_path_buf(),
    })
}

#[cfg(test)]
mod tests {
    use super::RedactingWriter;
    use std::io::Write;

    #[test]
    fn redacts_whole_lines_before_writing() {
        let mut output = Vec::new();
        {
            let mut writer = RedactingWriter::new(&mut output);
            writer.write_all(b"token=supersecret\n").unwrap();
            writer.write_all(b"plain line\n").unwrap();
            writer.flush().unwrap();
        }
        let text = String::from_utf8(output).unwrap();
        assert!(!text.contains("supersecret"));
        assert!(text.contains("<redacted>"));
        assert!(text.contains("plain line"));
    }
}
