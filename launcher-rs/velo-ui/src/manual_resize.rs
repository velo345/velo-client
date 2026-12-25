//! Resizing a window from its edges by hand, for systems whose window API has no resize drag (winit's
//! `drag_resize_window` is not supported on macOS). The maths of `WindowChrome.resizeWith`: the pointer's move since
//! the press grows or shrinks the sides the edge touches, never below the minimum, and a west or north edge moves the
//! window so the opposite edge stays where it is.

use crate::node::Cursor;

/// A resize in progress: where the window was and where the pointer was (screen points) when the edge was pressed.
#[derive(Clone, Copy, Debug)]
pub struct Drag {
    pub edge: Cursor,
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
    pub pointer: (f64, f64),
}

/// The window's new `(x, y, width, height)` for the pointer at `now` (screen points). `min` is the stage's own minimum
/// size; the frame never gets smaller than 400 x 300 whatever that says.
pub fn bounds(drag: &Drag, now: (f64, f64), min: (f64, f64)) -> (f64, f64, f64, f64) {
    let (dx, dy) = (now.0 - drag.pointer.0, now.1 - drag.pointer.1);
    let (min_w, min_h) = (min.0.max(400.0), min.1.max(300.0));
    let west = matches!(drag.edge, Cursor::WResize | Cursor::NwResize | Cursor::SwResize);
    let east = matches!(drag.edge, Cursor::EResize | Cursor::NeResize | Cursor::SeResize);
    let north = matches!(drag.edge, Cursor::NResize | Cursor::NwResize | Cursor::NeResize);
    let south = matches!(drag.edge, Cursor::SResize | Cursor::SwResize | Cursor::SeResize);
    let (mut x, mut y, mut w, mut h) = (drag.x, drag.y, drag.width, drag.height);
    if east {
        w = min_w.max(drag.width + dx);
    }
    if south {
        h = min_h.max(drag.height + dy);
    }
    if west {
        w = min_w.max(drag.width - dx);
        x = drag.x + drag.width - w;
    }
    if north {
        h = min_h.max(drag.height - dy);
        y = drag.y + drag.height - h;
    }
    (x.round(), y.round(), w.round(), h.round())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn drag(edge: Cursor) -> Drag {
        Drag { edge, x: 100.0, y: 80.0, width: 1240.0, height: 790.0, pointer: (1340.0, 500.0) }
    }

    #[test]
    fn east_and_south_edges_grow_with_the_pointer() {
        assert_eq!(bounds(&drag(Cursor::EResize), (1400.0, 520.0), (1240.0, 790.0)), (100.0, 80.0, 1300.0, 790.0));
        assert_eq!(bounds(&drag(Cursor::SeResize), (1400.0, 520.0), (1240.0, 790.0)), (100.0, 80.0, 1300.0, 810.0));
    }

    #[test]
    fn west_and_north_edges_keep_the_far_side_still() {
        // pulling the west edge 60 to the left: 60 wider, 60 further left, east edge unchanged
        let (x, _, w, _) = bounds(&drag(Cursor::WResize), (1280.0, 500.0), (400.0, 300.0));
        assert_eq!((x, w), (40.0, 1300.0));
        assert_eq!(x + w, 100.0 + 1240.0);
        let (_, y, _, h) = bounds(&drag(Cursor::NwResize), (1340.0, 450.0), (400.0, 300.0));
        assert_eq!((y, h), (30.0, 840.0));
    }

    #[test]
    fn never_below_the_minimum() {
        // the stage minimum of 1240 x 790 holds, the far edge stays put
        let (x, _, w, _) = bounds(&drag(Cursor::WResize), (1900.0, 500.0), (1240.0, 790.0));
        assert_eq!((x, w), (100.0, 1240.0));
        // a stage with no minimum still keeps 400 x 300
        let (_, _, w, h) = bounds(&drag(Cursor::SeResize), (-5000.0, -5000.0), (0.0, 0.0));
        assert_eq!((w, h), (400.0, 300.0));
    }
}
