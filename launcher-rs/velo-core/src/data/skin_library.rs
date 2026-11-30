//! `data/SkinLibrary`: your saved skins (`<root>/skins/`), shared with the in-game Skins screen - same files and
//! format. Add one from a player's name/UUID (from Mojang) or a PNG, then equip it on your Minecraft account.

use crate::env::Env;
use crate::files::{self, Listeners};
use crate::{download, gson, services};
use anyhow::{bail, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io::Read;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::Duration;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Skin {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    pub slim: bool,
    pub added: i64,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

impl Skin {
    fn id(&self) -> &str {
        self.id.as_deref().unwrap_or_default()
    }
}

#[derive(Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub(crate) struct Data {
    skins: Vec<Skin>,
    #[serde(skip_serializing_if = "Option::is_none")]
    equipped_id: Option<String>,
    #[serde(flatten)]
    unknown: Map<String, Value>,
}

static LOCK: Mutex<()> = Mutex::new(());

pub fn dir(env: &Env) -> PathBuf {
    env.root.join("skins")
}

pub fn png(env: &Env, skin: &Skin) -> PathBuf {
    dir(env).join(format!("{}.png", skin.id()))
}

fn load(env: &Env) -> Data {
    let mut data: Data = std::fs::read_to_string(dir(env).join("library.json")).ok().and_then(|t| gson::from_str(&t).ok()).unwrap_or_default();
    data.skins.retain(|s| dir(env).join(format!("{}.png", s.id())).exists());
    data
}

fn save(env: &Env, data: &Data) -> Result<()> {
    files::write_in(&dir(env).join("library.json"), gson::to_string(data)?)?;
    Ok(())
}

pub fn all(env: &Env) -> Vec<Skin> {
    let _g = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    load(env).skins
}

pub fn equipped_id(env: &Env) -> Option<String> {
    let _g = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    load(env).equipped_id
}

/// Run after the equipped skin changed (the Locker keeps the worn loadout in step).
pub static LISTENERS: Listeners = Listeners::new();

pub fn mark_equipped(env: &Env, skin: &Skin) -> Result<()> {
    {
        let _g = LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let mut data = load(env);
        data.equipped_id = skin.id.clone();
        save(env, &data)?;
    }
    LISTENERS.run();
    Ok(())
}

/// Adds a skin PNG (64x64 or legacy 64x32).
pub fn add_png(env: &Env, name: &str, bytes: &[u8], slim: bool) -> Result<Skin> {
    let image = image::load_from_memory(bytes).ok();
    if !image.as_ref().is_some_and(|i| i.width() == 64 && (i.height() == 64 || i.height() == 32)) {
        bail!("A skin must be a 64x64 (or old 64x32) PNG");
    }
    let _g = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut data = load(env);
    let skin = Skin {
        id: Some(files::uuid().replace('-', "")),
        name: Some(if files::strip(name).is_empty() { "Skin".into() } else { files::trim(name).into() }),
        slim,
        added: files::now_millis(),
        unknown: Map::new(),
    };
    std::fs::create_dir_all(dir(env))?;
    std::fs::write(png(env, &skin), bytes)?;
    data.skins.insert(0, skin.clone());
    save(env, &data)?;
    Ok(skin)
}

fn pixels(bytes: &[u8]) -> Option<(u32, u32, Vec<u8>)> {
    let image = image::load_from_memory(bytes).ok()?.to_rgba8();
    Some((image.width(), image.height(), image.into_raw()))
}

/// A saved skin with exactly these pixels (the file's encoding doesn't matter), or None.
pub fn find_same(env: &Env, bytes: &[u8]) -> Option<Skin> {
    let wanted = pixels(bytes)?;
    all(env).into_iter().find(|skin| std::fs::read(png(env, skin)).ok().and_then(|b| pixels(&b)).is_some_and(|have| have == wanted))
}

fn get_text(url: &str) -> Result<(u16, String)> {
    let mut response = download::agent(Duration::from_secs(15)).get(url).call()?;
    let status = response.status().as_u16();
    Ok((status, response.body_mut().read_to_string().unwrap_or_default()))
}

/// Copies a player's current skin (by username or UUID) from Mojang.
pub fn add_from_player(env: &Env, name_or_uuid: &str) -> Result<Skin> {
    let query = files::trim(name_or_uuid);
    let mut uuid = query.replace('-', "");
    let mut display_name = query.to_string();
    if !(uuid.len() == 32 && uuid.bytes().all(|b| b.is_ascii_hexdigit())) {
        let (status, body) = get_text(&format!("https://api.mojang.com/users/profiles/minecraft/{query}"))?;
        if status != 200 {
            bail!("No Minecraft player called \"{query}\"");
        }
        let json: Value = serde_json::from_str(&body)?;
        use crate::gson::Tree;
        uuid = json.text("id").context("no id")?;
        display_name = json.text("name").context("no name")?;
    }
    let (status, body) = get_text(&format!("https://sessionserver.mojang.com/session/minecraft/profile/{uuid}"))?;
    if status != 200 {
        bail!("Couldn't load that player's profile");
    }
    use crate::gson::Tree;
    let json: Value = serde_json::from_str(&body)?;
    display_name = json.text("name").unwrap_or(display_name);
    for property in json.array("properties").context("no properties")? {
        if property.text("name").as_deref() != Some("textures") {
            continue;
        }
        let decoded = files::base64_decode(&property.text("value").context("no value")?).context("bad texture data")?;
        let textures: Value = serde_json::from_slice(&decoded)?;
        let Some(skin) = textures.get("textures").and_then(|t| t.get("SKIN")) else {
            break;
        };
        let slim = skin.get("metadata").is_some_and(|m| m.text("model").as_deref() == Some("slim"));
        let url = skin.text("url").context("no url")?.replace("http://", "https://");
        let mut response = download::agent(Duration::from_secs(20)).get(&url).call()?;
        let mut bytes = Vec::new();
        response.body_mut().as_reader().read_to_end(&mut bytes)?;
        return add_png(env, &display_name, &bytes, slim);
    }
    bail!("{display_name} uses the default skin")
}

pub fn delete(env: &Env, skin: &Skin) -> Result<()> {
    let _g = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut data = load(env);
    data.skins.retain(|s| s.id != skin.id);
    if skin.id == data.equipped_id {
        data.equipped_id = None;
    }
    save(env, &data)?;
    files::delete_if_exists(&png(env, skin))?;
    Ok(())
}

pub fn rename(env: &Env, skin: &Skin, name: &str) -> Result<()> {
    let _g = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut data = load(env);
    for s in data.skins.iter_mut().filter(|s| s.id == skin.id) {
        s.name = Some(files::trim(name).to_string());
    }
    save(env, &data)
}

/// Uploads the skin to the signed-in Minecraft account (Mojang's API).
pub fn equip(env: &Env, skin: &Skin, minecraft_access_token: &str, uuid: &str) -> Result<()> {
    let bytes = std::fs::read(png(env, skin))?;
    let boundary = format!("----velo{}", files::uuid().replace('-', ""));
    let mut body = Vec::new();
    body.extend(format!("--{boundary}\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n{}\r\n", if skin.slim { "slim" } else { "classic" }).bytes());
    body.extend(format!("--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\nContent-Type: image/png\r\n\r\n").bytes());
    body.extend(&bytes);
    body.extend(format!("\r\n--{boundary}--\r\n").bytes());
    let response = download::agent(Duration::from_secs(30))
        .post("https://api.minecraftservices.com/minecraft/profile/skins")
        .header("Authorization", format!("Bearer {minecraft_access_token}"))
        .header("Content-Type", format!("multipart/form-data; boundary={boundary}"))
        .send(&body[..])?;
    match response.status().as_u16() {
        401 => bail!("Your session expired - sign in again"),
        429 => bail!("Too many skin changes - wait a minute and try again"),
        s if s / 100 != 2 => bail!("Mojang refused the skin (HTTP {s})"),
        _ => {}
    }
    mark_equipped(env, skin)?;
    services::get().skin_uploaded(uuid, &bytes);
    Ok(())
}
