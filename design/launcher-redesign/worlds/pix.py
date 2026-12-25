"""Pixel tools. Canvas 424x267 (visible: x 34..390, 12 px parallax margin each side). No anti-aliasing anywhere. Light comes from one side only."""
from PIL import Image, ImageDraw
import random, math, os, json
W,H=424,267
OUT=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../assets/')
def rgb(c): return tuple(int(c[i:i+2],16) for i in(1,3,5))+(255,)
class L:
    def __init__(s,w=W,h=H): s.im=Image.new('RGBA',(w,h)); s.d=ImageDraw.Draw(s.im); s.d.fontmode='1'; s.w,s.h=w,h
    def r(s,x,y,w,h,c): s.d.rectangle((x,y,x+w-1,y+h-1),fill=rgb(c)); return s
    def p(s,x,y,c):
        if 0<=x<s.w and 0<=y<s.h: s.im.putpixel((int(x),int(y)),rgb(c))
    def poly(s,pts,c): s.d.polygon([(round(a),round(b)) for a,b in pts],fill=rgb(c))
    def disc(s,x,y,r,c): s.d.ellipse((x-r,y-r,x+r,y+r),fill=rgb(c))
    def on(s,x,y): return 0<=x<s.w and 0<=y<s.h and s.im.getpixel((int(x),int(y)))[3]>0
def bands(l,cols,ys,dither=3):
    """sky: flat bands, only a short checker seam between two bands"""
    ys=[0]+ys+[l.h]
    for i,c in enumerate(cols): l.r(0,ys[i],l.w,ys[i+1]-ys[i],c)
    R=random.Random(len(cols)*7+ys[1])
    for i in range(1,len(cols)):                      # broken streaks of the next colour, denser towards the seam
        for k in range(dither*2):
            x=R.randint(0,8); y=ys[i]-dither*2+k
            while x<l.w:
                n=R.randint(3,5+k*4); l.r(x,y,n,1,cols[i]); x+=n+R.randint(6,60//(k+1)+10)
def ridge(pts,rough=3,seed=1,step=1):
    """pts [(x,y)] peaks+valleys -> list y per x, jagged like hand drawn rock (steps of 2-5 px, no sine)"""
    R=random.Random(seed); ys=[]; 
    for (x0,y0),(x1,y1) in zip(pts,pts[1:]):
        n=x1-x0; 
        for i in range(n): ys.append(y0+(y1-y0)*i/n)
    ys.append(pts[-1][1]); out=[];i=0;off=0
    while i<len(ys):
        run=R.randint(2,5); off=R.uniform(-rough,rough)*.6
        for k in range(run):
            if i<len(ys): out.append(int(round(ys[i]+off))); i+=1
    return out
def fill(l,ys,c,x0=0):
    for x,y in enumerate(ys): l.r(x0+x,y,1,l.h-y,c)
def mountain(l,pts,cols,light=-1,rough=2,seed=1,snow=None,snowline=0,foot=None):
    """cols=(lit,mid,shade[,deep]). Each peak gets a wandering spine: lit face on the light side, shade on the other, plus loose rock clusters."""
    R=random.Random(seed); ys=ridge(pts,rough,seed); x0=pts[0][0]; foot=foot or l.h
    lit,mid,shade=cols[:3]; deep=cols[3] if len(cols)>3 else shade
    for x,y in enumerate(ys): l.r(x0+x,y,1,foot-y,mid)
    peaks=[i for i in range(1,len(pts)-1) if pts[i][1]<pts[i-1][1] and pts[i][1]<=pts[i+1][1]]
    for i in peaks:
        px,py=pts[i]; lx=pts[i-1][0]; rx=pts[i+1][0]; sx=px; y=ys[px-x0]
        a=(px-lx)/(max(1,pts[i-1][1]-py)); b=(rx-px)/(max(1,pts[i+1][1]-py)); edgeR=px; seg=0;dirx=0
        depth=max(pts[i-1][1],pts[i+1][1])-py+18
        while y<min(foot,py+depth):
            if seg<=0: seg=R.randint(3,8); dirx=R.choice([-1,0,1,1]) if light<0 else R.choice([-1,-1,0,1])
            seg-=1; sx+=dirx*(R.random()<.7); t=y-py
            r1=int(px+b*t)+2; l1=int(px-a*t)-2
            s0,s1=(sx,r1) if light<0 else (l1,sx); jag=R.randint(-1,2)
            for x in range(int(s0),int(s1)):
                if l.on(x,y) and ys[min(len(ys)-1,max(0,x-x0))]<=y and x0<=x<x0+len(ys): l.p(x,y,shade)
            w=max(2,int((sx-l1 if light<0 else r1-sx)*.34))+jag
            for x in (range(int(sx)-w,int(sx)) if light<0 else range(int(sx),int(sx)+w)):
                if x0<=x<x0+len(ys) and ys[x-x0]<=y: l.p(x,y,lit)
            y+=1
        # gullies: short slanted strokes that follow the slope
        for _ in range(int(depth*.45)):
            gy=py+R.randint(6,max(7,int(depth))); t=gy-py; gx=R.randint(int(px-a*t),int(px+b*t)); n=R.randint(3,9); side=1 if gx>px else -1
            c=(deep if (side>0)==(light<0) else (mid if R.random()<.5 else shade))
            for k in range(n):
                xx=gx+side*(k//2); yy=gy+k
                if l.on(xx,yy) and yy<foot and x0<=xx<x0+len(ys) and yy>ys[xx-x0]+1: l.p(xx,yy,c); l.p(xx+1,yy,c) if k%3 else None
        if snow:
            for x in range(max(x0,lx),min(x0+len(ys),rx)):
                y0=ys[x-x0]; lim=py+snowline+((x*7)%5)*2-int(abs(x-px)*.15)
                for yy in range(y0,min(lim,foot)):
                    c=l.im.getpixel((x,yy))[:3]; l.p(x,yy,snow[1] if c in(rgb(shade)[:3],rgb(deep)[:3]) else snow[0])
    return ys
def cumulus(l,x,y,w,cols,light=-1,seed=1,flat=True):
    """cols=(top light, body, shade). Billows from overlapping discs, flat base, light from one side."""
    R=random.Random(seed); n=max(3,w//9); bl=[]
    for i in range(n):
        t=(i+.5)/n; r=(math.sin(t*math.pi)**.8)*w*.17*R.uniform(.75,1.2)+3; bl.append((x+t*w,y-r*.55-R.uniform(0,w*.05),r))
    t=L(l.w,l.h)
    for a,b,r in bl: t.disc(a,b,r,cols[2])
    for a,b,r in bl: t.disc(a+light*r*.18,b-r*.2,r*.82,cols[1])
    for a,b,r in bl: t.disc(a+light*r*.34,b-r*.42,r*.52,cols[0])
    if flat: ImageDraw.Draw(t.im).rectangle((0,y+2,l.w,l.h),fill=(0,0,0,0))
    # loose edge pixels + ragged base
    for k in range(w//3):
        xx=int(x+R.random()*w); ln=R.randint(3,9)
        if t.on(xx,y): t.r(xx,y+R.randint(1,3),ln,1,cols[2])
    l.im.alpha_composite(t.im)
def strips(l,x,y,w,c,seed=1,n=4):
    """long thin evening clouds"""
    R=random.Random(seed)
    for k in range(n): ww=int(w*R.uniform(.35,1)); l.r(x+R.randint(0,max(1,w-ww)),y+k*2,ww,2 if k%2 else 1,c)
def pine(l,x,y,h,cols,light=-1,seed=0,snow=None):
    """cols=(lit,body,dark). Drooping tiers with uneven branch tips."""
    R=random.Random(seed*131+x); l.r(x,y-3,2 if h>22 else 1,4,cols[2]); yy=y-h; w=1; tier=max(3,h//7); k=0
    while yy<y-2:
        prog=(yy-(y-h))/h; base=1+prog*h*.27; f=(k%tier)/tier; ww=base*(.55+.6*f)
        a=int(ww+R.choice([0,0,1])); b=int(ww+R.choice([0,0,1]))
        l.r(x-a,yy,a+b+1,1,cols[1])
        if light<0: l.r(x-a,yy,max(1,int(a*.6)),1,cols[0] if f<.7 else cols[1]); l.r(x+max(1,int(b*.4)),yy,max(1,b-int(b*.4)),1,cols[2])
        else: l.r(x+max(0,b-int(b*.6)),yy,max(1,int(b*.6)),1,cols[0] if f<.7 else cols[1]); l.r(x-a,yy,max(1,int(a*.6)),1,cols[2])
        if f>.8: l.p(x-a-1,yy+1,cols[2]); l.p(x+b+1,yy+1,cols[2])
        if snow and f<.45: l.r(x-a,yy,a+b+1 if f<.2 else a+1,1,snow)
        yy+=1;k+=1
def tufts(l,ys,cols,x0=0,seed=1,dens=.5,skip=None,h=(2,6)):
    R=random.Random(seed); x=x0
    while x<min(l.w,x0+len(ys)):
        if R.random()<dens and not(skip and skip[0]<x<skip[1]):
            y=ys[x-x0]; n=R.randint(*h); c=R.choice(cols)
            for k in range(n): l.p(x+(k//3)*R.choice([-1,1,0]),y-k,c)
        x+=R.randint(1,3)
def ground(l,y,cols,seed=3,edge=26,rise=10):
    """Home ledge: flat in the middle (character stands at x~203,y), rising a little to both sides. cols=(edge light, top, body, dark, speck)"""
    R=random.Random(seed); ys=[]; cur=y
    for x in range(l.w):
        d=abs(x-206); t=max(0,(d-105)/107); tgt=y-int(rise*t*t*1.6)
        if x%R.choice([4,5,7])==0: cur=tgt+(R.choice([0,0,-1]) if d>60 else 0)
        ys.append(cur)
    for x,yy in enumerate(ys):
        l.r(x,yy,1,l.h-yy,cols[2]); l.r(x,yy,1,1,cols[0]); l.r(x,yy+1,1,2+((x*5)%7==0)*2+((x//3)%4==0),cols[1])
    for _ in range(120):
        x=R.randint(0,l.w); yy=ys[min(x,l.w-1)]+R.randint(8,70); w=R.randint(3,11); l.r(x,yy,w,R.choice([1,2]),cols[3] if R.random()<.7 else cols[4])
    return ys
def save(key,layers,fx):
    """layers: dict sky,cloud(any width, wraps),far,mid,near,ground -> assets/w_<key>_<n>.png ; fx json -> worlds/<key>.json ; preview -> /tmp/redesign/w_<key>.png (1068x801, what Home shows)"""
    pv=Image.new('RGBA',(W,H)); names=[]
    for n in('sky','cloud','far','mid','near','ground'):
        if n not in layers: continue
        im=layers[n].im; q=im.quantize(48,method=2,dither=0) if n=='sky' else im
        q.save(OUT+f'w_{key}_{n}.png',optimize=True); pv.alpha_composite(im.crop((0,0,W,H))); names.append(n)
    json.dump(dict(layers=names,**fx),open(os.path.join(os.path.dirname(os.path.abspath(__file__)),key+'.json'),'w'))
    c=len(set(pv.convert('RGB').getdata())); p=pv.crop((34,0,390,267)).resize((1068,801),0); p.save(f'/tmp/redesign/w_{key}.png'); print(key,c,'colours')
