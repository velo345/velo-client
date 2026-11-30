//! `social/`: friends and parties, the store, news, the tester programme and player skins.

mod demo;
pub mod launcher_social;
pub mod news;
pub mod og_badge;
pub mod skin_heads;
pub mod store;
pub mod tester;

pub use launcher_social::{Event, Friend, FriendRequest, LauncherSocial, Me, Message, PartyEvent, PlayerRef, State};
pub use news::{NewsApi, NewsError};
pub use skin_heads::{Skin, SkinHeads};
pub use store::{StoreApi, StoreError};
pub use tester::{TesterApi, TesterError};
