//! `StoreApi.demo`: sample answers for the screenshot tour (generated from the Java text blocks).

pub const CATALOG: &str = r##"{"currency":"EUR","checkoutEnabled":true,"coinPacks":[
{"id":"coins_1200","coins":1200,"bonus":0,"price":4.99},{"id":"coins_2500","coins":2300,"bonus":200,"price":9.99},
{"id":"coins_5500","coins":4700,"bonus":800,"price":19.99},{"id":"coins_15000","coins":12000,"bonus":3000,"price":49.99}],
"items":[]}"##;
pub const REFERRAL: &str = r##"{"code":"K7Q2MX","friendCoins":300,"targetSeconds":7200,"maxInvites":10,"paidInvites":3,"earned":1000,"nextReward":400,
"ladder":[{"from":1,"to":2,"coins":300},{"from":3,"to":5,"coins":400},{"from":6,"to":10,"coins":500}],
"invites":[{"username":"Nyxie","joinedAt":1760900000000,"playedSeconds":3120,"rewarded":false,"coins":0},
{"username":"Kaito_","joinedAt":1760300000000,"playedSeconds":7200,"rewarded":true,"coins":400},
{"username":"BlockBaron","joinedAt":1759900000000,"playedSeconds":7200,"rewarded":true,"coins":300},
{"username":"mossy","joinedAt":1759000000000,"playedSeconds":7200,"rewarded":true,"coins":300}],
"invitedBy":null,"canRedeem":true,"redeemUntil":null}"##;
pub const PLUS_STATUS: &str = r##"{"plus":false,"until":0,"price":9.99,"currency":"EUR","monthlyCoins":2000,"periodDays":30,"checkoutEnabled":true,"trialDays":7,"trialAvailable":true,"yearlyPrice":99.99}"##;
pub const WALLET: &str = r##"{"balance":1340,"owner":true,"owned":["wings_bonedragon","wings_cobweb","wings_wraith","wings_phoenix","aura_orbit","aura_ember","aura_void"]}"##;
pub const REWARDS: &str = r##"{"onlineMinutes":42,"loginClaimed":false,"loginClaimable":true,"loginCoins":12,"streak":3,"quests":[
{"id":"kill_100","title":"Defeat 100 mobs","progress":64,"target":100,"coins":10,"claimed":false,"claimable":false},
{"id":"play_60","title":"Play for 1 hour","progress":60,"target":60,"coins":8,"claimed":false,"claimable":true},
{"id":"walk_5k","title":"Travel 5 km","progress":5000,"target":5000,"coins":8,"claimed":true,"claimable":false}],
"adsWatched":1,"adsPerDay":3,"adCoins":6,"adsEnabled":false,"resetsInSeconds":18720,"weeklyBonus":40,"weeklyBonusToday":false,"balance":1340}"##;
/// `NewsApi.demoFeed`.
pub const NEWS_FEED: &str = r##"{"owner":true,"posts":[
{"id":"demo1","title":"Velo Client 0.8.4 is here","summary":"World map, a skin changer with 3D previews, custom advancements and a brand new R-Shift menu.",
"tag":"Update","version":"0.8.4","pinned":true,"published":true,"publishedAt":1759600000000,"author":"Velo Team","blocks":[
{"type":"heading","text":"A real world map"},{"type":"text","text":"Press **M** to open a full-screen map of everywhere you've been - with layers, cave mode and waypoints."},
{"type":"callout","style":"info","text":"Hide your coordinates on the map when you stream."},
{"type":"list","items":["Surface, topography and biome layers","Cave layer while underground","Right-click to add a waypoint"]}]},
{"id":"demo2","title":"Vote on what comes next","summary":"Tell us which feature we should build next - the poll is open for a week.","tag":"Community","published":true,"publishedAt":1759400000000,"blocks":[]},
{"id":"demo3","title":"Spooky season cosmetics","summary":"Four new cloaks in the Store, only until November.","tag":"Event","published":true,"publishedAt":1759200000000,"blocks":[]}],
"polls":[{"id":"p1","question":"What should we add next?","description":"Pick up to two.","options":[
{"text":"Minimap","votes":182},{"text":"Replay recording","votes":96},{"text":"Chat translation","votes":41}],
"multi":true,"closesAt":0,"closed":false,"resultsVisible":true,"totalVotes":260,"myVote":[0],"createdAt":1759500000000}]}"##;
