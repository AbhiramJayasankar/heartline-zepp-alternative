"""Shared Cycles primitives. Screen space is measured in frame widths."""
import bpy,sys,os,subprocess
import numpy as np
from math import pi, sin, cos
from mathutils import Vector
from numpy import exp, hypot
args=sys.argv[sys.argv.index('--')+1:]
W,S=map(int,args[:2]); H=round(W*119/128)
variants=args[2:]
bpy.ops.wm.read_factory_settings(use_empty=True)
s=bpy.context.scene
s.render.engine='CYCLES'
prefs=bpy.context.preferences.addons['cycles'].preferences
prefs.compute_device_type='OPTIX'
prefs.refresh_devices()
for device in prefs.devices:
    device.use=device.type=='OPTIX'
    if device.use:print('Rendering on',device.name,flush=True)
s.cycles.device='GPU'
s.cycles.samples=S
s.cycles.max_bounces=3
s.cycles.use_denoising=True
s.cycles.denoiser='OPTIX'
s.cycles.use_adaptive_sampling=False
s.render.resolution_x=W
s.render.resolution_y=H
s.render.resolution_percentage=100
s.render.image_settings.color_mode='RGB'
s.view_settings.look='AgX - Medium High Contrast'
s.world=bpy.data.worlds.new('Ambient')
bpy.ops.object.camera_add(rotation=(pi/2,0,0))
cam=s.camera=bpy.context.object
cam.data.lens=36
cam.data.clip_end=1800
def render(name):
    os.makedirs('work',exist_ok=True)
    s.render.filepath=os.path.abspath('work/'+name+'_raw.png')
    bpy.ops.render.render(write_still=True)
    subprocess.run(['python','grade.py',name,*variants],check=True)
def noise(x,y,k):
    grid=np.random.default_rng(k).uniform(-1,1,(512,512)).astype('f')
    i=np.floor(x).astype('i'); j=np.floor(y).astype('i')
    u=x-i; v=y-j
    u=u*u*(3-2*u); v=v*v*(3-2*v)
    return ((1-u)*grid[j%512,i%512]+u*grid[j%512,(i+1)%512])*(1-v)+((1-u)*grid[(j+1)%512,i%512]+u*grid[(j+1)%512,(i+1)%512])*v
def fb(x,y,k,n=6,fall=.52):
    f=0
    for i in range(n):
        f+=noise(x,y,k+i)*fall**i
        x,y=1.72*x+1.1*y,1.72*y-1.1*x
    return f
def sat(a):return np.clip(a,0,1)
def rgb(a,col):return a[...,None]*np.array(col,dtype='f')
def grid(x1,x2,n,y1,y2,m):
    return np.meshgrid(np.linspace(x1,x2,n,dtype='f'),np.linspace(y1,y2,m,dtype='f'))
def material(name,col,rough=.6,metal=0,air=None):
    m=bpy.data.materials.new(name);m.use_nodes=True
    p=m.node_tree.nodes.get('Principled BSDF')
    p.inputs[0].default_value=(*col,1)
    p.inputs['Roughness'].default_value=rough
    p.inputs['Metallic'].default_value=metal
    if air:
        p.inputs['Emission Color'].default_value=(*air,1)
        p.inputs['Emission Strength'].default_value=1
        m.cycles.emission_sampling='NONE'
    return m
def nodes(m):
    n=m.node_tree.nodes
    return n.new,m.node_tree.links.new,n.get('Principled BSDF')
def bump(m,scale,distance,detail=5,strength=.6):
    new,link,p=nodes(m)
    t=new('ShaderNodeTexNoise')
    t.inputs['Scale'].default_value=scale;t.inputs['Detail'].default_value=detail
    t.inputs['Roughness'].default_value=.64
    link(new('ShaderNodeTexCoord').outputs['Object'],t.inputs[0])
    b=new('ShaderNodeBump')
    b.inputs['Distance'].default_value=distance;b.inputs['Strength'].default_value=strength
    link(t.outputs[0],b.inputs['Height']);link(b.outputs[0],p.inputs['Normal'])
    return t.outputs[0],b.outputs[0]
def finish(ob,m,bevel=0):
    ob.data.materials.append(m)
    if bevel:
        b=ob.modifiers.new('Round edges','BEVEL');b.width=bevel;b.segments=4
        ob.modifiers.new('Normals','WEIGHTED_NORMAL')
    return ob
def surface(name,x,y,z,m,smooth=True):
    rows,cols=z.shape
    mesh=bpy.data.meshes.new(name)
    pts=np.stack(np.broadcast_arrays(x,y,z),axis=-1).astype('f')
    i=np.arange((rows-1)*cols,dtype='i').reshape(-1,cols)[:,:-1].ravel()
    q=np.stack((i,i+1,i+1+cols,i+cols),axis=-1)
    mesh.vertices.add(rows*cols);mesh.vertices.foreach_set('co',pts.ravel())
    mesh.loops.add(q.size);mesh.loops.foreach_set('vertex_index',q.ravel())
    mesh.polygons.add(len(i));mesh.polygons.foreach_set('loop_start',np.arange(len(i),dtype='i')*4)
    if smooth:mesh.polygons.foreach_set('use_smooth',np.ones(len(i),bool))
    mesh.update()
    ob=bpy.data.objects.new(name,mesh);s.collection.objects.link(ob)
    return finish(ob,m)
def sky(a,bottom,top,width=1.2,d=700):
    h,w=a.shape[:2]
    im=bpy.data.images.new('Radiance',w,h,float_buffer=True)
    im.pixels.foreach_set(np.dstack((a,np.ones((h,w),'f'))).astype('f').ravel());im.update()
    bpy.ops.mesh.primitive_plane_add(size=2,location=(0,d,d*(top+bottom)/2),rotation=(pi/2,0,0))
    ob=bpy.context.object;ob.visible_shadow=False;ob.scale=(d*width/2,d*(top-bottom)/2,1)
    ob.visible_diffuse=False
    m=material('Sky',(0,0,0));finish(ob,m)
    new,link,p=nodes(m)
    t=new('ShaderNodeTexImage');t.image=im
    e=new('ShaderNodeEmission');link(t.outputs[0],e.inputs[0])
    link(e.outputs[0],m.node_tree.nodes.get('Material Output').inputs[0])
    m.cycles.emission_sampling='NONE'
def light(kind,loc,power,col,size,target=(0,0,0)):
    bpy.ops.object.light_add(type=kind,location=loc)
    ob=bpy.context.object;ob.data.energy=power;ob.data.color=col
    ob.rotation_euler=(Vector(target)-Vector(loc)).to_track_quat('-Z','Y').to_euler()
    if kind=='SUN':ob.data.angle=size
    elif kind=='AREA':ob.data.size=size
    else:ob.data.shadow_soft_size=size
    return ob
def cyl(m,pos,r,h,edge=0,top=None,n=96,rot=(0,0,0)):
    bpy.ops.mesh.primitive_cone_add(vertices=n,radius1=r,radius2=r if top is None else top,depth=h,location=pos,rotation=rot)
    return finish(bpy.context.object,m,edge)
def ball(m,pos,scale):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=64,ring_count=40,location=pos)
    ob=finish(bpy.context.object,m);ob.scale=scale
    bpy.ops.object.shade_smooth()
    return ob
def torus(m,pos,r,t,rot=(0,0,0)):
    bpy.ops.mesh.primitive_torus_add(major_segments=128,minor_segments=16,major_radius=r,minor_radius=t,location=pos,rotation=rot)
    ob=finish(bpy.context.object,m);bpy.ops.object.shade_smooth()
    return ob
def box(m,pos,scale,edge=0,rot=(0,0,0)):
    bpy.ops.mesh.primitive_cube_add(location=pos,rotation=rot)
    ob=bpy.context.object;ob.scale=scale
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    return finish(ob,m,edge)
