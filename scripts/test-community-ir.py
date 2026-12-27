#!/usr/bin/env python3
import gzip,json
from pathlib import Path
from collections import Counter
p=Path('app/src/main/assets')
d=json.loads(gzip.decompress((p/'community_ir_catalog.json.gz').read_bytes()))
a=d['profiles'];assert len(a)>=600
assert len({x['id'] for x in a})==len(a)
assert {'LIGHTING','AIR_PURIFIER','CAMERA','GAME_CONSOLE','TV'} <= {x['deviceType'] for x in a}
assert (p/'COMMUNITY-IR-LICENSE.txt').read_text().find('CC0 1.0 Universal')>=0
for x in a:
    assert 'POWER' in x['commands'] and len(x['commands'])>=2
    if x['protocol']=='RAW':
        assert set(x['rawCommands'])==set(x['commands'])
        for frame in x['rawCommands'].values():
            assert 20000<=frame['frequency']<=60000
            t=frame['timings'];assert 4<=len(t)<=1200 and min(t)>0 and sum(t)<=1900000
    else:
        assert x['protocol'] in {'NEC','NEC_EXT','SAMSUNG32'}
        assert all(0<=v<=255 for v in x['commands'].values())
print(len(a),'community captures validated',Counter(x['deviceType'] for x in a))
