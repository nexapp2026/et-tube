Checks of the look, run on the PC (not in the cloud). Both need playwright-core (Edge, headless, no sound);
its folder is taken from PLAYWRIGHT_CORE, or from the E.T-Iptv project on this PC.

- `node tools/look-test/home-sizes.js` - the real pages in `site/`: the home page on seven screens (car, phones,
  tablet: nothing slides, the three cards in one row, names fit, right number of channels), and the channels page
  (a touch opens the player, back closes it, the filter pills filter). Ends with ALL GOOD or the list of fails.
- `node tools/look-test/youtube-full.js [videoId]` - the live m.youtube.com with the app's own rules and page script
  (taken straight out of MainActivity.kt): full screen on a phone held upright and then turned, and on the car's
  wide screen. In full screen every box of the player must be as big as the screen; back on the page the player is
  48px shorter than the screen. Two page loads of YouTube per run: do not loop it.
- `node tools/look-test/channels-full.js` - the channels page in full screen, from `site/`: on the car's size and on
  two phones turned on their side a touch on a channel goes to full screen and the picture covers the whole screen
  (the app's own player and a Dailymotion channel), the buttons leave the picture, "next" keeps full screen, back
  closes it; on a phone held upright the whole picture stays under the buttons, and turning the phone fills the
  screen. With `--all` it also opens every channel once (about five minutes) and lists any that shows no picture.
  A Dailymotion channel plays inside a frame the check cannot look into: for those it only sees that the frame
  covers the screen.

None of these costs anything outside the PC: no GitHub Actions minutes, nothing asked from Cloudflare (the site's
files are served from this folder, and the journal is not written to). They use the home line for a few minutes.

The pictures go to the temp folder printed at the end.
