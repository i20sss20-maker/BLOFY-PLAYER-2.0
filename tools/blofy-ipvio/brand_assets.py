"""Rebrand the exact pinned IPVIO source without changing its image composables."""
from pathlib import Path
import copy
import sys
import xml.etree.ElementTree as ET

root=Path(sys.argv[1])
logo=Path(sys.argv[2])
src=root/"app/src/main/java/com/ipvio/stream"
res=root/"app/src/main/res/drawable"
ns="http://schemas.android.com/apk/res/android"
ET.register_namespace("android",ns)
def a(**attrs):
    return {"{"+ns+"}"+k:str(v) for k,v in attrs.items()}
def vector(w,h,vw,vh):
    return ET.Element("vector",a(width=f"{w}dp",height=f"{h}dp",viewportWidth=vw,viewportHeight=vh))
def path(parent,d,color="#FFFFFF"):
    ET.SubElement(parent,"path",a(fillColor=color,pathData=d))
def group(parent,x,y,s=1):
    return ET.SubElement(parent,"group",a(translateX=x,translateY=y,scaleX=s,scaleY=s))
def write(name,element):
    ET.ElementTree(element).write(res/(name+".xml"),encoding="utf-8",xml_declaration=True)

mark=ET.fromstring(logo.read_text().replace("#0A2633","#08070D").replace("#123D49","#1E192B").replace("#43E9D6","#9333EA").replace("#66CFFF","#B985FF").replace("#FFC56D","#FFFFFF"))
write("blofy_brand_mark",mark)
def add_mark(parent,x,y,s):
    g=group(parent,x,y,s)
    for child in mark: g.append(copy.deepcopy(child))

# Compact custom uppercase vector wordmark; no font dependency or raster scaling.
glyphs={
"B":"M0,0 H20 Q30,0 30,12 Q30,21 23,24 Q32,27 32,38 Q32,50 20,50 H0 Z M9,8 V20 H18 Q22,20 22,14 Q22,8 18,8 Z M9,29 V42 H19 Q24,42 24,35 Q24,29 19,29 Z",
"L":"M0,0 H9 V42 H29 V50 H0 Z",
"O":"M15,0 Q0,0 0,15 V35 Q0,50 15,50 H17 Q32,50 32,35 V15 Q32,0 17,0 Z M15,8 H17 Q23,8 23,16 V34 Q23,42 17,42 H15 Q9,42 9,34 V16 Q9,8 15,8 Z",
"F":"M0,0 H30 V8 H9 V21 H27 V29 H9 V50 H0 Z",
"Y":"M0,0 H10 L16,18 L22,0 H32 L20,28 V50 H11 V28 Z",
}
def word(parent,x,y,s):
    g=group(parent,x,y,s)
    for i,ch in enumerate("BLOFY"):
        p=ET.SubElement(group(g,i*38,0),"path",a(fillColor="#FFFFFF",fillType="evenOdd",pathData=glyphs[ch]))
wordmark=vector(185,50,185,50)
word(wordmark,0,0,1)
write("blofy_brand_wordmark",wordmark)
lockup=vector(288,120,288,120)
add_mark(lockup,0,0,.9375)
word(lockup,130,38,.84)
write("blofy_brand_lockup",lockup)
banner=vector(320,180,320,180)
path(banner,"M0,0 H320 V180 H0 Z","#08070D")
add_mark(banner,22,42,.75)
word(banner,128,69,.91)
path(banner,"M130,128 H293 V131 H130 Z","#9333EA")
write("blofy_tv_banner",banner)
# Restore the original composable geometry and all its animation call sites.
p=src/"Brand.kt"
text=p.read_text()
for old,new in [("ic_brand_mark","blofy_brand_mark"),("ic_brand_lockup","blofy_brand_lockup"),("ic_brand_wordmark","blofy_brand_wordmark")]:
    assert old in text
    text=text.replace(old,new)
p.write_text(text)
p=root/"app/src/main/AndroidManifest.xml"
s=p.read_text()
for old,new in [('@mipmap/ic_launcher"','@drawable/blofy_brand_mark"'),('@mipmap/ic_launcher_round"','@drawable/blofy_brand_mark"'),('@drawable/banner"','@drawable/blofy_tv_banner"')]:
    assert s.count(old)==1,old
    s=s.replace(old,new)
p.write_text(s)
p=src/"AddPlaylistScreen.kt"
s=p.read_text()
assert s.count('Text("IPVIO",')==2
p.write_text(s.replace('Text("IPVIO",','Text("BLOFY",'))
print("BRAND_ASSETS=PASS: square mark, vector wordmark, lockup, 320x180 TV banner; original composable geometry retained")
