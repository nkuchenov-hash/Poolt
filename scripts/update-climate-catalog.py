#!/usr/bin/env python3
"""Import validated Broadlink IR state captures from MIT-licensed SmartIR.
Original captures are retained; unsupported/invalid frames are not guessed.
The small index contains a test signal and off signal; state frames are loaded
from the selected offline ZIP member, never decoded at application startup.
"""
import argparse, base64, json, re, zipfile
from pathlib import Path


def packet_ok(value):
    if not isinstance(value, str):
        return None
    value = ''.join(value.split())
    try:
        raw = base64.b64decode(value, validate=True)
        if len(raw) < 6 or raw[0] != 0x26 or raw[1] != 0:
            return None
        length = int.from_bytes(raw[2:4], 'little')
        if length < 2 or length + 4 > len(raw):
            return None
        data = raw[4:4+length]
        i = total = pulses = 0
        while i < len(data):
            v = data[i]; i += 1
            if v == 0:
                if i + 2 > len(data): return None
                v = int.from_bytes(data[i:i+2], 'big'); i += 2
            if not v: return None
            total += v; pulses += 1
        if pulses < 4 or round(total * 32.84) > 1_900_000:
            return None
        return value
    except (ValueError, IndexError, TypeError):
        return None


def flatten(value, path=()):
    if isinstance(value, str):
        packet = packet_ok(value)
        if not packet or not path or path[0] == 'off': return
        rest = list(path[1:]); temp = None
        if rest and re.fullmatch(r'\d+(?:\.\d+)?', rest[-1]):
            temp = float(rest.pop())
            if not 5 <= temp <= 40: return
        if len(rest)>2: return
        yield dict(mode=path[0], fan=rest[0] if rest else '', swing=rest[1] if len(rest)>1 else '', temperature=temp, packet=packet)
    elif isinstance(value, dict):
        for k, v in value.items():
            yield from flatten(v, path+(k,))


def rank(f):
    # Prefer a neutral temperature, normal fan and a stable, known operation mode.
    return ({'cool':0,'heat':1,'auto':2,'fan_only':3,'fan':3,'dry':4}.get(f['mode'],8),
            0 if f['fan'] in ('auto','') else 1, 0 if f['swing'] in ('auto','off','') else 1,
            abs((f['temperature'] if f['temperature'] is not None else 24)-24))


def main():
    ap=argparse.ArgumentParser();ap.add_argument('upstream',type=Path);args=ap.parse_args()
    root=args.upstream; dest=Path('app/src/main/assets'); dest.mkdir(parents=True,exist_ok=True)
    profiles=[]; frames={}
    for path in sorted((root/'codes/climate').glob('*.json')):
        try: d=json.loads(path.read_text(encoding='utf-8'))
        except (ValueError,UnicodeError): continue
        if d.get('supportedController')!='Broadlink' or d.get('commandsEncoding')!='Base64':continue
        commands=d.get('commands',{}); off=packet_ok(commands.get('off'))
        states=list(flatten(commands))
        if not off or not states: continue
        selected=min(states,key=rank); brand=d.get('manufacturer') or 'Unknown';models=d.get('supportedModels') or []
        key=path.stem; profiles.append(dict(id='smartir:climate:'+key,brand=brand,model=', '.join(models) if isinstance(models,list) and models else 'Код '+key, test=selected['packet'],testMode=selected['mode'],off=off,archive=f'climate_frames_{len(profiles)//40}.zip',entry=key+'.json'))
        frames[key]=states
    assert len(profiles)>=300, f'Incomplete AC profiles: {len(profiles)}'
    assert len({p['brand'].lower() for p in profiles})>=50
    for old in dest.glob('climate_frames_*.zip'):old.unlink()
    for i in range((len(profiles)+39)//40):
        with zipfile.ZipFile(dest/f'climate_frames_{i}.zip','w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
            for p in profiles[i*40:(i+1)*40]:
                info=zipfile.ZipInfo(p['entry']);info.date_time=(1980,1,1,0,0,0);info.compress_type=zipfile.ZIP_DEFLATED
                z.writestr(info,json.dumps(frames[p['id'].rsplit(':',1)[1]],separators=(',',':'),ensure_ascii=False),compresslevel=6)
    (dest/'climate_catalog.json').write_text(json.dumps({'schema':1,'profiles':profiles},separators=(',',':'),ensure_ascii=False)+'\n',encoding='utf-8')
    (dest/'SMARTIR-LICENSE.txt').write_text((root/'LICENSE').read_text(encoding='utf-8'),encoding='utf-8')
    print(f'{len(profiles)} AC profiles, {len({p["brand"] for p in profiles})} brands, {sum(map(len,frames.values()))} validated state frames')
if __name__=='__main__':main()
