"""blender -b -t 6 -P observatory.py -- 1600 48 [long]"""
import os,sys
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from studio import *

s.world.color=(.16,.115,.26)
light('SUN',(-1,.12,.39),1.66,(.7,.625,1),.06)
def night():
    # Integrate the stellar paths into a float radiance texture.
    w=2400;h=1200
    x,z=grid(-.6,.6,w,-.085,.515,h)
    haze=fb(x*7,z*31,22,6)
    dust=fb(x*11,(z-.48*x)*20,71,7,.58)
    a=rgb(exp(-abs(z)*7.7),(.169,.056,.451))
    a+=rgb(exp(-abs(z)*3),(.007,.006,.057))
    a+=rgb(exp(-((z-.046)/.064)**2)*(1+.22*haze),(.19,.058,.121))
    a+=rgb(exp(-hypot((x-.158)*.62,z-.075)*12),(.48,.33,.64))
    a+=rgb(exp(-((z-.48*x-.14)/.092)**2)*sat(.42+dust*.36)**2,(.046,.033,.121))
    rng=np.random.default_rng(588)
    paths=np.zeros((h,w,3),'f')
    for i in range(1670):
        r=.81*rng.random()**.65
        start=rng.random()*pi*2
        length=1.36 if 'long' in variants else 1.13
        t=np.linspace(start,start+length,int(r*length*3600)+5,dtype='f')
        u=(.46+r*np.cos(t))*2000
        v=(.255+r*np.sin(t))*2000
        ok=(u>=2)&(u<w-3)&(v>=2)&(v<h-3)
        if not ok.any():continue
        u,v=u[ok],v[ok]
        j=u.astype('i');k=v.astype('i')
        brightness=.006+.49*rng.random()**7
        c=brightness*np.array([rng.uniform(.6,1.1),.77,1.1])
        for dx in (0,1):
            for dy in (0,1):
                weight=(1-abs(u-j-dx))*(1-abs(v-k-dy))
                np.add.at(paths,(k+dy,j+dx),rgb(weight,c))
    for i in range(2):
        paths=.4*paths+.15*sum(np.roll(paths,d,ax) for d in [-1,1] for ax in [0,1])
    mask=(.067+.933*sat((.319-z)*8))*sat((z-.035)*13)
    a+=paths*mask[...,None]
    sky(a,-.085,.515)
night()
for i in range(3):
    d=[330,210,145][i]
    x,y=grid(-.72,.72,810,-.19,.19,130)
    ridge=abs(y+.023*fb(x*9,y*9,22))
    z=[.034,-.025,-.072][i]+(.081+i*.028)*abs(x-.1)-.75*ridge
    z+=.028*fb(x*10,y*9,25+10*i,7)
    z+=.022*(.44-abs(noise(x*19,y*12,12+i)))
    m=material('Range',(.015,.009,.031),air=[(.104,.054,.23),(.039,.021,.108),(.009,.005,.031)][i])
    surface('Range',x*d,d*(1+y),z*d,m)
m=material('Lava',(.013,.009,.027),.75)
bump(m,1.7,.54,6,.84)
for i in range(2):
    x,v=grid(-62,68,810,-30,20,250)
    u=x+.48*v
    z=4.2-abs(v+2*fb(u/11,v/12,66))*.68-.26*abs(u-16)
    z+=2.6*fb(u/11,v/9,34+i*32,7,.55)+.8*fb(u/3,v/2,80,5)
    if i==0:z=np.maximum(z,3.7-.097*((x-15)**2+v**2)+1.4*fb(x/4,v/4,51,6,.58))
    for k in range(5):
        freq=2**k/3
        z+=1.2*(.34-abs(noise(u*freq,v*freq*.61,73+k+i)))*.53**k
    surface('Rim',x,100+v-i*34,z-13*i,m,False)
# Slit and shutter rails on a rotating aluminium hemisphere.
silver=material('Aluminium',(.85,.84,.97),.39,.29)
concrete=material('Concrete',(.22,.18,.32),.72)
bump(concrete,4,.042)
dark=material('Anodised metal',(.038,.027,.063),.38,.44)
black=material('Interior',(.004,.003,.009),.87)
R=6.45;angle=-.73
def local(x,y,z):
    return (15+x*cos(angle)-y*sin(angle),100+y*cos(angle)+x*sin(angle),10+z)
def base(m,z,r,h):
    cyl(m,(15,100,z),r,h,.046)
base(concrete,5.36,5.94,8.43)
base(dark,2.5,6.04,2.84)
base(dark,9.67,6.51,.56)
base(silver,9.98,6.52,.17)
base(dark,4.31,6.32,.89)
base(dark,8.16,6.69,.2)
for i in range(32):
    a=2*pi*i/32
    cyl(dark,(15+6.56*cos(a),100+6.56*sin(a),8.69),.045,1,n=8)
for z in (8.65,9.16):torus(dark,(15,100,z),6.56,.043)
for i in range(15):
    a=2*pi*i/15
    box(dark,(15+5.93*cos(a),100+5.93*sin(a),6.73),(.09,.24,.65),.03,(0,0,a))

def panel(a,b,r,m,start=0,end=pi):
    u,t=grid(a,b,66,start,end,95)
    q=np.sqrt(np.maximum(0,r*r-u*u))
    ob=surface('Dome',*local(u,-q*np.cos(t),q*np.sin(t)),m)
    shell=ob.modifiers.new('Skin','SOLIDIFY');shell.thickness=.09
for side in [-1,1]:
    def wing(a,b,r,m):
        l,h=sorted([a*side,b*side]);panel(l,h,r,m)
    wing(1.43,R,R,silver)
    wing(1.42,1.66,R+.21,dark)
    wing(1.65,1.96,R+.19,silver)
    for i in [3.38,4.97,5.99]:wing(i,i+.048,R+.027,dark)
panel(-1.46,1.46,R,silver,pi*.63)
panel(-1.44,1.44,R-1.14,black)
render('observatory')
