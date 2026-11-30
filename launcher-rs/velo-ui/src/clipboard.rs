//! `javafx.scene.input.Clipboard`: the system clipboard where there is one, an in-process one otherwise.

#[derive(Default)]
pub struct Clipboard {
    local: String,
    system: Option<arboard::Clipboard>,
    tried: bool,
}

impl Clipboard {
    fn system(&mut self) -> Option<&mut arboard::Clipboard> {
        if !self.tried {
            self.tried = true;
            // headless runs (tests, gate) never touch the user's clipboard
            if std::env::var_os("VELO_UI_HEADLESS").is_none() {
                self.system = arboard::Clipboard::new().ok();
            }
        }
        self.system.as_mut()
    }

    pub fn get_string(&mut self) -> Option<String> {
        match self.system() {
            Some(c) => c.get_text().ok().or_else(|| Some(self.local.clone()).filter(|s| !s.is_empty())),
            None => Some(self.local.clone()).filter(|s| !s.is_empty()),
        }
    }

    pub fn set_image(&mut self, image: &crate::image::Image) {
        let pixels = image.argb_pixels();
        if let Some(c) = self.system() {
            let bytes: Vec<u8> = pixels.iter().flat_map(|p| [(p >> 16) as u8, (p >> 8) as u8, *p as u8, (p >> 24) as u8]).collect();
            let data = arboard::ImageData { width: image.width() as usize, height: image.height() as usize, bytes: bytes.into() };
            let _ = c.set_image(data);
        }
    }

    pub fn get_image(&mut self) -> Option<crate::image::Image> {
        let data = self.system()?.get_image().ok()?;
        let pixels: Vec<u32> = data.bytes.chunks_exact(4).map(|p| u32::from_be_bytes([p[3], p[0], p[1], p[2]])).collect();
        crate::image::Image::from_argb(data.width, data.height, &pixels)
    }

    pub fn set_string(&mut self, text: &str) {
        self.local = text.to_string();
        if let Some(c) = self.system() {
            let _ = c.set_text(text.to_string());
        }
    }
}
