//! Mirrors `MiniGame`: one of the Home arcade's games (the world, Snake, Blockfall), driven and drawn by the arcade.

use crate::gson::Object;
use crate::shared::{Key, MouseEvent, Shared};
use crate::sim::Cme;
use velo_canvas::GraphicsContext;

pub trait MiniGame {
    fn id(&self) -> &'static str;

    fn music(&mut self) -> String;

    /// `Err` = the Java game threw mid-update, so the rest of that frame does not happen.
    fn update(&mut self, sh: &mut Shared, dt: f64) -> Result<(), Cme>;

    fn render(&mut self, sh: &mut Shared, g: &mut GraphicsContext, w: f64, h: f64, t: f64);

    fn key(&mut self, sh: &mut Shared, code: Key, down: bool);

    fn mouse(&mut self, _sh: &mut Shared, _event: MouseEvent) {}

    fn scroll(&mut self, _sh: &mut Shared, _delta_y: f64) {}

    /// True when nothing is happening and the Home GUI may come back.
    fn restful(&self) -> bool;

    /// The GUI came back: settle into a calm pose (the player turns to face you).
    fn rest(&mut self) {}

    fn save(&mut self, _out: &mut Object) {}

    fn load(&mut self, _sh: &mut Shared, _in: &Object) -> Result<(), String> {
        Ok(())
    }

    /// True while the game must keep running behind menus (party co-op).
    fn keeps_running(&self) -> bool {
        false
    }

    fn dispose(&mut self) {}
}
