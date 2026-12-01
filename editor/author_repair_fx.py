import spatial_editor as se
import math
se.set_output('start')
scene=se.scene.current()['scene_name']
settings={'Hi':((-0.055,0.99,-0.905),0.073,False,(0,1.16,-1.04)),
          'Lamp':((0.06,0.89,-1.018),0.064,True,(-0.073,1.32,-1.16)),
          'Clock':((0.055,0.994,-0.985),0.065,False,(0.055,1.34,-1.07))}
assert scene in settings
position,radius,horizontal,completion_position=settings[scene]
created=[]
def group(name,pos):
    e=se.scene.get_entity('Root/'+name)
    if e is None:
        e=se.scene.create_entity('Scope',name,'Root')
        if e is None: raise RuntimeError('Group failed '+name)
    e.set_position(*pos)
    e.set_scale(1,1,1)
    return e

def part(name,pos,size,rotation,parent):
    e=se.scene.get_entity(parent+'/'+name)
    if e is None:
        e=se.scene.create_entity('Cube',name,parent)
        if e is None: raise RuntimeError('Part failed '+name)
        created.append(e.path)
    e.set_position(*pos)
    e.set_scale(*(v/0.2 for v in size))
    e.set_rotation(*rotation)
    e.set_color(0.20,0.87,0.70,1)
    return e
with se.scene.batch_edit('Author local repair feedback',refresh_ui=False):
    halo=group('repair_fx_halo',position)
    for i in range(24):
        a=math.tau*i/24
        if horizontal:
            pos=(radius*math.cos(a),0,radius*math.sin(a)); rot=(0,90-math.degrees(a),0);size=(0.018,0.0035,0.0035)
        else:
            pos=(radius*math.cos(a),radius*math.sin(a),0);rot=(0,0,90+math.degrees(a));size=(0.018,0.0035,0.0035)
        part('repair_halo_segment_'+str(i),pos,size,rot,halo.path)
    completion=group('repair_fx_completion',completion_position)
    for i in range(8):
        a=math.tau*i/8;pos=(0.075*math.cos(a),0.010*(i%3),0.075*math.sin(a))
        for side in range(2):
            part('repair_glint_'+str(i)+'_'+str(side),pos,(0.003,0.020,0.003),(0,0,45+90*side),completion.path)
    halo.set_active(False)
    completion.set_active(False)
assert se.scene.save_current()
se.set_output({'scene':scene,'createdCount':len(created),'saved':True,'halo':halo.path,'completion':completion.path})
