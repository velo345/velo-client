from alpine import *
sky=L(); bands(sky,['#33405f','#435476','#566a8d','#7486a4','#a59cab','#dba995','#f6c79c'],[30,62,92,114,128,141],3)
cloud=L(848)
for q in(-424,0,424,848):                                            # soft snow clouds, warm belly towards the horizon
    lens(cloud,20+q,30,96,8,('#8c9cb8','#66789a','#4f6284'),3)
    lens(cloud,140+q,92,120,6,('#d9b7ae','#a59cab','#7486a4'),11); lens(cloud,322+q,98,84,6,('#d9b7ae','#a59cab','#7486a4'),13)
for q in(0,424):
    cumulus(cloud,166+q,66,96,('#b3bdd0','#8598b6','#66789a'),seed=8); cumulus(cloud,292+q,44,112,('#8c9cb8','#66789a','#4f6284'),seed=3)
SN=('#fdf3ea','#c9d6e6','#8fa6c6'); RK=('#7d8cab','#566a92','#4b5d84')
far=L()
B=dict(snow=('#d3d3dc','#b3bdd0','#96a7c2'),rock=('#a3b0c8','#8598b6','#7f92b1'))
for x,y,a,b,s,sl in((206,122,1.5,1.6,2,5),(262,112,1.4,1.5,4,8),(336,106,1.3,1.6,6,9),(396,118,1.3,1.4,9,4),(10,116,1.2,1.5,12,6)): peak(far,x,y,a,b,166,seed=s,line=.7,sr=[(.4,sl)],**B)
peak(far,92,44,.62,.74,166,SN,RK,seed=31,line=.72,ribs=((.26,.1),(.5,.26),(.76,.44)),lean=.07,pw=1.04,sl=[(.3,5),(.52,7)],sr=[(.24,7),(.6,9)])
far.r(0,157,W,20,'#b9b3c0')                                          # frozen haze on the far shore
R=random.Random(5)
for k in range(4):
    x=0
    while x<W: n=R.randint(8,30); far.r(x,156-k,n,1,'#b9b3c0'); x+=n+R.randint(4,8+k*16)
for x in range(W):                                                   # far forest line
    h=[1,2,4,2,1,3,5,3,1,0,2,3,1,1][(x*5//7)%14]+int(3*abs(math.sin(x/61))); far.r(x,162-h,1,h+3,'#5f7396')
    if h>4: far.p(x,162-h,'#c9d6e6')
mid=L(); mid.r(0,164,W,40,'#9db2cd')                                 # ice
R=random.Random(9)
for y in range(164,192):                                             # reflections: peak = pale wedge, sky = peach at the far edge
    k=(y-164)/28
    for _ in range(5): mid.r(R.randint(0,W),y,R.randint(8,46),1,'#86a0c0' if R.random()<.35+k*.5 else '#b3bdd0')
    w=int(62*(1-k*.75)); 
    if y%3: mid.r(94-w//2+R.randint(-4,4),y,w,1,'#e9f1f8' if y%2 else '#d3d3dc')
    mid.r(97+R.randint(-2,2),y,int(w*.55),1,'#86a0c0' if y%3 else '#9db2cd')
    if y<172:
        for _ in range(4-(y-164)//3): mid.r(R.randint(140,400),y,R.randint(20,60),1,'#e8c0ab')
def crack(pts,c='#6581a8'):
    for (x0,y0),(x1,y1) in zip(pts,pts[1:]):
        mid.d.line((x0,y0+1,x1,y1+1),fill=rgb('#e9f1f8')); mid.d.line((x0,y0,x1,y1),fill=rgb(c))
crack([(66,190),(86,183),(98,184),(118,176),(140,175),(158,169)]); crack([(98,184),(112,187),(132,186)]); crack([(118,176),(108,171),(92,170)])
crack([(186,190),(212,181),(240,180),(262,173),(286,172)]); crack([(240,180),(262,184),(300,183)])
near=L(); P=('#4a668f','#2f4569','#1f3050'); SW=('#e9f1f8','#93abca')
ys=ridge([(0,164),(40,174),(70,184),(100,196),(300,198),(338,186),(376,175),(424,166)],1,3)
for x,y in enumerate(ys): near.r(x,y,1,H-y,'#6a84ab'); near.r(x,y,1,2+(x//5)%2,'#c9d6e6')
def shade(x,y,n):
    for k in range(3): near.r(x+k*4,y+k,n-k*3,1,'#566f97')
for i,(x,h) in enumerate([(77,24),(20,92),(62,46),(42,104)]): shade(x-2,ys[x]+3,int(h*.4)+8); fir(near,x,ys[x]+4,h,P,seed=i,snow=SW,wide=.22)
for i,(x,h) in enumerate([(338,22),(404,88),(354,50),(380,116)]): shade(x-2,ys[x]+3,int(h*.4)+8); fir(near,x,ys[x]+4,h,P,seed=30+i,snow=SW,wide=.22)
gr=L(); R=random.Random(6); ys=ridge([(0,182),(60,186),(100,190),(312,190),(352,186),(424,180)],.4,7)
for x,y in enumerate(ys): gr.r(x,y,1,H-y,'#24344f')
def drift(y0,amp,c,ph):                                              # long wind-packed swells, one shade each
    for x in range(W):
        e=max(ys[x]+4,round(y0+amp*math.sin(x/47+ph)+amp*.6*math.sin(x/23+ph*2))); gr.r(x,e,1,H-e,c)
for x,y in enumerate(ys): gr.r(x,y,1,H-y,'#7d97bb')
drift(196,1,'#566f97',2); drift(201,2,'#40567c',4); drift(209,3,'#31456a',.6); drift(224,4,'#24344f',3)
for x,y in enumerate(ys): gr.r(x,y,1,1,'#e9f1f8'); gr.r(x,y+1,1,1+(x//6)%2,'#b3bdd0')
for _ in range(26):
    x=R.randint(0,W); y=R.randint(228,262); gr.r(x,y,R.randint(5,16),1,'#2f4569' if R.random()<.6 else '#1f3050')
save('frost',dict(sky=sky,cloud=cloud,far=far,mid=mid,near=near,ground=gr),dict(shimmer=[66,166,58,20],shimmerCol='#fdf3ea',stars=None,mote='snow',moteCol='#e9f1f8'))
