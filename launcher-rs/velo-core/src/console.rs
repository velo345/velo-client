//! Windows: the launcher has no console of its own (it is built for the GUI subsystem, as the Java launcher is
//! started through `javaw`), so a console program it starts - `java.exe`, `powershell`, `reg`, FFmpeg - would
//! open a black console window of its own. `CREATE_NO_WINDOW` stops that. Nothing to do elsewhere.

use std::process::Command;

pub const CREATE_NO_WINDOW: u32 = 0x0800_0000;

/// No console window for the child (Windows only; a no-op elsewhere).
pub fn hide(command: &mut Command) -> &mut Command {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(CREATE_NO_WINDOW);
    }
    command
}
