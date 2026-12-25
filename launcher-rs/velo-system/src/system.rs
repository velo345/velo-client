//! `ProcessBuilder` for the installers and relaunches, behind a trait so a test records instead of running.

use std::io::{self, Read};
use std::process::{Command, Stdio};

pub trait Spawned: Send {
    /// None while it runs.
    fn exit_code(&mut self) -> Option<i32>;
}

pub trait System: Send + Sync {
    fn on_path(&self, binary: &str) -> bool;
    /// Starts the program with its output discarded and doesn't wait for it.
    fn spawn(&self, command: &[String]) -> io::Result<Box<dyn Spawned>>;
    /// Starts it, reads stdout and stderr together and waits: exit code and output.
    fn run(&self, command: &[String]) -> io::Result<(i32, String)>;
}

pub struct Real;

fn command(parts: &[String]) -> io::Result<Command> {
    let (program, args) = parts.split_first().ok_or_else(|| io::Error::other("empty command"))?;
    let mut command = Command::new(program);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        command.creation_flags(CREATE_NO_WINDOW);
        for arg in args {
            // cmd.exe has its own quoting: an argument that brings quotes is passed as written
            if program.eq_ignore_ascii_case("cmd.exe") && arg.contains('"') {
                command.raw_arg(arg);
            } else {
                command.arg(arg);
            }
        }
    }
    #[cfg(not(windows))]
    command.args(args);
    Ok(command)
}

/// Java's exit value: 128 + signal for a process a signal ended.
pub fn exit_code(status: std::process::ExitStatus) -> i32 {
    #[cfg(unix)]
    {
        use std::os::unix::process::ExitStatusExt;
        if let Some(signal) = status.signal() {
            return 128 + signal;
        }
    }
    status.code().unwrap_or(-1)
}

struct Running(std::process::Child);

impl Spawned for Running {
    fn exit_code(&mut self) -> Option<i32> {
        self.0.try_wait().ok().flatten().map(exit_code)
    }
}

impl System for Real {
    fn on_path(&self, binary: &str) -> bool {
        crate::platform::on_path(binary)
    }

    fn spawn(&self, parts: &[String]) -> io::Result<Box<dyn Spawned>> {
        let child = command(parts)?.stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null()).spawn()?;
        Ok(Box::new(Running(child)))
    }

    fn run(&self, parts: &[String]) -> io::Result<(i32, String)> {
        let (mut reader, writer) = io::pipe()?;
        let mut command = command(parts)?;
        command.stdin(Stdio::null()).stdout(writer.try_clone()?).stderr(writer);
        let mut child = command.spawn()?;
        drop(command);
        let mut output = Vec::new();
        reader.read_to_end(&mut output)?;
        let status = child.wait()?;
        Ok((exit_code(status), String::from_utf8_lossy(&output).into_owned()))
    }
}
