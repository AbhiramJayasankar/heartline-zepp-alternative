"""blender -b -t 6 -P sleep.py -- 1600 24 [restless ok deep]
Renders the peaks, forest and lake; the sky, moon and open water are kept from the 0.25.0 pictures, which it reads from
ref/ (git show 3d5b6fc:android/app/src/main/res/drawable-nodpi/sleep_<name>.webp)."""
import sys
if '--' not in sys.argv:
 from PIL import Image,ImageFilter
 import numpy as np
 for name in sys.argv[1:]:
  im=Image.open('work/sleep_'+name+'.png')
  w,h=im.size
  y,x=np.mgrid[:h,:w].astype('f')
  y/=h;x/=w
  ref=Image.open('ref/sleep_'+name+'.webp').resize((w,h),1)
  a=np.asarray(im.convert('RGB'),dtype='f')
  bloom=np.asarray(im.convert('RGB').point(lambda v:max(0,v-125)).filter(ImageFilter.GaussianBlur(w*.012)))
  a+=bloom*.18*(1-a/255)
  fade=1-.94/(1+np.exp(-(y-.742)*21))
  fade*=1-.59*np.exp(-((x-.14)/.39)**2-((y-.67)/.23)**2)
  a=a*fade[...,None]+(1-fade[...,None])*[4,5,10]
  a+=np.random.default_rng(51).normal(size=(h,w,1))*.78
  alpha=np.asarray(im)[:,:,3:4]/255
  # Keep the shipped water outside the reflected ridge, feathering across ripples.
  row=np.clip(round(h+.016*w)-np.arange(h),0,h-1)
  mirror=Image.fromarray(np.uint8(alpha[row,:,0]*255))
  blur={'deep':.002,'ok':.016,'restless':.035}[name]
  weight=np.minimum(1,np.asarray(mirror.filter(ImageFilter.GaussianBlur(blur*w)))/165)
  if name!='deep':
   weight*=1-.94*np.exp(-((x-.738)/.046)**2)
  alpha*=(1+(weight-1)*np.clip((y-.524)/.024,0,1))[...,None]
  a=a*alpha+np.asarray(ref)*(1-alpha)
  im=Image.fromarray(np.clip(a+.5,0,255).astype('uint8'))
  if w>=1280:
   # Composite once more at native resolution to avoid resampling stars.
   edge=Image.fromarray(np.uint8(np.minimum(1,alpha[:,:,0]*8)*255)).resize((1280,1190),1)
   im=Image.composite(im.resize((1280,1190),1),Image.open('ref/sleep_'+name+'.webp'),edge)
   im.save('out/sleep_'+name+'.webp',quality=88,method=6)
  else:im.save('work/sleep_'+name+'_view.png')
 sys.exit()
"""blender -b -t 4 -P sleep.py -- 1600 5 [restless ok deep clouds]"""
import bpy,sys,os,time,subprocess
import numpy as np
from mathutils import Vector
args=sys.argv[sys.argv.index('--')+1:]
W,S=map(int,args[:2]); H=round(W*119/128)
states=['restless','ok','deep']
def noise(x,y,seed):
 a=np.random.default_rng(seed).standard_normal((512,512)).astype('f')
 i=np.floor(x).astype(int); j=np.floor(y).astype(int)
 u=x-i;v=y-j; u=u*u*(3-2*u);v=v*v*(3-2*v)
 return ((1-u)*a[j%512,i%512]+u*a[j%512,(i+1)%512])*(1-v)+((1-u)*a[(j+1)%512,i%512]+u*a[(j+1)%512,(i+1)%512])*v
def fb(x,y,n,seed):
 return sum(noise(x*2**i,y*2**i,seed+i)*.56**i for i in range(n))
def clip(x):return np.clip(x,0,1)
def sky(k):
 # Projected radiance map, with a margin for reflected rays
 w=max(1200,round(W*1.375));h=int(.51*w)
 y,x=np.mgrid[:h,:w].astype('f')/w*1.2
 x-=.6
 X=x-.238;Y=y-.145;r=np.hypot(X,Y)
 def col(v,c):return v[...,None]*np.array(c,dtype='f')
 a=col(np.exp(-y*9),(.22,.095,.41))+col(np.exp(-y*4),(.023,.022,.165))
 a+=col(np.exp(-r*7),(.053,.093,.24))
 dust=fb(x*8,(y-x*.43)*19,7,83)
 a+=col(np.exp(-((y-x*.42-.30)/.068)**2)*clip(.46+dust*.23)**2,(.023,.027,.079))
 rng=np.random.default_rng(300)
 for i in range([550,1550,3600][k]):
  ix=rng.integers(8,w-8);iy=rng.integers(8,h-8)
  f=rng.random()**7; t=(.36+.45*f)*w/1900
  rr=np.arange(-7,8)**2;d=(rr[:,None]+rr)/t**2
  a[iy-7:iy+8,ix-7:ix+8]+=col((np.exp(-d*.5)+.045*np.exp(-d*.07))*(.07+f*2)*clip(y[iy,ix]*8),(.76,.86,1))
 a+=col((1+(r/.042)**2)**-1.35,(.53,.77,1.25))
 rad=.030
 mask=clip((rad-r)*w+0.5)
 z=np.sqrt(clip(1-(r/rad)**2))
 m=fb(X*110+z,Y*110,8,53)
 val=(1.15+2.8*clip(.64+m*.35)+.4*noise(X*910,Y*910,76))*(.52+.48*z)
 a+=col(mask*val,(.84,.94,1))
 if k<2:
  b=fb(x*6,y*26,7,44)
  b+=1.2*np.exp(-((Y+.012+.08*X)/.021)**2)
  q=clip((b-[.16,1.45][k])*.62)*clip(1.2-y*1.4)
  if k==0:
   q=clip(q*1.05+.93*np.exp(-((Y+.014-.06*X+.0035*fb(x*45,y*80,4,73))/.012)**2-(X/.13)**2))
  q*=.92+.075*clip(b); c=col(.14+np.exp(-r*9)*(.45+.9*(1-q)),(.083,.115,.26))
  a=a*(1-q[...,None])+c*q[...,None]
 im=bpy.data.images.new('Night',w,h,float_buffer=True)
 im.pixels.foreach_set(np.dstack((a,np.ones_like(x))).astype('f').ravel()); im.update()
 bpy.ops.mesh.primitive_plane_add(size=2,location=(0,500,153),rotation=(np.pi/2,0,0))
 ob=bpy.context.object; ob.visible_shadow=False; ob.visible_camera=False; ob.scale=(300,153,1)
 mat,n,l,p=material('Stars');ob.data.materials.append(mat)
 tex=n.new('ShaderNodeTexImage');tex.image=im
 e=n.new('ShaderNodeEmission');l.new(tex.outputs[0],e.inputs[0]);l.new(e.outputs[0],n.get('Material Output').inputs[0])
 mat.cycles.emission_sampling='NONE'
def material(name):
 m=bpy.data.materials.new(name);m.use_nodes=True;m.cycles.emission_sampling='NONE'
 return m,m.node_tree.nodes,m.node_tree.links,m.node_tree.nodes.get('Principled BSDF')
def obj(data):
 o=bpy.data.objects.new(data.name,data);s.collection.objects.link(o);return o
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


def woodland(x,y,z,level):
 R=np.random.default_rng(456+level)
 wet=fb(x*.51,y*.65,4,223)
 mask=(z>-.002)&(z<.17)&(R.random(z.shape)<.47+.31*wet)&(abs(x/y)<.53)
 roots=np.stack((x,y,z*[125,73,42,22][level]-1.25),-1)[mask]
 h=R.uniform(.12,.44,(len(roots),1))*clip(.78+.23*wet[mask,None])+.048
 # Fractured stones where the slope meets the lake
 margin=(abs(z)<.0035)&(abs(x/y)<.53)&(R.random(z.shape)<.22)
 bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1)
 boulder=bpy.context.object
 mat,n,l,p=material('Basalt');boulder.data.materials.append(mat)
 p.inputs[0].default_value=(.049,.052,.11,1)
 p.inputs['Specular IOR Level'].default_value=.1
 bank=np.stack((x,y,z*[125,73,42,22][level]-1.25),-1)[margin]
 scatter(boulder,bank,R.uniform(.018,.135,(len(bank),1))*[1,.69,.58])
 # Drooping whorls, tapering central leader
 verts=[]
 for i in range(94):
  t=i*2.4;f=R.uniform(.08,.99);r=(1-f)**.69*R.uniform(.083,.224)
  v=np.array([np.cos(t),np.sin(t),0])
  a=np.array([0,0,f]);side=np.cross(v,[0,0,1])*r*.41
  b=a+v*r-[0,0,r*.58]
  verts.extend([a+[0,0,.081],b-side,b+side,a,b+side,b-side])
 for i in range(6):
  t=i*np.pi/3
  verts.extend([[0,0,1.03],[.018*np.cos(t),.018*np.sin(t),-.13],[.018*np.cos(t+1.05),.018*np.sin(t+1.05),-.13]])
 me=bpy.data.meshes.new('Fir')
 me.from_pydata(np.array(verts).tolist(),[],np.arange(len(verts)).reshape(-1,3).tolist())
 mat,n,l,p=material('Needles');me.materials.append(mat)
 p.inputs[0].default_value=(.027,.035,.06,1)
 p.inputs['Specular IOR Level'].default_value=.12
 p.inputs['Emission Color'].default_value=(*[(.011,.011,.047),(.002,.004,.017),(.001,.002,.007)][level-1],1)
 p.inputs['Emission Strength'].default_value=1
 scatter(obj(me),roots,h*[1,1,1])
def terrain(level):
 D=[125,73,42,22][level]
 rows,cols=[(401,3001),(259,2101),(180,1550),(151,1200)][level]
 v,u=np.mgrid[-1:1:complex(rows),-.95:.95:complex(cols)]
 x=u*D;y=D*(1+v*.235)
 profile=[.062+.085*np.exp(-((u+.062)/.147)**2)+.044*np.exp(-((u-.45)/.09)**2),.017+.17*abs(u-.23),.26*abs(u-.19)-.026,.32*abs(u-.14)-.096][level]
 if level==3:profile-=.06
 z=profile-.21*abs(v+.18*noise(u*16,v,55))
 for i in range(9):
  f=2**i*8
  z+=(.86-abs(noise(u*f+v*1.3,v*.24*f,77+level*10+i)))*(.03 if level==0 else .016)*.56**i
 # Incised ribs following the fall line
 channel=u*84+v*(5+8*np.sin(34*u))+noise(u*28,v*5,312)*.57
 ribs=abs(noise(channel,v*4,313))
 z+=(.0056 if not level else .003)*(.65-ribs)
 z+=.0015*noise(u*245,v*38,314)
 if not level:
  strata=z+.22*u+.009*noise(u*44,v*8,77)
  z+=.0024+.00023*np.sin(strata*620)+.00011*np.sin(strata*1130)
 z=np.maximum(z,-.06)
 if level:woodland(x,y,z,level)
 mesh=bpy.data.meshes.new('Granite')
 j=np.arange((rows-1)*cols).reshape(-1,cols)[:,:-1].ravel()
 mesh.from_pydata(np.stack((x,y,z*D-1.25),-1).reshape(-1,3).tolist(),[],np.stack((j,j+1,j+1+cols,j+cols),-1).tolist())
 ob=bpy.data.objects.new('Ridge',mesh);s.collection.objects.link(ob)
 mesh.polygons.foreach_set('use_smooth',np.ones(len(mesh.polygons),dtype=bool))
 mat,n,l,p=material('Schist');ob.data.materials.append(mat)
 p.inputs['Specular IOR Level'].default_value=0
 p.inputs['Emission Color'].default_value=(*[(.033,.028,.105),(.014,.012,.058),(.004,.006,.024),(.001,.002,.008)][level],1)
 p.inputs['Emission Strength'].default_value=1
 tex=n.new('ShaderNodeTexNoise');tex.inputs['Scale'].default_value=1.3;tex.inputs['Detail'].default_value=6;tex.inputs['Roughness'].default_value=.64
 l.new(n.new('ShaderNodeTexCoord').outputs['Object'],tex.inputs[0])
 bump=n.new('ShaderNodeBump');bump.inputs['Distance'].default_value= .049;bump.inputs['Strength'].default_value=.55
 l.new(tex.outputs[0],bump.inputs['Height']);l.new(bump.outputs[0],p.inputs['Normal'])
 # Estimate accumulation from ledge angle and shelter
 gy,gx=np.gradient(z,.47/(rows-1),1.9/(cols-1))
 slope=(1+gx**2+gy**2)**-.5
 hollow=(np.roll(z,6,1)+np.roll(z,-6,1)-2*z)
 snow=clip((slope-.48+.12*ribs+10*hollow+.16*noise(u*41,v*11,71)+.86*(z-.1))*5)
 dark=np.array([.019,.025,.06])*(1 if level<2 else .32)
 color=dark+snow[...,None]*([.63,.72,.97] if not level else np.array([.071,.087,.138])*(1 if level==1 else .17))
 a=mesh.color_attributes.new(name='Ledges',type='FLOAT_COLOR',domain='POINT')
 a.data.foreach_set('color',np.dstack((color,np.ones_like(z))).astype('f').ravel())
 att=n.new('ShaderNodeAttribute');att.attribute_name='Ledges'
 l.new(att.outputs[0],p.inputs[0])
 # Cold skylight on the snow and mist pooling at the foot of each ridge
 air=np.array(p.inputs['Emission Color'].default_value[:3])
 mist=np.exp(-abs(z)*94)*clip(.54+.27*noise(u*9,v*3,120))
 light=air+mist[...,None]*[.007,.011,.032]+snow[...,None]*[.007,.009,.021]*(1 if level==0 else .09)
 air_attr=mesh.color_attributes.new(name='Haze',type='FLOAT_COLOR',domain='POINT')
 air_attr.data.foreach_set('color',np.dstack((light,np.ones_like(z))).astype('f').ravel())
 skyfill=n.new('ShaderNodeAttribute');skyfill.attribute_name='Haze'
 l.new(skyfill.outputs[0],p.inputs['Emission Color'])
def lake(k):
 bpy.ops.mesh.primitive_plane_add(size=440,location=(0,100,-1.25))
 mat,n,l,p=material('Lake');bpy.context.object.data.materials.append(mat)
 g=n.new('ShaderNodeBsdfGlossy');g.inputs['Roughness'].default_value=.018 if k<2 else .002
 g.inputs[0].default_value=(.32,.32,.46,1)
 l.new(g.outputs[0],n.get('Material Output').inputs[0])
 if k<2:
  tex=n.new('ShaderNodeTexNoise');tex.inputs['Scale'].default_value=4;tex.inputs['Detail'].default_value=4
  vec=n.new('ShaderNodeVectorMath');vec.operation='MULTIPLY';vec.inputs[1].default_value=(.23,1,1)
  l.new(n.new('ShaderNodeTexCoord').outputs['Object'],vec.inputs[0]);l.new(vec.outputs[0],tex.inputs[0])
  bump=n.new('ShaderNodeBump');bump.inputs['Distance'].default_value=[.026,.006][k];l.new(tex.outputs[0],bump.inputs['Height']);l.new(bump.outputs[0],g.inputs['Normal'])
 for i in range(4):terrain(i)
def clouds():
 bpy.ops.mesh.primitive_cube_add(location=(0,26,-4.8));ob=bpy.context.object;ob.scale=(32,25,2.8)
 bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
 mat,n,l,p=material('Mist');ob.data.materials.append(mat)
 out=n.get('Material Output');n.remove(p)
 vol=n.new('ShaderNodeVolumeScatter');l.new(vol.outputs[0],out.inputs[1]);vol.inputs[2].default_value=.48
 tex=n.new('ShaderNodeTexNoise');tex.inputs['Scale'].default_value=.43;tex.inputs['Detail'].default_value=5
 l.new(n.new('ShaderNodeTexCoord').outputs['Object'],tex.inputs[0])
 r=n.new('ShaderNodeMapRange');r.inputs[1].default_value=.52;r.inputs[2].default_value=.65;r.inputs[4].default_value=3
 l.new(tex.outputs[0],r.inputs[0]);l.new(r.outputs[0],vol.inputs[0])
 s.cycles.volume_step_rate=.35
for name in args[2:] or states:
 start=time.time();bpy.ops.wm.read_factory_settings(use_empty=True)
 s=bpy.context.scene;s.render.engine='CYCLES';s.cycles.samples=S;s.cycles.use_denoising=True;s.cycles.max_bounces=3;s.cycles.volume_bounces=1
 pref=bpy.context.preferences.addons['cycles'].preferences
 pref.compute_device_type='OPTIX';pref.refresh_devices()
 for device in pref.devices:device.use=device.type=='OPTIX'
 s.cycles.device='GPU';s.cycles.denoiser='OPENIMAGEDENOISE'
 s.cycles.denoising_input_passes='RGB_ALBEDO_NORMAL';s.cycles.denoising_prefilter='ACCURATE'
 s.cycles.use_adaptive_sampling=False
 s.render.resolution_x=W;s.render.resolution_y=H;s.render.resolution_percentage=100
 s.render.film_transparent=True;s.render.image_settings.color_mode='RGBA';s.view_settings.view_transform='AgX';s.view_settings.look='AgX - Medium High Contrast'
 world=bpy.data.worlds.new('Night');s.world=world;world.color=(.065,.069,.19)
 bpy.ops.object.camera_add(rotation=(np.pi/2,0,0));s.camera=bpy.context.object;cam=s.camera.data;cam.lens=36;cam.shift_y=.008;cam.clip_end=1000
 k=states.index(name) if name in states else 2
 sky(k)
 bpy.ops.object.light_add(type='SUN');sun=bpy.context.object;sun.data.energy=6 if name=="clouds" else 1.25;sun.data.color=(.53,.66,1);sun.data.angle=.05
 sun.rotation_euler=Vector((-.24,-1,-.19)).to_track_quat('-Z','Y').to_euler()
 if name=='clouds':clouds()
 else:lake(k)
 s.render.filepath=os.path.abspath('work/sleep_'+name+'.png')
 bpy.ops.render.render(write_still=True)
 print('DONE',name,time.time()-start,flush=True)
 subprocess.run(['python',__file__,name],check=True)

