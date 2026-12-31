"""Produce meter-scale MeshSpecs for the harbor service bench (Y up, front +Z)."""
import json
import math
import sys
from pathlib import Path

OUT = Path(sys.argv[1])
OUT.mkdir(parents=True, exist_ok=True)
TAU = math.tau
PALETTE = [
    ("Enamel", (0.027, 0.19, 0.15), .27, .48),
    ("Gunmetal", (.085, .12, .125), .32, .78),
    ("Brass", (.72, .43, .12), .29, .79),
    ("Machined", (.62, .67, .64), .28, .83),
    ("Rubber", (.028, .035, .032), .68, .025),
    ("Ivory", (.83, .77, .56), .55, .035),
    ("Vermilion", (.78, .099, .043), .35, .16),
    ("Copper", (.66, .26, .105), .32, .76),
    ("Braid", (.14, .37, .32), .58, .14),
]
ENAMEL, DARK, BRASS, METAL, RUBBER, IVORY, RED, COPPER, BRAID = range(9)
parts = {}


def mesh(mat, points, tris):
    pts, faces = parts.setdefault(mat, ([], []))
    offset = len(pts)
    pts.extend(points)
    faces.extend([offset + index for index in tri] for tri in tris)


def save(name):
    materials, meshes = [], []
    for idx, (mat, (pts, faces)) in enumerate(parts.items()):
        label, rgb, rough, metal = PALETTE[mat]
        materials.append(dict(name=label, baseColor=rgb, roughness=rough, metallic=metal))
        meshes.append(dict(path=label, points=pts, triangles=faces, materialIndices=[idx] * len(faces)))
    (OUT / (name + '.json')).write_text(json.dumps(dict(schemaVersion=1, name=name, materials=materials,
                                                        meshes=meshes), separators=(',', ':')))
    parts.clear()


def sub(a, b):
    return tuple(x - y for x, y in zip(a, b))


def unit(v):
    n = math.sqrt(sum(x*x for x in v))
    return tuple(x/n for x in v)


def cross(a, b):
    return a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]


def surface(mat, rings, cap=True):
    n = len(rings[0])
    triangles = []
    for j in range(len(rings)-1):
        for i in range(n):
            a, b = j*n+i, j*n+(i+1)%n
            triangles.extend(((a, b, b+n), (a, b+n, a+n)))
    pts = [p for ring in rings for p in ring]
    if cap:
        for off, invert in [(0, True), (len(pts)-n, False)]:
            for i in range(1, n-1):
                tri = (off, off+i, off+i+1)
                triangles.append(tri[::-1] if invert else tri)
    mesh(mat, pts, triangles)


def sweep(mat, centers, radii, n=14, axis_hint=None):
    """Transport the normal frame along a rod or smooth wire."""
    rings = []
    for j, c in enumerate(centers):
        t = unit(sub(centers[min(j+1,len(centers)-1)], centers[max(0,j-1)]))
        hint = axis_hint or ((0,0,1) if abs(t[2])<.9 else (0,1,0))
        u = unit(cross(hint,t))
        v = cross(t,u)
        rings.append([tuple(c[k]+radii[j]*(u[k]*math.cos(TAU*i/n)+v[k]*math.sin(TAU*i/n))
                            for k in range(3)) for i in range(n)])
    surface(mat,rings)


def rod(mat,a,b,r,n=18):
    sweep(mat,[a,b],[r,r],n)


def profile(mat, c, axis, values, n=40):
    sweep(mat,[tuple(c[k]+axis[k]*s for k in range(3)) for s,r in values],
          [r for s,r in values],n)


def panel(mat,x0,x1,y0,y1,z,thick,b):
    polygon=[(x0+b,y0),(x1-b,y0),(x1,y0+b),(x1,y1-b),(x1-b,y1),(x0+b,y1),(x0,y1-b),(x0,y0+b)]
    surface(mat, [[(x,y,d) for x,y in polygon] for d in [z-thick/2,z+thick/2]])


def dial(mark_center, r, n=21):
    x,y,z=mark_center
    for i in range(n):
        angle=math.radians(126-252*i/(n-1))
        short=r-(.009 if i%5==0 else .005)
        def pt(rad):
            return x-math.sin(angle)*rad,y+math.cos(angle)*rad,z
        rod(RED if i>=n-4 else DARK,pt(short),pt(r),.0011,8)


def ring(mat,c,axis,r,wire):
    u,v = ((1,0,0),(0,1,0)) if axis==(0,0,1) else ((0,1,0),(0,0,1))
    pts=[tuple(c[k]+r*(u[k]*math.cos(TAU*i/48)+v[k]*math.sin(TAU*i/48)) for k in range(3)) for i in range(49)]
    sweep(mat,pts,[wire]*len(pts),10,axis)


# Chassis local origin is the bench surface. The large forward-facing side plate carries
# the crank bearing and a skeleton arch over the transverse line drum.
panel(RUBBER,-.092,.092,.001,.013,0,.105,.004)
panel(ENAMEL,-.089,.089,.012,.032,0,.096,.009)
for z in [-.038,.038]:
    sweep(ENAMEL,[(-.067,.029,z),(-.059,.078,z),(-.035,.127,z),(.005,.155,z),(.037,.163,z)],
          [.014,.014,.016,.015,.014])
    sweep(DARK,[(.071,.031,z),(.085,.076,z),(.081,.135,z),(.059,.157,z)],
          [.011,.012,.014,.013])
profile(ENAMEL,(0,.09,0),(0,0,1),[(-.055,.039),(-.049,.047),(.042,.047),(.054,.041)],48)
profile(BRASS,(0,.09,0),(0,0,1),[(.054,.039),(.056,.041),(.059,.039)],48)
profile(DARK,(0,.09,0),(0,0,1),[(.059,.034),(.064,.032),(.067,.019)],48)
for i in range(4):
    a=TAU*(i+.5)/4
    x,y=.032*math.cos(a),.09+.032*math.sin(a)
    profile(METAL,(x,y,.058),(0,0,1),[(0,.0034),(.002,.0034)],8)
    rod(DARK,(x-.0017,y,.0604),(x+.0017,y,.0604),.0005,6)
# Three brass rivets on the vise's base, visible after assembly.
for x in [-.066,0,.066]:
    profile(BRASS,(x,.032,.027),(0,1,0),[(0,.0035),(.002,.0032)],12)
save("reel_chassis")

# Spool turns about X; the helical braid is actual geometry with directional highlights.
axis=(1,0,0)
profile(DARK,(0,0,0),axis,[(-.039,.038),(-.036,.047),(-.032,.045),(-.029,.032),
                           (.029,.032),(.032,.045),(.036,.047),(.039,.038)],56)
for x in [-.034,.034]: ring(BRASS,(x,0,0),axis,.045,.0021)
wind=[(-.028+.056*i/312,.034*math.cos(TAU*i/24),.034*math.sin(TAU*i/24)) for i in range(313)]
sweep(BRAID,wind,[.0027]*len(wind),7,axis)
for i in range(6):
    a=i*TAU/6
    rod(METAL,(.039,.014*math.cos(a),.014*math.sin(a)),
        (.039,.03*math.cos(a),.03*math.sin(a)),.002,8)
save("reel_spool")

# Balanced crank and a free-turning shaped grip (player-facing).
profile(BRASS,(0,0,0),(0,0,1),[(0,.014),(.007,.016),(.012,.011)])
sweep(METAL,[(0,0,.009),(.011,.019,.015),(.027,.043,.022),(.046,.055,.022)],
      [.008,.007,.0055,.005],14)
sweep(DARK,[(0,0,.009),(-.01,-.016,.01),(-.014,-.022,.01)],[.006,.006,.009])
profile(RUBBER,(.046,.055,.02),(0,0,1),[(0,.006),(.006,.011),(.015,.015),(.024,.014),(.031,.008)],30)
profile(BRASS,(.046,.055,.05),(0,0,1),[(0,.005),(.003,.005)],18)
save("reel_crank")

# Replaceable drag washer, visibly open center and keyed outer lugs.
ring(COPPER,(0,0,0),(0,0,1),.025,.0052)
ring(DARK,(0,0,.003),(0,0,1),.024,.0028)
for i in range(3):
    a=TAU*i/3
    rod(COPPER,(.025*math.cos(a),.025*math.sin(a),0),(.034*math.cos(a),.034*math.sin(a),0),.0043,10)
save("reel_drag_washer")

# C-clamp attachment at right edge plus load instrument. Piston runs along X.
panel(ENAMEL,-.060,.073,0,.023,0,.078,.004)
panel(DARK,.058,.077,-.055,.018,0,.055,.003)
panel(ENAMEL,.008,.074,-.064,-.052,0,.054,.004)
profile(BRASS,(.019,-.052,0),(0,1,0),[(0,.006),(.022,.006),(.024,.014),(.028,.014)])
rod(METAL,(.019,-.075,-.023),(.019,-.075,.023),.0035)
rod(DARK,(.019,-.077,0),(.019,-.053,0),.006)
panel(ENAMEL,-.044,.044,.019,.103,0,.043,.009)
profile(ENAMEL,(0,.111,0),(0,0,1),[(-.018,.052),(-.012,.06),(.013,.06),(.021,.055)],56)
profile(BRASS,(0,.111,0),(0,0,1),[(.020,.055),(.024,.054),(.025,.052)],56)
profile(IVORY,(0,.111,0),(0,0,1),[(.025,.0505),(.026,.0505)],56)
dial((0,.111,.027),.046)
profile(METAL,(0,.068,0),axis,[(-.073,.009),(-.067,.014),(-.039,.014)],24)
save("reel_load_gauge")

# Tapered blue-steel needle with red painted tip.
rod(DARK,(0,-.010,0),(0,.031,0),.0019,8)
sweep(RED,[(0,.021,0),(0,.043,0)],[.0025,.0007],8)
profile(BRASS,(0,0,0),(0,0,1),[(0,.005),(.004,.004)],20)
save("reel_load_needle")

# Visible spring and piston clevis.
rod(METAL,(-.046,0,0),(0,0,0),.0045)
spring=[(-.038+.033*i/120,.0075*math.cos(TAU*i/12),.0075*math.sin(TAU*i/12)) for i in range(121)]
sweep(BRASS,spring,[.00135]*len(spring),7,axis)
ring(METAL,(-.050,0,0),(0,0,1),.007,.002)
save("reel_piston")

# Oxidized folded battery contact. The spring bends twice before contacting the cell.
sweep(COPPER,[(-.028,-.010,0),(-.017,-.009,.003),(-.008,.007,.006),
              (.006,-.004,.01),(.019,.009,.013),(.027,.009,.013)],[.005]*6,8)
panel(BRASS,-.032,-.016,-.013,-.004,0,.005,.001)
profile(METAL,(-.024,-.007,.004),(0,0,1),[(0,.0028),(.002,.0028)])
save("radio_contact_spring")
