#!/usr/bin/env python3
import json, zipfile, importlib.util
from pathlib import Path
p=Path('app/src/main/assets');spec=importlib.util.spec_from_file_location('generator','scripts/update-climate-catalog.py');g=importlib.util.module_from_spec(spec);spec.loader.exec_module(g)
index=json.loads((p/'climate_catalog.json').read_text())['profiles'];assert len(index)>=300
seen=set();count=0
for profile in index:
    assert profile['id'] not in seen;seen.add(profile['id'])
    assert g.packet_ok(profile['off']) and g.packet_ok(profile['test'])
    with zipfile.ZipFile(p/profile['archive']) as z:frames=json.loads(z.read(profile['entry']))
    assert any(f['packet']==profile['test'] for f in frames)
    assert all(g.packet_ok(f['packet']) for f in frames);count+=len(frames)
assert count>100_000
print(len(index),'profiles and',count,'validated state captures, every bundled index entry resolves')
