//! Stylesheet parsing and selector matching, as JavaFX does them: style-class, id and type selectors, pseudo-classes,
//! descendant and child combinators; cascade by specificity, then order.

use std::collections::HashMap;

#[derive(Clone, Debug, Default)]
pub struct Compound {
    pub type_name: Option<String>,
    pub classes: Vec<String>,
    pub id: Option<String>,
    pub pseudo: Vec<String>,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Combinator {
    Descendant,
    Child,
}

#[derive(Clone, Debug)]
pub struct Selector {
    /// Rightmost first: the node itself, then what must be above it.
    pub key: Compound,
    pub ancestors: Vec<(Combinator, Compound)>,
}

impl Selector {
    /// (ids, classes + pseudo-classes, types)
    pub fn specificity(&self) -> (u32, u32, u32) {
        std::iter::once(&self.key).chain(self.ancestors.iter().map(|(_, c)| c)).fold((0, 0, 0), |(i, c, t), part| {
            (
                i + part.id.is_some() as u32,
                c + (part.classes.len() + part.pseudo.len()) as u32,
                t + part.type_name.is_some() as u32,
            )
        })
    }
}

#[derive(Clone, Debug)]
pub struct Rule {
    pub selector: Selector,
    /// Index into [`Stylesheet::blocks`] (rules of one comma list share a block).
    pub block: usize,
    pub order: usize,
}

#[derive(Debug, Default)]
pub struct Stylesheet {
    pub blocks: Vec<Vec<(String, String)>>,
    pub rules: Vec<Rule>,
    /// Rules by one style class of their key selector (or "" when it has none), to match fast.
    by_class: HashMap<String, Vec<usize>>,
}

fn strip_comments(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(start) = rest.find("/*") {
        out.push_str(&rest[..start]);
        match rest[start + 2..].find("*/") {
            Some(end) => rest = &rest[start + 2 + end + 2..],
            None => return out,
        }
    }
    out.push_str(rest);
    out
}

/// Splits at `separator`, but not inside parentheses or quotes.
pub fn split_top(text: &str, separator: char) -> Vec<&str> {
    let mut parts = Vec::new();
    let (mut depth, mut quote, mut from) = (0i32, None::<char>, 0);
    for (i, c) in text.char_indices() {
        match quote {
            Some(q) => {
                if c == q {
                    quote = None;
                }
            }
            None => match c {
                '"' | '\'' => quote = Some(c),
                '(' => depth += 1,
                ')' => depth -= 1,
                c if c == separator && depth == 0 => {
                    parts.push(&text[from..i]);
                    from = i + c.len_utf8();
                }
                _ => {}
            },
        }
    }
    parts.push(&text[from..]);
    parts
}

pub fn parse_declarations(body: &str) -> Vec<(String, String)> {
    split_top(body, ';')
        .into_iter()
        .filter_map(|d| {
            let (name, value) = d.split_once(':')?;
            let value = value.trim().trim_end_matches("!important").trim();
            (!value.is_empty()).then(|| (name.trim().to_ascii_lowercase(), value.to_string()))
        })
        .collect()
}

fn parse_compound(text: &str) -> Option<Compound> {
    let mut compound = Compound::default();
    let mut kind = ' ';
    let mut word = String::new();
    let push = |kind: char, word: &mut String, compound: &mut Compound| {
        if !word.is_empty() {
            let w = std::mem::take(word);
            match kind {
                '.' => compound.classes.push(w),
                '#' => compound.id = Some(w),
                ':' => compound.pseudo.push(w),
                _ if w != "*" => compound.type_name = Some(w),
                _ => {}
            }
        }
    };
    for c in text.chars() {
        if matches!(c, '.' | '#' | ':') {
            push(kind, &mut word, &mut compound);
            kind = c;
        } else if c.is_alphanumeric() || c == '-' || c == '_' || c == '*' {
            word.push(c);
        } else {
            return None;
        }
    }
    push(kind, &mut word, &mut compound);
    Some(compound)
}

fn parse_selector(text: &str) -> Option<Selector> {
    let spaced = text.replace('>', " > ");
    let mut parts: Vec<(Combinator, Compound)> = Vec::new();
    let mut next = Combinator::Descendant;
    for token in spaced.split_whitespace() {
        if token == ">" {
            next = Combinator::Child;
            continue;
        }
        parts.push((next, parse_compound(token)?));
        next = Combinator::Descendant;
    }
    let (mut combinator, key) = parts.pop()?;
    let mut ancestors = Vec::new();
    while let Some((above, compound)) = parts.pop() {
        ancestors.push((combinator, compound));
        combinator = above;
    }
    Some(Selector { key, ancestors })
}

/// What the matcher needs to know about a node.
pub trait Element: Copy {
    fn type_name(&self) -> &str;
    fn has_class(&self, class: &str) -> bool;
    fn classes(&self) -> &[String];
    fn id(&self) -> Option<&str>;
    fn has_pseudo(&self, pseudo: &str) -> bool;
    fn parent(&self) -> Option<Self>;
}

fn matches_compound<E: Element>(compound: &Compound, element: E) -> bool {
    compound.type_name.as_deref().is_none_or(|t| t == element.type_name())
        && compound.id.as_deref().is_none_or(|i| element.id() == Some(i))
        && compound.classes.iter().all(|c| element.has_class(c))
        && compound.pseudo.iter().all(|p| element.has_pseudo(p))
}

fn matches_ancestors<E: Element>(ancestors: &[(Combinator, Compound)], element: E) -> bool {
    let Some(((combinator, compound), rest)) = ancestors.split_first() else {
        return true;
    };
    let mut above = element.parent();
    while let Some(candidate) = above {
        if matches_compound(compound, candidate) && matches_ancestors(rest, candidate) {
            return true;
        }
        if *combinator == Combinator::Child {
            return false;
        }
        above = candidate.parent();
    }
    false
}

impl Stylesheet {
    pub fn parse(text: &str) -> Stylesheet {
        let mut sheet = Stylesheet::default();
        sheet.append(text);
        sheet
    }

    pub fn append(&mut self, text: &str) {
        let clean = strip_comments(text);
        let mut rest = clean.as_str();
        while let Some(open) = rest.find('{') {
            let Some(close) = rest[open..].find('}') else {
                break;
            };
            let selectors = &rest[..open];
            let declarations = parse_declarations(&rest[open + 1..open + close]);
            rest = &rest[open + close + 1..];
            let block = self.blocks.len();
            self.blocks.push(declarations);
            for text in selectors.split(',') {
                if let Some(selector) = parse_selector(text.trim()) {
                    let order = self.rules.len();
                    let key = selector.key.classes.last().cloned().unwrap_or_default();
                    self.by_class.entry(key).or_default().push(order);
                    self.rules.push(Rule { selector, block, order });
                }
            }
        }
    }

    /// The matching rules, weakest first (apply in order and the last one wins).
    pub fn matching<E: Element>(&self, element: E) -> Vec<&Rule> {
        let mut found: Vec<&Rule> = element
            .classes()
            .iter()
            .map(String::as_str)
            .chain(std::iter::once(""))
            .filter_map(|class| self.by_class.get(class))
            .flatten()
            .map(|&i| &self.rules[i])
            .filter(|r| matches_compound(&r.selector.key, element) && matches_ancestors(&r.selector.ancestors, element))
            .collect();
        found.sort_by_key(|r| (r.selector.specificity(), r.order));
        found.dedup_by_key(|r| r.order);
        found
    }
}
