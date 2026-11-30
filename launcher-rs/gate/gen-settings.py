#!/usr/bin/env python3
"""Writes velo-core/src/settings.rs from LauncherSettings.java, so names, order and defaults can't drift."""
import re
from pathlib import Path

repo = Path(__file__).resolve().parents[2]
java = (repo / 'launcher/src/main/java/net/veloclient/launcher/data/LauncherSettings.java').read_text()
body = java[java.index('public static final class Data {'):java.index('private static Data cached;')]
fields = re.findall(r'^\t\tpublic ([\w.<>]+) (\w+)(?: = (.*))?;$', body, re.M)
types = {'MemoryMode': 'MemoryMode', 'GcMode': 'GcMode', 'int': 'i32', 'long': 'i64', 'boolean': 'bool',
         'double': 'f64', 'String': 'String', 'java.util.List<String>': 'Vec<String>'}


def snake(name):
    return re.sub(r'([A-Z])', lambda m: '_' + m.group(1).lower(), name)


def default(kind, value):
    if kind in ('MemoryMode', 'GcMode'):
        return f'{kind}::{value.split(".")[1].capitalize()}'
    if kind == 'java.util.List<String>':
        return 'Vec::new()'
    if kind == 'String':
        return 'String::new()' if value in ('', '""') else f'{value}.to_string()'
    return value or {'long': '0', 'int': '0', 'boolean': 'false', 'double': '0.0'}[kind]


out = ['//! `data/LauncherSettings.Data`. Written by gate/gen-settings.py from the Java class - edit that, not this.', '',
       'use serde::{Deserialize, Deserializer, Serialize};', 'use serde_json::{Map, Value};', '']
for name, variants in (('MemoryMode', ['Auto', 'Fixed']), ('GcMode', ['Auto', 'G1', 'Zgc'])):
    out += ['#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize)]', '#[serde(rename_all = "UPPERCASE")]',
            f'pub enum {name} {{', '    #[default]'] + [f'    {v},' for v in variants] + ['}', '']
    out += ['// an unknown name falls back to AUTO, as in Java', f"impl<'de> Deserialize<'de> for {name} {{",
            "    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {",
            '        Ok(match String::deserialize(d)?.as_str() {']
    out += [f'            "{v.upper()}" => Self::{v},' for v in variants[1:]]
    out += ['            _ => Self::Auto,', '        })', '    }', '}', '']
out += ['#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]', '#[serde(default, rename_all = "camelCase")]',
        'pub struct Settings {']
out += [f'    pub {snake(n)}: {types[t]},' for t, n, _ in fields]
out += ['    #[serde(flatten)]', '    pub unknown: Map<String, Value>,', '}', '', 'impl Default for Settings {',
        '    fn default() -> Self {', '        Self {']
out += [f'            {snake(n)}: {default(t, v)},' for t, n, v in fields]
out += ['            unknown: Map::new(),', '        }', '    }', '}', '']
(repo / 'launcher-rs/velo-core/src/settings.rs').write_text('\n'.join(out))
print(len(fields), 'settings fields')
