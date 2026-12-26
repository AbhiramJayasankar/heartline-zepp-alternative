"""blender -b -t 6 -P gym.py -- 1536 88 [close]"""
import os,sys
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from studio import *

s.world.color=(.006,.004,.003)
cam.location.z=.106
cam.data.lens=60
cam.data.shift_y=-.012
cam.data.dof.use_dof=True
cam.data.dof.focus_distance=1.385
cam.data.dof.aperture_fstop=4.35 if 'close' not in variants else 1.4
cam.data.dof.aperture_blades=9
def worn(name,c,scale,grain,metal,rough):
    m=material(name,(c,)*3,rough,metal)
    t,normal=bump(m,scale,grain,5,.78)
    new,link,p=nodes(m)
    patina=new('ShaderNodeTexNoise');patina.inputs['Scale'].default_value=33
    patina.inputs['Detail'].default_value=7
    link(new('ShaderNodeTexCoord').outputs['Object'],patina.inputs[0])
    mix=new('ShaderNodeMixRGB');mix.inputs[0].default_value=.4
    link(t,mix.inputs[1]);link(patina.outputs[0],mix.inputs[2])
    ramp=new('ShaderNodeValToRGB');link(mix.outputs[0],ramp.inputs[0])
    a,b=ramp.color_ramp.elements;a.position=.47;b.position=.67
    a.color=(*(c*.52,)*3,1);b.color=(*(c*4.2,)*3,1)
    link(ramp.outputs[0],p.inputs[0])
    return m
rubber=worn('Vulcanized rubber',.014,420,.00165,.02,.63)
box(rubber,(0,1.5,-.05),(4,4,.05))
iron=worn('Cast iron',.063,520,.00097,.66,.46)
plate=worn('Powder coat',.031,450,.00031,.48,.39)
steel=worn('Steel',.34,810,.00024,.9,.31)

# Fuse the arched grip into the shoulders of a single casting.
X,Y=.115,1.42
body=ball(iron,(X,Y,.092),(.115,.108,.105))
curve=bpy.data.curves.new('Grip','CURVE')
curve.dimensions='3D';curve.resolution_u=24
curve.bevel_depth=.018;curve.bevel_resolution=8
spline=curve.splines.new('BEZIER')
points=[(-.052,.159,1.55),(-.087,.221,1.09),(-.09,.265,1),(-.063,.294,1),
        (0,.298,1),(.063,.294,1),(.09,.265,1),(.087,.221,1.09),(.052,.159,1.55)]
spline.bezier_points.add(len(points)-1)
for p,(x,z,r) in zip(spline.bezier_points,points):
    p.co=(X+x*.98,Y+x*.19,z);p.radius=r
    p.handle_left_type=p.handle_right_type='AUTO'
grip=bpy.data.objects.new('Grip',curve);s.collection.objects.link(grip)
bpy.ops.object.select_all(action='DESELECT')
grip.select_set(True);bpy.context.view_layer.objects.active=grip
bpy.ops.object.convert(target='MESH')
body.select_set(True);bpy.context.view_layer.objects.active=body
bpy.ops.object.join()
bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
body.data.remesh_voxel_size=.00135
bpy.ops.object.voxel_remesh()
body.data.materials.clear()
body.data.materials.append(iron)
for poly in body.data.polygons:poly.material_index=0
sm=body.modifiers.new('Fillet','SMOOTH');sm.iterations=12;sm.factor=.7
bpy.ops.object.shade_smooth()
cyl(iron,(X,Y,.009),.066,.018,.004)
# Plates and sleeve share the same inclined axis in plan.
axis=Vector((.70,.714,0)).normalized()
rot=axis.to_track_quat('Z','Y').to_euler()
def at(t):return Vector((-.26,2.34,.225))+axis*t
def disc(m,t,r,width,edge):
    return cyl(m,at(t),r,width,edge,n=144,rot=rot)
disc(steel,.94,.014,1.94,.001)
disc(steel,.002,.025,.41,.0015)
disc(plate,-.204,.019,.002,.001)
for i in range(3):
    t=.058*i
    disc(plate,t,.225,.054,.006)
    for side in (-1,1):
        for r,rad in [(.208,.009),(.079,.007)]:
            torus(plate,at(t+side*.026),r,rad,rot)
    disc(plate,t,.073,.057,.003)
disc(steel,-.04,.044,.03,.002)
for t in (-.059,-.064,-.069,-.074):disc(steel,t,.026,.003,.0006)

# A tall softbox skims over the bell from camera left.
key=light('AREA',(-.72,1.78,.63),78,(1,.325,.114),.28,(X,Y,.15))
key.data.shape='RECTANGLE';key.data.size_y=.56
light('AREA',(.4,.25,.56),5.8,(1,.66,.45),.9,(X,Y,.13))
bounce=light('AREA',(.59,1.96,.48),4.7,(1,.54,.3),.15,(X,Y,.16))
bounce.data.shape='RECTANGLE';bounce.data.size_y=.63
returns=bpy.data.collections.new('Reflected light')
returns.objects.link(body)
bounce.light_linking.receiver_collection=returns
# Haze and suspended flecks within the light
fog=material('Chalk',(0,0,0))
new,link,p=nodes(fog)
fog.node_tree.nodes.remove(p)
vol=new('ShaderNodeVolumeScatter')
vol.inputs['Density'].default_value=.008
vol.inputs['Anisotropy'].default_value=.17
link(vol.outputs[0],fog.node_tree.nodes.get('Material Output').inputs[1])
box(fog,(-.25,2.3,.36),(1.44,1.33,.68))
dust=material('Dust',(.89,.84,.78))
rng=np.random.default_rng(531)
verts=[];faces=[]
for i in range(3600):
    start=len(verts)
    x,y,z=rng.normal((-.17,1.65,.207),(.19,.35,.089))
    r=.00015+.00068*rng.random()**4
    verts.extend([(x-r,y,z-r),(x+r,y,z-r),(x,y,z+r),(x,y-r,z)])
    faces.extend([(start+a,start+b,start+c) for a,b,c in [(0,1,2),(0,3,1),(0,2,3),(1,3,2)]])
mesh=bpy.data.meshes.new('Dust');mesh.from_pydata(verts,[],faces)
ob=bpy.data.objects.new('Dust',mesh);s.collection.objects.link(ob);finish(ob,dust)
render('gym')
