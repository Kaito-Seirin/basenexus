import re, json, os, glob
R = r"e:\Инет-мусорка\basenexus\src\main"
for p in glob.glob(R + r"\java\**\*.java", recursive=True):
    t = open(p, encoding="utf-8", errors="ignore").read()
    for m in re.finditer(r".*(RawAnimation|triggerAnim|thenLoop|\"animation\.|registerGeoItemClient\().*", t):
        print(os.path.basename(p), m.group(0).strip()[:200])
A = R + r"\resources\assets\basenexus\animations\item"
for n in ["hacking_device", "liquidation_code", "nexus_pda"]:
    j = json.load(open(A + "\\" + n + ".animation.json", encoding="utf-8"))
    for k, v in j["animations"].items():
        print(n, k, v.get("animation_length"), list(v["bones"].keys()))
G = R + r"\resources\assets\basenexus\geo\item"
for n in ["hacking_device", "liquidation_code", "nexus_pda"]:
    j = json.load(open(G + "\\" + n + ".geo.json", encoding="utf-8"))
    g = j["minecraft:geometry"][0]
    print(n, g["description"], [(b["name"], len(b.get("cubes", []))) for b in g["bones"]])
