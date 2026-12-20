"""Compare reflected interfaces from MinimapPackTest using ReflectVariants on CLASSPATH.
Pass one or more 26.3, 26.4 or 26.4.1 client jars. Use the matching LWJGL jars and natives.
"""
import json
from pathlib import Path
import subprocess
import sys
from zipfile import ZipFile

build = Path(__file__).resolve().parents[2] / 'glyph-core/build'


def verify(jar):
    with ZipFile(jar) as client:
        version = json.loads(client.read('version.json'))['id']
    generation = {'26.3': '26_3', '26.4': '26_4', '26.4.1': '26_4'}[version]
    if generation == '26_4':
        constants = ['OIT_NUMBER_OF_DEPTH_BINS=8', 'OIT_TRANSMITTANCE_TARGET_COUNT=2']
        world = ['AFFECTED_BY_FOG_AND_LIGHT']
        unlit = [[], ['IS_GRAYSCALE']]
    else:
        constants = ['OIT_WAVELET_RANK=2', 'OIT_COEFF_COUNT=8', 'OIT_COEFF_ATTACHMENT_COUNT=2']
        world = []
        unlit = [['IS_GUI'], ['IS_GUI', 'IS_GRAYSCALE'], ['IS_SEE_THROUGH']]
    variants = [world, world + ['IS_GRAYSCALE'], *unlit]
    for mode in ['OIT_ACCUMULATE', 'OIT_DEPTH_BOUNDS', 'OIT_TRANSMITTANCE']:
        flags = [] if mode == 'OIT_ACCUMULATE' else ['OIT_ALPHA_ONLY']
        variants.append(world + ['OIT', mode] + flags + constants)
    for fixture in ['glyph-minimap', 'glyph-minimap-3defs']:
        folder = build / 'composed-shaders' / ('tunacan-' + fixture) / ('V' + generation)
        overlay = build / 'minimap-pack' / fixture / ('glyph_' + generation)
        for flags in variants:
            def stage(ext):
                output = subprocess.check_output([
                    'java', '--enable-native-access=ALL-UNNAMED', 'ReflectVariants', jar,
                    overlay, folder / ('text.' + ext), ext, *flags], text=True)
                assert output.startswith('OK '), output
                return dict(line.split(': ', 1) for line in output.splitlines()[1:])
            vertex, fragment = stage('vsh'), stage('fsh')
            assert vertex['stage_output'] == fragment['stage_input'], (vertex, fragment)
            assert ('Sampler2' in vertex['sampled_image']) == (flags not in unlit), vertex
            assert 'Sampler0' in fragment['sampled_image']
            print(version, fixture, flags or 'default', 'matched', flush=True)


if len(sys.argv) < 2:
    raise SystemExit(__doc__)
for arg in sys.argv[1:]:
    verify(arg)
