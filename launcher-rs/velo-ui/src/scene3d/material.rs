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
    /// Not in JavaFX's material: the opacity of a 2D node drawn as a quad inside a 3D scene (glyph particles). 3D
    /// shapes ignore node opacity, so leave it at 1 for them.
    pub opacity: f64,
}

impl Default for Material {
    fn default() -> Material {
        Material { diffuse_color: Rgba::WHITE, diffuse_map: None, specular_color: None, specular_power: 32.0, self_illum_map: None, opacity: 1.0 }
    }
}

impl Material {
    /// `new PhongMaterial(color)`
    pub fn color(c: Rgba) -> Material {
        Material { diffuse_color: c, ..Default::default() }
    }
}
