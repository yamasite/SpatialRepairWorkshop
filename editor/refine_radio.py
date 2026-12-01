import spatial_editor as se
import math
se.set_output('start')
assert se.scene.current()['scene_name'] == 'Hi'
created=[]
def group(name,parent='Root'):
    old=se.scene.get_entity(parent+'/'+name)
    if old is not None: return old
    e=se.scene.create_entity('Scope',name,parent)
    if e is None: raise RuntimeError('Missing group '+name)
    return e

def part(kind,name,pos,size,color,rotation=(0,0,0),parent='Root/radio_details'):
    e=se.scene.get_entity(parent+'/'+name)
    if e is None:
        e=se.scene.create_entity(kind,name,parent)
        if e is None: raise RuntimeError('Missing part '+name)
        created.append(e.path)
    e.set_position(*pos)
    e.set_scale(*(v/0.2 for v in size))
    e.set_rotation(*rotation)
    e.set_color(*color,1)
    return e
brass=(0.75,0.49,0.20); cream=(0.90,0.80,0.58); dark=(0.065,0.10,0.11); teal=(0.10,0.36,0.31)
with se.scene.batch_edit('Refine vintage radio',refresh_ui=False):
    group('radio_details')
    se.Entity('Root/radio_body').set_color(0.32,0.18,0.095,1)
    se.Entity('Root/radio_face').set_color(0.11,0.28,0.25,1)
    se.Entity('Root/radio_tuning_knob').set_color(*brass,1)
    se.Entity('Root/radio_slot').set_color(*dark,1)
    for xi,x in enumerate([-0.12,0.12]):
        for zi,z in enumerate([-1.10,-0.99]):
            part('Cylinder','radio_foot_'+str(xi*2+zi),(x,0.85,z),(0.026,0.020,0.026),dark)
    part('Cube','radio_speaker_recess',(-0.055,0.916,-0.966),(0.175,0.068,0.008),dark)
    for i in range(9):
        part('Cube','radio_grille_'+str(i),(-0.055,0.889+i*0.0067,-0.960),(0.157,0.0025,0.004),cream)
    for x,n in [(-0.152,'left'),(0.152,'right')]:
        part('Cylinder','radio_edge_'+n,(x,0.982,-0.951),(0.008,0.148,0.008),brass)
    for y,n in [(1.055,'top'),(0.907,'bottom')]:
        part('Cylinder','radio_edge_'+n,(0,y,-0.951),(0.008,0.305,0.008),brass,(0,0,90))
    part('Cube','radio_scale_inset',(-0.020,1.038,-0.946),(0.232,0.030,0.004),dark)
    part('Cube','radio_scale_line',(-0.020,1.037,-0.942),(0.214,0.002,0.003),cream)
    for i in range(15):
        part('Cube','radio_scale_tick_'+str(i),(-0.124+i*0.0148,1.040,-0.939),(0.0015,0.014 if i%3==0 else 0.008,0.002),cream)
    for xi,x in enumerate([-0.14,0.14]):
        for yi,y in enumerate([0.970,1.048]):
            part('Cylinder','radio_fascia_screw_'+str(35+xi*2+yi),(x,y,-0.939),(0.006,0.005,0.006),brass,(90,0,0))
    part('Cylinder','radio_antenna_socket',(0.128,1.061,-1.091),(0.018,0.018,0.018),brass)
    part('Cylinder','radio_antenna',(0.108,1.139,-1.091),(0.005,0.158,0.005),cream,(0,0,15))
    part('Sphere','radio_antenna_tip',(0.0875,1.215,-1.091),(0.009,0.009,0.009),brass)
    for x,n in [(-0.06,'left'),(0.06,'right')]:
        part('Cube','radio_handle_'+n,(x,1.075,-1.067),(0.010,0.030,0.016),dark)
    part('Cube','radio_handle_grip',(0,1.088,-1.067),(0.130,0.010,0.016),dark)
    part('Cube','radio_knob_index',(0,0.106,-0.038),(0.017,0.005,0.065),dark,parent='Root/radio_tuning_knob')
    part('Cylinder','radio_knob_cap',(0,0.105,0),(0.165,0.007,0.165),cream,parent='Root/radio_tuning_knob')
assert se.scene.save_current()
se.set_output({'scene':'Hi','createdCount':len(created),'saved':True,'root':'Root/radio_details'})
