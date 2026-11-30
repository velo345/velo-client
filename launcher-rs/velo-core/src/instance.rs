//! `instance/Instance` and `instance/InstanceIcon`. Field order is the Java declaration order. The rest of the Java
//! package (`InstancePaths`, `InstanceStore`, `BuiltinIcons`, `ProfileArchive`) is in the submodules.

pub mod archive;
pub mod builtin_icons;
pub mod paths;
pub mod store;

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Icon {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub kind: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub value: Option<String>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

impl Icon {
    pub fn builtin(id: &str) -> Icon {
        Icon { kind: Some("BUILTIN".into()), value: Some(id.into()), unknown: Map::new() }
    }

    /// A custom picture: `icon.png` next to instance.json is the truth, the value stays empty.
    pub fn custom() -> Icon {
        Icon { kind: Some("CUSTOM".into()), value: Some(String::new()), unknown: Map::new() }
    }
}

impl Instance {
    /// `Instance.withSettings`.
    pub fn with_settings(&self, ram_min_mb: Option<i32>, ram_max_mb: Option<i32>, extra_jvm_args: Option<String>) -> Instance {
        Instance { ram_min_mb, ram_max_mb, extra_jvm_args, ..self.clone() }
    }
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Instance {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mc_version: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub icon: Option<Icon>,
    pub created_at_epoch_millis: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ram_min_mb: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ram_max_mb: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub extra_jvm_args: Option<String>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}
