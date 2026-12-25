//! `data/AppliedModpack` and `AppliedModpackStore`: the modpack applied to a profile.

use crate::env::Env;
use crate::store;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io;
use std::path::PathBuf;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct AppliedModpack {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub project_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub version_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub version_number: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub icon_url: Option<String>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

fn file(env: &Env, instance_id: &str) -> PathBuf {
    env.instance_dir(instance_id).join("applied-modpack.json")
}

pub fn load(env: &Env, instance_id: &str) -> Option<AppliedModpack> {
    store::read(&file(env, instance_id))
}

pub fn save(env: &Env, instance_id: &str, modpack: &AppliedModpack) -> io::Result<()> {
    store::write(&file(env, instance_id), modpack)
}
