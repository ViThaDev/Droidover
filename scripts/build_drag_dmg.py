#!/usr/bin/env python3
"""Build the reference-style app-to-Applications DMG (requires dmgbuild)."""
from pathlib import Path
import hashlib
import json
import shutil
import subprocess
import tempfile
import dmgbuild

repo = Path(__file__).resolve().parent.parent
version = (repo / 'VERSION').read_text().strip()
app = repo / 'build/Droidover.app'
support = repo / 'build/Mac.apk-Installer.pkg'
output = repo / 'build/dist' / ('Droidover-' + version + '.dmg')
output.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(prefix='droidover-drag-dmg-') as temporary:
    work = Path(temporary)
    staged = work / 'Droidover.app'
    subprocess.run(['/usr/bin/ditto', str(app), str(staged)], check=True)
    setup = staged / 'Contents/Resources/Setup'
    setup.mkdir()
    shutil.copy2(support, setup / 'Droidover Account Support.pkg')
    subprocess.run(['/usr/bin/codesign', '--force', '--options', 'runtime', '--sign', '-', '--identifier', 'org.droidover.launcher', str(staged)], check=True)
    subprocess.run(['/usr/bin/codesign', '--verify', '--strict', '--deep', str(staged)], check=True)
    svg = work / 'background.svg'
    svg.write_text('''<svg xmlns="http://www.w3.org/2000/svg" width="900" height="560" viewBox="0 0 900 560">
<rect width="900" height="560" fill="#ffffff"/>
<text x="380" y="112" text-anchor="middle" fill="#17171b" font-family="Helvetica Neue, Helvetica, Arial, sans-serif" font-size="36" font-weight="700">Install Droidover</text>
<text x="380" y="157" text-anchor="middle" fill="#6e7079" font-family="Helvetica Neue, Helvetica, Arial, sans-serif" font-size="22">Drag Droidover to Applications</text>
<path d="M300 300 H460" fill="none" stroke="#8b8f99" stroke-width="5" stroke-linecap="round"/>
<path d="M438 278 L465 300 L438 322" fill="none" stroke="#8b8f99" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
</svg>''')
    subprocess.run(['/usr/bin/qlmanage', '-t', '-s', '900', '-o', str(work), str(svg)], check=True, stdout=subprocess.DEVNULL)
    background = work / 'background.svg.png'
    assert background.exists()
    evidence = repo / 'test-runs/production-2305'
    evidence.mkdir(parents=True, exist_ok=True)
    shutil.copy2(background, evidence / 'dmg-background.png')
    dmgbuild.build_dmg(str(output), 'Droidover Installer', settings={
        'files': [str(staged)], 'symlinks': {'Applications': '/Applications'},
        'format': 'UDZO', 'filesystem': 'HFS+', 'background': str(background),
        'window_rect': ((100, 100), (900, 560)), 'default_view': 'icon-view',
        'show_toolbar': False, 'show_status_bar': False, 'show_sidebar': False,
        'icon_size': 128, 'text_size': 16,
        'icon_locations': {'Droidover.app': (270, 350), 'Applications': (630, 350)},
    })
subprocess.run(['/usr/bin/hdiutil', 'verify', str(output)], check=True)
digest = hashlib.sha256(output.read_bytes()).hexdigest()
output.with_suffix('.dmg.sha256').write_text(digest + '  ' + output.name + '\n')
print(json.dumps({'dmg': str(output), 'sha256': digest, 'layout': 'app-to-Applications'}))
