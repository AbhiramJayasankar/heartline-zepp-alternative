"""blender -b -t 6 -P stones.py -- 480 12 [calm medium high]"""
import sys, os
sys.path.insert(0,os.getcwd())
from studio import *

def dusk():
    z,x=np.mgrid[-.16:1.05:400j,-1.3:1.3:800j]
    gust=fb(x*5,z*15,7)
    r=np.hypot((x+.102)*.74,z-.104)
    glow=exp(-r*8.5)
    veil=exp(-((z-.13)/.165)**2)
    sky=[.006,.037,.049]+(veil*clip(1+.15*gust,.15,2))[...,None]*[.086,.345,.305]
    sky+=glow[...,None]*[2.4,3.8,3.03]
    # Distant, heavily defocused wooded shoreline
    for j in range(2):
        top=.054-.067*j+.109*sin(x*7+4*j+3)+.025*fb(x*7,j,62+j)
        edge=clip((top-z)*160+fb(x*165,z*8,j,3)*1.7,0,1)
        tone=(.65-.45*j)*(.78+.1*gust+2*glow)
        bank=tone[...,None]*[.054,.187,.174]
        sky+=(bank-sky)*edge[...,None]
    wisps=fb(x*6,z*54+x*(5 if k==2 else 1),30)
    fog=exp(-((z+.021+.008*gust)/.052)**2)*clip(.65+.24*wisps,0,1)
    sky+=fog[...,None]*([.24,.49,.41]+glow[...,None]*[2,2.65,2.17])
    luminous(grid('Inlet',x*50,71.36,1.05+z*50),sky)
    light=bpy.data.lights.new('North window','AREA')
    light.shape='DISK'; light.size=4.6
    light.color=(.76,1,.933); light.energy=510
    lamp=obj(light); lamp.location=(-2.3,3.4,4.1)
    lamp.rotation_euler=Vector((-2.3,3.4,3.3)).to_track_quat('Z','Y').to_euler()

def pebble(i):
    # Warped strata of pale quartz through wet basalt
    m,n,l,p=material('Slate',rough=.285)
    p.inputs['Coat Weight'].default_value=.19
    p.inputs['Coat Roughness'].default_value=.18
    def noise(scale):
        t=n.new('ShaderNodeTexNoise')
        t.inputs['Scale'].default_value=scale
        t.inputs['Detail'].default_value=5
        t.inputs['Roughness'].default_value=.63
        l(n.new('ShaderNodeNewGeometry').outputs[0],t.inputs[0])
        return t.outputs[0]
    ramp=n.new('ShaderNodeValToRGB')
    els=ramp.color_ramp.elements
    els[0].position=.26; els[0].color=(.017,.024,.026,1)
    els[1].position=.74; els[1].color=(.151,.174,.161,1)
    l(noise(6),ramp.inputs[0])
    tint=n.new('ShaderNodeAttribute'); tint.attribute_name='grain'
    mul=n.new('ShaderNodeMixRGB'); mul.blend_type='MULTIPLY'
    mul.inputs[0].default_value=1
    l(tint.outputs[0],mul.inputs[1]); l(ramp.outputs[0],mul.inputs[2])
    l(mul.outputs[0],p.inputs[0])
    bump=n.new('ShaderNodeBump')
    bump.inputs['Distance'].default_value=.0038; bump.inputs['Strength'].default_value=.44
    l(noise(117),bump.inputs['Height']); l(bump.outputs[0],p.inputs['Normal'])
    return m

def stack():
    sizes=[(.81,.62,.308),(.66,.51,.244),(.514,.42,.218),(.402,.329,.173),(.27,.24,.156)]
    offsets=[[.0,.012,-.016,.016,.003],[0,.085,.155,.295,.394],[-.15,-.117,.04,.77,1.27]][k]
    tilt=[[0,.016,-.028,.024,-.012],[0,-.095,-.147,-.206,-.232],[0,-.083,-.27,-1.02,.52]][k]
    lat,lon=np.mgrid[-pi/2:pi/2:137j,0:2*pi:241j]
    def power(v,g):return np.sign(v)*abs(v)**g
    for i,(a,b,c) in enumerate(sizes):
        u=power(cos(lat),.83)
        X=u*cos(lon); Y=u*sin(lon); Z=power(sin(lat),.83)
        f=1+.036*fb(X*1.5+.5*Z,Y*1.5+.54*Z,14+i,4)
        x=a*X*f*(1+.045*Z)
        y=b*Y*f*(1-.09*X)
        z=c*Z*(1+.071*sin(i*5+X*3+Y)+.38*(f-1))+.016*X*cos(i*3)
        grain=Z*.84+X*[.43,-.41,.82,.29,-.42][i]+Y*.34+.045*fb(X*4+Y,Z*5,20+i,5)
        vein=exp(-((grain-.34)/.038)**2)+.38*exp(-((grain-.46)/.02)**2)
        value=[.55,1.17,.61,1.4,.78][i]*(1+.99*vein)
        t=tilt[i]
        x,z=x*cos(t)-z*sin(t)+offsets[i],x*sin(t)+z*cos(t)
        # Settle each stone on the top profile of its neighbour.
        bins=np.rint((x+2)*240).astype(int)
        if i==0: z+=.088
        elif k==2 and i>=3: z+=[.78,.063][i-3]; y-=.16
        else: z+=np.max(top[bins]-z)-.007
        top=np.full(1100,-10.)
        np.maximum.at(top,bins,z)
        rock=grid('River stone',x,y,z,pebble(i))
        attr(rock,'grain',value[...,None]*[.946,1,.955])

def lake():
    m,n,l,p=material('Deep pool',(.004,.027,.025),.025)
    p.inputs['IOR'].default_value=1.333
    v,x=np.mgrid[0:1:740j,-1:1:800j]
    y=-6+v*11+v**8*56
    x=x*(9+y)*.39
    r=np.hypot(x,y)
    z=.006*exp(-((np.hypot(x,y*1.29)-.79)/.047)**2)
    if k==1:
        z+=.009*sin(16*r-1.7)*exp(-.57*r)*clip((r-.67)*4,0,1)
    if k==2:
        h=np.hypot(x-1.27,y+.16)
        z+=.031*sin(23*h-1)*exp(-1.3*h)
        z+=.014*sin(14*r)*exp(-.5*r)+.007*fb(x*2,y*4,76,4)
    z+=.004*fb(x*.89,y*2.7,5,4)*clip((y-1.4)*.45,0,1)
    water=grid('Water',x,y,z,m)
    mist=clip((y-3)/23,0,1)**.83*(.88+.18*fb(x*.34,y*.68,22))
    attr(water,'fog',mist[...,None]*[.21,.46,.41])
    t=n.new('ShaderNodeAttribute'); t.attribute_name='fog'
    l(t.outputs['Color'],p.inputs['Emission Color']); p.inputs['Emission Strength'].default_value=1
    m.cycles.emission_sampling='NONE'

def splash():
    m,n,l,p=material('Spray',(.72,.94,.9),.061)
    p.inputs['Transmission Weight'].default_value=.93
    p.inputs['IOR'].default_value=1.333
    R=np.random.default_rng(93)
    t,a=np.mgrid[0:1:46j,0:2*pi:361j]
    crest=clip(.49+.28*fb(cos(a)*5,sin(a)*5,5,4)+.2*sin(a*7),.09,1)
    radius=.21+.29*t**2+.047*sin(a*6)*t
    z=-.032+.422*t*crest*(1+.25*cos(a))
    o=grid('Crown',1.27+radius*cos(a),-.16+radius*sin(a),z,m)
    o.modifiers.new('Film','SOLIDIFY').thickness=.009
    bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=2)
    drop=bpy.context.object; drop.data.materials.append(m)
    for face in drop.data.polygons: face.use_smooth=True
    for j in range(115):
        d=obj(drop.data) if j else drop
        a=R.uniform(0,2*pi)
        h=R.uniform(.045,.53)*(1+cos(a)*.28); r=R.uniform(.32,.83)
        d.location=(1.27+r*cos(a),-.16+r*sin(a),h)
        size=R.uniform(.004,.022)*(1-h*.83)
        d.scale=(size,size,size*R.uniform(1,2.25))
        d.rotation_euler=Vector((cos(a),sin(a),R.uniform(-1,2))).to_track_quat('Z','Y').to_euler()

for name in args[2:] or ['calm','medium','high']:
    k=['calm','medium','high'].index(name)
    s=setup(9,5.6,1.05,-.099,(.177,.278,.283))
    dof=s.camera.data.dof
    dof.use_dof=True; dof.focus_distance=8.84; dof.aperture_fstop=.41
    s.cycles.max_bounces=5
    s.cycles.sample_clamp_indirect=4
    dusk(); stack(); lake()
    if k==2: splash()
    render('stones_'+name)
