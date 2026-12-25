//! `party/PartyController` without its dialogs: what the party state asks the screen to do. The screen calls
//! `on_party_event` / `on_social_state` from its listeners (UI thread) and carries the actions out in order.

use super::mod_sync::PartyModSync;
use crate::core::Core;
use crate::json;
use crate::social::{LauncherSocial, PartyEvent};
use serde_json::Value;
use std::collections::HashSet;
use std::sync::Arc;
use velo_core::instance::Instance;
use velo_core::log;

#[derive(Clone, Debug)]
pub enum PartyAction {
    /// "Party invite" dialog (`from, fromName, leaderName, members, party`); answer with `party_respond`.
    ShowInvite(Value),
    /// "Use the leader's mods?" for `profile`; on yes run `PartyModSync::apply`, then refresh.
    AskToSync { profile: Instance, sync: Value, leader_name: String },
    /// The sync is over: run `restore` (already logged there).
    Restore { instance: Instance, reason: &'static str },
    /// "Launch together": 8 s countdown, then launch `profile` (reload it first) onto `server`.
    FollowLaunch { profile: Instance, leader_name: String, server: Option<String> },
    /// Refresh whatever shows the party (`setOnChange`).
    Changed,
}

pub struct PartyController {
    core: Arc<Core>,
    social: Arc<LauncherSocial>,
    sync: Arc<PartyModSync>,
    shown_invites: HashSet<String>,
    answered_syncs: HashSet<i64>,
    ever_loaded: bool,
}

fn leader_name(party: &Value) -> String {
    let leader = json::str_of(party, "leader");
    party
        .get("members")
        .and_then(Value::as_array)
        .and_then(|members| members.iter().find(|m| json::str_of(m, "uuid") == leader))
        .and_then(|m| json::str_of(m, "name"))
        .unwrap_or_else(|| "The leader".into())
}

impl PartyController {
    pub fn new(core: Arc<Core>, social: Arc<LauncherSocial>, sync: Arc<PartyModSync>) -> PartyController {
        PartyController { core, social, sync, shown_invites: HashSet::new(), answered_syncs: HashSet::new(), ever_loaded: false }
    }

    pub fn on_party_event(&mut self, event: &PartyEvent, current_profile: Option<&Instance>) -> Vec<PartyAction> {
        let mut actions = Vec::new();
        match event.kind.as_str() {
            "party_invite" => self.show_invite(&event.data, &mut actions),
            "party_launch" => self.follow_launch(&event.data, current_profile, &mut actions),
            _ => {}
        }
        self.check(current_profile, &mut actions);
        actions.push(PartyAction::Changed);
        actions
    }

    /// For a social event of kind `state`.
    pub fn on_social_state(&mut self, current_profile: Option<&Instance>) -> Vec<PartyAction> {
        let mut actions = Vec::new();
        self.check(current_profile, &mut actions);
        actions
    }

    /// At startup: profiles left synced from a party that's gone get their mods back once the state is known.
    pub fn restore_stale(&mut self, current_profile: Option<&Instance>) -> Vec<PartyAction> {
        if !self.ever_loaded {
            return Vec::new();
        }
        self.on_social_state(current_profile)
    }

    /// Reconciles the mod sync with the current party state.
    fn check(&mut self, current_profile: Option<&Instance>, actions: &mut Vec<PartyAction>) {
        if self.social.session_token().is_none() {
            return;
        }
        self.ever_loaded = true;
        let party = self.social.party();
        let sync = party.as_ref().and_then(|p| p.get("sync")).filter(|s| s.is_object()).cloned();
        let leader = self.social.is_party_leader();
        // Synced profiles whose sync is over: party gone, sharing stopped, or we lead now.
        for instance in self.sync.synced_instances() {
            if sync.is_none() || leader {
                let reason = if party.is_none() { "You left the party" } else { "The leader stopped sharing their mods" };
                actions.push(PartyAction::Restore { instance, reason });
            }
        }
        for invite in self.social.party_invites() {
            self.show_invite(&invite, actions);
        }
        if let (Some(sync), false, Some(party), Some(profile)) = (sync, leader, party, current_profile) {
            let set_at = json::long_of(&sync, "setAt").unwrap_or(0);
            if self.sync.applied_sync_time(profile) != set_at && self.answered_syncs.insert(set_at) {
                actions.push(PartyAction::AskToSync { profile: profile.clone(), sync, leader_name: leader_name(&party) });
            }
        }
    }

    fn show_invite(&mut self, invite: &Value, actions: &mut Vec<PartyAction>) {
        let key = |k: &str| json::str_of(invite, k).unwrap_or_default();
        if self.shown_invites.insert(format!("{}|{}", key("party"), key("from"))) {
            actions.push(PartyAction::ShowInvite(invite.clone()));
        }
    }

    fn follow_launch(&mut self, data: &Value, current_profile: Option<&Instance>, actions: &mut Vec<PartyAction>) {
        if !self.social.settings().party_follow_launches {
            return;
        }
        let Some(profile) = current_profile else { return };
        actions.push(PartyAction::FollowLaunch {
            profile: profile.clone(),
            leader_name: json::str_of(data, "leaderName").unwrap_or_else(|| "The leader".into()),
            server: json::str_of(data, "server").filter(|s| !s.trim().is_empty()),
        });
    }

    /// Puts a synced profile's own mods back in the background; `on_change` runs on the UI thread when it worked.
    pub fn restore(&self, instance: Instance, reason: &'static str, on_change: impl FnOnce() + Send + 'static) {
        let (sync, core) = (Arc::clone(&self.sync), Arc::clone(&self.core));
        std::thread::spawn(move || {
            let name = instance.name.clone().unwrap_or_default();
            match sync.restore(&instance, |_| {}) {
                Ok(()) => {
                    log::info(format!("Party sync ended ({reason}) - restored mods of {name}"));
                    core.run_later(on_change);
                }
                Err(e) => log::warn(format!("Couldn't restore party-synced mods of {name}: {e}")),
            }
        });
    }
}
