//! `media/MjpegAvi`: the game's clips (Motion-JPEG in AVI) - every frame is a plain JPEG - and the writer for
//! trimmed clips.

use anyhow::{bail, Result};
use std::fs::File;
use std::io::{BufReader, Read, Seek, SeekFrom};
use std::path::Path;
use std::sync::Mutex;

/// Frames are read from the file only when asked for, so a long clip never sits in memory.
pub struct Clip {
    file: Mutex<File>,
    /// (offset, size) of every frame chunk.
    frames: Vec<(u64, u32)>,
    pub fps: f64,
    pub width: i32,
    pub height: i32,
}

impl Clip {
    pub fn len(&self) -> usize {
        self.frames.len()
    }

    pub fn is_empty(&self) -> bool {
        self.frames.is_empty()
    }

    pub fn frame(&self, index: usize) -> Result<Vec<u8>> {
        let &(offset, size) = self.frames.get(index).ok_or_else(|| anyhow::anyhow!("no frame {index}"))?;
        let mut file = self.file.lock().unwrap_or_else(|e| e.into_inner());
        file.seek(SeekFrom::Start(offset))?;
        let mut out = vec![0; size as usize];
        file.read_exact(&mut out)?;
        Ok(out)
    }

    pub fn seconds(&self) -> f64 {
        self.frames.len() as f64 / self.fps.max(1.0)
    }
}

/// Little-endian RIFF builder.
#[derive(Default)]
struct Out(Vec<u8>);

impl Out {
    fn fourcc(mut self, id: &str) -> Self {
        self.0.extend_from_slice(&id.as_bytes()[..4]);
        self
    }

    fn int32(mut self, v: i32) -> Self {
        self.0.extend_from_slice(&v.to_le_bytes());
        self
    }

    fn int16(mut self, v: i32) -> Self {
        self.0.extend_from_slice(&(v as u16).to_le_bytes());
        self
    }

    fn bytes(mut self, b: &[u8]) -> Self {
        self.0.extend_from_slice(b);
        self
    }

    fn len(&self) -> i32 {
        self.0.len() as i32
    }

    fn chunk(self, id: &str, body: &Out) -> Self {
        let mut out = self.fourcc(id).int32(body.len()).bytes(&body.0);
        if body.0.len() & 1 == 1 {
            out.0.push(0);
        }
        out
    }

    fn list(self, body: &Out) -> Self {
        self.chunk("LIST", body)
    }
}

/// Writes `jpegs` as an AVI at `fps` frames per second.
pub fn write(file: &Path, jpegs: &[Vec<u8>], fps: f64, width: i32, height: i32) -> Result<()> {
    let mut movi = Out::default().fourcc("movi");
    let mut index = Vec::new();
    let mut max_frame = 0i32;
    for jpeg in jpegs {
        index.push((movi.len(), jpeg.len() as i32));
        movi = movi.fourcc("00dc").int32(jpeg.len() as i32).bytes(jpeg);
        if jpeg.len() & 1 == 1 {
            movi.0.push(0);
        }
        max_frame = max_frame.max(jpeg.len() as i32);
    }
    let frames = jpegs.len() as i32;
    let round = |v: f64| (v + 0.5).floor() as i32;
    let avih = Out::default()
        .int32(round(1_000_000.0 / fps))
        .int32((max_frame as f64 * fps) as i32)
        .int32(0)
        .int32(0x10)
        .int32(frames)
        .int32(0)
        .int32(1)
        .int32(max_frame + 8)
        .int32(width)
        .int32(height)
        .int32(0)
        .int32(0)
        .int32(0)
        .int32(0);
    let strh = Out::default()
        .fourcc("vids")
        .fourcc("MJPG")
        .int32(0)
        .int16(0)
        .int16(0)
        .int32(0)
        .int32(1000)
        .int32(round(fps * 1000.0))
        .int32(0)
        .int32(frames)
        .int32(max_frame + 8)
        .int32(-1)
        .int32(0)
        .int16(0)
        .int16(0)
        .int16(width)
        .int16(height);
    let strf = Out::default()
        .int32(40)
        .int32(width)
        .int32(height)
        .int16(1)
        .int16(24)
        .fourcc("MJPG")
        .int32(width.wrapping_mul(height).wrapping_mul(3))
        .int32(0)
        .int32(0)
        .int32(0)
        .int32(0);
    let strl = Out::default().fourcc("strl").chunk("strh", &strh).chunk("strf", &strf);
    let hdrl = Out::default().fourcc("hdrl").chunk("avih", &avih).list(&strl);
    let mut idx1 = Out::default();
    for (offset, size) in index {
        idx1 = idx1.fourcc("00dc").int32(0x10).int32(offset).int32(size);
    }
    let riff = Out::default().fourcc("AVI ").list(&hdrl).list(&movi).chunk("idx1", &idx1);
    let whole = Out::default().fourcc("RIFF").int32(riff.len()).bytes(&riff.0);
    let temp = file.with_file_name(format!("{}.part", crate::files::name(file)));
    std::fs::write(&temp, whole.0)?;
    std::fs::rename(&temp, file)?;
    Ok(())
}

pub fn read(path: &Path) -> Result<Clip> {
    let file = File::open(path)?;
    let size = file.metadata()?.len();
    if size > i32::MAX as u64 {
        bail!("Clip too large ({} MB)", size / (1024 * 1024));
    }
    let mut frames = Vec::new();
    let mut header = [66666i32, 0, 0];
    scan(&mut BufReader::new(&file), 12, size, &mut frames, &mut header, 0)?;
    let fps = if header[0] > 0 { 1_000_000.0 / header[0] as f64 } else { 15.0 };
    Ok(Clip { file: Mutex::new(file), frames, fps, width: header[1], height: header[2] })
}

fn scan(
    data: &mut BufReader<&File>,
    from: u64,
    to: u64,
    frames: &mut Vec<(u64, u32)>,
    header: &mut [i32; 3],
    depth: usize,
) -> Result<()> {
    let int_at = |data: &mut BufReader<&File>, at: u64| -> Result<i32> {
        data.seek(SeekFrom::Start(at))?;
        let mut b = [0; 4];
        data.read_exact(&mut b)?;
        Ok(i32::from_le_bytes(b))
    };
    let mut pos = from;
    while pos + 8 <= to && depth < 64 {
        let id = int_at(data, pos)?.to_le_bytes();
        let size = int_at(data, pos + 4)?;
        if size < 0 || pos + 8 + size as u64 > to {
            break;
        }
        let size = size as u64;
        if &id == b"LIST" {
            scan(data, pos + 12, pos + 8 + size, frames, header, depth + 1)?;
        } else if &id == b"avih" && size >= 40 {
            header[0] = int_at(data, pos + 8)?;
            header[1] = int_at(data, pos + 8 + 32)?;
            header[2] = int_at(data, pos + 8 + 36)?;
        } else if id.ends_with(b"dc") {
            frames.push((pos + 8, size as u32));
        }
        pos += 8 + size + (size & 1);
    }
    Ok(())
}
