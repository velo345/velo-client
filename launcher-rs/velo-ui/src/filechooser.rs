//! javafx.stage.FileChooser / DirectoryChooser: the system's own dialog, opened off the UI thread; the callback runs
//! on the UI thread (`None` / empty = cancelled).

use std::path::PathBuf;

use crate::ui::Ui;

#[derive(Clone, Default, Debug)]
pub struct FileChooser {
    pub title: String,
    pub initial_directory: Option<PathBuf>,
    pub initial_file_name: Option<String>,
    /// `ExtensionFilter(description, "*.png", ...)`: patterns as in Java or bare extensions.
    pub filters: Vec<(String, Vec<String>)>,
}

impl FileChooser {
    pub fn new(title: &str) -> FileChooser {
        FileChooser { title: title.to_string(), ..FileChooser::default() }
    }
    pub fn initial_directory(mut self, dir: impl Into<PathBuf>) -> FileChooser {
        self.initial_directory = Some(dir.into());
        self
    }
    pub fn initial_file_name(mut self, name: &str) -> FileChooser {
        self.initial_file_name = Some(name.to_string());
        self
    }
    pub fn filter(mut self, description: &str, patterns: &[&str]) -> FileChooser {
        self.filters.push((description.to_string(), patterns.iter().map(|p| p.to_string()).collect()));
        self
    }

    fn dialog(&self) -> rfd::FileDialog {
        let mut d = rfd::FileDialog::new().set_title(&self.title);
        if let Some(dir) = self.initial_directory.as_ref().filter(|d| d.is_dir()) {
            d = d.set_directory(dir);
        }
        if let Some(name) = &self.initial_file_name {
            d = d.set_file_name(name);
        }
        for (description, patterns) in &self.filters {
            let extensions: Vec<&str> = patterns.iter().map(|p| p.trim_start_matches("*.")).collect();
            d = d.add_filter(description, &extensions);
        }
        d
    }
}

enum Mode {
    Open,
    OpenMany,
    Save,
    Directory,
}

impl Ui {
    fn choose(&mut self, chooser: FileChooser, mode: Mode, then: impl FnOnce(&mut Ui, Vec<PathBuf>) + 'static) {
        // the callback stays on this thread; only the paths travel back
        let key = self.pending_choosers.len() as u64 + self.chooser_serial;
        self.chooser_serial += 1;
        self.pending_choosers.insert(key, Box::new(then));
        let handle = self.handle();
        let finish = move |paths: Vec<PathBuf>| {
            handle.run_later(move |ui| {
                if let Some(f) = ui.pending_choosers.remove(&key) {
                    f(ui, paths);
                }
            });
        };
        // tests never open a dialog
        if std::env::var_os("VELO_UI_HEADLESS").is_some() {
            finish(Vec::new());
            return;
        }
        std::thread::spawn(move || {
            let d = chooser.dialog();
            let paths = match mode {
                Mode::Open => d.pick_file().into_iter().collect(),
                Mode::OpenMany => d.pick_files().unwrap_or_default(),
                Mode::Save => d.save_file().into_iter().collect(),
                Mode::Directory => d.pick_folder().into_iter().collect(),
            };
            finish(paths);
        });
    }

    /// `showOpenDialog`
    pub fn show_open_dialog(&mut self, chooser: FileChooser, then: impl FnOnce(&mut Ui, Option<PathBuf>) + 'static) {
        self.choose(chooser, Mode::Open, move |ui, p| then(ui, p.into_iter().next()));
    }
    /// `showOpenMultipleDialog`
    pub fn show_open_multiple_dialog(&mut self, chooser: FileChooser, then: impl FnOnce(&mut Ui, Vec<PathBuf>) + 'static) {
        self.choose(chooser, Mode::OpenMany, then);
    }
    /// `showSaveDialog`
    pub fn show_save_dialog(&mut self, chooser: FileChooser, then: impl FnOnce(&mut Ui, Option<PathBuf>) + 'static) {
        self.choose(chooser, Mode::Save, move |ui, p| then(ui, p.into_iter().next()));
    }
    /// `DirectoryChooser.showDialog`
    pub fn show_directory_dialog(&mut self, chooser: FileChooser, then: impl FnOnce(&mut Ui, Option<PathBuf>) + 'static) {
        self.choose(chooser, Mode::Directory, move |ui, p| then(ui, p.into_iter().next()));
    }
}
