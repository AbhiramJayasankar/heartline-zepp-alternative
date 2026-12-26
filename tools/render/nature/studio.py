"""Shared Cycles setup, mesh helpers and output transform for Heartline."""
import os, sys, subprocess, numpy as np
from numpy import sin, cos, exp, pi, clip, sqrt

def finish(name):
    from PIL import Image, ImageFilter
    im=Image.open('work/'+name+'.png').convert('RGB')
    w,h=im.size
    tree=name.startswith('tree')
    x,y=np.meshgrid(np.arange(w)/w,np.arange(h)/h)
    rgb=np.asarray(im)/255.
    if tree:
        flare=exp(-np.hypot(x-.676,(y-.43)*.93)*15)
        rgb+=flare[...,None]*[.65,.38,.09]*(1-rgb)
        rgb[:,:,1]+=.052*(rgb[:,:,0]-rgb[:,:,2])
        rgb[:,:,2]*=.92
    else:
        # Dusk: the sky deepens upwards so a white title reads on it, and stray light keeps to jade.
        lum=(rgb*[.21,.72,.07]).sum(-1,keepdims=True)
        rgb=lum*[.74,1.06,1.0]*.55+rgb*[.80,1.,.97]*.45
        rgb*=(.30+.70*clip(y/.42,0,1)**1.25)[...,None]
    hot=Image.fromarray(np.uint8(255*clip((rgb-.68)*3.1,0,1)))
    glow=lambda r: np.asarray(hot.filter(ImageFilter.GaussianBlur(w*r)))/255
    rgb+=(.14*glow(.012)+.17*glow(.048))*(1-rgb)
    rgb*=1-.27*((x-.5)**2+(y-.46)**2)[...,None]
    f=clip((y-.58)/.22,0,1)
    base=np.array([11,8,6] if tree else [4,10,11])
    rgb=rgb*(1-f*f*(3-2*f))[...,None]*255+base*(1-clip(rgb*3,0,1)*(1-f[...,None]))
    rgb+=np.random.default_rng(3).normal(0,.52,(h,w,1))
    im=Image.fromarray(np.uint8(clip(rgb+.5,0,255)))
    if w>=1280:
        im=im.resize((1280,1190),Image.Resampling.LANCZOS)
        im.save('out/'+name+'.webp',quality=88,method=6)
    else:
        im.save('work/'+name+'_view.png')

if __name__=='__main__':
    for name in sys.argv[1:]: finish(name)
    sys.exit()
import bpy
from mathutils import Vector
args=sys.argv[sys.argv.index('--')+1:]
W,S=map(int,args[:2])
H=round(W*119/128)
def obj(data):
    o=bpy.data.objects.new(data.name,data)
    bpy.context.scene.collection.objects.link(o)
    return o

def setup(distance,width,z,shift,ambient):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s=bpy.context.scene
    s.render.engine='CYCLES'
    pref=bpy.context.preferences.addons['cycles'].preferences
    for device in ('OPTIX','CUDA'):
        pref.compute_device_type=device
        pref.refresh_devices()
        for d in pref.devices: d.use=d.type==device
        if any(d.use for d in pref.devices): break
    print('GPU',[(d.name,d.type) for d in pref.devices if d.use])
    s.cycles.device='GPU'
    s.cycles.samples=S
    s.cycles.use_denoising=True
    s.cycles.denoiser='OPENIMAGEDENOISE'
    s.cycles.max_bounces=3
    s.cycles.use_adaptive_sampling=False
    s.render.resolution_x=W
    s.render.resolution_y=H
    s.render.resolution_percentage=100
    s.render.image_settings.color_mode='RGB'
    s.view_settings.view_transform='AgX'
    s.view_settings.look='AgX - Medium High Contrast'
    cam=bpy.data.cameras.new('Portrait')
    cam.lens=36*distance/width
    cam.shift_y=shift
    cam.clip_end=2000
    s.camera=obj(cam)
    s.camera.location=(0,-distance,z)
    s.camera.rotation_euler=(pi/2,0,0)
    s.world=bpy.data.worlds.new('Skylight')
    s.world.color=ambient
    return s

def sun(direction,energy,color,angle):
    light=bpy.data.lights.new('Low light','SUN')
    light.energy=energy
    light.color=color
    light.angle=angle
    obj(light).rotation_euler=Vector(direction).to_track_quat('Z','Y').to_euler()

def material(name,c=(.1,.1,.1),rough=.65):
    m=bpy.data.materials.new(name)
    m.use_nodes=True
    n=m.node_tree.nodes
    p=n['Principled BSDF']
    p.inputs['Base Color'].default_value=(*c,1)
    p.inputs['Roughness'].default_value=rough
    return m,n,m.node_tree.links.new,p

def mesh(name,v,q,mat=None,smooth=True):
    me=bpy.data.meshes.new(name)
    v=np.array(v,'f').reshape(-1,3)
    me.vertices.add(len(v))
    me.vertices.foreach_set('co',v.ravel())
    if len(q):
        q=np.array(q,'i')
        me.loops.add(q.size)
        me.loops.foreach_set('vertex_index',q.ravel())
        me.polygons.add(len(q))
        me.polygons.foreach_set('loop_start',np.arange(len(q),dtype='i')*q.shape[1])
        me.polygons.foreach_set('use_smooth',np.full(len(q),smooth))
    me.update()
    if mat: me.materials.append(mat)
    return obj(me)

def grid(name,x,y,z,mat=None):
    v=np.stack(np.broadcast_arrays(x,y,z),-1)
    h,w=v.shape[:2]
    a=np.arange((h-1)*w).reshape(-1,w)[:,:-1].ravel()
    return mesh(name,v,np.stack([a,a+1,a+w+1,a+w],1),mat)

def attr(o,key,v):
    a=o.data.attributes.new(key,'FLOAT_VECTOR','POINT')
    a.data.foreach_set('vector',np.asarray(v,'f').ravel())

def luminous(o,rgb):
    m,n,l,p=material(o.name)
    o.data.materials.append(m)
    o.visible_shadow=o.visible_diffuse=False
    m.cycles.emission_sampling='NONE'
    attr(o,'air',rgb)
    a=n.new('ShaderNodeAttribute')
    a.attribute_name='air'
    e=n.new('ShaderNodeEmission')
    l(a.outputs['Vector'],e.inputs[0])
    l(e.outputs[0],n['Material Output'].inputs[0])

def fb(x,y,k,n=5):
    result=0
    for t in range(n):
        a=np.random.default_rng(k+t).standard_normal((256,256))
        i=np.floor(x).astype(int)
        j=np.floor(y).astype(int)
        u=x-i
        v=y-j
        u=u*u*(3-2*u)
        v=v*v*(3-2*v)
        def row(r): return (1-u)*a[r%256,i%256]+u*a[r%256,(i+1)%256]
        result+=.53**t*((1-v)*row(j)+v*row(j+1))
        x,y=1.78*x+y,1.78*y-x
    return result

def render(name):
    bpy.context.scene.render.filepath=os.path.abspath('work/'+name+'.png')
    bpy.ops.render.render(write_still=True)
    subprocess.run(['python','studio.py',name],check=True)
