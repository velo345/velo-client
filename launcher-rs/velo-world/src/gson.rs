//! Gson's JsonObject / JsonArray as the game uses them: member order kept, compact `toString()` (HTML escaping off),
//! Java's number formatting, and numbers read from text written back as they were.

use std::fmt::Write;

#[derive(Debug, Clone, PartialEq)]
pub enum Value {
    Null,
    Bool(bool),
    /// The number as it reads in JSON.
    Num(String),
    Str(String),
    Array(Vec<Value>),
    Object(Object),
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Object(pub Vec<(String, Value)>);

/// `Double.toString` (JDK 19+ shortest form).
pub fn double_to_string(d: f64) -> String {
    if d.is_nan() {
        return "NaN".into();
    }
    if d.is_infinite() {
        return if d > 0.0 { "Infinity".into() } else { "-Infinity".into() };
    }
    if d == 0.0 {
        return if d.is_sign_negative() { "-0.0".into() } else { "0.0".into() };
    }
    java_form(&format!("{d:e}"), d.abs() >= 1e-3 && d.abs() < 1e7)
}

/// `Float.toString`
pub fn float_to_string(f: f32) -> String {
    if f.is_nan() || f.is_infinite() || f == 0.0 {
        return double_to_string(f as f64);
    }
    java_form(&format!("{f:e}"), f.abs() >= 1e-3 && f.abs() < 1e7)
}

fn java_form(sci: &str, plain: bool) -> String {
    let (mantissa, exp) = sci.split_once('e').expect("exponent form");
    let exp: i32 = exp.parse().expect("exponent");
    let negative = mantissa.starts_with('-');
    let digits: String = mantissa.chars().filter(char::is_ascii_digit).collect();
    let mut out = String::from(if negative { "-" } else { "" });
    if plain {
        if exp < 0 {
            out.push_str("0.");
            out.extend(std::iter::repeat_n('0', (-exp - 1) as usize));
            out.push_str(&digits);
        } else {
            let int = exp as usize + 1;
            for i in 0..int {
                out.push(digits.as_bytes().get(i).map_or('0', |&b| b as char));
            }
            out.push('.');
            if digits.len() > int {
                out.push_str(&digits[int..]);
            } else {
                out.push('0');
            }
        }
    } else {
        out.push_str(&digits[..1]);
        out.push('.');
        out.push_str(if digits.len() > 1 { &digits[1..] } else { "0" });
        write!(out, "E{exp}").unwrap();
    }
    out
}

impl From<bool> for Value {
    fn from(v: bool) -> Self {
        Value::Bool(v)
    }
}
impl From<i32> for Value {
    fn from(v: i32) -> Self {
        Value::Num(v.to_string())
    }
}
impl From<i64> for Value {
    fn from(v: i64) -> Self {
        Value::Num(v.to_string())
    }
}
impl From<usize> for Value {
    fn from(v: usize) -> Self {
        Value::Num(v.to_string())
    }
}
impl From<f64> for Value {
    fn from(v: f64) -> Self {
        Value::Num(double_to_string(v))
    }
}
impl From<f32> for Value {
    fn from(v: f32) -> Self {
        Value::Num(float_to_string(v))
    }
}
impl From<&str> for Value {
    fn from(v: &str) -> Self {
        Value::Str(v.into())
    }
}
impl From<String> for Value {
    fn from(v: String) -> Self {
        Value::Str(v)
    }
}
impl From<Object> for Value {
    fn from(v: Object) -> Self {
        Value::Object(v)
    }
}
impl From<Vec<Value>> for Value {
    fn from(v: Vec<Value>) -> Self {
        Value::Array(v)
    }
}

impl Object {
    pub fn new() -> Object {
        Object::default()
    }

    /// `addProperty` / `add`: a present member is replaced where it is.
    pub fn add(&mut self, name: &str, value: impl Into<Value>) {
        let value = value.into();
        match self.0.iter_mut().find(|m| m.0 == name) {
            Some(m) => m.1 = value,
            None => self.0.push((name.to_string(), value)),
        }
    }

    pub fn has(&self, name: &str) -> bool {
        self.0.iter().any(|m| m.0 == name)
    }

    pub fn get(&self, name: &str) -> Option<&Value> {
        self.0.iter().find(|m| m.0 == name).map(|m| &m.1)
    }

    /// The getters mirror the Java ones throwing on a missing or wrong member.
    fn need(&self, name: &str) -> Result<&Value, String> {
        self.get(name).ok_or_else(|| format!("missing member {name}"))
    }

    pub fn str(&self, name: &str) -> Result<&str, String> {
        self.need(name)?.as_str()
    }

    pub fn int(&self, name: &str) -> Result<i32, String> {
        self.need(name)?.as_int()
    }

    pub fn long(&self, name: &str) -> Result<i64, String> {
        self.need(name)?.as_long()
    }

    pub fn double(&self, name: &str) -> Result<f64, String> {
        self.need(name)?.as_double()
    }

    pub fn bool(&self, name: &str) -> Result<bool, String> {
        self.need(name)?.as_bool()
    }

    pub fn array(&self, name: &str) -> Result<&[Value], String> {
        self.need(name)?.as_array()
    }

    pub fn object(&self, name: &str) -> Result<&Object, String> {
        self.need(name)?.as_object()
    }
}

impl Value {
    pub fn as_str(&self) -> Result<&str, String> {
        match self {
            Value::Str(s) | Value::Num(s) => Ok(s),
            other => Err(format!("not a string: {other:?}")),
        }
    }

    pub fn as_double(&self) -> Result<f64, String> {
        match self {
            Value::Num(s) | Value::Str(s) => s.parse().map_err(|_| format!("not a number: {s}")),
            other => Err(format!("not a number: {other:?}")),
        }
    }

    pub fn as_long(&self) -> Result<i64, String> {
        match self {
            Value::Num(s) | Value::Str(s) => match s.parse::<i64>() {
                Ok(v) => Ok(v),
                Err(_) => s.parse::<f64>().map(|d| d as i64).map_err(|_| format!("not a number: {s}")),
            },
            other => Err(format!("not a number: {other:?}")),
        }
    }

    pub fn as_int(&self) -> Result<i32, String> {
        self.as_long().map(|v| v as i32)
    }

    pub fn as_bool(&self) -> Result<bool, String> {
        match self {
            Value::Bool(b) => Ok(*b),
            Value::Str(s) => Ok(s.eq_ignore_ascii_case("true")),
            other => Err(format!("not a boolean: {other:?}")),
        }
    }

    pub fn as_array(&self) -> Result<&[Value], String> {
        match self {
            Value::Array(a) => Ok(a),
            other => Err(format!("not an array: {other:?}")),
        }
    }

    pub fn as_object(&self) -> Result<&Object, String> {
        match self {
            Value::Object(o) => Ok(o),
            other => Err(format!("not an object: {other:?}")),
        }
    }
}

fn write_string(out: &mut String, s: &str) {
    out.push('"');
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\t' => out.push_str("\\t"),
            '\u{8}' => out.push_str("\\b"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\u{c}' => out.push_str("\\f"),
            '\u{2028}' => out.push_str("\\u2028"),
            '\u{2029}' => out.push_str("\\u2029"),
            c if (c as u32) < 0x20 => write!(out, "\\u{:04x}", c as u32).unwrap(),
            c => out.push(c),
        }
    }
    out.push('"');
}

fn write_value(out: &mut String, v: &Value) {
    match v {
        Value::Null => out.push_str("null"),
        Value::Bool(b) => out.push_str(if *b { "true" } else { "false" }),
        Value::Num(n) => out.push_str(n),
        Value::Str(s) => write_string(out, s),
        Value::Array(a) => {
            out.push('[');
            for (i, e) in a.iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                write_value(out, e);
            }
            out.push(']');
        }
        Value::Object(o) => write_object(out, o),
    }
}

/// Gson leaves out members whose value is null.
fn write_object(out: &mut String, o: &Object) {
    out.push('{');
    let mut first = true;
    for (k, v) in &o.0 {
        if *v == Value::Null {
            continue;
        }
        if !first {
            out.push(',');
        }
        first = false;
        write_string(out, k);
        out.push(':');
        write_value(out, v);
    }
    out.push('}');
}

impl std::fmt::Display for Value {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let mut s = String::new();
        write_value(&mut s, self);
        f.write_str(&s)
    }
}

impl std::fmt::Display for Object {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let mut s = String::new();
        write_object(&mut s, self);
        f.write_str(&s)
    }
}

/// `JsonParser.parseString`
pub fn parse(text: &str) -> Result<Value, String> {
    let mut p = Parser { s: text.as_bytes(), text, at: 0, depth: 0 };
    p.space();
    let v = p.value()?;
    p.space();
    if p.at != p.s.len() {
        return Err("trailing data".into());
    }
    Ok(v)
}

pub fn parse_object(text: &str) -> Result<Object, String> {
    match parse(text)? {
        Value::Object(o) => Ok(o),
        _ => Err("not a JSON object".into()),
    }
}

struct Parser<'a> {
    s: &'a [u8],
    text: &'a str,
    at: usize,
    depth: u32,
}

impl Parser<'_> {
    fn space(&mut self) {
        while self.at < self.s.len() && self.s[self.at].is_ascii_whitespace() {
            self.at += 1;
        }
    }

    fn peek(&self) -> Result<u8, String> {
        self.s.get(self.at).copied().ok_or_else(|| "unexpected end".into())
    }

    fn expect(&mut self, c: u8) -> Result<(), String> {
        self.space();
        if self.peek()? != c {
            return Err(format!("expected {} at {}", c as char, self.at));
        }
        self.at += 1;
        Ok(())
    }

    fn value(&mut self) -> Result<Value, String> {
        self.space();
        self.depth += 1;
        if self.depth > 64 {
            return Err("too deep".into());
        }
        let v = match self.peek()? {
            b'{' => {
                self.at += 1;
                let mut o = Object::new();
                loop {
                    self.space();
                    if self.peek()? == b'}' {
                        self.at += 1;
                        break;
                    }
                    let k = self.string()?;
                    self.expect(b':')?;
                    let v = self.value()?;
                    o.add(&k, v);
                    self.space();
                    if self.peek()? == b',' {
                        self.at += 1;
                    } else {
                        self.expect(b'}')?;
                        break;
                    }
                }
                Value::Object(o)
            }
            b'[' => {
                self.at += 1;
                let mut a = Vec::new();
                loop {
                    self.space();
                    if self.peek()? == b']' {
                        self.at += 1;
                        break;
                    }
                    a.push(self.value()?);
                    self.space();
                    if self.peek()? == b',' {
                        self.at += 1;
                    } else {
                        self.expect(b']')?;
                        break;
                    }
                }
                Value::Array(a)
            }
            b'"' => Value::Str(self.string()?),
            _ => {
                let start = self.at;
                while self.at < self.s.len() && !matches!(self.s[self.at], b',' | b'}' | b']') && !self.s[self.at].is_ascii_whitespace() {
                    self.at += 1;
                }
                match &self.text[start..self.at] {
                    "true" => Value::Bool(true),
                    "false" => Value::Bool(false),
                    "null" => Value::Null,
                    n if n.parse::<f64>().is_ok() => Value::Num(n.to_string()),
                    other => return Err(format!("bad value {other}")),
                }
            }
        };
        self.depth -= 1;
        Ok(v)
    }

    fn string(&mut self) -> Result<String, String> {
        self.expect(b'"')?;
        let mut out = String::new();
        loop {
            let rest = &self.text[self.at..];
            let c = rest.chars().next().ok_or("unterminated string")?;
            self.at += c.len_utf8();
            match c {
                '"' => return Ok(out),
                '\\' => {
                    let e = self.peek()?;
                    self.at += 1;
                    match e {
                        b'"' => out.push('"'),
                        b'\\' => out.push('\\'),
                        b'/' => out.push('/'),
                        b'b' => out.push('\u{8}'),
                        b'f' => out.push('\u{c}'),
                        b'n' => out.push('\n'),
                        b'r' => out.push('\r'),
                        b't' => out.push('\t'),
                        b'u' => {
                            let unit = self.hex()?;
                            let code = if (0xD800..0xDC00).contains(&unit) && self.text[self.at..].starts_with("\\u") {
                                self.at += 2;
                                let low = self.hex()?;
                                0x10000 + ((unit - 0xD800) << 10) + (low.wrapping_sub(0xDC00) & 0x3FF)
                            } else {
                                unit
                            };
                            out.push(char::from_u32(code).unwrap_or('\u{FFFD}'));
                        }
                        _ => return Err("bad escape".into()),
                    }
                }
                c => out.push(c),
            }
        }
    }

    fn hex(&mut self) -> Result<u32, String> {
        let h = self.text.get(self.at..self.at + 4).ok_or("bad \\u")?;
        self.at += 4;
        u32::from_str_radix(h, 16).map_err(|_| "bad \\u".into())
    }
}
