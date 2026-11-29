#!/usr/bin/env python3
"""Import compatible command sets from the MIT-licensed official Flipper IRDB."""
import argparse
import json
import re
from pathlib import Path

ALIASES = {}
for key, names in {
    "POWER":"power,powertoggle,onoff", "SOURCE":"source,input,tvav,tvvideo",
    "SETTINGS":"settings,setup", "HOME":"home", "BACK":"back,return,exit",
    "MENU":"menu", "GUIDE":"guide,epg", "INFO":"info,display",
    "UP":"up,cursorup", "DOWN":"down,cursordown", "LEFT":"left,cursorleft",
    "RIGHT":"right,cursorright", "OK":"ok,enter,select",
    "VOLUME_UP":"vol+,volume+,volup,volumeup",
    "VOLUME_DOWN":"vol-,volume-,voldown,volumedown", "MUTE":"mute",
    "CHANNEL_UP":"ch+,channel+,chup,channelup",
    "CHANNEL_DOWN":"ch-,channel-,chdown,channeldown",
    "PLAY_PAUSE":"play,pause,playpause", "REWIND":"rew,rewind",
    "FAST_FORWARD":"ff,fastforward",
}.items():
    for name in names.split(","):
        ALIASES[name] = key
CATEGORIES = {"TVs":"TV","A_V_receiver":"AUDIO","Air_Purifiers":"OTHER",
              "Box":"SET_TOP_BOX","DVD":"MEDIA_PLAYER","Fan":"FAN","Projector":"PROJECTOR"}

def convert(path, text):
    parts = path.split("/")
    groups = {}
    for block in re.split(r"^#.*$", text, flags=re.M):
        m = dict(line.split(":", 1) for line in block.splitlines() if ":" in line)
        m = {k.strip():v.strip() for k,v in m.items()}
        if m.get("type") != "parsed":
            continue
        name = re.sub(r"[\s_/]", "", re.sub(r"^key[_ -]", "", m.get("name","").lower()))
        cmd = ALIASES.get(name) or ("NUMBER_"+name if re.fullmatch(r"[0-9]", name) else None)
        if not cmd:
            continue
        try:
            a = bytes.fromhex(m["address"])
            c = bytes.fromhex(m["command"])
        except (ValueError, KeyError):
            continue
        if len(a) != 4 or len(c) != 4:
            continue
        sub = -1
        proto = m.get("protocol")
        if proto == "NEC" and not any(a[1:]) and not any(c[1:]):
            protocol, address = "NEC", a[0]
        elif proto == "NECext" and not any(a[2:]) and not any(c[2:]) and c[1] == 255-c[0]:
            protocol, address, sub = "NEC_EXT", a[0], a[1]
        elif proto == "Samsung32" and not any(a[2:]) and not any(c[1:]):
            protocol, address = "SAMSUNG32", a[0]+256*a[1]
        else:
            continue
        key = f"{protocol}:{address}:{sub}"
        item = groups.setdefault(key, dict(id="flipper:"+path+":"+key, brand=parts[3], model=parts[4],
            deviceType=CATEGORIES[parts[2]], frequency=38000, protocol=protocol, address=address,
            subAddress=sub, commands={}))
        item["commands"].setdefault(cmd, c[0])
    return [p for p in groups.values() if "POWER" in p["commands"] and len(p["commands"])>=3]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("upstream", type=Path)
    args = parser.parse_args()
    root = args.upstream
    target = Path("ir/catalog.json")
    old = json.loads(target.read_text())
    base = [p for p in old["profiles"] if not p["id"].startswith("flipper:")]
    candidates = []
    total = 0
    for f in sorted((root/"database/categories").glob("*/*/*/*.ir")):
        path = f.relative_to(root).as_posix()
        if path.split("/")[2] not in CATEGORIES:
            continue
        total += 1
        candidates.extend(convert(path, f.read_text(encoding="utf-8", errors="replace")))
    assert total >= 3000, f"Incomplete upstream: {total} files"
    assert len(candidates) >= 500, f"Insufficient compatible profiles: {len(candidates)}"
    assert sum(p["brand"].lower()=="haier" and p["deviceType"]=="TV" for p in candidates)>=3
    # Retain previously distributed profiles if upstream removes or renames a file.
    combined = {p["id"]:p for p in old["profiles"] if p["id"].startswith("flipper:")}
    combined.update({p["id"]:p for p in candidates})
    all_profiles = base+list(combined.values())
    assert len({p["id"] for p in all_profiles}) == len(all_profiles)
    result = json.dumps(dict(schema=1, profiles=all_profiles), ensure_ascii=False, indent=2)+"\n"
    target.write_text(result, encoding="utf-8")
    Path("app/src/main/assets/ir_catalog.json").write_text(result, encoding="utf-8")
    print(f"Imported {len(candidates)} compatible profiles from {total} files; {len({p['brand'] for p in candidates})} brands.")
if __name__ == "__main__":
    main()
