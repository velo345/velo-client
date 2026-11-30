//! The two calls of `data/OgBadgeSetting` that the heartbeat makes (the default of `Hooks::og_badge_eligible`).

use crate::json::{compact, object};
use serde_json::{json, Value};
use std::path::Path;

fn read(file: &Path) -> Value {
    std::fs::read_to_string(file)
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .filter(Value::is_object)
        .unwrap_or_else(|| json!({}))
}

fn flag(value: &Value, key: &str) -> bool {
    crate::json::bool_of(value, key)
}

/// `setEligible(eligible)`, then `thanked()`.
pub fn set_eligible(config_dir: &Path, eligible: bool) -> bool {
    let file = config_dir.join("og-badge.json");
    let current = read(&file);
    if flag(&current, "eligible") != eligible {
        let mut next = current.clone();
        if let Some(map) = next.as_object_mut() {
            for key in ["use", "eligible", "thanked"] {
                let kept = object([(key, flag(&current, key).into())]);
                map.insert(key.to_string(), kept[key].clone());
            }
            map.insert("eligible".into(), eligible.into());
        }
        if std::fs::create_dir_all(config_dir).is_ok() {
            let _ = std::fs::write(&file, compact(&next));
        }
    }
    flag(&read(&file), "thanked")
}
