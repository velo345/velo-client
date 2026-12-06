//! Where a profile remembers a pack by its file name, so an update that renames the file keeps it switched on and in
//! its place: `options.txt` (`resourcePacks`, `incompatibleResourcePacks`) for resource packs; for shader packs the
//! game's `config/velo-shaderpack.json`, Iris' `config/iris.properties` and the pack's own settings file next to it.
//! No Java counterpart (the Java launcher left these alone).

use crate::data::installed_assets::Kind;
use crate::options;
use std::io;
use std::path::Path;

/// The pack file `old` in `game_dir` is now `new`. Whatever can't be read or isn't there stays as it is.
pub fn renamed(game_dir: &Path, kind: Kind, old: &str, new: &str) {
    if old == new || old.is_empty() || new.is_empty() {
        return;
    }
    let result = match kind {
        Kind::Mod => Ok(()),
        Kind::ResourcePack => resource_pack_renamed(&game_dir.join("options.txt"), old, new),
        Kind::ShaderPack => shader_pack_renamed(game_dir, old, new),
    };
    if let Err(e) = result {
        crate::log::warn(format!("Couldn't carry {old} -> {new} over in {}: {e}", game_dir.display()));
    }
}

/// `resourcePacks:["vanilla","file/Old.zip"]`: the entry is swapped where it stands, so the order stays.
fn resource_pack_renamed(options_txt: &Path, old: &str, new: &str) -> io::Result<()> {
    let mut all = options::lines(options_txt)?;
    let (from, to) = (format!("file/{old}"), format!("file/{new}"));
    let mut changed = false;
    for line in all.iter_mut() {
        let Some(key) = ["resourcePacks:", "incompatibleResourcePacks:"].into_iter().find(|k| line.starts_with(k)) else { continue };
        let Ok(mut packs) = serde_json::from_str::<Vec<String>>(&line[key.len()..]) else { continue };
        if !packs.contains(&from) {
            continue;
        }
        if packs.contains(&to) {
            packs.retain(|p| *p != from);
        } else {
            packs.iter_mut().filter(|p| **p == from).for_each(|p| p.clone_from(&to));
        }
        *line = format!("{key}{}", serde_json::to_string(&packs)?);
        changed = true;
    }
    if changed {
        options::write_lines(options_txt, &all)?;
    }
    Ok(())
}

fn shader_pack_renamed(game_dir: &Path, old: &str, new: &str) -> io::Result<()> {
    let config = game_dir.join("config");
    let saved = config.join("velo-shaderpack.json");
    if let Ok(text) = std::fs::read_to_string(&saved) {
        if let Ok(mut json) = serde_json::from_str::<serde_json::Value>(&text) {
            if json.get("pack").and_then(|p| p.as_str()).map(str::trim) == Some(old) {
                json["pack"] = new.into();
                std::fs::write(&saved, json.to_string())?;
            }
        }
    }
    let iris = config.join("iris.properties");
    if let Ok(text) = std::fs::read_to_string(&iris) {
        let mut changed = false;
        let lines: Vec<String> = text
            .lines()
            .map(|line| match line.strip_prefix("shaderPack=") {
                Some(value) if property_value(value) == old => {
                    changed = true;
                    format!("shaderPack={}", property_escape(new))
                }
                _ => line.to_string(),
            })
            .collect();
        if changed {
            std::fs::write(&iris, lines.join("\n") + "\n")?;
        }
    }
    // Iris keeps a pack's own settings in "<pack file name>.txt" beside it
    let packs = game_dir.join("shaderpacks");
    let (old_settings, new_settings) = (packs.join(format!("{old}.txt")), packs.join(format!("{new}.txt")));
    if old_settings.is_file() && !new_settings.exists() {
        std::fs::copy(old_settings, new_settings)?;
    }
    Ok(())
}

/// A `java.util.Properties` value as written by `store` (ASCII names: a backslash before the next character).
fn property_value(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut chars = raw.chars();
    while let Some(c) = chars.next() {
        match c {
            '\\' => out.extend(chars.next()),
            c => out.push(c),
        }
    }
    out
}

fn property_escape(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for (i, c) in value.chars().enumerate() {
        if matches!(c, '\\' | '=' | ':' | '#' | '!') || (c == ' ' && i == 0) {
            out.push('\\');
        }
        out.push(c);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn temp_dir() -> PathBuf {
        let dir = std::env::temp_dir().join(format!("velo-pack-refs-{}", crate::files::uuid()));
        std::fs::create_dir_all(dir.join("config")).unwrap();
        std::fs::create_dir_all(dir.join("shaderpacks")).unwrap();
        dir
    }

    fn line(dir: &Path, key: &str) -> String {
        std::fs::read_to_string(dir.join("options.txt")).unwrap().lines().find(|l| l.starts_with(key)).unwrap().to_string()
    }

    #[test]
    fn resource_pack_keeps_its_place_in_options_txt() {
        let dir = temp_dir();
        std::fs::write(
            dir.join("options.txt"),
            "fov:0.0\nresourcePacks:[\"vanilla\",\"file/Other.zip\",\"file/Faithful 32x - 1.0.zip\",\"file/Top.zip\"]\nincompatibleResourcePacks:[\"file/Faithful 32x - 1.0.zip\"]\nlang:en_us\n",
        )
        .unwrap();
        renamed(&dir, Kind::ResourcePack, "Faithful 32x - 1.0.zip", "Faithful 32x - 1.1.zip");
        assert_eq!(line(&dir, "resourcePacks:"), "resourcePacks:[\"vanilla\",\"file/Other.zip\",\"file/Faithful 32x - 1.1.zip\",\"file/Top.zip\"]");
        assert_eq!(line(&dir, "incompatibleResourcePacks:"), "incompatibleResourcePacks:[\"file/Faithful 32x - 1.1.zip\"]");
        assert_eq!(line(&dir, "fov:"), "fov:0.0");
        assert_eq!(line(&dir, "lang:"), "lang:en_us");
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn a_pack_that_was_off_stays_off_and_the_file_untouched() {
        let dir = temp_dir();
        let text = "resourcePacks:[\"vanilla\",\"file/Other.zip\"]\nincompatibleResourcePacks:[]\n";
        std::fs::write(dir.join("options.txt"), text).unwrap();
        renamed(&dir, Kind::ResourcePack, "Old.zip", "New.zip");
        assert_eq!(std::fs::read_to_string(dir.join("options.txt")).unwrap(), text);
        // no options.txt at all: none is made
        std::fs::remove_file(dir.join("options.txt")).unwrap();
        renamed(&dir, Kind::ResourcePack, "Old.zip", "New.zip");
        assert!(!dir.join("options.txt").exists());
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn shader_selection_follows_the_new_file() {
        let dir = temp_dir();
        let saved = dir.join("config").join("velo-shaderpack.json");
        let iris = dir.join("config").join("iris.properties");
        std::fs::write(&saved, r#"{"pack":"Pack_r5.4.zip"}"#).unwrap();
        std::fs::write(&iris, "#comment\nenableShaders=true\nshaderPack=Pack_r5.4.zip\n").unwrap();
        std::fs::write(dir.join("shaderpacks").join("Pack_r5.4.zip.txt"), "shadowQuality=2\n").unwrap();
        renamed(&dir, Kind::ShaderPack, "Pack_r5.4.zip", "Pack_r5.5.zip");
        assert_eq!(std::fs::read_to_string(&saved).unwrap(), r#"{"pack":"Pack_r5.5.zip"}"#);
        assert_eq!(std::fs::read_to_string(&iris).unwrap(), "#comment\nenableShaders=true\nshaderPack=Pack_r5.5.zip\n");
        assert_eq!(std::fs::read_to_string(dir.join("shaderpacks").join("Pack_r5.5.zip.txt")).unwrap(), "shadowQuality=2\n");
        // another pack's update leaves the selection alone
        renamed(&dir, Kind::ShaderPack, "Else_1.zip", "Else_2.zip");
        assert_eq!(std::fs::read_to_string(&saved).unwrap(), r#"{"pack":"Pack_r5.5.zip"}"#);
        assert_eq!(std::fs::read_to_string(&iris).unwrap(), "#comment\nenableShaders=true\nshaderPack=Pack_r5.5.zip\n");
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn properties_escapes_round_trip() {
        assert_eq!(property_value(r"A\:B\=C v1.zip"), "A:B=C v1.zip");
        assert_eq!(property_escape("A:B=C v1.zip"), r"A\:B\=C v1.zip");
    }
}
