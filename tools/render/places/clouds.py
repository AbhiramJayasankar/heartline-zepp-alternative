"""blender -b -t 6 -P clouds.py -- 1440 56 [ice]"""
import os,sys
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from studio import *

cam.data.shift_y=-.158
s.world.color=(.125,.32,.61)
dawn=light('SUN',(-1,.21,.208),8.8,(1,.485,.22) if 'ice' not in variants else (1,.94,.98),.09)
x,z=grid(-.6,.6,1050,-.24,.36,530)
f=exp(-abs(z+.02)*11.5)*(1+.145*fb(x*6,z*42,49))
a=rgb(f,(.33,.68,1.12))+rgb(f**.3,(.009,.067,.205))
a+=rgb(exp(-hypot((x+.205)*.41,z+.023)*14),(1.38,.95,.62))
sky(a,-.24,.36)

def schist(far):
    m=material('Ice',(.65,.7,.83),.8,air=far)
    new,link,p=nodes(m)
    t,normal=bump(m,2.7,.126,6,.58)
    sep=new('ShaderNodeSeparateXYZ');link(normal,sep.inputs[0])
    ramp=new('ShaderNodeValToRGB');link(sep.outputs[2],ramp.inputs[0])
    lo,hi=ramp.color_ramp.elements
    lo.position=.45;hi.position=.66
    if far[0]>.1:
        hi.color=(.16,.23,.26,1)
        lo.color=(.035,.055,.08,1)
        link(ramp.outputs[0],p.inputs[0])
        return m
    lo.color=(.046,.068,.10,1);hi.color=(.85,.92,1,1)
    link(ramp.outputs[0],p.inputs[0])
    return m
for i in range(2):
    D=[315,185][i]
    x,y=grid(-.75,.75,950,-.15,.16,130)
    r=abs(y+.025*fb(x*9,y*9,20))
    z=-.023-.025*i-r*.96+.035*fb(x*9,y*6,11+i*7,7,.54)
    z+=.023*(.5-abs(noise(x*31,y*19,64)))
    surface('High range',x*D,D*(1+y),D*z-5,schist([(.34,.64,.98),(.2,.39,.67)][i]))

# A glacial horn eroded into a fan of rock spurs
x,y=grid(-42,43,1080 if W>800 else 600,-34,23,670 if W>800 else 380)
u=x+1.38*fb(x/8,y/11,13)+.22*y
v=y+1.08*fb(x/9,y/9,53)
z=7.85-hypot(u*1.25,v*1.12)
for dx,dy,sl in [(-1,-.4,.85),(.8,-1,.73),(.2,-1,.76),(1,.1,.88),(-.43,-1,.92)]:
    d=(u*dx+v*dy)/hypot(dx,dy)
    spur=7.5-d*(sl+.06)-abs(u*dy-v*dx)*1.2
    z=np.maximum(z,np.where(d>0,spur,-100))
for i in range(8):
    freq=2.12**i/4
    z+=1.52*(.39-abs(noise((u-.15*v)*freq,v*freq*.59,81+i)))*.57**i
z+=.95*fb(u/5,v/8,94,7,.55)
summit=surface('Summit',x+13,y+100,z,schist((.019,.053,.115)))

# A density field with larger rolls and fine scalloped edges
m=material('Vapour',(1,1,1))
new,link,p=nodes(m)
m.node_tree.nodes.remove(p)
def op(kind,a,b):
    node=new('ShaderNodeMath');node.operation=kind
    for idx,val in enumerate([a,b]):
        if isinstance(val,(int,float)):node.inputs[idx].default_value=val
        else:link(val,node.inputs[idx])
    return node.outputs[0]
pos=new('ShaderNodeNewGeometry').outputs['Position']
sep=new('ShaderNodeSeparateXYZ');link(pos,sep.inputs[0])
def field(scale,detail):
    t=new('ShaderNodeTexNoise');t.inputs['Scale'].default_value=scale
    t.inputs['Detail'].default_value=detail;t.inputs['Roughness'].default_value=.58
    link(pos,t.inputs[0])
    return op('SUBTRACT',t.outputs[0],.5)
height=op('ADD',op('MULTIPLY',field(.076,5),22),op('MULTIPLY',field(.48,5),8))
den=op('SUBTRACT',height,op('ADD',sep.outputs[2],12.5))
vol=new('ShaderNodeVolumeScatter')
link(op('MULTIPLY',op('MAXIMUM',den,0),.78),vol.inputs['Density'])
vol.inputs['Color'].default_value=(.95,.98,1,1)
vol.inputs['Anisotropy'].default_value=.32
link(vol.outputs[0],m.node_tree.nodes.get('Material Output').inputs[1])
clouds=box(m,(0,96,-14),(112,91,10))
def illuminate(ob,obj):
    group=bpy.data.collections.new('Selective')
    group.objects.link(obj)
    ob.light_linking.receiver_collection=group
illuminate(dawn,summit)
illuminate(light('SUN',(-1,.42,.22),4.2,(.58,.79,1),.12),clouds)
s.cycles.volume_step_rate=.32
s.cycles.volume_bounces=2
render('clouds')
