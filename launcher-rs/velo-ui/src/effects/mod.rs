//! The mod's aura and kill-effect animations (`cosmetics/aura/AuraEffects`, `cosmetics/killfx/KillFxEffects`),
//! translated from the Java source by `gate/ui/j2r/J2R.java` and checked number for number by `gate/ui/effects.sh`.

pub mod java;
mod hand;
pub mod limb;
#[rustfmt::skip]
#[allow(unused, non_snake_case, non_camel_case_types, clippy::all)]
pub mod aura;
#[rustfmt::skip]
#[allow(unused, non_snake_case, non_camel_case_types, clippy::all)]
pub mod killfx;
