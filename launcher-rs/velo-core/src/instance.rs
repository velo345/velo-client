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

    /// "Reserve memory up front" (Rust only, not in Java): `None` = Automatic, `Some(false)` = off. Kept in the unknown
    /// keys so an Automatic profile's file stays byte-for-byte what Java writes.
    pub fn reserve_memory(&self) -> Option<bool> {
        self.unknown.get(RESERVE_MEMORY_KEY).and_then(Value::as_bool)
    }

    /// "Low memory mode" (opt-in, off by default): about 0.6 GB less RAM for more garbage collection pauses.
    pub fn low_memory(&self) -> bool {
        self.unknown.get(LOW_MEMORY_KEY).and_then(Value::as_bool).unwrap_or(false)
    }

    pub fn with_low_memory(&self, on: bool) -> Instance {
        let mut copy = self.clone();
        if on {
            copy.unknown.insert(LOW_MEMORY_KEY.to_string(), Value::Bool(true));
        } else {
            copy.unknown.remove(LOW_MEMORY_KEY);
        }
        copy
    }

    /// The sandbox switch (opt-in, off by default). Like the reserve setting it lives in the unknown keys.
    pub fn sandbox(&self) -> bool {
        self.unknown.get(SANDBOX_KEY).and_then(Value::as_bool).unwrap_or(false)
    }

    pub fn with_sandbox(&self, on: bool) -> Instance {
        let mut copy = self.clone();
        if on {
            copy.unknown.insert(SANDBOX_KEY.to_string(), Value::Bool(true));
        } else {
            copy.unknown.remove(SANDBOX_KEY);
        }
        copy
    }

    pub fn with_reserve_memory(&self, value: Option<bool>) -> Instance {
        let mut copy = self.clone();
        match value {
            Some(v) => copy.unknown.insert(RESERVE_MEMORY_KEY.to_string(), Value::Bool(v)),
            None => copy.unknown.remove(RESERVE_MEMORY_KEY),
        };
        copy
    }
}

const RESERVE_MEMORY_KEY: &str = "reserveMemory";
const LOW_MEMORY_KEY: &str = "lowMemory";
const SANDBOX_KEY: &str = "sandbox";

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
