from pix import *
# Light: a distant star, upper left. Every form is lit on its left/top and falls to aubergine on the right/below.
S='#100a22 #180e33 #231447 #331b5e #482677 #63358f'.split()
sky=L(); bands(sky,S,[40,78,112,140,164])
R=random.Random(21)
for i in range(64): sky.p(R.randint(0,W),int(R.random()**1.3*150),'#7d62b8' if i%4 else '#e6d6ff')

def streak(l,cx,cy,w,h,cols,slope=-.12,seed=1):
    """nebula: nested flat lens clusters whose ends step in runs, drawn wrapped"""
    R=random.Random(seed)
    for k,c in enumerate(cols):
        ww=w*(1-.27*k); hh=max(1,int(h*(1-.36*k))); oy=cy-k*h*.12; ox=cx-k*w*.05; a=b=0
        for j in range(-hh,hh+1):
            t=1-abs(j)/(hh+1)
            if (j+hh)%2==0: a=R.uniform(-.13,.13); b=R.uniform(-.13,.13)
            hw=ww/2*(t**.75); x0=int(ox-hw*(1+a)-ww*.10*j/hh); x1=int(ox+hw*(1+b)-ww*.10*j/hh)
            for x in range(x0,x1):
                y=int(oy+j+round((x-cx)*slope/2)*2)
                l.p(x%424,y,c); l.p(x%424+424,y,c)
cloud=L(848)
streak(cloud,300,38,230,9,('#231447','#331b5e','#482677'),-.10,3)
streak(cloud,60,128,250,10,('#331b5e','#482677','#63358f'),-.08,5)
streak(cloud,250,142,190,7,('#482677','#63358f'),-.08,9)
streak(cloud,330,166,300,12,('#63358f','#7a48a4'),-.06,17)
streak(cloud,110,176,170,7,('#7a48a4',),-.06,19)
streak(cloud,30,22,120,5,('#231447','#331b5e'),-.10,14)

def planet(l,cx,cy,r,ramp,rc,tilt=-.36,rin=1.32,rout=2.05,sq=.24):
    ca,sa=math.cos(tilt),math.sin(tilt)
    lx,ly,lz=-.62,-.36,.70
    BND=[(-1,0),(-.72,1),(-.5,0),(-.3,1),(-.12,0),(.16,2),(.3,1),(.52,0),(.68,1),(.86,2)]
    def ring(front):
        for y in range(int(cy-r*2),int(cy+r*2)):
            for x in range(int(cx-r*2.2),int(cx+r*2.2)):
                dx,dy=x-cx,y-cy; u=dx*ca+dy*sa; v=(-dx*sa+dy*ca)
                if (v>=0)!=front: continue
                d=math.hypot(u,v/sq)/r
                if not rin<=d<=rout: continue
                f=(d-rin)/(rout-rin)
                if .60<f<.70: continue                           # one clean gap
                c=0 if .18<f<.60 else 1 if f<=.18 else 2
                if not front and .15*r<u<1.28*r: c=3       # planet's shadow falls across the back of the ring
                elif u>r*1.25: c=min(2,c+1)
                l.p(x,y,rc[c])
    ring(False)
    for y in range(cy-r,cy+r+1):
        for x in range(cx-r,cx+r+1):
            dx,dy=(x-cx)/(r+.3),(y-cy)/(r+.3); q=dx*dx+dy*dy
            if q>1: continue
            z=math.sqrt(1-q); li=dx*lx+dy*ly+z*lz
            u=dx*ca+dy*sa; v=-dx*sa+dy*ca; lat=v*.97-z*.24       # bands bow the same way as the ring
            b=[o for t,o in BND if lat>=t] or [0]
            lvl=0 if li>.86 else 1 if li>.62 else 2 if li>.38 else 3 if li>.17 else 4 if li>.04 else 5
            i=lvl+(b[-1] if lvl<4 else 0)
            rv=v+.0; d=math.hypot(u,(v-.17)/sq)                   # ring shadow
            if v-.17>0 and rin<d<rout-.25 and lvl<4: i=max(i+1,4)
            l.p(x,y,ramp[min(i,len(ramp)-1)])
    ring(True)
far=L()
planet(far,110,68,35,('#f3dcff','#d3aaf0','#ab7cd8','#8053b4','#57358a','#2c1850'),('#e2c4fa','#a67fd0','#7a55aa','#2c1850'))

def tooth(l,x0,x1,y,tip,ty,c,seed,pw=.95):
    """one hanging rock: ledged silhouette, a wandering spine splits lit face / shade"""
    lit,mid,sh,dp=c; R=random.Random(seed); n=ty-y; a,b=float(x0),float(x1); sp=x0+(x1-x0)*.46; hold=0
    ea=a; eb=b; j1=0; j2=0
    for k in range(n):
        t=k/n; e=t**pw
        if hold<=0: hold=R.randint(3,7); ea=x0+(tip-x0)*e+R.uniform(-1.2,1.2); eb=x1+(tip+1-x1)*e+R.uniform(-1.2,1.2); j1=R.randint(-1,2)
        hold-=1
        a+=max(-1,min(2.4,ea-a)); b+=max(-2.4,min(1,eb-b))
        if b-a<1: b=a+1
        tgt=a+(b-a)*.5; sp+=max(-1,min(1,(tgt-sp)*.3+R.choice([-1,0,0,1])*.7)); sp=max(a,min(b,sp))
        A,B,P=int(a),int(b)+1,int(sp); w=B-A
        l.r(A,y+k,w,1,mid)
        if P<B: l.r(P,y+k,B-P,1,sh)
        q=B-max(1,int((B-P)*.45))+j1//2
        if w>5 and q<B: l.r(q,y+k,B-q,1,dp)
        g=int((P-A)*(.55-.3*t))+j1
        if t<.72 and g>0 and w>5: l.r(A,y+k,min(g,P-A),1,lit)
def island(l,x0,x1,y,teeth,c,top,seed=1,crest=None):
    """teeth: (left,right,tip x,tip y,power) back to front, wide roots that fuse into one keel. crest: [(x,height)] broad rise of the surface"""
    R=random.Random(seed); prof=[]; x=x0
    while x<x1:                                                    # surface in held runs, corners worn down
        n=min(R.randint(4,11),x1-x); e=min(x-x0,x1-x-n); o=3 if e<2 else 1 if e<7 else R.choice([0,0,1]); h=0
        for (a,p),(b,q) in zip(crest or [],(crest or [])[1:]):
            if a<=x+n/2<b: h=p+(q-p)*(x+n/2-a)/(b-a)
        prof+=[y+o-int(round(h))]*n; x+=n
    pk=max(crest,key=lambda q:q[1])[0] -4 if crest else 0
    for i,x in enumerate(range(x0,x1)):                            # crest: lit flank, wandering spine, shaded flank
        l.r(x,prof[i],1,y+7-prof[i],c[1])
        for yy in range(prof[i],y+7):
            s=pk+(yy-y)//3+(yy//3)%2
            if crest and x>s: l.p(x,yy,c[2])
            elif crest and x<s-14+(yy//4)%3*2: l.p(x,yy,c[0])
    for i,(a,b,t,ty,pw) in enumerate(teeth): tooth(l,a,b,y+4,t,ty,c,seed*17+i,pw)
    for i,x in enumerate(range(x0,x1)):
        yy=prof[i]; k=(x//5*7)%4
        l.r(x,yy+2,1,1+(k==0)+(k==1)*2,top[1]); l.r(x,yy+1,1,1,top[1]); l.r(x,yy,1,1,top[0])
    return prof
FA=('#6f479f','#583689','#472a76','#3d2369')
island(far,212,258,90,[(214,257,240,104,1.7),(234,256,247,113,1.1),(215,243,228,126,1.1)],FA,('#b58fdc','#8259b2'),2)
MI=('#6a3f95','#4c2a78','#361c5c','#291447')
mid=L()
island(mid,268,382,88,[(270,381,318,146,3.2),(346,381,360,140,1.3),(270,300,287,131,1.2),(322,364,344,154,1.25),(280,338,309,176,1.15)],MI,('#d9b6f5','#8f62bd'),5,[(280,0),(300,13),(312,15),(330,7),(362,3),(376,0)])
NE=('#5a3080','#3b1d5f','#281244','#1a0b30')
near=L()
T=('#efd2ff','#9a68c4')
island(near,14,100,134,[(15,99,60,172,3.4),(68,99,81,166,1.3),(16,50,34,176,1.2),(34,86,57,194,1.2)],NE,T,7)
island(near,136,212,121,[(137,211,170,156,3.2),(180,210,192,152,1.3),(137,164,149,158,1.2),(150,194,167,177,1.2)],NE,T,11)
# stone bridge: a single leaning arch grown out of both islands, thick at the roots
for x in range(82,152):
    t=(x-82)/69; yt=134-int(round(13*t+9*math.sin(t*math.pi))); u=abs(t-.5)*2
    yb=yt+7+int(22*u**1.8)+((x//4)%3==0)
    near.r(x,yt,1,yb-yt,NE[1]); d=max(3,(yb-yt)//3)
    near.r(x,yb-d,1,d,NE[3] if t<.5 else NE[2])
    if .1<t<.62: near.r(x,yt+2,1,2,NE[0])
    near.r(x,yt,1,1,T[0]); near.r(x,yt+1,1,1+((x//5)%3==0),T[1])
near.r(96,138,4,5,NE[3])                                        # bury the island's old corner in the arch root
gr=L(); g=ground(gr,190,('#8d5fb8','#3f2163','#150a26','#1d0f33','#0f071c'))
save('end',dict(sky=sky,cloud=cloud,far=far,mid=mid,near=near,ground=gr),dict(shimmer=None,stars='#e6d6ff',mote=None,aurora=False,star=False))
