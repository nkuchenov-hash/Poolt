#!/usr/bin/env python3
"""Build a CC0 offline supplement from direct captures in a pinned Flipper-IRDB archive."""
import argparse, gzip, json, re, tarfile
from pathlib import Path
from importlib.machinery import SourceFileLoader

base=SourceFileLoader('official','scripts/update-ir-catalog.py').load_module()
types={'TVs':'TV','Monitors':'TV','Touchscreen_Displays':'TV','Projectors':'PROJECTOR',
       'Fans':'FAN','Air_Purifiers':'AIR_PURIFIER','LED_Lighting':'LIGHTING',
       'SoundBars':'SOUNDBAR','Audio_and_Video_Receivers':'AUDIO','Speakers':'AUDIO','CD_Players':'AUDIO',
       'Blu-Ray':'MEDIA_PLAYER','DVD_Players':'MEDIA_PLAYER','Streaming_Devices':'MEDIA_PLAYER','VCR':'MEDIA_PLAYER',
       'Cable_Boxes':'SET_TOP_BOX','DVB-T':'SET_TOP_BOX','TV_Tuner':'SET_TOP_BOX','Converters':'SET_TOP_BOX',
       'Cameras':'CAMERA','Consoles':'GAME_CONSOLE'}
# No guessed commands or stateful AC/heat/unknown-appliance commands.
aliases={**base.ALIASES,'voldn':'VOLUME_DOWN','volumedn':'VOLUME_DOWN','chnext':'CHANNEL_UP','chprev':'CHANNEL_DOWN','chdn':'CHANNEL_DOWN','poweronoff':'POWER'}
def command(name):
    key=re.sub(r'[\s_/]','',re.sub(r'^key[_ -]','',name.lower()))
    return aliases.get(key) or ('NUMBER_'+key if re.fullmatch(r'[0-9]',key) else None)
def convert(path,text):
    category,brand,*model=path.split('/')
    groups={}; raw={}
    for block in re.split(r'^#.*$',text,flags=re.M):
        m={k.strip():v.strip() for k,v in (line.split(':',1) for line in block.splitlines() if ':' in line)}
        cmd=command(m.get('name',''))
        if not cmd: continue
        if m.get('type')=='raw':
            try: f=int(m['frequency']); periods=[int(x) for x in m['data'].split()]
            except (KeyError,ValueError):continue
            if 20000<=f<=60000 and 4<=len(periods)<=1200 and min(periods)>0 and sum(periods)<=1900000:
                raw.setdefault(cmd,{'frequency':f,'timings':periods})
            continue
        if m.get('type')!='parsed':continue
        try:a=bytes.fromhex(m['address']);c=bytes.fromhex(m['command'])
        except (ValueError,KeyError):continue
        if len(a)!=4 or len(c)!=4:continue
        sub=-1;p=m.get('protocol')
        if p=='NEC' and not any(a[1:]) and not any(c[1:]):proto,addr='NEC',a[0]
        elif p=='NECext' and not any(a[2:]) and not any(c[2:]) and c[1]==255-c[0]:proto,addr,sub='NEC_EXT',a[0],a[1]
        elif p=='Samsung32' and not any(a[2:]) and not any(c[1:]):proto,addr='SAMSUNG32',a[0]+256*a[1]
        else:continue
        key=(proto,addr,sub);groups.setdefault(key,{}).setdefault(cmd,c[0])
    def entry(suffix,proto,addr,sub,commands,raw=None):
        d=dict(id='community:'+path+':'+suffix,brand=brand.replace('_',' '),model=Path(model[-1]).stem.replace('_',' '),
               deviceType=types[category],frequency=38000,protocol=proto,address=addr,subAddress=sub,commands=commands)
        if raw:d['rawCommands']=raw
        return d
    for (proto,addr,sub),commands in groups.items():
        if 'POWER' in commands and len(commands)>=2:yield entry(f'{proto}:{addr}:{sub}',proto,addr,sub,commands)
    if 'POWER' in raw and len(raw)>=2:
        yield entry('RAW','RAW',0,-1,{key:0 for key in raw},raw)
def main():
    ap=argparse.ArgumentParser();ap.add_argument('archive',type=Path);args=ap.parse_args()
    assets=Path('app/src/main/assets')
    official=json.loads((assets/'ir_catalog.json').read_text())['profiles']
    def ident(p):
        return json.dumps([p['brand'].lower(),p['deviceType'],p['protocol'],p.get('address',0),p.get('subAddress',-1),p['commands'],p.get('rawCommands')],sort_keys=True)
    seen=set(map(ident,official));out=[]
    with tarfile.open(args.archive) as tar:
        for member in sorted(tar.getmembers(),key=lambda m:m.name):
            path=member.name.split('/',1)[-1]
            if path=='LICENSE': (assets/'COMMUNITY-IR-LICENSE.txt').write_text(tar.extractfile(member).read().decode().replace('\r\n','\n'))
            if not member.isfile() or not path.lower().endswith('.ir') or path.split('/')[0] not in types or len(path.split('/'))<3:continue
            for profile in convert(path,tar.extractfile(member).read().decode('utf-8','replace')):
                sig=ident(profile)
                if sig not in seen:out.append(profile);seen.add(sig)
    assert len(out)>=200
    data=json.dumps(dict(schema=1,source='Lucaslhm/Flipper-IRDB@677dcea60a8bcfb4071062bbb6bf518768505628',profiles=out),ensure_ascii=False,separators=(',',':')).encode()
    (assets/'community_ir_catalog.json.gz').write_bytes(gzip.compress(data,mtime=0))
    from collections import Counter
    print(len(out),'additional profiles,',len({p['brand'] for p in out}),'brands',Counter(p['deviceType'] for p in out),Counter(p['protocol'] for p in out))
if __name__=='__main__':main()
