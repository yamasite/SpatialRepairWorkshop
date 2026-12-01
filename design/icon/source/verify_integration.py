from pathlib import Path
from PIL import Image, ImageCms
import hashlib, io, json, xml.etree.ElementTree as ET

root=Path(__file__).resolve().parents[3]
base=root/'design/icon';res=root/'app/src/main/res';results={}
for i,name in enumerate(['icon_bg.png','icon_fg2.png','icon_fg3.png']):
    s=base/'artwork'/name;l=res/f'drawable/icon_3d_layer_{i}.png';f=res/f'drawable/icon_3d_sdf_{i}.png'
    source=Image.open(s);layer=Image.open(l)
    assert source.convert('RGBA').tobytes()==layer.convert('RGBA').tobytes()
    assert source.info['icc_profile']==layer.info['icc_profile']
    results[str(l.relative_to(root))]={'source':str(s),'decodedPixelsIdentical':True,'profileIdentical':True,'size':list(layer.size),'sdfSize':list(Image.open(f).size)}
x=ET.parse(res/'values/drawables_3d.xml').getroot()
arrays={a.attrib['name']:[n.text for n in a] for a in x}
assert arrays['icon_3d_list']==[f'@drawable/icon_3d_layer_{i}' for i in [2,1,0]]
assert arrays['icon_sdf_list']==[f'@drawable/icon_3d_sdf_{i}' for i in [2,1,0]]
ns='{http://schemas.android.com/apk/res/android}';m=root/'app/src/main/AndroidManifest.xml';app=ET.parse(m).getroot().find('application')
assert app.attrib[ns+'icon']==app.attrib[ns+'roundIcon']=='@mipmap/ic_spatial_launcher'
meta={n.attrib[ns+'name']:n.attrib.get(ns+'resource') for n in app.findall('meta-data')}
assert meta['icon.3d.list']=='@array/icon_3d_list' and meta['icon.sdf.list']=='@array/icon_sdf_list'
previous=json.loads((base/'reports/unrelated-resource-hashes-before.json').read_text())
changes=[p for p,h in previous.items() if not Path(p).exists() or hashlib.sha256(Path(p).read_bytes()).hexdigest()!=h]
report={'status':'PASS','layers':results,'arrays':arrays,'manifestReferences':meta,'manifestBytesUnchanged':m.read_bytes()==(base/'reports/manifest-before.xml').read_bytes(),'preexistingUnrelatedResourceChanges':changes,'build':'not run; parent owns concurrent compilation','device':'not run; outside assignment'}
(base/'reports/integration-verification.json').write_text(json.dumps(report,indent=2))
art=Image.open(base/'artwork/icon_preview.png');p3=ImageCms.ImageCmsProfile(io.BytesIO(art.info['icc_profile']));srgb=ImageCms.createProfile('sRGB')
back=Image.new('RGBA',art.size,(9,43,48,255));flat=Image.alpha_composite(back,art).convert('RGB')
flat=ImageCms.profileToProfile(flat,p3,srgb,outputMode='RGB')
(root/'assets').mkdir(exist_ok=True);flat.save(root/'assets/icon.png',icc_profile=ImageCms.ImageCmsProfile(srgb).tobytes(),optimize=True)
print(json.dumps(report,indent=2))
print('Optional flat derivative: assets/icon.png; composite on P3 #092B30, converted to sRGB.')
