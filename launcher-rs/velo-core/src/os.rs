//! What Java reads from `os.name` / `os.arch`, as a value the platform-specific decisions take as a parameter, so a
//! test on Linux can ask them what Windows or macOS would do (`-Dos.name=` does that for the Java classes).

/// This build's CPU, as Java's `os.arch` reports it for the same machine.
pub fn cpu_is_arm() -> bool {
    cfg!(any(target_arch = "aarch64", target_arch = "arm"))
}

pub fn cpu_is_64_bit() -> bool {
    cfg!(target_pointer_width = "64")
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Os {
    Windows,
    Mac { arm: bool },
    Linux { arm: bool },
}

impl Os {
    pub fn current() -> Os {
        let arm = cpu_is_arm();
        if cfg!(windows) {
            Os::Windows
        } else if cfg!(target_os = "macos") {
            Os::Mac { arm }
        } else {
            Os::Linux { arm }
        }
    }

    pub fn is_windows(self) -> bool {
        self == Os::Windows
    }

    pub fn is_mac(self) -> bool {
        matches!(self, Os::Mac { .. })
    }

    pub fn is_linux(self) -> bool {
        matches!(self, Os::Linux { .. })
    }

    /// `OsRules.currentOsName`: the names Mojang's version JSON uses.
    pub fn rules_name(self) -> &'static str {
        match self {
            Os::Windows => "windows",
            Os::Mac { .. } => "osx",
            Os::Linux { .. } => "linux",
        }
    }

    /// The separator of a Java class path.
    pub fn path_separator(self) -> &'static str {
        if self.is_windows() {
            ";"
        } else {
            ":"
        }
    }

    /// The home folder variable: Java's `user.home` is the profile folder on Windows.
    pub fn home_variable(self) -> &'static str {
        if self.is_windows() {
            "USERPROFILE"
        } else {
            "HOME"
        }
    }

    /// The program that opens a folder or a web address with the system's own application.
    pub fn opener(self) -> &'static str {
        match self {
            Os::Windows => "explorer",
            Os::Mac { .. } => "open",
            Os::Linux { .. } => "xdg-open",
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn each_system_answers_for_itself() {
        let (win, mac, linux) = (Os::Windows, Os::Mac { arm: true }, Os::Linux { arm: false });
        assert_eq!([win.rules_name(), mac.rules_name(), linux.rules_name()], ["windows", "osx", "linux"]);
        assert_eq!([win.path_separator(), mac.path_separator(), linux.path_separator()], [";", ":", ":"]);
        assert_eq!([win.home_variable(), mac.home_variable()], ["USERPROFILE", "HOME"]);
        assert_eq!([win.opener(), mac.opener(), linux.opener()], ["explorer", "open", "xdg-open"]);
    }
}
