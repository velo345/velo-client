# Night report, 11 Dec

## Video - done
`velo-1.6.3-video.mp4` (68 s, music only). Also in ~/Videos/Velo 1.6.3 Update/ as velo-1.6.3.mp4 with posting.md.
The style is saved as the skill `velo-promo-video`.

## Website - live
velo-client.com/features has two new sections: "New in 1.6.3" and "Velo Bridge". The module list (166) was already current.

## Velo Bridge performance - committed, not released
- HUD and sound-zone ticks do nothing when nothing is configured
- Zones are read once per tick instead of once per player
- Placeholders are only calculated when a text uses them
Builds fine. Not tested on a running server, and no speed measurement.

## Security - committed, NOT deployed
- Each account gets its own signed copy of the Addons jar, so a leaked file shows whose it was
- Addons proofs last 3 days instead of 7 (members with Velo+ keep up to a week)
- Rate limits on proof and jar downloads, plus a log that flags accounts used from many addresses
- Owner names are pinned to one account, so someone who takes an old name does not become owner
Server tests: all pass except one YouTrack routing test that these changes don't touch.
On deploy, Addons users download their jar once again.
Limit: "uncrackable" is not possible, anything running on a player's PC can be patched. The game does not yet
reject someone else's jar; that needs a client release.

## FPS - not done
Both background agents died at the usage limit. The FPS one had only started a benchmark scene
(worktree agent-a3715e960ee613a2f, uncommitted). The old benchmark setup in ~/.cache/velo-bench is gone and has to be rebuilt.
