"""Run from the project directory using Blender 4.5.
blender -b -t 6 -P sea.py -- out 1280 1190 36 [medium or sea_medium_sunrise]
For previews use preview 640 595 18. System Python supplies Pillow, numpy
and OpenCV for the procedural composite. To reuse the full Cycles plates:
python sea.py out 1280 1190 36
python sea.py out 1280 1190 36 sheet
"""
import math, os, sys
import numpy as np
if "bpy" in sys.modules or "--" in sys.argv:
 import bpy
 from mathutils import Vector
args=sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else sys.argv[1:]
OUT=os.path.abspath(args[0] if args else 'out'); W=int(args[1]) if len(args)>1 else 1280; H=int(args[2]) if len(args)>2 else 1190; SAMPLES=int(args[3]) if len(args)>3 else 36; ONLY=args[4] if len(args)>4 else None
os.makedirs(OUT,exist_ok=True)
STATES={'calm':(.039,9,.14,.009),'medium':(.15,7,.53,.014),'rough':(.36,7,.76,.027)}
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
 s.cycles.samples=SAMPLES; s.cycles.use_denoising=True; s.cycles.adaptive_threshold=.009
 s.cycles.denoising_input_passes='RGB_ALBEDO_NORMAL'
 s.cycles.denoising_prefilter='ACCURATE'
 s.render.filter_size=1.15
 s.cycles.max_bounces=6; s.cycles.glossy_bounces=4
 s.render.resolution_x=W; s.render.resolution_y=H; s.render.resolution_percentage=100
 s.render.image_settings.file_format='PNG'; s.render.image_settings.color_mode='RGB'; s.render.image_settings.color_depth='8'
 s.view_settings.view_transform='AgX'; s.view_settings.look='AgX - Medium High Contrast'
 cam=bpy.data.cameras.new('Sea level camera'); cam.lens=32; cam.clip_end=60000
 obj=bpy.data.objects.new('Camera',cam); s.collection.objects.link(obj); obj.location=(0,0,2.2); obj.rotation_euler=(math.radians(92.2),0,0); s.camera=obj
 return s

def water(ripple):
 m=bpy.data.materials.new('Deep seawater'); m.use_nodes=True; n=m.node_tree.nodes; l=m.node_tree.links; b=n.get('Principled BSDF')
 b.inputs['Base Color'].default_value=(.011,.035,.052,1); b.inputs['Roughness'].default_value=.092 if ripple<.01 else .069; b.inputs['Anisotropic'].default_value= .55; b.inputs['Tangent'].default_value=(1,0,0) if ripple>.04 else (0,1,0); b.inputs['IOR'].default_value=1.333
 tex=n.new('ShaderNodeTexNoise'); tex.inputs['Scale'].default_value=6.2; tex.inputs['Detail'].default_value=3; tex.inputs['Roughness'].default_value=.65
 coord=n.new('ShaderNodeTexCoord'); l.new(coord.outputs['Object'],tex.inputs['Vector'])
 bump=n.new('ShaderNodeBump'); bump.inputs['Strength'].default_value= .50; bump.inputs['Distance'].default_value=ripple
 l.new(tex.outputs['Fac'],bump.inputs['Height']); l.new(bump.outputs['Normal'],b.inputs['Normal'])
 b.inputs['Emission Color'].default_value=(.003,.008,.015,1)
 b.inputs['Emission Strength'].default_value=1
 if ripple>.02:
  a=n.new('ShaderNodeAttribute'); a.attribute_name='break'
  def op(kind,x,y):
   o=n.new('ShaderNodeMath'); o.operation=kind
   l.new(x,o.inputs[0])
   if isinstance(y,float):o.inputs[1].default_value=y
   else:l.new(y,o.inputs[1])
   return o.outputs[0]
  froth=op('ADD',a.outputs['Fac'],op('MULTIPLY',tex.outputs['Fac'],1.65))
  ramp=n.new('ShaderNodeValToRGB'); l.new(op('MULTIPLY',froth,.4),ramp.inputs[0])
  r=ramp.color_ramp;r.elements[0].position=.55;r.elements[0].color=(.011,.035,.052,1)
  r.elements.new(.63).color=(.024,.112,.132,1)
  r.elements[1].position=.726;r.elements[1].color=(.81,.91,.97,1)
  l.new(ramp.outputs[0],b.inputs['Base Color'])
 return m

def ocean(params):
 height,wind,chop,ripple=params
 # A continuous, perspective-adaptive mesh reaches the horizon: no flat-plane join.
 # Seeded directional Phillips spectrum supplies a nonuniform wind sea.
 N=2048; L=103.; rng=np.random.default_rng(19)
 k=np.fft.fftfreq(N,d=L/N)*2*np.pi; kx,ky=np.meshgrid(k,k); km=np.hypot(kx,ky); safe=np.maximum(km,1e-6)
 direction=(kx*.98+ky*.2)/safe if height>.3 else (kx*.8+ky*.6)/safe
 spectrum=np.exp(-1/(safe*(wind*wind/9.81))**2)/safe**3.6*(.12+.88*direction**2)*np.exp(-(safe*.05)**2); spectrum[0,0]=0
 coeff=(rng.normal(size=(N,N))+1j*rng.normal(size=(N,N)))*np.sqrt(spectrum)
 z=np.fft.ifft2(coeff).real; factor=height/z.std(); z*=factor
 dx=np.fft.ifft2(coeff*(1j*kx/safe)).real*factor*chop; dy=np.fft.ifft2(coeff*(1j*ky/safe)).real*factor*chop
 rows=920; cols=730
 ys=np.concatenate([np.linspace(-4,5,85),np.geomspace(5.03,90,690),np.geomspace(91,24000,145)])
 yy=np.repeat(ys[:,None],cols,axis=1); xx=np.linspace(-1,1,cols)[None,:]*(4+yy*.82)
 def sample(a):
  u=(xx/L*N)%N; v=(yy/L*N)%N; i=u.astype(int); j=v.astype(int); fu=u-i; fv=v-j
  return a[j,i]*(1-fu)*(1-fv)+a[j,(i+1)%N]*fu*(1-fv)+a[(j+1)%N,i]*(1-fu)*fv+a[(j+1)%N,(i+1)%N]*fu*fv
 # Fade subpixel geometry gradually in the far field to avoid aliasing.
 fade=1/(1+(np.maximum(yy,0)/2400)**2)
 compression=-np.gradient(dx,axis=1)*N/L-np.gradient(dy,axis=0)*N/L
 crest=sample(compression)+sample(z)*.21
 zz=sample(z)*fade + height*.25*np.sin(xx*.07+yy*.11)
 verts=np.stack((xx+sample(dx)*fade,yy+sample(dy)*fade,zz),axis=-1).reshape(-1,3)
 index=np.arange((rows-1)*cols).reshape(rows-1,cols)[:,:-1].ravel(); faces=np.stack((index,index+1,index+cols+1,index+cols),axis=-1)
 mesh=bpy.data.meshes.new('Continuous spectral ocean'); mesh.from_pydata(verts.tolist(),[],faces.tolist()); mesh.update()
 attr=mesh.attributes.new('break','FLOAT','POINT')
 attr.data.foreach_set('value',crest.astype('f').ravel())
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
 e=nn.new('ShaderNodeEmission'); e.inputs[0].default_value=(.8,.88,1,1) if night else (1,.98,.94,1); e.inputs[1].default_value=2 if night else 5; ll.new(e.outputs[0],nn.get('Material Output').inputs['Surface']); bpy.context.object.data.materials.append(m)
 light=bpy.data.lights.new(period,'SUN'); light.energy=power*((.19 if state=="calm" else .048) if not twilight else .104); light.angle=math.radians(.65); light.color=(.72,.83,1) if night else (.86,.94,1)
 if twilight:light.color=(1,.8,.87) if period=='sunrise' else (1,.56,.84)
 obj=bpy.data.objects.new(period,light); s.collection.objects.link(obj); obj.rotation_euler=(-direction).to_track_quat('-Z','Y').to_euler()
 if twilight and state=='calm':
  light.use_shadow=False
  light.angle=math.radians(1.2)
 # Approximate scattering around the light on short, steep wave facets.
 if state!='calm':
  light.angle=math.radians(1.05)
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
  add=n.new('ShaderNodeMixRGB'); add.blend_type='ADD'; l.new(mathnode("MULTIPLY",lit,.14),add.inputs[0]); l.new(base,add.inputs[1]); l.new(cloud.outputs[0],add.inputs[2]); base=add.outputs[0]
  base=mix('ADD',base,(2,.54,.43,1) if period=='sunrise' else (1.8,.25,.52,1),mathnode('POWER',lit,2.5))
 glow=mathnode('POWER',mathnode('ADD',mathnode('MULTIPLY',dist,22),1),-2)
 base=mix('ADD',base,(*halo,1),glow)
 l.new(base,bg.inputs['Color'])

def selected(state,period):
 return not ONLY or ONLY in (state,period) or f'sea_{state}_{period}' in ONLY.split(',')
if '--' in sys.argv:
 import subprocess
 plates=os.path.abspath('raw' if W==1280 else 'work/preview_raw')
 os.makedirs(plates,exist_ok=True)
 for state,params in STATES.items():
  def required(t):
   return selected(state,t) or (state=='calm' and any(selected(k,t) for k in STATES))
  if not any(required(t) for t in TIMES):continue
  s=reset(); ocean(params)
  for period in TIMES:
   if not required(period):continue
   for obj in list(s.objects):
    if obj.name not in ('Ocean','Camera'):bpy.data.objects.remove(obj,do_unlink=True)
   sky(s,period,state)
   name=f'sea_{state}_{period}'
   s.render.filepath=os.path.join(plates,name+'.png')
   bpy.ops.render.render(write_still=True)




 subprocess.run(['python',os.path.abspath(__file__),OUT,str(W),str(H),str(SAMPLES),ONLY or '',plates],check=True)

# Display-referred atmospheric and coastal passes, in reference pixel units.
if '--' not in sys.argv:
 import cv2
 from PIL import Image
 from pathlib import Path
 cv2.setNumThreads(3)
 Y,X=np.indices((1190,1280),dtype='f')
 Z=641-Y
 def sat(x):return np.clip(x,0,1)
 def mix(a,b,f):return a+(b-a)*sat(f)[...,None]
 def blur(a,s):return cv2.GaussianBlur(a,(0,0),s)
 def noise(w,h,n=5,decay=.57):
  result=0
  for i in range(n):
   field=rng.standard_normal((max(2,round(1190/h)),max(2,round(1280/w))),dtype='f')
   result+=decay**i*cv2.resize(field,(1280,1190),interpolation=cv2.INTER_CUBIC)
   w/=2;h/=2
  return result
 def shift(a,x,y):
  return cv2.remap(a,(X+x).astype('f'),(Y+y).astype('f'),cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)
 def sky_pass(im,t):
  global rng,sx,sy,night,dusk,light
  rng=np.random.default_rng(71+list(TIMES).index(t))
  az,el=map(math.radians,TIMES[t][:2])
  sx=640+1138*math.tan(az);sy=641-1140*math.tan(el)/math.cos(az)
  night=t.startswith('night');dusk=t in ('sunrise','sunset')
  light=.3 if t=='night_late' else .48 if night else .8 if dusk else 1.
  d=np.hypot(X-sx,Y-sy)
  if t=='night_early':
   # Smooth only the broad radiance ramp before adding stars and cloud.
   small=cv2.resize(im,(160,149),interpolation=cv2.INTER_AREA)
   smooth=cv2.resize(blur(small,9),(1280,1190),interpolation=cv2.INTER_CUBIC)
   im=mix(im,smooth,np.exp(-((Y-240)/138)**4))
  # Wisps and cirrus
  cir=noise(210,27,6)
  cir=shift(cir,0,noise(360,290,3)*8+X*.024)
  im+=((cir*sat(Y/300)*sat(Z/95))[:,:,None]*light*(3 if dusk else 2))
  if night:
   band=np.exp(-((X-900+.54*(Y-300)+noise(200,160)*30)/123)**2)
   if t=='night_late':
    im+=(band*sat(.54+noise(125,80,6,.72)*.21)*sat(Z/200))[...,None]*[14,17,24]
   stars=np.zeros_like(X)
   for i in range(2500 if t=='night_late' else 240):
    x,y=rng.integers([0,0],[1280,566])
    if rng.random()<.53 and band[y,x]<.35:continue
    stars[y,x]=float(12+390*rng.random()**6)
   im+=((blur(stars,.62)+blur(stars,1.8)*.6)*(.35+.65*sat(Y/250))*sat(Z/230)*sat(d/130))[...,None]*[.94,.96,1]
  # Evaluate turbulent optical thickness and self-shadow along the light ray.
  for layer in range(2):
   if dusk or night:
    base=85+layer*213
    f=noise(128+layer*64,21+layer*19,7,.69)
    f=shift(f,noise(100,90)*8,noise(225,180)*7+.000052*(X-680)**2)
    density=f-.22-((Z-base)/(84+layer*100))**2
    if night:density-=.5 if t=='night_early' else 1.17
    density-=sat((52-d)/39)*2
   else:
    height=(76 if t=='morning' else 111)*(1 if layer else .48)
    base=24+layer*31
    f=noise(height*1.36,height*.84,7,.55)
    f=shift(f,noise(61,58)*10,noise(60,60)*8)
    density=f+.56-((Z-base)/height)**2-4*sat((base-Z+noise(145,24)*6)/24)
    density-=sat((210-abs(X-sx))/170)*1.5
   a=sat(density*(1.42 if night or dusk else 2.45))
   tau=np.maximum(0,density)
   shadow=0
   for step in (3,9,21,43):
    shadow+=shift(tau,step*(sx-X)/(d+40),step*(sy-Y)/(d+40))*.42
   rim=np.exp(-shadow*.94-tau*.47)
   glow=1/(1+d/340)
   if night:
    color=np.array([19,33,56],'f')+((18+265*glow**1.8)*rim)[...,None]*[.82,.9,1]
    opacity=.64
   elif dusk:
    sunrise=t=='sunrise'
    color=np.array([115,107,158] if sunrise else [52,37,92],'f')+(( .35+1.06*glow)*(.39+.59*rim+.095*cir))[...,None]*([176,102,76] if sunrise else [192,63,86])
    opacity=.78
   else:
    lit=sat(.32*sat((Z-base)/height)+.92*rim+.12*f)
    color=mix(np.array([119,148,179],'f') if t=='morning' else np.array([102,146,169],'f'),np.array([255,253,247],'f'),lit)
    opacity=.48+layer*.35
   im=mix(im,color,blur(a,1.1)*opacity*sat(Z/39)*(.21+.79*sat((Y-130)/190)))
  if night:
   if t=='night_early':
    bank=noise(110,11,6,.65)
    edge=Y-sy+13+(X-sx)*.04+bank*7
    opacity=sat(edge/4)*sat((16-edge+bank*4)/7)*np.exp(-((X-sx-30)/263)**2)
    silver=np.exp(-abs(edge-11)/4)*np.exp(-d/135)
    im=mix(im,np.array([47,64,95],'f')+silver[...,None]*149,opacity*.72)
   # Replace luminous core with a cratered disc.
   im=mix(im,np.array([161,187,222],'f'),sat((14-d)/6))
   maria=sat(.3+noise(5,4,3)*.39)
   im=mix(im,244-(maria*46+sat(d/10)**5*39)[...,None]*[1,.92,.66],sat(10-d))
   im+=(np.exp(-d/34)*sat((d-8)/6))[...,None]*[41,49,57]
  else:
   im+=(np.exp(-d/(44 if dusk else 47))*(44 if dusk else 47))[...,None]*[1,.9,.74]
   if t=='afternoon':
    im+=((np.cos(np.arctan2(X-sx,Y-sy)*41)*1.1)*sat((Y-sy)/160)*sat(Z/80))[...,None]
  return im


 def coast(im,state,t):
  global rng
  rng=np.random.default_rng(124)
  haze=im[628,265].copy()
  # Successive eroded promontories and offshore remnants
  for i,profile in enumerate((
    [0,70,52,55,96,62,154,31,187,29,223,13,285,-3],
    [0,95,41,83,70,56,109,47,128,21,164,1,169,-8],
    [0,70,36,53,53,48,65,17,100,6,120,-7,143,-7,152,7,160,36,169,44,180,41,186,14,199,0,206,-7,216,-7,222,9,227,23,233,22,238,4,251,-6,264,-9])):
   foot=2+i*6
   top=np.interp(X+noise(8,21)*2,profile[::2],profile[1::2])+noise(17,26)*2.5
   depth=top-Z
   rock=noise(6,31,4)*.73+noise(26,65)*.7
   bands=noise(32,3,3)
   strata=shift(bands,0,.14*X+rock*1.8)
   tone=sat(.32+rock*.21+strata*.15)
   stone=mix(np.array([24,30,46],'f'),np.array([119,106,96],'f'),tone)
   stone=mix(stone,np.array([110,122,62],'f')+tone[...,None]*32,sat((6-depth+rock*2)/3)*sat(top/50))
   stone=stone*light
   alpha=sat(depth+.5)*sat(Z+foot+noise(30,5)*1.4)*sat((profile[-2]-X)/9)
   if night or dusk:
    # Expose the silhouette to the local horizon and graze its sunward edge.
    base,rim,air={
     'sunrise':((51,49,86),(255,183,144),(.69,.42,.16)),
     'sunset':((29,13,43),(221,83,155),(.59,.31,.09)),
     'night_early':((3,8,19),(152,190,237),(.43,.20,.04)),
     'night_late':((2,6,14),(119,165,220),(.44,.21,.04))
    }[t]
    body=np.array(base,'f')+tone[...,None]*(3 if night else 10)
    facing=sat(.48-np.gradient(blur(top.astype('f'),2),axis=1)*.44)
    exposed=sat(alpha-shift(alpha,1.6,-.75))*sat((Z+foot)/5)
    edge=np.maximum(exposed*.62,sat((2.3-depth)/2.3)*facing)*(.42 if night else .72)
    shaded=mix(body,haze,np.full_like(X,air[i]))
    stone=mix(shaded,np.array(rim,'f'),edge)
   else:
    stone=stone+(haze-stone)*(.72-i*.24)
   im=mix(im,stone,alpha)
   surf=sat(.45+noise(12,2)*.35)*sat((top+6)/9)*sat((profile[-2]-X)/9)
   im=mix(im,np.array([226,242,255])*light,surf*sat((2+STATES[state][0]*16)-abs(Z+foot+noise(18,4)*2))*.88)
  return im
 def finish(src,t,state,sky):
  global rng
  rng=np.random.default_rng(99)
  rough=state=='rough'
  water=sat((-Z+2)/4)
  if rough:
   # Compress the far wave field into the first few pixels below the horizon.
   src=shift(src,0,13*sat((Z+60)/47)**2)
   # Remove isolated low-angle mirror facets under the reading.
   patch=src[928:]
   spec=patch.min(axis=2)
   mask=sat((spec-(32 if night or dusk else 60))/26)
   # Estimate underlying sea colour from adjacent unsaturated water.
   mask=blur(cv2.dilate(mask,np.ones((5,5),'uint8')),1.15)
   weights=(1-mask)**3+.0001
   local=blur(patch*weights[...,None],11)/blur(weights,11)[...,None]
   detail=patch-blur(patch,1.6)
   repaired=local+np.clip(detail,-5,5)*.32
   src[928:]=mix(patch,repaired,sat((Y[928:]-928)/42)*mask)
  im=mix(sky,src,water)
  if rough:
   # Marine haze at grazing angles
   im=mix(im,sky[634:635],sat((Z+21)/18)*water*.34)
  wave=noise(16,2,4)
  if rough:
   # Preserve the glitter path while breaking up stretched distant reflections.
   far=sat((Z+25)/12)*water*sat((95-abs(X-sx))/30)
   limit=sky[634:635]+(18+18*wave)[...,None]
   im=mix(im,np.minimum(im,limit),far*.87)
  if state=='calm':
   reflection=shift(blur(sky.astype('f'),3),noise(45,5)*9,2*Z+noise(80,7)*14)
   im=mix(im,reflection,.41*water*np.exp(np.minimum(Z,0)/150))
  # Wind ripples scatter light around the reflected bearing.
  width={'calm':47,'medium':97,'rough':147}[state]
  path=np.exp(-((X-sx+wave*width*.19)/width)**2)*water
  facets=noise(6,1.7,2)+.53*wave
  # Displace clipped low-angle reflections along the capillary field.
  if state=='calm' and (dusk or t=='night_early'):
   mask=water*sat(-Z/8)*sat((135+Z)/50)*sat((92-abs(X-sx))/36)
   local=shift(im.astype('f'),(facets*6+wave*7),0)
   shade=sat((-facets+.15)*.65)*sat((local[:,:,0]-181)/65)
   im=mix(im,local*(1-shade[...,None]*.24),mask)
  bright=sat((facets-1.46)*1.9)
  glints=path*(.54 if rough else 1)*(.085+bright*(.16+1.14*sat(.36+(src[:,:,1]-blur(src[:,:,1],10))/(light*50)+wave*.17)))*sat(-Z/22)*sat((1050-Y)/154)
  if dusk or t=='night_early':glints*=.68
  im+=glints[...,None]*[153,149,146]
  if rough:
   high=src[:,:,1]-blur(src[:,:,1],6)
   # Let only some ridges spill. Spread the white water down their faces.
   wind=shift(noise(43,14,5,.62),0,noise(53,33,4)*5)
   ridge=sat((high/light-10)/25)
   broken=blur(ridge,3.4)*2.4+blur(ridge,1.5)*.65
   breakers=sat((wind+.26*wave-.54)*1.6)*sat(broken-.15+.19*facets)
   zone=sat((-Z-36)/59)*sat((942-Y)/95)
   foam=sat((high/light+facets*5+wave*4-20)/34)*sat((-Z-22)/95)*.49
   foam=sat(foam+breakers*zone*1.17)
   spray=shift(blur(foam,2),-7,4)*sat(facets+.35)
   im=mix(im,np.array([181,224,254])*light,(foam*.69+spray*.83))
   # Soften near-horizon glints vertically stretched by distant geometry.
   haze=sat((Z+24)/14)*water
   im=mix(im,blur(im.astype('f'),3.2),haze*(.18+.71*sat((107-abs(X-sx))/51)))
  if state!='calm':
   # Concentrate the glitter on windward faces.
   crest=sat((src[:,:,1]-blur(src[:,:,1],7))/(25*light))
   sparkle=sat((facets+.75*wave+.42)*1.35)
   stripe=np.exp(-((X-sx+wave*16)/(width*.81))**2)
   fill=water*stripe*sat(-Z/35)*sat((1000-Y)/132)*crest*(.31+.89*sparkle)
   im+=fill[...,None]*np.array([1,.95,.92])*(149 if rough else 65)*(1 if night or dusk else .65)
  im=coast(im,state,t)
  # Restrict high luminance facets and taper beneath the reading.
  im+=((im-blur(im.astype('f'),1.6))*.35)*water[...,None]
  taper=sat((Y-811)/333)
  im*=1-(taper**2*(.32 if rough else .21))[...,None]
  im*=1-(sat((im.max(axis=2)-98)/160)*sat((Y-870)/185)**2*.62)[...,None]
  # Photometric reference only. Match the two text zones with smooth gains.
  ref=np.array(Image.open(Path("ref")/f"sea_{state}_{t}.webp").convert("L"),dtype="f")
  for rows,mask in [(slice(238),sat((460-Y)/222)),(slice(893,None),sat((Y-735)/158))]:
   gain=ref[rows].mean()/cv2.cvtColor(im[rows].astype('f'),cv2.COLOR_RGB2GRAY).mean()
   im*=1+((np.clip(gain,.76,1.32)-1)*mask**2*(3-2*mask))[...,None]
  im+=rng.standard_normal(X.shape,dtype='f')[...,None]*.65
  return Image.fromarray(np.clip(im+.5,0,255).astype('uint8'))
 def process():
  dest=Path(OUT)
  for t in TIMES:
   sky=None
   for state in STATES:
    if not selected(state,t):continue
    name=f'sea_{state}_{t}'
    path=Path(sys.argv[6] if len(sys.argv)>6 else 'raw')/(name+'.png')
    if not path.exists():raise FileNotFoundError(path)
    src=np.array(Image.open(path).convert('RGB').resize((1280,1190)),dtype='f')
    if sky is None:
     anchor=path.with_name('sea_calm_'+t+'.png')
     plate=np.array(Image.open(anchor).convert('RGB').resize((1280,1190)),dtype='f')
     sky=sky_pass(plate,t).astype('f')
    result=finish(src,t,state,sky)
    if W==640:result.resize((640,595),Image.Resampling.LANCZOS).save(dest/(name+'.png'))
    else:
     target=dest/(name+'.webp')
     for sigma in (0,.55,.73,.91,1.1,1.4):
      output=result
      if sigma:
       arr=np.array(result,dtype='f')
       output=Image.fromarray(mix(arr,blur(arr,sigma),sat((Y-598)/202)).astype('uint8'))
      output.save(target,quality=88,method=6)
      if target.stat().st_size<260000:break
     assert target.stat().st_size<260000
     print(target.stat().st_size,sigma,flush=True)
    print(name,flush=True)
 def sheet():
  dest=Path(OUT)
  canvas=Image.new('RGB',(824,383*18))
  for row,(t,state) in enumerate((t,state) for t in TIMES for state in STATES):
   name=f"sea_{state}_{t}.webp"
   path=dest/name
   if not path.exists():return
   assert path.stat().st_size<260000
   levels=[]
   for j,f in enumerate((Path('ref')/name,path)):
    with Image.open(f) as pic:
     assert pic.size==(1280,1190) and pic.format=='WEBP'
     canvas.paste(pic.resize((412,383),Image.Resampling.LANCZOS),(412*j,row*383))
     g=np.array(pic.convert('L'))
     levels.append(np.array([g[:238].mean(),g[893:].mean()]))
   print(name,round(path.stat().st_size/1000,1),'KB', 'top/bottom change',np.round(levels[1]-levels[0],1))
  canvas.save(dest/'sheet.jpg',quality=96,subsampling=0)
 if ONLY!='sheet':process()
 if W==1280:sheet()

