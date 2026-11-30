//! AuraFx pixel gate, Rust side (as gate/ui/DumpAuraFx.java). usage: aura_fx_gate <resources dir> <out dir>

use std::path::Path;
use std::sync::Arc;

use velo_ui::aura_fx;
use velo_ui::effects::java::Settings;
use velo_ui::effects::{aura, killfx};

fn save(out: &Path, name: &str, image: &velo_ui::image::Image) {
    let (w, h) = (image.width() as i32, image.height() as i32);
    let info = velo_ui::skia::ImageInfo::new((w, h), velo_ui::skia::ColorType::BGRA8888, velo_ui::skia::AlphaType::Premul, None);
    let mut bytes = vec![0u8; (w * h * 4) as usize];
    assert!(image.skia().read_pixels(&info, &mut bytes, (w * 4) as usize, (0, 0), velo_ui::skia::image::CachingHint::Allow));
    let raw: Vec<u8> = bytes.chunks_exact(4).flat_map(|c| [c[3], c[2], c[1], c[0]]).collect();
    std::fs::write(out.join(format!("{name}.raw")), raw).unwrap();
    std::fs::write(out.join(format!("{name}.png")), image.encode_png().unwrap()).unwrap();
}

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let out = Path::new(&a[2]);
    std::fs::create_dir_all(out).unwrap();
    let env = Arc::new(velo_core::env::Env::new("0".into(), false, a[1].clone().into(), "/usr/lib/jvm/java-25-amazon-corretto".into()));
    let settings = Settings::default();
    for (ordinal, kind) in aura::Kind::VALUES.into_iter().enumerate() {
        for additive in [true, false] {
            let emitter = aura::Emitter::new(kind);
            emitter.random.get().set_seed(99 + ordinal as i64);
            for _ in 0..90 {
                emitter.update(1.0 / 30.0, settings, 0.0, 0.0, 0.0);
            }
            let image = aura_fx::still_for_gate(&env, &emitter, settings, 220.0, 180.0, additive).unwrap();
            save(out, &format!("aura_{kind:?}{}", if additive { "" } else { "_live" }), &image);
        }
    }
    for kind in killfx::Kind::VALUES {
        let image = aura_fx::kill_fx_snapshot(&env, kind, settings, 200.0, 160.0).unwrap();
        save(out, &format!("kill_{kind:?}"), &image);
    }
}
