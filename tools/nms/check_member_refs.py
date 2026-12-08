"""Check that the compiled glyph-nms classes only reference members that exist in a given server.

Usage: python3 tools/nms/check_member_refs.py <glyph-nms classes dir> <mapped server jar> [library jars...]

The mapped server jar is paperweight's taskCache/mappedServerJar.jar for the target version; pass the
server's authlib, brigadier and guava jars as libraries. Members are looked up through superclasses, as the JVM does.
Bukkit API calls are skipped (covered by the API compatibility verifier). Optional: not part of the build.
"""
import os, subprocess, sys, re
classes, jar, extra = sys.argv[1], sys.argv[2], sys.argv[3:]
cp = os.pathsep.join([jar] + extra)
refs = set()
for root, _, files in os.walk(classes):
    for f in files:
        if f.endswith('.class'):
            out = subprocess.run(['javap', '-c', '-p', os.path.join(root, f)], capture_output=True, text=True).stdout
            refs.update(re.findall(r'// (?:Method|Field|InterfaceMethod) [^\s"]+\.[^\s]+:[^\s]+', out))
refs = sorted(r for r in refs if not re.search(r' (kotlin|java|javax|online/libang|kr/toxicity)/', r))
cache = {}
def javap(cls):
    if cls not in cache:
        r = subprocess.run(['javap', '-p', '-s', '-cp', cp, cls.replace('/', '.')], capture_output=True, text=True)
        cache[cls] = r.stdout if r.returncode == 0 else None
    return cache[cls]
def supers(out):
    m = re.search(r'(?:class|interface) \S+(?: extends ([^{]+?))?(?: implements ([^{]+))? \{', out)
    names = []
    if m:
        for g in m.groups():
            if g: names += [re.sub(r'<.*', '', x.strip()) for x in g.split(',')]
    return [n.replace('.', '/') for n in names if n]
def has(cls, name, desc, field):
    out = javap(cls)
    if out is None: return None
    lines = out.split('\n')
    for i, l in enumerate(lines):
        if re.search(r'[ .]' + re.escape(name) + (r';' if field else r'\('), l) and i + 1 < len(lines) and lines[i+1].strip() == 'descriptor: ' + desc:
            return True
    return any(has(s, name, desc, field) for s in supers(out) if not s.startswith('java/'))
ok = True
for r in refs:
    kind, ref = r.split()[1], r.split()[2]
    owner, rest = ref.split('.', 1)
    name, desc = rest.split(':', 1)
    if owner.startswith('org/bukkit/') and not owner.startswith('org/bukkit/craftbukkit/'): continue
    res = has(owner, name, desc, kind == 'Field')
    print(('OK     ' if res else ('MISSING' if res is False else 'NOCLASS')), r[3:])
    ok &= bool(res)
sys.exit(0 if ok else 1)
