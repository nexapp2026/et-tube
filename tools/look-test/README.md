Checks of the look, run on the PC (not in the cloud). Both need playwright-core (Edge, headless, no sound);
its folder is taken from PLAYWRIGHT_CORE, or from the E.T-Iptv project on this PC.

- `node tools/look-test/home-sizes.js` - the real pages in `site/`: the home page on seven screens (car, phones,
  tablet: nothing slides, the three cards in one row, names fit, right number of channels), and the channels page
  (a touch opens the player, back closes it, the filter pills filter). Ends with ALL GOOD or the list of fails.
- `node tools/look-test/youtube-full.js [videoId]` - the live m.youtube.com with the app's own rules and page script
  (taken straight out of MainActivity.kt): full screen on a phone held upright and then turned, and on the car's
  wide screen. In full screen every box of the player must be as big as the screen; back on the page the player is
  48px shorter than the screen. Two page loads of YouTube per run: do not loop it.

The pictures go to the temp folder printed at the end.
