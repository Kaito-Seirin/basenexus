import json, os, struct

base = r'e:\Инет-мусорка\basenexus\src\main\resources\assets\basenexus'
items = ['thermal_cutter','mycelium_oscilloscope','pocket_aegis_generator','hacking_device','liquidation_code','nexus_pda']
blocks = ['cryo_pod','tactical_locker']

def check_png(p):
    d = open(p,'rb').read()
    assert d[:8] == b'\x89PNG\r\n\x1a\n', p
    w,h = struct.unpack('>II', d[16:24])
    return w, h, len(d)

def check_json(p):
    raw = open(p,'rb').read()
    assert not raw.startswith(b'\xef\xbb\xbf'), f'BOM: {p}'
    return json.loads(raw.decode('utf-8'))

for n in items:
    g = check_json(os.path.join(base,'geo','item',f'{n}.geo.json'))
    a = check_json(os.path.join(base,'animations','item',f'{n}.animation.json'))
    m = check_json(os.path.join(base,'models','item',f'{n}.json'))
    assert m.get('parent') == 'minecraft:builtin/entity', (n, m.get('parent'))
    t = check_png(os.path.join(base,'textures','item',f'{n}_3d.png'))
    gw = check_png(os.path.join(base,'textures','item',f'{n}_3d_glowmask.png'))
    assert t[:2] == gw[:2] == (256, 256), (n, t, gw)
    nc = sum(len(b.get('cubes', [])) for b in g['minecraft:geometry'][0]['bones'])
    clips = list(a['animations'].keys())
    print(f'ITEM OK {n:24s} cubes={nc:2d} clips={clips} tex={t[0]}x{t[1]}({t[2]}B) glow={gw[2]}B')

for n in blocks:
    g = check_json(os.path.join(base,'geo','block',f'{n}.geo.json'))
    a = check_json(os.path.join(base,'animations','block',f'{n}.animation.json'))
    bs = check_json(os.path.join(base,'blockstates',f'{n}.json'))
    bm = check_json(os.path.join(base,'models','block',f'{n}.json'))
    im = check_json(os.path.join(base,'models','item',f'{n}.json'))
    assert im.get('parent') == 'minecraft:builtin/entity'
    nc = sum(len(b.get('cubes', [])) for b in g['minecraft:geometry'][0]['bones'])
    tex_list = ['cryo_pod','cryo_pod_cyan'] if n == 'cryo_pod' else ['tactical_locker','tactical_locker_lime','tactical_locker_amber']
    ts = [(tn, check_png(os.path.join(base,'textures','block',f'{tn}.png')), check_png(os.path.join(base,'textures','block',f'{tn}_glowmask.png'))) for tn in tex_list]
    for tn, t, gw in ts:
        assert t[:2] == gw[:2] == (512, 512), (tn, t, gw)
    clips = list(a['animations'].keys())
    print(f'BLK  OK {n:24s} cubes={nc:3d} clips={clips} variants={[(x[0], x[1][2], x[2][2]) for x in ts]}')
print('ALL EXPORTED ASSETS PASSED PNG+JSON+BOM+DIMS CHECK!')
