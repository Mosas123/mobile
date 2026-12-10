use crate::rt::now_ms;
use crate::store::Store;
use crate::MonoCore;
use serde::{Deserialize, Serialize};
use std::sync::{Arc, OnceLock};
use std::time::Duration;

const MAX_PINS: usize = 3;

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct PinnedItem {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: String,
    #[serde(default)]
    pub name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    #[uniffi(default = None)]
    pub cover: Option<String>,
    #[serde(default)]
    #[uniffi(default = "")]
    pub href: String,
    #[serde(default)]
    #[uniffi(default = 0)]
    pub pinned_at: i64,
}

pub fn href_for(kind: &str, id: &str) -> String {
    let path = match kind {
        "user-playlist" => "userplaylist",
        k => k,
    };
    format!("/{path}/{id}")
}

fn toggle(list: &[PinnedItem], item: PinnedItem, now: i64) -> Vec<PinnedItem> {
    let mut next: Vec<PinnedItem> = list.to_vec();
    if let Some(i) = next.iter().position(|p| p.id == item.id && p.kind == item.kind) {
        next.remove(i);
        return next;
    }
    while next.len() >= MAX_PINS {
        if let Some(i) = next.iter().enumerate().min_by_key(|(_, p)| p.pinned_at).map(|(i, _)| i) {
            next.remove(i);
        }
    }
    let latest = next.iter().map(|p| p.pinned_at).max().unwrap_or(0);
    let href = if item.href.is_empty() { href_for(&item.kind, &item.id) } else { item.href.clone() };
    next.push(PinnedItem { href, pinned_at: now.max(latest + 1), ..item });
    next.sort_by(|a, b| b.pinned_at.cmp(&a.pinned_at));
    next
}

#[derive(uniffi::Object)]
pub struct Pins {
    store: Arc<Store<Vec<PinnedItem>>>,
}

#[uniffi::export]
impl Pins {
    pub fn list(&self) -> Vec<PinnedItem> {
        let mut v = (*self.store.get()).clone();
        v.sort_by(|a, b| b.pinned_at.cmp(&a.pinned_at));
        v
    }

    pub fn is_pinned(&self, kind: String, id: String) -> bool {
        self.store.get().iter().any(|p| p.id == id && p.kind == kind)
    }

    pub fn toggle(&self, item: PinnedItem) -> bool {
        let (kind, id) = (item.kind.clone(), item.id.clone());
        self.store.update(|s| Some(toggle(s, item, now_ms())));
        self.is_pinned(kind, id)
    }
}

#[uniffi::export]
impl MonoCore {
    pub fn pins(&self) -> Arc<Pins> {
        static STORE: OnceLock<Arc<Store<Vec<PinnedItem>>>> = OnceLock::new();
        let store = STORE.get_or_init(|| Arc::new(Store::load(self.ctx.file("pins.json"), Duration::ZERO))).clone();
        Arc::new(Pins { store })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn item(id: &str) -> PinnedItem {
        PinnedItem { id: id.into(), kind: "album".into(), name: id.into(), ..Default::default() }
    }

    #[test]
    fn keeps_three_newest_and_toggles() {
        let mut v = vec![];
        for (i, id) in ["a", "b", "c", "d"].iter().enumerate() {
            v = toggle(&v, item(id), 10 + i as i64);
        }
        assert_eq!(v.iter().map(|p| p.id.as_str()).collect::<Vec<_>>(), vec!["d", "c", "b"]);
        assert_eq!(v[0].href, "/album/d");
        v = toggle(&v, item("c"), 20);
        assert_eq!(v.len(), 2);
        assert_eq!(href_for("user-playlist", "x"), "/userplaylist/x");
    }

    #[test]
    fn serializes_type_field() {
        let s = serde_json::to_string(&toggle(&[], item("a"), 5)).unwrap();
        assert!(s.contains("\"type\":\"album\"") && s.contains("\"pinnedAt\":5"));
    }
}
