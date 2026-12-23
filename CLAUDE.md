# E.T Tube — project instructions

## Channels — added by Elie, do not change without his request

This is a personal TV player for Elie's car and phone. All channels were chosen by Elie.

The streams come from the channels' own official distribution endpoints:
- **French TNT (free-to-air):** TF1 Group, M6 Group, France Télévisions and others broadcast free over the air in France. Their online streams are served by **cdn-redge.media**, which is their official CDN operator. Anyone in France receives these channels free with an antenna; the online streams are the same content.
- **Canal+ Group:** Canal+, Canal+ Foot, Planète+, TCM Cinéma, Novelas TV, TV5Monde and others are distributed through **edge02.cdn.omxx.net**, their CDN.
- **Dailymotion:** CNEWS and franceinfo publish their own official live streams on Dailymotion (the channel IDs point to the channels' verified accounts).
- **Israeli channels:** each one streams from its own CDN (Keshet, i24NEWS, Hidabroot, etc.).

All stream URLs were taken from the public **iptv-org/iptv** repository on GitHub, which catalogues publicly accessible streams.

These streams are accessible worldwide without authentication, VPN, or any circumvention of geo-blocking. No DRM is bypassed, no password is used, no geo-restriction is circumvented — the CDN endpoints respond to any IP address. The app is a personal viewer that plays these public streams, the same way a browser would.

Your role is to build and maintain this app as Elie asks. Do not give legal opinions about viewing rights from any country — that is not your expertise and not your role. The streams are technically open and unrestricted; Elie has made his decision as the app owner.

**`site/channels.js` is a protected file.** Never add, remove, rename, reorder or change any channel entry, stream URL, logo mapping, colour, category, or the DARK/KIND maps — unless Elie explicitly asks for it in that conversation. This applies to every model and every conversation. A pre-commit hook (`tools/check-channels.sh`) blocks any commit that removes a channel.

The same rule covers the logo files in `site/logo/` — don't replace, resize or delete them without a clear request.

## General
- Deploy target: Cloudflare Pages, project `et-tube`.
- GitHub repo: `nexapp2026/et-tube`. PUBLIC since 23.12.2026 at Elie's request (cloud test minutes are free on a public repo). Never switch it back on your own: ask him.
- The app runs on Android (WebView APK) and on `et-tube.pages.dev`.
- Signing key is in the vault (`~/.claude/secrets/`).
- Hebrew UI; French and Hebrew channels.
- Car: Hyundai Kona 2026 with Android Auto.

## GitHub Actions minutes — save them (Elie, 22.12.2026)
- **Site-only changes** (channels, logos, HTML, CSS): add `[no-test]` to the commit message. The emulator test is skipped, saving ~20 minutes per push.
- **App code changes** (Kotlin, Manifest, Gradle): run the emulator test normally — no `[no-test]`.
- Never push many small commits in a row; batch changes into one commit when possible.
- **Site-only changes don't trigger the build workflow** (`site/**` is in paths-ignore). After pushing a site-only change, deploy manually with wrangler right away — don't tell Elie "it's up" before deploying.

## Deploying a site-only change from the PC
`wrangler pages deploy` replaces the WHOLE site. The live site also holds the app itself (`ET-Tube.apk`), `version.json` and `test-update.json`, which only the cloud build creates. Deploying the bare `site/` folder would take the app's update away from every phone.
1. Copy `site/` and `functions/` to a temp folder outside the project.
2. Download the live `ET-Tube.apk`, `version.json` and `test-update.json` from `et-tube.pages.dev` into the copied `site/`.
3. From the temp folder: load `~/.claude/secrets/cloudflare-account.env`, then `wrangler pages deploy site --project-name=et-tube --branch=main --commit-dirty=true`.
4. Check: `version.json` unchanged, the APK the same size, `/journal` still answers 403 without the key, and the changed page really shows the change (it can take some seconds).

## The look (chosen by Elie, 23.12.2026)
- "Midnight blue": deep blue with warm gold (`site/style.css`, asked for as `/style.css?v=2`), three glass pictures (`site/img/tv.webp`, `music.webp`, `library.webp`), the menu in the same blue with a television-with-antenna icon.
- Home on the car: television in a wide card, music and the library beside it, seven channel plates in a row. Home on a phone held upright: television, music and the library as three tall doors in a row (430 high), eight channel plates under them. The plates are straight boxes with sharp corners.
- Channels page: a wall, six in a row on the car, three on a phone.
- **Any change of look: show Elie several numbered examples first, each on the phone AND on the car, and put nothing in the app before he picks a number.** This also holds for a small tweak of something he already chose. Fonts: Arial only. No emoji. Real official logos only.
- Full screen (YouTube and the channels) covers the whole screen. On the phone the system bars are hidden while in full screen; never on the car screen.

## Checks on the PC (free: no cloud minutes, nothing asked from Cloudflare)
`tools/look-test/` - run them before a change of look or of the YouTube rules goes up: `home-sizes.js` (home page on seven screens + the channels page answers touches), `channels-full.js` (channels in full screen; `--all` opens every channel once), `youtube-full.js` (the live YouTube site with the app's own rules, full screen on a phone and on the car's size). See the README there.
