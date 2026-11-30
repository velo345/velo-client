//! This crate's side of `velo_core::services::Services` (the data layer's needs) and of
//! `velo_system::server::Server` (the updater's and process code's).

use crate::core::Core;
use crate::social::{LauncherSocial, NewsApi, SkinHeads, StoreApi, StoreError, TesterApi};
use serde_json::Value;
use std::path::Path;
use std::sync::Arc;
use velo_system::server::{Server, ServerError, ServerResult};

pub struct NetServices {
    pub(crate) core: Arc<Core>,
    pub(crate) store: Arc<StoreApi>,
    pub(crate) heads: Arc<SkinHeads>,
}

impl velo_core::services::Services for NetServices {
    fn session_token(&self) -> Option<String> {
        self.core.session_token()
    }

    fn owns(&self, item_id: &str) -> bool {
        self.store.owns(item_id)
    }

    fn owned(&self) -> Vec<String> {
        self.store.owned().into_iter().collect()
    }

    fn balance(&self) -> i32 {
        self.store.balance()
    }

    fn wallet_loaded(&self) -> bool {
        self.store.wallet_loaded()
    }

    fn is_owner(&self) -> bool {
        self.store.is_owner()
    }

    fn buy(&self, item_id: &str) -> Result<(), String> {
        self.store.buy(item_id).map(|_| ()).map_err(|e| e.message)
    }

    fn release_instant_play(&self, instance_id: &str) {
        velo_system::instant_play::release(instance_id);
    }

    fn skin_uploaded(&self, uuid: &str, png: &[u8]) {
        self.heads.update(uuid, png);
    }
}

pub struct NetServer {
    pub(crate) core: Arc<Core>,
    pub(crate) store: Arc<StoreApi>,
    pub(crate) tester: Arc<TesterApi>,
    pub(crate) news: Arc<NewsApi>,
    pub(crate) social: Arc<LauncherSocial>,
}

fn error(status: i32, message: String) -> ServerError {
    ServerError::new(u16::try_from(status).unwrap_or(0), message)
}

fn from_store(e: StoreError) -> ServerError {
    error(e.status, e.message)
}

impl Server for NetServer {
    fn base_url(&self) -> Option<String> {
        self.core.base_url()
    }

    fn plus_status(&self) -> ServerResult<Value> {
        self.store.plus_status().map_err(from_store)
    }

    fn plus_token(&self) -> ServerResult<Value> {
        self.store.plus_token().map_err(from_store)
    }

    fn plus_addons(&self) -> ServerResult<Value> {
        self.store.plus_addons().map_err(from_store)
    }

    fn plus_addon_jar(&self, mc: &str) -> ServerResult<Vec<u8>> {
        self.store.plus_addon_jar(mc).map_err(from_store)
    }

    fn tester_builds(&self) -> ServerResult<Vec<Value>> {
        let builds = self.tester.builds().map_err(|e| error(e.status, e.message))?;
        Ok(builds.as_array().cloned().unwrap_or_default())
    }

    fn tester_download(&self, version: &str, name: &str, size: i64, target: &Path, progress: &dyn Fn(f64)) -> ServerResult<()> {
        self.tester.download(version, name, size, target, |p| progress(p)).map_err(|e| error(e.status, e.message))
    }

    fn send_report(&self, report: &Value) -> ServerResult<String> {
        self.news.send_report(report).map_err(|e| error(e.status, e.message))
    }

    fn game_ended(&self) {
        self.social.game_ended();
    }
}
