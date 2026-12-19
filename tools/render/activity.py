"""Run with blender -b -t 4 -P activity.py -- 1600 5 [low mid goal]"""
import bpy, numpy as np, sys, os, time, subprocess
from mathutils import Vector
from numpy import sin,cos,exp,sqrt,clip
args=sys.argv[sys.argv.index('--')+1:]
W,S=map(int,args[:2]); H=round(W*1030/1600)
names=['low','mid','goal']
prefix='activity_' if W==1600 else 'test_'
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
 e=n.new('ShaderNodeEmission');l(air.outputs[0],e.inputs[0])
 mix=n.new('ShaderNodeMixShader');l(air.outputs['Alpha'],mix.inputs[0]);l(b.outputs[0],mix.inputs[1]);l(e.outputs[0],mix.inputs[2]);l(mix.outputs[0],n['Material Output'].inputs[0])
 m.cycles.emission_sampling='NONE'
 return o
def haze(v):
 x,y,z=v.reshape(-1,3).T
 t=clip((y-160)/750,0,1)
 return ((1-t[:,None])*[.52,.84,1]+t[:,None]*[.43,.73,1.1])*(.92-.38*x/y)[:,None]*[.48,.79,1.08][k]
def atmosphere(x,y,z):
 a=1-exp(-np.maximum(y-75,0)*[.003,.002,.0015][k])
 mist=clip((48-z+6*fb(x/38,y/18,4))/27,0,1)*clip((y-72)/95,0,1)
 return a+(1-a)*mist*[.98,.71,.42][k]
def grid(x,y,z,c,fog,label):
 r,h=x.shape;i=np.arange((r-1)*h).reshape(-1,h)[:,:-1].ravel()
 surface(label,np.stack([x,y,z],-1),np.stack([i,i+1,i+h+1,i+h],1),c,fog)
for name in args[2:] or names:
 start=time.perf_counter();k=names.index(name)
 bpy.ops.wm.read_factory_settings(use_empty=True);s=bpy.context.scene;s.render.engine='CYCLES'
 s.cycles.samples=S;s.cycles.use_denoising=True;s.cycles.max_bounces=1
 s.render.resolution_x=W;s.render.resolution_y=H;s.render.resolution_percentage=100
 s.render.image_settings.color_mode='RGB';s.view_settings.view_transform='AgX';s.view_settings.look='AgX - Medium High Contrast'
 cam=bpy.data.cameras.new('High moor');cam.lens=35;cam.clip_end=5000;s.camera=obj(cam);s.camera.location=(0,0,60);s.camera.rotation_euler=(np.pi/2-.236,0,0)
 s.world=bpy.data.worlds.new('Skylight');s.world.color=(.25,.47,.74)
 sun=bpy.data.lights.new('Daybreak','SUN');sun.energy=[2.4,5.8,9][k];sun.angle=.09;sun.color=(1,.99,.91)
 obj(sun).rotation_euler=Vector((1,-.33,-[.21,.35,.48][k])).to_track_quat('-Z','Y').to_euler()
 for j,(depth,height,amp) in enumerate([(231,23,21),(370,36,29),(610,60,54),(960,103,82),(1490,175,96)]):
  y,x=np.mgrid[-.36:.36:160j,-.72:.72:800j]*depth;y+=depth
  z=height+amp*(.53*sin(x/depth*6+j*2.95)+.24*fb(x/depth*6+32*j,y/depth*7,7,.55)-((y-depth)/(.21*depth))**2)
  if j==0:z-=9*exp(-((x/y-.19)/.115)**2)
  c=np.ones((*x.shape,3))*[.079,.22,.126]
  grid(x,y,z,c,atmosphere(x,y,z),'Fell')
 y,x=np.mgrid[43:199:360j,-130:65:460j]
 z=36-.27*(x+35)-.005*(y-96-.48*x)**2+2.1*fb(x/26,y/31,7)
 c=np.maximum(.1,1+.27*fb(x/6,y/5,5))[...,None]*[.031,.122,.071]
 c*= (.07+.93*clip((y-53)/83,0,1))[...,None]
 grid(x,y,z,c,atmosphere(x,y,z),'Spur')
 y,x=np.mgrid[31:168:790j,-85:86:950j];z=land(x,y)
 patch=fb(x/8,y/9,6,.62);fine=fb(x/.76,y/.76,3)
 c=np.array([.075,.283,.111])*np.maximum(.18,1+.13*patch+.22*fine)[...,None]
 c[...,0]*=clip(1+.35*patch,.3,2)
 d=distance(x,y);end=[78,94,124][k]
 path=clip((.69+.09*fine+.09*patch-d)*5,0,1)*clip((end-y)/2,0,1)
 c=c*(1-path[...,None])+path[...,None]*np.maximum(.32,1+.18*fine)[...,None]*[.56,.50,.39]
 c*= (.035+.965*clip((y-51+.58*x+2*patch)/40,0,1)**1.5)[:,:,None]
 grid(x,y,z,c,atmosphere(x,y,z),'Heather')
 # Wind-scoured groups of fractured rock, and smaller scree
 R=np.random.default_rng(53)
 cx=R.uniform(-32,59,180);cy=R.uniform(52,133,180)
 u=np.repeat(cx,23)+R.normal(size=4140)*1.85
 v=np.repeat(cy,23)+R.normal(size=4140)*.87
 radius=.045+R.random(len(u))**5*np.repeat(R.uniform(.12,1.,180),23)
 keep=distance(u,v)>radius+.85
 u,v,radius=u[keep],v[keep],radius[keep]
 w=land(u,v)-radius*.19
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
 surface('Schist',vs,fs,np.repeat(value,12)[:,None]*[.156,.182,.151],np.repeat(atmosphere(u,v,w),12),True)
 # Tufts of bent grass
 u=R.uniform(-24,60,52000);v=R.uniform(52,129,len(u))
 keep=(distance(u,v)>.63)|(v>end)
 u,v=u[keep],v[keep];w=land(u,v)
 h=R.uniform(.073,.28,len(u))
 roots=np.repeat(np.stack([u,v,w-.035],1),4,axis=0)
 h=np.repeat(h,4)
 roots[:,:2]+=R.normal(size=(len(h),2))*.061
 vs=np.repeat(roots[:,None,:],3,1)
 vs[:,0,0]-=.033;vs[:,1,0]+=.033
 vs[:,2,:]+=h[:,None]*np.stack([R.uniform(-.46,1.25,len(h)),R.uniform(-.4,.62,len(h)),np.ones(len(h))],1)
 value=R.uniform(.55,1.52,len(u))*(.035+.965*clip((v-51+.58*u)/40,0,1)**1.5)
 surface('Sedges',vs,np.arange(len(h)*3).reshape(-1,3),np.repeat(value,12)[:,None]*[.19,.44,.156],np.repeat(atmosphere(u,v,w),12),True)
 if k==2:
  X=trail(124);Z=land(X,124)
  for i in range(7):
   size=1.28-.14*i
   bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1,radius=1,location=(X+.21*sin(i*3),124,Z+.42*i))
   rock=bpy.context.object;rock.scale=(size,size*.81,.39);rock.rotation_euler.z=i*1.3
   m=bpy.data.materials.new('Slate');m.diffuse_color=(.14,.155,.156,1);rock.data.materials.append(m)
 s.render.filepath=os.path.abspath(prefix+name+'.png');bpy.ops.render.render(write_still=True)
 print('DONE',name,time.perf_counter()-start,flush=True)
if len(args)==2:
 subprocess.run(['python','-c',"""
from PIL import Image
sheet=Image.new('RGB',(1500,322))
for i,n in enumerate(['low','mid','goal']):
 im=Image.open('"""+prefix+"""'+n+'.png')
 sheet.paste(im.resize((500,322),Image.Resampling.LANCZOS),(500*i,0))
sheet.save('"""+('sheet' if W==1600 else 'preview')+""".jpg',quality=96,subsampling=0)
"""],check=True)

