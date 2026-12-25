# small builds made of real blocks -> turntable pictures + material list
import math,json,collections,numpy as np
from PIL import Image
import mesh
W={}
class B(dict):
    def s(b,x,y,z,n): b[(x,y,z)]=n
    def box(b,x0,y0,z0,x1,y1,z1,n):
        for x in range(x0,x1+1):
            for y in range(y0,y1+1):
                for z in range(z0,z1+1): b[(x,y,z)]=n
    def air(b,x0,y0,z0,x1,y1,z1):
        for k in [k for k in b if x0<=k[0]<=x1 and y0<=k[1]<=y1 and z0<=k[2]<=z1]: del b[k]
st=lambda n,f,h='bottom',s='straight':f'{n}_stairs[facing={f},half={h},shape={s},waterlogged=false]'
sl=lambda n,t='bottom':f'{n}_slab[type={t},waterlogged=false]'
lg=lambda n,a='y':f'{n}_log[axis={a}]'
def con(n,**k): d=dict(north='false',south='false',east='false',west='false',waterlogged='false');d.update({a:'true' for a in k});return f'{n}['+','.join(f'{a}={v}' for a,v in d.items())+']'
lf=lambda n:f'{n}_leaves[distance=1,persistent=true,waterlogged=false]'
lan=lambda h='false':f'lantern[hanging={h},waterlogged=false]'
def cottage():
    b=B();b.box(0,0,0,10,0,8,'cobblestone');b.box(0,1,0,10,4,8,'white_terracotta');b.air(1,1,1,9,4,7);b.box(1,0,1,9,0,7,'oak_planks')
    for x in(0,5,10):
        for z in(0,8):b.box(x,1,z,x,4,z,lg('spruce'))
    for z in(0,8):b.box(0,5,z,10,5,z,lg('spruce','x'))
    for x in(0,10):
        b.box(x,5,1,x,5,7,lg('spruce','z'))
        for i in range(1,5):b.box(x,5+i,i,x,5+i,8-i,'white_terracotta')
        b.s(x,2,4,con('glass_pane',north=1,south=1));b.s(x,3,4,con('glass_pane',north=1,south=1));b.s(x,7,4,con('glass_pane',north=1,south=1))
    for i in range(0,6):
        for x in range(-1,12):
            if i<5:b.s(x,5+i,i-1,st('dark_oak','south'));b.s(x,5+i,9-i,st('dark_oak','north'))
            else:b.s(x,10,4,sl('dark_oak'))
    for x in(2,3,7,8):
        for z in(0,8):b.s(x,2,z,con('glass_pane',east=1,west=1));b.s(x,3,z,con('glass_pane',east=1,west=1))
    b.box(5,1,8,5,2,8,'x');del b[(5,1,8)];del b[(5,2,8)];b.box(4,1,8,4,3,8,lg('spruce'));b.box(6,1,8,6,3,8,lg('spruce'));b.s(5,3,8,lg('spruce','x'))
    b.s(5,1,8,'spruce_door[facing=north,half=lower,hinge=left,open=false,powered=false]');b.s(5,2,8,'spruce_door[facing=north,half=upper,hinge=left,open=false,powered=false]')
    b.s(5,0,9,st('cobblestone','north'));b.s(4,1,9,lf('oak'));b.box(1,0,9,3,0,9,lf('oak'));b.box(7,0,9,9,0,9,lf('oak'));b.box(8,5,2,8,11,2,'bricks');b.s(8,12,2,'campfire[facing=north,lit=false,signal_fire=false,waterlogged=false]');b.s(4,3,9,'x');del b[(4,3,9)];del b[(4,1,9)]
    return b
def lighthouse():
    b=B();b.box(-5,0,-5,5,0,5,'stone_bricks')
    for x in(-5,5):
        for z in(-5,5):b.s(x,1,z,'stone_brick_wall[east=none,north=none,south=none,up=true,waterlogged=false,west=none]');b.s(x,2,z,lan())
    def disc(y,r,n,hollow=1):
        for x in range(-6,7):
            for z in range(-6,7):
                d=math.hypot(x,z)
                if d<=r+.3 and(not hollow or d>r-.9):b.s(x,y,z,n)
    for y in range(1,17):disc(y,4 if y<6 else 3.2 if y<12 else 2.6,('red_concrete' if (y//4)%2 else 'white_concrete'))
    disc(17,4,'stone_bricks',0)
    for x in range(-5,6):
        for z in range(-5,6):
            d=math.hypot(x,z)
            if 3.3<d<=4.3:b.s(x,18,z,'x')
    for k in [k for k,v in b.items() if v=='x']:
        n=lambda dx,dz:(k[0]+dx,18,k[2]+dz) in b
        b[k]=f"iron_bars[east={str(n(1,0)).lower()},north={str(n(0,-1)).lower()},south={str(n(0,1)).lower()},waterlogged=false,west={str(n(-1,0)).lower()}]"
    b.box(-1,18,-1,1,20,1,'sea_lantern')
    for x,z in((-2,-2),(2,-2),(-2,2),(2,2)):b.box(x,18,z,x,20,z,'stone_bricks')
    disc(21,3.1,'red_concrete',0);disc(22,2,'red_concrete',0);disc(23,1,'red_concrete',0);b.s(0,24,0,'lightning_rod[facing=up,powered=false,waterlogged=false]')
    b.box(0,1,4,0,2,4,'x');del b[(0,1,4)];del b[(0,2,4)]
    return b
def tower():
    b=B();b.box(0,0,0,6,9,6,'stone_bricks');b.air(1,1,1,5,9,5)
    import random;r=random.Random(3)
    for k in list(b):
        if r.random()<.16:b[k]='mossy_stone_bricks'
        elif r.random()<.13:b[k]='cracked_stone_bricks'
    for z in(0,6):
        for x in(0,6):b.box(x,0,z,x,9,z,lg('spruce'))
    b.box(-1,10,-1,7,10,7,'spruce_planks')
    for i in range(-1,8):b.s(i,9,-1,st('spruce','south','top'));b.s(i,9,7,st('spruce','north','top'));b.s(-1,9,i,st('spruce','east','top'));b.s(7,9,i,st('spruce','west','top'))
    for i in range(-1,8):
        for x,z in((i,-1),(i,7),(-1,i),(7,i)):b.s(x,11,z,'stone_bricks' if i%2 else sl('stone_brick'))
    for x,z in((0,0),(6,0),(0,6),(6,6)):b.box(x,11,z,x,13,z,'spruce_fence[east=false,north=false,south=false,waterlogged=false,west=false]')
    for i in range(5):
        for x in range(-1+i,8-i):b.s(x,14+i,-1+i,st('dark_oak','south'));b.s(x,14+i,7-i,st('dark_oak','north'))
        for z in range(i,7-i):b.s(-1+i,14+i,z,st('dark_oak','east'));b.s(7-i,14+i,z,st('dark_oak','west'))
    b[(3,18,3)]=sl('dark_oak')
    b.box(3,1,6,3,2,6,'x');del b[(3,1,6)];del b[(3,2,6)]
    for y in(4,7):
        for x,z,a in((3,0,'e'),(3,6,'e'),(0,3,'n'),(6,3,'n')):b.s(x,y,z,con('iron_bars',**(dict(east=1,west=1) if a=='e' else dict(north=1,south=1))))
    return b
def bridge():
    b=B()
    for x in range(0,19):
        t=(x-9)/9;y=round(5-3.6*t*t);lo=round(3.9-6*t*t) if abs(t)<.8 else -1
        for z in range(0,5):
            for yy in range(max(0,lo),y+1):b.s(x,yy,z,'stone_bricks' if (x+yy+z)%5 else 'andesite')
        for z in(1,2,3):b.s(x,y,z,'spruce_planks')
        for z in(0,4):b.s(x,y+1,z,'cobblestone_wall[east=low,north=none,south=none,up=%s,waterlogged=false,west=low]'%('true' if x%4==1 else 'false'))
        if x in(1,17,9):
            for z in(0,4):b.s(x,y+2,z,'cobblestone_wall[east=none,north=none,south=none,up=true,waterlogged=false,west=none]');b.s(x,y+3,z,lan())
    return b
rw=lambda a:'redstone_wire[east=%s,north=%s,power=13,south=%s,west=%s]'%(('side','none','none','side') if a=='x' else ('none','side','side','none'))
def sorter():
    b=B();N=7
    for i in range(N):
        x=i;b.s(x,0,5,'barrel[facing=south,open=false]');b.s(x,1,5,'barrel[facing=south,open=false]');b.s(x,2,5,'barrel[facing=south,open=false]')
        b.s(x,2,4,'hopper[enabled=true,facing=south]');b.s(x,3,4,'hopper[enabled=true,facing=north]');b.s(x,4,4,'hopper[enabled=true,facing=east]')
        b.s(x,3,3,'comparator[facing=south,mode=compare,powered=true]');b.s(x,2,3,'smooth_stone');b.s(x,2,2,'smooth_stone');b.s(x,3,2,rw('x' if 0 else 'z'));b.s(x,1,1,'smooth_stone');b.s(x,2,1,rw('z'))
        b.s(x,1,3,'smooth_stone');b.s(x,1,2,'repeater[delay=1,facing=north,locked=false,powered=true]');b.s(x,0,2,'smooth_stone');b.s(x,0,3,'smooth_stone');b.s(x,1,4,'redstone_wall_torch[facing=south,lit=true]')
        b.s(x,3,5,'glass');b.s(x,4,5,'white_concrete')
    b.s(N,4,4,'barrel[facing=up,open=false]');b.s(-1,4,4,'barrel[facing=up,open=false]');b.box(-1,0,5,-1,4,5,'white_concrete');b.box(N,0,5,N,4,5,'white_concrete')
    return b
def door():
    b=B();b.box(0,0,0,10,8,2,'stone_bricks');b.air(4,1,0,6,3,2);b.box(4,1,1,6,3,1,'chiseled_stone_bricks')
    b.box(0,0,3,10,0,6,'smooth_stone')
    for y in(1,2,3):
        b.s(3,y,1,'sticky_piston[extended=false,facing=east]');b.s(7,y,1,'sticky_piston[extended=false,facing=west]')
        for x in(2,8):b.s(x,y,1,'redstone_block' if y==2 else 'slime_block')
    b.air(0,1,0,3,5,0);b.air(7,1,0,10,5,0);b.air(1,1,2,3,5,2);b.air(7,1,2,9,5,2)
    for y in(1,2,3):
        b.s(3,y,2,'observer[facing=south,powered=false]');b.s(7,y,2,'observer[facing=south,powered=false]')
    for x in(1,2,3,7,8,9):b.s(x,1,3,rw('x'));b.s(x,1,5,rw('x'))
    for x in(4,5,6):b.s(x,1,5,'repeater[delay=2,facing=west,locked=false,powered=false]')
    for x in(1,9):b.s(x,1,4,'redstone_torch[lit=true]');b.s(x,4,2,'redstone_lamp[lit=true]')
    b.s(3,4,2,'redstone_lamp[lit=true]');b.s(7,4,2,'redstone_lamp[lit=true]');b.box(1,1,2,1,3,2,'stone_bricks');b.box(9,1,2,9,3,2,'stone_bricks')
    return b
def pavilion():
    b=B();b.box(0,0,0,8,0,8,'stone_bricks');b.box(1,1,1,7,1,7,'cherry_planks')
    for i in range(0,9):b.s(i,1,0,st('stone_brick','south'));b.s(i,1,8,st('stone_brick','north'))
    for i in range(1,8):b.s(0,1,i,st('stone_brick','east'));b.s(8,1,i,st('stone_brick','west'))
    for x in(1,7):
        for z in(1,7):b.box(x,2,z,x,5,z,lg('cherry'))
    for i in range(2,7):
        for x,z,a in((i,1,'x'),(i,7,'x')):b.s(x,5,z,lg('cherry','x'))
        for x,z in((1,i),(7,i)):b.s(x,5,z,lg('cherry','z'))
    for i in range(5):
        for x in range(i,9-i):b.s(x,6+i,i,st('cherry','south'));b.s(x,6+i,8-i,st('cherry','north'))
        for z in range(1+i,8-i):b.s(i,6+i,z,st('cherry','east'));b.s(8-i,6+i,z,st('cherry','west'))
    b[(4,10,4)]=sl('cherry')
    for i in(2,3,5,6):
        for x,z,k in((i,1,'x'),(i,7,'x')):b.s(x,2,z,con('cherry_fence',east=1,west=1))
        for x,z in((1,i),(7,i)):b.s(x,2,z,con('cherry_fence',north=1,south=1))
    b.s(4,5,4,lan('true'));b.s(4,6,4,'cherry_planks')
    for x,z in((0,0),(8,0),(0,8),(8,8)):b.s(x,6,z,lf('cherry'));b.s(x,5,z,lf('cherry'))
    return b
def stall():
    b=B();b.box(0,0,0,6,0,5,'spruce_planks')
    for x in(0,6):
        for z,h in((0,5),(4,4)):b.box(x,1,z,x,h,z,'spruce_fence[east=false,north=false,south=false,waterlogged=false,west=false]')
    for x in range(1,6):b.s(x,1,4,'barrel[facing=south,open=false]' if x%2 else 'hay_block[axis=y]')
    b.s(1,2,4,'melon');b.s(3,2,4,'pumpkin');b.s(5,2,4,'composter[level=6]');b.s(1,1,1,'barrel[facing=up,open=false]');b.s(2,1,0,'barrel[facing=south,open=false]');b.s(1,1,0,'barrel[facing=up,open=false]');b.s(1,2,0,'barrel[facing=south,open=false]')
    for x in range(-1,8):
        w='red_wool' if x%2 else 'white_wool'
        b.s(x,6,-1,w);b.s(x,6,0,w);b.s(x,6,1,w);b.s(x,5,2,w);b.s(x,5,3,w);b.s(x,4,4,w) if 0 else b.s(x,5,4,w);b.s(x,4,5,w)
    b.s(3,5,1,lan('true'))
    return b
ALL=dict(cottage=cottage,lighthouse=lighthouse,tower=tower,bridge=bridge,sorter=sorter,door=door,pavilion=pavilion,stall=stall)
TINT={'oak':(.36,.62,.2)}
def render(b,ang,w=560,h=400,ss=2):
    w*=ss;h*=ss;qs=[]
    full={s:None for s in set(b.values())}
    for s in full:
        q=mesh.quads(s)[0];q0=[x for x in q if x[4] is not None and abs(x[0].max(0)-x[0].min(0)).sum()>1.99 and not mesh.alpha(x[2])];full[s]=(q,len({x[4] for x in q0})==6)
        if not q:print('no model',s)
    ca,sa=math.cos(ang),math.sin(ang);el=math.radians(28);ce,se=math.cos(el),math.sin(el)
    R=np.array([[ca,0,-sa],[sa*se*-1,ce,-ca*se],[sa*ce,se,ca*ce]])
    K=np.array(list(b));lo=K.min(0);hi=K.max(0)+1;c=(lo+hi)/2
    cor=np.array([[x,y,z] for x in(lo[0],hi[0]) for y in(lo[1],hi[1]) for z in(lo[2],hi[2])])-c
    ext=0
    r=math.hypot(hi[0]-lo[0],hi[2]-lo[2]);sc=min(w*.93/r,h*.93/((hi[1]-lo[1])*ce+r*se))
    img=np.zeros((h,w,4));zb=np.full((h,w),-1e9);sun=np.array([.45,.8,.4]);sun/=np.linalg.norm(sun)
    # sun turns with the camera so every angle is lit the same
    sw=np.array([sun[0]*ca+sun[2]*sa,sun[1],-sun[0]*sa+sun[2]*ca])
    for (x,y,z),s in b.items():
        q,f=full[s]
        for vs,uv,tx,n,cull,ti in q:
            if cull:
                nb=b.get((x+cull[0],y+cull[1],z+cull[2]))
                if nb and full[nb][1]:continue
            n=np.array(n,float)
            P=(np.asarray(vs)+np.array([x,y,z])-c)@R.T
            if cull is not None and (R@n)[2]<=0:continue
            sx=w/2+P[:,0]*sc;sy=h/2-P[:,1]*sc;zz=P[:,2]
            e1=np.array([sx[1]-sx[0],sy[1]-sy[0]]);e2=np.array([sx[3]-sx[0],sy[3]-sy[0]]);det=e1[0]*e2[1]-e1[1]*e2[0]
            if abs(det)<.5:continue
            x0,x1=max(0,int(sx.min())),min(w,int(sx.max())+2);y0,y1=max(0,int(sy.min())),min(h,int(sy.max())+2)
            gx,gy=np.meshgrid(np.arange(x0,x1)+.5-sx[0],np.arange(y0,y1)+.5-sy[0])
            a=(gx*e2[1]-gy*e2[0])/det;bb=(gy*e1[0]-gx*e1[1])/det
            m=(a>=-.004)&(a<=1.004)&(bb>=-.004)&(bb<=1.004)
            if not m.any():continue
            d=zz[0]+a*(zz[1]-zz[0])+bb*(zz[3]-zz[0]);u=np.asarray(uv);U=u[0]+a[...,None]*(u[1]-u[0])+bb[...,None]*(u[3]-u[0])
            ix=np.clip((U*16).astype(int),0,15);t=mesh.order[tx][1][ix[...,1],ix[...,0]].astype(float)/255
            m&=(t[...,3]>.35)&(d>zb[y0:y1,x0:x1])
            nn=n/np.linalg.norm(n);l=.5+.55*max(0,float(nn@sw)) if not s.startswith(('sea_lantern','lantern','redstone_lamp')) else 1.05
            col=t[...,:3]*l
            if ti>=0:
                col=col*(np.array([.36,.62,.2])*1.35 if 'oak_leaves' in s else np.array([1,.18,.1]) if 'wire' in s else 1)
            V=img[y0:y1,x0:x1];V[m,:3]=np.clip(col,0,1)[m];V[m,3]=1;zb[y0:y1,x0:x1][m]=d[m]
    im=Image.fromarray((img*255).astype(np.uint8))
    a=np.array(im).astype(float);a[...,:3]*=a[...,3:]/255;im=np.add.reduceat(np.add.reduceat(a,range(0,h,ss),0),range(0,w,ss),1)/ss/ss
    al=im[...,3:];im[...,:3]=np.where(al>0,im[...,:3]*255/np.maximum(al,1),0);return Image.fromarray(im.clip(0,255).astype(np.uint8))
if __name__=='__main__':
    import sys
    meta={}
    for k,f in ALL.items():
        b=f();b=B({p:v for p,v in b.items() if v!='x'})
        for i in range(8):render(b,math.radians(35+45*i)).save(f'schem/{k}_{i}.webp',quality=82)
        K=np.array(list(b));n=collections.Counter(v.split('[')[0].replace('_',' ').capitalize() for v in b.values())
        meta[k]=dict(size=[int(v) for v in K.max(0)-K.min(0)+1],n=len(b),mat=n.most_common(7));print(k,meta[k]['size'],len(b))
    json.dump(meta,open('schem/meta.json','w'))
    m=Image.new('RGB',(2240,1600),(38,40,43))
    for j,k in enumerate(ALL):
        for t,i in enumerate((0,3)):a=Image.open(f'schem/{k}_{i}.webp').convert('RGBA');m.paste(a,(j%4*560,j//4*800+t*400),a)
    m.resize((1680,1200)).save('/tmp/z.jpg')
