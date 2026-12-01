"""Original Repair Workshop artwork. Geometry masks are supersampled;
all color shading is authored directly in the embedded Display P3 working space.
No sRGB color pixels are relabeled. Run from any working directory.
"""
from pathlib import Path
import math
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
ICC = (Path(__file__).resolve().parent / 'display-p3.icc').read_bytes()
S = 4
N = 1024
Y, X = np.mgrid[:N,:N].astype(float)
X += .5
Y += .5
def rgb(h): return np.array(tuple(bytes.fromhex(h)), dtype=float)
def mask(draw):
    im=Image.new('L',(N*S,N*S)); draw(ImageDraw.Draw(im))
    return im.resize((N,N), Image.Resampling.LANCZOS)
def box(b): return tuple(round(v*S) for v in b)
def rr(b,r): return mask(lambda d:d.rounded_rectangle(box(b),radius=r*S,fill=255))
def el(b): return mask(lambda d:d.ellipse(box(b),fill=255))
def stroke(points,w):
    def draw(d):
        d.line([(int(x*S),int(y*S)) for x,y in points],fill=255,width=w*S,joint='curve')
        for x,y in points:d.ellipse(box((x-w/2,y-w/2,x+w/2,y+w/2)),fill=255)
    return mask(draw)
def sub(a,b): return Image.fromarray(np.maximum(np.array(a).astype(int)-np.array(b),0).astype('uint8'))
circle=el((0,0,1024,1024))
ca=np.array(circle); dist=np.hypot(X-512,Y-512)
ca[dist<=511]=255; ca[dist>=513]=0
circle=Image.fromarray(ca)
def paint(layer,m,colors,top=0,bottom=1024,oblique=False,bevel=False):
    t=np.clip(((X-100)*.4226+(Y-80)*.9063)/1000,0,1) if oblique else np.clip((Y-top)/(bottom-top),0,1)
    stops=np.linspace(0,1,len(colors)); c=np.stack([np.interp(t,stops,[rgb(h)[k] for h in colors]) for k in range(3)],axis=-1)
    if bevel:
        ma=np.array(m).astype(float)/255
        inner=np.array(m.filter(ImageFilter.MinFilter(9))).astype(float)/255
        blur=np.array(m.filter(ImageFilter.GaussianBlur(5))).astype(float)/255
        edge=np.clip(ma-inner,0,1)
        c=c*(1-.23*edge[...,None])
        highlight=np.clip(ma-np.roll(ma,4,axis=0),0,1)
        c=np.clip(c+highlight[...,None]*48,0,255)
    im=Image.fromarray(np.dstack((np.rint(c).astype('uint8'),np.minimum(np.array(m),ca))),'RGBA')
    return Image.alpha_composite(layer,im)
def blank():return Image.new('RGBA',(N,N))
bg=paint(blank(),circle,['092B30','10454A','21656A'],oblique=True)
rear=blank()
# Lamp, left: warm opaque enamel shade, brass stem and inset light aperture.
rear=paint(rear,stroke([(312,336),(312,504),(275,544)],22),['69928D','CEE2D5'],336,545,bevel=True)
rear=paint(rear,rr((236,536,366,565),14),['245A5D','78A39B'],536,565,bevel=True)
shade=mask(lambda d:d.rounded_rectangle(box((219,248,405,358)),radius=28*S,fill=255))
rear=paint(rear,shade,['B47130','FFD184'],248,358,bevel=True)
rear=paint(rear,rr((237,330,386,352),10),['7B431F','FFF0B7'],330,352)
rear=paint(rear,rr((277,228,346,255),12),['DDA155','FFE1A2'],228,255,bevel=True)
# Clock, right: complete face under the front wrench; two rounded bells and feet.
rear=paint(rear,rr((646,256,696,297),17),['A9692E','F4C271'],256,297,bevel=True)
rear=paint(rear,rr((745,256,795,297),17),['A9692E','F4C271'],256,297,bevel=True)
rear=paint(rear,stroke([(671,456),(657,476)],17),['C89657','FBE0A1'],456,476)
rear=paint(rear,stroke([(765,456),(780,476)],17),['C89657','FBE0A1'],456,476)
rear=paint(rear,el((623,280,817,474)),['A96A2D','F5C777'],280,474,bevel=True)
rear=paint(rear,el((640,297,800,457)),['F5DFBA','FFF5DD'],297,457)
for angle in [0,90,180,270]:
    a=math.radians(angle); cx=720+62*math.sin(a);cy=377-62*math.cos(a)
    rear=paint(rear,el((cx-4,cy-4,cx+4,cy+4)),['345A56','345A56'])
rear=paint(rear,stroke([(720,334),(720,377),(752,397)],10),['244B49','244B49'])
rear=paint(rear,el((711,368,729,386)),['C38337','C38337'])
# Radio across the lower plane: rounded walnut-colored enamel body, inset grille,
# luminous tuning window and warm brass knob. All rear forms are complete.
rear=paint(rear,stroke([(328,516),(328,487),(487,487),(487,516)],15),['4D8D89','9ECAC0'],487,516,bevel=True)
rear=paint(rear,rr((240,510,788,754),40),['1A7775','4EB6A0'],510,754,bevel=True)
rear=paint(rear,rr((259,530,769,733),27),['145350','31887A'],530,733,bevel=True)
rear=paint(rear,rr((285,552,473,708),25),['0A353A','0F494B'],552,708,bevel=True)
for yy in [576,600,624,648,672]:
    rear=paint(rear,rr((305,yy,451,yy+9),4),['71A99E','97C7B5'],552,708)
rear=paint(rear,rr((569,550,738,589),12),['08363A','08363A'])
rear=paint(rear,rr((581,559,726,579),6),['B7853E','F6D591'],559,579)
rear=paint(rear,rr((642,557,649,581),3),['FFF2C1','FFF2C1'])
rear=paint(rear,el((630,615,730,715)),['AE7132','F7D799'],615,715,bevel=True)
rear=paint(rear,el((644,629,716,701)),['E0A459','FFE9B0'],629,701,bevel=True)
rear=paint(rear,stroke([(680,639),(680,662)],7),['79582F','79582F'])
# Wrench, independent front plane: broad U opening and circular handle cutout.
front=blank()
wm=Image.new('L',(N*S,N*S));d=ImageDraw.Draw(wm)
d.rounded_rectangle(box((470,342,581,817)),radius=50*S,fill=255)
d.ellipse(box((417,210,634,428)),fill=255)
d.rectangle(box((410,180,640,239)),fill=0)
d.ellipse(box((448,225,474,251)),fill=255)
d.ellipse(box((577,225,603,251)),fill=255)
d.rounded_rectangle(box((474,180,577,334)),radius=27*S,fill=0)
d.ellipse(box((499,749,552,802)),fill=0)
wm=wm.resize((N,N),Image.Resampling.LANCZOS)
front=paint(front,wm,['A56124','D3943E','F8C36B','FFE0A0'],210,817,bevel=True)
front=paint(front,rr((493,389,506,711),6),['FFD88A','FFE5B1'],389,711)
front=paint(front,rr((514,416,555,670),20),['C5832E','E5AB4F'],416,670,bevel=True)
layers=[bg,rear,front]
names=['icon_bg.png','icon_fg2.png','icon_fg3.png']
for name,im in zip(names,layers):im.save(ROOT/'artwork'/name,icc_profile=ICC,optimize=True)
preview=Image.alpha_composite(Image.alpha_composite(bg,rear),front)
preview.save(ROOT/'artwork/icon_preview.png',icc_profile=ICC,optimize=True)
for name, color in [('light','F0F0E8'),('dark','121D23')]:
    base=Image.new('RGBA',(N,N),tuple(rgb(color).astype(int))+(255,))
    Image.alpha_composite(base,preview).save(ROOT/f'review/composite-on-{name}.png',icc_profile=ICC)
grid=preview.copy();g=ImageDraw.Draw(grid)
for r in [214.44,303.27,348.33]:g.ellipse((512-r,512-r,512+r,512+r),outline=(255,90,90,200),width=2)
g.rectangle((208,208,816,816),outline=(255,200,140,170),width=2)
g.line((512,0,512,1024),fill=(255,255,255,100));g.line((0,512,1024,512),fill=(255,255,255,100))
grid.save(ROOT/'review/grid-overlay.png',icc_profile=ICC)
print('Rendered three original 1024x1024 Display P3 PNG layers and composite.')
