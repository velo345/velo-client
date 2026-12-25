//! JSON written the way Java's Gson writes it: pretty printing with HTML escaping (`to_string`), compact
//! `JsonElement.toString()` (`compact`), numbers as `Float.toString` / `Double.toString` do them.

use serde::de::DeserializeOwned;
use serde::Serialize;
use serde_json::ser::{CompactFormatter, Formatter, PrettyFormatter};
use serde_json::{Number, Value};
use std::io::{self, Write};

/// Gson also escapes these inside strings. None of them can occur outside a string in JSON, so a plain
/// replace over the finished text is exact.
pub fn to_string<T: Serialize + ?Sized>(value: &T) -> serde_json::Result<String> {
    let json = render(value, JavaNumbers(PrettyFormatter::new()))?;
    let mut out = String::with_capacity(json.len());
    for c in json.chars() {
        match c {
            '<' => out.push_str("\\u003c"),
            '>' => out.push_str("\\u003e"),
            '&' => out.push_str("\\u0026"),
            '=' => out.push_str("\\u003d"),
            '\'' => out.push_str("\\u0027"),
            '\u{2028}' => out.push_str("\\u2028"),
            '\u{2029}' => out.push_str("\\u2029"),
            _ => out.push(c),
        }
    }
    Ok(out)
}

/// `JsonElement.toString()`: compact, no HTML escaping.
pub fn compact<T: Serialize + ?Sized>(value: &T) -> serde_json::Result<String> {
    let json = render(value, JavaNumbers(CompactFormatter))?;
    Ok(json.replace('\u{2028}', "\\u2028").replace('\u{2029}', "\\u2029"))
}

/// A tree as `Gson.toJson(JsonElement)` writes it: null object members are left out (array nulls stay).
pub fn tree_to_string(value: &Value) -> serde_json::Result<String> {
    let mut copy = value.clone();
    strip_nulls(&mut copy);
    to_string(&copy)
}

fn render<T: Serialize + ?Sized, F: Formatter>(value: &T, formatter: F) -> serde_json::Result<String> {
    let mut out = Vec::with_capacity(256);
    value.serialize(&mut serde_json::Serializer::with_formatter(&mut out, formatter))?;
    Ok(String::from_utf8_lossy(&out).into_owned())
}

/// A `null` member means "keep the default", as it does for Gson's primitive fields.
pub fn from_str<T: DeserializeOwned>(text: &str) -> serde_json::Result<T> {
    let mut value: Value = serde_json::from_str(text)?;
    strip_nulls(&mut value);
    serde_json::from_value(value)
}

pub fn strip_nulls(value: &mut Value) {
    match value {
        Value::Object(map) => {
            map.retain(|_, v| !v.is_null());
            map.values_mut().for_each(strip_nulls);
        }
        Value::Array(items) => items.iter_mut().for_each(strip_nulls),
        _ => {}
    }
}

/// `Double.toString` (and, given a float's shortest digits, `Float.toString`).
fn java_decimal(scientific: &str) -> String {
    // scientific is Rust's `{:e}`: "-1.2345e-7", the shortest digits that round-trip.
    let (mantissa, exponent) = scientific.split_once('e').unwrap_or((scientific, "0"));
    let exponent: i32 = exponent.parse().unwrap_or(0);
    let (sign, mantissa) = mantissa.strip_prefix('-').map_or(("", mantissa), |m| ("-", m));
    let digits: String = mantissa.chars().filter(char::is_ascii_digit).collect();
    if digits.chars().all(|c| c == '0') {
        return format!("{sign}0.0");
    }
    if (-3..7).contains(&exponent) {
        let point = exponent + 1;
        if point <= 0 {
            format!("{sign}0.{}{digits}", "0".repeat((-point) as usize))
        } else if point as usize >= digits.len() {
            format!("{sign}{digits}{}.0", "0".repeat(point as usize - digits.len()))
        } else {
            format!("{sign}{}.{}", &digits[..point as usize], &digits[point as usize..])
        }
    } else {
        let rest = if digits.len() > 1 { &digits[1..] } else { "0" };
        format!("{sign}{}.{rest}E{exponent}", &digits[..1])
    }
}

pub fn java_double(value: f64) -> String {
    java_decimal(&format!("{value:e}"))
}

pub fn java_float(value: f32) -> String {
    java_decimal(&format!("{value:e}"))
}

/// A Java `float` put into a JSON tree: 0.6f stays "0.6", not 0.6000000238418579.
pub fn float(value: f32) -> Value {
    format!("{value}").parse::<f64>().ok().and_then(Number::from_f64).map_or(Value::Null, Value::Number)
}

struct JavaNumbers<F>(F);

macro_rules! delegate {
    ($($name:ident($($arg:ident: $type:ty),*);)*) => {
        $(fn $name<W: ?Sized + Write>(&mut self, writer: &mut W $(, $arg: $type)*) -> io::Result<()> {
            self.0.$name(writer $(, $arg)*)
        })*
    };
}

impl<F: Formatter> Formatter for JavaNumbers<F> {
    fn write_f32<W: ?Sized + Write>(&mut self, writer: &mut W, value: f32) -> io::Result<()> {
        writer.write_all(java_float(value).as_bytes())
    }

    fn write_f64<W: ?Sized + Write>(&mut self, writer: &mut W, value: f64) -> io::Result<()> {
        writer.write_all(java_double(value).as_bytes())
    }

    delegate! {
        begin_array();
        end_array();
        begin_array_value(first: bool);
        end_array_value();
        begin_object();
        end_object();
        begin_object_key(first: bool);
        end_object_key();
        begin_object_value();
        end_object_value();
    }
}

/// Gson's `JsonElement` accessors on a parsed tree, with its coercions (numbers and strings are interchangeable).
pub trait Tree {
    /// `has(key)` and not JSON null.
    fn present(&self, key: &str) -> Option<&Value>;
    fn text(&self, key: &str) -> Option<String>;
    fn str_or(&self, key: &str, fallback: &str) -> String;
    fn int(&self, key: &str) -> Option<i32>;
    fn long(&self, key: &str) -> Option<i64>;
    fn double(&self, key: &str) -> Option<f64>;
    fn flag(&self, key: &str) -> bool;
    fn object(&self, key: &str) -> Option<&serde_json::Map<String, Value>>;
    fn array(&self, key: &str) -> Option<&Vec<Value>>;
}

pub fn as_text(value: &Value) -> Option<String> {
    match value {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        Value::Bool(b) => Some(b.to_string()),
        _ => None,
    }
}

pub fn as_double(value: &Value) -> Option<f64> {
    match value {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    }
}

pub fn as_long(value: &Value) -> Option<i64> {
    value.as_i64().or_else(|| as_double(value).map(|d| d as i64))
}

pub fn as_int(value: &Value) -> Option<i32> {
    // Java narrows the long, it doesn't clamp
    as_long(value).map(|v| v as i32)
}

pub fn as_bool(value: &Value) -> bool {
    match value {
        Value::Bool(b) => *b,
        Value::String(s) => s.eq_ignore_ascii_case("true"),
        _ => false,
    }
}

impl Tree for Value {
    fn present(&self, key: &str) -> Option<&Value> {
        self.get(key).filter(|v| !v.is_null())
    }

    fn text(&self, key: &str) -> Option<String> {
        self.present(key).and_then(as_text)
    }

    fn str_or(&self, key: &str, fallback: &str) -> String {
        self.text(key).unwrap_or_else(|| fallback.to_string())
    }

    fn int(&self, key: &str) -> Option<i32> {
        self.present(key).and_then(as_int)
    }

    fn long(&self, key: &str) -> Option<i64> {
        self.present(key).and_then(as_long)
    }

    fn double(&self, key: &str) -> Option<f64> {
        self.present(key).and_then(as_double)
    }

    fn flag(&self, key: &str) -> bool {
        self.present(key).is_some_and(as_bool)
    }

    fn object(&self, key: &str) -> Option<&serde_json::Map<String, Value>> {
        self.get(key).and_then(Value::as_object)
    }

    fn array(&self, key: &str) -> Option<&Vec<Value>> {
        self.get(key).and_then(Value::as_array)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numbers_like_java() {
        for (value, text) in [
            (0.0, "0.0"),
            (-0.0, "-0.0"),
            (1.0, "1.0"),
            (0.6, "0.6"),
            (100.0, "100.0"),
            (1234567.0, "1234567.0"),
            (12345678.0, "1.2345678E7"),
            (1.0e7, "1.0E7"),
            (0.001, "0.001"),
            (0.0001, "1.0E-4"),
            (-2.5e-9, "-2.5E-9"),
        ] {
            assert_eq!(java_double(value), text);
        }
        assert_eq!(java_float(0.6), "0.6");
        assert_eq!(compact(&serde_json::json!({"a": float(0.6), "b": null, "c": "<"})).unwrap(), r#"{"a":0.6,"b":null,"c":"<"}"#);
    }
}
