"""blender -b -t 4 -P heart.py -- [width samples output_directory [state]]"""
import bpy, numpy as np, math, os, sys, time, subprocess
from mathutils import Vector
a=sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []
W=int(a[0]) if a else 1600
H=round(W*103/160); samples=int(a[1]) if len(a)>1 else 5
out=os.path.abspath(a[2] if len(a)>2 else '.'); os.makedirs(out,exist_ok=True)
states=['calm','medium','rugged']
sin,exp=np.sin,np.exp
def noise(x,y,k):
    rng=np.random.default_rng(k)
    grid=rng.uniform(-1,1,(512,512)).astype('f')
    i=np.floor(x).astype('i'); j=np.floor(y).astype('i')
    u=x-i; v=y-j
    u=u*u*(3-2*u); v=v*v*(3-2*v)
    return ((1-u)*grid[j%512,i%512]+u*grid[j%512,(i+1)%512])*(1-v)+((1-u)*grid[(j+1)%512,i%512]+u*grid[(j+1)%512,(i+1)%512])*v
def fb(x,y,k,n,fall=.5):
    f=0
    for i in range(n):
        f+=noise(x,y,k+i)*fall**i
        x,y=1.72*x+1.1*y,1.72*y-1.1*x
    return f
def scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s=bpy.context.scene; s.render.engine='CYCLES'
    s.cycles.samples=samples; s.cycles.max_bounces=1; s.cycles.use_denoising=True
    s.render.resolution_x=W; s.render.resolution_y=H; s.render.resolution_percentage=100
    s.render.image_settings.color_mode='RGB'
    s.view_settings.view_transform='AgX'; s.view_settings.look='AgX - Medium High Contrast'
    cam=bpy.data.cameras.new('High pass'); cam.type='ORTHO'; cam.ortho_scale=100
    obj=bpy.data.objects.new('Camera',cam); s.collection.objects.link(obj)
    obj.location=(0,-100,28); obj.rotation_euler=(math.atan2(1,.28),0,0); s.camera=obj
    world=bpy.data.worlds.new('Twilight'); s.world=world; world.color=(.055,.065,.16)
    sun=bpy.data.lights.new('Raking light','SUN'); sun.energy=8; sun.color=(1,.23,.32); sun.angle=.07
    obj=bpy.data.objects.new('Light',sun); s.collection.objects.link(obj)
    obj.rotation_euler=Vector((-.86,-.5,-.32)).to_track_quat('-Z','Y').to_euler()
    return s
def surface(name,x,y,z,col,rock=None):
    rows,cols=z.shape
    m=bpy.data.meshes.new(name)
    pts=np.stack(np.broadcast_arrays(x,y,z),axis=-1).astype('f')
    i=np.arange((rows-1)*cols,dtype='i').reshape(-1,cols)[:,:-1].ravel()
    q=np.stack((i,i+1,i+1+cols,i+cols),axis=-1)
    m.vertices.add(rows*cols); m.vertices.foreach_set('co',pts.ravel())
    m.loops.add(q.size); m.loops.foreach_set('vertex_index',q.ravel())
    m.polygons.add(len(i)); m.polygons.foreach_set('loop_start',np.arange(len(i),dtype='i')*4)
    m.polygons.foreach_set('use_smooth',np.ones(len(i),bool)); m.update()
    obj=bpy.data.objects.new(name,m); bpy.context.collection.objects.link(obj)
    mat=bpy.data.materials.new(name); mat.use_nodes=True; m.materials.append(mat)
    n=mat.node_tree.nodes; link=mat.node_tree.links.new
    def attr(key,c):
        layer=m.attributes.new(key,'FLOAT_VECTOR','POINT')
        layer.data.foreach_set('vector',np.stack(c,-1).astype('f').ravel())
        t=n.new('ShaderNodeAttribute'); t.attribute_name=key
        return t.outputs['Vector']
    e=n.new('ShaderNodeEmission'); link(attr('air',col),e.inputs[0]); shader=e.outputs[0]
    if rock is not None:
        b=n.new('ShaderNodeBsdfDiffuse'); link(attr('stone',rock),b.inputs[0])
        tex=n.new('ShaderNodeTexNoise'); tex.inputs['Scale'].default_value=4; tex.inputs['Detail'].default_value=5
        link(n.new('ShaderNodeTexCoord').outputs['Object'],tex.inputs[0])
        bump=n.new('ShaderNodeBump'); bump.inputs['Distance'].default_value=.065; bump.inputs['Strength'].default_value=.6
        link(tex.outputs[0],bump.inputs['Height']); link(bump.outputs[0],b.inputs['Normal'])
        add=n.new('ShaderNodeAddShader'); link(shader,add.inputs[0]); link(b.outputs[0],add.inputs[1]); shader=add.outputs[0]
    else:
        obj.visible_shadow=False; obj.visible_diffuse=False; mat.cycles.emission_sampling='NONE'
    mat.cycles.emission_sampling='NONE'
    link(shader,n.get('Material Output').inputs[0])
def sky():
    x,z=np.meshgrid(np.linspace(-52,52,650),np.linspace(-5,35,300))
    h=z-16; r=np.hypot((x-13)*.62,h-2)
    cloud=fb(x/14,z/2.2,65,7,.56)
    strength=exp(-h*.09)*(1+.16*cloud)+.15
    glow=6*exp(-r*.18)+1.4*exp(-r*.06)
    shade=exp(-.006*np.maximum(h,0)**2)
    strength*=shade
    glow*=shade
    surface('Rose cirrus' ,x,195,z-195*.28,(.085+1.18*strength+glow,.12*strength+.024+.38*glow,.19*strength+.15+.32*glow))
def mountain(i,state):
    k=104+i*23
    x,t=np.meshgrid(np.linspace(-56,56,1040 if W>800 else 610,dtype='f'),np.linspace(-40 if i==0 else -17,15,240 if W>800 else 145,dtype='f'))
    y=i*19+t
    center=[-44,43,-47,31,-34,24,-27,38,4][i]
    mass=exp(-((x-center)/[34,30,32,27,29,22,38,23,50][i])**2)
    d=t-4*sin(x*.062+i*2.5)-[.5,1.6,2][state]*fb(x/14,y/23,k,4)
    u=x+[.48,1.7,2.4][state]*fb(x/9,y/12,k+5,4); v=d+[.32,1.2,1.6][state]*fb(x/7,y/10,k+9,4)
    ridge=fb(u/12,v/16,k+14,7,[.33,.5,.53][state])
    steep=[.026,.46,1][state]
    rough=0
    for j in range(7):
        w=2.1**j/7
        rough+=(.34-abs(noise(u*w,v*w*.57,k+31+j)))*.51**j
    a=[3,4.5,6][state]*(.55+.45*mass)
    profile=np.sqrt(d*d+[20,4,.5][state])
    height=[-22,-18,-12,-8,-4,0,6,10,14][i]+mass*[6,9,8,9,6,8,6,5,3][i]
    z=height-i*19*.28-(profile-[4.47,2,.71][state])*[.69,.92,1.3][state]+a*(.54*ridge+steep*rough)
    if i==5:z+=state**1.65*5.7*np.maximum(0,1-np.abs(u-25)/17)
    screen=z+y*.28
    mist=np.maximum(0,(y+6)/165)**2.65
    mist*=np.clip(1+.12*ridge+.085*(height-screen),.62,2)
    glow=exp(-((x-13)/26)**2-((screen-17)/17)**2)
    light=mist*(.67+1.75*glow)
    tint=(.003+light,.003+.034*light+.11*glow*light,.009+.119*light+.11*glow*light)
    rock=np.clip((screen+24)/19,.035,1)*(.23+.035*rough)*np.clip((y+6)/50,.04,1)*(1-.75*mist)
    surface('Range '+str(i),x,y,z,tint,(rock,rock*.24,rock*.32))
for j,name in enumerate(states):
    if len(a)>3 and a[3]!=name: continue
    start=time.perf_counter(); s=scene(); sky()
    for i in range(9):mountain(i,j)
    s.render.filepath=os.path.join(out,'heart_'+name+'.png')
    bpy.ops.render.render(write_still=True)
    print('DONE',name,round(time.perf_counter()-start,2),flush=True)
if len(a)<4:
    subprocess.run(['python','-c',"""
from PIL import Image
import sys,os
os.chdir(sys.argv[1])
sheet=Image.new('RGB',(1500,322))
for i,n in enumerate(['calm','medium','rugged']):
    im=Image.open('heart_'+n+'.png')
    sheet.paste(im.resize((500,322),Image.Resampling.LANCZOS),(500*i,0))
sheet.save('sheet.jpg',quality=96,subsampling=0)
""",out],check=True)

