from pix import *
def leaves(l,cx,cy,rx,ry,cols,seed=1,size=3):
    """one crown clump: overlapping leaf dabs, tone from the position on the ball (light from the upper left). cols dark -> light"""
    R=random.Random(seed*977+int(cx)); n=len(cols); d=[]; y=-ry
    while y<=ry:
        x=-rx+R.uniform(0,size)
        while x<=rx:
            u,v=x/rx,y/ry
            if u*u+v*v<=1+R.uniform(-.12,.1): d.append((x,y))
            x+=size*1.15
        y+=size*.72
    for x,y in d: l.disc(cx+x+1,cy+y+2,size*.62,cols[0])
    for x,y in d:
        t=.55-(x/rx*.3+y/ry*.46)+R.uniform(-.09,.09); k=max(0,min(n-1,int(t*n)))
        a,b=int(cx+x),int(cy+y); w=size+R.choice([0,1])
        l.r(a-w//2,b-1,w,size-1,cols[k]); l.r(a-w//2+1,b-2,max(1,w-2),1,cols[k]); l.r(a-w//2+1,b+size-2,max(1,w-1),1,cols[max(0,k-1)])
def canopy(l,pts,cols,seed=1,w=(7,13),foot=200):
    """hazy forest edge: round tree tops in a row, lit from the left. cols=(lit,body)"""
    R=random.Random(seed); ys=ridge(pts,1,seed); fill(l,[y+4 for y in ys],cols[1],pts[0][0]); x=pts[0][0]
    while x<pts[-1][0]:
        q=R.randint(*w); y=ys[min(len(ys)-1,x-pts[0][0])]-R.randint(0,q//3); r=q//2+1
        l.d.ellipse((x-r,y-r+2,x+r,y+r+6),fill=rgb(cols[1])); l.d.ellipse((x-r+1,y-r+3,x+r//3,y+1),fill=rgb(cols[0]))
        l.r(x-r+2,y+1,r,1,cols[1]); x+=int(q*.8)
    return ys
S='#1b4a50 #26605f #3b776f #5b9180 #86ad97 #b3cbae #dbe3c4'.split()
sky=L(); bands(sky,S,[34,66,94,116,134,150])
cloud=L(848)
for q in(0,424):
    cumulus(cloud,150+q,74,84,('#a9c9ae','#6a9c8b','#47807a'),seed=5)
    cumulus(cloud,276+q,50,104,('#86ad97','#518879','#3b776f'),seed=14)
    cumulus(cloud,24+q,56,70,('#86ad97','#518879','#3b776f'),seed=21)
    strips(cloud,196+q,92,110,'#86ad97',5,3); strips(cloud,60+q,100,120,'#86ad97',9,3)
far=L(); mountain(far,[(0,140),(40,118),(92,142),(150,104),(178,120),(196,112),(262,148),(330,100),(424,140)],('#9dbfa5','#7ea898','#6b9a8d','#618f84'),seed=6,rough=1,foot=200)
for x in range(W): far.r(x,146+(x//9*5)%3,1,54,'#a4c3a8')              # valley haze
canopy(far,[(0,150),(70,152),(140,158),(200,150),(262,146),(424,140)],('#7ba793','#64968a'),4,(6,10))
mid=L(); canopy(mid,[(0,150),(60,158),(120,168),(170,168),(214,160),(262,146),(424,130)],('#4d8778','#397267'),7,(9,15))
canopy(mid,[(0,158),(60,170),(110,177),(170,178),(224,172),(262,150),(424,140)],('#2f6a5a','#24564f'),11,(11,19))
# --- cliff: three terraces, front one last
RK=('#6f9280','#4d6f66','#365650','#24403e'); MO=('#8fb765','#568a4e','#2f6344')
def terrace(l,x0,x1,top,foot,seed,slope=.22):
    """natural rock: tall uneven facets, each with a lit left plane and a shaded right plane; ragged leaning flank; moss hangs over the lip"""
    R=random.Random(seed); pts=[]; y=top(x0)-6
    while y<foot+20:
        x=x0-20+R.randint(0,14)
        while x<x1+20: pts.append((x,y+R.randint(-9,9),R.randint(-3,4),R.choice([0,0,0,1,1,-1]))); x+=R.randint(11,23)
        y+=R.randint(17,24)
    tops=[]; t=top(x0)+3
    for x in range(x0,x1):
        if x%R.choice([3,5,6])==0: t=top(x)+R.choice([-1,0,0,1,2])
        tops.append(t if x>x0+3 else t+3-(x-x0))
    def cell(x,y): return min(range(len(pts)),key=lambda i:abs(pts[i][0]-x+(y-pts[i][1])*.22)*1.25+abs(pts[i][1]-y)*.62)
    lean=0; own={}
    for y in range(min(tops),foot):
        if (y%R.choice([4,6,7]))==0: lean=R.randint(-1,1)
        for x in range(int(x0-(y-top(x0))*slope)+lean,x1):
            if x>=x0 and y<tops[x-x0]: continue
            own[x,y]=cell(x,y)
    for (x,y),i in own.items():
        px,py,off,tone=pts[i]; d=x-px+(y-py)*.3-off+((y//3)%3); k=1 if d<1 else 2
        far_=x>318+(y//5*7)%9                           # away from the falls the wall sinks into shade
        if d<-3 and tone>=0 and not far_: k=0
        if tone<0 and k<3: k+=1
        if own.get((x,y+1),i)!=i and own.get((x,y-1),i)==i: k=3
        elif own.get((x+1,y),i)!=i: k=3
        elif own.get((x,y-1),i)!=i and tone>0: k=1 if far_ else 0
        l.p(x,y,RK[min(3,k)])
    for x in range(x0,x1):                              # moss cap with tongues
        t=tops[x-x0]; f=(x-x0)*.23+seed; n=3+int((7 if x>300 else 4)*max(0,math.sin(f*2.1)+math.sin(f*3.7)*.6))+(x*7%3==0)
        l.r(x,t-1,1,n,MO[1]); l.r(x,t+n-2,1,2,MO[2]); l.r(x,t-2,1,1+(x%4==0),MO[0])
        if n>6: l.r(x,t,1,2,MO[0])
near=L()
for x,y,rx,ry in((296,86,17,13),(424,66,24,22),(330,80,24,18),(394,70,26,20),(362,74,25,20)): leaves(near,x,y,rx,ry,('#174338','#24564f','#2f6a5a','#4d8778'),3,4)
terrace(near,248,424,lambda x:100 if x<284 else 94 if x<330 else 88,196,2)
terrace(near,234,312,lambda x:128 if x<284 else 122,196,5)
terrace(near,222,296,lambda x:153,196,9)
def water(x,y,w,h,s):
    R=random.Random(s); near.r(x-1,y,w+2,h,RK[3]); near.r(x,y,w,h,'#9fd0bf')
    for q in range(w):
        yy=y
        while yy<y+h:
            n=R.randint(4,12); near.r(x+q,yy,1,min(n,y+h-yy),R.choice(['#e8f3dd','#c5e4cf','#9fd0bf','#6fae a5'.replace(' ','')])); yy+=n
    near.r(x+w-2,y,2,h,'#6faea5'); near.r(x,y-1,w,2,'#e8f3dd')
def foam(x,y,w):
    if y<170:                                           # spray cushion: uneven lumps, no slab
        for q,(o,r) in enumerate(((3,2),(8,3),(13,2),(w-4,2))): near.disc(x+o,y,r,'#c5e4cf'); near.disc(x+o-1,y-1,r-1,'#e8f3dd')
        return
    near.r(x,y,w,3,'#c5e4cf'); near.r(x+2,y-1,w-4,1,'#e8f3dd'); [near.r(x+q,y-1-(q*5%3),3,3,'#e8f3dd') for q in range(1,w-2,4)]
water(264,98,10,30,1); foam(260,126,18); water(262,129,14,24,2); foam(257,151,23); water(262,154,14,22,3)
# pond
P=L(); P.d.polygon([(126,194),(140,181),(168,176),(222,174),(300,175),(334,182),(346,194)],fill=rgb('#2f6f6b')); near.im.alpha_composite(P.im)
R=random.Random(3)
for _ in range(46):
    x=R.randint(140,310); y=R.randint(177,190); w=R.randint(5,24); near.r(x,y,w,1,R.choice(['#24564f','#24564f','#4d8778','#86ad97']))
near.r(146,180,60,1,'#b3cbae'); near.r(178,183,42,1,'#b3cbae'); near.r(230,186,54,1,'#9fd0bf')
foam(252,175,34); near.r(244,179,50,1,'#e8f3dd'); near.r(250,181,36,1,'#c5e4cf')
fill(near,ridge([(0,176),(60,180),(118,186),(150,194),(424,196)],1,3),'#174338')
# --- the old tree
BK=('#a08a5c','#6b6545','#40483a','#22302c')
def limb(p,w0,w1):
    """tapering limb through points, lit left / dark right"""
    seg=[]
    for (a,b),(c,d) in zip(p,p[1:]):
        n=max(abs(c-a),abs(d-b)); seg+=[(a+(c-a)*i/n,b+(d-b)*i/n) for i in range(int(n))]
    for i,(x,y) in enumerate(seg):
        w=w0+(w1-w0)*i/len(seg); near.disc(x,y,w/2,BK[2])
    for i,(x,y) in enumerate(seg):
        w=w0+(w1-w0)*i/len(seg); near.disc(x-w*.12,y-w*.1,w*.33,BK[1])
    for i,(x,y) in enumerate(seg):
        w=w0+(w1-w0)*i/len(seg)
        if w>4: near.r(int(x-w*.42),int(y-w*.1),max(1,int(w*.17)),1,BK[0])
C=('#0f2f2b','#174338','#235c42','#3b7a4a','#669f58','#8fb765')
D=C[:4]
for x,y,rx,ry in((40,62,30,20),(104,58,34,20),(72,40,38,24),(132,84,20,12),(20,86,20,13)): leaves(near,x,y,rx,ry,D[:3],2,4)
for p,a,b in(([(76,186),(73,160),(76,132),(70,104),(72,62)],21,9),([(74,122),(92,102),(112,88),(130,82)],10,4),([(73,132),(54,112),(38,98),(24,86)],10,4),([(71,96),(84,76),(98,60)],7,3)): limb(p,a,b)
for tx,ty,m in((44,190,60),(58,193,64),(98,192,82),(112,191,84)): limb([(m+4,172),(m+(tx-m)*.45,184),(tx,ty)],10,3)
R=random.Random(8)                                       # bark: long broken cracks that follow the trunk
for _ in range(13):
    y=R.randint(112,176); x=R.randint(66,85); n=R.randint(5,13)
    for k in range(n):
        if near.on(x,y+k) and near.im.getpixel((x,y+k))[:3] in [rgb(c)[:3] for c in BK]: near.p(x+(k//6)%2,y+k,BK[3] if x>70 else BK[2])
for x,y,rx,ry in((18,94,20,11),(137,87,16,11),(114,80,17,12),(48,86,20,12),(88,76,20,13),(130,66,17,14),(22,70,21,15),(62,62,22,16),(104,50,22,16),(40,40,23,17),(78,28,24,17)): leaves(near,x,y,rx,ry,C,4,4)
gr=L(); g=ground(gr,190,('#8fb765','#2f6344','#0d2421','#112d29','#091a18'))
tufts(gr,g,['#8fb765','#3b7a4a','#568a4e','#235c42'],seed=4,dens=.6,skip=(150,262))
save('verdant',dict(sky=sky,cloud=cloud,far=far,mid=mid,near=near,ground=gr),dict(fall=[262,99,14,76],fallCol='#f4faea',shimmer=[146,177,160,11],shimmerCol='#dbe3c4',stars=None,mote='leaf',moteCol='#8fb765',aurora=False,star=False))
