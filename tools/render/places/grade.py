"""Finish the Cycles plate, preserving a dark foreground for UI."""
import sys,os
from PIL import Image
import numpy as np
from numpy import exp, hypot
name=sys.argv[1]
im=Image.open('work/'+name+'_raw.png').convert('RGB')
w,h=im.size
y,x=np.mgrid[:h,:w].astype('f')/w
y*=w/h
def rgb(a,c):return a[...,None]*np.array(c,dtype='f')
def sat(a):return np.clip(a,0,1)
def smooth(a):
    a=sat(a)
    return a*a*(3-2*a)
a=np.array(im,'f')
base=[3,4,9]
if name=='lighthouse':
    a[:,:,1]-=.057*np.maximum(a[:,:,2]-a[:,:,0],0)
    d=.64-x; z=(y-.301)*h/w
    r=hypot(d,z)
    beam=exp(-((z-.092*d)/(.004+.071*abs(d)))**2*1.1)
    haze=np.array(Image.fromarray(np.random.default_rng(4).normal(1,.13,(48,23)).astype('f')).resize((w,h),Image.Resampling.BICUBIC))
    beam*=1+(haze-1)*sat(d*5)
    beam*=sat(d*150)*exp(-2.75*abs(d))
    a+=rgb(beam,(198,142,56))
    aura=exp(-r*32)*.55+exp(-r*145)*1.16
    a+=rgb(aura,(182,85,13))
if name=='clouds':
    a*=(.80+.20*smooth((y-.093)/.177))[...,None]
if name=='gym':base=[7,4,3]
if name=='observatory':
    base=[5,3,10]
    a[:,:,0]+=.18*np.maximum(0,a[:,:,2]-a[:,:,1])
fade=1-smooth((y-.555)/.255)
fade*=1-.42*exp(-((x-.12)/.38)**2-((y-.74)/.115)**2)
a=a*fade[...,None]+rgb(1-fade,base)
a+=np.random.default_rng(51).normal(size=(h,w,1))*.67
im=Image.fromarray(np.clip(a+.5,0,255).astype('uint8'))
im.save('work/'+name+'.png')
if w>=1280:
    os.makedirs('out',exist_ok=True)
    im.resize((1280,1190),Image.Resampling.LANCZOS).save('out/'+name+'.webp',quality=88,method=6)
