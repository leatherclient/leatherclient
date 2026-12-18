//! Stand-ins for the few Tauri types the backend used, so the command functions keep their
//! original signatures while no UI framework is linked.
use serde::Serialize;
use std::ops::Deref;
use std::path::PathBuf;
use std::sync::Arc;

/// Replaces `tauri::State`: a borrowed handle to the shared app state.
pub struct State<'a, T>(pub &'a T);

impl<'a, T> State<'a, T> {
    pub fn inner(&self) -> &'a T {
        self.0
    }
}

impl<'a, T> Deref for State<'a, T> {
    type Target = T;
    fn deref(&self) -> &T {
        self.0
    }
}

impl<'a, T> Clone for State<'a, T> {
    fn clone(&self) -> Self {
        State(self.0)
    }
}

type Sink = dyn Fn(&str, serde_json::Value) + Send + Sync;

/// Replaces `tauri::AppHandle`: carries the event sink the UI listens on plus the resource dir.
#[derive(Clone)]
pub struct AppHandle {
    sink: Arc<Sink>,
    pub resource_dir: PathBuf,
}

impl AppHandle {
    pub fn new(
        resource_dir: PathBuf,
        sink: impl Fn(&str, serde_json::Value) + Send + Sync + 'static,
    ) -> Self {
        Self { sink: Arc::new(sink), resource_dir }
    }

    pub fn emit<S: Serialize>(&self, event: &str, payload: S) -> Result<(), String> {
        let value = serde_json::to_value(payload).map_err(|e| e.to_string())?;
        (self.sink)(event, value);
        Ok(())
    }
}
