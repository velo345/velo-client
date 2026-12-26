//! What every report goes through before it leaves the PC: no tokens, passwords, chat, IP or e-mail addresses, and no
//! user name from the home folder.

use regex::{Captures, Regex};
use serde_json::Value;
use std::sync::OnceLock;

const REDACTED: &str = "<redacted>";

struct Rules {
    secrets: Vec<(Regex, &'static str)>,
    ipv4: Regex,
    ipv6: Regex,
    chat: Regex,
    logged: Regex,
    error: Regex,
    secret_key: Regex,
}

fn rules() -> Option<&'static Rules> {
    static RULES: OnceLock<Option<Rules>> = OnceLock::new();
    RULES.get_or_init(|| build().ok()).as_ref()
}

fn build() -> Result<Rules, regex::Error> {
    // what a secret's name ends with, in launch arguments, JSON, properties and URLs
    const NAME: &str = r"(?:token|secret|password|passwd|api[_-]?key|access[_-]?key|private[_-]?key|session[_-]?id|client[_-]?id|xuid|cookie)";
    let secrets: [(String, &'static str); 13] = [
        (r"(?i)\b((?:bearer|basic)\s+)[A-Za-z0-9._~+/=-]{8,}".into(), "${1}<redacted>"),
        (r"(?i)\b(authorization[\x22']?\s*[:=]\s*[\x22']?)[^\s\x22'<][^\r\n\x22']*".into(), "${1}<redacted>"),
        (r"eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}".into(), REDACTED),
        (r"(?i)\b(token:)[^\s:)<]+(?::[0-9a-f-]{32,36})?".into(), "${1}<redacted>"),
        (format!(r"(?i)(--[\w.-]*{NAME}[\s=,\x22']+)[^\s,\x22'\]]+"), "${1}<redacted>"),
        (format!(r"(?i)([\w.-]*{NAME}\\?[\x22']?\s?[=:]\s?)\\?[\x22'][^\x22'\r\n]*[\x22']"), "${1}<redacted>"),
        (format!(r"(?i)([\w.-]*{NAME}\s?[=:]\s?)[^\s\x22',;&<>)\]}}]+"), "${1}<redacted>"),
        (r"\b(?:sk|pk|rk)-[A-Za-z0-9_-]{16,}|\bgh[pousr]_[A-Za-z0-9]{20,}|\bgithub_pat_\w{20,}|\bAIza[A-Za-z0-9_-]{30,}|\bAKIA[A-Z0-9]{16}\b".into(), REDACTED),
        (r"(://)[^\s/@:<]+:[^\s/@]+@".into(), "${1}<redacted>@"),
        // server log-in plugins
        (r"(?i)(^|\s)(/(?:login|register|changepassword|l|reg)\s)[^\r\n]+".into(), "${1}${2}<redacted>"),
        (r"[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,24}\b".into(), "<e-mail>"),
        // a Windows name may have spaces, so it goes to the next separator when there is one
        (r"(?i)([A-Z]:[\\/]+(?:Users|Documents and Settings)[\\/]+)(?:[^\\/:*?\x22<>|\r\n]+([\\/])|[^\s\\/:*?\x22<>|,;)\]]+)".into(), "${1}<user>${2}"),
        (r"(^|[^\w.-])((?:[\\/]var)?[\\/]+(?:home|Users)[\\/]+)[^\s\\/:\x22'<>|,;)\]]+".into(), "${1}${2}<user>"),
    ];
    Ok(Rules {
        secrets: secrets.into_iter().map(|(p, with)| Ok((Regex::new(&format!("(?m){p}"))?, with))).collect::<Result<_, regex::Error>>()?,
        ipv4: Regex::new(r"\b\d{1,3}(?:\.\d{1,3}){3}\b")?,
        ipv6: Regex::new(r"(?i)[0-9a-f:]*:[0-9a-f:]*:[0-9a-f:.]*")?,
        // the client's own chat lines, and what a singleplayer world's server logs of them
        chat: Regex::new(r"\[CHAT\]|\]: (?:\[Not Secure\]|<[^<>\s]{1,40}> )")?,
        logged: Regex::new(r"^\[(?:\S+ )?\d{1,2}:\d{2}:\d{2}")?,
        error: Regex::new(r"^(?:\s+at |\s*\.\.\. \d+ more|Caused by: |====|---- |# |[\w.$]+(?:Exception|Error)\b)")?,
        secret_key: Regex::new(&format!("(?i){NAME}$"))?,
    })
}

/// The text as it may be sent.
pub fn redact_secrets(text: &str) -> String {
    let Some(rules) = rules() else {
        return REDACTED.into();
    };
    let mut text = private_lines(text, rules);
    for (pattern, with) in &rules.secrets {
        if let std::borrow::Cow::Owned(changed) = pattern.replace_all(&text, *with) {
            text = changed;
        }
    }
    let text = rules.ipv4.replace_all(&text, |c: &Captures| ipv4(&text, c)).into_owned();
    let text = rules.ipv6.replace_all(&text, |c: &Captures| ipv6(&text, c)).into_owned();
    home(text)
}

/// Whole lines that go: chat, and the command line and environment in a JVM crash log.
fn private_lines(text: &str, rules: &Rules) -> String {
    let mut out = String::with_capacity(text.len());
    let (mut in_chat, mut in_environment) = (false, false);
    for line in text.split_inclusive('\n') {
        let bare = line.trim_end_matches(['\n', '\r']);
        let end = &line[bare.len()..];
        if in_environment {
            if bare.trim().is_empty() || bare.starts_with("---") {
                in_environment = false;
            } else {
                continue;
            }
        }
        // a chat message of several lines: only its first one is marked
        if in_chat && !bare.is_empty() && !rules.logged.is_match(bare) && !rules.error.is_match(bare) {
            continue;
        }
        in_chat = false;
        if let Some(found) = rules.chat.find(bare) {
            in_chat = true;
            let kept = if found.as_str() == "[CHAT]" { found.end() } else { found.start() + 2 };
            out.push_str(&bare[..kept]);
            out.push_str(" <chat removed>");
        } else if bare.starts_with("Environment Variables:") {
            in_environment = true;
            out.push_str("Environment Variables: <removed>");
        } else if let Some(name) = ["Command Line:", "java_command:", "java_class_path (initial):"].into_iter().find(|n| bare.starts_with(n)) {
            out.push_str(name);
            out.push_str(" <removed>");
        } else if let Some(args) = bare.strip_prefix("jvm_args:") {
            out.push_str("jvm_args:");
            for arg in args.split_whitespace().filter(|a| a.starts_with("-X") && !a.contains(['/', '\\'])) {
                out.push(' ');
                out.push_str(arg);
            }
            out.push_str(" <others removed>");
        } else {
            out.push_str(bare);
        }
        out.push_str(end);
    }
    out
}

fn ipv4(text: &str, c: &Captures) -> String {
    let Some(found) = c.get(0) else { return String::new() };
    let address = found.as_str();
    let is_address = address.parse::<std::net::Ipv4Addr>().is_ok_and(|a| !a.is_loopback() && !a.is_unspecified());
    // the version in a mod's file name looks the same
    let in_file_name = text[found.end()..].split(|c: char| c.is_whitespace() || c == '/' || c == ',').next().is_some_and(|rest| rest.contains(".jar"));
    if is_address && !in_file_name {
        "<ip>".into()
    } else {
        address.into()
    }
}

fn ipv6(text: &str, c: &Captures) -> String {
    let Some(found) = c.get(0) else { return String::new() };
    let all = found.as_str();
    let address = all.trim_end_matches('.');
    // "add::be" is a C++ or Rust name far more often than an address
    let word = |c: char| c.is_alphanumeric() || c == '_';
    let in_word = text[..found.start()].ends_with(word) || text[found.end()..].starts_with(word);
    let is_address = address.contains(|c: char| c.is_ascii_digit())
        && address.parse::<std::net::Ipv6Addr>().is_ok_and(|a| !a.is_loopback() && !a.is_unspecified());
    if is_address && !in_word {
        format!("<ip>{}", &all[address.len()..])
    } else {
        all.into()
    }
}

/// A home folder that isn't where the system puts them (`D:\Anna`).
fn home(text: String) -> String {
    static HOME: OnceLock<Vec<String>> = OnceLock::new();
    let homes = HOME.get_or_init(|| {
        let Some(home) = std::env::var_os(if cfg!(windows) { "USERPROFILE" } else { "HOME" }) else { return Vec::new() };
        let home = home.to_string_lossy().trim_end_matches(['/', '\\']).to_string();
        if home.len() < 4 {
            return Vec::new(); // "/", "C:"
        }
        vec![home.replace('\\', "\\\\"), home.replace('\\', "/"), home]
    });
    homes.iter().fold(text, |text, home| if text.contains(home) { text.replace(home, "~") } else { text })
}

/// Every text inside a report, at any depth.
pub fn scrub_json(value: &Value) -> Value {
    match value {
        Value::String(text) => redact_secrets(text).into(),
        Value::Array(items) => items.iter().map(scrub_json).collect(),
        Value::Object(map) => Value::Object(
            map.iter()
                .map(|(key, value)| {
                    let secret = value.is_string() && rules().is_none_or(|r| r.secret_key.is_match(key));
                    (key.clone(), if secret { REDACTED.into() } else { scrub_json(value) })
                })
                .collect(),
        ),
        other => other.clone(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn gone(text: &str, secrets: &[&str]) -> String {
        let clean = redact_secrets(text);
        for secret in secrets {
            assert!(!clean.contains(secret), "{secret} is still in: {clean}");
        }
        assert_eq!(redact_secrets(&clean), clean, "scrubbing twice changes nothing more");
        clean
    }

    #[test]
    fn tokens_in_launch_arguments() {
        let clean = gone(
            "java -Xmx4G -Dvelo.aiToken=0123abcdef -cp a.jar Main --username Steve --accessToken abc.def-123 --xuid 2535 --clientId Q0xJ --version 1.21.11",
            &["0123abcdef", "abc.def-123", "2535", "Q0xJ"],
        );
        assert!(clean.contains("-Xmx4G") && clean.contains("--username Steve") && clean.contains("--version 1.21.11"), "{clean}");
        assert_eq!(redact_secrets("--accessToken abc --x"), "--accessToken <redacted> --x");
        gone("[--accessToken, abcdef, --userType, msa]", &["abcdef"]);
        gone("--accessToken=abcdef", &["abcdef"]);
    }

    #[test]
    fn tokens_in_json_headers_and_urls() {
        gone(r#"{"refresh_token":"M.C5_x!y z","accessToken": "qwerty12", "api_key":"k-1"}"#, &["M.C5", "y z", "qwerty12", "k-1"]);
        gone(r#"{\"refreshToken\":\"hidden99\"}"#, &["hidden99"]);
        gone("Authorization: Bearer abcdefghijkl", &["abcdefghijkl"]);
        gone("Bearer abcdefghijkl", &["abcdefghijkl"]);
        gone("GET https://x.net/a?token=s3cr3t&b=1 https://bob:pw123@x.net/", &["s3cr3t", "bob", "pw123"]);
        gone("(Session ID is token:eyabc123:0123456789abcdef0123456789abcdef)", &["eyabc123", "0123456789abcdef"]);
        gone("password: hunter2", &["hunter2"]);
        gone("/login hunter2", &["hunter2"]);
        gone("key sk-abcdefghijklmnopqrstuv", &["abcdefghijkl"]);
        gone("eyJhbGciOiJI.eyJzdWIiOiIx.abcdefghijk", &["eyJ"]);
    }

    #[test]
    fn home_paths() {
        assert_eq!(gone(r"at C:\Users\John Doe\AppData\Roaming\x.jar", &["John", "Doe"]), r"at C:\Users\<user>\AppData\Roaming\x.jar");
        assert_eq!(gone("file:///C:/Users/john/x.jar", &["john"]), "file:///C:/Users/<user>/x.jar");
        assert_eq!(gone(r"C:\\Users\\john\\x", &["john"]), r"C:\\Users\\<user>\\x");
        assert_eq!(gone("home is C:\\Users\\john", &["john"]), "home is C:\\Users\\<user>");
        assert_eq!(gone("-Dvelo.home=/home/anna/.velo-client", &["anna"]), "-Dvelo.home=/home/<user>/.velo-client");
        assert_eq!(gone("/Users/anna/Library and /var/home/anna/x", &["anna"]), "/Users/<user>/Library and /var/home/<user>/x");
        assert_eq!(redact_secrets("https://velo.net/home/news"), "https://velo.net/home/news");
    }

    #[test]
    fn addresses() {
        assert_eq!(gone("Connecting to play.velo.net/203.0.113.7:25565", &["203.0"]), "Connecting to play.velo.net/<ip>:25565");
        assert_eq!(gone("Mail anna.b+x@example.co.uk now", &["anna", "example"]), "Mail <e-mail> now");
        assert_eq!(gone("from [2001:db8::7]:25565 and fe80::1.", &["2001", "fe80"]), "from [<ip>]:25565 and <ip>.");
        for kept in ["127.0.0.1:25620", "[12:30:45] [main/INFO]", "core::fade::be", "NVIDIA 32.0.15.6094", "mods/foo-1.2.3.4.jar", "java.base@25.0.1/java.lang.Thread.run", "::1"] {
            assert_eq!(redact_secrets(kept), kept);
        }
    }

    #[test]
    fn chat() {
        let clean = gone(
            "[12:00:00] [Render thread/INFO]: [System] [CHAT] <Bob> my address is\nMain Street 5\n[12:00:01] [Render thread/INFO]: Loaded 5 advancements\n\
             [12:00:02] [Server thread/INFO]: [Not Secure] <Bob> psst\n[12:00:03] [Server thread/INFO]: <Bob> hey\njava.lang.IllegalStateException: x\n\tat a.B.c(B.java:1)",
            &["Bob", "address", "Main Street", "psst", "hey"],
        );
        assert!(clean.contains("[CHAT] <chat removed>\n[12:00:01] [Render thread/INFO]: Loaded 5 advancements\n"), "{clean}");
        assert!(clean.ends_with("java.lang.IllegalStateException: x\n\tat a.B.c(B.java:1)"), "{clean}");
    }

    #[test]
    fn jvm_crash_log() {
        let clean = gone(
            "# SIGSEGV\nCommand Line: -Dvelo.account=1234 Main --accessToken abc\n\nVM Arguments:\njvm_args: -Xmx4096m -Dvelo.aiToken=zzz -XX:+UseZGC -XX:HeapDumpPath=/home/anna/x\n\
             java_command: Main --accessToken abc\njava_class_path (initial): /home/anna/a.jar\n\nEnvironment Variables:\nPATH=/home/anna/bin\nUSERNAME=anna\nMY_KEY=q1w2\n\nSignal Handlers:\n",
            &["1234", "abc", "zzz", "anna", "q1w2", "a.jar"],
        );
        assert!(clean.contains("jvm_args: -Xmx4096m -XX:+UseZGC <others removed>") && clean.contains("\n\nSignal Handlers:"), "{clean}");
    }

    #[test]
    fn a_whole_report() {
        let clean = scrub_json(&json!({"title": "C:\\Users\\john\\x", "auto": true, "system": {"Install": "/home/anna/v"}, "mods": ["a@b.com"], "context": {"sessionId": "q"}}));
        assert_eq!(
            clean,
            json!({"title": "C:\\Users\\<user>\\x", "auto": true, "system": {"Install": "/home/<user>/v"}, "mods": ["<e-mail>"], "context": {"sessionId": "<redacted>"}})
        );
    }
}
