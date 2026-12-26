"""blender -b -t 6 -P lighthouse.py -- 1600 48 [storm]"""
import os,sys
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from studio import *

s.world.color=(.07,.105,.32)
light('SUN',(-1,.5,.39),1.8,(.38,.52,1),.085)
x,z=grid(-.6,.6,1400,-.08,.55,750)
cloud=fb(x*7,z*39,93,7,.59)
air=exp(-abs(z)*8)*(1+.32*cloud)
a=rgb(air,(.133,.203,.79))+rgb(exp(-abs(z)*3),(.008,.013,.105))
a+=rgb(exp(-hypot((x+.21)*.46,z)*13),(.33,.33,.59))
sky(a,-.08,.55)

# Distant coastline
for i in range(2):
    x,y=grid(-.7,.7,720,-.12,.12,80)
    z=.038-.021*i-.098*(x+.36)-abs(y)*1.6+.022*fb(x*11,y*8,55+i*10)
    D=340-110*i
    surface('Cape',D*x,D*(1+y),D*z-3,material('Haze',(.005,)*3,air=[(.18,.232,.57),(.067,.098,.34)][i]))

# Sea swells with short ripples running across the wind
u,v=grid(-.68,.68,600 if W>800 else 350,0,1,490 if W>800 else 300)
y=5.5*exp(v*4.6);x=y*u
z=-3+.057*fb(.42*x,1.5*y,30,5)+.14*fb(x*.14,y*.46,88,4)
sea=material('Ocean',(.009,.018,.067),.195,.48)
bump(sea,2.7,.026,3,.48)
surface('Surf',x,y,z,sea)

# Folded outcrop below the light
rock=material('Basalt',(.048,.06,.088),.49)
bump(rock,1.25,.48,6,.86)
for i in range(3):
    x,v=grid(-55,85,790 if W>800 else 380,-30,29,330 if W>800 else 165)
    y=[100,75,48][i]+v
    u=x+.37*v+3*fb(x/11,v/15,32+i*4,4)
    ridge=abs(v+4*fb(x/13,v/16,40+i*3,4))
    z=[4,-1.8,-5][i]-.48*ridge-.48*np.maximum(0,13-u)-.105*(u-13)+(.23 if i==1 else 0)*np.maximum(u-18,0)
    z+=1.8*fb(u/8,v/6,14+i*11,7,.54)+1.1*fb(u/2,v/5,81-i*10,5)
    if not i:z=np.maximum(z,4.69-.14*((x-14)**2+v**2))
    surface('Headland',x,y,z,rock,False)
white=material('Limewash',(1,1,1),.72)
bump(white,5,.02)
iron=material('Enamel',(.014,.021,.04),.35,.4)
lamp=material('Lens',(.8,.5,.1),air=(5,1.35,.045))
def tower(m,z,r,h,top=None):
    return cyl(m,(14,100,z),r,h,.025,top)
tower(white,9.6,2.55,12.6,1.47)
tower(iron,4.8,2.66,.83)
tower(iron,15.7,1.4,.88,2.03)
tower(iron,16.22,2.25,.24)
tower(iron,16.58,1.26,.54)
tower(lamp,17.66,1.12,1.64)
tower(iron,18.55,1.53,.22)
tower(iron,19.19,1.53,1.13,.1)
tower(iron,20,.073,1.15)
for i in range(12):
    a=i*pi/6
    for r,h,t in [(2.13,16.83,.04),(1.14,17.63,.085)]:
        cyl(iron,(14+r*cos(a),100+r*sin(a),h),t,1.06 if r>2 else 1.77,n=8)
for z in (16.85,17.36):torus(iron,(14,100,z),2.13,.046)
for z in (7,10.3,13.6):
    r=2.55-(z-3.3)*.086
    box(iron,(14-r*.41,100-r*.91,z),(.17,.1,.4),.025,(0,0,-.42))
light('POINT',(13.9,99,17.64),45,(1,.4,.06),.5)
if 'storm' in variants:s.world.color=(.035,.05,.14)
render('lighthouse')
