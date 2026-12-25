import * as T from 'three';
const D=window.DATA;
const un=async b64=>{const b=Uint8Array.from(atob(b64),c=>c.charCodeAt(0));return new Response(new Blob([b]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer()};
const img=src=>new Promise((ok,no)=>{const i=new Image;i.onload=()=>ok(i);i.onerror=no;i.src=src});
const tex=async(src,near=true)=>{const t=new T.Texture(await img(src));t.colorSpace=T.SRGBColorSpace;if(near){t.magFilter=T.NearestFilter;t.minFilter=T.NearestFilter;t.generateMipmaps=false}t.needsUpdate=true;return t};
export const LOOK={
 x:{sun:[-.8,.75,-.25],sunC:0xfff0d8,sunI:2.8,sky:[0x5f95e8,0xb9d4f2],amb:0xbfd3ee,ambI:1.3,fog:0xb7d0ec,cloud:0xffffff},
 day:{sun:[.8,.75,-.25],sunC:0xfff0d8,sunI:2.8,sky:[0x5f95e8,0xb9d4f2],amb:0xbfd3ee,ambI:1.45,fog:0xb7d0ec,cloud:0xffffff},
 dusk:{sun:[-.9,.5,-.45],sunC:0xffb070,sunI:2.7,sky:[0x4d4a76,0xf3a269],amb:0x9b8bb4,ambI:1.2,fog:0xdd9a74,cloud:0xf0a898},
 morning:{sun:[.85,.6,-.45],sunC:0xffdfb0,sunI:2.5,sky:[0x6b98d6,0xf0dcc0],amb:0xb4c0d8,ambI:1.2,fog:0xdfd2c2,cloud:0xfff2e4},
};
export class Stage{
 constructor(canvas){
  const r=this.r=new T.WebGLRenderer({canvas,antialias:true,powerPreference:'high-performance'});
  r.shadowMap.enabled=true;r.shadowMap.type=T.PCFSoftShadowMap;r.toneMapping=T.NoToneMapping;
  this.s=new T.Scene;this.cam=new T.PerspectiveCamera(50,1,.1,400);this.cache={};this.people=[];this.t=0;
  this.sun=new T.DirectionalLight(0xffffff,2);this.sun.castShadow=true;const sh=this.sun.shadow;sh.mapSize.set(4096,4096);const c=sh.camera;c.left=c.bottom=-34;c.right=c.top=34;c.near=75.5;c.far=160;sh.bias=-.0006;sh.normalBias=.03;sh.radius=1.5;
  this.hemi=new T.HemisphereLight(0xffffff,0x8a8078,1);this.s.add(this.sun,this.sun.target,this.hemi);
  this.s.fog=new T.Fog(0xffffff,60,190);
  this.sky=new T.Mesh(new T.SphereGeometry(300,24,16),new T.ShaderMaterial({side:T.BackSide,depthWrite:false,fog:false,uniforms:{a:{value:new T.Color},b:{value:new T.Color}},vertexShader:'varying vec3 p;void main(){p=position;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}',fragmentShader:'uniform vec3 a,b;varying vec3 p;void main(){float h=clamp(normalize(p).y*2.2,0.,1.);gl_FragColor=vec4(mix(b,a,pow(h,.8)),1.);\n#include <colorspace_fragment>\n}'}));
  this.s.add(this.sky);
 }
 async init(){
  this.atlas=await tex(D.atlas);
  this.mat=new T.MeshLambertMaterial({map:this.atlas,vertexColors:true,alphaTest:.5,side:T.DoubleSide});
  this.mat.onBeforeCompile=s=>{s.vertexShader='attribute float bl;varying float vBl;\n'+s.vertexShader.replace('#include <begin_vertex>','#include <begin_vertex>\nvBl=bl;');
   s.fragmentShader='varying float vBl;\n'+s.fragmentShader.replace('#include <opaque_fragment>','outgoingLight+=diffuseColor.rgb*vec3(1.,.66,.34)*vBl*vBl*.95;\n#include <opaque_fragment>')};
  this.wmat=new T.MeshLambertMaterial({vertexColors:true,transparent:true,opacity:.78,map:this.waterTex=await tex(D.water)});this.waterTex.wrapS=this.waterTex.wrapT=T.RepeatWrapping;
  const ct=await tex(D.clouds);ct.wrapS=ct.wrapT=T.RepeatWrapping;ct.repeat.set(.42,.42);
  this.clouds=new T.Mesh(new T.PlaneGeometry(640,640),new T.MeshBasicMaterial({map:ct,transparent:true,opacity:.72,depthWrite:false,side:T.DoubleSide,fog:false}));this.clouds.rotation.x=-Math.PI/2;this.s.add(this.clouds);
  this.skins={};for(const k in D.skins)this.skins[k]=await tex(D.skins[k]);
 }
 async place(id){
  if(this.cache[id])return this.cache[id];
  const buf=await un(D.scenes[id]);const dv=new DataView(buf);const hl=dv.getUint32(0,true);const h=JSON.parse(new TextDecoder().decode(new Uint8Array(buf,4,hl)));let p=4+hl;const n=h.n,v=n*4;
  const i16=c=>{const a=new Int16Array(buf.slice(p,p+c*2));p+=c*2;return a},u8=c=>{const a=new Uint8Array(buf,p,c);p+=c;return a};
  const P=i16(v*3),C=u8(v*3),UV=u8(v*2),B=u8(v),N=new Int8Array(buf,p,n*3);p+=n*3;if((3*n)%2)p++;if(p%2)p++;
  const X=new Uint16Array(buf.slice(p,p+n*2));p+=n*2;const WP=i16(h.w*12),WC=u8(h.w*3),H=u8(96*96);
  const g=D.grid,pos=new Float32Array(v*3),col=new Float32Array(v*3),uv=new Float32Array(v*2),bl=new Float32Array(v),no=new Float32Array(v*3),ix=new Uint32Array(n*6);
  const lin=c=>Math.pow(c/255,2.0);
  for(let i=0;i<v;i++){const q=i>>2;for(let k=0;k<3;k++){pos[i*3+k]=P[k*v+i]/64;col[i*3+k]=lin(C[k*v+i]);no[i*3+k]=N[k*n+q]/127}
   const tx=X[q]%g,ty=Math.floor(X[q]/g),e=.002;let a=UV[i]/32,b=UV[v+i]/32;a=Math.min(1-e,Math.max(e,a));b=Math.min(1-e,Math.max(e,b));uv[i*2]=(tx+a)/g;uv[i*2+1]=1-(ty+b)/g;bl[i]=B[i]/255}
  // plants are lit like the ground they stand on
  for(let q=0;q<n;q++){if(Math.abs(no[q*12])>.1&&Math.abs(no[q*12+2])>.1)for(let k=0;k<4;k++){no[(q*4+k)*3]=0;no[(q*4+k)*3+1]=1;no[(q*4+k)*3+2]=0}
   const o=q*4;ix.set([o,o+1,o+2,o,o+2,o+3],q*6)}
  const ge=new T.BufferGeometry;ge.setAttribute('position',new T.BufferAttribute(pos,3));ge.setAttribute('color',new T.BufferAttribute(col,3));ge.setAttribute('uv',new T.BufferAttribute(uv,2));ge.setAttribute('bl',new T.BufferAttribute(bl,1));ge.setAttribute('normal',new T.BufferAttribute(no,3));ge.setIndex(new T.BufferAttribute(ix,1));
  const m=new T.Mesh(ge,this.mat);m.castShadow=m.receiveShadow=true;m.frustumCulled=false;const G=new T.Group;G.add(m);
  if(h.w){const w=h.w*4,wp=new Float32Array(w*3),wc=new Float32Array(w*3),wu=new Float32Array(w*2),wn=new Float32Array(w*3),wi=new Uint32Array(h.w*6);
   for(let i=0;i<w;i++){for(let k=0;k<3;k++){wp[i*3+k]=WP[k*w+i]/64;wc[i*3+k]=lin(WC[(i>>2)*3+k])*1.5}wn[i*3+1]=1;wu[i*2]=wp[i*3];wu[i*2+1]=wp[i*3+2]}
   for(let q=0;q<h.w;q++){const o=q*4;wi.set([o,o+1,o+2,o,o+2,o+3],q*6)}
   const wg=new T.BufferGeometry;wg.setAttribute('position',new T.BufferAttribute(wp,3));wg.setAttribute('color',new T.BufferAttribute(wc,3));wg.setAttribute('uv',new T.BufferAttribute(wu,2));wg.setAttribute('normal',new T.BufferAttribute(wn,3));wg.setIndex(new T.BufferAttribute(wi,1));const wm=new T.Mesh(wg,this.wmat);wm.receiveShadow=true;G.add(wm)}
  return this.cache[id]={g:G,pos:h.pos,yaw:h.yaw*Math.PI/180,H};
 }
 look(name){const l=LOOK[name];this.sunDir=new T.Vector3(...l.sun).normalize();this.sun.color.set(l.sunC);this.sun.intensity=l.sunI;this.hemi.color.set(l.amb);this.hemi.intensity=l.ambI;this.sky.material.uniforms.a.value.set(l.sky[0]);this.sky.material.uniforms.b.value.set(l.sky[1]);this.s.fog.color.set(l.fog);this.clouds.material.color.set(l.cloud)}
 async show(id,look,c){if(this.now)this.s.remove(this.now.g);this.now=await this.place(id);this.conf=c;this.s.add(this.now.g);
  // light turns with the place, so the shadow always falls the same way
  this.look(look);const l=LOOK[look].sun;this.sunDir=this.at(l[0],l[2],0).sub(this.at(0,0,0)).setY(l[1]).normalize();
  const o=this.at(0,c.f,0);this.sun.target.position.set(o.x,o.y,o.z);this.sun.position.copy(this.sun.target.position).addScaledVector(this.sunDir,80);this.clouds.position.set(o.x,o.y+62,o.z)}
 // right, forward, up from the spot -> world
 at(r,f,u,ground){const n=this.now,s=-Math.sin(n.yaw),c=Math.cos(n.yaw);const x=n.pos[0]+s*f-c*r,z=n.pos[2]+c*f+s*r*1;let y=n.pos[1]+(u||0);if(ground){const h=n.H[Math.floor(z)*96+Math.floor(x)];y=h||n.pos[1]}return new T.Vector3(x,y,z)}
 player(skin){
  const t=this.skins[skin],G=new T.Group,mat=new T.MeshLambertMaterial({map:t,alphaTest:.5}),mo=new T.MeshLambertMaterial({map:t,alphaTest:.5,side:T.DoubleSide});
  const box=(w,h,d,u,v,o)=>{const k=o?(w==8&&h==8?1:.5):0,g=new T.BoxGeometry(w+k,h+k,d+k),a=g.attributes.uv;
   const f=[[u+d+w,v+d,d,h],[u,v+d,d,h],[u+d,v,w,d],[u+d+w,v,w,d],[u+d,v+d,w,h],[u+2*d+w,v+d,w,h]];
   f.forEach(([x,y,W,H],i)=>{const x0=x/64+.0004,x1=(x+W)/64-.0004,y0=1-y/64-.0004,y1=1-(y+H)/64+.0004;[[x0,y0],[x1,y0],[x0,y1],[x1,y1]].forEach((q,j)=>a.setXY(i*4+j,...q))});
   const m=new T.Mesh(g,o?mo:mat);m.castShadow=true;m.receiveShadow=true;return m};
  const part=(w,h,d,uv,ov,px,py,off)=>{const g=new T.Group;g.position.set(px,py,0);const a=box(w,h,d,...uv),b=box(w,h,d,...ov,1);a.position.y=b.position.y=off;g.add(a,b);G.add(g);return g};
  const P={head:part(8,8,8,[0,0],[32,0],0,24,4),body:part(8,12,4,[16,16],[16,32],0,24,-6),ra:part(4,12,4,[40,16],[40,32],-6,22,-4),la:part(4,12,4,[32,48],[48,48],6,22,-4),rl:part(4,12,4,[0,16],[0,32],-2,12,-6),ll:part(4,12,4,[16,48],[0,48],2,12,-6)};
  const W=new T.Group;W.add(G);G.scale.setScalar(.9375/16);W.P=P;W.seed=Math.random()*9;this.s.add(W);return W;
 }
 ghost(){const g=this.player('steve');g.traverse(m=>{if(m.isMesh){m.material=new T.MeshBasicMaterial({color:0xffffff,transparent:true,opacity:.2,depthWrite:false});m.castShadow=m.receiveShadow=false}});for(const k in g.P)g.P[k].children[1].visible=false;return g}
 async wings(p,id){if(p.wid==id)return;p.wid=id;if(p.w){p.P.body.remove(p.w);p.w=null}if(!id)return;const W=D.wings3[id];const buf=await un(W.b),dv=new DataView(buf);let o=8;const n=dv.getInt32(o);o+=4;const t=await tex(W.t,false);t.flipY=false;t.needsUpdate=true;const G=new T.Group;G.halves=[];
  for(let h=0;h<n;h++){const H=[0,1,2].map(i=>dv.getFloat32(o+i*4));o+=16;const c=dv.getInt32(o);o+=4;const P=new Float32Array(c*3),N=new Float32Array(c*3),U=new Float32Array(c*2);let sd=0;for(let v=0;v<c;v++){for(let k=0;k<3;k++){P[v*3+k]=(dv.getFloat32(o+k*4)-H[k])*W.s*16;N[v*3+k]=dv.getFloat32(o+12+k*4)}U[v*2]=dv.getFloat32(o+24);U[v*2+1]=dv.getFloat32(o+28);sd+=P[v*3];o+=32}const m=dv.getInt32(o);o+=4;const I=new Uint32Array(m);for(let k=0;k<m;k++,o+=4)I[k]=dv.getInt32(o);
   const g=new T.BufferGeometry;g.setAttribute('position',new T.BufferAttribute(P,3));g.setAttribute('normal',new T.BufferAttribute(N,3));g.setAttribute('uv',new T.BufferAttribute(U,2));g.setIndex(new T.BufferAttribute(I,1));const M=new T.Mesh(g,new T.MeshLambertMaterial({map:t,side:T.DoubleSide,alphaTest:.3}));M.castShadow=M.receiveShadow=true;const s=sd<0?-1:1;M.position.set(s*.8,-3.5,-2.4);M.sd=s;G.add(M);G.halves.push(M)}
  if(p.wid!=id)return;p.w=G;p.P.body.add(G)}
 async cloak(p,src){if(p.c){p.P.body.remove(p.c);p.c=null}if(!src)return;const g=new T.BoxGeometry(10,16,1),e=new T.MeshLambertMaterial({color:0x0c0c0e}),f=new T.MeshLambertMaterial({map:await tex(src)});const m=new T.Group,b=new T.Mesh(g,[e,e,e,e,e,f]);b.position.y=-8;b.castShadow=true;m.add(b);m.position.set(0,0,-2.6);m.rotation.x=.13;p.c=m;p.P.body.add(m)}
 async petModel(id){const M=D.pets3[id],t=await tex(M.t,M.px),mat=new T.MeshLambertMaterial({map:t,alphaTest:.5}),R=new T.Group,N=[];for(const n of M.n){let o;if(n.pos){const g=new T.BufferGeometry;g.setAttribute('position',new T.BufferAttribute(new Float32Array(n.pos),3));g.setAttribute('uv',new T.BufferAttribute(new Float32Array(n.uv),2));const q=n.pos.length/12,I=[];for(let i=0;i<q;i++){const k=i*4;I.push(k,k+2,k+1,k+2,k+3,k+1)}g.setIndex(I);g.computeVertexNormals();o=new T.Mesh(g,mat);o.castShadow=o.receiveShadow=true}else o=new T.Group;(n.parent<0?R:N[n.parent]).add(o);N.push(o)}R.M=M;R.N=N;const W=new T.Group;W.add(R);W.scale.setScalar(1/16);W.R=R;this.pose(W,0);return W}
 pose(W,t){const R=W.R,M=R.M,f=(t*10)%M.f,i=Math.floor(f),a=f-i,j=(i+1)%M.f;const v=(A,n)=>{if(A.length==n)return A;const o=[];for(let k=0;k<n;k++)o.push(A[i*n+k]*(1-a)+A[j*n+k]*a);return o};const set=(o,c)=>{o.position.fromArray(v(c.p,3));o.quaternion.fromArray(v(c.q,4)).normalize();o.scale.fromArray(v(c.s,3))};set(R,M.r);R.N.forEach((o,k)=>{const c=M.a[k];set(o,c);if(c.v)o.visible=!!c.v[c.v.length>1?i:0]})}
 async pet(id,p){if(this.pm&&this.pm.id!=id||!id){if(this.pm)this.s.remove(this.pm);this.pm=null}if(!id)return;let m=this.pm;if(!m){const tk=this.pk={};m=await this.petModel(id);if(this.pk!=tk)return;m.pid=id;this.pm=m;this.s.add(m)}const d=this.at(...(this.close?(this.back?[-.86,.1,0]:[.82,.12,0]):[.95,-.75,0])).sub(this.at(0,0,0));m.position.copy(p.position).add(d);const M=D.pets3[id];m.position.y=p.position.y+M.y/16*.72;m.rotation.y=-this.now.yaw+Math.PI+(this.close&&this.back?2.2:.25)}
 // a player in one frame of an emote (parts: x,y,z,rx,ry,rz in the game's axes)
 emote(F){const S=new T.Scene,c=new T.PerspectiveCamera(26,1.3,.1,50);S.add(new T.HemisphereLight(0xffffff,0x9a9390,2.3));const L=new T.DirectionalLight(0xffffff,2);L.position.set(-2,3,3);S.add(L);const p=this.player('alex');this.s.remove(p);['head','body','ra','la','rl','ll'].forEach((k,i)=>{const g=p.P[k],[x,y,z,a,b,d]=F[i],off=k=='ra'?-1:k=='la'?1:0;g.children.forEach(m=>m.position.x=off);g.position.set(x,24-y,-z);g.rotation.set(a,-b,-d,'ZYX')});p.rotation.y=-.35;S.add(p);S.updateMatrixWorld(true);const b=new T.Box3().setFromObject(p,true),z=b.getSize(new T.Vector3),m=b.getCenter(new T.Vector3),h=Math.max(z.y,z.x/1.3)*.54;c.position.set(m.x,m.y+.35,m.z+h/Math.tan(13*Math.PI/180)+z.z/2);c.lookAt(m);const r=new T.WebGLRenderer({alpha:true,antialias:true,preserveDrawingBuffer:true});r.setSize(416,320);r.render(S,c);const u=r.domElement.toDataURL();r.dispose();return u}
 // how much of the way from the player to the camera is free of blocks (1 = all of it)
 near(p){const key=this.now.g.uuid+p.x.toFixed(1)+p.z.toFixed(1);if(this.nk==key)return this.nt;this.nk=key;const o=[],a=new T.Vector3,b=new T.Vector3,c=new T.Vector3,n=new T.Vector3,e=new T.Vector3;this.now.g.updateMatrixWorld(true);this.now.g.traverse(m=>{if(!m.isMesh)return;const P=m.geometry.attributes.position,I=m.geometry.index,N=I?I.count:P.count;for(let i=0;i<N;i+=3){const g=k=>I?I.getX(i+k):i+k;a.fromBufferAttribute(P,g(0)).applyMatrix4(m.matrixWorld);if(Math.abs(a.x-p.x)>8||Math.abs(a.z-p.z)>8||Math.abs(a.y-p.y)>8)continue;b.fromBufferAttribute(P,g(1)).applyMatrix4(m.matrixWorld);c.fromBufferAttribute(P,g(2)).applyMatrix4(m.matrixWorld);n.copy(b).sub(a).cross(e.copy(c).sub(a)).normalize();if(Math.max(Math.abs(n.x),Math.abs(n.y),Math.abs(n.z))<.95)continue;o.push(a.x,a.y,a.z,b.x-a.x,b.y-a.y,b.z-a.z,c.x-a.x,c.y-a.y,c.z-a.z)}});return this.nt=new Float32Array(o)}
 free(p,cam){const t=this.near(p);let best=1;const sx=cam.z-p.z,sz=p.x-cam.x,sl=Math.hypot(sx,sz)||1;for(const [h,w] of [[.45,0],[1.2,-.45],[1.2,.45],[1.75,0]]){const ox=p.x+sx/sl*w,oy=p.y+h,oz=p.z+sz/sl*w,dx=cam.x-ox,dy=cam.y-oy,dz=cam.z-oz;for(let i=0;i<t.length;i+=9){const ax=t[i+3],ay=t[i+4],az=t[i+5],bx=t[i+6],by=t[i+7],bz=t[i+8],px=dy*bz-dz*by,py=dz*bx-dx*bz,pz=dx*by-dy*bx,d=ax*px+ay*py+az*pz;if(Math.abs(d)<1e-7)continue;const qx=ox-t[i],qy=oy-t[i+1],qz=oz-t[i+2],u=(qx*px+qy*py+qz*pz)/d;if(u<0||u>1)continue;const rx=qy*az-qz*ay,ry=qz*ax-qx*az,rz=qx*ay-qy*ax,v=(dx*rx+dy*ry+dz*rz)/d;if(v<0||u+v>1)continue;const s=(bx*rx+by*ry+bz*rz)/d;if(s>.02&&s<1.06&&!(h<1&&s<.3))best=Math.min(best,Math.max(.05,s-.07))}}return best}
 // one item on its own, for the shop pictures
 async thumb(kind,id){const S=new T.Scene,c=new T.PerspectiveCamera(28,1.3,.1,50);S.add(new T.HemisphereLight(0xffffff,0x9a9390,2.3));const L=new T.DirectionalLight(0xffffff,2);L.position.set(-2,3,3);S.add(L);let o;if(kind=='pet'){o=await this.petModel(id);this.pose(o,2.5);o.rotation.y=-.55}else{const p={P:{body:new T.Group}};await this.wings(p,id);o=new T.Group;o.add(p.w);o.scale.setScalar(1/16);p.w.halves.forEach(h=>h.rotation.y=h.sd*.12);o.rotation.y=Math.PI}
  S.add(o);S.updateMatrixWorld(true);const b=new T.Box3().setFromObject(o,true),z=b.getSize(new T.Vector3),m=b.getCenter(new T.Vector3);const h=Math.max(z.y,Math.max(z.x,z.z*.8)/1.3)*.56;c.position.set(m.x,m.y+(kind=='pet'?.28*h/.25*.6:0),m.z+h/Math.tan(14*Math.PI/180)+z.z/2);c.lookAt(m);
  const r=new T.WebGLRenderer({alpha:true,antialias:true,preserveDrawingBuffer:true});r.setSize(416,320);r.render(S,c);const u=r.domElement.toDataURL();r.dispose();return u}
 resize(w,h,dpr){this.r.setPixelRatio(dpr);this.r.setSize(w,h,false);this.cam.aspect=w/h;this.cam.updateProjectionMatrix()}
 project(v){const q=v.clone().project(this.cam);return[(q.x+1)/2,(1-q.y)/2,q.z]}
 frame(dt){this.t+=dt;const t=this.t;this.waterTex.offset.y=t*.03%1;this.clouds.material.map.offset.x=t*.0004;
  for(const p of this.people){const s=p.seed,a=p.P;a.ra.rotation.z=-.05-Math.sin(t*1.3+s)*.025+(p.wave?0:0);a.la.rotation.z=.05+Math.sin(t*1.3+s)*.025;a.ra.rotation.x=Math.sin(t*.9+s)*.04;a.la.rotation.x=-a.ra.rotation.x;a.head.rotation.y=(p.look||0)+Math.sin(t*.35+s)*.12;a.head.rotation.x=.02+Math.sin(t*.5+s)*.03;if(p.wave){a.ra.rotation.z=-2.5+Math.sin(t*5)*.18}}
  for(const p of this.people)if(p.w)for(const h of p.w.halves)h.rotation.y=h.sd*(.5+Math.sin(t*1.5)*.13);if(this.pm)this.pose(this.pm,t);this.sky.position.copy(this.cam.position);this.r.render(this.s,this.cam)}
}
