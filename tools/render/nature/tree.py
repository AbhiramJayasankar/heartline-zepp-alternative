"""blender -b -t 6 -P tree.py -- 480 5 [steady young older]"""
import sys, os, random, math
sys.path.insert(0,os.getcwd())
from studio import *

def landscape():
    # The camera looks horizontally. Screen-space coordinates are in frame widths.
    y,x=np.mgrid[-.1:.62:380j,-.57:.57:650j]
    r=np.hypot(x-.176,y-.176)
    clouds=fb(x*6,y*33+x*2,35,7)
    strength=exp(-23*np.maximum(y-.13,0)**1.55)*(1+.124*clouds)
    sky=[.037,.021,.043]+strength[...,None]*[2.1,.95,.18]
    sky+=(6*exp(-r*10)+43*exp(-r*62)+80*(r<.012))[...,None]*[1,.69,.35]
    luminous(grid('Sunset',x*345,560,-.85+y*345),sky)
    for i,d in enumerate([320,205,125,74]):
        t,u=np.mgrid[-1:1:60j,-.6:.6:750j]
        y=d*(1+t*.135)
        h=.112-.031*i+.036*sin(7*u+3*i+1)+.011*fb(u*10,t*.85,11*i,7)-.12*t*t
        haze=(.88**i+exp(-((u-.17)*4)**2)*1.9)*(.57**i)*(.88+.26*t+.028*fb(u*28,t*1.4,33+i))
        c=haze[...,None]*[1,.504,.12]+[.041,.018,.025]
        luminous(grid('Foothills',u*y*.575,y-40,-.85+h*y*.575),c)

def ground(x,y):
    return -.015*(x+1.2)**2-.026*y*y+.052*sin(x*.52+y*.4)+.045*fb(x*.63,y*.58,12,4)

def foliage(label,base,trans):
    m,n,l,p=material(label,base)
    p.inputs['Specular IOR Level'].default_value=.15
    e=n.new('ShaderNodeBsdfTranslucent')
    e.inputs[0].default_value=(*trans,1)
    a=n.new('ShaderNodeAddShader')
    l(p.outputs[0],a.inputs[0]); l(e.outputs[0],a.inputs[1])
    l(a.outputs[0],n['Material Output'].inputs[0])
    return m

def meadow():
    y,x=np.mgrid[-22:9:280j,-17:17:350j]
    turf=material('Turf',[(.09,.072,.018),(.125,.126,.032),(.145,.064,.018)][k])[0]
    grid('Knoll',x,y,ground(x,y),turf)
    R=np.random.default_rng(7)
    x=R.uniform(-14,14,72000); y=R.uniform(-12,5,len(x))
    z=ground(x,y)-.028
    h=R.uniform(.08,.34,len(x))*clip(1+.27*fb(x*.8,y*.8,7),.35,2)
    v=np.repeat(np.stack([x,y,z],1),4,axis=0)
    v[:,:2]+=R.normal(0,.043,(len(v),2))
    h=np.repeat(h,4)
    v=np.repeat(v[:,None],3,axis=1)
    v[:,0,0]-=.018; v[:,1,0]+=.018
    v[:,2,0]+=h*R.uniform(-.51,.95,len(h))
    v[:,2,1]+=h*R.uniform(-.9,.9,len(h))
    v[:,2,2]+=h
    m=foliage('Bent grass',[(.16,.15,.042),(.18,.25,.048),(.25,.118,.034)][k],(.34,.24,.047))
    mesh('Meadow',v,np.arange(len(h)*3).reshape(-1,3),m,False)

def scatter(points,label,c,t):
    if not len(points): return
    # A folded, pointed blade, instanced with independent orientation and size.
    leaf=mesh(label,[(0,0,0),(.42,-.29,.09),(.46,0,-.05),(.42,.29,.09),(1,0,-.19)],
              [(0,1,2),(0,2,3),(2,1,4),(2,4,3)],foliage(label,c,t))
    leaf.hide_render=True
    R=np.random.default_rng(len(points))
    o=mesh('Buds',points,[])
    attr(o,'turn',R.uniform([-1.8,-.95,0],[1.8,.68,2*pi],(len(points),3)))
    attr(o,'length',R.uniform(.105,.214,(len(points),1))*np.ones((1,3)))
    g=bpy.data.node_groups.new(label,'GeometryNodeTree')
    o.modifiers.new('Leaves','NODES').node_group=g
    for io in ['INPUT','OUTPUT']: g.interface.new_socket(name='Geometry',in_out=io,socket_type='NodeSocketGeometry')
    new=g.nodes.new; link=g.links.new
    ins=new('GeometryNodeInstanceOnPoints')
    source=new('GeometryNodeObjectInfo'); source.inputs[0].default_value=leaf
    link(source.outputs['Geometry'],ins.inputs['Instance'])
    for key,target in [('turn','Rotation'),('length','Scale')]:
        a=new('GeometryNodeInputNamedAttribute'); a.data_type='FLOAT_VECTOR'
        a.inputs['Name'].default_value=key
        link(a.outputs['Attribute'],ins.inputs[target])
    link(new('NodeGroupInput').outputs[0],ins.inputs[0])
    link(ins.outputs[0],new('NodeGroupOutput').inputs[0])

def tree():
    wood=bpy.data.curves.new('Limbs','CURVE')
    wood.dimensions='3D'; wood.bevel_depth=1; wood.bevel_resolution=1
    bark,n,l,p=material('Bark',(.108,.057,.032))
    tex=n.new('ShaderNodeTexNoise'); tex.inputs['Scale'].default_value=8
    coord=n.new('ShaderNodeVectorMath'); coord.operation='MULTIPLY'
    coord.inputs[1].default_value=(1,1,.21)
    l(n.new('ShaderNodeNewGeometry').outputs[0],coord.inputs[0]); l(coord.outputs[0],tex.inputs[0])
    bump=n.new('ShaderNodeBump'); bump.inputs['Distance'].default_value=.065
    l(tex.outputs[0],bump.inputs['Height']); l(bump.outputs[0],p.inputs['Normal'])
    wood.materials.append(bark); obj(wood)
    def arch(v):
        x,y,z=v
        lift=.65*math.exp(-((x+.52)/2.07)**2)*max(0,min(1,(z-2.6)/2))
        return (x,y,z+lift)
    def limb(path,radii):
        s=wood.splines.new('POLY')
        s.points.add(len(path)-1)
        for p,v,r in zip(s.points,path,radii): p.co=(*arch(v),1); p.radius=r
    R=random.Random(127); U=R.uniform
    fall=random.Random(55)
    leaves=[[],[],[]]
    up=Vector((0,0,1))
    def branch(a,d,r,level,bare=False):
        length=d.length
        def jitter(): return Vector((U(-1,1),U(-1,1),U(-1,1)))
        mid=a+.45*Vector((d.x,d.y,.77*d.z))+.106*length*jitter()
        b=a+Vector((d.x,d.y,.77*d.z))
        limb([a,mid,b],[r,r*.82,r*.57])
        if k==2 and fall.random()<.128 and level<6: bare=True
        if level==0:
            tips=[arch(b+jitter()*.16) for _ in range(12)]
            if bare:return
            tone=fall.choices([0,1,2],[[.61,.35,.04],[.5,.27,.23],[.44,.32,.24]][k])[0]
            leaves[tone].extend(tips[:[12,10,9][k]])
            return
        axis=d.normalized()
        u=axis.orthogonal().normalized(); v=u.cross(axis)
        phase=U(0,2*pi)
        for j in range(3):
            t=phase+j*2.16
            offset=u*math.cos(t)+v*math.sin(t)
            e=(axis*U(.64,1)+offset*(.31 if j==0 else U(.68,1.4))+up*.115).normalized()
            branch(b if j<2 else mid,e*length*U(.61,.81),r*(.68 if j==0 else .54),level-1,bare)
    trunk=[Vector(q) for q in [(-.5,0,-.5),(-.54,0,.22),(-.39,.05,1.24),(-.64,0,2.59),(-.37,0,3.08),(-.44,.07,3.69),(-.26,.1,4.23)]]
    limb(trunk,[.9,.58,.439,.388,.322,.225,.155])
    for j,(i,x,y,z) in enumerate([(3,-1.54,.18,.7),(3,1.55,-.25,.76),(4,-.48,-1,.89),(4,.94,1,.48),
                                  (4,-1.33,1,.88),(5,1.32,-.24,.74),(5,-1.26,-.21,1.05),(5,.34,-.86,1.02),
                                  (6,-.72,.5,.77),(6,.64,.13,.98),(6,-.15,-.13,1.08),(6,.17,.14,1.32),(6,-.34,-.39,1.2),(6,.37,-.28,1.18)]):
        branch(trunk[i],Vector((x*1.18,y,z*.87)),.27-.011*j,6)
    palette=[[(.115,.18,.023),(.31,.33,.051),(.47,.32,.064)],
             [(.155,.31,.041),(.34,.46,.08),(.96,.46,.51)],
             [(.46,.119,.008),(.72,.355,.015),(.29,.044,.011)]][k]
    if k==2:
        rng=np.random.default_rng(8)
        x,y=rng.normal(-.5,3.4,1200),rng.uniform(-6,2,1200)
        leaves[1].extend(zip(x,y,ground(x,y)+.115))
    for j,c in enumerate(palette): scatter(leaves[j],'Leaf '+str(j),c,np.array(c)*1.24)

for name in args[2:] or ['steady','young','older']:
    k=['steady','young','older'].index(name)
    s=setup(40,23,-.85,.113,(.49,.45,.415))
    sun((.56,1,.207),14,(1,.72,.28),.033)
    landscape(); meadow(); tree()
    render('tree_'+name)
