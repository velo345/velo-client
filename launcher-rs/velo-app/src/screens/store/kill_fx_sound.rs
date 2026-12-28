//! `ui/KillFxSound`: a kill effect's sound in the launcher (the bundled WAV copies), one at a time.

use crate::app::app;
use std::io::Cursor;
use std::sync::atomic::{AtomicU64, Ordering::SeqCst};
use velo_core::data::kill_fx;

macro_rules! sounds {
    ($($id:literal),*) => {
        fn sound(id: &str) -> Option<&'static [u8]> {
            match id {
                $($id => Some(include_bytes!(concat!("../../../../../launcher/src/main/resources/net/veloclient/launcher/killfx/", $id, ".wav"))),)*
                _ => None,
            }
        }
    };
}

sounds!(
    "blackhole", "frostbite", "glitch", "grave", "jackpot", "katana", "meteor", "orbital", "phoenix", "reaper", "shadow", "shatter",
    "supernova", "thunder", "tornado", "voxelbreak", "lineclear", "cuberocket", "gg", "vortex",
    "nuke", "hellfire", "maneater", "tsunami", "combo", "bonk", "zapped", "abducted", "highscore", "ascended",
    "samurai", "sevens", "shark", "swordrain", "volcano", "kraken", "fireworks"
);

/// Bumped by every play / stop: the sound of an older number ends.
static GENERATION: AtomicU64 = AtomicU64::new(0);

/// Stops whatever kill effect sound plays (its preview left the screen).
pub fn stop() {
    GENERATION.fetch_add(1, SeqCst);
}

/// Java's MASTER_GAIN in dB (`20 log10(volume * 0.8)`) as a linear factor.
fn amplitude(volume: f32) -> f32 {
    if volume <= 0.001 {
        0.0
    } else {
        volume * 0.8
    }
}

pub fn play(id: &str) {
    // gate and smoke runs reach the owner's sound server even without a window
    if app().tour || std::env::var_os("VELO_UI_HEADLESS").is_some() {
        return;
    }
    let volume = amplitude(kill_fx::volume(&app().env));
    // unlike Java, the previous sound ends here, not when this one is ready
    let mine = GENERATION.fetch_add(1, SeqCst) + 1;
    let Some(wav) = sound(id) else { return };
    let spawned = std::thread::Builder::new().name("kill-effect-sound".into()).spawn(move || {
        // no sound device: the preview just stays silent
        let Ok(audio) = rodio::Decoder::new_wav(Cursor::new(wav)) else { return };
        let Ok((_stream, handle)) = rodio::OutputStream::try_default() else { return };
        let Ok(sink) = rodio::Sink::try_new(&handle) else { return };
        if GENERATION.load(SeqCst) != mine {
            return;
        }
        sink.set_volume(volume);
        sink.append(audio);
        while !sink.empty() && GENERATION.load(SeqCst) == mine {
            std::thread::sleep(std::time::Duration::from_millis(20));
        }
        sink.stop();
    });
    drop(spawned);
}

#[cfg(test)]
mod tests {
    use super::*;
    use rodio::Source;

    #[test]
    fn every_store_effect_has_a_sound_that_decodes() {
        for id in kill_fx::ids() {
            let wav = sound(id).unwrap_or_else(|| panic!("no sound for {id}"));
            let audio = rodio::Decoder::new_wav(Cursor::new(wav)).unwrap_or_else(|e| panic!("{id}: {e}"));
            assert!(audio.channels() >= 1 && audio.sample_rate() >= 8000, "{id}");
            assert!(audio.count() > 1000, "{id}");
        }
        assert!(sound("free_burst").is_none());
    }

    #[test]
    fn volume_becomes_java_gain() {
        assert_eq!(amplitude(0.0), 0.0);
        assert!((amplitude(1.0) - 0.8).abs() < 1e-6);
        let db = 20.0 * amplitude(1.5).log10();
        assert!(db > 1.5 && db < 6.0);
    }
}
