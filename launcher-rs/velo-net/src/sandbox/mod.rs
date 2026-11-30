//! What the `sandbox/` mini game (Velo World) needs from the launcher: `velo_world::coop::Social`. The relay link
//! itself is velo-world's `TcpCoop`; the party members' skins are fetched here (`RemoteSkins`).

pub mod remote_skins;

pub use remote_skins::{RemoteSkin, RemoteSkins};

use crate::core::Core;
use crate::json;
use crate::social::LauncherSocial;
use serde_json::Value;
use std::sync::Arc;
use velo_world::coop::{relay_host, relay_port, CoopLink, PartyState, Social, TcpCoop};

pub struct WorldSocial {
    core: Arc<Core>,
    social: Arc<LauncherSocial>,
    skins: RemoteSkins,
}

impl WorldSocial {
    pub fn new(core: Arc<Core>, social: Arc<LauncherSocial>) -> WorldSocial {
        WorldSocial { core, social, skins: RemoteSkins::default() }
    }
}

impl Social for WorldSocial {
    fn party(&self) -> Option<PartyState> {
        let party = self.social.party()?;
        let members = party.get("members").and_then(Value::as_array)?.iter().filter_map(|m| json::str_of(m, "uuid")).collect();
        Some(PartyState { members, leader: json::str_of(&party, "leader")? })
    }

    fn session_token(&self) -> Option<String> {
        self.core.session_token()
    }

    fn my_uuid(&self) -> Option<String> {
        self.social.my_uuid()
    }

    /// `RemoteSkins.myName()`.
    fn my_name(&self) -> String {
        self.social.snapshot().and_then(|s| s.me).map(|m| m.username).filter(|n| !n.is_empty()).unwrap_or_else(|| "Player".into())
    }

    /// Never log the token.
    fn connect(&self, leader: bool, token: &str) -> Result<Box<dyn CoopLink>, String> {
        let relay = (
            self.core.props.arcade_relay.clone().unwrap_or_else(relay_host),
            self.core.props.arcade_relay_port.unwrap_or_else(relay_port),
        );
        let link = if leader { TcpCoop::host_at(token, relay) } else { TcpCoop::join_at(token, relay) };
        link.map(|l| Box::new(l) as Box<dyn CoopLink>).map_err(|e| e.to_string())
    }

    fn fetch_skin(&self, uuid: &str) -> Option<(Vec<u8>, bool)> {
        self.skins.fetch(uuid).map(|s| ((*s.png).clone(), s.slim))
    }
}
