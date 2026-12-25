//! `ui/OwnerView` (the owner's panel: cosmetics, bundles, collections, players, partner servers, reports) with
//! `OwnerPlayers`, `OwnerReports`, `OwnerPartners` and `OwnerPreviews`. Every call goes to the Velo server, which checks
//! the caller again; the page itself is only reachable from the Store's crown button.

use serde_json::Value;

pub mod partners;
pub mod players;
mod demo;
pub mod previews;
pub mod reports;
pub mod view;

pub use view::{show, show_bundles_tab};

/// A string field of a JSON object, `fallback` when missing or null.
pub(crate) fn str_or(o: &Value, key: &str, fallback: &str) -> String {
    match o.get(key) {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Null) | None => fallback.to_string(),
        Some(other) => other.to_string(),
    }
}

pub(crate) fn int_of(o: &Value, key: &str) -> i64 {
    o.get(key).and_then(Value::as_f64).map_or(0, |v| v as i64)
}

pub(crate) fn flag(o: &Value, key: &str) -> bool {
    o.get(key).and_then(Value::as_bool).unwrap_or(false)
}

pub(crate) fn array(o: &Value, key: &str) -> Vec<Value> {
    o.get(key).and_then(Value::as_array).cloned().unwrap_or_default()
}
