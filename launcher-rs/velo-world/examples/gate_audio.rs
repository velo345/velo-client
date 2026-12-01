//! Compares the Rust synth with the arrays AudioGate.java wrote: gate_audio <dir with the Java files>.
use velo_world::audio::{compose, effect};

const EFFECTS: [&str; 54] = ["jump", "land", "step", "dig", "break", "place", "pickup", "swing", "hit", "hurt", "mobdie", "craft", "click", "open", "close", "death", "hop", "bat", "eat", "turn", "move", "rotate", "drop", "clear", "gameover", "whoosh", "level", "bow", "fire", "orb", "teleport", "crumble", "unseal", "roar", "telegraph", "slam", "volley", "erupt", "summon", "dive", "chest", "lever", "rune", "rune_wrong", "potion", "equip", "clank", "shatter", "vent", "talk", "trade", "gate", "victory", "nothing"];
const TRACKS: [&str; 14] = ["forest", "world", "ash", "frost", "cave", "crypt", "dungeon", "foundry", "spire", "boss0", "boss1", "boss2", "snake", "blocks"];

fn read(path: &std::path::Path) -> Option<Vec<f32>> {
    let b = std::fs::read(path).unwrap();
    let n = i32::from_be_bytes(b[0..4].try_into().unwrap());
    if n < 0 {
        return None;
    }
    Some(b[4..].chunks_exact(4).map(|c| f32::from_be_bytes(c.try_into().unwrap())).collect())
}

fn compare(label: &str, java: Option<Vec<f32>>, rust: Option<Vec<f32>>, worst: &mut f64, bad: &mut u32) {
    match (java, rust) {
        (None, None) => println!("{label}: none in both"),
        (Some(j), Some(r)) => {
            if j.len() != r.len() {
                println!("{label}: LENGTH {} vs {}", j.len(), r.len());
                *bad += 1;
                return;
            }
            let mut max = 0f64;
            let mut exact = 0usize;
            for (a, b) in j.iter().zip(&r) {
                max = max.max((*a as f64 - *b as f64).abs());
                if a.to_bits() == b.to_bits() {
                    exact += 1;
                }
            }
            println!("{label}: {} samples, max diff {:.3e}, bit-identical {:.2}%", j.len(), max, exact as f64 * 100.0 / j.len().max(1) as f64);
            *worst = worst.max(max);
            if max > 1e-3 {
                *bad += 1;
            }
        }
        _ => {
            println!("{label}: PRESENCE differs");
            *bad += 1;
        }
    }
}

/// `gate_audio mix script.txt java.raw`: the mixer, block by block, with the script's events (gate/world/MixGate.java).
fn mix_gate(script: &str, java: &str) {
    let script = std::fs::read_to_string(script).unwrap();
    let java: Vec<i16> = std::fs::read(java).unwrap().chunks_exact(2).map(|c| i16::from_le_bytes([c[0], c[1]])).collect();
    let audio = velo_world::audio::ChipAudio::new();
    audio.start();
    let mut rust: Vec<i16> = Vec::new();
    let blocks = java.len() / 512;
    for at in 0..blocks {
        for line in script.lines() {
            let p: Vec<&str> = line.split(' ').collect();
            if p.len() < 2 || p[0].parse::<usize>().unwrap() != at {
                continue;
            }
            match p[1] {
                "play" => audio.play_with(p[2], p[3].parse().unwrap(), p[4].parse().unwrap()),
                "music" => {
                    if audio.track() != p[2] {
                        audio.music_now(p[2]);
                    }
                }
                "musicvolume" => audio.set_music_volume(p[2].parse().unwrap()),
                "sfxvolume" => audio.set_sfx_volume(p[2].parse().unwrap()),
                "musicon" => audio.set_music_on(p[2] == "1"),
                "sfxon" => audio.set_sfx_on(p[2] == "1"),
                "stop" => audio.stop(),
                other => panic!("unknown {other}"),
            }
        }
        let mut block = [0i16; 512];
        audio.render(&mut block);
        rust.extend_from_slice(&block);
    }
    let differ = java.iter().zip(&rust).filter(|(a, b)| a != b).count();
    let max = java.iter().zip(&rust).map(|(a, b)| (*a as i32 - *b as i32).abs()).max().unwrap_or(0);
    let loud = java.iter().filter(|v| v.unsigned_abs() > 100).count();
    println!("mixer: {blocks} blocks, {} samples ({loud} audible), {differ} differ, max difference {max}", java.len());
    std::process::exit(if max <= 1 && blocks > 0 { 0 } else { 1 });
}

fn main() {
    if std::env::args().nth(1).as_deref() == Some("mix") {
        let a: Vec<String> = std::env::args().skip(2).collect();
        mix_gate(&a[0], &a[1]);
    }
    let dir = std::path::PathBuf::from(std::env::args().nth(1).expect("dir"));
    let (mut worst, mut bad) = (0f64, 0u32);
    for name in EFFECTS {
        compare(&format!("fx {name}"), read(&dir.join(format!("fx-{name}.f32"))), effect(name), &mut worst, &mut bad);
    }
    for name in TRACKS {
        compare(&format!("music {name}"), read(&dir.join(format!("music-{name}.f32"))), Some(compose(name)), &mut worst, &mut bad);
    }
    println!("worst difference {worst:.3e}, problems {bad}");
    std::process::exit(if bad == 0 { 0 } else { 1 });
}
