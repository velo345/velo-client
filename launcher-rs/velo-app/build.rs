//! Windows: puts the launcher's icon into the .exe (Explorer, the Start menu and the installer's shortcuts show the
//! file's own icon; the window's icon is set at run time). A compiled resource file (.res) is written by hand - icon
//! images and their group - and handed to the MSVC linker, so no resource compiler (rc.exe) is needed. Other systems
//! and the GNU target build exactly as before.

use std::path::Path;

fn main() {
    println!("cargo:rerun-if-env-changed=VELO_LAUNCHER_DEV");
    println!("cargo:rerun-if-changed=build.rs");
    let windows = std::env::var("CARGO_CFG_TARGET_OS").is_ok_and(|v| v == "windows");
    let msvc = std::env::var("CARGO_CFG_TARGET_ENV").is_ok_and(|v| v == "msvc");
    if !(windows && msvc) {
        return;
    }
    let dev = std::env::var("VELO_LAUNCHER_DEV").is_ok_and(|v| v == "true");
    let icon = Path::new(&std::env::var("CARGO_MANIFEST_DIR").unwrap()).join("../..").join(if dev { "Logo-dev.ico" } else { "Logo.ico" });
    println!("cargo:rerun-if-changed={}", icon.display());
    let Ok(ico) = std::fs::read(&icon) else {
        println!("cargo:warning=no {}: the .exe gets no icon", icon.display());
        return;
    };
    let Some(res) = icon_resources(&ico) else {
        println!("cargo:warning={} is not an icon file: the .exe gets no icon", icon.display());
        return;
    };
    let out = Path::new(&std::env::var("OUT_DIR").unwrap()).join("launcher-icon.res");
    std::fs::write(&out, res).unwrap();
    println!("cargo:rustc-link-arg-bins={}", out.display());
}

fn u16_at(d: &[u8], i: usize) -> Option<u16> {
    Some(u16::from_le_bytes(d.get(i..i + 2)?.try_into().ok()?))
}

fn u32_at(d: &[u8], i: usize) -> Option<u32> {
    Some(u32::from_le_bytes(d.get(i..i + 4)?.try_into().ok()?))
}

const RT_ICON: u16 = 3;
const RT_GROUP_ICON: u16 = 14;
/// MOVEABLE | PURE | DISCARDABLE, what rc.exe writes for icons.
const FLAGS: u16 = 0x1030;

/// One resource entry of a .res file: sizes, type and name as numbers, then the data padded to four bytes.
fn entry(out: &mut Vec<u8>, kind: u16, id: u16, data: &[u8]) {
    out.extend((data.len() as u32).to_le_bytes());
    out.extend(32u32.to_le_bytes()); // header size: 8 + type 4 + name 4 + 16
    out.extend([0xFF, 0xFF]);
    out.extend(kind.to_le_bytes());
    out.extend([0xFF, 0xFF]);
    out.extend(id.to_le_bytes());
    out.extend(0u32.to_le_bytes()); // data version
    out.extend(FLAGS.to_le_bytes());
    out.extend(0x0409u16.to_le_bytes()); // language: English (US)
    out.extend(0u32.to_le_bytes()); // version
    out.extend(0u32.to_le_bytes()); // characteristics
    out.extend(data);
    while out.len() % 4 != 0 {
        out.push(0);
    }
}

/// The .res file for an .ico: every image as an RT_ICON and one RT_GROUP_ICON (id 1) listing them.
fn icon_resources(ico: &[u8]) -> Option<Vec<u8>> {
    if u16_at(ico, 0)? != 0 || u16_at(ico, 2)? != 1 {
        return None;
    }
    let count = u16_at(ico, 4)? as usize;
    let mut out = Vec::new();
    // a .res file starts with an empty entry
    entry_empty(&mut out);
    let mut group = Vec::new();
    group.extend(0u16.to_le_bytes());
    group.extend(1u16.to_le_bytes());
    group.extend((count as u16).to_le_bytes());
    for i in 0..count {
        let at = 6 + 16 * i;
        let (size, offset) = (u32_at(ico, at + 8)? as usize, u32_at(ico, at + 12)? as usize);
        let image = ico.get(offset..offset + size)?;
        let id = (i + 1) as u16;
        entry(&mut out, RT_ICON, id, image);
        group.extend(ico.get(at..at + 4)?); // width, height, colours, reserved
        group.extend(1u16.to_le_bytes()); // planes
        group.extend(u16_at(ico, at + 6)?.to_le_bytes()); // bits per pixel
        group.extend((size as u32).to_le_bytes());
        group.extend(id.to_le_bytes());
    }
    entry(&mut out, RT_GROUP_ICON, 1, &group);
    Some(out)
}

fn entry_empty(out: &mut Vec<u8>) {
    out.extend(0u32.to_le_bytes());
    out.extend(32u32.to_le_bytes());
    out.extend([0xFF, 0xFF, 0, 0, 0xFF, 0xFF, 0, 0]);
    out.extend([0u8; 16]);
}
