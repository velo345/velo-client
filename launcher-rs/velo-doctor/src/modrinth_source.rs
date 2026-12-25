//! What the Doctor asks Modrinth for (`modrinth/ModrinthClient`) and `launch/Downloader.ensure`, as one trait so the
//! checks can run against a folder of fixtures.

use anyhow::Result;
use std::path::Path;
use velo_core::env::Env;
use velo_core::modrinth::{self, Project, ProjectVersion, SearchHit};

pub trait Modrinth: Send + Sync {
    /// `getProject`: `None` when unknown or unreachable.
    fn project(&self, id: &str) -> Option<Project>;
    fn search(&self, query: &str, kind: &str, game_version: &str, sort: &str, offset: usize, limit: usize) -> Result<Vec<SearchHit>>;
    fn versions(&self, project: &str, game_version: &str, kind: &str) -> Result<Vec<ProjectVersion>>;
    fn version(&self, id: &str) -> Option<ProjectVersion>;
    fn version_by_sha1(&self, sha1: &str) -> Option<ProjectVersion>;
    fn download(&self, env: &Env, url: &str, dest: &Path, sha1: Option<&str>, size: i64) -> Result<()>;
}

/// The real thing.
pub struct Live;

impl Modrinth for Live {
    fn project(&self, id: &str) -> Option<Project> {
        modrinth::project(id)
    }

    fn search(&self, query: &str, kind: &str, game_version: &str, sort: &str, offset: usize, limit: usize) -> Result<Vec<SearchHit>> {
        Ok(modrinth::search(query, kind, Some(game_version), sort, offset, limit)?.hits)
    }

    fn versions(&self, project: &str, game_version: &str, kind: &str) -> Result<Vec<ProjectVersion>> {
        modrinth::versions(project, Some(game_version), kind, modrinth::loader_for(game_version))
    }

    fn version(&self, id: &str) -> Option<ProjectVersion> {
        modrinth::version(id)
    }

    fn version_by_sha1(&self, sha1: &str) -> Option<ProjectVersion> {
        modrinth::version_by_sha1(sha1)
    }

    fn download(&self, env: &Env, url: &str, dest: &Path, sha1: Option<&str>, size: i64) -> Result<()> {
        velo_core::download::ensure(env, url, dest, sha1, size, &|_| {})
    }
}
