//! Compares velo-ui's interpolators with `gate/ui/DumpInterpolators.java`'s samples (file given as argument).

use velo_ui::anim::{Interpolator, EASE_OUT_VELO};
use velo_ui::ui_motion;

fn main() {
    let text = std::fs::read_to_string(std::env::args().nth(1).expect("java samples")).expect("read");
    let all = [
        Interpolator::Linear,
        Interpolator::Discrete,
        Interpolator::EaseIn,
        Interpolator::EaseOut,
        Interpolator::EaseBoth,
        EASE_OUT_VELO,
        ui_motion::back_out(),
        ui_motion::back_out_soft(),
        Interpolator::spline(0.4, 0.0, 0.2, 1.0),
    ];
    let names = ["linear", "discrete", "easeIn", "easeOut", "easeBoth", "veloEaseOut", "backOut", "backOutSoft", "spline"];
    let mut worst_all = 0.0f64;
    for ((line, ip), name) in text.lines().zip(&all).zip(names) {
        let worst = line
            .split_whitespace()
            .enumerate()
            .map(|(i, v)| (v.parse::<f64>().expect("number") - ip.interpolate(0.0, 1.0, i as f64 / 200.0)).abs())
            .fold(0.0, f64::max);
        println!("{name}: largest difference {worst:.6}");
        worst_all = worst_all.max(worst);
    }
    // 0.2 % of the distance is under a pixel for every motion the launcher has
    std::process::exit(if worst_all < 0.002 { 0 } else { 1 });
}
