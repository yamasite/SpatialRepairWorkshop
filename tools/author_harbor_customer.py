"""Fit the approved Dreamina GLB for the MR workbench. Requires NumPy and Pillow only.

Run with no arguments to rebuild from the compact, already remeshed input checked in beside
the bag. To refresh the input, first use gltfpack 1.3 -si .024 -se .025 -sp -noq -kn and
pass the resulting GLB as the single argument. APK builds do not invoke this tool.
"""
from pathlib import Path
import copy
import io
import json
import math
import struct
import sys
import numpy as np
from PIL import Image

root = Path(__file__).resolve().parents[1]
source = root/"editor/Sources/Characters/LanToon"
asset = root/"app/src/main/assets/lan-customer.glb"


def read_glb(path):
    raw = path.read_bytes()
    n = struct.unpack_from("<I", raw, 12)[0]
    return json.loads(raw[20:20+n]), raw[28+n:]


def save_glb(path, document, binary):
    document["buffers"] = [{"byteLength": len(binary)}]
    meta = json.dumps(document, separators=(",", ":")).encode()
    meta += b" " * (-len(meta) % 4)
    binary += bytes(-len(binary) % 4)
    path.write_bytes(struct.pack("<4sII",b"glTF",2,28+len(meta)+len(binary))
                     +struct.pack("<I4s",len(meta),b"JSON")+meta
                     +struct.pack("<I4s",len(binary),b"BIN\0")+binary)


def view(data, binary, index):
    v = data["bufferViews"][index]
    start = v.get("byteOffset",0)
    return binary[start:start+v["byteLength"]]


def compact(path):
    doc, binary = read_glb(path)
    jpg = io.BytesIO()
    im = Image.open(io.BytesIO(view(doc,binary,doc["images"][0]["bufferView"]))).convert("RGB")
    im.thumbnail((4096,4096),Image.Resampling.LANCZOS)
    im.save(jpg,"JPEG",quality=94,subsampling=0,optimize=True)
    result=bytearray()
    for index, v in enumerate(doc["bufferViews"]):
        payload = view(doc,binary,index)
        if index==doc["images"][0]["bufferView"]: payload=jpg.getvalue()
        elif index==doc["images"][1]["bufferView"]: payload=b""
        v["byteOffset"]=len(result)
        v["byteLength"]=len(payload)
        result+=payload+bytes(-len(payload)%4)
    # Buffer views 0 and 1 contained the two source textures, and accessor views followed them.
    empty = doc["images"][1]["bufferView"]
    assert doc["images"][0]["bufferView"] == 0 and empty==1
    doc["bufferViews"].pop(empty)
    for a in doc["accessors"]: a["bufferView"]-=1
    doc["images"]=[{"bufferView":0,"mimeType":"image/jpeg","name":"Lan painted cloth and skin"}]
    doc["textures"]=[{"source":0}]
    doc["materials"]=[{"name":"Glazed harbor ink","doubleSided":True,
        "pbrMetallicRoughness":{"baseColorTexture":{"index":0},"baseColorFactor":[.78,.78,.78,1],
        "metallicFactor":0,"roughnessFactor":.93},"emissiveTexture":{"index":0},
        "emissiveFactor":[.20,.20,.20]}]
    save_glb(source/"lan-authored.glb",doc,result)


def unpack(doc,binary,accessor):
    a=doc["accessors"][accessor]
    width={"SCALAR":1,"VEC2":2,"VEC3":3,"VEC4":4}[a["type"]]
    dtype={5121:"u1",5123:"<u2",5125:"<u4",5126:"<f4"}[a["componentType"]]
    v=doc["bufferViews"][a["bufferView"]]
    packed=np.dtype(dtype).itemsize*width
    return np.ndarray((a["count"],width),dtype,binary,
                      offset=v.get("byteOffset",0)+a.get("byteOffset",0),
                      strides=(v.get("byteStride",packed),np.dtype(dtype).itemsize)).copy()


class Builder:
    def __init__(self, materials):
        self.doc={"asset":{"version":"2.0","generator":"SpatialRepairWorkshop | Harbor customer authoring"},
                  "scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"name":"HarborCustomer","children":[]}],
                  "materials":materials,"meshes":[],"accessors":[],"bufferViews":[]}
        self.blob=bytearray()

    def buffer(self,data):
        i=len(self.doc["bufferViews"])
        self.doc["bufferViews"].append({"buffer":0,"byteOffset":len(self.blob),"byteLength":len(data)})
        self.blob+=data+bytes(-len(data)%4)
        return i

    def accessor(self,data,kind="VEC3",component=5126):
        dt={5126:"<f4",5123:"<u2",5125:"<u4"}[component]
        data=np.ascontiguousarray(data,dtype=dt)
        obj={"bufferView":self.buffer(data.tobytes()),"componentType":component,"type":kind,"count":len(data)}
        if kind=="VEC3":
            obj.update(min=data.min(axis=0).tolist(),max=data.max(axis=0).tolist())
        self.doc["accessors"].append(obj)
        return len(self.doc["accessors"])-1

    def add(self,name,primitives,names=(),position=None):
        m={"name":name,"primitives":primitives}
        if names: m.update(weights=[0.0]*len(names),extras={"targetNames":list(names)})
        idx=len(self.doc["meshes"])
        self.doc["meshes"].append(m)
        node={"name":name,"mesh":idx}
        if position is not None: node["translation"]=list(position)
        self.doc["nodes"][0]["children"].append(len(self.doc["nodes"]))
        self.doc["nodes"].append(node)


def smooth(a,b,x):
    t=np.clip((x-a)/(b-a),0,1)
    return t*t*(3-2*t)


def pitch(a):
    c,s=math.cos(a),math.sin(a)
    return np.array(((1,0,0),(0,c,-s),(0,s,c)))


def yaw(a):
    c,s=math.cos(a),math.sin(a)
    return np.array(((c,0,s),(0,1,0),(-s,0,c)))


def roll(a):
    c,s=math.cos(a),math.sin(a)
    return np.array(((c,-s,0),(s,c,0),(0,0,1)))


def around(p,pivot,r): return (p-pivot) @ r.T+pivot


def arm_pose(p,side,upper,bend):
    shoulder=np.array([side*.143,1.358,-.022]);elbow=np.array([side*.256,1.145,-.04])
    wrist=np.array([side*.387,.933,.014])
    x,y,z=p.T
    inner=np.interp(y,[0,.7,.92,1,1.18,1.35,1.43,1.70],[.32,.29,.26,.23,.175,.10,.13,.23])
    arm=(smooth(inner-.012,inner+.026,side*x)*(1-smooth(1.36,1.46,y))*smooth(.64,.78,y))[:,None]
    fore=smooth(-.045,.045,(p-elbow)@(wrist-elbow)/np.linalg.norm(wrist-elbow))[:,None]
    local=p+(around(p,elbow,bend)-p)*fore
    return p+(around(local,shoulder,upper)-p)*arm


def body_pose(p,left):
    # Her left hand no longer extends to a neighboring stall. Her elbows sit near her sides.
    right=arm_pose(p,1,roll(-.31),pitch(-.39)@roll(-.31))
    upper=roll(.30)
    bend={"Rest":pitch(-.59)@roll(.25),"Contact":pitch(-1.13)@roll(.65),
          "Carry":pitch(-1.55)@roll(.65)}[left]
    return arm_pose(right,-1,upper,bend)


def refine_eye_area(p,n,uv,faces):
    # Small clusters around the inked lids and vermilion need enough vertices to close
    # progressively. Linear subdivision preserves every source UV sample and silhouette.
    for step in range(2):
        center=p[faces].mean(axis=1); x,y,z=center.T
        detail=(abs(x)<.097)&(y>1.457)&(y<1.568)&(z>.038)
        tri=faces[detail]
        edges=np.vstack((tri[:,[0,1]],tri[:,[1,2]],tri[:,[2,0]]))
        es, inverse=np.unique(np.sort(edges,axis=1),axis=0,return_inverse=True)
        a,b,c=(inverse.reshape(3,-1)+len(p))
        first,second,third=tri.T
        faces=np.vstack((faces[~detail],np.column_stack((first,a,c)),np.column_stack((a,second,b)),
                         np.column_stack((c,b,third)),np.column_stack((a,b,c))))
        p=np.vstack((p,p[es].mean(axis=1))); n=np.vstack((n,n[es].mean(axis=1)))
        uv=np.vstack((uv,uv[es].mean(axis=1)))
    n/=np.maximum(np.linalg.norm(n,axis=1)[:,None],1e-6)
    return p,n,uv,faces


def lip_height(x):
    # Trace the slightly upturned painted lip line in the orthographic front portrait.
    return 1.479 + .0022 * np.minimum(abs((x + .002) / .021), 1) ** 1.7


def open_lip_topology(points, normals, uv, faces):
    # Split triangles where the painted lip line crosses the surface. The newly exposed
    # strip is zero-area at rest and unfolds into a shaded mouth interior during speech.
    d=points[:,1]-lip_height(points[:,0])
    triangles=points[faces]
    cut=(d[faces].min(axis=1)<0)&(d[faces].max(axis=1)>0)
    cut&=(abs(triangles[:,:,0].mean(axis=1)+.002)<.028)&(triangles[:,:,2].min(axis=1)>.075)
    positions=list(points); vectors=list(normals); coords=list(uv)
    colors=[(1,1,1)]*len(points); sides=list(np.sign(d))
    result=list(faces[~cut]); cache={}
    cheek=uv[np.argmin(np.sum((points-[.034,1.497,.086])**2,axis=1))]
    def edge(i,j):
        lo,hi=sorted((i,j)); key=(lo,hi)
        if key in cache: return cache[key]
        t=d[lo]/(d[lo]-d[hi]); w=1-t
        pt=points[lo]*w+points[hi]*t; n=normals[lo]*w+normals[hi]*t
        tex=uv[lo]*w+uv[hi]*t
        first=len(positions)
        # Duplicate the seam for the two skin surfaces and two colored cavity edges.
        # The central warm row softens the shadow under the top lip.
        tooth=1-smooth(.010,.017,abs(pt[0]+.002))
        enamel=np.array([.22,.10,.10])+tooth*np.array([.57,.65,.61])
        for index,(side,color) in enumerate([(1,(1,1,1)),(-1,(1,1,1)),
                (1,enamel*.72),(.54,enamel),(.48,(.105,.024,.034)),
                (-.52,(.12,.027,.038)),(-1,(.37,.105,.128))]):
            positions.append(pt);vectors.append(n);coords.append(tex if index<2 else cheek)
            sides.append(side);colors.append(color)
        cache[key]=first
        return first
    for tri in faces[cut]:
        lips=[]
        for up in [True,False]:
            poly=[]
            for i,j in zip(tri,np.roll(tri,-1)):
                if (d[i]>0)==up: poly.append(i)
                if (d[i]>0)!=(d[j]>0):
                    base=edge(i,j);poly.append(base+(0 if up else 1))
                    if up: lips.append(base)
            result.extend([[poly[0],poly[i],poly[i+1]] for i in range(1,len(poly)-1)])
        a,b=lips
        for u,l in [(2,3),(3,4),(4,5),(5,6)]:
            result.extend([(a+u,b+u,b+l),(a+u,b+l,a+l)])
    return tuple(np.asarray(a) for a in (positions,vectors,coords,result,sides,colors))


def expressions(p, mouth_side):
    x,y,z=p.T
    front=smooth(.035,.07,z)
    zeros=lambda:np.zeros_like(p)
    blink=zeros()
    for ex,cy in [(-.0408,1.534),(.0365,1.5355)]:
        edge=np.abs(x-ex)
        w=(1-smooth(.015,.032,edge))*(1-smooth(.012,.024,abs(y-cy)))*front
        blink[:,1]-=(y-(cy-.0055))*w*.97
        blink[:,2]+=.0007*w
    lip_x=-.002; lip_y=1.479
    lw=(1-smooth(.014,.036,abs(x-lip_x)))*(1-smooth(.012,.034,abs(y-lip_y)))*front
    span=(1-smooth(.009,.021,abs(x-lip_x)))*(1-smooth(.003,.033,abs(y-lip_height(x))))*front
    talk=zeros();talk[:,1]=(-.0033+.006*mouth_side)*span
    talk[:,2]=.0007*span
    smile=zeros();sw=(1-smooth(.006,.019,abs(abs(x-lip_x)-.019)))*(1-smooth(.004,.017,abs(y-lip_y)))*front
    smile[:,0]=np.sign(x-lip_x)*.0038*sw; smile[:,1]=.0037*sw
    rounded=zeros();rounded[:,0]=-(x-lip_x)*.14*lw;rounded[:,2]=.0018*lw
    pivot=np.array([0,1.412,-.006])
    head=smooth(1.423,1.465,y)[:,None]
    inspect=(around(p,pivot,yaw(-.26)@pitch(.22))-p)*head
    nod=(around(p,pivot,pitch(.15))-p)*head
    return dict(Blink=blink,Speak=talk,Smile=smile,Round=rounded,Inspect=inspect,Nod=nod)


def build():
    model,binary=read_glb(source/"lan-authored.glb")
    primitives=model["meshes"][0]["primitives"]; assert len(primitives)==1
    prim=primitives[0];at=prim["attributes"]
    p=unpack(model,binary,at["POSITION"]).astype(float)
    p[:,1]-=p[:,1].min();p*=1.70/p[:,1].max()
    n=unpack(model,binary,at["NORMAL"]).astype(float)
    uv=unpack(model,binary,at["TEXCOORD_0"])
    faces=unpack(model,binary,prim["indices"]).reshape(-1,3)
    p,n,uv,faces=refine_eye_area(p,n,uv,faces)
    bag,bagbin=read_glb(source/"claim-bag.glb")
    out=Builder(model["materials"]+bag["materials"])
    out.doc["textures"]=model["textures"]
    out.doc["images"]=[{"mimeType":"image/jpeg","bufferView":out.buffer(view(model,binary,0))}]
    # Separate face and body at the collar. Both are stationary in the seam band;
    # this bounds morph memory without moving the neutral silhouette.
    head_faces=(p[faces,1].min(axis=1)>1.417)
    for name,part in [("LanFace",faces[head_faces]),("LanBody",faces[~head_faces])]:
        ids,indices=np.unique(part,return_inverse=True)
        points=p[ids]
        normals=n[ids]
        if name=="LanFace":
            points,normals,head_uv,indices,side,color=open_lip_topology(
                points,normals,uv[ids],indices.reshape(-1,3))
            shape=expressions(points,side);neutral=points
        else:
            neutral=body_pose(points,"Rest")
            shape={s:body_pose(points,s)-neutral for s in ("Contact","Carry")}
            wr=smooth(.79,1.13,points[:,1])*(1-smooth(1.32,1.415,points[:,1]))
            shape["Breath"]=np.column_stack((np.zeros(len(points)),.0016*wr,.0018*wr))
            # Rotate arm normals with the neutral pose; head and legs keep their authored normals.
            moved=body_pose(points+normals*.0001,"Rest")-neutral
            normals=moved/np.maximum(np.linalg.norm(moved,axis=1)[:,None],1e-10)
        pp={"attributes":{"POSITION":out.accessor(neutral),"NORMAL":out.accessor(normals),
                          "TEXCOORD_0":out.accessor(head_uv if name=="LanFace" else uv[ids],"VEC2")},"material":0,
            "indices":out.accessor(indices.ravel(),"SCALAR",5123 if len(neutral)<65536 else 5125),
            "targets":[{"POSITION":out.accessor(v)} for v in shape.values()]}
        if name=="LanFace": pp["attributes"]["COLOR_0"]=out.accessor(color)
        out.add(name,[pp],shape.keys())
    bagprims=[]
    for raw in bag["meshes"][0]["primitives"]:
        attrs=raw["attributes"]
        bagprims.append({"attributes":{k:out.accessor(unpack(bag,bagbin,v),bag["accessors"][v]["type"])
                                      for k,v in attrs.items() if k in {"NORMAL","POSITION","TEXCOORD_0"}},
                         "indices":out.accessor(unpack(bag,bagbin,raw["indices"]).ravel(),"SCALAR",5123),
                         "material":1+raw["material"]})
    out.add("ClaimBag",bagprims,position=[-.14,1.066,.24])
    save_glb(asset,out.doc,out.blob)
    for pose in ("Contact","Carry"):
        print("grip",pose,body_pose(np.array([[-.405,.906,.022]]),pose)[0].tolist())
    print("triangles",len(faces),"output",asset.stat().st_size)


if __name__=="__main__":
    if len(sys.argv)>1: compact(Path(sys.argv[1]))
    build()
