"""blender -b -t 6 -P activity.py -- 1536 28 [low mid goal]"""
# Run finishing in system Python (Pillow).
import sys,numpy as np
if '--' not in sys.argv:
 from PIL import Image,ImageFilter,ImageDraw
 def finish(name):
  im=Image.open('work/activity_'+name+'.png').convert('RGBA')
  w,h=im.size;k=['low','mid','goal'].index(name)
  alpha=np.array(im,float)[:,:,3:4]/255
  a=np.array(im,float)[:,:,:3]*alpha+(1-alpha)*[150,177,201]
  y,x=np.mgrid[:h,:w]/w
  def smooth(t):
   t=np.clip(t,0,1);return t*t*(3-2*t)
  # Broken stratocumulus, stretched toward the horizon
  rng=np.random.default_rng(319)
  cloud=0
  for i in range(8):
   n=2**i
   field=Image.fromarray(rng.standard_normal((8*n,4*n)).astype('f'))
   cloud+=.56**i*np.asarray(field.resize((w,h),Image.Resampling.BICUBIC))
  sky=1-alpha[:,:,0]
  veil=smooth(.46+.32*cloud)
  a+=((veil-.43)*[17,22,27][k]+(y-.1)*51+9*(.5-x))[...,None]*sky[...,None]*[1.2,1,.78]
  # Grazing light through the cloud gap
  light=np.exp(-((x-.31)/.34)**2-((y-.52)/.117)**2)
  a+=light[...,None]*[.45,.72,1][k]*np.minimum(a,115)*[.28,.21,.13]
  a+=np.exp(-((y-.484)/.104)**2)[...,None]*[1,.48,.1][k]*[6,10,14]
  # Limit shadows to the foreground so they cannot darken distant mist.
  foreground=smooth((165-a[:,:,2])/67)*smooth((y-.57+.29*x)/.06)
  a*=1-(foreground*[.07,.16,.32][k]*smooth(cloud+.32)*smooth((y-.385)/.114)*smooth((x-.19)/.14))[...,None]
  a+=np.exp(-((x-.195)/.173)**2-((y-.548)/.07)**2)[...,None]*[10,15,20]
  mask=Image.new('L',(w,h))
  ImageDraw.Draw(mask).line((np.load('work/curve.npy')*w).ravel().tolist(),255,round(w*.019))
  trail_light=np.asarray(mask.filter(ImageFilter.GaussianBlur(w*.005)))/255
  a*=1-(.78*smooth((y-.514)/.17)*(1-smooth((x-.18)/.12)))[...,None]
  fall=smooth((y-.606)/.162)
  a+=trail_light[...,None]*smooth((y-.65)/.09)[...,None]*[8,7,5]
  a*=1-(fall*(.953-.312*trail_light))[...,None]
  a+=np.array([0,1,1])*fall[...,None]
  im=Image.fromarray(np.uint8(np.clip(a+.5,0,255)))
  if w>=1280:im=im.resize((1280,1190),Image.Resampling.LANCZOS)
  # Limit the contrast of small occlusion shadows on sunlit gravel.
  base=np.asarray(im,float)
  local=np.asarray(im.filter(ImageFilter.GaussianBlur(2)),float)
  gravel=smooth((local[:,:,0]-local[:,:,1]+16)/16)*smooth((local[:,:,0]-37)/54)
  base+=gravel[...,None]*np.maximum(local-base-12,0)*.59
  im=Image.fromarray(np.uint8(base+.5)).filter(ImageFilter.UnsharpMask(1.25,43,2))
  a=np.array(im,float)+rng.normal(0,.63,(im.height,im.width,1))
  im=Image.fromarray(np.uint8(np.clip(a+.5,0,255)))
  if w>=1280:im.save(('work/pass/' if '--stage' in sys.argv else 'out/')+'activity_'+name+'.webp',quality=88,method=6)
  else:im.save('work/activity_'+name+'_view.png')
 for name in sys.argv[1:]:
  if name!='--stage':finish(name)
 sys.exit()
"""Run with blender -b -t 4 -P activity.py -- 1600 24 [low mid goal]"""
import bpy, numpy as np, sys, os, time, subprocess
from mathutils import Vector
from numpy import sin,cos,exp,sqrt,clip
args=sys.argv[sys.argv.index('--')+1:]
stage=['--stage'] if '--stage' in args else []
if stage:
 args.remove('--stage');os.makedirs('work/pass',exist_ok=True)
W,S=map(int,args[:2]); H=round(W*119/128)
names=['low','mid','goal']
prefix='work/activity_'
rng=np.random.default_rng(42)
table=rng.normal(size=(512,512))
def noise(x,y):
 i=np.floor(x).astype(int); j=np.floor(y).astype(int)
 a=x-i;b=y-j;a=a*a*(3-2*a);b=b*b*(3-2*b)
 def row(k):return table[k%512,i%512]*(1-a)+table[k%512,(i+1)%512]*a
 return row(j)*(1-b)+row(j+1)*b
def fb(x,y,n=5,r=.51):
 z=0
 for i in range(n):
  z=z+r**i*noise(x,y);x,y=1.78*x+y+12,1.78*y-x+6
 return z
def land(x,y):
 ridge=19+11*np.tanh((y-85)/24)+5*sin((y-50)*.09)
 z=34+18*exp(-((y-125)/37)**2)+1.35*cos((y-49)*.127)
 z-=.0049*(x-ridge)**2+ .014*np.maximum(y-130,0)**2
 # Leave the trail bed and summit profile untouched.
 bank=clip((distance(x,y)-.98)/3,0,1)*clip((108-y)/12,0,1)*clip((y-59)/15,0,1)
 ravine=sum(exp(-((x-c-2.3*sin(y*.159+c)-.18*(y-86))/2.2)**2) for c in [-9,7,31])
 z+=bank*(.55*fb(x/8,y/5,4)-1.35*ravine+.32*np.tanh(3*sin(.67*y-.22*x)))
 return z+.76*fb(x/19,y/22,8)+.046*fb(x/1.1,y/1.1,4)
def trail(y):
 return 5+.34*(y-50)+ (10-.052*(y-50))*sin((y-45)*.216)+.54*sin(y*.75)+.16*sin(y*1.8)+1.2*sin(y*.34)
def distance(x,y):
 d=1e4
 for t in np.linspace(-3,3,25):
  d=np.minimum(d,(x-trail(y+t))**2+t*t)
 return sqrt(d)
def obj(data):
 o=bpy.data.objects.new(data.name,data);s.collection.objects.link(o);return o
def surface(label,verts,faces,c,fog,stone=False):
 mesh=bpy.data.meshes.new(label)
 mesh.from_pydata(verts.reshape(-1,3).tolist(),[],faces.tolist());mesh.update()
 if not stone:mesh.polygons.foreach_set('use_smooth',np.ones(len(faces),bool))
 o=obj(mesh)
 m=bpy.data.materials.new(label);m.use_nodes=True;mesh.materials.append(m)
 n=m.node_tree.nodes;l=m.node_tree.links.new
 def attr(key,data):
  a=mesh.color_attributes.new(name=key,type='FLOAT_COLOR',domain='POINT')
  a.data.foreach_set('color',np.ascontiguousarray(data,dtype=np.float32).ravel())
  v=n.new('ShaderNodeAttribute');v.attribute_name=key;return v
 def rgba(rgb,a):return np.column_stack([rgb.reshape(-1,3),a.ravel()])
 al=attr('turf',rgba(c,fog))
 air=attr('air',rgba(haze(verts),fog))
 tex=n.new('ShaderNodeTexNoise');tex.inputs['Scale'].default_value=3.7;tex.inputs['Detail'].default_value=5;tex.inputs['Roughness'].default_value=.68
 l(n.new('ShaderNodeNewGeometry').outputs['Position'],tex.inputs[0])
 mul=n.new('ShaderNodeMixRGB');mul.blend_type='MULTIPLY';mul.inputs[0].default_value=1
 l(al.outputs[0],mul.inputs[1]);l(tex.outputs[0],mul.inputs[2])
 b=n.new('ShaderNodeBsdfDiffuse');l(mul.outputs[0],b.inputs[0])
 bump=n.new('ShaderNodeBump');bump.inputs['Strength'].default_value=.62;bump.inputs['Distance'].default_value=.075
 l(tex.outputs[0],bump.inputs['Height']);l(bump.outputs[0],b.inputs['Normal'])
 if label=='Strata':
  mineral=n.new('ShaderNodeEmission');l(mul.outputs[0],mineral.inputs[0])
  mineral.inputs[1].default_value=.072
  add=n.new('ShaderNodeAddShader');l(b.outputs[0],add.inputs[0]);l(mineral.outputs[0],add.inputs[1]);b=add
 if label=='Heather':
  dust=attr('dust',rgba((path*(.22+.78*clip((y-43+.28*x)/36,0,1)))[...,None]*[.084,.075,.059],fog))
  extra=n.new('ShaderNodeEmission');l(dust.outputs[0],extra.inputs[0])
  add=n.new('ShaderNodeAddShader');l(b.outputs[0],add.inputs[0]);l(extra.outputs[0],add.inputs[1]);b=add
 if label in ('grass','straw','rowan','gorse','blue','bilberry','bracken','juniper','heather','pine'):
  glow=n.new('ShaderNodeEmission');l(al.outputs[0],glow.inputs[0])
  glow.inputs[1].default_value=[.088,.104,.125][k]*(2.4 if label=='pine' else 1.28)
  if label in ('grass','straw'):
   coords=n.new('ShaderNodeSeparateXYZ');l(n.new('ShaderNodeNewGeometry').outputs['Position'],coords.inputs[0])
   rim=n.new('ShaderNodeMapRange');rim.interpolation_type='SMOOTHERSTEP'
   for idx,val in enumerate([103,122,glow.inputs[1].default_value,[.38,.69,1.14][k]]):rim.inputs[idx+1].default_value=val
   l(coords.outputs[1],rim.inputs[0]);l(rim.outputs[0],glow.inputs[1])
  add=n.new('ShaderNodeAddShader');l(b.outputs[0],add.inputs[0]);l(glow.outputs[0],add.inputs[1]);b=add
 e=n.new('ShaderNodeEmission');l(air.outputs[0],e.inputs[0])
 mix=n.new('ShaderNodeMixShader');l(air.outputs['Alpha'],mix.inputs[0]);l(b.outputs[0],mix.inputs[1]);l(e.outputs[0],mix.inputs[2]);l(mix.outputs[0],n['Material Output'].inputs[0])
 m.cycles.emission_sampling='NONE'
 return o
def haze(v):
 x,y,z=v.reshape(-1,3).T
 t=clip((y-160)/750,0,1)
 return ((1-t[:,None])*[.52,.84,1]+t[:,None]*[.43,.73,1.1])*(.92-.38*x/np.maximum(y,1))[:,None]*[.48,.79,1.08][k]
def atmosphere(x,y,z):
 a=1-exp(-np.maximum(y-75,0)*[.0027,.0018,.00125][k])
 mist=clip((48-z+6*fb(x/38,y/18,4))/27,0,1)*clip((y-72)/95,0,1)
 return a+(1-a)*mist*[.98,.71,.42][k]
def grid(x,y,z,c,fog,label):
 r,h=x.shape;i=np.arange((r-1)*h).reshape(-1,h)[:,:-1].ravel()
 surface(label,np.stack([x,y,z],-1),np.stack([i,i+1,i+h+1,i+h],1),c,fog)
def scatter(proto,xyz,scale):
 # One mesh per species, shared by every instance.
 me=bpy.data.meshes.new(proto.name+' roots')
 me.from_pydata(xyz.tolist(),[],[])
 o=obj(me);proto.hide_render=True
 mod=o.modifiers.new('Grove','NODES')
 g=bpy.data.node_groups.new(proto.name,'GeometryNodeTree');mod.node_group=g
 for side in ['INPUT','OUTPUT']:g.interface.new_socket(name='Geometry',in_out=side,socket_type='NodeSocketGeometry')
 node=g.nodes.new;link=g.links.new
 src=node('GeometryNodeObjectInfo');src.inputs['Object'].default_value=proto
 inst=node('GeometryNodeInstanceOnPoints')
 link(node('NodeGroupInput').outputs[0],inst.inputs['Points'])
 link(src.outputs['Geometry'],inst.inputs['Instance'])
 for key,data in [('Scale',scale),('Rotation',np.column_stack((np.zeros((len(xyz),2)),np.random.default_rng(7).uniform(-.93,.93,len(xyz)))))]:
  a=me.attributes.new(key,'FLOAT_VECTOR','POINT');a.data.foreach_set('vector',np.array(data,'f').ravel())
  field=node('GeometryNodeInputNamedAttribute');field.data_type='FLOAT_VECTOR';field.inputs[0].default_value=key
  link(field.outputs['Attribute'],inst.inputs[key])
 link(inst.outputs[0],node('NodeGroupOutput').inputs[0])

def plant(kind):
 verts=[];rgb=[]
 def leaf(start,delta,width,color):
  a=np.array(start);b=np.array(delta);t=R.uniform(0,6.28)
  side=np.array([cos(t),sin(t),.15])*width
  verts.extend([a-side,a+side,a+b])
  rgb.extend([color*.45,color*.68,color*1.3])
 if kind=='pine':
  for i in range(16):
   t=i*2.4;leaf([.018*cos(t),.018*sin(t),-.06],[.11,0,1.07],.021,np.array([.16,.083,.043]))
  for i in range(145):
   h=R.uniform(.19,1);t=i*2.4
   d=np.array([cos(t),sin(t),-.19])*R.uniform(.12,.32)*(1-h)**.63
   a=np.array([h*.11,0,h])
   col=np.array([.103,.211,.129])*R.uniform(.48,1.6)
   leaf(a,d,.014,col)
   for j in range(38):
    leaf(a+d*R.random(),d*.23+[0,0,.055],.017,col)
 elif kind=='bracken':
  for j in range(8):
   a=j*2.4;axis=np.array([sin(a),cos(a),0])
   side=np.array([cos(a),-sin(a),0])
   last=np.zeros(3)
   for t in np.linspace(.18,1,13):
    tip=axis*t*t+[0,0,1.48*t-.93*t*t]
    col=np.array([.43,.275,.06])*(.55+t*.66)
    leaf(last,tip-last,.024,col)
    for sign in [-1,1]:leaf(tip,axis*.12+sign*side*.25*(1-t**2),.043,col)
    last=tip
 elif kind in ('grass','straw'):
  for i in range(34):
   t=R.random()*6.28
   leaf([R.normal()*.42,R.normal()*.42,-.16],[.49+.55*cos(t),.51*sin(t),R.uniform(.62,1.45)],.071,np.array([.29,.414,.157] if kind=='straw' else [.163,.423,.148])*R.uniform(.46,1.2)
        )
  for i in range(5):
   stem=np.array([.58+R.normal()*.24,0,R.uniform(1.24,1.88)])
   leaf([0,0,-.1],stem,.019,np.array([.62,.58,.24]))
   leaf(stem-[0,0,.11],[.19,0,.34],.038,np.array([.89,.76,.36]))
 else:
  for i in range(68):
   t=i*2.4;r=R.random()**.5
   d=np.array([r*cos(t),r*sin(t),(.98-.5*r*r)*R.uniform(.61,1.12)])
   a=np.array([0,0,-.12])
   col=np.array([.087,.231,.092] if kind=='juniper' else [.137,.148,.051])*R.uniform(.45,1.55)
   leaf(a,d,.049,col)
   for j in range(12):
    f=.32+.68*j/12
    leaf(a+d*f,[.16*(-1)**j,.1*sin(j),.18],.064,np.array([.454,.215,.48]) if kind=='heather' and j>9 and i%3 else col)
 return surface(kind,np.array(verts),np.arange(len(verts)).reshape(-1,3),np.array(rgb),np.full(len(rgb),.0),True)

def scrub(kind):
 # Multi-stem plants with forked branches and sprays of leaves.
 vs=[];colors=[]
 def blade(a,b,r,c):
  t=R.random()*6.28
  d=r*np.array([cos(t),sin(t),.3])
  vs.extend([a-d,a+d,b]);colors.extend([c*.58,c*.7,c*1.4])
 bark=np.array([.19,.113,.055])
 tint=np.array({'rowan':[.31,.41,.086],'gorse':[.225,.307,.098],'blue':[.134,.199,.107],'bilberry':[.185,.329,.066]}[kind])
 tree=kind=='rowan'
 foot=np.array([0,0,-.08])
 for i in range(23):
  angle=i*2.4
  base=np.array([.09,0,.49]) if tree else foot
  if tree:blade(foot,base,.018,bark)
  r=R.uniform(.06,.48 if tree else .83)
  top=base+[r*cos(angle),r*sin(angle),R.uniform(.28,.64 if tree else .94)-.35*r]
  blade(base,top,.022,bark)
  for j in range(8):
   a=base+(top-base)*R.uniform(.54,1)
   b=a+R.normal(size=3)*[.12,.12,.082]+[.06,0,.15]
   blade(a,b,.011,bark)
   c=tint*R.uniform(.45,1.69)
   for m in range(24):
    leaf=a+(b-a)*R.uniform(.38,1.2)
    d=R.normal(size=3)*[.083,.075,.065]+[.027,0,.04]
    blade(leaf,leaf+d,.032 if not tree else .023,np.array([.59,.409,.093]) if kind=='gorse' and m==1 else c)
 return surface(kind,np.array(vs),np.arange(len(vs)).reshape(-1,3),np.array(colors),np.zeros(len(vs)),True)

def thickets():
 global R
 for j,kind in enumerate(['blue','gorse','bilberry','rowan']):
  R=np.random.default_rng(902+j)
  centers=[[(1,84),(31,93),(-11,76),(39,80)],[(6,92),(32,77),(-7,88),(23,96)],[(11,81),(36,88),(-14,88),(3,99)],[(4,86),(35,83),(-8,79)]][j]
  groups=[]
  for u,v in centers:
   for i in range(2 if j==3 else 12):
    x=u+R.normal()*3;y=v+R.normal()*1.8
    h=(R.uniform(2.4,3.77) if j==3 else R.uniform(.53,2.85))*clip((109-y)/19,.39,1)
    if distance(x,y)>h+1.46:groups.append((x,y,h))
  u,v,h=np.array(groups).T
  scatter(scrub(kind),np.stack((u,v,land(u,v)),1),h[:,None]*[1,1,1])

def ledges():
 # Bedding planes cut by staggered joints. Bury the rear edge in the bank.
 global R
 R=np.random.default_rng(629)
 for cx,cy in [(-4,93),(34,86)]:
  vs=[];faces=[];rgb=[]
  turf=[]
  # Fractures of different depths sharing the same tilted bedding plane.
  for dx,dy,width,height in [(-2.8,-.15,1.62,.75),(-.75,.35,2.21,1.22),
                            (1.83,.86,2.16,1.65),(3.3,.36,1.08,.69),(.55,-.9,1.43,.6)]:
   x=cx+dx;y=cy+dy
   if cx>0:height*=.71
   z=land(x,y)+height
   tone=R.uniform(.14,.25)*np.array([.94,1,.89])
   n=len(vs)
   ring=np.sort(np.arange(10)*np.pi/5+R.uniform(-.21,.21,10))
   for layer in [0,1,2]:
    for t in ring:
     a=width*cos(t)*R.uniform(.77,1.27)
     b=1.68*sin(t)*R.uniform(.68,1.31)
     extent=[1.14,1.24,.93][layer]
     vs.append([x+a*extent,y+b*extent,z+.24*a-.19*b+R.normal()*.198-[3.7,.73,0][layer]])
     rgb.append(tone*R.uniform(.68,1.54))
   vs.append([x,y,z+.13]);rgb.append(tone)
   for i in range(10):
    a=n+i;b=n+(i+1)%10
    faces.extend([[a,b,b+10],[a,b+10,a+10],[a+10,b+10,b+20],[a+10,b+20,a+20],[n+30,a+20,b+20]])
    for _ in range(36):
     point=R.dirichlet([1,1,1])@np.array([vs[n+30],vs[a+20],vs[b+20]])
     if point[1]+.4*sin(3*point[0])>y-.15:turf.append(point)
  tops=np.array(turf)
  scatter(plant('grass'),tops,R.uniform(.095,.32,(len(tops),1))*[1,1,1])
  surface('Strata',np.array(vs),np.array(faces),np.array(rgb),np.zeros(len(vs)),True)
  u=cx+R.normal(size=83)*2.7;v=cy-1.54+R.normal(size=len(u))*.6
  scatter(plant('bracken'),np.stack((u,v,land(u,v)),1),R.uniform(.39,1.1,(len(u),1))*[1,1,1])
def moor(end):
 for kind,count,size in [('grass',185000,.33),('straw',56000,.39),('juniper',14500,.78),('heather',38000,.58),('bracken',15500,.81)]:
  global R
  R=np.random.default_rng(count)
  u=R.uniform(-32,64,count);v=R.uniform(37,130,count)
  patch=fb(u/5,v/4,5)+.54*fb(u/1.3,v,3)
  p={'straw':.44*(fb(u/10,v/8,4)+.16),'bracken':.24*(patch-.6),'grass':.68-.21*patch,'juniper':.28*(patch-.26),'heather':-.72*(patch+1.04)}[kind]
  h=size*R.uniform(.30,1.39,count)*clip((136-v)/42,.36,1)
  keep=(R.random(count)<p)&((distance(u,v)>.72+h*.87)|(v>end))
  u,v,h=u[keep],v[keep],h[keep]
  proto=plant(kind)
  scatter(proto,np.stack((u,v,land(u,v)),1),h[:,None]*[1,1,1])
 thickets();ledges()
 u=np.array([-12,-14.5,3.6,5.6]);v=np.array([93,94,104,103])
 h=np.array([6.8,3.9,5.6,2.8])
 scatter(plant('pine'),np.stack((u,v,land(u,v)),1),h[:,None]*[1,1,1])
for name in args[2:] or names:
 start=time.perf_counter();k=names.index(name)
 bpy.ops.wm.read_factory_settings(use_empty=True);s=bpy.context.scene;s.render.engine='CYCLES'
 s.cycles.samples=S;s.cycles.use_denoising=True;s.cycles.max_bounces=1
 pref=bpy.context.preferences.addons['cycles'].preferences
 pref.compute_device_type='OPTIX';pref.refresh_devices()
 for device in pref.devices:device.use=device.type=='OPTIX'
 s.cycles.device='GPU';s.cycles.denoiser='OPENIMAGEDENOISE'
 s.cycles.denoising_input_passes='RGB_ALBEDO_NORMAL';s.cycles.denoising_prefilter='ACCURATE'
 s.cycles.use_adaptive_sampling=False
 s.render.resolution_x=W;s.render.resolution_y=H;s.render.resolution_percentage=100
 s.render.film_transparent=True;s.render.image_settings.color_mode='RGBA';s.view_settings.view_transform='AgX';s.view_settings.look='AgX - Medium High Contrast'
 cam=bpy.data.cameras.new('High moor');cam.shift_y=.063;cam.lens=35;cam.clip_end=5000;s.camera=obj(cam);s.camera.location=(0,0,60);s.camera.rotation_euler=(np.pi/2-.236,0,0)
 s.world=bpy.data.worlds.new('Skylight');s.world.color=(.25,.47,.74)
 sun=bpy.data.lights.new('Daybreak','SUN');sun.energy=[4.7,8.8,13.6][k];sun.angle=.055;sun.color=(1,.899,.71)
 obj(sun).rotation_euler=Vector((1,-.26,-[.19,.265,.36][k])).to_track_quat('-Z','Y').to_euler()
 for j,(depth,height,amp) in enumerate([(231,23,21),(370,36,29),(610,60,54),(960,103,82),(1490,175,96)]):
  y,x=np.mgrid[-.36:.36:225j,-.72:.72:1200j]*depth;y+=depth
  z=height+amp*(.53*sin(x/depth*6+j*2.95)+.24*fb(x/depth*6+32*j,y/depth*7,7,.55)-((y-depth)/(.21*depth))**2)
  if j==0:z-=9*exp(-((x/y-.19)/.115)**2)
  flute=fb(x/depth*45+z/depth*5,y/depth*17,5)
  z+=amp*(.037*(.7-abs(flute))+.026*fb(x/depth*160,y/depth*90,4))
  c=np.ones((*x.shape,3))*[.079,.22,.126]
  c*=clip(.85+.39*flute+.25*fb(x/depth*260,y/depth*240,3),.3,2)[...,None]
  grid(x,y,z,c,atmosphere(x,y,z),'Fell')
  if j==0:
   R=np.random.default_rng(296)
   forest=(z>34)&(z<39+2*flute)&(R.random(z.shape)<.33)&(flute<.52)
   pts=np.stack((x,y,z-.42),-1)[forest]
   sapling=plant('pine')
   fog=sapling.data.color_attributes['air']
   fog.data.foreach_set('color',np.tile(np.array([.52,.84,1,[.33,.49,.57][k]],'f'),len(fog.data)))
   scatter(sapling,pts,R.uniform(1.2,2.55,(len(pts),1))*[1,1,1])
 y,x=np.mgrid[43:199:360j,-130:65:460j]
 z=36-.27*(x+35)-.005*(y-96-.48*x)**2+2.1*fb(x/26,y/31,7)
 c=np.maximum(.1,1+.27*fb(x/6,y/5,5))[...,None]*[.031,.122,.071]
 c*= (.07+.93*clip((y-53)/83,0,1))[...,None]
 grid(x,y,z,c,atmosphere(x,y,z)*.61,'Spur')
 wood=(x<-18)&(x>-56)&(y>48)&(y<108)&(R.random(y.shape)<.105*clip((y-48)/27,0,1))&(fb(x/7,y/9,4)>-.28)
 grove=plant('pine')
 grove.data.materials[0].node_tree.nodes.get('Emission').inputs[1].default_value=.046
 grove.data.color_attributes['air'].data.foreach_set('color',np.tile(np.array([.071,.15,.22,.036],'f'),len(grove.data.vertices)))
 scatter(grove,np.stack((x,y,z-.27),-1)[wood],R.uniform(.76,3.03,(wood.sum(),1))*[1,1,1])
 y,x=np.mgrid[31:168:790j,-85:86:950j];z=land(x,y)
 patch=fb(x/8,y/9,6,.62);fine=fb(x/.76,y/.76,3)
 c=np.array([.087,.259,.105])*np.maximum(.18,1+.13*patch+.22*fine)[...,None]
 c[...,0]*=clip(1+.26*patch,.3,2)
 d=distance(x,y);end=[78,94,124][k]
 path=clip((.69+.13*fine+.09*patch-d)*5,0,1)*clip((end-y)/2,0,1)
 # Project the foreground trail for the gentle exposure falloff.
 t=np.linspace(31,76,800);tx=trail(t);dz=60-land(tx,t)
 depth_cam=t*cos(.236)+dz*sin(.236)
 np.save('work/curve.npy',np.stack((.5+35/36*tx/depth_cam,119/256+.063+35/36*(dz*cos(.236)-t*sin(.236))/depth_cam),1))
 z-=path*(.045+.033*exp(-((d-.3)/.14)**2))
 c=c*(1-path[...,None])+path[...,None]*np.maximum(.32,1+.27*fine-.15*exp(-((d-.29)/.14)**2))[...,None]*[.82,.69,.49]
 c*= (.035+.965*clip((y-51+.58*x+2*patch)/40,0,1)**1.5)[:,:,None]
 grid(x,y,z,c,atmosphere(x,y,z),'Heather')
 # Wind-scoured groups of fractured rock, and smaller scree
 R=np.random.default_rng(53)
 cx=R.uniform(-32,59,180);cy=R.uniform(52,133,180)
 u=np.repeat(cx,23)+R.normal(size=4140)*1.85
 v=np.repeat(cy,23)+R.normal(size=4140)*.87
 radius=.045+R.random(len(u))**5*np.repeat(R.uniform(.12,1.39,180),23)
 keep=distance(u,v)>radius+.85
 u,v,radius=u[keep],v[keep],radius[keep]
 py=R.uniform(46,124,2200);px=trail(py)+R.normal(size=len(py))*.64
 px=px[py<end];py=py[py<end]
 u=np.r_[u,px];v=np.r_[v,py];radius=np.r_[radius,R.uniform(.022,.115,len(py))]
 w=land(u,v)-.052*(distance(u,v)<.66)-radius*.19
 count=len(u)
 bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1)
 tmp=bpy.context.object
 base=np.array([tuple(p.co) for p in tmp.data.vertices])
 tri=np.array([tuple(p.vertices) for p in tmp.data.polygons])
 bpy.data.objects.remove(tmp,do_unlink=True)
 vs=base[None,:,:]*R.uniform(.65,1.25,(count,12,3))*radius[:,None,None]*[1,.75,.72]
 vs[:,:,2]+=.25*vs[:,:,0]
 vs+=np.stack([u,v,w],1)[:,None,:]
 fs=(tri[None,:,:]+12*np.arange(count)[:,None,None]).reshape(-1,3)
 value=R.uniform(.48,1.39,count)*(.035+.965*clip((v-51+.58*u)/40,0,1)**1.5)
 surface('Schist',vs,fs,np.repeat(value,12)[:,None]*([.24,.242,.21]+clip(fb(vs[:,:,0]*3,vs[:,:,1]*3,3)-.83,0,1).reshape(-1,1)*[.23,.24,.061]),np.repeat(atmosphere(u,v,w),12),True)
 R=np.random.default_rng(730)
 moor(end)
 if k==2:
  X=trail(124);Z=land(X,124)
  for i in range(7):
   size=1.28-.14*i
   bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1,radius=1,location=(X+.21*sin(i*3),124,Z+.42*i))
   rock=bpy.context.object;rock.scale=(size,size*.81,.39);rock.rotation_euler.z=i*1.3
   m=bpy.data.materials.new('Slate');m.diffuse_color=(.14,.155,.156,1);rock.data.materials.append(m)
 s.render.filepath=os.path.abspath(prefix+name+'.png');bpy.ops.render.render(write_still=True)
 print('DONE',name,time.perf_counter()-start,flush=True)
 subprocess.run(['python',__file__,name,*stage],check=True)

