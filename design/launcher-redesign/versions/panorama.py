"""Version pictures: real Minecraft views cut from the title panorama that Mojang ships with each version.
Usage: python3 panorama.py <dir with <version>/panorama_0..5.png>  -> ../assets/ver_*.webp (960x540)"""
import sys,os,numpy as np
from PIL import Image
# version: yaw, pitch, field of view, gamma (<1 brightens the dark ones), saturation
V={'1.8.9':(165,4,62,1,1.05),'1.9.4':(62,-2,62,1,1.05),'1.21.1':(180,2,72,.66,1.15),'1.21.4':(292,6,72,.74,1.1),'1.21.10':(352,-9,56,.95,1.08),
'1.21.11':(108,-4,62,.55,1.1),'26.1':(128,8,72,.95,1.05),'26.2':(338,4,74,.42,1.1),'26.3':(205,4,74,.92,1.08),'26.4':(8,3,74,.7,1.12)}
def view(d,yaw,pitch,fov,gam,sat,w=960,h=540,ss=2):
    f=np.stack([np.asarray(Image.open(f'{d}/panorama_{i}.png').convert('RGB')) for i in range(6)]).astype(np.float32); n=f.shape[1]
    W,H=w*ss,h*ss; t=np.tan(np.radians(fov/2)); x,y=np.meshgrid((np.arange(W)+.5)/W*2-1,(np.arange(H)+.5)/H*2-1); x=x*t; y=-y*t*H/W; z=np.ones_like(x)
    p=np.radians(pitch); y,z=y*np.cos(p)+z*np.sin(p),z*np.cos(p)-y*np.sin(p); a=np.radians(yaw); x,z=x*np.cos(a)+z*np.sin(a),z*np.cos(a)-x*np.sin(a)
    ax,ay,az=abs(x),abs(y),abs(z); face=np.zeros(x.shape,int); u=np.zeros_like(x); v=np.zeros_like(x)
    for i,(m,U,D) in enumerate([((az>=ax)&(az>=ay)&(z>0),x,az),((ax>az)&(ax>=ay)&(x>0),-z,ax),((az>=ax)&(az>=ay)&(z<=0),-x,az),((ax>az)&(ax>=ay)&(x<=0),z,ax)]): face[m]=i; u[m]=(U/D)[m]; v[m]=(-y/D)[m]
    for i,s in((4,1),(5,-1)): m=(ay>ax)&(ay>az)&(y*s>0); face[m]=i; u[m]=(x/ay)[m]; v[m]=(s*z/ay)[m]
    q=lambda k:np.clip(((k+1)/2*n).astype(int),0,n-1); im=f[face,q(v),q(u)]/255
    im=im**gam; g=im.mean(2,keepdims=True); im=np.clip(g+(im-g)*sat,0,1)
    return Image.fromarray((im*255).astype('uint8')).resize((w,h),Image.BOX)
if __name__=='__main__':
    out=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../assets')
    for k,a in V.items(): view(f'{sys.argv[1]}/{k}',*a).save(f"{out}/ver_{k.replace('.','_')}.webp",quality=86,method=6)
