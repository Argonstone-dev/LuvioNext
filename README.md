# Luvio Next

Luvio Next (`com.argon.luvionxt`) is a rebuild of [Luvio](https://github.com/Argonstone-dev/Luvio) on the current
[ReChord](https://github.com/dabestakoh/ReChord) base, which is itself a fork of
[BitChord](https://github.com/kushagrasinghx/BitChord) by Kushagra Singh and contributors.

## What is different from ReChord

- **Package / app id:** `com.argon.luvionxt` (preview: `com.argon.luvionxt.preview`, TV: `com.argon.luvionxt.tv`).
- **Icons and logo:** Luvio's.
- **Monochrome source** (off until enabled on the sources screen), ported from Luvio and rewritten for
  Monochrome's conductor v2 API:
  - search: `conductor.monochrome.st/catalog/search/tracks`
  - audio: `/v2/play/{id}?q=lossless` → short-lived link, first bytes checked as FLAC, outcome reported to
    `/v2/report/{rid}`, another link asked for with `failed={rid}` (max 3 tries)
  - session: Cloudflare Turnstile check in a WebView (silent when Cloudflare passes it, a small card at the top of
    the screen when it needs a tap), token traded at `/session`, session sent as `s`, renewed before it ends
  - every request identifies itself as `LuvioNext/v<version>`, as Monochrome asks of apps that use it
  - a circuit breaker (`MonochromeGate`) leaves Monochrome alone after a 429, honouring `Retry-After`

Nothing else from Luvio (Tidal/Qobuz broker, Last.fm scrobbling, addon auth) was carried over.

## Build

Same as ReChord: `./gradlew :app:assembleRelease` with an Android SDK, or the GitHub Actions workflows in
`.github/workflows`.

## Credits and license

GPL-3.0, see `LICENSE` and `NOTICE`. All original credit for the architecture belongs to BitChord's author and
contributors, and to ReChord's maintainer for the base this is built on. The Monochrome session flow follows
Monochrome's own site; Mochy Music was used as a reference for how other apps talk to it.
