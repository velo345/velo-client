//! `data/CapeEntry`, `CapePhysicsPresetData` and `CapeLibrary`: the cloak library shared with the mod - `.velocape`
//! bundles (zip: texture.png / frames.gif, physics.json, meta.json) and the equip state `cosmetics-cape.json`.

use crate::data::velo_paths;
use crate::env::Env;
use crate::files::{self, Listeners};
use crate::services;
use crate::gson;
use anyhow::{anyhow, bail, Context, Result};
use image::RgbaImage;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use zip::write::SimpleFileOptions;

/// Base vanilla cape template size - still the minimum accepted.
pub const TEXTURE_WIDTH: u32 = 64;
pub const TEXTURE_HEIGHT: u32 = 32;
/// HD cape textures are accepted at any multiple of the base 2:1 template up to this size.
pub const MAX_TEXTURE_WIDTH: u32 = 2048;
pub const MAX_TEXTURE_HEIGHT: u32 = 1024;

const EQUIP_STATE_FILE: &str = "cosmetics-cape.json";

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct CapePhysicsPresetData {
    pub stiffness: f32,
    pub gravity_multiplier: f32,
    pub damping: f32,
    pub wind_responsiveness: f32,
    pub segments: i32,
}

impl Default for CapePhysicsPresetData {
    fn default() -> Self {
        Self { stiffness: 0.6, gravity_multiplier: 1.0, damping: 0.9, wind_responsiveness: 0.5, segments: 6 }
    }
}

/// One cape in the shared library; `animated` bundles carry `frames.gif` instead of `texture.png`.
#[derive(Clone, Debug, PartialEq)]
pub struct CapeEntry {
    pub id: String,
    pub name: String,
    pub bundle_file: PathBuf,
    pub physics_preset: CapePhysicsPresetData,
    pub animated: bool,
}

#[derive(Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct Meta {
    #[serde(skip_serializing_if = "Option::is_none")]
    id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    source_item_id: Option<String>,
    custom: bool,
}

type CachedMeta = (i64, u64, Option<CapeEntry>);

#[derive(Default)]
struct Caches {
    /// Store item id per bundle ("" for the player's own pictures).
    source_items: HashMap<PathBuf, String>,
    meta: HashMap<PathBuf, CachedMeta>,
    gif_sha: HashMap<(PathBuf, i64), String>,
}

fn caches() -> std::sync::MutexGuard<'static, Caches> {
    static CACHES: OnceLock<Mutex<Caches>> = OnceLock::new();
    CACHES.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner())
}

/// The cloaks the signed-in account may wear (bought ones only for who bought them).
pub fn list_all(env: &Env) -> Vec<CapeEntry> {
    let equipped = equipped_cape_id(env);
    let services = services::get();
    dedupe_store_items(list_all_bundles(env), equipped.as_deref())
        .into_iter()
        .filter(|entry| {
            let Some(item) = source_item_id(entry) else {
                return true;
            };
            if item.starts_with("custom:") {
                // a Community cloak, worn by reference (the server checks it may be shown)
                return true;
            }
            if !services.wallet_loaded() {
                return Some(entry.id.as_str()) == equipped.as_deref();
            }
            services.owns(&item) || services.is_owner()
        })
        .collect()
}

/// The Store item a bundle was imported for, or None for the player's own pictures.
pub fn source_item_id(entry: &CapeEntry) -> Option<String> {
    caches().source_items.get(&entry.bundle_file).filter(|i| !i.is_empty()).cloned()
}

/// One cloak per Store item; the worn copy wins, the spare files stay on disk but aren't listed.
fn dedupe_store_items(all: Vec<CapeEntry>, equipped: Option<&str>) -> Vec<CapeEntry> {
    let mut by_item = indexmap::IndexMap::new();
    let mut out = Vec::new();
    for entry in all {
        match source_item_id(&entry) {
            None => out.push(entry),
            Some(item) => {
                if !by_item.contains_key(&item) || Some(entry.id.as_str()) == equipped {
                    by_item.insert(item, entry);
                }
            }
        }
    }
    out.extend(by_item.into_values());
    out
}

/// Every bundle on disk, whoever bought it.
pub fn list_all_bundles(env: &Env) -> Vec<CapeEntry> {
    let _ = velo_paths::ensure_directories(env);
    files::list(&velo_paths::capes(env))
        .iter()
        .filter(|p| files::name(p).ends_with(".velocape"))
        .filter_map(|p| cached_metadata(p))
        .collect()
}

fn read_image(file: &Path) -> Option<image::DynamicImage> {
    image::ImageReader::open(file).ok()?.with_guessed_format().ok()?.decode().ok()
}

fn png(image: &RgbaImage) -> Result<Vec<u8>> {
    let mut out = std::io::Cursor::new(Vec::new());
    use image::codecs::png::{CompressionType, FilterType, PngEncoder};
    image.write_with_encoder(PngEncoder::new_with_quality(&mut out, CompressionType::Default, FilterType::Adaptive))?;
    Ok(out.into_inner())
}

/// A new bundle with `entries`, physics.json and meta.json.
fn write_bundle(
    env: &Env,
    name: &str,
    entries: &[(&str, &[u8])],
    preset: CapePhysicsPresetData,
    source_item_id: Option<&str>,
    custom: bool,
) -> Result<(String, PathBuf)> {
    velo_paths::ensure_directories(env)?;
    let id = files::uuid();
    let bundle = velo_paths::capes(env).join(format!("{}-{}.velocape", files::sanitize(name), &id[..8]));
    let meta = Meta { id: Some(id.clone()), name: Some(name.to_string()), source_item_id: source_item_id.map(str::to_string), custom };
    let mut zip = zip::ZipWriter::new(std::fs::File::create(&bundle)?);
    let physics = gson::to_string(&preset)?;
    let meta = gson::to_string(&meta)?;
    for (entry, bytes) in entries.iter().copied().chain([("physics.json", physics.as_bytes()), ("meta.json", meta.as_bytes())]) {
        zip.start_file(entry, SimpleFileOptions::default())?;
        zip.write_all(bytes)?;
    }
    zip.finish()?;
    Ok((id, bundle))
}

/// Imports a picture file that keeps the 2:1 cloak ratio (64x32 up to 2048x1024); its bytes go in as they are.
pub fn import_png(env: &Env, name: &str, png_file: &Path, preset: CapePhysicsPresetData) -> Result<CapeEntry> {
    // ImageIO's message for a missing file
    if !png_file.is_file() {
        bail!("Can't read input file!");
    }
    let image = read_image(png_file).ok_or_else(|| anyhow!("Not a readable PNG file."))?;
    let (width, height) = (image.width(), image.height());
    let valid_ratio = width as u64 == height as u64 * 2;
    let within =
        width >= TEXTURE_WIDTH && height >= TEXTURE_HEIGHT && width <= MAX_TEXTURE_WIDTH && height <= MAX_TEXTURE_HEIGHT;
    if !valid_ratio || !within {
        bail!(
            "Cloak textures must keep the 2:1 cloak ratio (e.g. 64x32, 128x64, ... up to {MAX_TEXTURE_WIDTH}x{MAX_TEXTURE_HEIGHT}) - got {width}x{height}."
        );
    }
    let bytes = std::fs::read(png_file)?;
    let (id, bundle) = write_bundle(env, name, &[("texture.png", &bytes)], preset, None, false)?;
    Ok(CapeEntry { id, name: name.to_string(), bundle_file: bundle, physics_preset: preset, animated: false })
}

/// Imports a texture already in the 64 x 32 layout (a square one is a cloak on top and its elytra below).
pub fn import_texture(env: &Env, name: &str, texture: &RgbaImage, preset: CapePhysicsPresetData) -> Result<CapeEntry> {
    import_texture_as(env, name, texture, preset, None)
}

/// A Community cloak (another player's approved upload) into the library: `reference` is its `custom:<hash>`, kept as
/// the bundle's sourceItemId - wearing it publishes that reference, no upload of our own.
pub fn import_community(env: &Env, name: &str, bytes: &[u8], animated: bool, reference: &str) -> Result<CapeEntry> {
    if animated {
        return import_animated_gif(env, name, bytes, CapePhysicsPresetData::default(), Some(reference));
    }
    let image = image::load_from_memory(bytes).map_err(|e| anyhow!("Not a readable cloak: {e}"))?.to_rgba8();
    import_texture_as(env, name, &image, CapePhysicsPresetData::default(), Some(reference))
}

fn import_texture_as(
    env: &Env,
    name: &str,
    texture: &RgbaImage,
    preset: CapePhysicsPresetData,
    source_item_id: Option<&str>,
) -> Result<CapeEntry> {
    let (width, height) = texture.dimensions();
    let combined = height == width;
    if width < TEXTURE_WIDTH || width > MAX_TEXTURE_WIDTH || width % TEXTURE_WIDTH != 0 || (!combined && height * 2 != width) {
        bail!("Not a cloak texture ({width}x{height}).");
    }
    let half = |y: u32| png(&image::imageops::crop_imm(texture, 0, y, width, width / 2).to_image());
    let top = half(0)?;
    let bottom = if combined { Some(half(width / 2)?) } else { None };
    let mut entries: Vec<(&str, &[u8])> = vec![("texture.png", &top)];
    if let Some(bottom) = &bottom {
        entries.push(("elytra.png", bottom));
    }
    let (id, bundle) = write_bundle(env, name, &entries, preset, source_item_id, false)?;
    Ok(CapeEntry { id, name: name.to_string(), bundle_file: bundle, physics_preset: preset, animated: false })
}

/// Imports an animated GIF (a Store cape's art, or a Velo+ member's own GIF when `store_item_id` is None).
pub fn import_animated_gif(
    env: &Env,
    name: &str,
    gif: &[u8],
    preset: CapePhysicsPresetData,
    store_item_id: Option<&str>,
) -> Result<CapeEntry> {
    // sourceItemId marks a Store cape; without one it's a member's own GIF ("custom")
    let (id, bundle) = write_bundle(env, name, &[("frames.gif", gif)], preset, store_item_id, store_item_id.is_none())?;
    Ok(CapeEntry { id, name: name.to_string(), bundle_file: bundle, physics_preset: preset, animated: true })
}

fn open_zip(file: &Path) -> Result<zip::ZipArchive<std::io::BufReader<std::fs::File>>> {
    Ok(zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(file)?))?)
}

fn entry_bytes(zip: &mut zip::ZipArchive<std::io::BufReader<std::fs::File>>, name: &str) -> Result<Option<Vec<u8>>> {
    let mut entry = match zip.by_name(name) {
        Ok(entry) => entry,
        Err(zip::result::ZipError::FileNotFound) => return Ok(None),
        Err(e) => return Err(e.into()),
    };
    let mut out = Vec::new();
    entry.read_to_end(&mut out)?;
    Ok(Some(out))
}

/// SHA-256 of an animated bundle's frames.gif, remembered per file + modification time.
pub fn gif_sha(entry: &CapeEntry) -> Result<Option<String>> {
    let key = (entry.bundle_file.clone(), files::modified_millis(&entry.bundle_file)?);
    if let Some(known) = caches().gif_sha.get(&key) {
        return Ok(Some(known.clone()));
    }
    let Some(gif) = entry_bytes(&mut open_zip(&entry.bundle_file)?, "frames.gif")? else {
        return Ok(None);
    };
    let sha: String = Sha256::digest(&gif).iter().map(|b| format!("{b:02x}")).collect();
    caches().gif_sha.insert(key, sha.clone());
    Ok(Some(sha))
}

/// Swaps a Store cloak's art in place: same bundle, id, physics and meta - only frames.gif is new.
pub fn replace_gif(entry: &CapeEntry, gif: &[u8]) -> Result<()> {
    let file = &entry.bundle_file;
    let temp = file.with_file_name(format!("{}.tmp", files::name(file)));
    let run = || -> Result<()> {
        let mut old = open_zip(file)?;
        let mut zip = zip::ZipWriter::new(std::fs::File::create(&temp)?);
        zip.start_file("frames.gif", SimpleFileOptions::default())?;
        zip.write_all(gif)?;
        for i in 0..old.len() {
            let mut e = old.by_index(i)?;
            if e.name() == "frames.gif" {
                continue;
            }
            zip.start_file(e.name().to_string(), SimpleFileOptions::default())?;
            std::io::copy(&mut e, &mut zip)?;
        }
        zip.finish()?;
        Ok(())
    };
    if let Err(e) = run() {
        let _ = files::delete_if_exists(&temp);
        return Err(e);
    }
    std::fs::rename(&temp, file)?;
    Ok(())
}

/// Renames a cloak in place: only meta.json's name changes (art, physics and id stay).
pub fn rename(entry: &CapeEntry, name: &str) -> Result<()> {
    let file = &entry.bundle_file;
    let temp = file.with_file_name(format!("{}.tmp", files::name(file)));
    let run = || -> Result<()> {
        let mut old = open_zip(file)?;
        let mut zip = zip::ZipWriter::new(std::fs::File::create(&temp)?);
        for i in 0..old.len() {
            let mut e = old.by_index(i)?;
            let entry_name = e.name().to_string();
            zip.start_file(entry_name.clone(), SimpleFileOptions::default())?;
            if entry_name == "meta.json" {
                let mut text = String::new();
                e.read_to_string(&mut text)?;
                let mut meta: Value = serde_json::from_str(&text).unwrap_or_else(|_| Value::Object(Map::new()));
                if let Some(object) = meta.as_object_mut() {
                    object.insert("name".into(), Value::String(name.to_string()));
                }
                zip.write_all(gson::to_string(&meta)?.as_bytes())?;
            } else {
                std::io::copy(&mut e, &mut zip)?;
            }
        }
        zip.finish()?;
        Ok(())
    };
    if let Err(e) = run() {
        let _ = files::delete_if_exists(&temp);
        return Err(e);
    }
    std::fs::rename(&temp, file)?;
    Ok(())
}

pub fn export_bundle(entry: &CapeEntry, destination: &Path) -> Result<()> {
    if entry.animated {
        bail!("Animated cloaks are Velo Store items and can't be exported");
    }
    files::copy_replace(&entry.bundle_file, destination)?;
    Ok(())
}

fn bundle_entry_bytes(entry: &CapeEntry, name: &str) -> Result<Vec<u8>> {
    entry_bytes(&mut open_zip(&entry.bundle_file)?, name)?
        .with_context(|| format!("Cloak bundle is missing its {name}: {}", entry.bundle_file.display()))
}

/// Raw `texture.png` bytes.
pub fn texture_bytes(entry: &CapeEntry) -> Result<Vec<u8>> {
    bundle_entry_bytes(entry, "texture.png")
}

/// Raw `frames.gif` bytes of an animated bundle.
pub fn gif_bytes(entry: &CapeEntry) -> Result<Vec<u8>> {
    bundle_entry_bytes(entry, "frames.gif")
}

pub fn delete(env: &Env, entry: &CapeEntry) -> Result<()> {
    files::delete_if_exists(&entry.bundle_file)?;
    if equipped_cape_id(env).as_deref() == Some(entry.id.as_str()) {
        unequip(env)?;
    }
    Ok(())
}

#[derive(Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub(crate) struct EquipState {
    #[serde(skip_serializing_if = "Option::is_none")]
    equipped_cape_id: Option<String>,
    #[serde(flatten)]
    unknown: Map<String, Value>,
}

pub fn equipped_cape_id(env: &Env) -> Option<String> {
    // a file the game is writing right now is read again, not taken as "no cloak"
    let mut value = crate::locker_files::read_object(&velo_paths::account_config(env, EQUIP_STATE_FILE));
    gson::strip_nulls(&mut value);
    serde_json::from_value::<EquipState>(value).ok()?.equipped_cape_id
}

/// Runs after the equipped cape changed.
pub static EQUIP_LISTENERS: Listeners = Listeners::new();

pub fn equip(env: &Env, cape_id: &str) -> Result<()> {
    crate::locker_files::request_show(env, Some("cape"));
    save_equip_state(env, Some(cape_id))
}

pub fn unequip(env: &Env) -> Result<()> {
    save_equip_state(env, None)
}

fn save_equip_state(env: &Env, cape_id: Option<&str>) -> Result<()> {
    velo_paths::ensure_directories(env)?;
    let state = EquipState { equipped_cape_id: cape_id.map(str::to_string), unknown: Map::new() };
    crate::locker_files::write(&velo_paths::account_config(env, EQUIP_STATE_FILE), gson::to_string(&state)?)
        .context("Failed to save cloak equip state")?;
    EQUIP_LISTENERS.run();
    Ok(())
}

/// A bundle's metadata as of its size + modified time, so pages don't reopen every cape on each rebuild.
fn cached_metadata(bundle: &Path) -> Option<CapeEntry> {
    let (Ok(modified), Ok(meta)) = (files::modified_millis(bundle), std::fs::metadata(bundle)) else {
        return read_metadata(bundle);
    };
    if let Some((m, s, entry)) = caches().meta.get(bundle) {
        if *m == modified && *s == meta.len() {
            return entry.clone();
        }
    }
    let entry = read_metadata(bundle);
    caches().meta.insert(bundle.to_path_buf(), (modified, meta.len(), entry.clone()));
    entry
}

fn read_metadata(bundle: &Path) -> Option<CapeEntry> {
    // only the central directory and the two small entries are read
    let mut zip = open_zip(bundle).ok()?;
    let meta: Meta = gson::from_str(&String::from_utf8_lossy(&entry_bytes(&mut zip, "meta.json").ok()??)).ok()?;
    let preset = match entry_bytes(&mut zip, "physics.json").ok()? {
        Some(bytes) => gson::from_str::<Option<CapePhysicsPresetData>>(&String::from_utf8_lossy(&bytes))
            .ok()?
            .unwrap_or_default(),
        None => CapePhysicsPresetData::default(),
    };
    let animated = zip.index_for_name("frames.gif").is_some();
    // animated capes come from the Velo Store (it records the item id) or a Velo+ member's own GIF import
    if animated && meta.source_item_id.is_none() && !meta.custom {
        return None;
    }
    caches().source_items.insert(bundle.to_path_buf(), meta.source_item_id.clone().unwrap_or_default());
    Some(CapeEntry {
        id: meta.id.unwrap_or_default(),
        name: meta.name.unwrap_or_default(),
        bundle_file: bundle.to_path_buf(),
        physics_preset: preset,
        animated,
    })
}
