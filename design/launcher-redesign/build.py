#!/usr/bin/env python3
"""python3 build.py [out.html] [--only home,store]: one self-contained file; embeds only assets whose name appears in the sources."""
import base64,glob,json,os,re,sys
R=os.path.dirname(os.path.abspath(__file__)); a=[x for x in sys.argv[1:] if not x.startswith('--')]
only=next((x.split('=')[1].split(',') for x in sys.argv if x.startswith('--only=')),None)
out=a[0] if a else os.path.join(R,'../../.velo/artifacts/velo-launcher-redesign.html')
rd=lambda p:open(os.path.join(R,p),encoding='utf8').read()
order='home profiles servers friends locker store clips news settings'.split()
S=''.join(rd(f'screens/{s}.html') for s in order if (not only or s in only) and os.path.exists(f'{R}/screens/{s}.html'))
src=S+rd('base.js'); M={'webp':'image/webp','png':'image/png','svg':'image/svg+xml'}
T={}
scenes=[]
dyn=set(re.findall(r"['\"`]([a-z]+_)(?:['\"`]|\$\{)",src))   # 'cloak_'+x style lookups embed the ids mentioned anywhere
words=set(re.findall(r'[\w-]+',src))
for f in sorted(glob.glob(R+'/assets/*')):
    n,e=os.path.basename(f).rsplit('.',1); pre,_,rest=n.partition('_')
    if pre=='scene':
        image=base64.b64encode(open(f,'rb').read()).decode()
        scenes.append(f'canvas[data-scene="{rest}"]{{background-image:url(data:{M[e]};base64,{image})}}')
    elif n in words or n in('logo','coin','head_velo','skin_velo') or (rest and pre+'_' in dyn and rest in words) or (n.startswith('auralive_') and n.split('_')[1] in words):
        T[n]=f'data:{M[e]};base64,'+base64.b64encode(open(f,'rb').read()).decode()
F=''.join("@font-face{font-family:'%s';font-weight:%s;src:url(data:font/ttf;base64,%s)}"%(fam,w,base64.b64encode(open(f'{R}/fonts/{f}.ttf','rb').read()).decode()) for fam,w,f in (('Geist',400,'Geist-Regular'),('Geist',500,'Geist-Medium'),('Geist',600,'Geist-SemiBold'),('Archivo SE',800,'ArchivoSemiExpanded-ExtraBold')))
I='<svg class="i" viewBox="0 0 24 24"><path d="%s"/></svg>'
html=f'''<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Velo Launcher redesign</title><style>{F}{rd('base.css')}{''.join(scenes)}</style><script>window.ASSETS={json.dumps(T)}</script><script>{rd('base.js')}</script></head><body>
<div id="fit"><div id="win"><aside id="side"><div id="brand"><img data-a="logo" alt="">Velo</div><nav id="nav"></nav><div id="dock"></div><button id="acct"><img data-a="head_velo" alt=""><span class="c min0"><b style="font-weight:600">Velo2k</b><span class="mute" style="font-size:12px">Velo+</span></span></button></aside>
<main id="main"><header id="bar"><h1></h1><div id="slot"></div><button class="ib" id="find" title="Search (Ctrl K)" data-i="search"></button><button id="coins" title="Velo Coins"><img data-a="coin" alt=""><span class="num"></span></button><button class="ib" id="bell" title="Notifications" data-i="bell"></button><div class="wc"><button class="ib" title="Minimize" data-i="minus"></button><button class="ib" title="Maximize" data-i="max"></button><button class="ib" title="Close" data-i="x"></button></div></header>{S}</main><div id="toasts"></div></div></div></body></html>'''
open(out,'w',encoding='utf8').write(html); print(out,round(len(html)/1e6,1),'MB',len(T),'assets')
