Checks on the real m.youtube.com, run on the PC only (no cloud, no Cloudflare). `P` = path to playwright-core (E.T-Iptv/node_modules).
- `node run.js P none,app 1`: time from the tap on a video in a list to a moving picture (`none` = site untouched, `app` = the app's page script). `V=1` details, `TAPS=6`, `WORDS=a,b`.
- `node flows.js P`: next / previous buttons, full screen, playlist. `KT=<other MainActivity.kt>` to compare with an older version.
- `node seek.js P app|none`: jumping inside a video. In this test browser far jumps hang on the untouched site too, so it only serves to compare.

17.12.2026: old 5 to 25 s (YouTube holds the video back for the length of the removed advert), new about 1.1 s (24 taps of 24, worst 2.5 s).
