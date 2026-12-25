//! Port of `ui/Icons`: the line icons (24-unit grid, round caps) drawn as vector paths.

use crate::geom::Pos;
use crate::node::{Geometry, LineCap, LineJoin, NodeId};
use crate::ui::Ui;
use crate::value::Paint;

/// name -> SVG path (generated from the Java map).
pub const PATHS: &[(&str, &str)] = &[
    ("layers", "M12 3l9 5-9 5-9-5zM3 13l9 5 9-5"),
    ("terminal", "M3 6a2.5 2.5 0 0 1 2.5-2.5h13A2.5 2.5 0 0 1 21 6v12a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 18zM7.5 10l2.5 2-2.5 2M12.5 15h4"),
    ("pulse", "M3 12h4l2-5 4 10 2-5h6"),
    ("sun", "M12 3v2M12 19v2M5 5l1.4 1.4M17.6 17.6 19 19M3 12h2M19 12h2M5 19l1.4-1.4M17.6 6.4 19 5M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8z"),
    ("file-code", "M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9zM14 3v6h6M10 13l-2 2 2 2M14 13l2 2-2 2"),
    ("cube", "M3 7l9-4 9 4-9 4zM3 7v10l9 4 9-4V7M12 11v10"),
    ("package", "M4 6h16M4 6v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V6M4 6l2-3h12l2 3M9 11h6"),
    ("hanger", "M12 8a2.5 2.5 0 1 0-2.5-2.5M12 8v2l9 6.5c.8.6.4 1.5-.5 1.5h-17c-.9 0-1.3-.9-.5-1.5L12 10"),
    ("home", "M3 11l9-8 9 8M5 9.5V21h5v-6h4v6h5V9.5"),
    ("library", "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"),
    ("server", "M4 4h16v7H4zM4 13h16v7H4zM8 7.5h.01M8 16.5h.01"),
    ("store", "M5 7h14l1 13H4zM9 7a3 3 0 0 1 6 0"),
    ("locker", "M10 7.5a2 2 0 1 1 2.6 1.9c-.4.1-.6.5-.6.9V11M2.5 18.5 12 12l9.5 6.5z"),
    ("shirt", "M20.4 7.6 16 4l-1.5 2a3 3 0 0 1-5 0L8 4 3.6 7.6 6 11h2v9h8v-9h2z"),
    ("news", "M4 4h13v16H6a2 2 0 0 1-2-2zM17 9h3v9a2 2 0 0 1-3 2M7.5 8h6M7.5 12h6M7.5 16h4"),
    ("clips", "M3 6h13v12H3zM16 10l5-3v10l-5-3"),
    ("search", "M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM20 20l-3.5-3.5"),
    ("friends", "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM2 21c0-3.9 3.1-7 7-7s7 3.1 7 7M16 3.5a4 4 0 0 1 0 7.5M22 21c0-3-1.8-5.6-4.5-6.6"),
    ("bell", "M6 9a6 6 0 1 1 12 0c0 7 3 8 3 8H3s3-1 3-8M10.3 21a1.9 1.9 0 0 0 3.4 0"),
    ("settings", "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"),
    ("chevron-down", "M6 9l6 6 6-6"),
    ("chevron-up", "M6 15l6-6 6 6"),
    ("chevron-left", "M15 6l-6 6 6 6"),
    ("chevron-right", "M9 6l6 6-6 6"),
    ("chevrons-updown", "M7 15l5 5 5-5M7 9l5-5 5 5"),
    ("arrow-left", "M19 12H5M11 18l-6-6 6-6"),
    ("plus", "M12 5v14M5 12h14"),
    ("close", "M6 6l12 12M18 6 6 18"),
    ("check", "M5 12l5 5L20 7"),
    ("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"),
    ("wifi-off", "M2 8.8a15 15 0 0 1 4.2-2.7M10.7 5.1A15 15 0 0 1 22 8.8M5 12.9a10 10 0 0 1 5.2-2.7M16.8 11.5a10 10 0 0 1 2.2 1.4M8.5 16.4a5 5 0 0 1 7 0M12 20h.01M2 2l20 20"),
    ("globe", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"),
    ("sliders", "M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M16 4v4M10 10v4M18 16v4"),
    ("more", "M5 12h.01M12 12h.01M19 12h.01"),
    ("download", "M12 3v12M7 10l5 5 5-5M5 21h14"),
    ("upload", "M12 15V3M7 8l5-5 5 5M5 21h14"),
    ("trash", "M3 6h18M8 6V4h8v2M6 6l1 14h10l1-14M10 11v5M14 11v5"),
    ("edit", "M12 20h9M16.5 3.5a2.1 2.1 0 1 1 3 3L7 19l-4 1 1-4z"),
    ("copy", "M9 9h11v11H9zM5 15H4V4h11v1"),
    ("star", "M12 3l2.6 5.4 5.9.8-4.3 4.1 1 5.8L12 16.4 6.8 19.1l1-5.8L3.5 9.2l5.9-.8z"),
    ("heart", "M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21.2l8.8-8.8a5.5 5.5 0 0 0 0-7.8z"),
    ("gift", "M3 8h18v4H3zM5 12h14v9H5zM12 8v13M12 8S10 3 7.5 3a2.5 2.5 0 0 0 0 5M12 8s2-5 4.5-5a2.5 2.5 0 0 1 0 5"),
    ("eye", "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"),
    ("refresh", "M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5"),
    ("lock", "M5 11h14v10H5zM8 11V7a4 4 0 0 1 8 0v4"),
    ("external", "M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"),
    ("user", "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21c0-4.4 3.6-8 8-8s8 3.6 8 8"),
    ("user-plus", "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM2 21c0-3.9 3.1-7 7-7 1.6 0 3 .5 4.2 1.4M19 14v6M16 17h6"),
    ("logout", "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"),
    ("palette", "M12 3a9 9 0 1 0 0 18c1 0 1.5-.8 1.5-1.5 0-1.2-1-1.5-1-2.5 0-.8.7-1.5 1.5-1.5H16a5 5 0 0 0 5-5c0-4.1-4-7.5-9-7.5zM7.5 11h.01M10 7.5h.01M15 7.5h.01"),
    ("image", "M3 5h18v14H3zM3 16l5-5 4 4 3-3 6 6M15.5 9a1.5 1.5 0 1 0 0-.01"),
    ("grid", "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"),
    ("list", "M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"),
    ("filter", "M3 5h18l-7 8v6l-4 2v-8z"),
    ("zap", "M13 2 4 14h7l-1 8 9-12h-7z"),
    ("shield", "M12 3 4 6v6c0 4.5 3.4 7.7 8 9 4.6-1.3 8-4.5 8-9V6z"),
    ("link", "M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1M14 10a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1"),
    ("share", "M18 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM6 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM18 22a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM8.6 13.5l6.8 4M15.4 6.5l-6.8 4"),
    ("box", "M21 16V8l-9-5-9 5v8l9 5zM3.3 7l8.7 5 8.7-5M12 22V12"),
    ("cpu", "M6 6h12v12H6zM9 9h6v6H9zM9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"),
    ("trophy", "M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0zM17 5h3v2a3 3 0 0 1-3 3M7 5H4v2a3 3 0 0 0 3 3"),
    ("sparkles", "M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z"),
    ("clock", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7v5l3 2"),
    ("message", "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"),
    ("send", "M22 2 11 13M22 2l-7 20-4-9-9-4z"),
    ("swap", "M7 7h13l-3-3M17 17H4l3 3"),
    ("info", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 11v6M12 7.5h.01"),
    ("warning", "M12 3 2 20h20zM12 10v4M12 17h.01"),
    ("play", "M7 4.5v15l12.5-7.5z"),
    ("stop", "M6 6h12v12H6z"),
    ("pause", "M6.5 4.5h3.5v15H6.5zM14 4.5h3.5v15H14z"),
    ("volume", "M4 9.5h4L13 5v14l-5-4.5H4zM16.5 9a4 4 0 0 1 0 6M19 6.5a7.5 7.5 0 0 1 0 11"),
    ("volume-off", "M4 9.5h4L13 5v14l-5-4.5H4zM16.5 9.5l5 5M21.5 9.5l-5 5"),
    ("flag", "M5 21V4M5 4h11l-2 4 2 4H5"),
    ("expand", "M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5"),
    ("wings", "M12 9C9 6 5 4.5 2 5C2.5 8 4 10 6 11.5C5 11.7 4 11.6 3 11.2C4.2 13.2 6 14.4 8 14.7C7.2 15.1 6.4 15.3 5.5 15.2C7.6 17 10 17 12 14M12 9C15 6 19 4.5 22 5C21.5 8 20 10 18 11.5C19 11.7 20 11.6 21 11.2C19.8 13.2 18 14.4 16 14.7C16.8 15.1 17.6 15.3 18.5 15.2C16.4 17 14 17 12 14"),
    ("aura", "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM4.9 4.9l2.1 2.1M17 17l2.1 2.1M3 12h2M19 12h2M4.9 19.1 7 17M17 7l2.1-2.1M12 2v2M12 20v2"),
    ("cape", "M8 4h8M8 4C7 9 5.5 14 4 20C6.5 21 9.5 19 12 20C14.5 21 17.5 19 20 20C18.5 14 17 9 16 4M10 4l2 2.5 2-2.5"),
    ("skin", "M8 3h8v6H8zM6 9h12v7H6zM8 16h3v5H8zM13 16h3v5h-3z"),
    ("badge", "M12 15a6 6 0 1 0 0-12 6 6 0 0 0 0 12zM8.5 13.9 7 21.5l5-2.8 5 2.8-1.5-7.6M9.6 9l1.7 1.7 3.1-3.2"),
    ("paw", "M12 12.5c-2.5 0-4.8 3.2-4.8 5.6 0 1.6 1.2 2.5 2.6 2.3.8-.1 1.4-.6 2.2-.6s1.4.5 2.2.6c1.4.2 2.6-.7 2.6-2.3 0-2.4-2.3-5.6-4.8-5.6zM3 10.8a1.7 2.1 0 1 0 3.4 0 1.7 2.1 0 1 0-3.4 0M7.1 6a1.7 2.2 0 1 0 3.4 0 1.7 2.2 0 1 0-3.4 0M13.5 6a1.7 2.2 0 1 0 3.4 0 1.7 2.2 0 1 0-3.4 0M17.6 10.8a1.7 2.1 0 1 0 3.4 0 1.7 2.1 0 1 0-3.4 0"),
    ("keyboard", "M3 6h18v12H3zM7 10h.01M11 10h.01M15 10h.01M7 14h10"),
    ("map", "M9 4 3 6v14l6-2 6 2 6-2V4l-6 2zM9 4v14M15 6v14"),
    ("ticket", "M3 8a2 2 0 0 0 0 4v4h18v-4a2 2 0 0 1 0-4V4H3zM9 4v12"),
    ("crown", "M3 8l4 4 5-7 5 7 4-4-2 11H5z"),
    ("scissors", "M6 9a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM6 21a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM20 4 8.1 15.9M14.5 14.5 20 20M8.1 8.1 12 12"),
    ("bug", "M8 9a4 4 0 0 1 8 0v6a4 4 0 0 1-8 0zM12 9v10M4 13h4M16 13h4M5 7l3 2M19 7l-3 2M5 19l3-2M19 19l-3-2"),
    ("skull", "M12 3a8 8 0 0 0-8 8c0 2.6 1.2 4.4 3 5.5V20h10v-3.5c1.8-1.1 3-2.9 3-5.5a8 8 0 0 0-8-8zM9 11.5a1.5 1.5 0 1 1 0 .01M15 11.5a1.5 1.5 0 1 1 0 .01M10 20v-2M14 20v-2M11 15.5h2"),
    ("hat", "M8 4h8v11H8zM3 18c3 1.5 15 1.5 18 0M8 12h8"),
    ("ears", "M5 15 6 4l5 5M19 15 18 4l-5 5M6 15a6 5 0 0 0 12 0"),
    ("glasses", "M2 11h2.5M19.5 11H22M10 13a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 13a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM10 12.5c1.3-1 2.7-1 4 0"),
    ("mask", "M4 5c5 2 11 2 16 0v6a8 8 0 0 1-16 0zM7.5 10.5h3M13.5 10.5h3M9 15c2 1.4 4 1.4 6 0"),
    ("headband", "M4 8c5-2 11-2 16 0v4c-5-2-11-2-16 0zM18 12l2.5 6M16.5 11.5 17 19"),
    ("necklace", "M5 3c0 6 3 10 7 10s7-4 7-10M12 13v2.5M12 15.5 10 18l2 3 2-3z"),
    ("watch", "M9 3h6l1 4M9 3 8 7M8 17l1 4h6l1-4M12 9.5V12l1.5 1M17 12a5 5 0 1 1-10 0 5 5 0 0 1 10 0z"),
    ("shoe", "M3 17V8l4 1 2.5-2.5L13 11l6 2a2 2 0 0 1 2 2v2zM3 17h18v2.5H3z"),
    ("backpack", "M6 9a4 4 0 0 1 4-4h4a4 4 0 0 1 4 4v11H6zM9.5 5V3h5v2M9 13h6v4H9z"),
    // the 2026 design's own names (design/launcher-redesign/base.js)
    ("bag", "M5 8h14l1 13H4zM8.5 8a3.5 3.5 0 0 1 7 0"),
    ("users", "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8M2 21c0-4 3-6.5 7-6.5s7 2.5 7 6.5M16 3.5a4 4 0 0 1 0 7M18 15c2.5.8 4 3 4 6"),
    ("clip", "M3 6h12v12H3zM15 10.5l6-3.5v10l-6-3.5"),
    ("gear", "M10.16 5.35L10.36 2.44L13.64 2.44L13.84 5.35L15.40 6.00L17.60 4.08L19.92 6.40L18.00 8.60L18.65 10.16L21.56 10.36L21.56 13.64L18.65 13.84L18.00 15.40L19.92 17.60L17.60 19.92L15.40 18.00L13.84 18.65L13.64 21.56L10.36 21.56L10.16 18.65L8.60 18.00L6.40 19.92L4.08 17.60L6.00 15.40L5.35 13.84L2.44 13.64L2.44 10.36L5.35 10.16L6.00 8.60L4.08 6.40L6.40 4.08L8.60 6.00zM12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4"),
    ("minus", "M5 12h14"),
    ("x", "M6 6l12 12M18 6L6 18"),
    ("down", "M6 9l6 6 6-6"),
    ("up", "M6 15l6-6 6 6"),
    ("right", "M9 6l6 6-6 6"),
    ("left", "M15 6l-6 6 6 6"),
    ("max", "M6 6h12v12H6z"),
    ("chat", "M4 5h16v11H9l-5 4z"),
    ("mic", "M12 14a3 3 0 0 0 3-3V6a3 3 0 0 0-6 0v5a3 3 0 0 0 3 3M6 11a6 6 0 0 0 12 0M12 17v4"),
    ("mic-off", "M12 14a3 3 0 0 0 3-3V6a3 3 0 0 0-6 0v5a3 3 0 0 0 3 3M6 11a6 6 0 0 0 12 0M12 17v4M4 4l16 16"),
    ("headphones-off", "M5 17v-5a7 7 0 0 1 14 0v5M5 14h3v6H5zM16 14h3v6h-3zM4 4l16 16"),
    ("phone", "M5 4h4l2 5-2.500 1.500a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A15 15 0 0 1 3 6a2 2 0 0 1 2-2"),
    ("sword", "M20 4l-1 5L9 19l-4-4L15 5zM4 14l6 6M6.500 17.500L3 21"),
    ("compass", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18M15.500 8.500l-2 5-5 2 2-5z"),
    ("flame", "M12 21c-4 0-6.500-2.800-6.500-6.500C5.500 10 10 9 10 3c4 2 4 6 4 8 1-.5 1.500-1.500 1.500-2.500 2 2 3 4 3 6 0 3.700-2.500 6.500-6.500 6.500"),
    ("bolt", "M13 2L5 14h6l-1 8 9-13h-6z"),
    ("dice", "M4 4h16v16H4zM9 9h.01M15 15h.01M15 9h.01M9 15h.01"),
    ("wrench", "M15 3a6 6 0 0 0-5.500 8L3 17.500 6.500 21 13 14.500A6 6 0 0 0 21 9l-4 2-3-3 2-4z"),
    ("cloud", "M7 19a5 5 0 0 1-.5-10 6 6 0 0 1 11.500 2 4 4 0 0 1 0 8z"),
];

pub fn has(name: &str) -> bool {
    PATHS.iter().any(|p| p.0 == name)
}

/// The path of `name`, or of "info" when there is no such icon.
pub fn path(name: &str) -> &'static str {
    PATHS.iter().find(|p| p.0 == name).or_else(|| PATHS.iter().find(|p| p.0 == "info")).map_or("", |p| p.1)
}

/// `Icons.icon(name, size, color)`: a stroked line icon, `size` px square.
pub fn icon(ui: &mut Ui, name: &str, size: f64, color: impl Into<Paint>) -> NodeId {
    icon_width(ui, name, size, color, 1.9)
}

pub fn icon_width(ui: &mut Ui, name: &str, size: f64, color: impl Into<Paint>, stroke_width: f64) -> NodeId {
    let color = color.into();
    let svg = ui.shape(Geometry::SvgPath { content: path(name).into() });
    let filled = matches!(name, "play" | "stop" | "pause");
    ui.set_shape_fill(svg, Some(if filled { color.clone() } else { crate::color::Rgba::TRANSPARENT.into() }));
    ui.set_stroke(svg, Some(color));
    ui.set_stroke_width(svg, stroke_width);
    ui.set_stroke_line_cap(svg, LineCap::Round);
    ui.set_stroke_line_join(svg, LineJoin::Round);
    ui.set_scale(svg, size / 24.0);
    let group = ui.group(&[svg]);
    let boxed = ui.stack(&[group]);
    ui.set_alignment(boxed, Pos::Center);
    ui.set_min_size(boxed, size, size);
    ui.set_pref_size(boxed, size, size);
    ui.set_max_size(boxed, size, size);
    ui.set_mouse_transparent(boxed, true);
    ui.add_class(boxed, "vicon");
    boxed
}

/// `Icons.pathOf(icon)`: the icon's path node, to recolour it later.
pub fn path_of(ui: &Ui, icon: NodeId) -> Option<NodeId> {
    let group = *ui.children(icon).first()?;
    let svg = *ui.children(group).first()?;
    matches!(ui.geometry(svg), Some(Geometry::SvgPath { .. })).then_some(svg)
}
