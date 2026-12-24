#!/usr/bin/env python3
"""What is on the phone's own screen now, for the cloud's test of "send to the screen" (tools/cast-phone-test.sh).

  see.py texts            every text on the screen, one a line
  see.py boxes REGEX...   where the first thing whose text matches each REGEX lies: "x1 y1 x2 y2" a line ("-" = not there);
                          "last:REGEX" takes the last such thing (the app's menu, not a word in the page)
  see.py web              where the page itself (the WebView) lies
  see.py tap REGEX        taps the first thing whose text matches, and says where

"Text" is what is written on a thing, or the name it is given for someone who does not see the screen.
Exit 0 = done, 1 = no such thing on the screen, 2 = the screen could not be read at all.
"""
import html
import re
import subprocess
import sys
import time


def sh(*args):
    try:
        return subprocess.run(args, capture_output=True, timeout=40).stdout.decode('utf-8', 'ignore')
    except subprocess.TimeoutExpired:
        return ''


def layout():
    said = ''
    for _ in range(4):
        # An old answer must never be taken for a new one.
        sh('adb', 'shell', 'rm', '-f', '/sdcard/see.xml')
        said = sh('adb', 'shell', 'uiautomator', 'dump', '/sdcard/see.xml')
        xml = sh('adb', 'exec-out', 'cat', '/sdcard/see.xml')
        if '<hierarchy' in xml:
            # The cloud's phone is slow, and its own launcher is often reported as "not responding": that window
            # covers everything. It is answered "Wait". The same window about our own app is left there, to be seen.
            stuck = next((n for n in nodes(xml) if re.search(r"isn.t responding", n['label'])), None)
            wait = next((n for n in nodes(xml) if n['label'] == 'Wait'), None)
            if stuck and wait and 'E.T Tube' not in stuck['label']:
                x1, y1, x2, y2 = wait['box']
                sh('adb', 'shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(1.5)
                continue
            return xml
        time.sleep(1)
    sys.stderr.write('the screen could not be read: ' + said.strip()[:120] + '\n')
    sys.exit(2)


def nodes(xml):
    out = []
    for m in re.finditer(r'<node ([^>]*?)/?>', xml):
        a = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
        b = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', a.get('bounds', ''))
        if not b:
            continue
        out.append({'label': html.unescape(a.get('text') or a.get('content-desc') or '').strip(),
                    'cls': a.get('class', ''), 'box': tuple(map(int, b.groups()))})
    return out


def first(ns, pattern):
    # "last:REGEX" = the last such thing instead of the first. The app's own menu comes after the page in the
    # layout, so that is how a word of the menu is told from the same word written in the page.
    last = pattern.startswith('last:')
    rx = re.compile(pattern[5:] if last else pattern)
    for n in (reversed(ns) if last else ns):
        if n['label'] and rx.search(n['label']):
            return n
    return None


if __name__ == '__main__':
    cmd = sys.argv[1] if len(sys.argv) > 1 else ''
    ns = nodes(layout())
    if cmd == 'texts':
        print('\n'.join(n['label'] for n in ns if n['label']))
    elif cmd == 'boxes':
        missing = 0
        for pattern in sys.argv[2:]:
            n = first(ns, pattern)
            missing += n is None
            print(' '.join(map(str, n['box'])) if n else '-')
        sys.exit(1 if missing else 0)
    elif cmd == 'web':
        n = next((x for x in ns if x['cls'] == 'android.webkit.WebView'), None)
        if not n:
            sys.exit(1)
        print(' '.join(map(str, n['box'])))
    elif cmd == 'tap':
        n = first(ns, sys.argv[2])
        if not n:
            sys.exit(1)
        x, y = (n['box'][0] + n['box'][2]) // 2, (n['box'][1] + n['box'][3]) // 2
        sh('adb', 'shell', 'input', 'tap', str(x), str(y))
        print('%d %d' % (x, y))
    else:
        sys.stderr.write(__doc__)
        sys.exit(2)
