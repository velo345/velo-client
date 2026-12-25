//! `auth/SkinFetcher`: the signed-in player's own skin and model, cached in `cache/skins/`.

use super::session::MinecraftSession;
use crate::core::Core;
use crate::http::{Client, Redirect, Request};
use crate::json;
use crate::social::skin_heads::SkinHeads;
use serde_json::Value;
use std::path::Path;
use std::sync::Arc;

const PROFILE_URL: &str = "https://api.minecraftservices.com/minecraft/profile";

#[derive(Clone, Debug, PartialEq)]
pub struct SkinData {
    pub png_bytes: Vec<u8>,
    pub slim: bool,
}

pub struct SkinFetcher {
    core: Arc<Core>,
    heads: Arc<SkinHeads>,
    client: Client,
}

impl SkinFetcher {
    pub fn new(core: Arc<Core>, heads: Arc<SkinHeads>) -> SkinFetcher {
        SkinFetcher { core, heads, client: Client::secs(10, Redirect::Never) }
    }

    /// The downloaded or cached skin, or None (offline, no skin set). Blocking.
    pub fn fetch(&self, session: &MinecraftSession) -> Option<SkinData> {
        // Dev only (launcher tour).
        if let (Some(skin), true) = (&self.core.props.tour_skin, self.core.props.launcher_tour) {
            return std::fs::read(skin).ok().map(|png_bytes| SkinData { png_bytes, slim: self.core.props.tour_skin_slim });
        }
        let skins = self.core.env.root.join("cache").join("skins");
        let cache_file = skins.join(format!("{}.png", session.uuid));
        let variant_file = skins.join(format!("{}.variant", session.uuid));
        let fresh = (|| -> Result<Option<SkinData>, Box<dyn std::error::Error>> {
            let Some((url, slim)) = self.fetch_skin_info(session.access_token())? else {
                self.heads.refresh(&session.uuid);
                return Ok(read_cached(&cache_file, &variant_file));
            };
            let bytes = self.download(&url)?;
            std::fs::create_dir_all(&skins)?;
            std::fs::write(&cache_file, &bytes)?;
            std::fs::write(&variant_file, if slim { "slim" } else { "classic" })?;
            self.heads.update(&session.uuid, &bytes);
            Ok(Some(SkinData { png_bytes: bytes, slim }))
        })();
        match fresh {
            Ok(data) => data,
            Err(_) => read_cached(&cache_file, &variant_file),
        }
    }

    fn fetch_skin_info(&self, access_token: &str) -> Result<Option<(String, bool)>, Box<dyn std::error::Error>> {
        let request = Request::get(PROFILE_URL).header("Authorization", format!("Bearer {access_token}")).timeout_secs(15);
        let response = self.client.send(request)?;
        if response.status >= 400 {
            return Err(format!("HTTP {} fetching Minecraft profile", response.status).into());
        }
        let body: Value = serde_json::from_str(&response.text()?)?;
        if !body.is_object() {
            return Err("not a profile".into());
        }
        let Some(skins) = body.get("skins") else { return Ok(None) };
        for skin in skins.as_array().ok_or("no skin list")? {
            if json::str_of(skin, "state").ok_or("skin without state")?.eq_ignore_ascii_case("ACTIVE") {
                let slim = json::str_of(skin, "variant").is_some_and(|v| v.eq_ignore_ascii_case("SLIM"));
                return Ok(Some((json::str_of(skin, "url").ok_or("skin without url")?, slim)));
            }
        }
        Ok(None)
    }

    fn download(&self, url: &str) -> Result<Vec<u8>, Box<dyn std::error::Error>> {
        let response = self.client.send(Request::get(url).timeout_secs(15))?;
        if response.status >= 400 {
            return Err(format!("HTTP {} downloading skin", response.status).into());
        }
        Ok(response.bytes()?)
    }
}

fn read_cached(cache_file: &Path, variant_file: &Path) -> Option<SkinData> {
    let png_bytes = std::fs::read(cache_file).ok()?;
    let slim = if variant_file.exists() { std::fs::read_to_string(variant_file).ok()?.trim() == "slim" } else { false };
    Some(SkinData { png_bytes, slim })
}
