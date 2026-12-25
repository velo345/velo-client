from pix import *
S='#3f6468 #5f7f7a #8b9a86 #bfae85 #e6be82 #f6d398 #fbe6b8'.split()
sky=L(); bands(sky,S,[30,58,84,106,126,146])
SX,SY=93,143
sky.disc(SX,SY,27,'#fbe6b8'); sky.disc(SX,SY,21,'#fff6dc')
cloud=L(848)
def flat(x,y,w,h,cols,seed):
    """long flat evening cloud: stacked slabs with stepped ends, lit underside (the sun is low)"""
    R=random.Random(seed); a,b=x,x+w
    for k in range(h):
        t=k/max(1,h-1); s=abs(t-.62)*1.25; q=int(s*w*.34)+R.randint(0,5); e=int(s*w*.42)+R.randint(0,7)
        c=cols[0] if t<.4 else cols[1] if t<.75 else cols[2]
        cloud.r(a+q,y+k,max(4,b-e-a-q),1,c)
    for k in range(5): n=R.randint(8,26); cloud.r(R.randint(a,b-n),y+int(h*.4)+R.randint(-1,1),n,1,cols[1]); cloud.r(R.randint(a,b-n),y+int(h*.75)+R.randint(-1,1),n,1,cols[2])
    cloud.r(a-14,y+h+2,w//2,1,cols[2]); cloud.r(b-w//3,y+h+3,w//3+16,1,cols[1])
for q in(0,424):
    flat(150+q,34,150,10,('#5f7f7a','#a89a80','#e6be82'),2)
    flat(20+q,18,96,7,('#4f716f','#8b9a86','#bfae85'),5)
    flat(296+q,66,112,8,('#8b9a86','#d6a874','#f6d398'),7)
    flat(166+q,94,86,6,('#c99a6c','#e6be82','#fbe6b8'),9)
# strata: (thickness, tone shift, overhang); tone picks from the ramp, hard beds stick out
def beds(seed,y0,y1,lo=2,hi=9):
    R=random.Random(seed); out={}; y=y0; hard=False
    while y<y1:
        n=R.choice([lo,lo,lo+1,lo+3,hi,hi+5]); hard=not hard
        for k in range(n): out[y+k]=(hard,k,n)
        y+=n
    return out
def mesa(l,x0,x1,top,foot,cols,seed,split=.6,talus=22,B=None):
    """tableland: flat cap, sheer wall with strata, one hard shadow edge, rubble skirt. cols=(lit,lit2,shade,shade2,cap light)"""
    R=random.Random(seed); B=B or beds(seed,top,foot); sp=x0+(x1-x0)*split; tl=foot-talus; jl=jr=0
    grooves=[R.randint(x0+3,x1-3) for _ in range(max(2,(x1-x0)//11))]
    for y in range(top,foot):
        h,k,n=B[y]
        if k==0: jl=R.randint(0,2)+(0 if h else 2); jr=R.randint(0,2)+(0 if h else 2); sp=min(x1-3,max(x0+4,sp+R.choice([-3,-1,1,3])))
        ex=0 if y<tl else (y-tl)*(1.15+.25*math.sin(seed))
        st=(y-top)*.07; a=int(x0-st+jl-ex); b=int(x1+st-jr+ex); m=int(sp+(ex*.35))+(y//3)%2
        l.r(a,y,b-a,1,cols[0 if h else 1]); 
        if m<b: l.r(m,y,b-m,1,cols[2 if h else 3])
        if k==n-1 and h and y<tl: l.r(a,y,b-a,1,cols[1]); l.r(m,y,max(1,b-m),1,cols[3])
        if y<tl:
            for g in grooves:
                s0=(g*7)%19; s1=s0+14+(g*13)%34
                if s0<y-top<s1 and a<g<b: l.r(g+((y+g)//9)%2,y,2 if y-top<(s0+s1)//2 and g%2 else 1,1,cols[3 if g>=m else 1 if y-top>s1-6 else 2])
        else:
            for g in grooves:
                gx=int(g+(g-(x0+x1)/2)/(x1-x0)*ex*1.7)
                if (y+g)%7<5 and a<gx<b: l.r(gx,y,2,1,cols[3 if gx>=m else 1])
    l.r(x0+1,top,max(2,int(sp-x0)-1),1,cols[4])
    for _ in range(3): q=R.randint(3,12); l.r(R.randint(x0+2,max(x0+3,x1-q-2)),top-1,q,1,cols[1])
far=L()
F=('#d99a68','#cc8a5e','#a87058','#98624f','#f6d398')
mesa(far,150,196,122,176,F,3,.55,20); mesa(far,206,218,112,176,F,8,.5,26); mesa(far,14,44,118,176,F,4,.5,18); mesa(far,392,424,112,176,F,6,.6,20)
far.r(0,170,W,40,'#cc8a5e')
R=random.Random(2)
for _ in range(50): far.r(R.randint(0,W),R.randint(170,182),R.randint(8,30),1,R.choice(['#d99a68','#e6be82','#a87058']))
mid=L()
M=('#cf6f34','#b45728','#6d3026','#5a2521','#f0a35a')
mesa(mid,238,274,92,182,M,12,.55,24)
mesa(mid,296,404,64,184,M,21,.42,30)
fill(mid,ridge([(0,178),(120,180),(210,180),(300,177),(424,174)],1,4),'#a34d28')
R=random.Random(7)
for _ in range(60): x=R.randint(0,W); mid.r(x,R.randint(180,192),R.randint(5,22),1,R.choice(['#b45728','#8a3f26','#cf6f34']))
# dry riverbed: one clean S from the gap between the mesas to the front, dark cut bank on the left, pale sand inside
for y,a,w in((177,214,10),(178,204,20),(179,192,30),(180,181,38),(181,174,42),(182,170,44),(183,169,46),(184,170,50),(185,173,54),(186,177,60),(187,181,67),(188,185,76),(189,188,86),(190,190,96),(191,192,104)):
    mid.r(a-3,y,w+5,1,'#8a3f26'); mid.r(a,y,w,1,'#d99a68'); mid.r(a-1,y,2+(y>182),1,'#6d3026'); mid.r(a+w//4,y,w//2,1,'#e6be82')
for y,x,n in((181,186,14),(184,190,18),(186,204,22),(188,200,16),(188,236,14)): mid.r(x,y,n,1,'#cc8a5e')
near=L()
A=('#8f4229','#74321f','#5a2521','#421a1a'); RIM='#f0a35a'
def arch():
    """backlit natural arch: heavy buttress running out of the picture, span thins to the right, leg leans outward. Sun rim on every edge that sees the sun"""
    B=beds(17,30,200,3,8); R=random.Random(31); o=L(); px={}
    o.poly([(0,74),(14,70),(22,58),(40,55),(50,46),(72,43),(92,49),(108,52),(122,63),(131,78),(138,84),(142,108),(141,132),(147,158),(158,184),(162,200),(0,200)],'#ffffff')
    hole=[(68,200),(62,182),(60,160),(64,138),(63,122),(71,106),(84,96),(97,95),(108,103),(114,118),(119,138),(117,158),(122,178),(126,200)]
    o.d.polygon(hole,fill=(0,0,0,0)); sh=0
    for y in range(30,200):
        h,k,n=B[y]
        if k==0: sh=R.randint(0,1)+(0 if h else 2)
        xs=[x for x in range(W) if o.im.getpixel((x,y))[3]]
        for x in xs:
            e=sh+(1 if h and k==n-1 else 0)
            if x>e and not(62<x<120 and 88<y<102) and not all(o.on(x+q,y) for q in(-e,e)): continue
            px[x,y]=(h,k,n)
    for (x,y),(h,k,n) in px.items():
        yy=min(199,max(30,y+int((x-70)*.05))); h,k,n=B[yy]; c=0 if h else 1        # beds dip a little
        if k==n-1 and h: c=2
        w=(y//6*5)%4
        if x>126+w+max(0,(y-140)*.35) or (x<44+w and y>92+(x%5)): c+=1
        if x>134+w+max(0,(y-130)*.42) or x<37+w//2 and y>70: c+=1
        near.p(x,y,A[min(3,c)])
    for x,y0,n in((52,58,30),(57,84,15),(46,104,42),(53,140,26),(79,48,22),(101,60,18),(118,72,16),(125,96,40),(131,128,34),(49,170,18)):
        for q in range(n):
            xx=x+(q//7)%2+(q//11)
            if (xx,y0+q) in px and (xx+1,y0+q) in px: near.r(xx,y0+q,2 if q<n//2 else 1,1,A[2] if x<118 else A[3])
    for (x,y) in px:
        if (x,y-1) not in px and y<112: near.p(x,y,RIM); (x,y+1) in px and near.p(x,y+1,'#cf6f34')
        if (x+1,y) not in px and x<92 and y>94: near.r(x-2-(y//8)%2,y,3,1,'#cf6f34'); near.p(x,y,'#f6d398')
        if (x-1,y) not in px and 92<x<132 and y>94: near.r(x+1,y,2+(y//7)%2,1,'#cf6f34'); near.p(x,y,'#f6d398')
        if (x,y+1) not in px and y<128 and 58<x<122: near.r(x,y-2,1,2,'#cf6f34'); near.p(x,y,RIM)
arch()
def cactus(x,y,h,arms):
    c=('#a9925a','#4f5a3e','#2f3a30')
    def tube(a,t,w,n): near.r(a,t+1,w,n-1,c[1]); near.r(a+1,t,w-2,1,c[1]); near.r(a+w-max(1,w//3),t+1,max(1,w//3),n-1,c[2]); near.r(a,t+1,1,n-1,c[0]); w>4 and near.r(a+2,t+3,1,n-6,c[2])
    tube(x,y-h,5,h)
    for s,up,n in arms:
        ax=x-6 if s<0 else x+8; near.r(min(ax,x)+1,up+n-3,8,3,c[1]); near.r(min(ax,x)+1,up+n-1,8,1,c[2]); tube(ax,up,3,n)

fill(near,ridge([(0,182),(40,187),(120,193),(300,196),(350,190),(424,178)],1,6),'#421a1a')
cactus(338,196,46,((-1,161,16),(1,167,12))); cactus(368,192,29,((1,170,10),))
gr=L(); g=ground(gr,190,('#d9813f','#74321f','#23100f','#2f1613','#190b0c'),seed=5,rise=7)
tufts(gr,g,['#d9813f','#8f4229','#74321f'],seed=6,dens=.16,skip=(140,268),h=(2,4))
save('ember',dict(sky=sky,cloud=cloud,far=far,mid=mid,near=near,ground=gr),dict(stars=None,mote='ember',moteCol='#f6d398',aurora=False,star=False))
