import json
from pathlib import Path
from xml.etree import ElementTree as ET

root = Path(__file__).resolve().parents[1]
for file in (root / 'FCL/src/main/assets/controllers').glob('*.json'):
    preset = json.loads(file.read_text())
    assert preset['id'] == file.stem
    assert preset['controllerVersion'] == 21
    known_styles = {x['name'] for x in preset['buttonStyles']}
    ids = []
    keys = []
    for group in preset['viewGroups']:
        for button in group['viewData']['buttonList']:
            ids.append(button['id'])
            assert button['style'] in known_styles
            assert 0 <= button['baseInfo']['xPosition'] <= 1000
            assert 0 <= button['baseInfo']['yPosition'] <= 1000
            keys.extend(button['event']['pressEvent']['outputKeycodes'])
    assert len(set(ids)) == len(ids)
    assert all(code in keys for code in [1000, 1002, 57, 18, 20, 1])
    direction = preset['viewGroups'][0]['viewData']['directionList'][0]['event']
    assert direction['upKeycode'] == [17] and direction['downKeycode'] == [31]
    if file.stem in ['4d41504c','4d4a354c']: assert preset['directionStyles'][0]['styleType'] == 'ROCKER'
    if file.stem in ['4d415044','4d4a3544']: assert preset['directionStyles'][0]['styleType'] == 'BUTTON'
manifest = ET.parse(root / 'FCL/src/main/AndroidManifest.xml')
ns = '{http://schemas.android.com/apk/res/android}'
launchers = []
for activity in manifest.findall('.//activity'):
    if any(c.get(ns + 'name') == 'android.intent.category.LAUNCHER' for c in activity.findall('.//category')):
        launchers.append(activity.get(ns + 'name'))
assert launchers == ['com.maplecraft.MapleHomeActivity']
print('PASS: complete touch layouts, unique buttons, movement/attack/use mappings, positions and custom launcher entrypoint.')
