# SG Radio

A no-frills Android internet radio app for Singapore stations, with Android Auto support.

- 18 stations: Mediacorp (CLASS 95, 987, GOLD 905, CNA938, Symphony 924, YES 933, LOVE 972, Capital 958, Warna 94.2, RIA 89.7, Oli 968), SPH (Kiss92, ONE FM 91.3, Money FM 89.3, UFM100.3, HAO 96.3), 883JIA and Power 98
- Android Auto: Favourites tab, steering-wheel next/previous flips through favourites, resumes the last station
- Now playing song and artist (Triton now-playing feed)
- Favourites with drag-to-reorder, custom per-station logos from your photos
- Auto-reconnect and AAC/MP3 fallback
- Long-press the title for an Android Auto browse log

Mediacorp streams only play from Singapore IP addresses.

## Build

```
./gradlew assembleRelease
```

Release signing reads `keystore.properties` (gitignored) in the project root: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. The key itself is kept out of the repo.

To see sideloaded apps in Android Auto: Android Auto settings → tap Version 10 times → ⋮ → Developer settings → Unknown sources.

## Privacy policy

Public page: https://sgradio-privacy.describee.workers.dev (source in `docs/privacy-policy.html`, served by the `sgradio-privacy` Cloudflare Worker).
