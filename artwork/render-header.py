"""Offline deterministic rasterization of MIT upstream vector/sky art.
Run from repository root with Python Pillow and Node.js.
No network calls: JavaScript is used at build time only, not inside the app.
"""
from base64 import b64decode
import json
from pathlib import Path
import subprocess
import re
import xml.etree.ElementTree as ET
from PIL import Image

root = Path(__file__).resolve().parent
source = root / 'source'
out = root.parent / 'app/src/main/res/drawable-nodpi'
icons = {'miniere': (24, 22), 'hat': (25, 14), **{f'header-{n}': (16,16) for n in ('search','mail','plus','sun','moon','system')}, 'header-chevron': (10,6), **{f'feed-{n}': (16,16) for n in ('up','down','bubble','save','saved','more','pin','external','share')}}
icons.update({f'reaction-{n}': (16,16) for n in ('love','fun','insightful','thanks','wtf','sad','react','react-plus')})
icons.update({'community-folder': (24,20), 'community-following': (22,20)})
def raster_icon(name, width, height):
    # Source paths consist entirely of integer orthogonal pixel contours.
    # Evaluate SVG's nonzero winding fill at each pixel center, no antialiasing.
    image = Image.new('RGBA',(width,height))
    for element in ET.parse(source/f'{name}.svg').getroot():
        if not element.tag.endswith('path'): raise ValueError(element.tag)
        tokens=iter(re.findall(r'[A-Za-z]|-?\d+',element.attrib['d']))
        contours=[]; x=y=0; points=[]
        for cmd in tokens:
            if cmd=='M':
                x,y=int(next(tokens)),int(next(tokens)); points=[(x,y)]
            elif cmd in ('h','H','v','V'):
                value=int(next(tokens))
                if cmd=='h': x+=value
                elif cmd=='H': x=value
                elif cmd=='v': y+=value
                else: y=value
                points.append((x,y))
            elif cmd in ('z','Z'):
                contours.append(points+[points[0]]); x,y=points[0]
            else: raise ValueError(cmd)
        color=element.attrib['fill']
        for py in range(height):
            for px in range(width):
                winding=0
                for polygon in contours:
                    for (x1,y1),(x2,y2) in zip(polygon,polygon[1:]):
                        if x1==x2 and x1>px+.5:
                            winding+=int(y1<=py+.5<y2)-int(y2<=py+.5<y1)
                if winding: image.putpixel((px,py),tuple(bytes.fromhex(''.join(c*2 for c in color[1:]) if len(color)==4 else color[1:]))+(255,))
    image.save(out/('mz_'+name.replace('-','_')+'.png'))
for name, (width,height) in icons.items(): raster_icon(name,width,height)
# The upstream draw function writes only an RGBA ImageData buffer. Supply its
# expected mobile geometry and a minimal canvas adapter (no DOM/account data).
sky = (source/'sky.js').read_text()
sky = sky[:sky.index('  // The canvas follows the wordmark')] + '''
const canvas={width:520,height:52,parentElement:{getBoundingClientRect:()=>({width:412,height:74,top:0,left:0}),querySelector:()=>({getBoundingClientRect:()=>({top:44,right:230})}),classList:{toggle(){}}}};
let frame;
const ctx={canvas,createImageData:(width,height)=>({width,height,data:new Uint8ClampedArray(width*height*4)}),putImageData:data=>{frame=data}};
const output={};
for(const [season,date] of [['ordinary','2026-03-26'],['winter','2026-12-26']]) {
 for(const [phase,hour] of [['dawn','06:30'],['day','11:30'],['dusk','15:30'],['night','22:00']]) {
  const now=new Date(date+'T'+hour+':00Z'); const holiday=christmasTime(now); if(holiday)holiday.second=30;
  draw(ctx,now,holiday,null);
  output[season+'_'+phase]={width:frame.width,height:frame.height,rgba:Buffer.from(frame.data).toString('base64')};
 }
}
console.log(JSON.stringify(output));
}'''
frames=json.loads(subprocess.check_output(['node','-'],input=((source/'landscape.js').read_text()+'\n'+sky).encode()))
for name, frame in frames.items():
    Image.frombytes('RGBA',(frame['width'],frame['height']),b64decode(frame['rgba'])).save(out/f'mz_header_{name}.png')
