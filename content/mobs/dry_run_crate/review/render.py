import sys, os
sys.dont_write_bytecode=True
src=sys.argv[1]; out=sys.argv[2]
sys.path.insert(0, src)
import anim_idle, model
from render import fit, shot, save_gif, BG
from PIL import Image, ImageDraw, ImageFont
n,delay,size,yaw,pitch=50,40,(640,480),-35,24
view=dict(fit(model.build_parts(),size,pitch),shadow=0.85)
frames=[shot(model.build_parts(anim_idle.pose_at(i/n)),yaw,size,view) for i in range(n)]
save_gif(frames,os.path.join(out,"idle_v1.gif"),delay)
font=ImageFont.truetype("C:/Windows/Fonts/arial.ttf",18)
pick=list(range(0,n,3))+[n-1]
tw,th=320,240
rows=(len(pick)+3)//4
sheet=Image.new("RGB",(tw*4,th*rows),BG)
for j,i in enumerate(pick):
    im=frames[i].resize((tw,th)); d=ImageDraw.Draw(im)
    d.text((8,6),f"#{i}  {i*delay/1000:.2f} s",fill=(240,240,240),font=font)
    sheet.paste(im,((j%4)*tw,(j//4)*th))
sheet.save(os.path.join(out,"idle_v1_sheet.png"))
print(len(pick),"frames on sheet")
