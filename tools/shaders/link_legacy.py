"""Link the MinimapPackTest outputs on real Mesa OpenGL. Requires moderngl and EGL.
Run after :glyph-core:test with a list of official 26.1.x and 26.2 client jars.
"""
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile

import moderngl

build = Path(__file__).resolve().parents[2] / 'glyph-core/build'
context = moderngl.create_standalone_context(require=330, backend="egl")
print(context.info["GL_RENDERER"])


def expand(source, client, overlay, imported):
    def include(match):
        key = match[1]
        ns, name = key.split(':', 1) if ':' in key else ('minecraft', key)
        path = f"assets/{ns}/shaders/include/{name}"
        if path in imported:
            return ''
        imported.add(path)
        data = client.read(path).decode() if ns == 'minecraft' else (overlay / path).read_text()
        return expand(re.sub(r"^\s*#version[^\n]*", "", data, flags=re.M), client, overlay, imported)
    return re.sub(r"#moj_import\s+<([^>]+)>", include, source)


def verify(client):
    version = json.loads(client.read('version.json'))
    generation = {84: '26_1', 88: '26_2'}[version['pack_version']['resource_major']]
    variants = [()]
    if generation == '26_2':
        variants += [('IS_GUI',), ('IS_GUI', 'IS_GRAYSCALE'), ('IS_SEE_THROUGH',)]
    for fixture in ['glyph-minimap', 'glyph-minimap-3defs']:
        folder = build / 'composed-shaders' / ('tunacan-' + fixture) / ('V' + generation)
        overlay = build / 'minimap-pack' / fixture / ('glyph_' + generation)
        for flags in variants:
            def stage(ext):
                text = expand((folder / ('text.' + ext)).read_text(), client, overlay, set())
                defines = ''.join('#define ' + flag + '\n' for flag in flags)
                return text.replace('#version 330\n', '#version 330\n' + defines, 1)
            program = context.program(vertex_shader=stage('vsh'), fragment_shader=stage('fsh'))
            assert ('Sampler2' in program) == (not flags)
            assert 'Sampler0' in program
            print(version['id'], fixture, flags or 'world', 'linked')
            program.release()


if len(sys.argv) < 2:
    raise SystemExit(__doc__)
for arg in sys.argv[1:]:
    with ZipFile(arg) as jar:
        verify(jar)
