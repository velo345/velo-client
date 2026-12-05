//! `doctor/Diagnosis`: what the Doctor found - problems in plain words, each with ways to fix it (the first is the
//! recommended one).

use std::path::{Path, PathBuf};

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub enum Severity {
    /// Stops the game from starting or crashed it.
    Crash,
    /// Breaks something, or may crash later.
    Problem,
    /// Worth knowing; nothing breaks. Not part of "Fix all".
    Tip,
}

impl Severity {
    pub fn name(self) -> &'static str {
        match self {
            Severity::Crash => "CRASH",
            Severity::Problem => "PROBLEM",
            Severity::Tip => "TIP",
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Issue {
    pub id: String,
    pub severity: Severity,
    pub title: String,
    pub detail: String,
    pub fixes: Vec<Fix>,
    /// Fixes already applied for this problem that didn't help - shown greyed out, never suggested again.
    pub tried: Vec<Fix>,
}

impl Issue {
    pub fn fixable(&self) -> bool {
        !self.fixes.is_empty() && self.severity != Severity::Tip
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Fix {
    pub label: String,
    pub detail: Option<String>,
    pub actions: Vec<Action>,
}

impl Fix {
    pub fn new(label: impl Into<String>, detail: Option<&str>, actions: Vec<Action>) -> Fix {
        Fix { label: label.into(), detail: detail.map(str::to_string), actions }
    }

    /// Same actions = same fix, whatever the label says.
    pub fn key(&self) -> String {
        let mut keys: Vec<String> = self.actions.iter().map(Action::key).collect();
        keys.sort();
        keys.join("+")
    }
}

/// One change to the profile. [`Action::target`] is what it touches - two actions on one target never both run.
#[derive(Clone, Debug, PartialEq)]
pub enum Action {
    Disable { file: PathBuf, name: String },
    Enable { file: PathBuf, name: String },
    /// Moves the file to the profile's backups folder.
    Remove { file: PathBuf, name: String },
    /// Installs the newest version for this Minecraft version that fits `requirement` (a Fabric version range);
    /// `provides_id` is the mod id it brings.
    Install { project: String, name: String, provides_id: String, requirement: Option<String> },
    /// Replaces the file with the newest version made for this Minecraft version (or the one `requirement` asks for) -
    /// or turns it off if there's none.
    Update { file: PathBuf, name: String, mod_id: Option<String>, or_else_disable: bool, requirement: Option<String> },
    SetGraphicsApi { value: String },
    /// `max_mb` 0 = automatic.
    SetMemory { max_mb: i32 },
    /// Caps render and simulation distance in options.txt (lower settings stay as they are).
    LowerRenderDistance { max: i32 },
    /// Sets one line of options.txt, adding it when the file doesn't have it yet.
    SetOption { option: String, value: String },
    /// Launches the profile with this Fabric Loader build from now on (`None` = Velo's tested one).
    SetLoader { version: Option<String> },
    /// Deletes the profile's `.fabric` folder.
    ClearFabricCache,
    /// Deletes the profile's `essential` folder.
    ClearEssentialCache,
    /// Deletes the profile's class-sharing archives (`velo-cds-*.jsa`); the next start writes a fresh one.
    ClearStartupCache,
    /// Launcher-wide: the G1 garbage collector instead of ZGC.
    UseG1,
    /// Turns shaders off in Iris (the shader pack stays installed).
    DisableShaders,
}

pub(crate) fn file_name(file: &Path) -> String {
    file.file_name().map(|f| f.to_string_lossy().into_owned()).unwrap_or_default()
}

impl Action {
    pub fn key(&self) -> String {
        let plain = |file: &Path| file_name(file).replace(".disabled", "");
        match self {
            Action::Disable { file, .. } => format!("disable:{}", plain(file)),
            Action::Enable { file, .. } => format!("enable:{}", plain(file)),
            Action::Remove { file, .. } => format!("remove:{}", file_name(file)),
            Action::Install { project, .. } => format!("install:{project}"),
            Action::Update { mod_id, requirement, .. } => {
                // a checked, exact version is its own fix: an earlier failed "update" doesn't hide it
                let id = mod_id.as_deref().unwrap_or("null");
                match requirement {
                    Some(r) if r.starts_with("id:") => format!("update:{id}:{r}"),
                    _ => format!("update:{id}"),
                }
            }
            Action::SetGraphicsApi { value } => format!("graphics:{value}"),
            Action::SetMemory { max_mb } => format!("memory:{max_mb}"),
            Action::LowerRenderDistance { max } => format!("render-distance:{max}"),
            Action::SetOption { option, value } => format!("option:{option}={value}"),
            Action::SetLoader { version } => format!("loader:{}", version.as_deref().unwrap_or("null")),
            Action::ClearFabricCache => "fabric-cache:clear".into(),
            Action::ClearEssentialCache => "essential-cache:clear".into(),
            Action::ClearStartupCache => "cds:clear".into(),
            Action::UseG1 => "gc:g1".into(),
            Action::DisableShaders => "shaders:off".into(),
        }
    }

    pub fn target(&self) -> String {
        let plain = |file: &Path| format!("file:{}", file_name(file).replace(".disabled", ""));
        match self {
            Action::Disable { file, .. } | Action::Enable { file, .. } | Action::Remove { file, .. } | Action::Update { file, .. } => plain(file),
            Action::Install { provides_id, .. } => format!("install:{provides_id}"),
            Action::SetGraphicsApi { .. } => "graphics".into(),
            Action::SetMemory { .. } => "memory".into(),
            Action::LowerRenderDistance { .. } => "render-distance".into(),
            Action::SetOption { option, .. } => format!("option:{option}"),
            Action::SetLoader { .. } => "loader".into(),
            Action::ClearFabricCache => "fabric-cache".into(),
            Action::ClearEssentialCache => "essential-cache".into(),
            Action::ClearStartupCache => "cds".into(),
            Action::UseG1 => "gc".into(),
            Action::DisableShaders => "shaders".into(),
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Diagnosis {
    pub issues: Vec<Issue>,
    /// Same cause = same signature, across runs.
    pub crash_signature: Option<String>,
    pub crash_summary: Option<String>,
    pub needs_report: bool,
}
