//! `launch/GameVersion`: the versions the launcher plays, oldest first (the last one is the default).

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct GameVersion {
    pub ordinal: usize,
    pub id: &'static str,
    pub fabric_loader: &'static str,
    pub fabric_api: &'static str,
    /// 1.8.9 / 1.9.4: Ornithe (with its Standard Libraries) instead of Fabric.
    pub ornithe: bool,
}

const fn v(ordinal: usize, id: &'static str, fabric_loader: &'static str, fabric_api: &'static str, ornithe: bool) -> GameVersion {
    GameVersion { ordinal, id, fabric_loader, fabric_api, ornithe }
}

pub const ALL: [GameVersion; 10] = [
    v(0, "1.8.9", "0.20.1", "0.23.1", true),
    v(1, "1.9.4", "0.20.1", "0.23.1", true),
    v(2, "1.21.1", "0.19.5", "0.116.17+1.21.1", false),
    v(3, "1.21.4", "0.19.5", "0.119.4+1.21.4", false),
    v(4, "1.21.10", "0.19.5", "0.138.4+1.21.10", false),
    v(5, "1.21.11", "0.19.5", "0.141.6+1.21.11", false),
    v(6, "26.1", "0.19.5", "0.145.1+26.1", false),
    v(7, "26.2", "0.19.5", "0.161.0+26.2", false),
    v(8, "26.3", "0.19.5", "0.165.2+26.3", false),
    v(9, "26.4", "0.20.1", "0.169.3+26.4", false),
];

pub const ORDINAL_1_21_11: usize = 5;

impl GameVersion {
    pub fn by_id(id: &str) -> anyhow::Result<GameVersion> {
        ALL.iter().find(|v| v.id == id).copied().ok_or_else(|| anyhow::anyhow!("Unsupported Minecraft version: {id}"))
    }

    pub fn meta_base(&self) -> &'static str {
        if self.ornithe {
            "https://meta.ornithemc.net"
        } else {
            "https://meta.fabricmc.net"
        }
    }

    /// Ornithe's v3 API names Fabric Loader "fabric-loader"; its v2 lists its old loader.
    pub fn loader_list_url(&self) -> String {
        if self.ornithe {
            format!("{}/v3/versions/fabric-loader/{}", self.meta_base(), self.id)
        } else {
            format!("{}/v2/versions/loader/{}", self.meta_base(), self.id)
        }
    }

    pub fn loader_profile_url(&self, loader: &str) -> String {
        format!("{}/{loader}/profile/json", self.loader_list_url())
    }

    pub fn modrinth_loader(&self) -> &'static str {
        if self.ornithe {
            "ornithe"
        } else {
            "fabric"
        }
    }
}
