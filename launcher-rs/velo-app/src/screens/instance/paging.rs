//! A Modrinth search shown a page at a time, with "Load more" under it. Loading more adds below what is there,
//! so the list stays where it was scrolled to; an answer for an older query is dropped.

use crate::widgets;
use std::cell::RefCell;
use std::collections::HashSet;
use std::rc::Rc;
use velo_core::modrinth::{self, SearchHit};
use velo_ui::prelude::*;

/// Where a search stands: the query's generation, the offset of the next page and what is already listed.
#[derive(Default)]
pub struct Pages {
    generation: u64,
    offset: usize,
    seen: HashSet<String>,
}

/// What a page was asked for.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub struct Request {
    generation: u64,
    pub offset: usize,
}

impl Pages {
    /// A new query: from the top, and earlier answers no longer count.
    pub fn restart(&mut self) {
        self.generation += 1;
        self.offset = 0;
        self.seen.clear();
    }

    pub fn request(&self) -> Request {
        Request { generation: self.generation, offset: self.offset }
    }

    /// Whether an answer to `request` still counts.
    pub fn current(&self, request: Request) -> bool {
        request == self.request()
    }

    /// The hits of an answer that aren't listed yet (Modrinth's order shifts between two pages) and whether more
    /// pages follow. `None` for an answer that came too late.
    pub fn take(&mut self, request: Request, mut hits: Vec<SearchHit>, total: i64) -> Option<(Vec<SearchHit>, bool)> {
        if !self.current(request) {
            return None;
        }
        self.offset += hits.len();
        let more = !hits.is_empty() && (self.offset as i64) < total;
        hits.retain(|h| self.seen.insert(h.project_id.clone()));
        Some((hits, more))
    }
}

/// One list of hits and how it looks.
pub struct List {
    /// The box the list, its messages and the button go into.
    pub results: NodeId,
    pub kind: &'static str,
    pub version: Option<String>,
    pub size: usize,
    /// No network in this run: the search counts as unreachable.
    pub offline: bool,
    pub loading: Box<dyn Fn(&mut Ui) -> NodeId>,
    pub message: Box<dyn Fn(&mut Ui, &str) -> NodeId>,
    /// The node the hits are added to.
    pub container: Box<dyn Fn(&mut Ui) -> NodeId>,
    /// Adds hit number `n` (counted over all pages) to the container.
    pub put: Box<dyn Fn(&mut Ui, NodeId, &SearchHit, usize)>,
    pub pages: RefCell<Pages>,
}

/// Where the hits of the current query go.
#[derive(Clone, Copy)]
struct Shown {
    container: NodeId,
    button: NodeId,
    count: usize,
}

/// A new search: the first page replaces what is there.
pub fn search(ui: &mut Ui, list: &Rc<List>, query: String) {
    list.pages.borrow_mut().restart();
    let loading = (list.loading)(ui);
    ui.rebuild(list.results, &[loading]);
    fetch(ui, list.clone(), query, None);
}

fn fetch(ui: &mut Ui, list: Rc<List>, query: String, shown: Option<Shown>) {
    let request = list.pages.borrow().request();
    let (kind, version, size, offline) = (list.kind, list.version.clone(), list.size, list.offline);
    let text = query.clone();
    widgets::background(
        ui,
        move || {
            if offline {
                return None;
            }
            let sort = if text.trim().is_empty() { "downloads" } else { "relevance" };
            modrinth::search(&text, kind, version.as_deref(), sort, request.offset, size).ok().map(|r| (r.hits, r.total))
        },
        move |ui, answer| {
            if !ui.exists(list.results) || !list.pages.borrow().current(request) {
                return;
            }
            let Some((hits, total)) = answer else {
                match shown {
                    // the next page didn't come: the button stays for another try
                    Some(s) => ui.set_disable(s.button, false),
                    None => {
                        let m = (list.message)(ui, "Modrinth can't be reached right now.");
                        ui.rebuild(list.results, &[m]);
                    }
                }
                return;
            };
            let Some((hits, more)) = list.pages.borrow_mut().take(request, hits, total) else { return };
            let mut shown = match shown {
                Some(s) => s,
                None if hits.is_empty() => {
                    let m = (list.message)(ui, "Nothing found.");
                    ui.rebuild(list.results, &[m]);
                    return;
                }
                None => {
                    let container = (list.container)(ui);
                    let button = widgets::button(ui, "Load more", &["glass-button"]);
                    ui.set_max_width(button, f64::MAX);
                    ui.rebuild(list.results, &[container, button]);
                    let (l, q) = (list.clone(), query.clone());
                    // the click reads the count from the list itself
                    ui.on_action(button, move |ui, _| {
                        ui.set_disable(button, true);
                        let count = ui.content_children(container).len();
                        fetch(ui, l.clone(), q.clone(), Some(Shown { container, button, count }));
                    });
                    Shown { container, button, count: 0 }
                }
            };
            for hit in &hits {
                (list.put)(ui, shown.container, hit, shown.count);
                shown.count += 1;
            }
            ui.set_shown(shown.button, more);
            ui.set_disable(shown.button, false);
        },
    );
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hits(ids: &[&str]) -> Vec<SearchHit> {
        ids.iter().map(|id| SearchHit { project_id: id.to_string(), ..Default::default() }).collect()
    }

    fn ids(hits: &[SearchHit]) -> Vec<&str> {
        hits.iter().map(|h| h.project_id.as_str()).collect()
    }

    #[test]
    fn pages_follow_on_without_repeats_and_end() {
        let mut pages = Pages::default();
        pages.restart();
        let first = pages.request();
        let (shown, more) = pages.take(first, hits(&["a", "b"]), 4).unwrap();
        assert_eq!((ids(&shown), more), (vec!["a", "b"], true));
        let second = pages.request();
        assert_eq!(second.offset, 2);
        // "b" moved down a place between the two requests
        let (shown, more) = pages.take(second, hits(&["b", "c"]), 4).unwrap();
        assert_eq!((ids(&shown), more), (vec!["c"], false));
    }

    #[test]
    fn an_empty_page_ends_the_list() {
        let mut pages = Pages::default();
        pages.restart();
        let r = pages.request();
        assert!(!pages.take(r, Vec::new(), 100).unwrap().1);
    }

    #[test]
    fn answers_for_an_older_query_or_a_page_already_in_are_dropped() {
        let mut pages = Pages::default();
        pages.restart();
        let old = pages.request();
        pages.restart();
        assert!(pages.take(old, hits(&["a"]), 9).is_none());
        let now = pages.request();
        assert!(pages.take(now, hits(&["a"]), 9).is_some());
        assert!(pages.take(now, hits(&["z"]), 9).is_none());
    }
}
