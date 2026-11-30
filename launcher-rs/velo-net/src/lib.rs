//! The launcher's networking, mirroring the Java classes one to one: `auth/`, `social/`, `party/`, `net/`,
//! `Connectivity`, `media/ClipSharing` and the other places that talk to Velo's server.
//!
//! Screen code makes one [`Net`] with its [`Hooks`]. Calls block unless said otherwise: run them with
//! [`Net::run`], which hands the result back to the UI thread. Listeners that Java calls on the FX thread go through
//! `Hooks::run_later`; store and connectivity listeners run on the calling thread, as in Java.

pub mod auth;
pub mod connectivity;
pub mod core;
pub mod cosmetics;
pub mod doctor_rules;
pub mod http;
pub mod icons;
pub mod json;
pub mod media;
pub mod net;
pub mod party;
pub mod promise;
pub mod sandbox;
pub mod schematic;
pub mod social;

use std::sync::Arc;
use velo_core::env::EnvRef;

pub use crate::core::{Core, Hooks, Props, TourWing, DEFAULT_SERVER_URL};
pub use connectivity::Connectivity;

pub struct Net {
    pub core: Arc<Core>,
    pub connectivity: Arc<Connectivity>,
    pub accounts: Arc<auth::AuthSession>,
    pub skin: Arc<auth::SkinFetcher>,
    pub heads: Arc<social::SkinHeads>,
    pub store: Arc<social::StoreApi>,
    pub social: Arc<social::LauncherSocial>,
    pub news: Arc<social::NewsApi>,
    pub tester: Arc<social::TesterApi>,
    pub mod_sync: Arc<party::PartyModSync>,
    pub mod_fix: Arc<party::ModFixRelaunch>,
    pub world_relaunch: Arc<party::WorldRelaunch>,
    pub clips: Arc<media::ClipSharing>,
    pub cosmetics: Arc<cosmetics::Cosmetics>,
    pub doctor_rules: Arc<doctor_rules::LearnedRules>,
    pub phantom: Arc<schematic::PhantomMarketClient>,
    pub icons: Arc<icons::RemoteIcons>,
}

impl Net {
    pub fn new(env: EnvRef, props: Props, hooks: Arc<dyn Hooks>) -> Net {
        Net::with_lookup(env, props, hooks, Arc::new(party::ModrinthHttp::default()))
    }

    pub fn with_lookup(env: EnvRef, props: Props, hooks: Arc<dyn Hooks>, lookup: Arc<dyn party::ModLookup>) -> Net {
        let core = Core::new(env, props, hooks);
        let connectivity = Connectivity::new();
        let heads = social::SkinHeads::new(core.clone());
        let store = social::StoreApi::new(core.clone());
        let mod_sync = Arc::new(party::PartyModSync::new(core.clone(), lookup.clone()));
        Net {
            accounts: Arc::new(auth::AuthSession::new(core.clone())),
            skin: Arc::new(auth::SkinFetcher::new(core.clone(), heads.clone())),
            social: social::LauncherSocial::new(core.clone(), store.clone(), connectivity.clone()),
            news: Arc::new(social::NewsApi::new(core.clone())),
            tester: Arc::new(social::TesterApi::new(core.clone())),
            mod_fix: party::ModFixRelaunch::new(core.clone(), mod_sync.clone(), lookup.clone()),
            world_relaunch: party::WorldRelaunch::new(core.clone(), mod_sync.clone(), lookup),
            clips: Arc::new(media::ClipSharing::new(core.clone())),
            cosmetics: Arc::new(cosmetics::Cosmetics::new(core.clone())),
            doctor_rules: doctor_rules::LearnedRules::new(core.clone()),
            phantom: Arc::default(),
            icons: Arc::default(),
            mod_sync,
            store,
            heads,
            connectivity,
            core,
        }
    }

    /// gate/net only: pretend a server session.
    #[cfg(feature = "gate-ca")]
    pub fn gate_set_token(&self, token: &str) {
        self.core.set_session_token(Some(token.to_string()));
    }

    /// The party behaviour for one screen (UI thread owned).
    pub fn party_controller(&self) -> party::PartyController {
        party::PartyController::new(self.core.clone(), self.social.clone(), self.mod_sync.clone())
    }

    /// Runs `work` on its own thread and hands the result to `done` on the UI thread (Java's
    /// `supplyAsync(..).thenAccept(r -> Platform.runLater(..))`).
    pub fn run<T: Send + 'static>(&self, work: impl FnOnce() -> T + Send + 'static, done: impl FnOnce(T) + Send + 'static) {
        let core = self.core.clone();
        std::thread::spawn(move || {
            let result = work();
            core.run_later(move || done(result));
        });
    }
}
