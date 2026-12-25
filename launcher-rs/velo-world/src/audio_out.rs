//! Plays the chip synth on the sound card (the `SourceDataLine` of `ChipAudio.mixLoop`). One output thread per run of
//! the games; it closes the device again after they stop, so the launcher is silent and idle the rest of the time.

use crate::audio::{ChipAudio, RATE};
use std::time::Duration;

struct Source {
    audio: ChipAudio,
    generation: u64,
    block: [i16; 512],
    at: usize,
    /// Samples still to send after the games stopped (the fade).
    tail: usize,
}

impl Iterator for Source {
    type Item = i16;

    fn next(&mut self) -> Option<i16> {
        if self.at == self.block.len() {
            if self.audio.generation() != self.generation {
                return None;
            }
            if !self.audio.running() {
                if self.tail == 0 {
                    return None;
                }
                self.tail = self.tail.saturating_sub(self.block.len());
            }
            self.audio.render(&mut self.block);
            self.at = 0;
        }
        let s = self.block[self.at];
        self.at += 1;
        Some(s)
    }
}

impl rodio::Source for Source {
    fn current_frame_len(&self) -> Option<usize> {
        None
    }

    fn channels(&self) -> u16 {
        1
    }

    fn sample_rate(&self) -> u32 {
        RATE as u32
    }

    fn total_duration(&self) -> Option<Duration> {
        None
    }
}

/// From now on every `ChipAudio::start` opens the sound card. Without a device the games just stay silent.
pub fn attach(audio: &ChipAudio) {
    audio.on_start(|audio, generation| {
        let _ = std::thread::Builder::new().name("velo-arcade-audio".into()).spawn(move || {
            let Ok((_stream, handle)) = rodio::OutputStream::try_default() else { return };
            let Ok(sink) = rodio::Sink::try_new(&handle) else { return };
            sink.append(Source { audio, generation, block: [0; 512], at: 512, tail: RATE / 4 });
            sink.sleep_until_end();
        });
    });
}
