# Concord — project map

Concord is a music client for Android. It keeps Mochy Music's look, layout and features and takes
its Apple Music mechanics — endpoints, call order, caching, failure codes — from the Cider reference
notes, so it behaves like Apple Music's web player.

Short history, so the naming makes sense:

- **Mochy Music** (`realidkroo`, GPL-3.0) — the app Concord forked. Its UI, modules and player are
  what Concord uses.
- **Mocha** — an earlier fork that tried to bolt Apple Music sync onto Mochy. Abandoned because it
  got too tangled.
- **Concord** — this project. Started clean from Mochy, with the Apple side redesigned around what
  Cider actually does.

Current version: **0.1.1** (`versionCode 2`).

---

## 1. Where everything lives

The repo is a monorepo so the Android app, the Rust evaluation and a future desktop build can share
one history.

| Path | What it is | In git? |
|---|---|---|
| `concord-mobile/` | The Android app. A complete Gradle root: `app/`, `modules/`, `providers/`, `fastlane/`, `gradlew`. | yes |
| `concord-rust/` | Empty but for a README. Holds the Rust decision criteria until there is a decision. | yes |
| `concord-desktop/` | Empty but for a README. Waits on the Rust verdict. | yes |
| `docs/` | The published docs site **plus** local-only research notes. See §3. | partly |
| `assets/` | Discord presence art. Must stay at the repo root (see below). | yes |
| `reference/mochy/` | A read-only clone of upstream Mochy, kept to compare behaviour and lift upstream fixes by hand. Has its own `.git`; never part of this repo. Update with `cd reference/mochy && git pull --ff-only`. | no |
| `reference/mochy-desktop/` | A read-only clone of the Rust/Tauri Mochy desktop port (`alpha-1.0.0`), kept as the starting reference for `concord-desktop`. Has its own `.git`. | no |
| `.github/workflows/` | CI. `build.yml`, `build_pr.yml`, `pages.yml`, `stale.yml`. | yes |
| Root `*.md` | `PROJECT_INFO.md` (this map), `UPSTREAM.md` (what upstream Mochy added since the fork), `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`, plus the credit and rule files. | yes |

`assets/` cannot move: `PresenceImages.kt` fetches
`raw.githubusercontent.com/aethux/Concord-Music/main/assets/discord/v1`, so that exact path is live
in shipped builds.

---

## 2. concord-mobile

### Build

```bash
cd concord-mobile
./gradlew :app:compileArm64FossDebugKotlin   # the quick check before saying a change works
./gradlew assembleUniversalFossDebug         # what the PR workflow builds
./gradlew installDebug
```

`local.properties` (SDK path plus LastFM/Discord keys) is git-ignored and must be created by hand on
a fresh clone — those keys are needed for a full build.

### Shape

| Item | Value |
|---|---|
| Application ID | `com.concord.player` |
| Kotlin namespace | `com.mochyy.mochymusic` (kept deliberately, see `app/build.gradle.kts`) |
| Code | `concord-mobile/app/src/main/kotlin/com/mochyy/mochymusic/` |
| Source sets | `main`, `debug`, `foss`, `gms`, `fdroid`, `test`, `androidTest` |
| SDK | compile 37, min 24, target 37 |
| Kotlin / Compose / AGP | 2.3.10 / 1.10.2 / 9.0.0 |

**Modules** (`concord-mobile/modules/`, built into the app): `api` (the contract every module is
written against), `bridge` (loads a module that brings its own code as a zip), `applemusic`,
`monochrome`, `jiosaavn`.

**Providers** (`concord-mobile/providers/`, one Gradle module each): `applecanvas`, `artistvideo`,
`betterlyrics`, `canvas`, `directlyrics`, `genius`, `innertube`, `kugou`, `lastfm`, `lrclib`,
`musixmatch`, `paxsenixlyrics`, `shazamkit`, `simpmusic`, `wikipedia`, `youlyplus`.

Note that `providers/innertube` and similar are other people's work and keep their own credit —
Mochy's credit does not go inside them.

---

## 3. docs

The site is published by `pages.yml` from `docs/`. `.gitignore` publishes only the site and ignores
the research notes, which matches how they were kept before the move.

**Published:** `index.html`, `assets/`, `wiki/`, `modules/`, `agents/`

**Local only** (on disk, not in git):

| Folder | What's in it |
|---|---|
| `docs/engine/cider/` | The Cider reference: API shapes, engine methods, play reporting, smart playlists, sorting, uploads, fixtures, harness. Start at `cider/README.md`, then `cider/AUDIT.md` to see what was actually run against a real account versus only read. |
| `docs/engine/` | `apple-endpoints-audit.md`, `cider-endpoints.md`, `cider-features.md`, `engine-port.md`, `cider-probe.md`, and the probe scripts in `tools/`. |
| `docs/mobile/` | `apple-pages.md`, `apple-surface.md`, `apple-load-model.md`, `menu-inventory.md`, `playlist-features.md`, `screenshots/`. |
| `docs/planning/` | `STATE.md`, `PLAN.md`, `IDEA.md`. |
| `docs/prompts/` | Prompt templates for agent work. |

`docs/mobile/QA-2026-11-27.md` and `docs/planning/README.md` are tracked; the rest of those folders
is not.

**The rule, in one line:** if it is the app, the published site, the Discord art, or project
paperwork, it goes in the repo. If it is research notes, keys, a keystore, a local tracker entry or a
build artefact, it stays local. The full table is in
[CONTRIBUTING.md § What belongs in the repo](CONTRIBUTING.md#what-belongs-in-the-repo-and-what-stays-local),
and `.gitignore` is the enforcement.

**Cider is not open source.** Those notes record observed behaviour and request shapes. No Cider
code, bundle, asset, string or theme goes into Concord — re-implement it, and probe when unsure.

---

## 4. Rules and context files

| File | Purpose |
|---|---|
| `AGENTS.md` | Hard rules for any AI touching this repo: keep Mochy's credit, no paywalls, explain in plain words, check the build before claiming success, hands off signing/version/app ID/CI/translations/db schema without a yes. |
| `CLAUDE.md` | Coding conventions and workflow notes. |
| `GEMINI.md` | Same body of guidance for Gemini-based tools. |
| `docs/agents/domain.md`, `docs/agents/issue-tracker.md` | Domain vocabulary and the `.scratch/` issue tracker the agent skills read first. |
| `.scratch/` | Local markdown issue tracker and specs. Git-ignored. |

The published `AGENTS.md` and `CLAUDE.md` at the root are intentionally public so every fork's AI
reads them.

---

## 5. Releases

Dates are the tag dates from git, not estimates.

| Release | Tag | Date |
|---|---|---|
| Concord 0.1.1 | `concord-0.1.1` | 2026-11-29 |
| Concord 0.1.0 | `concord-0.1.0` | 2026-11-28 |
| Mochy 8.4.6 | `mochy-8.4.6` | 2026-11-23 |
| Mochy 8.4.5 | `mochy-8.4.5` | 2026-11-21 |
| Mochy 8.4.4 | `mochy-8.4.4` | 2026-11-21 |
| Mochy 8.4.3 | `mochy-8.4.3` | 2026-11-20 |
| Mochy 8.4.2.2 | `mochy-8.4.2.2` | 2026-11-19 |
| Mochy 8.4.2.1 | `mochy-8.4.2.1` | 2026-11-19 |
| Mochy 8.4.2 | `Mochy-8.4.2` | 2026-11-16 |
| Mochy 8.4.1 | `mochy-8.4.1` | 2026-11-14 |
| Mochy 8.4.0 | `mochy-8.4.0` | 2026-11-12 |
| Mochy 8.3.2 | `Mochy-8.3.2` | 2026-11-03 |
| Mochy 8.3.1 | `Mochy-8.3.1` | 2026-11-01 |
| Mochy 8.3.0 | `mochy-8.3.0` | 2026-11-01 |
| Mochy 8.2.1 | `Mochy-8.2.1` | 2026-10-27 |
| Musicfy 8.1.1 | `musicfy-8.1.1` | 2026-10-25 |
| Musicfy 8.1.0 | `musicfy-8.1.0` | 2026-10-19 |
| Musicfy 8.0.0 | `musicfy-8.0.0` | 2026-10-14 |

---

## 6. Feature map

Each row is a shipped behaviour, the commit that landed it, and where it is written up. Where no
document exists, `git log` is the only record.

| Feature | Commit | Where it's documented |
|---|---|---|
| Home and Browse pages | `d320f7f7` | `docs/mobile/apple-pages.md` |
| Apple Music session re-check | `d320f7f7` | `docs/mobile/apple-pages.md` |
| Video player knows its song | `ee75e053` | `docs/mobile/apple-pages.md` |
| Stop video releases the session | `1c862c5b` | `docs/mobile/apple-pages.md` |
| Video picker plays what it picks | `f2b2b902`, `63f5bded` | `docs/mobile/apple-pages.md` |
| Video row for every song | `e9ac4b50` | `docs/mobile/apple-pages.md` |
| `AM_` rows are Apple songs | `565245dc` | commit only |
| Add sets the row's source | `ee44f0a0` | commit only |
| Real library membership | `4898501d` | `docs/planning/STATE.md` |
| Discord secret and scopes | `b70aa7b0` | commit only |
| Release keystore stays out | `a5f54650` | `.gitignore` |
| Updater | `24ed39d5` | `concord-mobile/build.gradle.kts` |
| Widget dashboard | `e6468a3f` | commit only |
| Widget player transport | `85c78088` | `docs/mobile/QA-2026-11-27.md` |
| Apple artist heart | `85c78088` | `docs/mobile/QA-2026-11-27.md` |

---

## 7. Open items

1. **Rust** — evaluation only, no code. `concord-rust/README.md` lists what to measure. The short
   version: a network-bound Compose app probably is not losing time to the JVM, so the baseline
   numbers decide whether anything gets ported, and playback stays in Media3 either way. Before
   writing anything, read `reference/mochy-desktop/` — a working Tauri + Rust port exists.
2. **Desktop** — waits on §7.1. `concord-desktop/README.md` keeps the two candidates written down.
3. **CI** — the workflows now run from `concord-mobile`. Watch the first run: `gradle/actions/setup-gradle`
   looks for the wrapper at the repo root, so caching may be skipped; the build itself is unaffected.
4. **Branches** — the 17 remote `feature/*` branches were created against the old layout. Rebasing them
   onto the monorepo `main` will conflict on every moved file; land or park them before rebasing.
5. **Upstream backlog** — `UPSTREAM.md` lists what Mochy added since the 8.2.1 fork point and
   whether Concord has it. It is a checklist to work through, not a merge plan.
6. **The Cider reference is local-only.** `AGENTS.md` points at `docs/engine/cider/`, which a fresh
   clone will not have. That was already true before the monorepo move.

---

## 8. Credits

- **Mochy Music** by realidkroo — https://github.com/realidkroo/mochy-music — GPL-3.0. Mochy is itself
  a fork of ViviMusic, built on Metrolist; those credits stay too.
- **Cider** — the Apple Music behaviour reference. Observed behaviour only, no code copied.
- **Providers and libraries** — each keeps its own credit; see `README.md` and `CREDITS.md`.

Forking and renaming are welcome. Passing Mochy's work off as made from scratch is not.
