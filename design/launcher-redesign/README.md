# Velo Launcher redesign: brief for every screen
Working dir: this folder (design/launcher-redesign in the worktree). You own exactly ONE file: `screens/<name>.html`. Do not edit base.css, base.js, build.py, shot.mjs or other screens. No git commands. Read base.css + base.js + screens/home.html first (that is the reference for quality and structure).

## Owner's words
"Cleaner, cooler, better animated, simply more practical, less AI-looking, more tough." Loosely inspired by OneClient's launcher (plain word navigation, flat solid tiles, one clear filled accent) but clearly Velo's own, never a copy.

## File shape
`<section class="screen" id="s-NAME" data-title="Title">` + `<template class="bar">` (controls that go in the top bar right of the page title: tabs, search, main action) + `<style>` with every rule prefixed `#s-NAME` (template content lands in the top bar, outside the section: give its elements ids/classes prefixed NAME-) + markup + `<script>Velo.screen('NAME',{init(root){...once},enter(root,arg,slot){...each visit; slot = top bar slot, re-created each visit, bind its controls here},leave(root){}})</script>`. Wrap script code in the object methods, no globals. Content area is 1068x740 (padding 4/28/28 already there), window 1280x800, dark.
Page title is already in the top bar: do not repeat it in the content.

## Kit (window.Velo)
$ $$ icon(name,size) A(assetName) hydrate; markup hooks: `<img data-a="asset">`, `data-bg="asset"`, `data-i="icon"`; `.seg` segmented control (buttons, one .on, fires 'change' with detail), `.tg` toggle (role=switch), range input, .btn (.p red, .w white, .g ghost, .gold, .s small), .in search field, .ib icon button, .card, .menu via menu(anchor,items), modal(html,{width}) -> {el,close}, toast(msg,'Undo',fn), stagger(list), anim(el,keyframes,opts), `data-in` attribute = staggered entrance. scene(canvas,worldKey,{animate}) pixel worlds: crimson night verdant end ember frost. player(el,{skin,cloak,wings,aura,u,yaw,drag,walk}) CSS-3D figure 32u tall, 16u wide, x-centred in el, y from el's top (aura spills outside); yaw 156 = from behind (shows cloak/wings), returns {set,turn,yaw}. data.profiles/servers/friends = shared facts, use them, keep numbers consistent. state, play(profile,serverName), setProfile, setCoins, setLook({cloak,wings,aura,skin}) (updates Home too), on('look'|'run'|'profile'|'go',fn), go(screen,arg).
Assets = file names in assets/ without extension (the builder embeds an asset if its name, or prefix_+id, occurs in the sources; write ids like 'wildfire' literally). Look at the ones you use (Read tool shows images).

## Design rules
- Flat solid surfaces (--ground, --s1, --s2, --s3). No glass, no blur, no glow, no gradient fills, no decorative shadows, no outlined cards, no coloured left borders. Red = the primary action or the selected state, gold = coins only. One primary button per view.
- Selected tile = solid red footer/label or red 2px ring, consistent within the page. 
- No pills/chips/badges as decoration, no small caps eyebrow labels, no monospace labels, no middle dots as separators, no dot indicators that pulse, no stat-number tiles in a row, no filler subtitles explaining the page. Sentence case. No emoji, no em dashes. Copy: short, plain, what happens when you click. Buttons are verbs.
- Do not default to "grid of identical cards": vary size by importance, let real art be big. Tight alignment: the owner notices 1 px. Same left edge everywhere. Text may never clip, overlap or wrap to a lonely word.
- Practical: the frequent action is 1 click and visible; secondary ones in hover or a menu; destructive ones get an Undo toast instead of a confirm dialog. Every visible control must DO something real in the mockup (state changes, filter works, search works, tabs switch).
- Motion: one good idea per screen that makes state changes clear (shared-element growth, player turning to show the item, list reordering with FLIP), 150-450 ms, base easing, transform/opacity only. No looping decoration besides player/world. Respect Velo.reduced.
- Copy says Cloak, never Cape. Prices in Velo Coins (gold, coin image). Real facts only: do not invent performance claims, awards or player counts beyond Velo.data.
- Keyboard focus visible, buttons are <button>, images have alt.

## Check your work (required)
`python3 build.py /tmp/redesign/NAME.html --only=home,NAME && node shot.mjs /tmp/redesign/NAME.html /tmp/redesign/NAME.png '#NAME'` ; 4th arg = JS to run before the shot (clicks), 5th = wait ms. Read the PNG and look critically: overlaps, clipping, uneven gaps, empty areas, dull parts. Test every main interaction with JS and shoot 1-3 states. Fix, at most 4 rounds. Must print no ERROR/missing asset. Final report: 5 lines max: concept, what is interactive, known gaps.

## Updates
- Worlds are now hand-made pixel art (assets/w_<key>_*.png). `scene(canvas,key,{animate,pos:'50% 80%',ground})`: pos = object-position; the horizon/ledge is at ~70% of the picture height, so wide banners need a pos around 60-75%.
- Home has quick profile icons under Play; "+" calls go('profiles','new'): profiles.enter must open the New profile dialog for arg 'new'.
- Owner feedback: no random props, no clutter, no gimmicks. Finished screens to match in quality: servers, friends, locker (screens/*.html).
- Write your file early and save often: a session can be cut off.
- Use your own output names in /tmp/redesign/NAME/ for shots.
- Version pictures (assets/ver_*.webp, 16:9) are being redrawn as pixel art in versions/*.py. Names stay the same. Show them with image-rendering:pixelated.
- Ping is coloured by value everywhere (number and signal bars): under 60 ms green #3fcf7f, 60 to 119 ms amber #f0b13c, 120 ms and up red #ff5a5f, offline grey. Flat colour, no glow.
- Kit cleanup: active nav item is a quiet surface with a red icon, the dock is one slim row, toasts appear top centre (max 2), the global search icon hides when a page has its own search field.
