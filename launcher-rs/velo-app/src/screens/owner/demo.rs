//! `-Dvelo.gateOwner`: made-up answers, so the owner panel can be pictured without a server. Nothing is sent.

use serde_json::{json, Value};

pub fn on() -> bool {
    velo_system::flags::get("velo.gateOwner").is_some()
}

pub fn catalogue() -> Value {
    let items: Vec<Value> = (0..180)
        .map(|i| {
            let kind = ["cape", "wings", "hat", "pet"][i % 4];
            let name = ["Cloak", "Wings", "Hat", "Pet"][i % 4];
            json!({ "id": format!("{kind}_demo_{i:03}"), "name": format!("Demo {name} {i:03}"), "status": (["released", "testing", "hidden"][i % 3]), "price": 250, "collection": if i % 5 == 0 { "winter" } else { "" } })
        })
        .collect();
    json!({
        "items": items,
        "bundles": [
            { "id": "starter_pack", "name": "Starter Pack", "price": 600, "active": true, "items": ["cape_demo_000", "wings_demo_009", "hat_demo_006"] },
            { "id": "winter_set", "name": "Winter Set", "price": 500, "active": false, "items": ["cape_demo_000", "wings_demo_005"] }
        ],
        "collections": [
            { "id": "winter", "name": "Winterfrost", "tag": "CHRISTMAS COLLECTION", "description": "Snow, ice and a warm hat." }
        ]
    })
}

pub fn player() -> Value {
    json!({ "uuid": "069a79f444e94726a5befca90e38aaf5", "username": "Notch", "balance": 2480, "plusUntil": 0, "addons": false,
        "owned": ["cape_demo_000", "wings_demo_001", "hat_demo_002"],
        "ledger": [ { "delta": 500, "reason": "owner panel" }, { "delta": -250, "reason": "bought", "ref": "cape_demo_000" } ] })
}

pub fn reports() -> Value {
    json!({ "reports": [ { "id": "r1", "category": "spam", "reporterName": "jeb_", "targetName": "Grumm", "at": 1766400000000i64, "context": "party",
        "reason": "Keeps spamming links", "messages": [ { "fromName": "Grumm", "text": "free coins click here" }, { "fromName": "jeb_", "text": "stop" } ] } ] })
}

pub fn partners() -> Value {
    json!({ "partners": [
        { "id": "a", "name": "LuckySMP", "address": "play.luckysmp.net", "description": "Survival with lucky blocks", "versions": "1.21.11 - 26.3", "accent": "#ff2d3c" },
        { "id": "b", "name": "SkyIsles", "address": "skyisles.gg", "description": "Skyblock", "versions": "1.21.4", "accent": "#5aa9ff" }
    ] })
}
