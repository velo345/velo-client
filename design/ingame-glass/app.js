const $=(s,e=document)=>e.querySelector(s),$$=(s,e=document)=>[...e.querySelectorAll(s)];
const still=/still/.test(location.hash)||/still/.test(location.search);
if(still)document.documentElement.classList.add('still');
const I={
play:'<path d="M7 5v14l11-7z"/>',users:'<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20c.8-3.6 3.4-5.5 6.500-5.500s5.700 1.900 6.500 5.500M16 4.800a3.500 3.500 0 010 6.400M18 14.800c2 .7 3.200 2.500 3.600 5.200"/>',
globe:'<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.500 2.500 3.800 5.500 3.800 9S14.500 18.500 12 21M12 3C9.500 5.500 8.200 8.500 8.200 12s1.300 6.500 3.800 9"/>',
server:'<rect x="3" y="4" width="18" height="7" rx="2"/><rect x="3" y="13" width="18" height="7" rx="2"/><path d="M7 7.500h.01M7 16.500h.01"/>',
grid:'<rect x="4" y="4" width="6.500" height="6.500" rx="1.500"/><rect x="13.500" y="4" width="6.500" height="6.500" rx="1.500"/><rect x="4" y="13.500" width="6.500" height="6.500" rx="1.500"/><rect x="13.500" y="13.500" width="6.500" height="6.500" rx="1.500"/>',
move:'<path d="M12 3v18M3 12h18M9 6l3-3 3 3M9 18l3 3 3-3M6 9l-3 3 3 3M18 9l3 3-3 3"/>',
key:'<rect x="2.500" y="6" width="19" height="12" rx="2.500"/><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7.500 14h9"/>',
hanger:'<path d="M12 8.500V7.800c0-.8 2.200-1.100 2.200-2.800a2.200 2.200 0 00-4.400 0M12 8.500l8.800 7.200c1 .8.400 2.300-.8 2.300H4c-1.200 0-1.800-1.500-.8-2.300z"/>',
bag:'<path d="M5 8h14l-1 12H6zM9 8V7a3 3 0 016 0v1"/>',map:'<path d="M9 4L3 6.500V20l6-2.500 6 2.500 6-2.500V4l-6 2.500zM9 4v13.500M15 6.500V20"/>',
video:'<rect x="3" y="6" width="13" height="12" rx="2.500"/><path d="M16 10.500l5-3v9l-5-3"/>',pack:'<path d="M12 3l9 5-9 5-9-5zM3 13l9 5 9-5"/>',
gear:'<circle cx="12" cy="12" r="3.200"/><path d="M12 2.800l1.200 2.600 2.700-.7.600 2.800 2.800.6-.7 2.700 2.600 1.200-2.600 1.200.7 2.700-2.800.6-.6 2.800-2.700-.7L12 21.200l-1.200-2.600-2.700.7-.6-2.800-2.8-.6.7-2.700L2.800 12l2.600-1.200-.7-2.700 2.8-.6.6-2.8 2.7.7z"/>',
search:'<circle cx="11" cy="11" r="6.500"/><path d="M16 16l4.500 4.500"/>',arrow:'<path d="M5 12h14M13 6l6 6-6 6"/>',back:'<path d="M19 12H5M11 6l-6 6 6 6"/>',
x:'<path d="M6 6l12 12M18 6L6 18"/>',door:'<path d="M14 4h5v16h-5M10 8l-4 4 4 4M6 12h10"/>',plus:'<path d="M12 5v14M5 12h14"/>',check:'<path d="M5 12.500l4.500 4.500L19 7.500"/>',
prev:'<path d="M17 6v12l-9-6zM6 6v12"/>',next:'<path d="M7 6v12l9-6zM18 6v12"/>',pause:'<path d="M8 5v14M16 5v14"/>',
chat:'<path d="M4 5h16v11H9l-5 4z"/>',star:'<path d="M12 3.500l2.600 5.400 5.900.8-4.300 4.100 1 5.900-5.200-2.800-5.200 2.800 1-5.900L3.500 9.700l5.900-.8z"/>',
folder:'<path d="M3 6h6l2 2.500h10V19H3z"/>',trash:'<path d="M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13"/>',pen:'<path d="M4 20l1-4L16.500 4.500l3 3L8 19z"/>',refresh:'<path d="M19 8a8 8 0 10.900 6M20 3v5h-5"/>',
filter:'<path d="M4 6h16M7 12h10M10 18h4"/>',gift:'<path d="M4 11h16v9H4zM3 7h18v4H3zM12 7v13M12 7C10 3 6 3.500 7 5.800 7.600 7 12 7 12 7s4.400 0 5-1.200C18 3.500 14 3 12 7z"/>'};
const ic=n=>`<svg class="i" viewBox="0 0 24 24">${I[n]}</svg>`;
const coin=v=>`<span class="price"><img class="coin" src="${IMG.coin}">${v}</span>`;
const bgi=k=>`background-image:url(${IMG[k]})`;
const face=k=>`<div class="face" style="background-image:url(${IMG[k]})"></div>`;
const tg=on=>`<div class="tg ${on?'on':''}" data-tg></div>`;
const seg=(items,on=0)=>`<div class="seg" data-seg><i></i>${items.map((t,i)=>`<span class="${i==on?'on':''}">${t}</span>`).join('')}</div>`;

/* ---------- 3d player from a real skin ---------- */
function box(u,w,h,d,tx,ty,grow=0,skin='skin'){
  const W=(w+grow)*u,H=(h+grow)*u,D=(d+grow)*u,sx=(w+grow)/w,sy=(h+grow)/h,sd=(d+grow)/d;
  const f=(fw,fh,x,y,kx,ky,tr,shade)=>`<div class="f" style="width:${fw+(grow?0:.6)}px;height:${fh+(grow?0:.6)}px;left:${-fw/2}px;top:${-fh/2}px;background-image:linear-gradient(rgba(0,0,0,${shade}),rgba(0,0,0,${shade})),url(${IMG[skin]});background-size:100% 100%,${64*u*kx}px ${64*u*ky}px;background-position:0 0,${-x*u*kx}px ${-y*u*ky}px;transform:${tr}"></div>`;
  // a shade layer would darken transparent overlay pixels too, so overlays stay unshaded
  const s=v=>grow?0:v;
  return f(W,H,tx+d,ty+d,sx,sy,`translateZ(${D/2}px)`,0)+f(W,H,tx+2*d+w,ty+d,sx,sy,`rotateY(180deg) translateZ(${D/2}px)`,s(.3))
   +f(D,H,tx,ty+d,sd,sy,`rotateY(-90deg) translateZ(${W/2}px)`,s(.18))+f(D,H,tx+d+w,ty+d,sd,sy,`rotateY(90deg) translateZ(${W/2}px)`,s(.18))
   +f(W,D,tx+d,ty,sx,sd,`rotateX(90deg) translateZ(${H/2}px)`,0)+f(W,D,tx+d+w,ty,sx,sd,`rotateX(-90deg) translateZ(${H/2}px)`,s(.4));
}
function player({x,y,u=17,yaw=-18,cape,wings,id=''}){
  const part=(px,py,a,ov,cls='')=>`<div class="${cls}" style="transform:translate3d(${px*u}px,${py*u}px,0)"><div class="rot">${box(u,a[0],a[1],a[2],a[3],a[4])}${box(u,a[0],a[1],a[2],ov[0],ov[1],.5)}</div></div>`;
  let back='';
  if(cape)back=`<div style="transform:translate3d(0,${-12*u}px,${-2.6*u}px) rotateX(-9deg)"><div style="width:${10*u}px;height:${16*u}px;left:${-5*u}px;top:0;background:url(${IMG[cape]}) center/cover;border-radius:2px"></div></div>`;
  if(wings)back=`<div style="transform:translate3d(0,${-8*u}px,${-3*u}px)"><img src="${IMG[wings]}" style="position:absolute;width:${44*u}px;left:${-22*u}px;top:${-16*u}px"></div>`;
  return `<div class="shadow" style="left:${x-8*u}px;top:${y+11*u}px;width:${16*u}px;height:${3*u}px"></div>
  <div class="p3" data-yaw="${yaw}" id="${id}" style="left:${x}px;top:${y}px;width:0;height:0"><div class="model" style="transform:rotateX(-6deg) rotateY(${yaw}deg)">
  ${back}${part(0,-12,[8,8,8,0,0],[32,0],'phead')}${part(0,-2,[8,12,4,16,16],[16,32])}${part(-6,-2,[4,12,4,40,16],[40,32])}${part(6,-2,[4,12,4,32,48],[48,48])}
  ${part(-2,10,[4,12,4,0,16],[0,32])}${part(2,10,[4,12,4,16,48],[0,48])}</div></div>`;
}
function look(mx,my){
  $$('.p3').forEach(p=>{
    const r=p.getBoundingClientRect(),k=parseFloat($('#stage').dataset.k||1),base=+p.dataset.yaw;
    const dx=(mx-r.left)/k,dy=(my-r.top)/k+120;
    const yaw=Math.max(-55,Math.min(55,Math.atan2(dx,520)*57.3)),pit=Math.max(-25,Math.min(25,-Math.atan2(dy,700)*57.3));
    $('.model',p).style.transform=`rotateX(-6deg) rotateY(${base+yaw*.3}deg)`;
    const h=$('.phead',p);if(h)h.style.transform=h.style.transform.split(' rotate')[0]+` rotateY(${yaw*.75-base*.4}deg) rotateX(${pit}deg)`;
  });
}
addEventListener('mousemove',e=>look(e.clientX,e.clientY));

/* ---------- shared pieces ---------- */
const PAGES=[['mods','grid','Modules'],['hud','move','Edit HUD'],['keys','key','Keybinds'],null,['locker','hanger','Locker'],['store','bag','Store'],null,['friends','users','Friends'],['map','map','Map'],['clips','video','Clips'],['content','pack','Packs & Shaders'],['options','gear','Settings']];
const top_=id=>{let y=10;for(const p of PAGES){if(p&&p[0]==id)return y;y+=p?62:15}return 10};
const ACC=['#ff3b4e','#8b6cff','#3d8bff','#1fb76c','#ff8a2a'];
let acc=(location.hash.match(/acc=([0-9a-f]{6})/)||[])[1];acc=acc?'#'+acc:ACC[0];
document.documentElement.style.setProperty('--acc',acc);
const themes=()=>`<div class="glass themes">${ACC.map(c=>`<b data-acc="${c}" class="${c==acc?'on':''}" style="background:${c}"></b>`).join('')}</div>`;
function frame(id,title,right,body){
  return `<img class="mark" src="${IMG.logo}"><div class="head"><h1 class="in">${title}</h1>${right||''}<div class="btn sq" data-go="pause">${ic('x')}</div></div>
  <div class="glass dock" id="dock"><i style="top:${top_(last||id)}px"></i>${PAGES.map(p=>p?`<a class="${p[0]==id?'on':''}" data-go="${p[0]}">${ic(p[1])}<span>${p[2]}</span></a>`:'<hr>').join('')}</div>${themes()}${body}`;
}
const wallet=`<div class="chip"><img class="coin" src="${IMG.coin}"><span>2,450</span></div>`;
function song(style){return `<div class="glass song in3" style="${style}">
  <div class="cover" style="${bgi('cl_koi_pond')}"></div><div style="flex:1;min-width:0">
  <div style="display:flex;align-items:center;gap:10px"><b>Midnight Drive</b><span class="eq" style="margin-left:auto"><i></i><i></i><i></i></span></div>
  <div class="mute" style="font-size:14px">Neon Harbor</div><div class="bar" style="margin:9px 0 4px"><i style="width:44%"></i></div>
  <div class="faint" style="display:flex;justify-content:space-between;font-size:12px"><span>1:32</span><span>3:28</span></div></div>
  <div class="btn sq s">${ic('prev')}</div><div class="btn sq w">${ic('pause')}</div><div class="btn sq s">${ic('next')}</div></div>`}

/* ---------- screens ---------- */
const S={};
S.title={bg:'bg_cherry',blur:0,dim:'linear-gradient(90deg,rgba(6,8,14,.55),rgba(6,8,14,.05) 45%,rgba(6,8,14,.25))',html:()=>`
  <div class="in" style="position:absolute;left:112px;top:190px;display:flex;align-items:center;gap:26px">
   <img src="${IMG.logo}" style="width:120px"><div><div class="gab" style="font-size:108px;line-height:1;text-shadow:0 6px 30px rgba(0,0,0,.35)">VELO</div></div></div>
  <div class="tmenu in2">
   <div class="m on" data-go="worlds">${ic('globe')}Singleplayer<span class="go">${ic('arrow')}</span></div>
   <div class="m" data-go="servers">${ic('server')}Multiplayer<span class="go">${ic('arrow')}</span></div>
   <div class="m" data-go="mods">${ic('grid')}Modules<span class="go">${ic('arrow')}</span></div>
   <div class="row"><div class="btn" style="width:138px" data-go="options">${ic('gear')}Options</div><div class="btn" style="width:138px" data-go="locker">${ic('hanger')}Locker</div><div class="btn" style="width:94px" data-go="store">${ic('bag')}</div></div>
  </div>
  ${player({x:1150,y:460,u:19,cape:'cl_velo_neon'})}
  <div style="position:absolute;right:32px;top:32px;display:flex;gap:10px" class="in">
   <div class="chip">${face('skin')}<span>TestPlayer</span></div><div class="btn sq" data-go="friends">${ic('users')}</div><div class="btn sq" data-go="setup">${ic('star')}</div><div class="btn sq" data-go="loading">${ic('door')}</div></div>
  <div class="glass in3" style="right:32px;bottom:154px;width:470px;padding:14px;display:flex;gap:14px;align-items:center">
   <img src="${IMG.s_luckysmp}" style="width:56px;height:56px"><div style="flex:1"><b>luckysmp.net</b><div class="mute" style="font-size:14px;display:flex;gap:8px;align-items:center"><span class="dot"></span>77 online</div></div>
   <div class="btn w" data-go="loading">${ic('play')}Join</div></div>
  ${song('right:32px;bottom:32px;width:470px')}
  <div class="faint" style="position:absolute;left:112px;bottom:32px;font-size:14px">Minecraft 1.21.11 · Velo</div>`};

S.pause={bg:'bg_reef',blur:9,dim:'rgba(6,9,16,.28)',html:()=>`
  <div class="tmenu in" style="top:250px">
   <div class="m on" data-go="title">${ic('play')}Back to game<span class="go">${ic('arrow')}</span></div>
   <div class="m" data-go="mods">${ic('grid')}Modules<span class="go">${ic('arrow')}</span></div>
   <div class="m" data-go="hud">${ic('move')}Edit HUD<span class="go">${ic('arrow')}</span></div>
   <div class="m" data-go="options">${ic('gear')}Options<span class="go">${ic('arrow')}</span></div>
   <div class="m" data-go="title">${ic('door')}Leave server<span class="go">${ic('arrow')}</span></div>
  </div>
  ${player({x:960,y:440,u:18,yaw:12,wings:'wg_phoenix'})}
  <div style="position:absolute;left:112px;top:150px" class="in"><h1>Pause</h1><div class="mute">luckysmp.net · 23 ms</div></div>
  <div class="glass in2" style="right:32px;top:250px;width:470px;padding:16px">
   <div style="display:flex;align-items:center;margin-bottom:10px"><h3>Friends</h3><span class="mute" style="margin-left:10px">3 online</span><div class="btn s" style="margin-left:auto" data-go="friends">All</div></div>
   ${[['h_ender','Nova','on luckysmp.net'],['h_duck','Kite','in main menu'],['h_pink','Mira','Singleplayer']].map(f=>`<div class="rowl tile hov" style="margin-top:8px">${face(f[0])}<div style="flex:1"><b>${f[1]}</b><div class="mute" style="font-size:13px">${f[2]}</div></div><div class="btn sq s">${ic('chat')}</div></div>`).join('')}</div>
  ${song('right:32px;bottom:32px;width:470px')}`};

const MODS=[['FPS','Your frame rate',1,'120'],['Keystrokes','WASD, mouse, CPS',1,'W'],['Coordinates','XYZ and facing',1,'XYZ'],['Zoom','Zoom on a key',1,'4×'],['Armor','Shows durability',0,'87%'],['Effects','Active potions',1,'0:42'],['Ping','Latency to server',0,'23ms'],['Crosshair','Your own reticle',1,'✛'],['Fullbright','See everything',0,'☀'],['Now Playing','Song in game',1,'♪'],['Freelook','Look around while running',0,'360°'],['Clock','Real time',0,'21:04']];
S.mods={bg:'bg_snow',blur:14,dim:'rgba(6,9,16,.32)',html:()=>frame('mods','Modules',`<div class="field" style="width:320px">${ic('search')}Search</div><div class="btn w" data-go="hud">${ic('move')}Edit HUD</div>`,`
  <div class="glass" style="left:132px;top:120px;width:1756px;height:928px;padding:20px">
   ${seg(['All','HUD','Combat','Visual','Comfort','Favorites'])}
   <div style="display:grid;grid-template-columns:repeat(4,1fr);gap:16px;margin-top:18px">
   ${MODS.map((m,i)=>`<div class="tile hov card in ${m[2]?'on':''}" style="height:258px;animation-delay:${i*.025}s" data-go="module">
     <div class="pic" style="height:172px;border-radius:9px 9px 0 0"><div class="gab" style="font-size:52px;opacity:${m[2]?1:.38};text-shadow:0 4px 18px rgba(0,0,0,.4)">${m[3]}</div></div>
     <div style="display:flex;align-items:center;padding:16px 18px;gap:12px"><div style="flex:1"><h3>${m[0]}</h3><div class="mute" style="font-size:14px">${m[1]}</div></div>${tg(m[2])}</div></div>`).join('')}
   </div></div>`)};

S.module={bg:'bg_snow',blur:6,dim:'rgba(6,9,16,.24)',html:()=>frame('mods','Keystrokes',`<div class="btn" data-go="mods">${ic('back')}All modules</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:1100px;height:928px;background:rgba(17,19,26,.34)">
   <div style="position:absolute;left:20px;top:18px" class="mute">Live preview</div>
   <div data-hudkeys style="position:absolute;left:410px;top:300px;display:grid;grid-template-columns:repeat(3,90px);gap:8px;font:800 30px Gab;text-align:center">
    <span></span><div class="hud" style="height:90px;line-height:72px;background:#fff;color:#0d0f14">W</div><span></span>
    ${['A','S','D'].map(k=>`<div class="hud" style="height:90px;line-height:72px">${k}</div>`).join('')}
    <div class="hud" style="grid-column:span 3;height:44px;line-height:28px;font-size:20px">▬▬▬</div>
    <div class="hud" style="height:64px;line-height:46px;font-size:20px;grid-column:span 1">LMB</div><div class="hud" style="height:64px;line-height:46px;font-size:20px">12</div><div class="hud" style="height:64px;line-height:46px;font-size:20px">RMB</div></div></div>
  <div class="glass in2" style="left:1248px;top:120px;width:640px;height:928px;padding:22px">
   <div style="display:flex;align-items:center;gap:14px"><h2 style="flex:1">Enabled</h2>${tg(1)}</div>
   <div style="margin:18px 0 6px">${seg(['Look','Behavior','Position'])}</div>
   ${[['Size',`<div class="bar" style="width:220px;height:6px"><i style="width:55%"></i></div><b style="width:52px;text-align:right">100%</b>`],
      ['Background',seg(['Glass','Solid','Off'])],['Opacity',`<div class="bar" style="width:220px;height:6px"><i style="width:45%"></i></div><b style="width:52px;text-align:right">45%</b>`],
      ['Corners',seg(['Round','Square'])],['Pressed key',['#fff','#ff3b4e','#4be08a','#59b7ff','#ffd04d'].map((c,i)=>`<span style="width:30px;height:30px;border-radius:8px;background:${c};${i?'':'box-shadow:0 0 0 3px rgba(255,255,255,.4)'}"></span>`).join('')],
      ['Show CPS',tg(1)],['Show space bar',tg(1)],['Text shadow',tg(0)],['Toggle key',`<span class="kbd">K</span>`]]
     .map(r=>`<div class="rowl tile" style="margin-top:10px"><b style="margin-right:auto">${r[0]}</b>${r[1]}</div>`).join('')}
   <div style="position:absolute;left:22px;right:22px;bottom:22px;display:flex;gap:10px"><div class="btn">${ic('refresh')}Reset</div><div class="btn w done" style="margin-left:auto" data-go="mods">Done</div></div></div>`)};

S.hud={bg:'bg_cherry',blur:0,dim:'rgba(6,9,16,.12)',html:()=>`
  <div class="guide" style="left:959px;top:0;width:1px;height:1080px"></div><div class="guide" style="left:0;top:100px;width:1920px;height:1px;opacity:.6"></div>
  <div class="hud" style="left:32px;top:32px">120 FPS</div><div class="hud" style="left:32px;top:100px">X 128 · Y 71 · Z -342 · N</div>
  <div class="hud pick" style="left:910px;top:100px">Midnight Drive — Neon Harbor</div>
  <div class="hud" style="right:32px;top:32px">23 ms</div><div class="hud" style="right:32px;top:420px">Speed 0:42</div>
  <div class="hud" style="left:32px;bottom:200px;text-align:center;line-height:1.9">W<br>A&nbsp; S&nbsp; D</div><div class="hud" style="right:32px;bottom:200px">Helmet 87% · Chest 64%</div>
  <div style="position:absolute;left:949px;top:539px;font:600 22px On">✛</div>
  <div class="glass in" style="left:1022px;top:152px;padding:8px;display:flex;gap:6px;align-items:center"><div class="btn s sq">${ic('gear')}</div><span class="mute" style="padding:0 8px">110%</span><div class="btn s sq">${ic('trash')}</div></div>
  <div class="glass in2" style="left:610px;bottom:36px;width:700px;padding:14px;display:flex;gap:10px;align-items:center">
   <div class="btn">${ic('plus')}Element</div><div class="btn">${ic('refresh')}Reset</div><span class="mute" style="margin-left:14px">Drag · corner resizes</span><div class="btn w" style="margin-left:auto" data-go="mods">Save</div></div>`};

S.keys={bg:'bg_end',blur:14,dim:'rgba(6,9,16,.36)',html:()=>{
  const used={R:'Zoom',K:'Keybinds',G:'Emote wheel',V:'Freelook',M:'Map',Shift:'Menu','F6':'Clip',C:'Crosshair'};
  const rows=[['Esc','F1','F2','F3','F4','F5','F6','F7','F8','F9','F10','F11','F12'],['1','2','3','4','5','6','7','8','9','0','-','Back'],['Tab','Q','W','E','R','T','Y','U','I','O','P','['],['Caps','A','S','D','F','G','H','J','K','L',';','Enter'],['Shift','Z','X','C','V','B','N','M',',','.','/','RShift'],['Ctrl','Win','Alt','Space','AltGr','Ctrl']];
  return frame('keys','Keybinds',`<div class="field" style="width:320px">${ic('search')}Search actions</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:1756px;height:560px;padding:24px;display:flex;flex-direction:column;gap:10px">
   ${rows.map(r=>`<div style="display:flex;gap:10px;flex:1">${r.map(k=>{const a=used[k=='RShift'?'Shift':k],on=k=='R';return `<div class="tile hov" style="flex:${k=='Space'?5:/Tab|Caps|Enter|Back|Shift/.test(k)?1.6:1};padding:8px 11px;${on?'background:var(--acc)':''}"><b>${k}</b>${a?`<div style="font-size:12px;opacity:.75;margin-top:6px">${a}</div>`:''}</div>`}).join('')}</div>`).join('')}</div>
  <div class="glass in2" style="left:132px;top:696px;width:866px;height:352px;padding:20px"><h3>Key R</h3>
   <div class="rowl tile" style="margin-top:14px"><b style="margin-right:auto">Zoom</b><span class="kbd">R</span><div class="btn s">Change</div><div class="btn s sq">${ic('trash')}</div></div>
   <div class="btn" style="margin-top:14px">${ic('plus')}Bind an action to R</div></div>
  <div class="glass in3" style="left:1014px;top:696px;width:874px;height:352px;padding:20px"><h3>Velo</h3>
   ${[['Open menu','RShift'],['Emote wheel','G'],['Save clip','F6'],['Map','M']].map(a=>`<div class="rowl tile" style="margin-top:10px;height:56px"><span style="margin-right:auto">${a[0]}</span><span class="kbd">${a[1]}</span></div>`).join('')}</div>`)}};

const SHOP=[['Koi Pond','cl_koi_pond',650,'NEW'],['Phoenix','wg_phoenix',900],['Capybara','pet_capybara',750],['Galaxy','au_galaxy',550,'-20%'],['Eclipse','cl_eclipse',650],['Frost','wg_frost',900],['Bee','pet_bee',600,'NEW'],['Black Hole','ki_blackhole',400],['Kintsugi','cl_kintsugi',700],['Raven','wg_raven',850]];
const pic=(k,h)=>`<div class="pic" style="height:${h}px">${/^cl_/.test(k)?`<img src="${IMG[k]}" style="height:84%;border-radius:4px;box-shadow:0 10px 26px rgba(0,0,0,.5)">`:/^pet_/.test(k)?`<img src="${IMG[k]}" style="width:100%;height:100%;object-fit:cover">`:`<img src="${IMG[k]}" style="height:${/^wg_/.test(k)?115:90}%;object-fit:contain">`}</div>`;
S.store={bg:'bg_trial',blur:16,dim:'rgba(6,9,16,.4)',html:()=>frame('store','Store',`<div class="field" style="width:300px">${ic('search')}Search cosmetics</div><div class="btn">${ic('gift')}Redeem code</div>${wallet}<div class="btn w" data-go="coins">${ic('plus')}Coins</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:1232px;height:928px;padding:20px">
   <div style="display:flex;align-items:center">${seg(['New','Capes','Wings','Auras','Pets','Kills','Emotes'])}<div class="btn s" style="margin-left:auto">${ic('filter')}Popular</div></div>
   <div style="display:grid;grid-template-columns:repeat(5,1fr);gap:14px;margin-top:18px">
   ${SHOP.map((c,i)=>`<div class="tile hov card in ${i==0?'sel':''}" style="height:400px;animation-delay:${i*.03}s">${pic(c[1],300)}${c[3]?`<span class="badge">${c[3]}</span>`:''}
     <div style="padding:14px"><b style="font-size:18px">${c[0]}</b><div style="margin-top:8px;display:flex;justify-content:space-between;align-items:center">${coin(c[2])}<div class="btn s sq">${ic('plus')}</div></div></div></div>`).join('')}</div></div>
  <div class="glass in2" style="left:1380px;top:120px;width:508px;height:928px">
   <div style="position:absolute;left:22px;top:18px" class="mute">Try on</div>
   <div style="position:absolute;left:22px;right:22px;bottom:22px"><h2>Koi Pond</h2><div class="mute">Animated cape</div>
    <div style="display:flex;gap:10px;margin-top:14px"><div class="btn w" style="flex:1">Buy · ${coin(650)}</div><div class="btn sq">${ic('gift')}</div></div></div></div>
  ${player({x:1634,y:490,u:17,yaw:158,cape:'cl_koi_pond'})}`)};

S.coins={bg:'bg_trial',blur:16,dim:'rgba(6,9,16,.4)',html:()=>frame('store','Coins',`<div class="btn" data-go="store">${ic('back')}Store</div>${wallet}`,`
  <div style="position:absolute;left:252px;top:230px;display:flex;gap:24px">
  ${[['Pouch','pouch','500','€4.99'],['Crate','crate','1,100','€9.99','+10%'],['Chest','chest','2,400','€19.99','+20%'],['Vault','vault','6,500','€49.99','+30%']].map((p,i)=>`<div class="glass in" style="position:relative;width:366px;height:520px;padding:22px;text-align:center;animation-delay:${i*.06}s">
    ${p[4]?`<span class="badge">${p[4]}</span>`:''}<div style="height:270px;display:grid;place-items:center"><img src="${IMG['pack_'+p[1]]}" style="width:300px;image-rendering:pixelated"></div>
    <div class="gab" style="font-size:46px">${p[2]}</div><div class="mute">Coins · ${p[0]}</div><div class="btn w" style="width:100%;margin-top:34px">${p[3]}</div></div>`).join('')}</div>`)};

S.locker={bg:'bg_cherry',blur:12,dim:'rgba(6,9,16,.3)',html:()=>frame('locker','Locker',`${seg(['Outfit 1','Outfit 2','Outfit 3'])}<div class="btn" data-go="store">${ic('bag')}Store</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:560px;height:928px">
   <div style="position:absolute;left:20px;right:20px;bottom:20px;display:flex;gap:10px"><div class="btn" style="flex:1">${ic('refresh')}Turn around</div><div class="btn" style="flex:1">${ic('pen')}Change skin</div></div></div>
  <div id="lock">${player({x:380,y:480,u:18,yaw:155,cape:'cl_velo_neon'})}</div>
  <div id="pet" style="position:absolute;left:512px;top:700px;width:150px;height:150px;border-radius:50%;overflow:hidden;box-shadow:0 0 0 2px rgba(255,255,255,.25),0 14px 30px rgba(0,0,0,.4);transition:transform .26s var(--ease),opacity .26s"><img src="${IMG.pet_capybara}" style="width:100%"></div>
  <div class="glass in2" style="left:708px;top:120px;width:250px;padding:10px;display:flex;flex-direction:column;gap:4px">
   ${[['Capes',26,1],['Wings',9],['Pets',6],['Auras',29],['Kill-Effects',15],['Emotes',8],['Skins',5],['Hats',4]].map(c=>`<div class="btn" style="justify-content:space-between;${c[2]?'background:#fff;color:#0d0f14':'background:transparent;box-shadow:none'}"><span>${c[0]}</span><span style="opacity:.55">${c[1]}</span></div>`).join('')}</div>
  <div class="glass in3" style="left:974px;top:120px;width:914px;height:928px;padding:20px">
   <div style="display:flex;justify-content:space-between;align-items:center"><h2>Capes</h2><div class="field" style="width:260px">${ic('search')}Search</div></div>
   <div style="display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin-top:18px">
   ${[['Velo Neon','cl_velo_neon'],['Koi Pond','cl_koi_pond'],['Eclipse','cl_eclipse'],['Glacier','cl_glacier'],['Supernova','cl_supernova'],['Wildfire','cl_wildfire'],['Kintsugi','cl_kintsugi'],['Heaven','cl_heaven']].map((c,i)=>`<div class="tile hov card ${i?'':'sel'}" data-cape="${c[1]}" style="height:290px">${pic(c[1],232)}<div style="padding:16px 14px;display:flex;justify-content:space-between"><b>${c[0]}</b>${i?'':ic('check')}</div></div>`).join('')}</div>
   <h3 style="margin-top:22px">Add a pet</h3><div style="display:flex;gap:14px;margin-top:10px">${['capybara','bee','bunny','bone'].map((p,i)=>`<div class="tile hov ${i?'':'sel'}" data-pet="pet_${p}" style="width:110px;height:110px;overflow:hidden"><img src="${IMG['pet_'+p]}" style="width:100%"></div>`).join('')}</div></div>`)};

S.friends={bg:'bg_reef',blur:14,dim:'rgba(6,9,16,.36)',html:()=>frame('friends','Friends',`<div class="btn w">${ic('plus')}Add friend</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:520px;height:928px;padding:18px">${seg(['Online 3','All 12','Requests 1'])}
   ${[['h_ender','Nova','on luckysmp.net',1],['h_duck','Kite','in main menu',1],['h_pink','Mira','Singleplayer',1],['h_white','Juno','2 h ago',0],['h_flannel','Rook','yesterday',0],['h_ghost','Vex','3 days ago',0]].map((f,i)=>`<div class="rowl tile hov ${i?'':'sel'}" style="margin-top:10px;opacity:${f[3]?1:.55}">${face(f[0])}<div style="flex:1"><b>${f[1]}</b><div class="mute" style="font-size:13px">${f[2]}</div></div>${f[3]?'<span class="dot"></span>':''}</div>`).join('')}</div>
  <div class="glass in2" style="left:668px;top:120px;width:1220px;height:928px">
   <div style="display:flex;align-items:center;gap:14px;padding:18px 22px;box-shadow:0 1px 0 rgba(255,255,255,.09)">${face('h_ender')}<div style="flex:1"><h3>Nova</h3><div class="mute" style="font-size:13px">on luckysmp.net</div></div><div class="btn w" data-go="loading">${ic('play')}Join game</div><div class="btn">${ic('users')}Party</div></div>
   <div style="position:absolute;left:22px;right:22px;bottom:92px;display:flex;flex-direction:column;gap:10px">
    ${[[0,'you coming to lucky?'],[1,'one sec, picking a cape'],[0,'at spawn now']].map(m=>`<div style="align-self:${m[0]?'flex-end':'flex-start'};padding:12px 16px;border-radius:var(--r);background:${m[0]?'#fff':'rgba(255,255,255,.1)'};color:${m[0]?'#0d0f14':'#fff'}">${m[1]}</div>`).join('')}</div>
   <div class="field" style="position:absolute;left:22px;right:22px;bottom:22px;height:52px">Message Nova<span class="kbd" style="margin-left:auto">Enter</span></div></div>`)};

S.map={bg:'bg_snow',blur:14,dim:'rgba(6,9,16,.4)',html:()=>frame('map','Map',`${seg(['Overworld','Nether','End'])}<div class="btn w">${ic('plus')}Waypoint</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:1330px;height:928px;padding:10px"><div style="position:absolute;inset:10px;border-radius:9px;background:url(${IMG.w1}) center/cover;filter:saturate(.9)"></div>
   ${[[320,260,'Base','#fff'],[760,520,'Village','#ffd04d'],[980,240,'Portal','#b07cff']].map(w=>`<div style="position:absolute;left:${w[0]}px;top:${w[1]}px;display:flex;flex-direction:column;align-items:center;gap:6px"><span class="hud" style="position:static">${w[2]}</span><span style="width:18px;height:18px;background:${w[3]};transform:rotate(45deg);border-radius:4px;box-shadow:0 0 0 3px rgba(0,0,0,.4)"></span></div>`).join('')}
   <div style="position:absolute;left:648px;top:440px;width:40px;height:40px;border-radius:8px;background:url(${IMG.skin}) 14.2857% 14.2857%/800%;image-rendering:pixelated;box-shadow:0 0 0 3px #fff"></div>
   <div class="hud" style="left:26px;bottom:26px">X 128 · Z -342</div></div>
  <div class="glass in2" style="left:1478px;top:120px;width:410px;height:928px;padding:18px"><h3>Waypoints</h3>
   ${[['Base','212 m','#fff'],['Village','640 m','#ffd04d'],['Portal','1.2 km','#b07cff']].map(w=>`<div class="rowl tile hov" style="margin-top:10px"><span style="width:14px;height:14px;transform:rotate(45deg);border-radius:3px;background:${w[2]}"></span><div style="flex:1"><b>${w[0]}</b><div class="mute" style="font-size:13px">${w[1]}</div></div>${tg(1)}</div>`).join('')}</div>`)};

S.clips={bg:'bg_nether',blur:16,dim:'rgba(6,9,16,.42)',html:()=>frame('clips','Clips',`${seg(['Clips','Screenshots'])}<div class="btn">${ic('folder')}Folder</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:1756px;height:928px;padding:20px"><div style="display:grid;grid-template-columns:repeat(4,1fr);gap:16px">
  ${['Bedwars final','Elytra through the ravine','Lucky block','Dragon fight','Parkour','First diamond','Nether fortress','Sunrise'].map((n,i)=>`<div class="tile hov card in ${i?'':'sel'}" style="height:300px;animation-delay:${i*.03}s"><div style="height:218px;border-radius:9px 9px 0 0;background:url(${IMG['w'+i]}) center/cover;position:relative"><span class="hud" style="right:10px;bottom:10px;font-size:13px">0:${30+i*3}</span></div>
   <div style="display:flex;align-items:center;padding:16px;gap:8px"><div style="flex:1"><b>${n}</b><div class="mute" style="font-size:13px">today</div></div><div class="btn s sq">${ic('pen')}</div><div class="btn s sq">${ic('trash')}</div></div></div>`).join('')}</div></div>`)};

S.content={bg:'bg_end',blur:16,dim:'rgba(6,9,16,.4)',html:()=>{
  const row=(m,n,d,on)=>`<div class="rowl tile hov" style="height:84px;margin-top:10px"><img src="${IMG['m_'+m]}" style="width:56px;height:56px;border-radius:9px"><div style="flex:1"><b>${n}</b><div class="mute" style="font-size:14px">${d}</div></div>${on}</div>`;
  return frame('content','Packs & Shaders',`${seg(['Resource packs','Shaders','Mods'])}<div class="btn">${ic('folder')}Folder</div>`,`
  <div class="glass in" style="left:132px;top:120px;width:870px;height:928px;padding:20px"><h2>Installed</h2>
   ${row('faithful-32x','Faithful 32x','Active · Position 1',tg(1))}${row('fresh-animations','Fresh Animations','Active · Position 2',tg(1))}${row('complementary-reimagined','Complementary','Shader',tg(0))}${row('bsl-shaders','BSL Shaders','Shader',tg(0))}</div>
  <div class="glass in2" style="left:1018px;top:120px;width:870px;height:928px;padding:20px"><div class="field">${ic('search')}Find new content</div>
   ${row('sodium','Sodium','Faster rendering','<div class="btn s w">Get</div>')}${row('iris','Iris','Shader support','<div class="btn s w">Get</div>')}${row('lithium','Lithium','Faster game logic',`<div class="btn s">${ic('check')}Added</div>`)}${row('xaeros-minimap','Xaero Minimap','Minimap','<div class="btn s w">Get</div>')}</div>`)}};

S.options={bg:'bg_snow',blur:16,dim:'rgba(6,9,16,.38)',html:()=>frame('options','Settings','',`
  <div class="glass in" style="left:132px;top:120px;width:320px;padding:10px;display:flex;flex-direction:column;gap:4px">
   ${['Video','Sound','Controls','Chat','Accessibility','Language','Velo','Menu style'].map((c,i)=>`<div class="btn" style="justify-content:flex-start;${i?'background:transparent;box-shadow:none':'background:#fff;color:#0d0f14'}">${c}</div>`).join('')}</div>
  <div class="glass in2" style="left:468px;top:120px;width:1000px;height:928px;padding:22px"><h2>Video</h2>
   ${[['Render distance','16 Chunks',55],['Simulation','8 Chunks',30],['Max frame rate','Unlimited',100],['Brightness','80%',80],['FOV','90',66],['GUI scale','3',60]].map(r=>`<div class="rowl tile" style="margin-top:10px"><b style="margin-right:auto">${r[0]}</b><div class="bar" style="width:360px;height:6px"><i style="width:${r[2]}%"></i></div><span style="width:130px;text-align:right">${r[1]}</span></div>`).join('')}
   <div class="rowl tile" style="margin-top:10px"><b style="margin-right:auto">Quality</b>${seg(['Fast','Fancy','Fabulous'],1)}</div>
   <div class="rowl tile" style="margin-top:10px"><b style="margin-right:auto">VSync</b>${tg(0)}</div><div class="rowl tile" style="margin-top:10px"><b style="margin-right:auto">Fullscreen</b>${tg(1)}</div></div>`)};

S.servers={bg:'bg_cherry',blur:16,dim:'rgba(6,9,16,.36)',html:()=>`
  <div class="head" style="left:32px"><div class="btn sq" data-go="title">${ic('back')}</div><h1>Multiplayer</h1><div class="field" style="width:320px">${ic('search')}Search servers</div><div class="btn">${ic('arrow')}Direct connect</div><div class="btn w">${ic('plus')}Server</div></div>
  <div class="glass in" style="left:32px;top:120px;width:900px;height:928px;padding:18px">
   ${[['s_luckysmp','luckysmp.net','Lucky Blocks · FFA · Survival','77',23],['s_mythicempire','MythicEmpire','RPG · New season','34',31],['s_smtiers','SMTiers','PvP ranks','112',19]].map((s,i)=>`<div class="rowl tile hov ${i?'':'sel'}" style="height:108px;margin-bottom:12px"><img src="${IMG[s[0]]}" style="width:72px;height:72px"><div style="flex:1"><h3>${s[1]}</h3><div class="mute">${s[2]}</div></div><div style="text-align:right"><div style="display:flex;gap:8px;align-items:center;justify-content:flex-end"><span class="dot"></span><b>${s[3]}</b></div><div class="faint" style="font-size:13px">${s[4]} ms</div></div></div>`).join('')}
   <div class="faint" style="margin:18px 4px 10px">Your servers</div>
   ${['Friends SMP','Test server'].map((n,i)=>`<div class="rowl tile hov" style="height:84px;margin-bottom:12px"><div style="width:56px;height:56px;border-radius:9px;background:url(${IMG['w'+(i+2)]}) center/cover"></div><div style="flex:1"><b>${n}</b><div class="mute" style="font-size:14px">${i?'Offline':'3 online'}</div></div></div>`).join('')}</div>
  <div class="glass in2" style="left:948px;top:120px;width:940px;height:928px;padding:10px">
   <div style="height:600px;border-radius:9px;background:url(${IMG.sh_luckysmp}) center/cover"></div>
   <div style="padding:22px 16px"><div style="display:flex;align-items:center;gap:16px"><img src="${IMG.s_luckysmp}" style="width:64px"><div style="flex:1"><h1>luckysmp.net</h1><div class="mute">77 online · 1.21.x · 23 ms</div></div></div>
    <div style="display:flex;gap:12px;margin-top:80px"><div class="btn w" style="flex:1;height:56px;font-size:20px" data-go="loading">${ic('play')}Join</div><div class="btn sq" style="width:56px;height:56px">${ic('star')}</div><div class="btn sq" style="width:56px;height:56px">${ic('pen')}</div></div></div></div>`};

S.worlds={bg:'bg_reef',blur:16,dim:'rgba(6,9,16,.36)',html:()=>`
  <div class="head" style="left:32px"><div class="btn sq" data-go="title">${ic('back')}</div><h1>Worlds</h1><div class="field" style="width:320px">${ic('search')}Search worlds</div><div class="btn w">${ic('plus')}New world</div></div>
  <div style="position:absolute;left:32px;top:120px;width:1360px;display:grid;grid-template-columns:repeat(3,1fr);gap:18px">
   ${['Survival','Creative city','Hardcore','Redstone lab','Island world','With friends'].map((n,i)=>`<div class="glass in" style="position:relative;height:452px;padding:10px;cursor:pointer;animation-delay:${i*.04}s;${i?'':'box-shadow:inset 0 0 0 2px #fff'}"><div style="height:330px;border-radius:9px;background:url(${IMG['w'+((i+1)%8)]}) center/cover"></div><div style="padding:18px 10px"><h2>${n}</h2><div class="mute">${i==2?'Hardcore':'Survival'} · ${i+1} d ago</div></div></div>`).join('')}</div>
  <div class="glass in2" style="left:1412px;top:120px;width:476px;height:928px;padding:22px"><h1>Survival</h1><div class="mute">Last played yesterday</div>
   ${[['Game mode','Survival'],['Difficulty','Normal'],['Version','1.21.11'],['Play time','41 h'],['Size','312 MB']].map(r=>`<div class="rowl tile" style="margin-top:10px;height:56px"><span class="mute" style="margin-right:auto">${r[0]}</span><b>${r[1]}</b></div>`).join('')}
   <div style="position:absolute;left:22px;right:22px;bottom:22px"><div class="btn w" style="width:100%;height:56px;font-size:20px" data-go="loading">${ic('play')}Play</div><div style="display:flex;gap:10px;margin-top:10px"><div class="btn" style="flex:1">${ic('pen')}Edit</div><div class="btn" style="flex:1">${ic('folder')}Backup</div><div class="btn sq">${ic('trash')}</div></div></div></div>`};

S.loading={bg:'bg_end',blur:0,dim:'linear-gradient(180deg,rgba(6,8,14,.15),rgba(6,8,14,.1) 55%,rgba(6,8,14,.65))',html:()=>`
  <img class="mark in" src="${IMG.logo}" style="left:32px;top:32px;width:64px">
  <div class="glass in" style="left:460px;bottom:64px;width:1000px;padding:24px">
   <div style="display:flex;align-items:center;gap:18px"><img src="${IMG.s_luckysmp}" style="width:64px"><div style="flex:1"><h2>Connecting to luckysmp.net</h2><div class="mute">Loading world</div></div><div class="gab" style="font-size:40px">64%</div><div class="btn" data-go="title">Cancel</div></div>
   <div class="bar" style="height:8px;margin-top:20px"><i style="width:64%"></i></div></div>
  <div class="glass in3" style="right:32px;top:32px;padding:14px 18px" ><span class="kbd">R-Shift</span>&nbsp; opens the Velo menu in game</div>`};

S.setup={bg:'bg_snow',blur:5,dim:'linear-gradient(270deg,rgba(6,8,14,.45),rgba(6,8,14,.05) 60%)',html:()=>`
  ${player({x:460,y:440,u:22,yaw:6,cape:'cl_velo_neon',id:'guide'})}
  <div class="glass in" style="left:900px;top:90px;width:940px;height:900px;padding:36px">
   <div style="display:flex;gap:8px">${[1,1,0,0].map((d,i)=>`<i style="height:5px;flex:1;border-radius:3px;background:${d?'#fff':'rgba(255,255,255,.18)'}"></i>`).join('')}</div>
   <div class="mute" style="margin-top:26px">Step 2 of 4</div><h1 style="font-size:44px">Which menus do you want?</h1>
   <div style="display:flex;gap:10px;margin:20px 0 8px"><div class="btn s" data-all="0">All Velo</div><div class="btn s" data-all="1">All vanilla</div></div>
   ${[['Title screen','The first thing after launch',0],['Pause menu','When you press Esc',0],['Worlds & servers','Pick and join',0],['Loading screens','Start, connect, world change',0],['Settings','Options and controls',1],['Create world','Make a new world',1]].map(r=>`<div class="rowl tile" style="margin-top:10px;height:78px"><div style="margin-right:auto"><b>${r[0]}</b><div class="mute" style="font-size:14px">${r[1]}</div></div>${seg(['Velo','Vanilla'],r[2])}</div>`).join('')}
   <div style="position:absolute;left:36px;right:36px;bottom:30px;display:flex"><div class="btn" data-go="title">${ic('back')}Back</div><div class="btn w" style="margin-left:auto;width:200px" data-go="title">Next${ic('arrow')}</div></div></div>`};

/* ---------- router ---------- */
const ORDER=['title','pause','mods','module','hud','keys','locker','store','coins','friends','map','clips','content','options','servers','worlds','loading','setup'];
let cur=null,last=null;
function segs(){$$('[data-seg]').forEach(s=>{const on=$('span.on',s),i=$('i',s);if(on){i.style.left=on.offsetLeft+'px';i.style.width=on.offsetWidth+'px'}})}
function go(id){
  if(!S[id])id='title';if(id==cur)return;
  const s=S[id],dir=ORDER.indexOf(id)>=ORDER.indexOf(cur||id)?1:-1;
  const prevDock=$('#dock .on');last=prevDock?prevDock.dataset.go:null;
  const bg=$('#bg'),old=bg.lastElementChild;
  if(!old||old.dataset.k!=s.bg){const d=document.createElement('div');d.dataset.k=s.bg;d.style.cssText=bgi(s.bg)+(old?';opacity:0':'');bg.append(d);d.offsetWidth;d.style.opacity=1;if(old)setTimeout(()=>old.remove(),600)}
  const top=bg.lastElementChild;top.style.filter=s.blur?`blur(${s.blur}px)`:'none';top.style.transform=s.blur?'scale(1.06)':'none';
  $('#shade').style.background=s.dim;
  cur=id;
  const v=$('#view');v.style.setProperty('--from',(dir*26)+'px');const h=s.html();v.innerHTML=`<div class="scr ${h.includes('id="dock"')?'rs':''}">${h}</div>`;
  segs();
  const d=$('#dock i');if(d){d.offsetWidth;d.style.top=top_(S[id]&&$('#dock a.on').dataset.go)+'px'}
  history.replaceState(null,'','#'+id+(still?'&still':''));
}
document.addEventListener('click',e=>{
  const q=s=>e.target.closest(s);
  if(q('[data-tg]')){const t=q('[data-tg]');t.classList.toggle('on');const c=t.closest('.card');if(c){c.classList.toggle('on');$('.pic .gab',c).style.opacity=c.classList.contains('on')?1:.38}return}
  const sw=q('[data-acc]');if(sw){acc=sw.dataset.acc;document.documentElement.style.setProperty('--acc',acc);$$('[data-acc]').forEach(x=>x.classList.toggle('on',x==sw));return}
  const sp=q('[data-seg] span');if(sp){$$('span',sp.parentNode).forEach(x=>x.classList.toggle('on',x==sp));return segs()}
  if(q('[data-all]')){const n=+q('[data-all]').dataset.all;$$('.scr [data-seg]').forEach(s=>$$('span',s).forEach((x,i)=>x.classList.toggle('on',i==n)));return segs()}
  const cp=q('[data-cape]');if(cp){$$('[data-cape]').forEach(x=>x.classList.toggle('sel',x==cp));$('#lock').innerHTML=player({x:380,y:480,u:18,yaw:155,cape:cp.dataset.cape});return}
  const pt=q('[data-pet]');if(pt){ // the old pet leaves before the new one arrives
    $$('[data-pet]').forEach(x=>x.classList.toggle('sel',x==pt));const p=$('#pet');p.style.transform='translateY(40px) scale(.4)';p.style.opacity=0;
    return setTimeout(()=>{$('img',p).src=IMG[pt.dataset.pet];p.style.transform='';p.style.opacity=1},280)}
  const g=q('[data-go]');if(g)go(g.dataset.go);
});
addEventListener('keydown',e=>{if(e.key=='Escape')go(cur=='title'?'title':'pause');if(e.code=='ShiftRight')go('mods');
  if(e.key=='ArrowRight'||e.key=='ArrowLeft')go(ORDER[(ORDER.indexOf(cur)+(e.key=='ArrowRight'?1:ORDER.length-1))%ORDER.length])});
function fit(){const st=$('#stage'),k=Math.min(innerWidth/1920,innerHeight/1080);st.dataset.k=k;st.style.transform=`translate(${(innerWidth-1920*k)/2}px,${(innerHeight-1080*k)/2}px) scale(${k})`}
addEventListener('resize',fit);fit();
document.fonts.ready.then(()=>{go(location.hash.slice(1).split('&')[0]||'title')});
addEventListener('hashchange',()=>go(location.hash.slice(1).split('&')[0]));
