//! java.util.HashMap's iteration order (bins, resize splits and treeified bins), so that the saved `edits` arrays and
//! party messages list things in the order the Java launcher writes them.

pub trait JKey: Clone + Eq + Ord {
    fn hash_code(&self) -> i32;
}

impl JKey for i64 {
    fn hash_code(&self) -> i32 {
        (*self ^ ((*self as u64) >> 32) as i64) as i32
    }
}

impl JKey for i32 {
    fn hash_code(&self) -> i32 {
        *self
    }
}

impl JKey for String {
    fn hash_code(&self) -> i32 {
        self.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(c as i32))
    }
}

const NIL: usize = usize::MAX;

#[derive(Clone)]
struct Node<K, V> {
    hash: i32,
    entry: Option<(K, V)>,
    next: usize,
    prev: usize,
    parent: usize,
    left: usize,
    right: usize,
    red: bool,
}

#[derive(Clone)]
pub struct JMap<K: JKey, V> {
    nodes: Vec<Node<K, V>>,
    free: Vec<usize>,
    table: Vec<usize>,
    tree: Vec<bool>,
    size: usize,
}

impl<K: JKey, V> Default for JMap<K, V> {
    fn default() -> Self {
        JMap { nodes: Vec::new(), free: Vec::new(), table: Vec::new(), tree: Vec::new(), size: 0 }
    }
}

fn spread(h: i32) -> i32 {
    h ^ ((h as u32) >> 16) as i32
}

impl<K: JKey, V> JMap<K, V> {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn len(&self) -> usize {
        self.size
    }

    pub fn is_empty(&self) -> bool {
        self.size == 0
    }

    pub fn clear(&mut self) {
        self.nodes.clear();
        self.free.clear();
        self.table.iter_mut().for_each(|b| *b = NIL);
        self.tree.iter_mut().for_each(|b| *b = false);
        self.size = 0;
    }

    fn index(&self, hash: i32) -> usize {
        (self.table.len() - 1) & hash as u32 as usize
    }

    fn key(&self, n: usize) -> &K {
        &self.nodes[n].entry.as_ref().expect("live node").0
    }

    fn find(&self, key: &K) -> usize {
        if self.table.is_empty() {
            return NIL;
        }
        let hash = spread(key.hash_code());
        let mut n = self.table[self.index(hash)];
        while n != NIL {
            if self.nodes[n].hash == hash && self.key(n) == key {
                return n;
            }
            n = self.nodes[n].next;
        }
        NIL
    }

    pub fn get(&self, key: &K) -> Option<&V> {
        match self.find(key) {
            NIL => None,
            n => self.nodes[n].entry.as_ref().map(|e| &e.1),
        }
    }

    pub fn get_mut(&mut self, key: &K) -> Option<&mut V> {
        match self.find(key) {
            NIL => None,
            n => self.nodes[n].entry.as_mut().map(|e| &mut e.1),
        }
    }

    pub fn contains_key(&self, key: &K) -> bool {
        self.find(key) != NIL
    }

    fn alloc(&mut self, hash: i32, key: K, value: V) -> usize {
        let node = Node { hash, entry: Some((key, value)), next: NIL, prev: NIL, parent: NIL, left: NIL, right: NIL, red: false };
        match self.free.pop() {
            Some(i) => {
                self.nodes[i] = node;
                i
            }
            None => {
                self.nodes.push(node);
                self.nodes.len() - 1
            }
        }
    }

    /// `put`: an existing key keeps its place.
    pub fn insert(&mut self, key: K, value: V) -> Option<V> {
        if self.table.is_empty() {
            self.resize();
        }
        let existing = self.find(&key);
        if existing != NIL {
            let slot = &mut self.nodes[existing].entry.as_mut().expect("live node").1;
            return Some(std::mem::replace(slot, value));
        }
        let hash = spread(key.hash_code());
        let i = self.index(hash);
        if self.table[i] == NIL {
            let n = self.alloc(hash, key, value);
            self.table[i] = n;
            self.tree[i] = false;
        } else if self.tree[i] {
            self.put_tree(i, hash, key, value);
        } else {
            let mut p = self.table[i];
            let mut count = 0;
            while self.nodes[p].next != NIL {
                p = self.nodes[p].next;
                count += 1;
            }
            let n = self.alloc(hash, key, value);
            self.nodes[p].next = n;
            self.nodes[n].prev = p;
            if count >= 7 {
                if self.table.len() < 64 {
                    self.resize();
                } else {
                    self.tree[i] = true;
                    self.treeify(self.table[i]);
                }
            }
        }
        self.size += 1;
        if self.size > self.table.len() * 3 / 4 {
            self.resize();
        }
        None
    }

    /// `computeIfAbsent`: unlike `put`, a new key goes to the front of its bin.
    pub fn compute_if_absent(&mut self, key: K, make: impl FnOnce() -> V) -> &mut V {
        let found = self.find(&key);
        if found != NIL {
            return &mut self.nodes[found].entry.as_mut().expect("live node").1;
        }
        if self.table.is_empty() || self.size > self.table.len() * 3 / 4 {
            self.resize();
        }
        let hash = spread(key.hash_code());
        let i = self.index(hash);
        if self.tree[i] && self.table[i] != NIL {
            self.put_tree(i, hash, key.clone(), make());
        } else {
            let head = self.table[i];
            let n = self.alloc(hash, key.clone(), make());
            self.nodes[n].next = head;
            if head != NIL {
                self.nodes[head].prev = n;
            }
            self.table[i] = n;
        }
        self.size += 1;
        let at = self.find(&key);
        &mut self.nodes[at].entry.as_mut().expect("live node").1
    }

    /// Only small maps ever remove; a treeified bin falls back to a plain chain first.
    pub fn remove(&mut self, key: &K) -> Option<V> {
        let n = self.find(key);
        if n == NIL {
            return None;
        }
        let i = self.index(self.nodes[n].hash);
        self.tree[i] = false;
        let (prev, next) = (self.nodes[n].prev, self.nodes[n].next);
        if self.table[i] == n {
            self.table[i] = next;
        } else if prev != NIL {
            self.nodes[prev].next = next;
        }
        if next != NIL {
            self.nodes[next].prev = prev;
        }
        self.free.push(n);
        self.size -= 1;
        self.nodes[n].entry.take().map(|e| e.1)
    }

    pub fn retain(&mut self, mut keep: impl FnMut(&K, &mut V) -> bool) {
        let keys: Vec<K> = self.keys().cloned().collect();
        for k in keys {
            let drop = match self.find(&k) {
                NIL => false,
                n => {
                    let e = self.nodes[n].entry.as_mut().expect("live node");
                    !keep(&e.0, &mut e.1)
                }
            };
            if drop {
                self.remove(&k);
            }
        }
    }

    pub fn iter(&self) -> Iter<'_, K, V> {
        Iter { map: self, bin: 0, node: NIL }
    }

    pub fn keys(&self) -> impl Iterator<Item = &K> {
        self.iter().map(|e| e.0)
    }

    pub fn values(&self) -> impl Iterator<Item = &V> {
        self.iter().map(|e| e.1)
    }

    pub fn values_mut(&mut self) -> impl Iterator<Item = &mut V> {
        self.nodes.iter_mut().filter_map(|n| n.entry.as_mut().map(|e| &mut e.1))
    }

    fn resize(&mut self) {
        let old = std::mem::take(&mut self.table);
        let old_tree = std::mem::take(&mut self.tree);
        let cap = if old.is_empty() { 16 } else { old.len() * 2 };
        self.table = vec![NIL; cap];
        self.tree = vec![false; cap];
        let bit = old.len();
        for (j, &head) in old.iter().enumerate() {
            if head == NIL {
                continue;
            }
            if self.nodes[head].next == NIL {
                let i = self.index(self.nodes[head].hash);
                self.table[i] = head;
                self.tree[i] = old_tree[j];
                continue;
            }
            let (mut lo, mut lo_tail, mut lc) = (NIL, NIL, 0);
            let (mut hi, mut hi_tail, mut hc) = (NIL, NIL, 0);
            let mut e = head;
            while e != NIL {
                let next = self.nodes[e].next;
                self.nodes[e].next = NIL;
                let (h, tail, count) = if self.nodes[e].hash as u32 as usize & bit == 0 {
                    (&mut lo, &mut lo_tail, &mut lc)
                } else {
                    (&mut hi, &mut hi_tail, &mut hc)
                };
                self.nodes[e].prev = *tail;
                if *tail == NIL {
                    *h = e;
                } else {
                    self.nodes[*tail].next = e;
                }
                *tail = e;
                *count += 1;
                e = next;
            }
            for (i, head, count, other) in [(j, lo, lc, hi), (j + bit, hi, hc, lo)] {
                if head == NIL {
                    continue;
                }
                self.table[i] = head;
                if old_tree[j] && count > 6 {
                    self.tree[i] = true;
                    if other != NIL {
                        self.treeify(head);
                    }
                }
            }
        }
    }

    // ---- treeified bins (TreeNode): only their effect on the `next` order matters here ----

    fn direction(&self, p: usize, hash: i32, key: &K) -> bool {
        let ph = self.nodes[p].hash;
        // true = left
        if ph > hash {
            true
        } else if ph < hash {
            false
        } else {
            key <= self.key(p)
        }
    }

    fn treeify(&mut self, head: usize) {
        let mut root = NIL;
        let mut x = head;
        while x != NIL {
            let next = self.nodes[x].next;
            self.nodes[x].left = NIL;
            self.nodes[x].right = NIL;
            if root == NIL {
                self.nodes[x].parent = NIL;
                self.nodes[x].red = false;
                root = x;
            } else {
                let (hash, key) = (self.nodes[x].hash, self.key(x).clone());
                let mut p = root;
                loop {
                    let left = self.direction(p, hash, &key);
                    let child = if left { self.nodes[p].left } else { self.nodes[p].right };
                    if child == NIL {
                        self.nodes[x].parent = p;
                        if left {
                            self.nodes[p].left = x;
                        } else {
                            self.nodes[p].right = x;
                        }
                        root = self.balance_insertion(root, x);
                        break;
                    }
                    p = child;
                }
            }
            x = next;
        }
        self.move_root_to_front(root);
    }

    fn put_tree(&mut self, i: usize, hash: i32, key: K, value: V) {
        let mut root = self.table[i];
        while self.nodes[root].parent != NIL {
            root = self.nodes[root].parent;
        }
        let mut p = root;
        loop {
            let left = self.direction(p, hash, &key);
            let child = if left { self.nodes[p].left } else { self.nodes[p].right };
            if child == NIL {
                let after = self.nodes[p].next;
                let x = self.alloc(hash, key, value);
                self.nodes[x].next = after;
                if left {
                    self.nodes[p].left = x;
                } else {
                    self.nodes[p].right = x;
                }
                self.nodes[p].next = x;
                self.nodes[x].parent = p;
                self.nodes[x].prev = p;
                if after != NIL {
                    self.nodes[after].prev = x;
                }
                let root = self.balance_insertion(root, x);
                self.move_root_to_front(root);
                return;
            }
            p = child;
        }
    }

    fn move_root_to_front(&mut self, root: usize) {
        if root == NIL {
            return;
        }
        let i = self.index(self.nodes[root].hash);
        let first = self.table[i];
        if root != first {
            self.table[i] = root;
            let (before, after) = (self.nodes[root].prev, self.nodes[root].next);
            if after != NIL {
                self.nodes[after].prev = before;
            }
            if before != NIL {
                self.nodes[before].next = after;
            }
            if first != NIL {
                self.nodes[first].prev = root;
            }
            self.nodes[root].next = first;
            self.nodes[root].prev = NIL;
        }
    }

    fn rotate(&mut self, mut root: usize, p: usize, to_left: bool) -> usize {
        if p == NIL {
            return root;
        }
        let r = if to_left { self.nodes[p].right } else { self.nodes[p].left };
        if r == NIL {
            return root;
        }
        let inner = if to_left { self.nodes[r].left } else { self.nodes[r].right };
        if to_left {
            self.nodes[p].right = inner;
        } else {
            self.nodes[p].left = inner;
        }
        if inner != NIL {
            self.nodes[inner].parent = p;
        }
        let pp = self.nodes[p].parent;
        self.nodes[r].parent = pp;
        if pp == NIL {
            root = r;
            self.nodes[r].red = false;
        } else if self.nodes[pp].left == p {
            self.nodes[pp].left = r;
        } else {
            self.nodes[pp].right = r;
        }
        if to_left {
            self.nodes[r].left = p;
        } else {
            self.nodes[r].right = p;
        }
        self.nodes[p].parent = r;
        root
    }

    fn balance_insertion(&mut self, mut root: usize, mut x: usize) -> usize {
        self.nodes[x].red = true;
        loop {
            let mut xp = self.nodes[x].parent;
            if xp == NIL {
                self.nodes[x].red = false;
                return x;
            }
            let mut xpp = self.nodes[xp].parent;
            if !self.nodes[xp].red || xpp == NIL {
                return root;
            }
            let on_left = xp == self.nodes[xpp].left;
            let uncle = if on_left { self.nodes[xpp].right } else { self.nodes[xpp].left };
            if uncle != NIL && self.nodes[uncle].red {
                self.nodes[uncle].red = false;
                self.nodes[xp].red = false;
                self.nodes[xpp].red = true;
                x = xpp;
            } else {
                let inner = if on_left { self.nodes[xp].right } else { self.nodes[xp].left };
                if x == inner {
                    x = xp;
                    root = self.rotate(root, x, on_left);
                    xp = self.nodes[x].parent;
                    xpp = if xp == NIL { NIL } else { self.nodes[xp].parent };
                }
                if xp != NIL {
                    self.nodes[xp].red = false;
                    if xpp != NIL {
                        self.nodes[xpp].red = true;
                        root = self.rotate(root, xpp, !on_left);
                    }
                }
            }
        }
    }
}

pub struct Iter<'a, K: JKey, V> {
    map: &'a JMap<K, V>,
    bin: usize,
    node: usize,
}

impl<'a, K: JKey, V> Iterator for Iter<'a, K, V> {
    type Item = (&'a K, &'a V);

    fn next(&mut self) -> Option<Self::Item> {
        while self.node == NIL {
            if self.bin >= self.map.table.len() {
                return None;
            }
            self.node = self.map.table[self.bin];
            self.bin += 1;
        }
        let n = &self.map.nodes[self.node];
        self.node = n.next;
        n.entry.as_ref().map(|e| (&e.0, &e.1))
    }
}
