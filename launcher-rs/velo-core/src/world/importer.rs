//! `world/WorldImporter`: copies a world folder or `.zip` into a profile's `saves`, never over an existing world.

use crate::files;
use anyhow::{bail, Context, Result};
use std::io::{Read, Write};
use std::path::{Component, Path, PathBuf};

/// Zips bigger than this (uncompressed) are refused.
const MAX_UNZIPPED_BYTES: u64 = 16 * 1024 * 1024 * 1024;

/// Returns the new world's folder name in `saves_dir`.
pub fn import_world(source: &Path, saves_dir: &Path) -> Result<String> {
    std::fs::create_dir_all(saves_dir)?;
    if source.is_dir() {
        let world = find_world_root(source)?.context("That folder isn't a Minecraft world (no level.dat found)")?;
        let target = free_name(saves_dir, &files::name(&world));
        copy_tree(&world, &target)?;
        return Ok(files::name(&target));
    }
    let name = files::name(source);
    if !name.to_lowercase().ends_with(".zip") {
        bail!("Pick a world folder or a .zip file");
    }
    let temp = saves_dir.join(format!(".import-{}", uuid::Uuid::new_v4().as_u128() as u64));
    std::fs::create_dir(&temp)?;
    let run = || -> Result<String> {
        unzip(source, &temp)?;
        let world = find_world_root(&temp)?.context("That zip doesn't contain a Minecraft world (no level.dat found)")?;
        let world_name =
            if world == temp { name.chars().take(name.chars().count() - 4).collect() } else { files::name(&world) };
        let target = free_name(saves_dir, &world_name);
        if std::fs::rename(&world, &target).is_err() {
            copy_tree(&world, &target)?;
        }
        files::delete_if_exists(&target.join("session.lock"))?;
        Ok(files::name(&target))
    };
    let result = run();
    let cleanup = delete_tree(&temp);
    let name = result?;
    cleanup?;
    Ok(name)
}

/// The folder holding level.dat: `dir` itself, or a sub-folder up to two levels down.
fn find_world_root(dir: &Path) -> Result<Option<PathBuf>> {
    if dir.join("level.dat").is_file() {
        return Ok(Some(dir.to_path_buf()));
    }
    Ok(files::walk(dir, 3)?
        .iter()
        .filter(|p| files::name(p) == "level.dat" && p.is_file())
        .filter_map(|p| p.parent())
        .filter(|p| !files::name(p).starts_with("__MACOSX"))
        .min_by_key(|p| p.components().count())
        .map(Path::to_path_buf))
}

fn free_name(saves_dir: &Path, wanted: &str) -> PathBuf {
    let cleaned: String =
        wanted.chars().map(|c| if "\\/:*?\"<>|".contains(c) { '_' } else { c }).collect();
    let mut base = files::trim(&cleaned).to_string();
    // ".." would name a folder outside saves
    if base.is_empty() || base == "." || base == ".." {
        base = "Imported World".to_string();
    }
    let mut candidate = saves_dir.join(&base);
    let mut n = 2;
    while candidate.exists() {
        candidate = saves_dir.join(format!("{base} ({n})"));
        n += 1;
    }
    candidate
}

/// The entry's place under `root`, or None if it would leave it.
fn inside(root: &Path, entry: &str) -> Option<PathBuf> {
    let mut parts: Vec<&std::ffi::OsStr> = Vec::new();
    for part in Path::new(entry).components() {
        match part {
            Component::Normal(p) => parts.push(p),
            Component::CurDir => {}
            Component::ParentDir => {
                parts.pop()?;
            }
            _ => return None,
        }
    }
    Some(parts.iter().fold(root.to_path_buf(), |path, part| path.join(part)))
}

fn unzip(zip: &Path, into: &Path) -> Result<()> {
    let mut total = 0u64;
    let mut archive = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(zip)?))?;
    let mut buffer = vec![0u8; 64 * 1024];
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i)?;
        let target = inside(into, entry.name()).with_context(|| format!("Unsafe path in zip: {}", entry.name()))?;
        if entry.is_dir() {
            std::fs::create_dir_all(&target)?;
            continue;
        }
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let mut out = std::fs::File::create(&target)?;
        loop {
            let read = entry.read(&mut buffer)?;
            if read == 0 {
                break;
            }
            total += read as u64;
            if total > MAX_UNZIPPED_BYTES {
                bail!("That zip is too big to be a world");
            }
            out.write_all(&buffer[..read])?;
        }
    }
    Ok(())
}

fn copy_tree(from: &Path, to: &Path) -> Result<()> {
    std::fs::create_dir_all(to)?;
    for path in files::walk(from, usize::MAX)?.into_iter().skip(1) {
        let target = to.join(path.strip_prefix(from)?);
        if std::fs::symlink_metadata(&path)?.is_dir() {
            std::fs::create_dir_all(target)?;
        } else if files::name(&path) != "session.lock" {
            // session.lock belongs to whatever game had the world open
            std::io::copy(&mut std::fs::File::open(&path)?, &mut std::fs::File::create(target)?)?;
        }
    }
    Ok(())
}

/// Deletes a world folder (or the importer's temp folder).
pub fn delete_tree(dir: &Path) -> Result<()> {
    Ok(files::delete_tree(dir, true)?)
}
