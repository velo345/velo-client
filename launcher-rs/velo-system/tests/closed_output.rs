//! BUG-182, BUG-244, BUG-260: the launcher runs on when whoever started it no longer reads its output.
#![cfg(target_os = "linux")]

use std::path::PathBuf;
use std::process::{Command, Stdio};

/// Not a test by itself: the process the test below starts.
#[test]
fn child() {
    let Some(logs) = std::env::var_os("VELO_CLOSED_OUTPUT").map(PathBuf::from) else {
        return;
    };
    let mut pipe = [0; 2];
    // SAFETY: plain fd juggling; stdout and stderr become a pipe nobody reads
    unsafe {
        libc::pipe(pipe.as_mut_ptr());
        libc::dup2(pipe[1], 1);
        libc::dup2(pipe[1], 2);
        libc::close(pipe[0]);
    }
    velo_system::native_crash::install_handler(&logs, "test");
    velo_system::log::install(&logs, "test");
    velo_system::log::info("still here");
    velo_system::log::warn("a problem", None);
    velo_core::log::warn("core line");
    if std::env::var_os("VELO_ABORT").is_some() {
        std::process::abort();
    }
    let caught = std::thread::Builder::new().name("worker-7".into()).spawn(|| panic!("on purpose")).unwrap().join();
    velo_system::log::info(format!("after the panic: {}", caught.is_err()));
    std::process::exit(42);
}

fn run(name: &str, abort: bool) -> (std::process::ExitStatus, PathBuf) {
    let logs = std::env::temp_dir().join(format!("velo-closed-{}-{name}", std::process::id()));
    let _ = std::fs::remove_dir_all(&logs);
    let mut command = Command::new(std::env::current_exe().unwrap());
    command.args(["--exact", "child", "--nocapture", "--test-threads=1"]).env("VELO_CLOSED_OUTPUT", &logs);
    if abort {
        command.env("VELO_ABORT", "1");
    }
    (command.stdout(Stdio::null()).stderr(Stdio::null()).status().unwrap(), logs)
}

#[test]
fn a_closed_terminal_does_not_end_the_launcher() {
    let (status, logs) = run("log", false);
    let log = std::fs::read_to_string(logs.join("launcher.log")).unwrap();
    assert_eq!(status.code(), Some(42), "{status}\n{log}");
    for line in ["still here", "a problem", "core line", "Uncaught exception on thread worker-7:", "closed_output.rs:", "on purpose", "   0: ", "after the panic: true"] {
        assert!(log.contains(line), "{line} missing in\n{log}");
    }
}

#[test]
fn an_abort_leaves_a_backtrace() {
    let (_, logs) = run("abort", true);
    let report = std::fs::read_dir(&logs).unwrap().flatten().find(|f| f.file_name().to_string_lossy().starts_with("hs_err")).unwrap();
    let report = std::fs::read_to_string(report.path()).unwrap();
    let frames = report.split("# backtrace").nth(1).unwrap_or("").lines().filter(|l| l.contains("[0x")).count();
    assert!(frames > 5, "{report}");
}
