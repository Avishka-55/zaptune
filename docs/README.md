# ZapTune Website

Official product website for **[ZapTune](https://github.com/Avishka-55/zaptune)** — a 100% on-device Android media downloader (1,750+ sites), native ad-free YouTube client, offline Music Player with 26+ formats & live synced lyrics, and 60fps WhatsApp Status saver.

## Structure

- [`index.html`](./index.html) — Main product landing page with interactive app preview, feature explorer, platform/format directory, architecture overview, download hub (`v1.6.3` APK + SHA-256 + QR), install/build guide, and FAQ.
- [`privacy.html`](./privacy.html) — Privacy Policy page matching ZapTune's zero-collection policy.
- [`404.html`](./404.html) — Custom not-found page.
- [`styles/main.css`](./styles/main.css) — Design system and responsive styles.
- [`scripts/app.js`](./scripts/app.js) — Interactive preview carousel, screenshot lightbox, search/filter, accordion, QR code rendering, live GitHub latest release APK resolver, and live screenshot sync from `Avishka-55/zaptune`.
- [`assets/icons/`](./assets/icons) — Official brand icons and favicon sourced from `Avishka-55/zaptune` (while screenshots and the hero banner are referenced directly from `https://raw.githubusercontent.com/Avishka-55/zaptune/main/screenshots/` so updating screenshots in the main repo automatically updates this website).

## Local Preview

This is a zero-build static site ready for GitHub Pages (`main` branch root) or any static web server:

```bash
python3 -m http.server 8080
```

Then open `http://localhost:8080`.
