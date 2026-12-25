//! For `gate/data.sh` only: one data file read into the launcher's own type and written back.

use crate::data::{applied_modpack::AppliedModpack, cape_library, datapacks::DatapackAsset, installed_assets::InstalledAsset};
use crate::data::{interface_prefs::InterfacePrefs, profiles::ProfileData, skin_library, wear};
use crate::{gson, theme};
use serde::de::DeserializeOwned;
use serde::Serialize;

fn again<T: DeserializeOwned + Serialize>(text: &str) -> Option<String> {
    gson::to_string(&gson::from_str::<T>(text).ok()?).ok()
}

#[doc(hidden)]
pub fn rewrite(kind: &str, text: &str) -> Option<String> {
    match kind {
        "assets" => again::<Vec<InstalledAsset>>(text),
        "modpack" => again::<AppliedModpack>(text),
        "datapacks" => again::<Vec<DatapackAsset>>(text),
        "theme" => again::<theme::store::Persisted>(text),
        "customthemes" => again::<theme::store::Themes>(text),
        "interface" => again::<InterfacePrefs>(text),
        "skins" => again::<skin_library::Data>(text),
        "profile" => again::<ProfileData>(text),
        "cape" => again::<cape_library::EquipState>(text),
        "wear" => wear::rewrite(text),
        _ => None,
    }
}
