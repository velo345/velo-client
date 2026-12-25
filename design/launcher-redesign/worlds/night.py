from alpine import *
sky=L(); bands(sky,['#070b1c','#0b1230','#111c44','#192a5a','#24406f','#355a86'],[34,66,98,124,142])
R=random.Random(11)
for i in range(74): sky.p(R.randint(0,W),int(R.random()**1.4*112),['#5f7fae','#3d5786','#d8ecf6'][0 if i%5 else 2] if i%3 else '#3d5786')
MX,MY=112,70
sky.disc(MX,MY,40,'#15234e'); sky.disc(MX,MY,33,'#22386b')           # two flat halo rings
sky.disc(MX,MY,27,'#a9c6dc'); sky.disc(MX-1,MY-1,26,'#d8ecf6'); sky.disc(MX-4,MY-4,20,'#f2fbff')
def mare(pts,c):                                                     # grey seas = joined discs
    for x,y,r in pts: sky.disc(MX+x,MY+y,r,c)
mare([(-9,-9,6),(-3,-12,4),(-13,-3,4),(-6,-5,4)],'#c0d8e8'); mare([(8,3,6),(13,8,4),(4,8,4)],'#a9c6dc'); mare([(9,4,3),(12,8,2)],'#8fb0cb')
for x,y,r in((-10,10,4),(9,-13,3),(-1,17,3),(18,-4,2),(-19,3,2)):   # craters: shadow left wall, lit right rim
    sky.disc(MX+x,MY+y,r,'#8fb0cb'); sky.disc(MX+x+1,MY+y+1,r-1,'#c0d8e8')
cloud=L(848); C=('#6f93b8','#36527f','#22386b')
for q in(-424,0,424,848):
    lens(cloud,84+q,83,112,8,C,3); lens(cloud,40+q,92,66,5,C,5)
    lens(cloud,232+q,44,128,8,('#4a6a97','#263d6e','#1a2b58'),7); lens(cloud,296+q,55,84,5,('#4a6a97','#263d6e','#1a2b58'),9)
    lens(cloud,372+q,84,78,6,C,12); lens(cloud,8+q,28,70,5,('#36527f','#1f3261','#15234e'),14)
SN=('#cfe6f2','#8db0cd','#48689a'); RK=('#3a5686','#22355f','#1a2a50')
far=L()
B=dict(snow=('#7f9fc0','#5f7fa8','#3a5686'),rock=('#304a78','#263c68','#22355f'))
for x,y,a,b,s in((30,122,1.5,1.4,2),(196,112,1.3,1.4,4),(382,104,1.4,1.4,6)): peak(far,x,y,a,b,166,seed=s,line=.5,**B)
peak(far,318,94,.95,1.0,168,SN,RK,seed=21,line=.5,ribs=((.35,.15),(.7,.4)),sl=[(.3,9)],sr=[(.22,10),(.6,8)])
peak(far,352,114,1.0,1.2,168,SN,RK,seed=25,line=.45,ribs=((.5,.2),),sr=[(.4,8)])
peak(far,146,120,1.1,1.2,168,SN,RK,seed=17,line=.5,ribs=((.45,.25),),sr=[(.4,7)])
peak(far,244,72,.8,.9,170,SN,RK,seed=8,line=.55,ribs=((.28,.1),(.55,.3),(.8,.5)),lean=.12,sl=[(.24,8),(.58,12)],sr=[(.36,14),(.7,8)])
peak(far,78,108,.85,1.0,168,SN,RK,seed=13,line=.55,ribs=((.4,.2),(.72,.4)),lean=.1,sl=[(.45,8)],sr=[(.28,12),(.66,9)])
far.r(0,158,W,40,'#2a4470')                                          # valley mist
R=random.Random(5)
for k in range(5):
    x=0
    while x<W: n=R.randint(8,34); far.r(x,157-k,n,1,'#2a4470'); x+=n+R.randint(4,8+k*14)
mid=L()
def spur(pts,c,edge,seed):                                           # wooded hill with a fine tree-top edge
    ys=ridge(pts,.6,seed)
    for i,y in enumerate(ys):
        x=pts[0][0]+i; h=[0,1,3,1,0,2,4,2,1,0,1,3,2][(x*7//9)%13]; mid.r(x,y-h,1,H-y+h,c)
        if h>=2: mid.p(x,y-h,edge)
mid.r(0,160,W,40,'#1f3260')
spur([(0,146),(60,154),(104,162),(126,170),(146,194)],'#182848','#2f4a78',6)
spur([(172,196),(188,180),(206,168),(250,160),(300,152),(424,140)],'#182848','#2f4a78',4)
def cx(y):
    P=[(158,214,2),(161,186,3),(164,146,5),(167,128,7),(171,142,10),(175,164,13),(179,160,19),(184,128,28),(192,92,44)]
    for (y0,x0,w0),(y1,x1,w1) in zip(P,P[1:]):
        if y0<=y<=y1: t=(y-y0)/(y1-y0); s=t*t*(3-2*t); return x0+(x1-x0)*s,w0+(w1-w0)*t
for y in range(158,193):
    c,w=cx(y); mid.r(int(c-w)-1,y,int(2*w)+3,1,'#0f1a38'); mid.r(int(c-w),y,int(2*w),1,'#3f628f')
R=random.Random(3)
for y in range(160,192):
    c,w=cx(y)
    for _ in range(2): 
        n=R.randint(3,max(4,int(w*.5))); x=R.randint(int(c-w)+1,max(int(c-w)+2,int(c+w)-n-1)); mid.r(x,y,n,1,R.choice(['#2c4a78','#5b82ab']))
    if y%2==0 or y<172:
        n=int(w*R.uniform(.5,.95)); x=max(int(c-w)+2,min(int(c+w)-n-2,int(118-n/2+R.randint(-5,5)))); mid.r(x,y,n,1,'#d8ecf6' if abs(x+n/2-118)<22 else '#8db0cd')
spur([(208,192),(240,182),(300,172),(424,158)],'#111d3b','#22386b',9)
near=L(); P=('#1c3158','#0f1b38','#080f22')
ys=ridge([(0,168),(48,178),(92,190),(130,200),(270,200),(330,188),(380,176),(424,168)],1,3); fill(near,ys,'#0b142b')
for x,y in enumerate(ys): near.r(x,y,1,1,'#2a4470')
for i,(x,h) in enumerate([(86,20),(75,36),(20,88),(61,62),(43,106)]): fir(near,x,ys[x]+4,h,P,seed=i,wide=.18)
for i,(x,h) in enumerate([(330,18),(342,34),(404,90),(357,62),(381,122)]): fir(near,x,ys[x]+4,h,P,seed=20+i,wide=.18)
gr=L(); g=ground(gr,190,('#4a6a97','#1c3158','#0a1126','#101a36','#070c1c'))
tufts(gr,g,['#4a6a97','#2a4470','#1c3158'],seed=4,dens=.5,skip=(140,270))
save('night',dict(sky=sky,cloud=cloud,far=far,mid=mid,near=near,ground=gr),dict(shimmer=[92,168,60,20],shimmerCol='#f2fbff',stars='#d8ecf6',mote=None,star=True))
