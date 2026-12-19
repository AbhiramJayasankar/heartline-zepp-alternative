"""Reproduce 18 stills: blender -b -P sea.py -- out2 1600 1030 256 [medium or sea_medium_sunrise]. Sheet uses system Python with Pillow."""
import bpy, math, os, sys, time, json
import numpy as np
from mathutils import Vector
args=sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []
OUT=os.path.abspath(args[0] if args else 'out2'); W=int(args[1]) if len(args)>1 else 1600; H=int(args[2]) if len(args)>2 else 1030; SAMPLES=int(args[3]) if len(args)>3 else 256; ONLY=args[4] if len(args)>4 else None
os.makedirs(OUT,exist_ok=True)
STATES={'calm':(.045,8,.12,.008),'medium':(.16,7,.48,.026),'rough':(.34,6.8,.64,.059)}
def reset():
 bpy.ops.wm.read_factory_settings(use_empty=True)
 s=bpy.context.scene; s.render.engine='CYCLES'
 p=bpy.context.preferences.addons['cycles'].preferences
 for kind in ['OPTIX','CUDA']:
  try:
   p.compute_device_type=kind; p.get_devices()
   if any(d.type!='CPU' for d in p.devices):
    for d in p.devices:d.use=d.type!='CPU'
    s.cycles.device='GPU'; print('DEVICE',kind,flush=True); break
  except Exception as err:print(kind,err)
 print('Cycles renderer:',s.cycles.device,flush=True)
 s.cycles.samples=SAMPLES; s.cycles.use_denoising=True; s.cycles.adaptive_threshold=.018
 s.cycles.max_bounces=6; s.cycles.glossy_bounces=4
 s.render.resolution_x=W; s.render.resolution_y=H; s.render.resolution_percentage=100
 s.render.image_settings.file_format='PNG'; s.render.image_settings.color_mode='RGB'; s.render.image_settings.color_depth='8'
 s.view_settings.view_transform='AgX'; s.view_settings.look='AgX - Medium High Contrast'
 cam=bpy.data.cameras.new('Sea level camera'); cam.lens=32; cam.clip_end=60000
 obj=bpy.data.objects.new('Camera',cam); s.collection.objects.link(obj); obj.location=(0,0,2.2); obj.rotation_euler=(math.radians(87.8),0,0); s.camera=obj
 return s

def water(ripple):
 m=bpy.data.materials.new('Deep seawater'); m.use_nodes=True; n=m.node_tree.nodes; l=m.node_tree.links; b=n.get('Principled BSDF')
 b.inputs['Base Color'].default_value=(.011,.035,.052,1); b.inputs['Roughness'].default_value=.126 if ripple==.008 else (.106 if ripple>.04 else .085); b.inputs['Anisotropic'].default_value= .66; b.inputs['Tangent'].default_value=(1,0,0) if ripple>.04 else (0,1,0); b.inputs['IOR'].default_value=1.333
 tex=n.new('ShaderNodeTexNoise'); tex.inputs['Scale'].default_value=3.2; tex.inputs['Detail'].default_value=3; tex.inputs['Roughness'].default_value=.65
 coord=n.new('ShaderNodeTexCoord'); l.new(coord.outputs['Object'],tex.inputs['Vector'])
 bump=n.new('ShaderNodeBump'); bump.inputs['Strength'].default_value= .45; bump.inputs['Distance'].default_value=ripple
 l.new(tex.outputs['Fac'],bump.inputs['Height']); l.new(bump.outputs['Normal'],b.inputs['Normal'])
 b.inputs['Emission Color'].default_value=(.003,.008,.015,1)
 b.inputs['Emission Strength'].default_value=1
 return m

def ocean(params):
 height,wind,chop,ripple=params
 # A continuous, perspective-adaptive mesh reaches the horizon: no flat-plane join.
 # Seeded directional Phillips spectrum supplies a nonuniform wind sea.
 N=2048; L=256.; rng=np.random.default_rng(19)
 k=np.fft.fftfreq(N,d=L/N)*2*np.pi; kx,ky=np.meshgrid(k,k); km=np.hypot(kx,ky); safe=np.maximum(km,1e-6)
 direction=(kx*.98+ky*.2)/safe if height>.3 else (kx*.8+ky*.6)/safe
 spectrum=np.exp(-1/(safe*(wind*wind/9.81))**2)/safe**3.6*(.12+.88*direction**2)*np.exp(-(safe*.09)**2); spectrum[0,0]=0
 coeff=(rng.normal(size=(N,N))+1j*rng.normal(size=(N,N)))*np.sqrt(spectrum)
 z=np.fft.ifft2(coeff).real; factor=height/z.std(); z*=factor
 dx=np.fft.ifft2(coeff*(1j*kx/safe)).real*factor*chop; dy=np.fft.ifft2(coeff*(1j*ky/safe)).real*factor*chop
 rows=850; cols=760
 ys=np.concatenate([np.linspace(-18,110,510),np.geomspace(110.5,24000,rows-510)])
 yy=np.repeat(ys[:,None],cols,axis=1); xx=np.linspace(-1,1,cols)[None,:]*(45+yy*.82)
 def sample(a):
  u=(xx/L*N)%N; v=(yy/L*N)%N; i=u.astype(int); j=v.astype(int); fu=u-i; fv=v-j
  return a[j,i]*(1-fu)*(1-fv)+a[j,(i+1)%N]*fu*(1-fv)+a[(j+1)%N,i]*(1-fu)*fv+a[(j+1)%N,(i+1)%N]*fu*fv
 # Fade subpixel geometry gradually in the far field to avoid aliasing.
 fade=1/(1+(np.maximum(yy,0)/2400)**2)
 zz=sample(z)*fade + height*.25*np.sin(xx*.07+yy*.11)
 verts=np.stack((xx+sample(dx)*fade,yy+sample(dy)*fade,zz),axis=-1).reshape(-1,3)
 index=np.arange((rows-1)*cols).reshape(rows-1,cols)[:,:-1].ravel(); faces=np.stack((index,index+1,index+cols+1,index+cols),axis=-1)
 mesh=bpy.data.meshes.new('Continuous spectral ocean'); mesh.from_pydata(verts.tolist(),[],faces.tolist()); mesh.update()
 obj=bpy.data.objects.new('Ocean',mesh); bpy.context.collection.objects.link(obj); obj.data.materials.append(water(ripple))
 for p in mesh.polygons:p.use_smooth=True

# Azimuth from camera forward, elevation, direct energy, horizon, upper sky, halo
TIMES={
 'night_late':(-12,11,1.25,(.055,.105,.21),(.003,.009,.036),(.25,.4,.78)),
 'sunrise':(-11.5,.82,16,(1.65,.43,.79),(.045,.19,.61),(7,5.1,2.2)),
 'morning':(-11.5,15,23,(1.05,1.64,2.3),(.062,.36,1.05),(3,4,5)),
 'afternoon':(11.5,15.5,20,(.66,1.46,1.66),(.038,.31,.67),(4,6,7)),
 'sunset':(11.5,.68,12,(.76,.135,.46),(.022,.026,.19),(6,3.4,4.6)),
 'night_early':(9,2.2,5.5,(.165,.235,.48),(.008,.023,.082),(.55,.78,1.35)),
}

def sky(s,period,state):
 az,alt,power,low,high,halo=TIMES[period]
 night=period.startswith('night')
 twilight=period in ('sunrise','sunset')
 az,alt=map(math.radians,(az,alt))
 direction=Vector((math.sin(az),math.cos(az),math.tan(alt))).normalized()
 world=bpy.data.worlds.new('Atmosphere'); world.use_nodes=True; s.world=world; n=world.node_tree.nodes; l=world.node_tree.links; bg=n.get('Background')
 s.view_settings.exposure={'sunrise':-.42,'morning':-.65,'afternoon':-.55,'sunset':-.6}.get(period,.3)
 if night:
  s.view_settings.look='None'; bg.inputs['Strength'].default_value=.65; s.view_settings.exposure=.3
 coord=n.new('ShaderNodeTexCoord'); sep=n.new('ShaderNodeSeparateXYZ'); l.new(coord.outputs['Normal'],sep.inputs[0])
 ramp=n.new('ShaderNodeValToRGB'); stops=ramp.color_ramp.elements
 stops[0].color=(*low,1); stops[1].position=.32 if night else (.30 if twilight else .37); stops[1].color=(*high,1)
 if not night:
  mid={'sunrise':(.21,.28,.73),'morning':(.45,.92,1.66),'afternoon':(.17,.74,1.13),'sunset':(.066,.052,.38)}
  stops.new(.127).color=(*mid[period],1)
  if twilight:
   stops.new(.035).color=(.95,.265,.68,1) if period=='sunrise' else (.41,.086,.49,1)
   ramp.color_ramp.interpolation='B_SPLINE'
 neg=n.new('ShaderNodeMath'); neg.operation='MULTIPLY'; neg.inputs[1].default_value=-1; l.new(sep.outputs['Z'],neg.inputs[0]); l.new(neg.outputs[0],ramp.inputs[0]); l.new(ramp.outputs[0],bg.inputs['Color'])
 bpy.ops.mesh.primitive_uv_sphere_add(segments=48,ring_count=24,radius=66 if twilight else 48,location=direction*9000)
 m=bpy.data.materials.new(period+' disc'); m.use_nodes=True; nn=m.node_tree.nodes; ll=m.node_tree.links; b=nn.get('Principled BSDF'); nn.remove(b)
 e=nn.new('ShaderNodeEmission'); e.inputs[0].default_value=(.8,.88,1,1) if night else (1,.98,.94,1); e.inputs[1].default_value=6 if night else 25; ll.new(e.outputs[0],nn.get('Material Output').inputs['Surface']); bpy.context.object.data.materials.append(m)
 light=bpy.data.lights.new(period,'SUN'); light.energy=power; light.angle=math.radians(.65); light.color=(.72,.83,1) if night else (.86,.94,1)
 if twilight:light.color=(1,.8,.87) if period=='sunrise' else (1,.56,.84)
 obj=bpy.data.objects.new(period,light); s.collection.objects.link(obj); obj.rotation_euler=(-direction).to_track_quat('-Z','Y').to_euler()
 if twilight and state=='calm':
  light.use_shadow=False
  light.angle=math.radians(1.2)
 # Approximate scattering around the light on short, steep wave facets.
 if state!='calm':
  light.angle=math.radians(3.2 if state=='rough' else 1.35)
  light.use_shadow=False
  light.energy*=1.0 if state=='rough' else .64
 # Thin high cloud streaks and forward scattering around the disc.
 tc=n.new('ShaderNodeTexCoord').outputs['Generated']
 def vec(op,a,b):
  v=n.new('ShaderNodeVectorMath'); v.operation=op; l.new(a,v.inputs[0]); v.inputs[1].default_value=b
  return v.outputs['Value' if op=='DISTANCE' else 'Vector']
 def mathnode(op,a,b):
  v=n.new('ShaderNodeMath'); v.operation=op; l.new(a,v.inputs[0]); v.inputs[1].default_value=b
  return v.outputs[0]
 def mix(op,a,b,f):
  v=n.new('ShaderNodeMixRGB'); v.blend_type=op; l.new(a,v.inputs[1]); v.inputs[2].default_value=b; l.new(f,v.inputs[0]); return v.outputs[0]
 base=bg.inputs['Color'].links[0].from_socket
 noise=n.new('ShaderNodeTexNoise'); noise.inputs['Scale'].default_value=1; noise.inputs['Detail'].default_value=7; noise.inputs['Roughness'].default_value=.62; noise.inputs['Distortion'].default_value=.24
 if twilight:
  if period=='sunset':
   noise.noise_dimensions='4D'; noise.inputs['W'].default_value=3.7
  proj=n.new('ShaderNodeVectorMath'); proj.operation='SCALE'; l.new(tc,proj.inputs[0])
  height=mathnode('ADD',mathnode('MAXIMUM',neg.outputs[0],0),.095)
  l.new(mathnode('POWER',height,-1),proj.inputs['Scale'])
  l.new(vec('MULTIPLY',proj.outputs[0],(1.25,3.3,1)),noise.inputs[0])
 else:l.new(vec('MULTIPLY',tc,(6,5,44)),noise.inputs[0])
 clouds=mathnode('MULTIPLY',mathnode('MAXIMUM',mathnode('SUBTRACT',noise.outputs[0],.49),0),1.65)
 base=mix('MULTIPLY',base,(.48,.53,.68,1),clouds)
 dist=vec('DISTANCE',tc,direction)
 if twilight:
  # Streaks of cirrus lit underneath, falling off with angular distance.
  cloud=n.new('ShaderNodeValToRGB'); cr=cloud.color_ramp; cr.interpolation='EASE'
  cr.elements[0].position=.502; cr.elements[0].color=(0,0,0,1)
  cr.elements[1].position=.68; cr.elements[1].color=(.018,.008,.04,1)
  cr.elements.new(.59).color=(1.47,.32,.46,1) if period=='sunrise' else (.92,.105,.33,1)
  l.new(noise.outputs[0],cloud.inputs[0])
  lit=mathnode('POWER',mathnode('ADD',mathnode('MULTIPLY',dist,6),1),-1.5)
  add=n.new('ShaderNodeMixRGB'); add.blend_type='ADD'; l.new(lit,add.inputs[0]); l.new(base,add.inputs[1]); l.new(cloud.outputs[0],add.inputs[2]); base=add.outputs[0]
  base=mix('ADD',base,(2,.54,.43,1) if period=='sunrise' else (1.8,.25,.52,1),mathnode('POWER',lit,2.5))
 glow=mathnode('POWER',mathnode('ADD',mathnode('MULTIPLY',dist,22),1),-2)
 base=mix('ADD',base,(*halo,1),glow)
 if period=='night_late':
  stars=n.new('ShaderNodeTexVoronoi'); stars.inputs['Scale'].default_value=31
  l.new(tc,stars.inputs['Vector'])
  points=mathnode('POWER',mathnode('MAXIMUM',mathnode('SUBTRACT',mathnode('MULTIPLY',stars.outputs[0],-26),-1),0),2)
  base=mix('ADD',base,(2,2.4,3,1),points)
 l.new(base,bg.inputs['Color'])
for state,params in STATES.items():
 for period in TIMES:
  name=f'sea_{state}_{period}'
  if ONLY and ONLY not in (name,state) and not (ONLY=='twilight_'+state and period in ('sunrise','sunset')):continue
  start=time.perf_counter(); s=reset(); ocean(params); sky(s,period,state); s.render.filepath=os.path.join(OUT,name+'.png'); bpy.ops.render.render(write_still=True)
  elapsed=time.perf_counter()-start; print('FINISHED',name,round(elapsed,2),flush=True)
  with open(OUT+'-timings.jsonl','a') as f:f.write(json.dumps(dict(name=name,width=W,height=H,samples=SAMPLES,seconds=round(elapsed,2)))+'\n')

# Assemble display-referred PNGs without applying the Blender view transform twice.
names=[f'sea_{state}_{period}' for state in STATES for period in TIMES]
if not ONLY or all(os.path.isfile(os.path.join(OUT,name+'.png')) for name in names):
 import subprocess
 subprocess.run(['python','-c',"""
from PIL import Image
from pathlib import Path
import sys
folder=Path(sys.argv[1])
width=400
height=round(width*int(sys.argv[3])/int(sys.argv[2]))
sheet=Image.new('RGB',(6*width,3*height))
for i,name in enumerate(sys.argv[4:]):
 with Image.open(folder/(name+'.png')) as im:
  assert im.size==tuple(map(int,sys.argv[2:4]))
  sheet.paste(im.resize((width,height),Image.Resampling.LANCZOS),(i%6*width,i//6*height))
sheet.save(folder/'sheet.jpg',quality=95,subsampling=0)
""",OUT,str(W),str(H),*names],check=True)
