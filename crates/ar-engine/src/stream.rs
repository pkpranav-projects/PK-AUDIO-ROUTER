//! Shared-mode event-driven f32 audio stream wrappers (WASAPI on Windows, `pacat`/`parec` on Linux).

#[cfg(target_os = "windows")]
mod imp {
    use std::mem::size_of_val;
    use std::slice;

    use wasapi::{
        AudioCaptureClient, AudioClient, AudioClock, AudioRenderClient, BufferInfo, Device,
        Direction, Handle, SampleType, StreamMode, WasapiError, WaveFormat,
    };

    use crate::devices::MixFormat;

    pub struct RenderStream {
        client: AudioClient,
        render_client: AudioRenderClient,
        event: Handle,
        pub format: MixFormat,
        pub buffer_frames: u32,
    }

    impl RenderStream {
        pub fn start(&self) -> anyhow::Result<()> {
            self.client.start_stream()?;
            Ok(())
        }

        pub fn stop(&self) -> anyhow::Result<()> {
            self.client.stop_stream()?;
            Ok(())
        }

        pub fn reset(&self) -> anyhow::Result<()> {
            self.client.reset_stream()?;
            Ok(())
        }

        pub fn available_frames(&self) -> anyhow::Result<u32> {
            Ok(self.client.get_available_space_in_frames()?)
        }

        pub fn current_padding(&self) -> anyhow::Result<u32> {
            Ok(self.client.get_current_padding()?)
        }

        pub fn wait_event(&self, timeout_ms: u32) -> anyhow::Result<bool> {
            match self.event.wait_for_event(timeout_ms) {
                Ok(()) => Ok(true),
                Err(WasapiError::EventTimeout) => Ok(false),
                Err(err) => Err(err.into()),
            }
        }

        pub fn event_handle(&self) -> &Handle {
            &self.event
        }

        pub fn write_f32(&self, interleaved: &[f32]) -> anyhow::Result<()> {
            // SAFETY: `f32` has no padding or invalid byte representations, and Windows MSVC targets are little-endian.
            let bytes = unsafe {
                slice::from_raw_parts(interleaved.as_ptr().cast::<u8>(), size_of_val(interleaved))
            };
            self.render_client.write_to_device(bytes, None)?;
            Ok(())
        }

        pub fn audio_clock(&self) -> anyhow::Result<AudioClock> {
            Ok(self.client.get_audioclock()?)
        }
    }

    pub struct CaptureStream {
        client: AudioClient,
        capture_client: AudioCaptureClient,
        event: Handle,
        pub format: MixFormat,
        pub buffer_frames: u32,
    }

    impl CaptureStream {
        pub fn start(&self) -> anyhow::Result<()> {
            self.client.start_stream()?;
            Ok(())
        }

        pub fn stop(&self) -> anyhow::Result<()> {
            self.client.stop_stream()?;
            Ok(())
        }

        pub fn reset(&self) -> anyhow::Result<()> {
            self.client.reset_stream()?;
            Ok(())
        }

        pub fn next_packet_size(&self) -> anyhow::Result<Option<u32>> {
            Ok(self.capture_client.get_next_packet_size()?)
        }

        pub fn wait_event(&self, timeout_ms: u32) -> anyhow::Result<bool> {
            match self.event.wait_for_event(timeout_ms) {
                Ok(()) => Ok(true),
                Err(WasapiError::EventTimeout) => Ok(false),
                Err(err) => Err(err.into()),
            }
        }

        pub fn event_handle(&self) -> &Handle {
            &self.event
        }

        pub fn read_packet(&self, out: &mut Vec<f32>) -> anyhow::Result<Option<(u32, BufferInfo)>> {
            let next_frames = self.capture_client.get_next_packet_size()?.unwrap_or(0);
            if next_frames == 0 {
                out.clear();
                return Ok(None);
            }

            let channels = self.format.channels as usize;
            out.resize(next_frames as usize * channels, 0.0);

            // SAFETY: `out` is a uniquely borrowed contiguous slice of `f32` (4-byte aligned, any bit pattern valid for writing bytes).
            let bytes = unsafe {
                slice::from_raw_parts_mut(out.as_mut_ptr().cast::<u8>(), size_of_val(out.as_slice()))
            };
            let (frames_read, info) = self.capture_client.read_from_device(bytes)?;
            if frames_read == 0 {
                out.clear();
                return Ok(None);
            }
            out.truncate(frames_read as usize * channels);
            Ok(Some((frames_read, info)))
        }

        pub fn audio_clock(&self) -> anyhow::Result<AudioClock> {
            Ok(self.client.get_audioclock()?)
        }
    }

    fn prepare_f32_client(
        dev: &Device,
        stream_dir: Direction,
        buffer_ms: u32,
    ) -> anyhow::Result<(AudioClient, Handle, MixFormat, u32)> {
        let mut client = dev.get_iaudioclient()?;
        let mix_wf = client.get_mixformat()?;
        let sample_rate = mix_wf.get_samplespersec();
        let channels = mix_wf.get_nchannels();
        let mask = mix_wf.get_dwchannelmask();

        let desired_wf = WaveFormat::new(
            32,
            32,
            SampleType::Float,
            sample_rate as usize,
            channels as usize,
            Some(mask),
        );
        let (def_period_hns, _) = client.get_device_period()?;
        let buffer_duration_hns = if buffer_ms == 0 {
            def_period_hns
        } else {
            i64::from(buffer_ms) * 10_000
        };

        let mode = StreamMode::EventsShared {
            autoconvert: true,
            buffer_duration_hns,
        };
        client.initialize_client(&desired_wf, stream_dir, mode, None)?;
        let event = client.set_get_eventhandle()?;
        let buffer_frames = client.get_buffer_size()?;

        let format = MixFormat {
            sample_rate,
            channels,
            bits: 32,
            float: true,
        };
        Ok((client, event, format, buffer_frames))
    }

    pub fn open_render_f32(dev: &Device, buffer_ms: u32) -> anyhow::Result<RenderStream> {
        let (client, event, format, buffer_frames) =
            prepare_f32_client(dev, Direction::Render, buffer_ms)?;
        let render_client = client.get_audiorenderclient()?;
        Ok(RenderStream {
            client,
            render_client,
            event,
            format,
            buffer_frames,
        })
    }

    pub fn open_capture_f32(dev: &Device, buffer_ms: u32) -> anyhow::Result<CaptureStream> {
        let (client, event, format, buffer_frames) =
            prepare_f32_client(dev, Direction::Capture, buffer_ms)?;
        let capture_client = client.get_audiocaptureclient()?;
        Ok(CaptureStream {
            client,
            capture_client,
            event,
            format,
            buffer_frames,
        })
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use std::io::{Read, Write};
    use std::process::{Child, ChildStdin, Command, Stdio};
    use std::sync::atomic::{AtomicU64, Ordering};
    use std::sync::{Arc, Mutex, mpsc};
    use std::thread;
    use std::time::{Duration, Instant};

    use anyhow::Context;

    use crate::clock::qpc_seconds;
    use crate::devices::{Device, MixFormat};

    const STREAM_RATE: u32 = 48_000;
    const STREAM_CHANNELS: u16 = 2;
    const CHUNK_FRAMES: usize = 480; // 10 ms at 48 kHz

    #[derive(Debug, Default, Clone, Copy)]
    pub struct BufferFlags {
        pub data_discontinuity: bool,
        pub timestamp_error: bool,
        pub silent: bool,
    }

    #[derive(Debug, Default, Clone, Copy)]
    pub struct BufferInfo {
        pub flags: BufferFlags,
        pub timestamp: u64,
        pub index: u64,
    }

    #[derive(Clone)]
    pub struct StreamClock {
        frames: Arc<AtomicU64>,
    }

    impl StreamClock {
        pub fn get_frequency(&self) -> anyhow::Result<u64> {
            Ok(u64::from(STREAM_RATE))
        }

        pub fn get_position(&self) -> anyhow::Result<(u64, u64)> {
            let pos = self.frames.load(Ordering::Relaxed);
            let qpc_100ns = (qpc_seconds() * 1e7) as u64;
            Ok((pos, qpc_100ns))
        }
    }

    struct RenderInner {
        child: Option<Child>,
        stdin: Option<ChildStdin>,
        started_at: Option<Instant>,
    }

    pub struct RenderStream {
        device_id: String,
        buffer_ms: u32,
        inner: Mutex<RenderInner>,
        frames_written: Arc<AtomicU64>,
        pub format: MixFormat,
        pub buffer_frames: u32,
    }

    impl RenderStream {
        pub fn start(&self) -> anyhow::Result<()> {
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            if g.child.is_some() {
                return Ok(());
            }
            let latency_arg = format!("--latency-msec={}", self.buffer_ms.max(20));
            let dev_arg = format!("--device={}", self.device_id);
            let mut child = Command::new("pacat")
                .args([
                    "--playback",
                    "--raw",
                    "--format=float32le",
                    "--rate=48000",
                    "--channels=2",
                    &latency_arg,
                    &dev_arg,
                    "--property=application.name=PK_AUDIO_ROUTER",
                ])
                .stdin(Stdio::piped())
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .spawn()
                .with_context(|| format!("failed to start pacat for {}", self.device_id))?;
            g.stdin = child.stdin.take();
            g.child = Some(child);
            g.started_at = Some(Instant::now());
            Ok(())
        }

        pub fn stop(&self) -> anyhow::Result<()> {
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            g.stdin.take();
            if let Some(mut child) = g.child.take() {
                let _ = child.kill();
                let _ = child.wait();
            }
            g.started_at = None;
            Ok(())
        }

        pub fn reset(&self) -> anyhow::Result<()> {
            self.stop()?;
            self.frames_written.store(0, Ordering::Relaxed);
            Ok(())
        }

        pub fn available_frames(&self) -> anyhow::Result<u32> {
            let g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            let Some(started_at) = g.started_at else {
                return Ok(self.buffer_frames);
            };
            let target = (started_at.elapsed().as_secs_f64() * f64::from(STREAM_RATE)) as u64
                + u64::from(self.buffer_frames);
            let written = self.frames_written.load(Ordering::Relaxed);
            Ok(target.saturating_sub(written).min(u64::from(self.buffer_frames)) as u32)
        }

        pub fn current_padding(&self) -> anyhow::Result<u32> {
            Ok(self.buffer_frames.saturating_sub(self.available_frames()?))
        }

        pub fn wait_event(&self, timeout_ms: u32) -> anyhow::Result<bool> {
            thread::sleep(Duration::from_millis(u64::from(timeout_ms.min(5))));
            Ok(true)
        }

        pub fn write_f32(&self, interleaved: &[f32]) -> anyhow::Result<()> {
            if interleaved.is_empty() {
                return Ok(());
            }
            let mut bytes = Vec::with_capacity(interleaved.len() * 4);
            for &s in interleaved {
                bytes.extend_from_slice(&s.to_le_bytes());
            }
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            if let Some(stdin) = g.stdin.as_mut() {
                stdin.write_all(&bytes)?;
            }
            drop(g);
            let frames = (interleaved.len() / usize::from(STREAM_CHANNELS)) as u64;
            self.frames_written.fetch_add(frames, Ordering::Relaxed);
            Ok(())
        }

        pub fn audio_clock(&self) -> anyhow::Result<StreamClock> {
            Ok(StreamClock {
                frames: Arc::clone(&self.frames_written),
            })
        }
    }

    impl Drop for RenderStream {
        fn drop(&mut self) {
            let _ = self.stop();
        }
    }

    struct CaptureInner {
        child: Option<Child>,
        rx: Option<mpsc::Receiver<Vec<f32>>>,
        pending: Option<Vec<f32>>,
        frames_read: u64,
    }

    pub struct CaptureStream {
        device_id: String,
        buffer_ms: u32,
        inner: Mutex<CaptureInner>,
        frames_clock: Arc<AtomicU64>,
        pub format: MixFormat,
        pub buffer_frames: u32,
    }

    impl CaptureStream {
        pub fn start(&self) -> anyhow::Result<()> {
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            if g.child.is_some() {
                return Ok(());
            }
            let latency_arg = format!("--latency-msec={}", self.buffer_ms.max(15));
            let dev_arg = format!("--device={}", self.device_id);
            let mut child = Command::new("parec")
                .args([
                    "--raw",
                    "--format=float32le",
                    "--rate=48000",
                    "--channels=2",
                    &latency_arg,
                    &dev_arg,
                ])
                .stdin(Stdio::null())
                .stdout(Stdio::piped())
                .stderr(Stdio::null())
                .spawn()
                .with_context(|| format!("failed to start parec for {}", self.device_id))?;

            let mut stdout = child.stdout.take().context("parec stdout unavailable")?;
            let (tx, rx) = mpsc::sync_channel::<Vec<f32>>(16);
            thread::Builder::new()
                .name("pa-capture-reader".into())
                .spawn(move || {
                    let mut raw = vec![0u8; CHUNK_FRAMES * usize::from(STREAM_CHANNELS) * 4];
                    loop {
                        if stdout.read_exact(&mut raw).is_err() {
                            break;
                        }
                        let mut samples = Vec::with_capacity(raw.len() / 4);
                        for chunk in raw.chunks_exact(4) {
                            samples.push(f32::from_le_bytes([
                                chunk[0], chunk[1], chunk[2], chunk[3],
                            ]));
                        }
                        if tx.send(samples).is_err() {
                            break;
                        }
                    }
                })?;

            g.child = Some(child);
            g.rx = Some(rx);
            Ok(())
        }

        pub fn stop(&self) -> anyhow::Result<()> {
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            g.rx.take();
            g.pending.take();
            if let Some(mut child) = g.child.take() {
                let _ = child.kill();
                let _ = child.wait();
            }
            Ok(())
        }

        pub fn reset(&self) -> anyhow::Result<()> {
            self.stop()?;
            Ok(())
        }

        pub fn next_packet_size(&self) -> anyhow::Result<Option<u32>> {
            let g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            if g.pending.is_some() {
                return Ok(Some(CHUNK_FRAMES as u32));
            }
            Ok(None)
        }

        pub fn wait_event(&self, timeout_ms: u32) -> anyhow::Result<bool> {
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            if g.pending.is_some() {
                return Ok(true);
            }
            let Some(rx) = g.rx.as_ref() else {
                return Ok(false);
            };
            match rx.recv_timeout(Duration::from_millis(u64::from(timeout_ms))) {
                Ok(chunk) => {
                    g.pending = Some(chunk);
                    Ok(true)
                }
                Err(mpsc::RecvTimeoutError::Timeout) => Ok(false),
                Err(mpsc::RecvTimeoutError::Disconnected) => Ok(false),
            }
        }

        pub fn read_packet(&self, out: &mut Vec<f32>) -> anyhow::Result<Option<(u32, BufferInfo)>> {
            let mut g = self.inner.lock().unwrap_or_else(|p| p.into_inner());
            let pkt = match g.pending.take() {
                Some(p) => p,
                None => match g.rx.as_ref().and_then(|rx| rx.try_recv().ok()) {
                    Some(p) => p,
                    None => {
                        out.clear();
                        return Ok(None);
                    }
                },
            };
            let frames = (pkt.len() / usize::from(STREAM_CHANNELS)) as u64;
            let index = g.frames_read;
            g.frames_read += frames;
            self.frames_clock.store(g.frames_read, Ordering::Relaxed);
            *out = pkt;
            Ok(Some((
                frames as u32,
                BufferInfo {
                    flags: BufferFlags::default(),
                    timestamp: (qpc_seconds() * 1e7) as u64,
                    index,
                },
            )))
        }

        pub fn audio_clock(&self) -> anyhow::Result<StreamClock> {
            Ok(StreamClock {
                frames: Arc::clone(&self.frames_clock),
            })
        }
    }

    impl Drop for CaptureStream {
        fn drop(&mut self) {
            let _ = self.stop();
        }
    }

    pub fn open_render_f32(dev: &Device, buffer_ms: u32) -> anyhow::Result<RenderStream> {
        let eff_ms = buffer_ms.max(20);
        let buffer_frames = ((u64::from(STREAM_RATE) * u64::from(eff_ms)) / 1000).max(480) as u32;
        Ok(RenderStream {
            device_id: dev.id.clone(),
            buffer_ms: eff_ms,
            inner: Mutex::new(RenderInner {
                child: None,
                stdin: None,
                started_at: None,
            }),
            frames_written: Arc::new(AtomicU64::new(0)),
            format: MixFormat {
                sample_rate: STREAM_RATE,
                channels: STREAM_CHANNELS,
                bits: 32,
                float: true,
            },
            buffer_frames,
        })
    }

    pub fn open_capture_f32(dev: &Device, buffer_ms: u32) -> anyhow::Result<CaptureStream> {
        let eff_ms = buffer_ms.max(20);
        let buffer_frames = ((u64::from(STREAM_RATE) * u64::from(eff_ms)) / 1000).max(480) as u32;
        Ok(CaptureStream {
            device_id: dev.id.clone(),
            buffer_ms: eff_ms,
            inner: Mutex::new(CaptureInner {
                child: None,
                rx: None,
                pending: None,
                frames_read: 0,
            }),
            frames_clock: Arc::new(AtomicU64::new(0)),
            format: MixFormat {
                sample_rate: STREAM_RATE,
                channels: STREAM_CHANNELS,
                bits: 32,
                float: true,
            },
            buffer_frames,
        })
    }
}

pub use imp::{CaptureStream, RenderStream, open_capture_f32, open_render_f32};
