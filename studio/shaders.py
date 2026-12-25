# Writes the SPIR-V copies of the studio's post shaders (26.3+) and all of its effect files. Run it after changing one.
import re,json,glob,os
os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)),'../src/client/resources/assets/velo-client'))
for n in ('mix','look','depth','light','cut','soft','glass'):
    s=open(f'shaders/post/velo_studio_{n}.fsh').read()
    s=s.replace('#version 330\n','#version 330\n#extension GL_ARB_separate_shader_objects : require\n',1).replace('\nin vec2 texCoord','\nlayout(location = 0) in vec2 texCoord').replace('\nout vec4 fragColor','\nlayout(location = 0) out vec4 fragColor')
    open(f'shaders/post/velo_studio_{n}_spirv.fsh','w').write(s)
for f in glob.glob('post_effect/studio_*'): os.remove(f)
def tex(name,loc,w,h,lin): return {"sampler_name":name,"location":"velo-client:"+loc,"width":w,"height":h,"bilinear":lin}
def write(kind,i,sp):
    ins=[{"sampler_name":"In","target":"minecraft:main","bilinear":True}]
    if kind=='mix': ins+=[tex("LayerA",f"studio_mix_{i}_a",16,16,True),tex("LayerB",f"studio_mix_{i}_b",16,16,True)]
    if kind=='mix': ins+=[tex("DepthA",f"studio_mix_{i}_da",16,16,False),tex("DepthB",f"studio_mix_{i}_db",16,16,False)]
    if kind=='light': ins+=[tex("Depth",f"studio_light_{i}_d",16,16,False),tex("Shape",f"studio_light_{i}_s",16,16,True)]
    if kind=='cut': ins+=[tex("Frame",f"studio_cut_f",16,16,False),tex("Data",f"studio_cut_d",16,16,False),tex("Depth",f"studio_cut_a",16,16,False),tex("Before",f"studio_cut_b",16,16,False)]
    if kind=='depth' and i==1: ins.append(tex("InDepth","studio_depth_1_d",16,16,False))
    elif kind=='depth': ins.append({"sampler_name":"InDepth","target":"minecraft:main","use_depth_buffer":True})
    ins.append(tex("Params",f"studio_{kind}_{i}_p",256,1,False))
    suf='_spirv' if sp else ''
    d={"targets":{"swap":{}},"passes":[
     {"vertex_shader":"minecraft:core/screenquad","fragment_shader":f"velo-client:post/velo_studio_{kind}{suf}","inputs":ins,"output":"swap"},
     {"vertex_shader":"minecraft:core/screenquad","fragment_shader":"minecraft:post/blit","inputs":[{"sampler_name":"In","target":"swap"}],"output":"minecraft:main",
      "uniforms":{"BlitConfig":[{"name":"ColorModulate","type":"vec4","value":[1.0,1.0,1.0,1.0]}]}}]}
    json.dump(d,open(f'post_effect/studio_{kind}_{i}{suf}.json','w'),indent=4)
def glass(sp):
    suf='_spirv' if sp else ''
    quad="minecraft:core/screenquad"
    steps=[("near",480,270),("b",240,135),("c",120,68),("d",60,34),("e",120,68),("soft",240,135)]
    passes=[]; last="minecraft:main"
    for n,w,h in steps:
        passes.append({"vertex_shader":quad,"fragment_shader":"velo-client:post/velo_studio_soft"+suf,"inputs":[{"sampler_name":"In","target":last,"bilinear":True}],"output":n}); last=n
    passes.append({"vertex_shader":quad,"fragment_shader":"velo-client:post/velo_studio_glass"+suf,"inputs":[{"sampler_name":"In","target":"minecraft:main","bilinear":True},
        {"sampler_name":"Near","target":"near","bilinear":True},{"sampler_name":"Soft","target":"soft","bilinear":True},tex("Params","studio_glass_p",256,1,False)],"output":"swap"})
    passes.append({"vertex_shader":quad,"fragment_shader":"minecraft:post/blit","inputs":[{"sampler_name":"In","target":"swap"}],"output":"minecraft:main",
        "uniforms":{"BlitConfig":[{"name":"ColorModulate","type":"vec4","value":[1.0,1.0,1.0,1.0]}]}})
    targets={n:{"width":w,"height":h} for n,w,h in steps}; targets["swap"]={}
    json.dump({"targets":targets,"passes":passes},open(f'post_effect/studio_glass{suf}.json','w'),indent=4)
for sp in (0,1):
    glass(sp)
    for i in range(16): write('mix',i,sp)
    for i in range(4): write('look',i,sp)
    for i in range(2): write('depth',i,sp)
    for i in range(5): write('cut',i,sp)
    for i in range(16): write('light',i,sp)
