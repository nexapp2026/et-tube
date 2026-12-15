#!/usr/bin/env python3
"""Small helpers to drive the emulated phone's screen from the lab script.

  ui.py dump NAME            save screenshot + layout as lab/NAME.*, print the visible texts
  ui.py tap REGEX            tap the first element whose text or description matches
  ui.py scrolltap REGEX [N]  scroll down up to N times until it can be tapped
"""
import re
import subprocess
import sys
import time
import html

import os

LAB = os.environ.get('UI_DIR', 'lab')


def sh(*args, binary=False):
    out = subprocess.run(args, capture_output=True).stdout
    return out if binary else out.decode('utf-8', 'ignore')


def layout():
    sh('adb', 'shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    return sh('adb', 'exec-out', 'cat', '/sdcard/ui.xml')


def nodes(xml):
    out = []
    for m in re.finditer(r'<node ([^>]*?)/?>', xml):
        a = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
        b = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', a.get('bounds', ''))
        if not b:
            continue
        x1, y1, x2, y2 = map(int, b.groups())
        label = html.unescape(a.get('text') or a.get('content-desc') or '').strip()
        out.append({'label': label, 'x': (x1 + x2) // 2, 'y': (y1 + y2) // 2,
                    'checked': a.get('checked'), 'pkg': a.get('package', ''),
                    'cls': a.get('class', '')})
    return out


def dump(name):
    xml = layout()
    open(f'{LAB}/{name}.xml', 'w', encoding='utf-8').write(xml)
    open(f'{LAB}/{name}.png', 'wb').write(sh('adb', 'exec-out', 'screencap', '-p', binary=True))
    ns = [n for n in nodes(xml) if n['label']]
    pkgs = sorted({n['pkg'] for n in ns})
    print(f'  [{name}] {pkgs}')
    for n in ns[:45]:
        mark = '' if n['checked'] in (None, 'false') else ' [x]'
        print(f"  | {n['label'][:90]}{mark}")


def tap(pattern, cls=''):
    rx = re.compile(pattern, re.I)
    for n in nodes(layout()):
        if n['label'] and rx.search(n['label']) and cls in n['cls']:
            sh('adb', 'shell', 'input', 'tap', str(n['x']), str(n['y']))
            print(f"  tapped: {n['label'][:60]}")
            return True
    return False


def scrolltap(pattern, tries=8):
    for _ in range(tries):
        if tap(pattern):
            return True
        sh('adb', 'shell', 'input', 'swipe', '540', '1700', '540', '700', '300')
        time.sleep(1.2)
    return False


if __name__ == '__main__':
    cmd = sys.argv[1]
    if cmd == 'dump':
        dump(sys.argv[2])
        sys.exit(0)
    if cmd == 'tap':
        sys.exit(0 if tap(sys.argv[2]) else 1)
    if cmd == 'tapclass':
        sys.exit(0 if tap(sys.argv[2], sys.argv[3]) else 1)
    if cmd == 'scrolltap':
        sys.exit(0 if scrolltap(sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 8) else 1)
