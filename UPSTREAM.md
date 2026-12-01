# Upstream Mochy — what Concord has not taken

Concord forked Mochy at 8.2.1. Upstream kept moving; the reference clone in `reference/mochy/` is
currently at `fda4661f` with tags through `mochy-8.5.2`, 83 commits ahead of where this fork started.

**This is a checklist, not an audit.** The status column is a first pass, made by searching
`concord-mobile/` for the feature, not by testing it. Verify before porting, and update the row when
something lands.

## Refreshing the reference

```bash
cd reference/mochy
git pull --ff-only
git log --oneline -50 --no-decorate
```

The clone is git-ignored and has its own `.git`. Do not merge it — the monorepo layout makes that
pure conflict. Read it, and re-implement or cherry-pick by hand.

## Status key

- **absent** — searched, nothing in Concord.
- **partial** — related code exists, the upstream version does more. Check before assuming a port.
- **present** — already in Concord.

## Audio engine and playback

| Item | Upstream commit | Concord |
|---|---|---|
| Mixer engine, reverbs, loudness | `2dd95d71` | partial — loudness and reverb code exists, no mixer engine |
| Mixer pages and liveprog editor | `5f0b55d0` | absent — no `liveprog` anywhere |
| Audio effect modules | `494383e2` | absent |
| Mixit / crossmix transitions, decoder work, track videoId | `761f9208` | partial — crossmix exists |
| Crossmix that keeps tempo on phones that refuse it | `3809d749` | absent |
| More USB DACs, libusb option | `96ea175d` | partial — USB DAC handling exists |
| Autoplay off stops playlists only | `cc63155d` | absent — behaviour change, not a grep result |

## Modules, skins and UI

| Item | Upstream commit | Concord |
|---|---|---|
| Module store: top picks and updates | `7b61dc39` | absent — the one "module store" hit is unrelated |
| Module sheets, custom lyrics/queue pages, live surface fullscreen, skin updates | `713f6d10` | partial |
| Skin surfaces handed over by modules and drawn in the player | `b479e9a6`, `c33c9fd3`, `ddbef8f8`, `330db76c`, `88b7dfe4` | partial — skin code exists, this surface flow is new |
| Animated font card and multi-role customizer | `174a3115` | absent — `FontPicker` is gone upstream, not in Concord either |
| New onboarding without the modulepack | `3ba8c0ab` | absent |
| Android 7–12 GLES 3.0 AGSL transpiler, dual-kawase fallback | `9677999e` | partial — `agsl`/`gles` code exists, the transpiler is new |
| Settings search | `a989981d` | present |

## Lyrics

| Item | Upstream commit | Concord |
|---|---|---|
| Lyrics on the island | `e49ffa98` | partial |
| Lyrics in the notification | `984ba8ca` | absent |
| Lyrics stay sharp while scrolling | `2b429e5f` | absent — a performance change, check the current behaviour |
| Romaji for words the dictionary does not know | `6a82dbd9` | partial — two `romaji` hits |

## Library, stats and social

| Item | Upstream commit | Concord |
|---|---|---|
| Offline search plays from the phone | `4c69a6dc` | partial |
| Playlist order and pinned covers | `2c85d9c1` | partial |
| Stats count only what was heard | `a4073556` | absent |
| Profiles and the profile sheet ("who's listening") | `d14d304c` and friends | absent |
| New recap from BYOS, one story, working sharing | `297b8f71`, `51b2ec52`, `7ebe9d0b` | partial — recap code exists |
| Spotify sign-in and import fixes | `470861f2` | present |
| ListenBrainz scrobbling | `c1f4d258` | absent |

## Connectivity

| Item | Upstream commit | Note |
|---|---|---|
| Remote volume | `184e50c7` | absent |
| Mochy Link (local device discovery and pairing) | — | absent in mobile: no `mdns` at all. Fully implemented in Mochy-Desktop, see below |

## Security

Upstream spent several commits hardening modules. Concord has none of this and has not been
audited for it.

| Item | Upstream commit | Concord |
|---|---|---|
| Sandbox module HTTP, streams, paths, storage and classloaders | `45aceb7a` | absent |
| Harden module art / metadata / release URLs, add security tests | `34238ec1` | absent |
| Locking down HTTP, secrets and updates | `922d11a1` | partial |

## Packaging

| Item | Upstream commit | Concord |
|---|---|---|
| Version 10 migration sheet | `2026fa04` | absent — Concord is on its own 0.1.x line |
| Updater knows Mochy 10 | — | absent by design |
| Old app id and debug key for 8.5.1 | — | not applicable |

---

# Mochy Desktop

`reference/mochy-desktop/` — https://github.com/ryukeicii/Mochy-Desktop, tag `alpha-1.0.0`.

**What it is:** Tauri v2 + Rust backend + plain HTML/CSS/JS front end. Roughly 11,000 lines of Rust,
GPL-3.0, about 850 KB of source. It is a working, released desktop port of Mochy — and it is
YouTube Music / InnerTube based, not Apple Music.

What the Rust side actually does:

- Tauri v2 shell, a Tokio local streaming proxy, `reqwest` for InnerTube and lyrics calls.
- Mochy Link: `mdns-sd` + `if-addrs` discovery, `ring` ECDH/HMAC for pairing and signed requests —
  the phone and desktop find each other and control each other on the local network.
- Local library from a synced mobile snapshot, read with `rusqlite`.
- `lofty` for local file metadata and artwork, `image` for cover palettes.
- Lyrics from Better Lyrics, YouLyPlus, PaxSenix, SimpMusic and LRCLIB, with a TTML parser
  (`roxmltree`).
- AutoEq parametric EQ profiles.

**Why it matters for Concord:**

1. It settles the *shape* of `concord-desktop` — Tauri v2 + a Rust core + a web UI is a proven route
   for this exact family of apps, not a guess.
2. Its licence is GPL-3.0, the same as Concord, so code can be reused with credit rather than only
   read. The README credits Mochy, AutoEq, Inter and every lyrics provider; follow that example.
3. It does **not** solve Concord's hard part. Mochy is YouTube Music; Concord is Apple Music. Desktop
   playback and Apple auth still need the MusicKit-in-webview approach Cider uses, and that is new
   work either way.
4. Mochy Link is worth stealing as an idea: Concord has no desktop control path, and the Rust
   implementation is right there under `src-tauri/src/`.

Read before writing any `concord-rust` code: `src-tauri/Cargo.toml` for the dependency set,
`src-tauri/src/main.rs` for the Tauri command surface, and `src-tauri/src/` for the link and library
code.
