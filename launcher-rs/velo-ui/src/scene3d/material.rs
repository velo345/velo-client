//! `PhongMaterial`

use std::sync::Arc;

use super::texture::Texture;
use crate::color::Rgba;

#[derive(Clone)]
pub struct Material {
    pub diffuse_color: Rgba,
    pub diffuse_map: Option<Arc<Texture>>,
    /// null in JavaFX: no specular term at all
    pub specular_color: Option<Rgba>,
    pub specular_power: f64,
    pub self_illum_map: Option<Arc<Texture>>,
}

impl Default for Material {
    fn default() -> Material {
        Material { diffuse_color: Rgba::WHITE, diffuse_map: None, specular_color: None, specular_power: 32.0, self_illum_map: None }
    }
}

impl Material {
    /// `new PhongMaterial(color)`
    pub fn color(c: Rgba) -> Material {
        Material { diffuse_color: c, ..Default::default() }
    }
}
