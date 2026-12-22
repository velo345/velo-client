import gzip,struct,sys,json,os,math,random,re
import numpy as np
from PIL import Image
C=os.path.expanduser('~/.cache/velo-concept/'); A=C+'jar/assets/minecraft/'
S=96
def load(path):
    b=gzip.open(path).read(); p=0
    def rd(f):
        nonlocal p
        r=struct.unpack_from('>'+f,b,p); p+=struct.calcsize('>'+f); return r[0] if len(r)==1 else r
    def utf():
        nonlocal p
        n=rd('H'); s=b[p:p+n].decode(); p+=n; return s
    rd('i');rd('i'); utf(); rd('?'); rd('q'); rd('i'); d={}
    d['dim'],d['time'],_=rd('3i'); d['x'],d['y'],d['z'],d['yaw']=rd('4f')
    d['pal']=[utf() for _ in range(rd('i'))]
    n=S*S*S
    hi=np.frombuffer(b,np.uint8,n,p);p+=n; lo=np.frombuffer(b,np.uint8,n,p);p+=n
    d['b']=(hi.astype(int)*256+lo).reshape(S,S,S)
    d['l']=np.frombuffer(b,np.uint8,n,p).reshape(S,S,S);p+=n
    d['t']=np.frombuffer(b,'>u4',4*48*48,p).reshape(4,48,48).astype(np.int64);p+=4*48*48*4
    F=208*208
    d['fy']=np.frombuffer(b,'>i2',F,p).reshape(208,208).astype(int);p+=2*F
    d['fb']=np.frombuffer(b,'>i2',F,p).reshape(208,208).astype(int);p+=2*F
    d['ft']=np.frombuffer(b,'>u4',F,p).reshape(208,208).astype(np.int64)
    return d
# ---- atlas
tex={};order=[]
def tid(name):
    if isinstance(name,dict): name=name.get('sprite') or name.get('texture')
    name=name.split(':')[-1]
    if name not in tex:
        try: im=Image.open(A+'textures/'+name+'.png').convert('RGBA')
        except Exception: im=Image.new('RGBA',(16,16),(255,0,255,0))
        im=im.crop((0,0,im.width,min(im.width,im.height)))
        if im.width!=16: im=im.resize((16,16),Image.NEAREST)
        a=np.array(im); tex[name]=len(order); order.append((name,a))
    return tex[name]
def alpha(i): return (order[i][1][...,3]<250).any()
mcache={}
def model(name):
    name=name.split(':')[-1]
    if name in mcache: return mcache[name]
    try: j=json.load(open(A+'models/'+name+'.json'))
    except Exception: j={}
    t={};el=None
    if 'parent' in j and not j['parent'].startswith('builtin'):
        pt,el=model(j['parent']); t=dict(pt)
    t.update(j.get('textures',{})); el=j.get('elements',el)
    mcache[name]=(t,el); return t,el
def props(state):
    m=re.match(r'([^\[]+)(?:\[(.*)\])?',state); return m[1].split(':')[-1],dict(x.split('=') for x in m[2].split(',')) if m[2] else {}
def match(c,p):
    if 'OR' in c: return any(match(x,p) for x in c['OR'])
    if 'AND' in c: return all(match(x,p) for x in c['AND'])
    return all(p.get(k) in str(v).lower().split('|') for k,v in c.items())
DIRS={'down':(0,-1,0),'up':(0,1,0),'north':(0,0,-1),'south':(0,0,1),'west':(-1,0,0),'east':(1,0,0)}
def corners(f,a,b):
    x0,y0,z0=a;x1,y1,z1=b
    return {'up':[(x0,y1,z0),(x0,y1,z1),(x1,y1,z1),(x1,y1,z0)],'down':[(x0,y0,z1),(x0,y0,z0),(x1,y0,z0),(x1,y0,z1)],
     'north':[(x1,y1,z0),(x1,y0,z0),(x0,y0,z0),(x0,y1,z0)],'south':[(x0,y1,z1),(x0,y0,z1),(x1,y0,z1),(x1,y1,z1)],
     'west':[(x0,y1,z0),(x0,y0,z0),(x0,y0,z1),(x0,y1,z1)],'east':[(x1,y1,z1),(x1,y0,z1),(x1,y0,z0),(x1,y1,z0)]}[f]
def defuv(f,a,b):
    x0,y0,z0=a;x1,y1,z1=b
    return {'up':(x0,z0,x1,z1),'down':(x0,16-z1,x1,16-z0),'north':(16-x1,16-y1,16-x0,16-y0),'south':(x0,16-y1,x1,16-y0),'west':(z0,16-y1,z1,16-y0),'east':(16-z1,16-y1,16-z0,16-y0)}[f]
def rotv(v,ax,deg):
    r=math.radians(deg);c,s=round(math.cos(r),6),round(math.sin(r),6);x,y,z=v
    return {'x':(x,y*c-z*s,y*s+z*c),'y':(x*c+z*s,y,-x*s+z*c),'z':(x*c-y*s,x*s+y*c,z)}[ax]
def quads(state):
    """list of variants -> list of quads (verts4x3, uv4x2, tex, normal, cull(dir or None), tint)"""
    name,p=props(state)
    try: j=json.load(open(A+f'blockstates/{name}.json'))
    except Exception: return [[]]
    alts=[]
    if 'variants' in j:
        for k,v in j['variants'].items():
            if all(p.get(x.split('=')[0])==x.split('=')[1] for x in k.split(',') if x):
                alts=[[m] for m in (v if isinstance(v,list) else [v])]; break
    else:
        one=[]
        for part in j.get('multipart',[]):
            if 'when' not in part or match(part['when'],p):
                a=part['apply']; one.append(a[0] if isinstance(a,list) else a)
        alts=[one]
    out=[]
    for ms in alts:
        q=[]
        for m in ms:
            t,els=model(m['model'])
            def rt(r):
                n=0
                while isinstance(r,str) and r.startswith('#') and n<9: r=t.get(r[1:],'block/air');n+=1
                return r
            for e in els or []:
                a,b=e['from'],e['to']
                for f,fd in e['faces'].items():
                    vs=corners(f,a,b); nrm=DIRS[f]
                    u=fd.get('uv') or defuv(f,a,b); uv=[(u[0],u[1]),(u[0],u[3]),(u[2],u[3]),(u[2],u[1])]
                    k=fd.get('rotation',0)//90
                    uv=uv[k:]+uv[:k] if k else uv
                    r=e.get('rotation')
                    if r and 'axis' in r:
                        o=r['origin'];vs=[tuple(c+oo for c,oo in zip(rotv(tuple(c-oo for c,oo in zip(v,o)),r['axis'],r['angle']),o)) for v in vs]
                        nrm=rotv(nrm,r['axis'],r['angle'])
                        if r.get('rescale'):
                            s=1/math.cos(math.radians(r['angle'])); 
                            vs=[tuple(c if 'xyz'[i]==r['axis'] else (c-o[i])*s+o[i] for i,c in enumerate(v)) for v in vs]
                    cull=DIRS.get(fd.get('cullface'))
                    for ax in 'xy':
                        d=-m.get(ax,0)
                        if d:
                            vs=[tuple(c+8 for c in rotv(tuple(c-8 for c in v),ax,d)) for v in vs]; nrm=rotv(nrm,ax,d)
                            if cull: cull=tuple(int(round(c)) for c in rotv(cull,ax,d))
                    q.append((np.array(vs)/16,np.array(uv)/16,tid(rt(fd['texture'])),nrm,cull,fd.get('tintindex',-1)))
        out.append(q)
    return out or [[]]
FOL=('oak_leaves','jungle_leaves','acacia_leaves','dark_oak_leaves','mangrove_leaves','vine')
FIX={'spruce_leaves':0x619961,'birch_leaves':0x80A755,'lily_pad':0x208030}
def tintkind(name):
    if name in FIX: return FIX[name]
    if name in FOL: return 'f'
    if name=='leaf_litter': return 'd'
    if 'water' in name: return 'w'
    if any(k in name for k in('cherry','azalea','pale_','pink_petals_x')): return 0xFFFFFF
    return 'g'
PL=('short_grass','tall_grass','fern','large_fern','dandelion','poppy','azure_bluet','oxeye_daisy','cornflower','allium','sunflower','bush','firefly_bush','sweet_berry_bush')
def main(src,out):
    d=load(src);B=d['b'];L=d['l'];pal=d['pal']
    info=[]
    for s in pal:
        n,p=props(s); air=n in('air','cave_air','void_air','light','barrier'); water=n in('water','bubble_column'); wl=p.get('waterlogged')=='true' or n in('seagrass','tall_seagrass','kelp','kelp_plant')
        q=[[]] if air or water or n=='lava' else quads(s)
        full=0
        if q[0] and not air:
            fc=[x for x in q[0] if x[4] is not None and abs(x[0].max(0)-x[0].min(0)).sum()>1.99 and not alpha(x[2])]
            full=len({x[4] for x in fc})==6
        info.append(dict(n=n,air=air,water=water or wl,q=q,full=bool(full),leaf='leaves' in n))
    full=np.array([i['full'] for i in info]); wat=np.array([i['water'] for i in info]); F=full[B]; W=wat[B]; 
    # open to the sky, flood
    open_=np.zeros_like(F); 
    top=~F; col=np.flip(np.logical_and.accumulate(np.flip(top,0),0),0); open_|=col
    cy=int(d['y'])+1; open_[cy,int(d['z']),int(d['x'])]=True
    for _ in range(60):
        g=open_.copy()
        for ax in range(3):
            a=np.roll(open_,1,ax); b_=np.roll(open_,-1,ax)
            ix=[slice(None)]*3; ix[ax]=0; a[tuple(ix)]=0; ix[ax]=-1; b_[tuple(ix)]=0; g|=a|b_
        g&=~F
        if (g==open_).all(): break
        open_=g
    yaw=math.radians(d['yaw']);dx,dz=-math.sin(yaw),math.cos(yaw)
    P=[];UV=[];CO=[];NO=[];BL=[];TX=[];WP=[];WC=[]
    def tint(k,x,z):
        if isinstance(k,int): c=k
        else: c=int(d['t'][{'g':0,'f':1,'d':2,'w':3}[k]][min(47,z//2),min(47,x//2)])
        return np.array([(c>>16)&255,(c>>8)&255,c&255])/255
    def occ(x,y,z): return 0<=x<S and 0<=y<S and 0<=z<S and F[y,z,x]
    def lit(x,y,z):
        if not(0<=x<S and 0<=y<S and 0<=z<S): return 15,0
        v=int(L[y,z,x]); return v&15,v>>4
    ys,zs,xs=np.nonzero(B)
    rnd=random.Random(5)
    for y,z,x in zip(ys.tolist(),zs.tolist(),xs.tolist()):
        i=info[B[y,z,x]]
        if i['air']: continue
        ax,az=x-d['x'],z-d['z'];ah=ax*dx+az*dz;sd=abs(ax*dz-az*dx)
        if ah<-9 or sd>max(0,ah)*1.5+16: continue
        if i['water'] and not(y+1<S and W[y+1,z,x]):
            if y+1<S and open_[y+1,z,x]:
                t=tint('w',x,z); h=y+.885
                WP.append([(x,h,z),(x,h,z+1),(x+1,h,z+1),(x+1,h,z)]);WC.append(t)
        qs=i['q']; r=rnd.random(); q=qs[int(r*len(qs))]
        if not q: continue
        if not i['full'] and not open_[y,z,x]: continue
        if i['n'] in PL and -1<ah<9.5 and sd<4.2 and i['n'] not in('pink_petals','wildflowers','leaf_litter'): continue
        ox=oz=0
        if i['n'] in('short_grass','tall_grass','fern','large_fern','dandelion','poppy','azure_bluet','oxeye_daisy','cornflower','allium','sunflower'):
            h=(x*3129871)^(z*116129781); h=h*h*42317861+h*11; ox=((h>>16&15)/15-.5)*.5; oz=((h>>24&15)/15-.5)*.5
        for vs,uv,tx,n,cull,ti in q:
            if cull:
                cx,cy_,cz=x+cull[0],y+cull[1],z+cull[2]
                if not(0<=cx<S and 0<=cy_<S and 0<=cz<S): 
                    if cy_<S: continue
                elif F[cy_,cz,cx] or not open_[cy_,cz,cx]: continue
                elif i['leaf'] and info[B[cy_,cz,cx]]['leaf'] and (ah>26): continue
            else: cx,cy_,cz=x,y,z
            col=np.ones(3) if ti<0 else tint(tintkind(i['n']),x,z)
            cc=[];bb=[]
            for v in vs:
                if cull and (i['full'] or i['leaf']):
                    ax_=[k for k in range(3) if cull[k]==0]; o=[0,0,0]
                    s1=[0,0,0];s2=[0,0,0]; s1[ax_[0]]=1 if v[ax_[0]]>.5 else -1; s2[ax_[1]]=1 if v[ax_[1]]>.5 else -1
                    a1=occ(cx+s1[0],cy_+s1[1],cz+s1[2]);a2=occ(cx+s2[0],cy_+s2[1],cz+s2[2]);a3=occ(cx+s1[0]+s2[0],cy_+s1[1]+s2[1],cz+s1[2]+s2[2])
                    ao=1-.2*((3 if a1 and a2 else a1+a2+a3))
                    ls=[lit(cx,cy_,cz)]
                    if not a1: ls.append(lit(cx+s1[0],cy_+s1[1],cz+s1[2]))
                    if not a2: ls.append(lit(cx+s2[0],cy_+s2[1],cz+s2[2]))
                    sk=sum(l[0] for l in ls)/len(ls);bl=sum(l[1] for l in ls)/len(ls)
                else: ao=1; sk,bl=lit(cx,cy_,cz)
                cc.append(col*ao*(.28+.72*(sk/15)**1.4)); bb.append(bl/15)
            P.append(vs+np.array([x+ox,y,z+oz]));UV.append(uv);TX.append(tx);NO.append(n);CO.append(cc);BL.append(bb)
    near=len(P)
    # ---- far land
    fy=d['fy'];fb=d['fb'];st=(S-208*2)//2; NOH=-32768
    leaf=np.array([i['leaf'] or 'log' in i['n'] for i in info]); fl=leaf[fb]
    toptex=[];
    for i in info:
        ups=[q for q in i['q'][0] if q[3][1]>.9] if i['q'][0] else []
        sid=[q for q in i['q'][0] if abs(q[3][1])<.1] if i['q'][0] else []
        toptex.append((ups[0] if ups else None,sid[0] if sid else None,i))
    gi=next((k for k,i in enumerate(info) if i['n']=='grass_block'),None)
    ground=fy.astype(float).copy(); ground[fl|(fy==NOH)]=np.nan
    for _ in range(8):
        m=np.isnan(ground)
        if not m.any(): break
        st4=np.stack([np.roll(ground,s,a) for s,a in((1,0),(-1,0),(1,1),(-1,1))]); 
        with np.errstate(all='ignore'):
            import warnings; warnings.simplefilter('ignore'); av=np.nanmean(st4,0)
        ground[m]=np.round(av[m])
    ground=np.where(np.isnan(ground),np.where(fy==NOH,NOH,fy-6),ground)
    def fq(vs,uv,tx,n,c): P.append(np.array(vs,float));UV.append(np.array(uv,float));TX.append(tx);NO.append(n);CO.append([c]*4);BL.append([0]*4)
    U=[(0,0),(0,1),(1,1),(1,0)]
    for cz in range(1,207):
        for cx in range(1,207):
            x=st+cx*2;z=st+cz*2
            if -1<=x<S and -1<=z<S: continue
            ax,az=x-d['x'],z-d['z'];ah=ax*dx+az*dz;sd=abs(ax*dz-az*dx)
            if ah<10 or sd>ah*1.35+16 or fy[cz,cx]==NOH: continue
            c=int(d['ft'][cz,cx]);c=np.array([(c>>16)&255,(c>>8)&255,c&255])/255
            k=fb[cz,cx]; up,si,i=toptex[k]
            def box(y1,ylow,up,si,c,name,nb):
                if up is None: return
                fq([(x,y1,z),(x,y1,z+2),(x+2,y1,z+2),(x+2,y1,z)],U,up[2],(0,1,0),c if up[5]>=0 else np.ones(3))
                for (sx,sz) in((1,0),(-1,0),(0,1),(0,-1)):
                    if sx*ax+sz*az>0: continue
                    lo=max(ylow,nb[cz+sz,cx+sx]) if nb is not None else ylow
                    yy=y1
                    while yy>lo:
                        yb=max(lo,yy-2)
                        vs={(1,0):[(x+2,yy,z+2),(x+2,yb,z+2),(x+2,yb,z),(x+2,yy,z)],(-1,0):[(x,yy,z),(x,yb,z),(x,yb,z+2),(x,yy,z+2)],(0,1):[(x,yy,z+2),(x,yb,z+2),(x+2,yb,z+2),(x+2,yy,z+2)],(0,-1):[(x+2,yy,z),(x+2,yb,z),(x,yb,z),(x,yy,z)]}[(sx,sz)]
                        if name=='grass_block' and yy<y1: t=tid('block/dirt');cc=np.ones(3)
                        elif name=='grass_block': t=tid('block/dirt');cc=np.ones(3)*.95
                        else: t=(si or up)[2];cc=c if (si or up)[5]>=0 else np.ones(3)
                        fq(vs,U,t,(sx,0,sz),cc); yy=yb
            if i['water']:
                WP.append([(x,fy[cz,cx]-.1,z),(x,fy[cz,cx]-.1,z+2),(x+2,fy[cz,cx]-.1,z+2),(x+2,fy[cz,cx]-.1,z)]);WC.append(c);continue
            if fl[cz,cx]:
                g=ground[cz,cx]
                if gi is not None: box(g,g-14,toptex[gi][0],toptex[gi][1],tint('g',min(95,max(0,x)),min(95,max(0,z))),'grass_block',ground)
                top=fy[cz,cx]; box(top,max(g,top-5),up,si,c,'',None)
            else: box(fy[cz,cx],fy[cz,cx]-40,up,si,c,i['n'],ground)
    P=np.array(P);UV=np.array(UV);CO=np.array(CO);BL=np.array(BL);NO=np.array(NO,float);TX=np.array(TX)
    print(out,'quads near',near,'far',len(P)-near,'water',len(WP),'time',d['time'],'yaw',d['yaw'],'pos',d['x'],d['y'],d['z'])
    # ground height for standing
    H=np.full((S,S),0)
    solid=np.array([bool(i['full']) or i['n'].endswith(('path','slab','farmland')) for i in info])[B]
    for yy in range(min(S,int(d['y'])+4)): H[solid[yy]]=yy+1
    return dict(P=P,UV=UV,CO=CO,BL=BL,NO=NO,TX=TX,WP=np.array(WP or np.zeros((0,4,3))),WC=np.array(WC or np.zeros((0,3))),pos=[d['x'],d['y'],d['z']],yaw=d['yaw'],H=H,fullv=None,B=B,info=info)
def write(name,m):
    y=math.radians(m['yaw']);sx,cz=-math.sin(y),math.cos(y);print(name,'spot',m['pos'][1],'rows f=9..1, r=-6..6')
    for f in range(9,0,-1): print(f,' '.join('%3d'%int(m['H'][int(m['pos'][2]+cz*f+sx*r)][int(m['pos'][0]+sx*f-cz*r)]) for r in range(-6,7)))
    n=len(m['P']);
    with open(C+f'web/{name}.bin','wb') as f:
        head=json.dumps(dict(n=n,w=len(m['WP']),pos=m['pos'],yaw=m['yaw'])).encode(); head+=b' '*(-len(head)%4)
        f.write(struct.pack('<I',len(head)));f.write(head)
        # planar for compression
        p=np.round(m['P']*64).astype('<i2').reshape(-1,3); f.write(p.T.tobytes())
        c=(np.clip(m['CO'],0,1)*255).round().astype(np.uint8).reshape(-1,3); f.write(c.T.tobytes())
        f.write((m['UV']*32).round().astype(np.uint8).reshape(-1,2).T.tobytes())
        f.write((m['BL']*255).round().astype(np.uint8).tobytes())
        f.write((m['NO']*127).round().astype(np.int8).T.tobytes()); 
        if (3*n+0)%2: f.write(b'\0')
        pos=f.tell()
        if pos%2: f.write(b'\0')
        f.write(m['TX'].astype('<u2').tobytes())
        f.write(np.round(m['WP']*64).astype('<i2').reshape(-1,3).T.tobytes()); f.write((m['WC']*255).round().astype(np.uint8).tobytes()); f.write(m['H'].astype(np.uint8).tobytes())
if __name__=='__main__' and len(sys.argv)>1:
    W=os.path.expanduser('~/.cache/velo-titletest/all/')
    for s in sys.argv[1:]: write(s,main(W+s+'.scene',s))
    g=math.ceil(math.sqrt(len(order))); at=Image.new('RGBA',(g*16,g*16))
    for i,(n,a) in enumerate(order): at.paste(Image.fromarray(a),((i%g)*16,(i//g)*16))
    at.save(C+'web/atlas.png'); json.dump(dict(g=g,n=len(order)),open(C+'web/atlas.json','w')); print('textures',len(order),g)
