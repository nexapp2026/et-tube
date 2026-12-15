Checks of the live player on a weak line (run on the PC, not in the cloud).
1. Serve `site/` on port 8799: `python -m http.server 8799 -d site`
2. In `net.js` replace `__N__` (channels, e.g. `[["Euronews"],["i24NEWS","ltr"]]`), `__P__` (`live.html`), `__K__` (kbps, 0 = full speed), `__H__` (seconds without any line), `__S__` (length in seconds).
3. `node run.js <path to playwright-core> net.js` (Dailymotion channels: `dm.js`)
Four channels at a time at most, or the home line itself becomes the bottleneck.
