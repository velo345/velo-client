//! A captured place, the file the game mod writes (`SceneData`, version 1): 96^3 blocks with light and biome
//! colours, a coarse ring of the land further out and where to stand.

use std::io::Read;

pub const SIZE: usize = 96;
pub const HEIGHT: usize = 96;
pub const TINTS: usize = SIZE / 2;
pub const FAR: usize = 208;
pub const FAR_START: i32 = (SIZE as i32 - (FAR as i32) * 2) / 2;
pub const NO_HEIGHT: i16 = i16::MIN;
const MAGIC: i32 = 0x56454C4F;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Dimension {
    Overworld,
    Nether,
    End,
}

/// Sky, fog and light of its own, an optional trailer of the bundled places (colours are 0xRRGGBB).
#[derive(Clone, Copy, Debug)]
pub struct Atmosphere {
    pub flags: u32,
    /// toward the sun: (right, up, forward) of the first view
    pub sun: [f32; 3],
    pub sun_colour: u32,
    pub sun_power: f32,
    pub sky_top: u32,
    /// at the horizon
    pub sky_low: u32,
    pub sky_below: u32,
    pub ambient: u32,
    pub ambient_power: f32,
    /// how the ambient light looks from below (a multiplier, 0x80 = one half)
    pub ground: u32,
    pub fog: u32,
    pub fog_near: f32,
    pub fog_far: f32,
    /// the colour of block light
    pub glow: u32,
    pub glow_power: f32,
    /// light shafts from above, ahead
    pub shaft: u32,
    pub shaft_power: f32,
}

impl Atmosphere {
    /// Under water: waterlogged blocks draw no water of their own, and caustics play over the floor.
    pub const SUBMERGED: u32 = 1;
    pub const NO_CLOUDS: u32 = 2;
    pub const STARS: u32 = 4;
    /// The sun casts no shadow: a fill light for places under a roof.
    pub const FILL: u32 = 8;
}

const ATMOSPHERE: i32 = 0x4C4F4F4B;

#[derive(Clone)]
pub struct Scene {
    pub look: Option<Atmosphere>,
    pub name: String,
    pub server: bool,
    pub saved_at: i64,
    pub dimension: Dimension,
    pub time: u32,
    /// feet, inside the area
    pub spot: [f32; 3],
    /// game yaw in degrees: the way the camera looks
    pub yaw: f32,
    pub palette: Vec<String>,
    /// y * SIZE * SIZE + z * SIZE + x
    pub blocks: Vec<u16>,
    /// block light in the high half, sky light in the low half
    pub light: Vec<u8>,
    pub tints: [Vec<u32>; 4],
    pub far_y: Vec<i16>,
    pub far_block: Vec<u16>,
    pub far_tint: Vec<u32>,
}

struct In<'a>(&'a [u8], usize);

impl<'a> In<'a> {
    fn take(&mut self, n: usize) -> Result<&'a [u8], String> {
        let s = self.0.get(self.1..self.1 + n).ok_or("cut short")?;
        self.1 += n;
        Ok(s)
    }
    fn i32(&mut self) -> Result<i32, String> {
        Ok(i32::from_be_bytes(self.take(4)?.try_into().unwrap()))
    }
    fn f32(&mut self) -> Result<f32, String> {
        Ok(f32::from_be_bytes(self.take(4)?.try_into().unwrap()))
    }
    fn atmosphere(&mut self) -> Option<Atmosphere> {
        if self.i32().ok()? != ATMOSPHERE {
            return None;
        }
        let colour = |p: &mut Self| p.i32().ok().map(|v| v as u32);
        let number = |p: &mut Self| p.f32().ok().filter(|v| v.is_finite());
        Some(Atmosphere {
            flags: colour(self)?,
            sun: [number(self)?, number(self)?, number(self)?],
            sun_colour: colour(self)?,
            sun_power: number(self)?,
            sky_top: colour(self)?,
            sky_low: colour(self)?,
            sky_below: colour(self)?,
            ambient: colour(self)?,
            ambient_power: number(self)?,
            ground: colour(self)?,
            fog: colour(self)?,
            fog_near: number(self)?,
            fog_far: number(self)?,
            glow: colour(self)?,
            glow_power: number(self)?,
            shaft: colour(self)?,
            shaft_power: number(self)?,
        })
    }
    fn utf(&mut self) -> Result<String, String> {
        let n = u16::from_be_bytes(self.take(2)?.try_into().unwrap()) as usize;
        Ok(String::from_utf8_lossy(self.take(n)?).into_owned())
    }
    fn u32s(&mut self, n: usize) -> Result<Vec<u32>, String> {
        Ok(self.take(n * 4)?.chunks_exact(4).map(|c| u32::from_be_bytes(c.try_into().unwrap())).collect())
    }
    fn u16s(&mut self, n: usize) -> Result<Vec<u16>, String> {
        Ok(self.take(n * 2)?.chunks_exact(2).map(|c| u16::from_be_bytes(c.try_into().unwrap())).collect())
    }
}

impl Scene {
    /// The gzip file as a whole; a damaged one gives an error, never a broken scene.
    pub fn read(gzip: &[u8]) -> Result<Scene, String> {
        let mut raw = Vec::new();
        flate2::read::GzDecoder::new(gzip).take(24 << 20).read_to_end(&mut raw).map_err(|e| e.to_string())?;
        let mut p = In(&raw, 0);
        if p.i32()? != MAGIC || p.i32()? != 1 {
            return Err("not a scene of this version".into());
        }
        let name = p.utf()?;
        let server = p.take(1)?[0] != 0;
        let saved_at = i64::from_be_bytes(p.take(8)?.try_into().unwrap());
        let _score = p.i32()?;
        let dimension = match p.i32()? {
            1 => Dimension::Nether,
            2 => Dimension::End,
            _ => Dimension::Overworld,
        };
        let time = p.i32()?.rem_euclid(24000) as u32;
        let _moon = p.i32()?;
        let spot = [p.f32()?, p.f32()?, p.f32()?];
        let yaw = p.f32()?;
        if !(spot[0] >= 1.0 && spot[0] < 95.0 && spot[2] >= 1.0 && spot[2] < 95.0 && spot[1] >= 1.0 && spot[1] < 93.0) || !yaw.is_finite() {
            return Err("bad spot".into());
        }
        let states = p.i32()?;
        if !(1..=30000).contains(&states) {
            return Err("bad palette".into());
        }
        let palette = (0..states).map(|_| p.utf()).collect::<Result<Vec<_>, _>>()?;
        let n = SIZE * SIZE * HEIGHT;
        let (high, low) = (p.take(n)?, p.take(n)?);
        let check = |v: u16| if (v as i32) < states { Ok(v) } else { Err("bad block".to_string()) };
        let blocks = high.iter().zip(low).map(|(&h, &l)| check(u16::from_be_bytes([h, l]))).collect::<Result<Vec<_>, _>>()?;
        let light = p.take(n)?.to_vec();
        let tints = [p.u32s(TINTS * TINTS)?, p.u32s(TINTS * TINTS)?, p.u32s(TINTS * TINTS)?, p.u32s(TINTS * TINTS)?];
        let far_y = p.u16s(FAR * FAR)?.into_iter().map(|v| v as i16).collect();
        let far_block = p.u16s(FAR * FAR)?.into_iter().map(check).collect::<Result<Vec<_>, _>>()?;
        let far_tint = p.u32s(FAR * FAR)?;
        if p.i32()? != MAGIC {
            return Err("cut short".into());
        }
        let look = p.atmosphere();
        Ok(Scene { look, name, server, saved_at, dimension, time, spot, yaw, palette, blocks, light, tints, far_y, far_block, far_tint })
    }

    pub fn block(&self, x: i32, y: i32, z: i32) -> u16 {
        if x < 0 || y < 0 || z < 0 || x >= SIZE as i32 || y >= HEIGHT as i32 || z >= SIZE as i32 {
            0
        } else {
            self.blocks[(y as usize * SIZE + z as usize) * SIZE + x as usize]
        }
    }

    /// (sky light, block light), 0-15; full sky outside the area.
    pub fn light_at(&self, x: i32, y: i32, z: i32) -> (u8, u8) {
        if x < 0 || y < 0 || z < 0 || x >= SIZE as i32 || y >= HEIGHT as i32 || z >= SIZE as i32 {
            (15, 0)
        } else {
            let v = self.light[(y as usize * SIZE + z as usize) * SIZE + x as usize];
            (v & 15, v >> 4)
        }
    }

    /// Biome colour of a kind (0 grass, 1 foliage, 2 dry foliage, 3 water) at a column.
    pub fn tint(&self, kind: usize, x: i32, z: i32) -> u32 {
        let c = |v: i32| (v / 2).clamp(0, TINTS as i32 - 1) as usize;
        self.tints[kind][c(z) * TINTS + c(x)]
    }
}
