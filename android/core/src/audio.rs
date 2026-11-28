//! The hand-off between librespot and Android's AudioTrack.
//!
//! librespot decodes on its own thread and writes 16-bit stereo samples into [`Pcm`]; the app's
//! audio thread reads them back out with `Native.read` and plays them. The buffer is small and
//! a full buffer makes librespot wait, so decoding never runs far ahead of what you hear.

use std::collections::VecDeque;
use std::sync::{Arc, Condvar, Mutex};
use std::time::Duration;

use librespot_playback::audio_backend::{Sink, SinkResult};
use librespot_playback::convert::Converter;
use librespot_playback::decoder::AudioPacket;

/// librespot always decodes 44.1 kHz stereo.
pub const RATE: u32 = 44_100;
pub const CHANNELS: usize = 2;

/// About a third of a second: enough to ride out a busy moment on the decoding thread, short
/// enough that the reported position stays close to what's playing.
pub const CAPACITY_SAMPLES: usize = (RATE as usize * CHANNELS) / 3;

struct Inner {
    buf: VecDeque<i16>,
    /// Bumped by [`Pcm::flush`], so a writer waiting for room drops what it was holding.
    generation: u64,
}

pub struct Pcm {
    inner: Mutex<Inner>,
    readable: Condvar,
    writable: Condvar,
    capacity: usize,
}

impl Pcm {
    pub fn new(capacity: usize) -> Self {
        Self {
            inner: Mutex::new(Inner { buf: VecDeque::with_capacity(capacity), generation: 0 }),
            readable: Condvar::new(),
            writable: Condvar::new(),
            capacity: capacity.max(CHANNELS * 64),
        }
    }

    /// Queues `samples`, waiting for room as needed. Gives up on the rest when the buffer is
    /// flushed meanwhile (a seek or a new song), since those samples are no longer wanted.
    pub fn write(&self, mut samples: &[i16]) {
        let mut inner = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let generation = inner.generation;
        while !samples.is_empty() {
            if inner.generation != generation {
                return;
            }
            let room = self.capacity.saturating_sub(inner.buf.len());
            if room == 0 {
                inner = self
                    .writable
                    .wait_timeout(inner, Duration::from_millis(200))
                    .unwrap_or_else(|e| e.into_inner())
                    .0;
                continue;
            }
            let n = room.min(samples.len());
            inner.buf.extend(&samples[..n]);
            samples = &samples[n..];
            self.readable.notify_all();
        }
    }

    /// Moves up to `out.len()` samples (whole stereo frames) into `out`, waiting up to `timeout`
    /// for the first ones. Returns how many it moved.
    pub fn read(&self, out: &mut [i16], timeout: Duration) -> usize {
        let mut inner = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        if inner.buf.len() < CHANNELS {
            inner = self.readable.wait_timeout(inner, timeout).unwrap_or_else(|e| e.into_inner()).0;
        }
        let n = out.len().min(inner.buf.len()) / CHANNELS * CHANNELS;
        for (slot, sample) in out[..n].iter_mut().zip(inner.buf.drain(..n)) {
            *slot = sample;
        }
        if n > 0 {
            self.writable.notify_all();
        }
        n
    }

    /// Drops everything queued (a seek, a new song, stop).
    pub fn flush(&self) {
        let mut inner = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        inner.buf.clear();
        inner.generation = inner.generation.wrapping_add(1);
        self.writable.notify_all();
        self.readable.notify_all();
    }

    /// How much audio is queued, in milliseconds.
    pub fn buffered_ms(&self) -> u32 {
        let len = self.inner.lock().map(|i| i.buf.len()).unwrap_or(0);
        (len as u64 * 1000 / (RATE as u64 * CHANNELS as u64)) as u32
    }
}

/// librespot's audio output: converts each decoded packet to 16-bit samples and queues it.
pub struct PcmSink(pub Arc<Pcm>);

impl Sink for PcmSink {
    fn write(&mut self, packet: AudioPacket, converter: &mut Converter) -> SinkResult<()> {
        if let AudioPacket::Samples(samples) = packet {
            let converted = converter.f64_to_s16(&samples);
            self.0.write(&converted);
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_whole_frames_in_order() {
        let pcm = Pcm::new(1024);
        pcm.write(&[1, 2, 3, 4, 5, 6]);
        let mut out = [0i16; 5];
        assert_eq!(pcm.read(&mut out, Duration::ZERO), 4);
        assert_eq!(&out[..4], &[1, 2, 3, 4]);
        let mut rest = [0i16; 8];
        assert_eq!(pcm.read(&mut rest, Duration::ZERO), 2);
        assert_eq!(&rest[..2], &[5, 6]);
    }

    #[test]
    fn a_waiting_writer_gives_up_on_flush() {
        let pcm = Arc::new(Pcm::new(256));
        let writer = {
            let pcm = pcm.clone();
            std::thread::spawn(move || pcm.write(&vec![7; 4096]))
        };
        std::thread::sleep(Duration::from_millis(50));
        pcm.flush();
        writer.join().unwrap();
        // Whatever the writer queued before the flush is gone, and it queued nothing after.
        let mut out = vec![0i16; 4096];
        assert_eq!(pcm.read(&mut out, Duration::ZERO), 0);
    }

    #[test]
    fn a_full_buffer_waits_for_the_reader() {
        let pcm = Arc::new(Pcm::new(256));
        let writer = {
            let pcm = pcm.clone();
            std::thread::spawn(move || pcm.write(&vec![3; 1000]))
        };
        let mut total = 0;
        let mut out = [0i16; 128];
        while total < 1000 {
            total += pcm.read(&mut out, Duration::from_millis(500));
        }
        writer.join().unwrap();
        assert_eq!(total, 1000);
    }
}
