"""Builds docs/images/demo.gif from the window layers rendered by UiSnapshotTest.demoLayers.

    ./gradlew :overlaykit:testDebugUnitTest --tests '*UiSnapshotTest.demoLayers'
    python3 scripts/make_demo_gif.py overlaykit/build/demo docs/images/demo.gif

Needs Pillow. The windows are real renders; the movement between states is drawn here.
"""
import sys
from PIL import Image, ImageDraw, ImageFilter
D=sys.argv[1]; OUT=sys.argv[2]
L={n:Image.open(f'{D}/{n}.png').convert('RGBA') for n in ['a_main','b_dropdown','c_number','e_color','f_mini','g_bubble']}
W,H=1080,1800; S=0.36
def host():
    im=Image.new('RGBA',(W,H),(233,231,226,255)); d=ImageDraw.Draw(im)
    y=150
    while y<H: d.rounded_rectangle((60,y,W-60,y+190),26,fill=(213,210,203,255)); y+=240
    return im
BG=host()
def shadow(img):
    a=img.split()[3]; s=Image.new('RGBA',img.size,(0,0,0,0)); s.putalpha(a.point(lambda v:int(v*0.22)))
    pad=40; big=Image.new('RGBA',(img.width+pad*2,img.height+pad*2),(0,0,0,0)); big.alpha_composite(s,(pad,pad+10))
    return big.filter(ImageFilter.GaussianBlur(16)),pad
def comp(layers,tap=None):
    im=BG.copy()
    for img,(x,y),alpha in layers:
        if alpha<=0: continue
        sh,pad=shadow(img); im2=Image.new('RGBA',im.size,(0,0,0,0))
        im2.alpha_composite(sh,(int(x-pad),int(y-pad))); im2.alpha_composite(img,(int(x),int(y)))
        if alpha<1: im2.putalpha(im2.split()[3].point(lambda v:int(v*alpha)))
        im=Image.alpha_composite(im,im2)
    if tap:
        d=ImageDraw.Draw(im); x,y,r=tap
        d.ellipse((x-r,y-r,x+r,y+r),outline=(70,70,70,255),width=6)
        d.ellipse((x-r+12,y-r+12,x+r-12,y+r-12),fill=(70,70,70,255))
    return im.convert('RGB').resize((int(W*S),int(H*S)),Image.LANCZOS)
frames=[];durs=[]
def add(img,ms): frames.append(img); durs.append(ms)
def ease(t): return t*t*(3-2*t)
M=L['a_main']; mx,my=146,170
# 1 main appears
for i in range(6): add(comp([(M,(mx,my),(i+1)/6)]),40)
add(comp([(M,(mx,my),1)]),900)
# 2 drag main by header
for i in range(12):
    t=ease((i+1)/12); add(comp([(M,(mx-110*t,my+120*t),1)],tap=(mx+394-110*t,my+30+120*t,30)),45)
mx,my=mx-110,my+120
add(comp([(M,(mx,my),1)]),500)
# 3 tap Quality -> dropdown
add(comp([(M,(mx,my),1)],tap=(mx+640,my+784,34)),300)

add(comp([(L['b_dropdown'],(mx,my),1)]),1300)
add(comp([(M,(mx,my),1)]),500)
# 4 tap Amount value -> number editor
add(comp([(M,(mx,my),1)],tap=(mx+667,my+562,34)),300)
N=L['c_number']

add(comp([(N,(mx,my),1)]),1300)
add(comp([(N,(mx,my),1)],tap=(mx+678,my+85,34)),300)

add(comp([(M,(mx,my),1)]),500)
# 6 minimize -> mini
add(comp([(M,(mx,my),1)],tap=(mx+600,my+82,34)),300)
Mi=L['f_mini']; nx,ny=W-Mi.width-40,260
for i in range(6):
    t=ease((i+1)/6); add(comp([(M,(mx,my),1-t),(Mi,(nx,ny),t)]),45)
add(comp([(Mi,(nx,ny),1)]),1400)
# 7 collapse -> bubble
add(comp([(Mi,(nx,ny),1)],tap=(nx+480,ny+61,34)),300)
B=L['g_bubble']; bx,by=W-B.width-16,700
for i in range(6):
    t=ease((i+1)/6); add(comp([(Mi,(nx,ny),1-t),(B,(bx,by),t)]),45)
add(comp([(B,(bx,by),1)]),900)
# 8 drag bubble down and snap left
for i in range(12):
    t=ease((i+1)/12); x=bx+(16-bx)*t; y=by+500*t
    add(comp([(B,(x,y),1)],tap=(x+63,y+63,30)),45)
bx,by=16,by+500
add(comp([(B,(bx,by),1)]),700)
# 9 tap bubble -> mini again
add(comp([(B,(bx,by),1)],tap=(bx+63,by+63,30)),300)
for i in range(6):
    t=ease((i+1)/6); add(comp([(B,(bx,by),1-t),(Mi,(nx,ny),t)]),45)
add(comp([(Mi,(nx,ny),1)]),1500)
samp=frames[::6]
mos=Image.new('RGB',(frames[0].width*len(samp),frames[0].height))
for k,f in enumerate(samp): mos.paste(f,(k*frames[0].width,0))
pal=mos.quantize(colors=160,method=Image.MEDIANCUT)
q=[f.quantize(palette=pal,dither=Image.Dither.NONE) for f in frames]
q[0].save(OUT,save_all=True,append_images=q[1:],duration=durs,loop=0,optimize=False,disposal=1)
print(len(frames),sum(durs))
