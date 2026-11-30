//! Gson's behaviour where it shows on the wire or on disk: `JsonObject.toString()` and the lenient getters.

use serde::de::DeserializeOwned;
use serde_json::{Map, Value};

/// `JsonElement.toString()`: compact, insertion order, nulls kept, no HTML escaping.
pub fn compact(value: &Value) -> String {
    let text = serde_json::to_string(value).unwrap_or_else(|_| "null".into());
    // the two characters Gson always escapes; neither can occur outside a string
    text.replace('\u{2028}', "\\u2028").replace('\u{2029}', "\\u2029")
}

/// `getAsString()` on a primitive.
pub fn as_string(value: &Value) -> Option<String> {
    match value {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        Value::Bool(b) => Some(b.to_string()),
        _ => None,
    }
}

/// `getAsLong()` (also takes numbers written as text).
pub fn as_long(value: &Value) -> Option<i64> {
    match value {
        Value::Number(n) => n.as_i64().or_else(|| n.as_f64().map(|f| f as i64)),
        Value::String(s) => s.parse().ok(),
        _ => None,
    }
}

/// `getAsInt()`.
pub fn as_int(value: &Value) -> Option<i32> {
    as_long(value).map(|n| n as i32)
}

pub fn as_double(value: &Value) -> Option<f64> {
    match value {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.parse().ok(),
        _ => None,
    }
}

/// `getAsBoolean()`: text goes through `Boolean.parseBoolean`.
pub fn as_bool(value: &Value) -> Option<bool> {
    match value {
        Value::Bool(b) => Some(*b),
        Value::String(s) => Some(s.eq_ignore_ascii_case("true")),
        Value::Number(_) => Some(false),
        _ => None,
    }
}

pub fn str_of(object: &Value, key: &str) -> Option<String> {
    object.get(key).and_then(as_string)
}

pub fn long_of(object: &Value, key: &str) -> Option<i64> {
    object.get(key).and_then(as_long)
}

pub fn bool_of(object: &Value, key: &str) -> bool {
    object.get(key).and_then(as_bool).unwrap_or(false)
}

/// `new JsonObject()` plus `addProperty` calls, in order.
pub fn object<const N: usize>(entries: [(&str, Value); N]) -> Value {
    let mut map = Map::new();
    for (key, value) in entries {
        map.insert(key.to_string(), value);
    }
    Value::Object(map)
}

/// `GSON.fromJson(element, Type)`: a null member keeps the field's default.
pub fn from_value<T: DeserializeOwned>(value: &Value) -> serde_json::Result<T> {
    fn strip(value: &mut Value) {
        match value {
            Value::Object(map) => {
                map.retain(|_, v| !v.is_null());
                map.values_mut().for_each(strip);
            }
            Value::Array(items) => items.iter_mut().for_each(strip),
            _ => {}
        }
    }
    let mut copy = value.clone();
    strip(&mut copy);
    serde_json::from_value(copy)
}

/// `Double.toString`.
pub fn java_double(d: f64) -> String {
    if d == 0.0 {
        return if d.is_sign_negative() { "-0.0".into() } else { "0.0".into() };
    }
    if d.is_nan() {
        return "NaN".into();
    }
    if d.is_infinite() {
        return if d > 0.0 { "Infinity".into() } else { "-Infinity".into() };
    }
    let a = d.abs();
    if (1e-3..1e7).contains(&a) {
        let s = format!("{d}");
        if s.contains('.') {
            s
        } else {
            format!("{s}.0")
        }
    } else {
        let s = format!("{d:e}");
        let (mantissa, exponent) = s.split_once('e').unwrap_or((&s, "0"));
        let dot = if mantissa.contains('.') { "" } else { ".0" };
        format!("{mantissa}{dot}E{exponent}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn doubles_like_java() {
        for (d, s) in [(120.0, "120.0"), (12.345, "12.345"), (0.0, "0.0"), (1e7, "1.0E7"), (1.5e-4, "1.5E-4")] {
            assert_eq!(java_double(d), s);
        }
    }
}
