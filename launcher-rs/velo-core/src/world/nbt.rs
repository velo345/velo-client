//! `world/NbtReader`: a minimal read-only NBT decoder.

use anyhow::{bail, Context, Result};
use indexmap::IndexMap;
use std::io::Read;

pub type Compound = IndexMap<String, Tag>;

#[derive(Clone, Debug, PartialEq)]
pub enum Tag {
    Byte(i8),
    Short(i16),
    Int(i32),
    Long(i64),
    Float(f32),
    Double(f64),
    ByteArray(Vec<u8>),
    String(String),
    /// A `TAG_End` element is `Tag::End` (Java's null).
    List(Vec<Tag>),
    Compound(Compound),
    IntArray(Vec<i32>),
    LongArray(Vec<i64>),
    End,
}

/// Deeper than any real file; Java would overflow its stack.
const MAX_DEPTH: usize = 512;

/// A gzip-compressed NBT file's root compound.
pub fn read_gzip_compound(input: impl Read) -> Result<Compound> {
    let mut reader = Reader(std::io::BufReader::new(flate2::read::MultiGzDecoder::new(input)));
    let root = reader.byte()?;
    if root != 10 {
        bail!("Expected a root TAG_Compound, got tag type {root}");
    }
    let len = reader.u16()?;
    reader.bytes(len as usize)?; // the root's own (usually empty) name
    reader.compound(0)
}

struct Reader<R: Read>(R);

impl<R: Read> Reader<R> {
    fn array<const N: usize>(&mut self) -> Result<[u8; N]> {
        let mut out = [0; N];
        self.0.read_exact(&mut out)?;
        Ok(out)
    }

    fn byte(&mut self) -> Result<u8> {
        Ok(self.array::<1>()?[0])
    }

    fn u16(&mut self) -> Result<u16> {
        Ok(u16::from_be_bytes(self.array()?))
    }

    fn int(&mut self) -> Result<i32> {
        Ok(i32::from_be_bytes(self.array()?))
    }

    fn long(&mut self) -> Result<i64> {
        Ok(i64::from_be_bytes(self.array()?))
    }

    /// Grows as data arrives, so a corrupt length can't reserve gigabytes.
    fn bytes(&mut self, len: usize) -> Result<Vec<u8>> {
        let mut out = Vec::new();
        (&mut self.0).take(len as u64).read_to_end(&mut out)?;
        if out.len() != len {
            bail!("unexpected end of NBT");
        }
        Ok(out)
    }

    fn length(&mut self) -> Result<usize> {
        usize::try_from(self.int()?).context("negative array length")
    }

    fn string(&mut self) -> Result<String> {
        let len = self.u16()?;
        Ok(String::from_utf8_lossy(&self.bytes(len as usize)?).into_owned())
    }

    fn compound(&mut self, depth: usize) -> Result<Compound> {
        let mut map = IndexMap::new();
        loop {
            let kind = self.byte()?;
            if kind == 0 {
                return Ok(map);
            }
            let name = self.string()?;
            map.insert(name, self.payload(kind, depth + 1)?);
        }
    }

    fn payload(&mut self, kind: u8, depth: usize) -> Result<Tag> {
        if depth > MAX_DEPTH {
            bail!("NBT nested too deeply");
        }
        Ok(match kind {
            1 => Tag::Byte(self.byte()? as i8),
            2 => Tag::Short(self.u16()? as i16),
            3 => Tag::Int(self.int()?),
            4 => Tag::Long(self.long()?),
            5 => Tag::Float(f32::from_bits(self.int()? as u32)),
            6 => Tag::Double(f64::from_bits(self.long()? as u64)),
            7 => {
                let len = self.length()?;
                Tag::ByteArray(self.bytes(len)?)
            }
            8 => Tag::String(self.string()?),
            9 => {
                let element = self.byte()?;
                let count = self.int()?;
                let mut list = Vec::new();
                for _ in 0..count.max(0) {
                    if list.len() > 16_000_000 {
                        bail!("NBT list too long");
                    }
                    list.push(if element == 0 { Tag::End } else { self.payload(element, depth + 1)? });
                }
                Tag::List(list)
            }
            10 => Tag::Compound(self.compound(depth)?),
            11 => {
                let len = self.length()?;
                let mut out = Vec::new();
                for _ in 0..len {
                    out.push(self.int()?);
                }
                Tag::IntArray(out)
            }
            12 => {
                let len = self.length()?;
                let mut out = Vec::new();
                for _ in 0..len {
                    out.push(self.long()?);
                }
                Tag::LongArray(out)
            }
            _ => bail!("Unsupported/unknown NBT tag type {kind}"),
        })
    }
}

impl Tag {
    /// Java's `Number` cases (floating values truncate toward zero).
    pub fn as_long(&self) -> Option<i64> {
        Some(match *self {
            Tag::Byte(v) => v as i64,
            Tag::Short(v) => v as i64,
            Tag::Int(v) => v as i64,
            Tag::Long(v) => v,
            Tag::Float(v) => v as i64,
            Tag::Double(v) => v as i64,
            _ => return None,
        })
    }
}

pub fn compound<'a>(parent: &'a Compound, key: &str) -> Option<&'a Compound> {
    match parent.get(key) {
        Some(Tag::Compound(c)) => Some(c),
        _ => None,
    }
}

pub fn string(compound: &Compound, key: &str, fallback: &str) -> String {
    match compound.get(key) {
        Some(Tag::String(s)) => s.clone(),
        _ => fallback.to_string(),
    }
}

pub fn int_value(compound: &Compound, key: &str, fallback: i32) -> i32 {
    match compound.get(key) {
        // Double.intValue clamps; the integer types narrow
        Some(Tag::Float(v)) => *v as i32,
        Some(Tag::Double(v)) => *v as i32,
        Some(tag) => tag.as_long().map_or(fallback, |v| v as i32),
        None => fallback,
    }
}

pub fn byte_as_boolean(compound: &Compound, key: &str, fallback: bool) -> bool {
    compound.get(key).and_then(Tag::as_long).map_or(fallback, |v| v as i8 != 0)
}
