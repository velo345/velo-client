//! `data/SqliteReader`: just enough of SQLite's file format to read whole tables of another launcher's database
//! without a driver - table and index b-trees, overflow pages and the committed part of the write-ahead log.
//! Read-only; the files are read into memory, never opened for writing.

use anyhow::{bail, Result};
use indexmap::IndexMap;
use std::collections::HashMap;
use std::path::Path;

#[derive(Clone, Debug, PartialEq)]
pub enum Value {
    Null,
    Int(i64),
    Real(f64),
    Text(String),
    Blob(Vec<u8>),
}

impl Value {
    pub fn text(&self) -> Option<&str> {
        match self {
            Value::Text(s) => Some(s),
            _ => None,
        }
    }
}

pub type Row = IndexMap<String, Value>;

pub struct SqliteReader {
    db: Vec<u8>,
    page_size: usize,
    usable: usize,
    /// Newer copies of pages from the committed part of the WAL.
    wal_pages: HashMap<u32, Vec<u8>>,
    roots: HashMap<String, u32>,
    sql: HashMap<String, String>,
}

fn be32(b: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_be_bytes(b.get(at..at + 4)?.try_into().ok()?))
}

fn be16(b: &[u8], at: usize) -> Option<usize> {
    Some(u16::from_be_bytes(b.get(at..at + 2)?.try_into().ok()?) as usize)
}

/// Reads the varint at `*pos` and moves past it.
fn varint(b: &[u8], pos: &mut usize) -> Option<i64> {
    let mut v: i64 = 0;
    for i in 0..9 {
        let x = *b.get(*pos)? as i64;
        *pos += 1;
        if i == 8 {
            return Some((v << 8) | x);
        }
        v = (v << 7) | (x & 0x7F);
        if x & 0x80 == 0 {
            return Some(v);
        }
    }
    Some(v)
}

impl SqliteReader {
    pub fn open(file: &Path) -> Result<Self> {
        let bytes = std::fs::read(file)?;
        if bytes.len() < 100 || &bytes[..15] != b"SQLite format 3" {
            bail!("not an SQLite database: {}", file.display());
        }
        let size = be16(&bytes, 16).unwrap_or(0);
        let page_size = if size == 1 { 65536 } else { size };
        if page_size == 0 {
            bail!("bad page size");
        }
        let usable = page_size.saturating_sub(bytes[20] as usize);
        let mut reader = Self { db: bytes, page_size, usable, wal_pages: HashMap::new(), roots: HashMap::new(), sql: HashMap::new() };
        let wal = file.with_file_name(format!("{}-wal", crate::files::name(file)));
        reader.read_wal(&wal);
        for row in reader.rows(1)? {
            let (kind, name, root) = (row.get("c0"), row.get("c1"), row.get("c3"));
            if let (Some(Value::Text(kind)), Some(Value::Text(name)), Some(Value::Int(root))) = (kind, name, root) {
                if kind == "table" || kind == "index" {
                    reader.roots.insert(name.clone(), *root as u32);
                    if let Some(Value::Text(sql)) = row.get("c4") {
                        reader.sql.insert(name.clone(), sql.clone());
                    }
                }
            }
        }
        Ok(reader)
    }

    /// Every row of `table` as column name -> value. Empty if there's no such table.
    pub fn table(&self, table: &str) -> Result<Vec<Row>> {
        let Some(&root) = self.roots.get(table) else {
            return Ok(Vec::new());
        };
        let columns = columns(self.sql.get(table).map_or("", String::as_str));
        let mut out = Vec::new();
        for raw in self.rows(root)? {
            let mut named = Row::new();
            for i in 0.. {
                let Some(value) = raw.get(&format!("c{i}")) else {
                    break;
                };
                named.insert(columns.get(i).cloned().unwrap_or_else(|| format!("c{i}")), value.clone());
            }
            out.push(named);
        }
        Ok(out)
    }

    fn read_wal(&mut self, wal: &Path) {
        let Ok(w) = std::fs::read(wal) else {
            return;
        };
        if w.len() < 32 {
            return;
        }
        let (Some(magic), Some(size)) = (be32(&w, 0), be32(&w, 8)) else {
            return;
        };
        if magic & 0xFFFF_FFFE != 0x377F_0682 || size as usize != self.page_size {
            return;
        }
        let (Some(salt1), Some(salt2)) = (be32(&w, 16), be32(&w, 20)) else {
            return;
        };
        let mut pending: HashMap<u32, Vec<u8>> = HashMap::new();
        let mut at = 32;
        while at + 24 + self.page_size <= w.len() {
            if be32(&w, at + 8) != Some(salt1) || be32(&w, at + 12) != Some(salt2) {
                break; // an older, already checkpointed generation
            }
            pending.insert(be32(&w, at).unwrap_or(0), w[at + 24..at + 24 + self.page_size].to_vec());
            if be32(&w, at + 4) != Some(0) {
                // commit frame: everything so far is real
                self.wal_pages.extend(pending.drain());
            }
            at += 24 + self.page_size;
        }
    }

    fn page(&self, number: u32) -> Result<&[u8]> {
        if let Some(page) = self.wal_pages.get(&number) {
            return Ok(page);
        }
        let offset = (number as usize).wrapping_sub(1).wrapping_mul(self.page_size);
        if number < 1 || offset.checked_add(self.page_size).is_none_or(|end| end > self.db.len()) {
            bail!("page {number} outside the file");
        }
        Ok(&self.db[offset..offset + self.page_size])
    }

    /// Records of a b-tree as c0, c1, ... (table and index trees alike).
    fn rows(&self, root: u32) -> Result<Vec<Row>> {
        let mut out = Vec::new();
        self.walk(root, &mut out, 0)?;
        Ok(out)
    }

    fn walk(&self, number: u32, out: &mut Vec<Row>, depth: usize) -> Result<()> {
        if depth > 40 {
            return Ok(());
        }
        let p = self.page(number)?;
        let h = if number == 1 { 100 } else { 0 };
        let kind = *p.get(h).ok_or_else(|| anyhow::anyhow!("short page"))?;
        let cells = be16(p, h + 3).unwrap_or(0);
        let interior = kind == 0x05 || kind == 0x02;
        let pointers = h + if interior { 12 } else { 8 };
        for i in 0..cells {
            let cell = be16(p, pointers + 2 * i).ok_or_else(|| anyhow::anyhow!("short page"))?;
            let mut pos = cell;
            match kind {
                0x05 => self.walk(be32(p, cell).unwrap_or(0), out, depth + 1)?, // table interior: child, then rowid
                0x0D => {
                    let payload = varint(p, &mut pos).unwrap_or(0);
                    varint(p, &mut pos); // rowid
                    out.push(record(&self.payload(p, pos, payload, false)?));
                }
                0x02 => {
                    self.walk(be32(p, cell).unwrap_or(0), out, depth + 1)?;
                    pos = cell + 4;
                    let payload = varint(p, &mut pos).unwrap_or(0);
                    out.push(record(&self.payload(p, pos, payload, true)?));
                }
                0x0A => {
                    let payload = varint(p, &mut pos).unwrap_or(0);
                    out.push(record(&self.payload(p, pos, payload, true)?));
                }
                _ => return Ok(()),
            }
        }
        if interior {
            self.walk(be32(p, h + 8).unwrap_or(0), out, depth + 1)?;
        }
        Ok(())
    }

    /// A cell's payload, following overflow pages when it doesn't fit on its page.
    fn payload(&self, p: &[u8], start: usize, size: i64, index: bool) -> Result<Vec<u8>> {
        let total = usize::try_from(size).map_err(|_| anyhow::anyhow!("negative payload"))?;
        let usable = self.usable as i64;
        let max = if index { (usable - 12) * 64 / 255 - 23 } else { usable - 35 };
        let slice = |from: usize, len: usize| p.get(from..from + len).ok_or_else(|| anyhow::anyhow!("payload outside the page"));
        if total as i64 <= max {
            return Ok(slice(start, total)?.to_vec());
        }
        let min = (usable - 12) * 32 / 255 - 23;
        let k = min + (total as i64 - min) % (usable - 4);
        let local = (if k <= max { k } else { min }) as usize;
        let mut out = slice(start, local)?.to_vec();
        let mut next = be32(p, start + local).unwrap_or(0);
        let mut guard = 0;
        while out.len() < total && next != 0 && guard < 100_000 {
            guard += 1;
            let o = self.page(next)?;
            let n = (self.usable - 4).min(total - out.len());
            out.extend_from_slice(o.get(4..4 + n).ok_or_else(|| anyhow::anyhow!("overflow outside the page"))?);
            next = be32(o, 0).unwrap_or(0);
        }
        // Java leaves the rest zero
        out.resize(total, 0);
        Ok(out)
    }
}

fn record(bytes: &[u8]) -> Row {
    let mut pos = 0usize;
    let header = varint(bytes, &mut pos).unwrap_or(0) as usize;
    let mut types = Vec::new();
    while pos < header {
        match varint(bytes, &mut pos) {
            Some(t) => types.push(t),
            None => break,
        }
    }
    let mut at = header;
    let mut row = Row::new();
    for (i, t) in types.into_iter().enumerate() {
        let (value, len) = match t {
            0 => (Value::Null, 0),
            1..=6 => {
                let len = match t {
                    5 => 6,
                    6 => 8,
                    n => n as usize,
                };
                let mut v: i64 = 0;
                for j in 0..len {
                    v = (v << 8) | bytes.get(at + j).copied().unwrap_or(0) as i64;
                }
                let bits = len * 8;
                // sign-extend
                (Value::Int(if bits < 64 { (v << (64 - bits)) >> (64 - bits) } else { v }), len)
            }
            7 => {
                let mut b = [0u8; 8];
                for (j, slot) in b.iter_mut().enumerate() {
                    *slot = bytes.get(at + j).copied().unwrap_or(0);
                }
                (Value::Real(f64::from_be_bytes(b)), 8)
            }
            8 => (Value::Int(0), 0),
            9 => (Value::Int(1), 0),
            t if t >= 12 && t % 2 == 0 => {
                let len = ((t - 12) / 2) as usize;
                (Value::Blob(bytes.get(at..at + len).unwrap_or_default().to_vec()), len)
            }
            t if t >= 13 => {
                let len = ((t - 13) / 2) as usize;
                (Value::Text(String::from_utf8_lossy(bytes.get(at..at + len).unwrap_or_default()).into_owned()), len)
            }
            _ => (Value::Null, 0),
        };
        row.insert(format!("c{i}"), value);
        at += len;
    }
    row
}

/// Column names from a CREATE TABLE statement, in order (constraints like PRIMARY KEY (...) skipped).
pub fn columns(create: &str) -> Vec<String> {
    let (Some(open), Some(close)) = (create.find('('), create.rfind(')')) else {
        return Vec::new();
    };
    if close <= open {
        return Vec::new();
    }
    let mut depth = 0;
    let mut part = String::new();
    let mut parts = Vec::new();
    for c in create[open + 1..close].chars() {
        match c {
            '(' => depth += 1,
            ')' => depth -= 1,
            _ => {}
        }
        if c == ',' && depth == 0 {
            parts.push(std::mem::take(&mut part));
        } else {
            part.push(c);
        }
    }
    parts.push(part);
    let mut out = Vec::new();
    for p in parts {
        let t = crate::files::strip(&p);
        if t.is_empty() {
            continue;
        }
        let first: String = t.split(char::is_whitespace).next().unwrap_or("").chars().filter(|c| !"\"`[]".contains(*c)).collect();
        if ["PRIMARY", "UNIQUE", "FOREIGN", "CHECK", "CONSTRAINT"].contains(&first.to_uppercase().as_str()) {
            continue;
        }
        out.push(first);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn column_names() {
        assert_eq!(
            columns("CREATE TABLE profiles (id TEXT NOT NULL, \"name\" TEXT, `path` TEXT, PRIMARY KEY (id, name), x INTEGER DEFAULT (1,2))"),
            ["id", "name", "path", "x"]
        );
    }
}
