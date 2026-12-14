#!/usr/bin/env python3
"""Finds a small picture (a button, an icon) inside a screenshot of the car screen.

    find.py <screenshot.png> <template.png> [min_score]

Prints "x y score" (the centre of the best match, in screenshot pixels) and exits 0 when the best
match scores at least min_score (default 0.8); exits 1 otherwise. Used by the Android Auto lab so the
taps land on the right spot whatever the size of the car screen.
"""
import sys

import cv2


def main():
    shot = cv2.imread(sys.argv[1], cv2.IMREAD_GRAYSCALE)
    tpl = cv2.imread(sys.argv[2], cv2.IMREAD_GRAYSCALE)
    need = float(sys.argv[3]) if len(sys.argv) > 3 else 0.8
    if shot is None or tpl is None:
        print("0 0 0")
        return 1
    res = cv2.matchTemplate(shot, tpl, cv2.TM_CCOEFF_NORMED)
    _, best, _, (x, y) = cv2.minMaxLoc(res)
    h, w = tpl.shape
    print(f"{x + w // 2} {y + h // 2} {best:.2f}")
    return 0 if best >= need else 1


if __name__ == "__main__":
    sys.exit(main())
