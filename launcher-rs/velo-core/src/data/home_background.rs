//! `data/HomeBackground`: Velo+'s own picture or GIF behind Home, copied into `<root>/backgrounds/home.<ext>`.

use crate::env::Env;
use crate::files;
use anyhow::{bail, Result};
use std::path::{Path, PathBuf};

pub const MAX_BYTES: u64 = 40 * 1024 * 1024;
const TYPES: [&str; 6] = ["png", "jpg", "jpeg", "gif", "webp", "bmp"];

fn dir(env: &Env) -> PathBuf {
    env.root.join("backgrounds")
}

pub fn file(env: &Env) -> Option<PathBuf> {
    TYPES.iter().map(|t| dir(env).join(format!("home.{t}"))).find(|p| p.is_file())
}

pub fn set(env: &Env, source: &Path) -> Result<PathBuf> {
    let name = files::name(source).to_lowercase();
    let kind = name.rsplit_once('.').map_or("", |(_, ext)| ext);
    if !TYPES.contains(&kind) {
        bail!("Pick a PNG, JPG or GIF");
    }
    if std::fs::metadata(source)?.len() > MAX_BYTES {
        bail!("That file is over {} MB", MAX_BYTES / 1024 / 1024);
    }
    std::fs::create_dir_all(dir(env))?;
    clear(env)?;
    let target = dir(env).join(format!("home.{}", if kind == "jpeg" { "jpg" } else { kind }));
    files::copy_replace(source, &target)?;
    Ok(target)
}

pub fn clear(env: &Env) -> Result<()> {
    for t in TYPES {
        files::delete_if_exists(&dir(env).join(format!("home.{t}")))?;
    }
    Ok(())
}
