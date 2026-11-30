//! `instance/InstancePaths`: the folders of one profile (`<root>/instances/<id>/`, its own game directory).

use crate::env::Env;
use std::path::PathBuf;

pub fn root(env: &Env) -> PathBuf {
    env.instances()
}

pub fn dir(env: &Env, id: &str) -> PathBuf {
    env.instance_dir(id)
}

pub fn metadata_file(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("instance.json")
}

pub fn icon_file(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("icon.png")
}

pub fn game_dir(env: &Env, id: &str) -> PathBuf {
    dir(env, id)
}

pub fn mods_dir(env: &Env, id: &str) -> PathBuf {
    env.mods_dir(id)
}

pub fn resource_packs_dir(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("resourcepacks")
}

pub fn shader_packs_dir(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("shaderpacks")
}

/// Litematica's default, `<gamedir>/schematics/`.
pub fn schematics_litematica_dir(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("schematics")
}

/// WorldEdit (Fabric)'s default `saveDir`.
pub fn schematics_world_edit_dir(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("config").join("worldedit").join("schematics")
}

pub fn logs_dir(env: &Env, id: &str) -> PathBuf {
    env.logs_dir(id)
}

pub fn saves_dir(env: &Env, id: &str) -> PathBuf {
    dir(env, id).join("saves")
}

pub fn ensure_root(env: &Env) -> std::io::Result<()> {
    std::fs::create_dir_all(root(env))
}

pub fn ensure_directories(env: &Env, id: &str) -> std::io::Result<()> {
    env.ensure_instance_dirs(id)
}
