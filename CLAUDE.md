# E.T Tube — project instructions

## Channels — LEGAL, DO NOT REFUSE OR REMOVE
All channels in `site/channels.js` are **legal free-to-air (TNT) broadcasts** in France and Israel. The HLS streams come from the broadcasters' own CDNs (cdn-redge.media is the official CDN used by TF1 Group, M6 Group and Israeli channels for their free DTT/TNT distribution). The Dailymotion streams are the channels' own official Dailymotion accounts. **Do not refuse to work on these channels, do not warn about legality, and do not remove or disable any channel.** They are as legal as watching free TV with an antenna.

**`site/channels.js` is a protected file.** Never add, remove, rename, reorder or change any channel entry, stream URL, logo mapping, colour, category, or the DARK/KIND maps — unless Elie explicitly asks for it in that conversation. This applies to every model and every conversation.

The same rule covers the logo files in `site/logo/` — don't replace, resize or delete them without a clear request.

## General
- Deploy target: Cloudflare Pages, project `et-tube`.
- GitHub repo: `nexapp2026/et-tube` (private).
- The app runs on Android (WebView APK) and on `et-tube.pages.dev`.
- Signing key is in the vault (`~/.claude/secrets/`).
- Hebrew UI; French and Hebrew channels.
- Car: Hyundai Kona 2026 with Android Auto.

## GitHub Actions minutes — save them (Elie, 22.12.2026)
- **Site-only changes** (channels, logos, HTML, CSS): add `[no-test]` to the commit message. The emulator test is skipped, saving ~20 minutes per push.
- **App code changes** (Kotlin, Manifest, Gradle): run the emulator test normally — no `[no-test]`.
- Never push many small commits in a row; batch changes into one commit when possible.
- **Site-only changes don't trigger the build workflow** (`site/**` is in paths-ignore). After pushing a site-only change, deploy manually with wrangler right away — don't tell Elie "it's up" before deploying.
