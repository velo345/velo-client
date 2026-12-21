"""Coin packs for the store: pouch, crate, treasure chest, vault. blender -b -P packs.py -- <outdir> [samples] [names]"""
import bpy,sys,math,random,os
from mathutils import Vector,Matrix,Euler
from math import pi,sin,cos,radians as rad
A=sys.argv[sys.argv.index('--')+1:]; OUT=A[0]; SPP=int(A[1]) if len(A)>1 else 48; ONLY=A[2].split(',') if len(A)>2 else None
COIN=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../brand/velo-coin.png'))
def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True); global M; M={}
def hexc(h): return tuple(((int(h[i:i+2],16)/255)**2.2) for i in(1,3,5))+(1,)
def mat(name,col,rough=.5,metal=0,noise=0,scale=6,stretch=(1,1,1),col2=None):
    if name in M: return M[name]
    m=bpy.data.materials.new(name); m.use_nodes=True; n=m.node_tree.nodes; l=m.node_tree.links; b=n['Principled BSDF']
    b.inputs['Base Color'].default_value=hexc(col); b.inputs['Roughness'].default_value=rough; b.inputs['Metallic'].default_value=metal
    if noise:
        tc=n.new('ShaderNodeTexCoord'); mp=n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=stretch; t=n.new('ShaderNodeTexNoise'); t.inputs['Scale'].default_value=scale; t.inputs['Detail'].default_value=3
        r=n.new('ShaderNodeValToRGB'); r.color_ramp.elements[0].position=.38; r.color_ramp.elements[1].position=.62; r.color_ramp.elements[0].color=hexc(col); r.color_ramp.elements[1].color=hexc(col2 or col)
        l.new(tc.outputs['Object'],mp.inputs[0]); l.new(mp.outputs[0],t.inputs['Vector']); l.new(t.outputs['Fac'],r.inputs[0]); l.new(r.outputs[0],b.inputs['Base Color'])
        bp=n.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=noise; bp.inputs['Distance'].default_value=.03; l.new(t.outputs['Fac'],bp.inputs['Height']); l.new(bp.outputs[0],b.inputs['Normal'])
    M[name]=m; return m
WOOD=lambda k=0:mat(f'wood{k}',['#9a5a2c','#8a4d24','#a96835'][k%3],.6,0,.35,3,(1,9,9),['#7d4520','#6e3b1a','#8f5528'][k%3])
GOLD=lambda:mat('gold','#ffb21e',.28,.75); STEEL=lambda:mat('steel','#3a3b45',.42,.7); DARK=lambda:mat('dark','#1d1b22',.6,.2)
def obj(o,m,smooth=True):
    o.data.materials.clear(); o.data.materials.append(m)
    if smooth:
        for p in o.data.polygons: p.use_smooth=True
    return o
def box(x,y,z,sx,sy,sz,m,bev=.04,rot=(0,0,0),par=None):
    bpy.ops.mesh.primitive_cube_add(size=1,location=(x,y,z),rotation=rot); o=bpy.context.object; o.scale=(sx,sy,sz); bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    b=o.modifiers.new('b','BEVEL'); b.width=min(bev,min(sx,sy,sz)*.45); b.segments=4; w=o.modifiers.new('w','WEIGHTED_NORMAL'); obj(o,m)
    if par: o.parent=par
    return o
def cyl(x,y,z,r,h,m,rot=(0,0,0),bev=.03,v=48,par=None):
    bpy.ops.mesh.primitive_cylinder_add(radius=r,depth=h,location=(x,y,z),rotation=rot,vertices=v); o=bpy.context.object; b=o.modifiers.new('b','BEVEL'); b.width=bev; b.segments=3; b.limit_method='ANGLE'; o.modifiers.new('w','WEIGHTED_NORMAL'); obj(o,m)
    if par: o.parent=par
    return o
def torus(x,y,z,R,r,m,rot=(0,0,0),par=None):
    bpy.ops.mesh.primitive_torus_add(location=(x,y,z),rotation=rot,major_radius=R,minor_radius=r,major_segments=64,minor_segments=16); o=obj(bpy.context.object,m)
    if par: o.parent=par
    return o
CR,CH=.215,.055
def coinmesh():
    me=bpy.data.meshes.get('coin')
    if me: return me
    prof=[(0,CH*.36),(CR*.83,CH*.36),(CR*.86,CH*.5),(CR*.96,CH*.5),(CR,CH*.3),(CR,-CH*.3),(CR*.96,-CH*.5),(CR*.86,-CH*.5),(CR*.83,-CH*.36),(0,-CH*.36)]; N=48; v=[];f=[]
    for r,z in prof:
        for i in range(N): v.append((r*cos(2*pi*i/N),r*sin(2*pi*i/N),z))
    for k in range(len(prof)-1):
        for i in range(N): f.append((k*N+i,(k+1)*N+i,(k+1)*N+(i+1)%N,k*N+(i+1)%N))
    me=bpy.data.meshes.new('coin'); me.from_pydata(v,[],f); me.validate(); uv=me.uv_layers.new()
    for L in me.loops: c=me.vertices[L.vertex_index].co; uv.data[L.index].uv=(.5+c.x/CR*.485*(1 if c.z>=0 else -1),.5+c.y/CR*.485)
    m=bpy.data.materials.new('coin'); m.use_nodes=True; n=m.node_tree.nodes; b=n['Principled BSDF']; t=n.new('ShaderNodeTexImage'); t.image=bpy.data.images.load(COIN,check_existing=True)
    m.node_tree.links.new(t.outputs[0],b.inputs['Base Color']); b.inputs['Metallic'].default_value=.45; b.inputs['Roughness'].default_value=.3; g=GOLD(); me.materials.append(m); me.materials.append(g)
    for p in me.polygons: p.use_smooth=True; p.material_index=0 if abs(p.normal.z)>.9 else 1
    return me
def coin(loc,rot=(0,0,0),s=1):
    o=bpy.data.objects.new('c',coinmesh()); bpy.context.collection.objects.link(o); o.location=loc; o.rotation_euler=rot; o.scale=(s,)*3; return o
def heap(cx,cy,rx,ry,z0,h,n,seed=1,square=False,tilt=.5):
    """mound with a gold core, coins laid along the slope, faces to the camera where possible"""
    R=random.Random(seed); H=lambda u,v:(max(0,1-(max(abs(u),abs(v))**2.4 if square else u*u+v*v))**.8)*h
    vs=[];fs=[];G=30
    for i in range(G+1):
        for j in range(G+1): u=i/G*2-1; v=j/G*2-1; vs.append((cx+u*rx*1.03,cy+v*ry*1.03,z0+H(u,v)-.13))
    for i in range(G):
        for j in range(G): a=i*(G+1)+j; fs.append((a,a+G+1,a+G+2,a+1))
    me=bpy.data.meshes.new('core'); me.from_pydata(vs,[],fs); o=bpy.data.objects.new('core',me); bpy.context.collection.objects.link(o); obj(o,mat('core','#d98a10',.45,.5))
    pts=[]
    for k in range(n*60):
        if len(pts)>=n: break
        u,v=R.uniform(-1,1),R.uniform(-1,1)
        if not square and u*u+v*v>1: continue
        x,y=cx+u*rx,cy+v*ry; z=z0+H(u,v)
        if any((x-a)**2+(y-b)**2+(z-g)**2<(CR*.8)**2 for a,b,g in pts): continue
        pts.append((x,y,z)); e=.02; nx=-(H(u+e,v)-H(u-e,v))/(2*e*rx); ny=-(H(u,v+e)-H(u,v-e))/(2*e*ry); N=Vector((nx+R.uniform(-tilt,tilt),ny-.35+R.uniform(-tilt,tilt),1.15)).normalized()
        q=N.to_track_quat('Z','Y').to_matrix().to_4x4()@Matrix.Rotation(R.uniform(-.5,.5),4,'Z'); c=coin((0,0,0)); c.matrix_world=Matrix.Translation((x,y,z+R.uniform(0,.05)))@q
def loose(l,seed=5):
    R=random.Random(seed)
    for p in l:
        x,y=p[:2]; k=p[2] if len(p)>2 else 'f'
        if k=='f': coin((x,y,CH/2),(0,0,R.uniform(-.5,.5)))
        elif k=='l': coin((x,y,CR*.93),(rad(72),0,rad(p[3] if len(p)>3 else 0)))   # leaning, face to camera
        else:
            for i in range(k): coin((x+R.uniform(-.018,.018),y+R.uniform(-.018,.018),CH/2+i*CH),(0,0,R.uniform(-.6,.6)))
def pouch():
    prof=[(0,.0),(.45,.0),(.72,.08),(.88,.32),(.86,.62),(.68,.92),(.45,1.12),(.4,1.2),(.46,1.3),(.62,1.42),(.66,1.45),(.58,1.42),(.42,1.3),(.36,1.2)]; N=96; v=[];f=[]
    for k,(r,z) in enumerate(prof):
        for i in range(N):
            a=2*pi*i/N; w=max(0,(z-.55))/.9; w=min(1,w); rr=r*(1+.075*w*sin(a*11+z*1.5)+.03*sin(a*3+z*4)); v.append((rr*cos(a)*1.08,rr*sin(a)*.95,z+.03*w*sin(a*11)))
    for k in range(len(prof)-1):
        for i in range(N): f.append((k*N+i,k*N+(i+1)%N,(k+1)*N+(i+1)%N,(k+1)*N+i))
    me=bpy.data.meshes.new('p'); me.from_pydata(v,[],f); o=bpy.data.objects.new('p',me); bpy.context.collection.objects.link(o); s=o.modifiers.new('s','SUBSURF'); s.levels=s.render_levels=2
    obj(o,mat('cloth','#d9253c',.8,0,.12,9,(1,1,1),'#c21a31')); torus(0,0,1.19,.47,.05,GOLD()); torus(0,0,1.12,.49,.04,GOLD())
    c=coin((-.2,-.85,.52),(rad(84),0,rad(-14)),1.5); heap(0,0,.46,.42,1.3,.2,16,3,tilt=.4); loose([(.86,-.62),(1.08,-.36,2),(-.96,-.5,'l',-12)])
def crate():
    w,d,h=1.75,1.2,.92
    for s in(-1,1):
        for k in range(3): z=.17+k*.3; box(0,s*d/2,z,w,.1,.285,WOOD(k+s)); box(s*w/2,0,z,.1,d,.285,WOOD(k+s+1))
        for t in(-1,1): box(s*(w/2),t*(d/2),h/2+.02,.2,.2,h+.1,STEEL(),.03); [cyl(s*(w/2),t*(d/2)-.1,z,.035,.05,GOLD(),(pi/2,0,0),.01) for z in(.16,.78)]
    box(0,0,.05,w,d,.1,WOOD()); box(0,-d/2-.07,.47,.6,.06,.56,STEEL(),.03); coin((0,-d/2-.12,.47),(rad(90),0,0),1.08)
    heap(0,0,w/2-.1,d/2-.1,.86,.42,46,4,square=True,tilt=.38); loose([(1.22,-.5,3),(-1.18,-.62,'l',-10),(.72,-1.0),(1.05,-.95)])
def chest():
    w,d,h=2.3,1.35,.85; red=mat('red','#c81f38',.5,0,.15,3,(1,6,6),'#ad152c')
    box(0,0,h/2,w,d,h,red,.05)
    for z in(.07,h-.02): box(0,0,z,w+.1,d+.1,.13,GOLD(),.03)
    for x in(-w/2+.12,w/2-.12): box(x,0,h/2,.2,d+.13,h+.02,GOLD(),.03)
    e=bpy.data.objects.new('lid',None); bpy.context.collection.objects.link(e)
    # arched lid, hinge at the back edge
    N=20; L=w; v=[];f=[]
    for sx in(-1,1):
        for r0 in(d/2,d/2-.12):
            for i in range(N+1): a=pi*i/N; v.append((sx*L/2,cos(a)*r0-d/2,sin(a)*r0*.8))
    n=N+1
    for i in range(N): f+= [(i,i+1,2*n+i+1,2*n+i),(n+i+1,n+i,3*n+i,3*n+i+1),(i+1,i,n+i,n+i+1),(2*n+i,2*n+i+1,3*n+i+1,3*n+i)]
    f+=[(0,2*n,3*n,n),(N,n+N,3*n+N,2*n+N)]
    me=bpy.data.meshes.new('lid'); me.from_pydata(v,[],f); o=bpy.data.objects.new('l',me); bpy.context.collection.objects.link(o); obj(o,red); o.parent=e; o.modifiers.new('e','EDGE_SPLIT').split_angle=rad(40)
    for sx in(-1,1):
        vs=[(sx*(w/2-.02),-d/2,0)]+[(sx*(w/2-.02),cos(pi*i/N)*d/2*.98-d/2,sin(pi*i/N)*d/2*.78) for i in range(N+1)]; me=bpy.data.meshes.new('s'); me.from_pydata(vs,[],[(0,i,i+1) for i in range(1,N+1)]); s=bpy.data.objects.new('s',me); bpy.context.collection.objects.link(s); obj(s,red,False); s.parent=e
    for x in(-w/2+.12,0,w/2-.12):
        for i in range(N): a=pi*(i+.5)/N; box(x,cos(a)*(d/2+.02)-d/2,sin(a)*(d/2+.02)*.8,.2,d/2*pi/N*1.15,.07,GOLD(),.012,(math.atan2(cos(a)*.8,-sin(a)),0,0),e)
    box(0,-d+.02,.05,w+.1,.13,.13,GOLD(),.03,par=e); box(0,-.02,.05,w+.1,.13,.13,GOLD(),.03,par=e)
    e.location=(0,d/2,h+.05); e.rotation_euler=(rad(-68),0,0)
    box(0,-d/2-.09,h-.17,.42,.1,.46,GOLD(),.05); coin((0,-d/2-.15,h-.16),(rad(90),0,0),.8)
    heap(0,-.02,w/2-.08,d/2-.08,h-.02,.52,80,8,square=True,tilt=.42); loose([(1.5,-.45,5),(1.2,-.95,3),(-1.42,-.6,'l',-14),(-1.1,-1.02),(.72,-1.12),(-.5,-1.08),(1.62,-.92)])
def vault():
    s=2.1; y0=.35
    for x in(-1,1): box(x*(s/2-.09),y0,s/2+.12,.2,1.5,s,STEEL(),.07)
    box(0,y0,s+.05,s,1.5,.2,STEEL(),.07); box(0,y0,.2,s,1.5,.2,STEEL(),.07); box(0,y0+.7,s/2+.1,s,.12,s,DARK(),.02)
    f=y0-.75
    for x in(-1,1): box(x*(s/2-.09),f-.02,s/2+.12,.26,.1,s+.06,GOLD(),.03)
    box(0,f-.02,s+.05,s+.06,.1,.26,GOLD(),.03); box(0,f-.02,.2,s+.06,.1,.24,GOLD(),.03)
    for x in(-.8,.8): box(x,y0,.05,.36,1.3,.14,GOLD(),.03)
    e=bpy.data.objects.new('door',None); bpy.context.collection.objects.link(e)
    dw=s-.38; box(dw/2,0,0,dw,.24,s-.36,STEEL(),.07,par=e); box(dw/2,-.13,0,dw-.26,.06,s-.62,mat('red2','#c81f38',.45,.1),.03,par=e); r=(pi/2,0,0)
    torus(dw/2,-.24,0,.4,.06,GOLD(),r,e); cyl(dw/2,-.24,0,.14,.16,GOLD(),r,par=e)
    for k in range(3): a=k*pi/3+.3; box(dw/2,-.25,0,.96,.07,.08,GOLD(),.03,(0,a,0),e)
    for x in(.16,dw-.16):
        for z in(-.75,.75): cyl(x,-.15,z,.055,.07,GOLD(),r,.02,par=e)
    e.location=(s/2-.12,f-.12,s/2+.12); e.rotation_euler=(0,0,rad(-48))
    heap(-.02,y0-.05,.83,.62,.28,1.25,120,11,square=True,tilt=.45); heap(-.2,f-.34,1.05,.62,-.02,.62,70,12,tilt=.42)
    loose([(-1.45,-.75,6),(-1.62,-1.12,3),(1.25,-1.15,'l',10),(.95,-1.38),(-1.05,-1.4),(-.2,-1.42),(.45,-1.36)])
CAM={'pouch':(pouch,2.75,.66),'crate':(crate,3.35,.68),'chest':(chest,4.25,.98),'vault':(vault,6.1,1.0)}
def light(loc,to,e,size,col=(1,1,1)):
    d=bpy.data.lights.new('l','AREA'); d.energy=e; d.size=size; d.color=col; o=bpy.data.objects.new('l',d); bpy.context.collection.objects.link(o); o.location=loc; o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat('-Z','Y').to_euler()
for i,(k,(fn,w,z)) in enumerate(CAM.items()):
    if ONLY and k not in ONLY: continue
    reset(); fn(); S=bpy.context.scene; S.render.engine='CYCLES'; S.cycles.samples=SPP; S.cycles.use_denoising=True; S.cycles.device='CPU'
    try:
        p=bpy.context.preferences.addons['cycles'].preferences; p.compute_device_type='OPTIX'; p.get_devices(); [setattr(d,'use',d.type=='OPTIX') for d in p.devices]; S.cycles.device='GPU'
    except Exception as x: print('cpu',x)
    S.render.film_transparent=True; S.view_settings.view_transform='Standard'; S.render.resolution_x=960; S.render.resolution_y=720; S.render.image_settings.color_mode='RGBA'
    wd=bpy.data.worlds.new('w'); S.world=wd; wd.use_nodes=True; wd.node_tree.nodes['Background'].inputs[0].default_value=(.75,.8,1,1); wd.node_tree.nodes['Background'].inputs[1].default_value=.55
    light((-3.2,-4,5),(0,0,.5),420,2.4,(1,.95,.86)); light((4,-2,2.2),(0,0,.8),110,3,(1,.8,.7)); light((1.5,4,4),(0,0,1),300,2,(1,.75,.6))
    c=bpy.data.cameras.new('c'); o=bpy.data.objects.new('c',c); bpy.context.collection.objects.link(o); S.camera=o; c.lens=70; t=Vector((.55 if k=='vault' else 0,-.1,z)); D=w*70/36*1.05; el=rad(24); az=rad(-14 if k!='vault' else 0)
    o.location=t+Vector((D*cos(el)*sin(az),-D*cos(el)*cos(az),D*sin(el))); o.rotation_euler=(t-o.location).to_track_quat('-Z','Y').to_euler()
    S.render.filepath=f'{OUT}/{k}.png'; bpy.ops.render.render(write_still=True)
