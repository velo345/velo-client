//! The part of `CompletableFuture` the callers use: one value, waited for or handed to the UI thread.

use crate::core::Core;
use std::sync::{Arc, Condvar, Mutex};

type Callback<T> = Box<dyn FnOnce(T) + Send>;

struct State<T> {
    value: Option<T>,
    waiting: Vec<Callback<T>>,
}

pub struct Promise<T>(Arc<(Mutex<State<T>>, Condvar)>);

impl<T> Clone for Promise<T> {
    fn clone(&self) -> Self {
        Promise(Arc::clone(&self.0))
    }
}

impl<T: Clone + Send + 'static> Promise<T> {
    pub fn pending() -> Promise<T> {
        Promise(Arc::new((Mutex::new(State { value: None, waiting: Vec::new() }), Condvar::new())))
    }

    pub fn completed(value: T) -> Promise<T> {
        let promise = Promise::pending();
        promise.complete(value);
        promise
    }

    pub fn complete(&self, value: T) {
        let waiting = {
            let mut state = self.0 .0.lock().unwrap_or_else(|e| e.into_inner());
            if state.value.is_some() {
                return;
            }
            state.value = Some(value.clone());
            std::mem::take(&mut state.waiting)
        };
        self.0 .1.notify_all();
        for callback in waiting {
            callback(value.clone());
        }
    }

    /// Blocks until the value is there.
    pub fn wait(&self) -> T {
        let mut state = self.0 .0.lock().unwrap_or_else(|e| e.into_inner());
        loop {
            if let Some(value) = &state.value {
                return value.clone();
            }
            state = self.0 .1.wait(state).unwrap_or_else(|e| e.into_inner());
        }
    }

    /// Runs `callback` on the UI thread once the value is there.
    pub fn then_ui(&self, core: &Arc<Core>, callback: impl FnOnce(T) + Send + 'static) {
        let core = Arc::clone(core);
        let run: Callback<T> = Box::new(move |value| core.run_later(move || callback(value)));
        let mut state = self.0 .0.lock().unwrap_or_else(|e| e.into_inner());
        match state.value.clone() {
            Some(value) => {
                drop(state);
                run(value);
            }
            None => state.waiting.push(run),
        }
    }
}
