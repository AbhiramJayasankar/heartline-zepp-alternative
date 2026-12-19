"""From this directory set BLENDER_USER_RESOURCES to ./resources, then
blender.exe -b -t 4 -P watch.py -- . 1600 16
Optional last argument selects stone, metal or fabric. Uses system Python with Pillow.
"""
import bpy,sys,time,math,os,subprocess
from mathutils import Vector
import numpy as np
args=sys.argv[sys.argv.index('--')+1:]
out=os.path.abspath(args[0]); os.makedirs(out,exist_ok=True)
W,N=map(int,args[1:3]); H=round(W*103/160)
names=['stone','metal','fabric']
def aim(o,p,target):
 o.location=p
 o.rotation_euler=(Vector(target)-Vector(p)).to_track_quat('-Z','Y').to_euler()
def light(p,target,power,w,h,color=(.68,.81,1)):
 d=bpy.data.lights.new('Softbox','AREA'); d.shape='RECTANGLE'; d.size=w; d.size_y=h
 d.energy=power; d.color=color
 o=bpy.data.objects.new('Softbox',d); s.collection.objects.link(o); aim(o,p,target)
def surface(kind):
 x,y=np.meshgrid(np.linspace(-8,8,681),np.linspace(-7,10,661))
 exp=np.exp
 if kind=='fabric':
  u=x-.56*y+.05*y*y
  v=x+.44*y+.022*y*y
  z=.48*exp(-((u-2.21)/.61)**2)+.22*exp(-((u-3.46)/.48)**2)+.46*exp(-((v+2.23)/.81)**2)+.17*exp(-((v+3.55)/.54)**2)
  z+=.32*np.sin(.91*y-.52*x)+.12*np.cos(1.45*x+.28*y)
 elif kind=='metal':
  u=y-.67*x
  z=.055*(u**2)/(1+.016*u*u)
 else:
  rng=np.random.default_rng(181)
  def field(k):
   a=rng.normal(size=(k,k))
   i,j=(x+8)*(k-2)/16,(y+7)*(k-2)/17
   l,r=i.astype(int),j.astype(int); i-=l; j-=r
   return (a[l,r]*(1-i)+a[l+1,r]*i)*(1-j)+(a[l,r+1]*(1-i)+a[l+1,r+1]*i)*j
  z=sum(field(k)*.017*(12/k)**.68 for k in [12,26,55,113,241,520])
  u=y-.56*x+z*5
  z+=.09*np.tanh((u-3.55)/.09)+.055*np.tanh((u-3.92)/.046)+.065*np.tanh((u+2.45)/.1)
 verts=np.stack((x,y,z),axis=-1).reshape(-1,3)
 c=x.shape[1]; i=np.arange(c*(len(y)-1)).reshape(-1,c)[:,:-1].ravel()
 mesh=bpy.data.meshes.new(kind); mesh.from_pydata(verts.tolist(),[],np.stack((i,i+1,i+c+1,i+c),axis=-1).tolist()); mesh.update()
 mesh.polygons.foreach_set('use_smooth',np.ones(len(mesh.polygons),dtype=bool))
 o=bpy.data.objects.new(kind,mesh); s.collection.objects.link(o)
 m=bpy.data.materials.new(kind); mesh.materials.append(m); m.use_nodes=True
 n=m.node_tree.nodes; link=m.node_tree.links.new; b=n.get('Principled BSDF')
 def setval(a,v):
  if isinstance(v,bpy.types.NodeSocket):link(v,a)
  else:a.default_value=v
 def shader(**kw):
  for k,v in kw.items():setval(b.inputs[k.replace('_',' ')],v)
 coord=n.new('ShaderNodeTexCoord').outputs['Object']
 def mapping(angle,scale):
  a=n.new('ShaderNodeMapping'); link(coord,a.inputs[0]); a.inputs['Rotation'].default_value[2]=angle;v=n.new('ShaderNodeVectorMath');v.operation='MULTIPLY';link(a.outputs[0],v.inputs[0]);v.inputs[1].default_value=scale
  return v.outputs[0]
 def noise(scale,detail=3,uv=coord):
  a=n.new('ShaderNodeTexNoise');link(uv,a.inputs[0]);a.inputs['Scale'].default_value=scale;a.inputs['Detail'].default_value=detail
  return a.outputs[0]
 def ramp(f,lo,hi,start=.25,end=.75):
  a=n.new('ShaderNodeValToRGB');link(f,a.inputs[0]); l,h=a.color_ramp.elements
  l.position=start;h.position=end;l.color=(*lo,1);h.color=(*hi,1)
  return a.outputs[0]
 def bump(f,d):
  a=n.new('ShaderNodeBump');a.inputs['Distance'].default_value=d;link(f,a.inputs['Height'])
  if b.inputs['Normal'].is_linked:link(b.inputs['Normal'].links[0].from_socket,a.inputs['Normal'])
  shader(Normal=a.outputs[0])
 if kind=='stone':
  f=noise(5,6,mapping(-.53,(.6,1.45,1)))
  shader(Base_Color=ramp(f,(.009,.011,.014),(.105,.115,.13)),Roughness=.69)
  bump(f,.015); bump(noise(76,2),.003)
  light((1,2.6,2),(0,1,0),177,3,1.2)
  light((5.8,5.8,1.65),(1,1,0),93,1.8,.36)
  light((-4,2,1.4),(-2,0,0),31,2,.6)
 elif kind=='metal':
  f=noise(74,2,mapping(-.56,(.016,1,1)))
  shader(Metallic=1,Base_Color=ramp(f,(.085,.095,.11),(.31,.33,.36)),Roughness=.34,Anisotropic=.42,Tangent=(.848,.53,0))
  bump(f,.00065)
  light((1.85,5.7,4),(0,0,0),62,4,1.3)
  light((-4,6,3),(-2,0,0),28,1,5)
  light((5,2,3),(2,0,0),28,.45,4)
 else:
  shader(Base_Color=(.018,.021,.027,1),Roughness=.62,Sheen_Weight=.32,Sheen_Roughness=.47)
  for a in [.62,2.19]:
   wave=n.new('ShaderNodeTexWave');link(mapping(a,(1,1,1)),wave.inputs[0]);wave.inputs['Scale'].default_value=20;wave.inputs['Distortion'].default_value=.75
   bump(wave.outputs[0],.0011)
  bump(noise(146,1),.001)
  light((1.5,3,2.4),(0,1,0),180,3.5,1.8)
  light((-4,3,1),(-2,0,0),46,2,.65)
  light((5,2,1),(2,0,0),95,2,.55)
 # Graduated neutral density across foreground, before AgX.
 sep=n.new('ShaderNodeSeparateXYZ');link(n.new('ShaderNodeTexCoord').outputs['Window'],sep.inputs[0])
 grad=ramp(sep.outputs[1],(.018,)*3,(1,)*3,.09,.66)
 grade=grad.node.color_ramp;grade.interpolation='B_SPLINE'
 for pos,gain in [(.24,.036),(.39,.28),(.53,.79)]:
  grade.elements.new(pos).color=(gain,gain,gain,1)
 mix=n.new('ShaderNodeMixShader');link(grad,mix.inputs[0]);link(b.outputs[0],mix.inputs[2]);link(mix.outputs[0],n.get('Material Output').inputs[0])
for kind in args[3:] or names:
 start=time.perf_counter()
 bpy.ops.wm.read_factory_settings(use_empty=True)
 s=bpy.context.scene;s.render.engine='CYCLES';s.cycles.time_limit=104;s.cycles.samples=N;s.cycles.use_denoising=True;s.cycles.max_bounces=3;s.cycles.adaptive_threshold=.025
 s.render.resolution_x=W;s.render.resolution_y=H;s.render.resolution_percentage=100
 s.render.image_settings.color_mode='RGB';s.view_settings.view_transform='AgX';s.view_settings.look='AgX - Medium High Contrast'
 bpy.ops.object.camera_add();cam=s.camera=bpy.context.object;aim(cam,(0,-11.2,8.4),(0,0,0))
 d=cam.data;d.lens=63;d.dof.use_dof=True;d.dof.focus_distance=14.54;d.dof.aperture_fstop=1.15 if kind=="fabric" else .68
 s.world=bpy.data.worlds.new('Studio');s.world.color=(.012,.016,.023)
 surface(kind)
 s.render.filepath=os.path.join(out,'watch_studio_'+kind+'.png');bpy.ops.render.render(write_still=True)
 print('FINISHED',kind,round(time.perf_counter()-start,2),flush=True)
subprocess.run(['python','-c',"""
from PIL import Image,ImageDraw
from pathlib import Path
import sys
p=Path(sys.argv[1])
sheet=Image.new('RGB',(1500,644))
for i,k in enumerate(['stone','metal','fabric']):
 name='watch_studio_'+k
 path=p/(name+'.png')
 if not path.exists():break
 im=Image.open(path).convert('RGB'); w,h=im.size
 sheet.paste(im.resize((500,322),Image.Resampling.LANCZOS),(i*500,0))
 mask=Image.new('L',(4*w,4*h))
 x,y,r=2*w,1.6*h,.9*w
 ImageDraw.Draw(mask).ellipse((x-r,y-r,x+r-1,y+r-1),255)
 im.paste((38,38,38),(0,0,w,h),mask.resize((w,h),Image.Resampling.LANCZOS))
 im.save(p/(name+'_test.png'))
 sheet.paste(im.resize((500,322),Image.Resampling.LANCZOS),(i*500,322))
else:sheet.save(p/'sheet.jpg',quality=96,subsampling=0)
""",out],check=True)

