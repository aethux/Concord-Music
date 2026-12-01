# Contributing to Concord

Concord is a fork of [Mochy Music](https://github.com/realidkroo/mochy-music) (GPL-3.0) that keeps
Mochy's UI and takes its Apple Music behaviour from the Cider reference notes. If your change touches
Apple Music, read `docs/engine/cider/` first — but that folder is local-only, so on a fresh clone you
only have what the code shows you.

Anyone is welcome, whether or not you write Kotlin for a living. Ask in an issue before starting
anything large.

## Build it

```bash
git clone https://github.com/aethux/Concord-Music.git
cd Concord-Music/concord-mobile
./gradlew :app:compileArm64FossDebugKotlin
```

Before a change can be called working, that command has to pass. For a runnable app:

```bash
./gradlew assembleUniversalFossDebug
./gradlew installDebug
```

### local.properties

It is not in git, and a full build needs one. Create `concord-mobile/local.properties`:

```properties
sdk.dir=/path/to/Android/Sdk
LASTFM_API_KEY=...
LASTFM_SECRET=...
DISCORD_CLIENT_ID=...
DISCORD_CLIENT_SECRET=...
```

The release and CI builds also read `LIBREFM_API_KEY`, `LIBREFM_SECRET`, `DROPBOX_APP_KEY` and
`ONEDRIVE_CLIENT_ID` from the environment. Without them the app still compiles; the matching
features just have nothing to talk to.

## What belongs in the repo, and what stays local

This matters more here than in most projects, because the reference notes are local-only on purpose.

**In git — this is the project:**

| Path | Why |
|---|---|
| `concord-mobile/` | All app code, Gradle files, modules, providers, fastlane metadata. |
| `docs/index.html`, `docs/assets/`, `docs/wiki/`, `docs/modules/`, `docs/agents/` | The published docs site (GitHub Pages). |
| `assets/discord/` | Discord fetches these from the repo at runtime. They must stay at this exact path. |
| `AGENTS.md`, `CLAUDE.md`, `GEMINI.md`, `README.md`, `CREDITS.md`, `LICENSE` | Rules and credit. Never remove Mochy's credit. |
| `PROJECT_INFO.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md` | Project paperwork. |
| `docs/mobile/QA-2026-11-27.md`, `docs/planning/README.md` | Tracked exceptions inside local-only folders. |
| `.github/workflows/` | CI. |

**Never in git — local working material:**

| Path | Why |
|---|---|
| `docs/engine/` | The Cider reference and probe notes. Observed behaviour, kept out of the public repo. |
| `docs/mobile/` (except the QA file), `docs/planning/` (except the README), `docs/prompts/` | Working notes. |
| `concord-mobile/local.properties` | Your SDK path and API keys. |
| Keystores (`*.keystore`, `concord-mobile/app/keystore/`) | Signing material. |
| `.scratch/` | Local issue tracker and specs. |
| `reference/mochy/` | Upstream Mochy cloned for comparison. Its own git repo; keep it out of this one. |
| `reference/mochy-desktop/` | The Rust/Tauri Mochy desktop port, cloned for reference. Its own git repo too. |
| `build/`, `.gradle/`, `.kotlin/`, `*.apk`, `*.so`, `*.bin` | Generated. |

If you are unsure, `git status --ignored` shows what git is deliberately not taking. Do not
`git add -f` anything from the local list.

## Where code goes

- `concord-mobile/app/src/main/kotlin/com/mochyy/mochymusic/` — the app. The Kotlin namespace is kept
  from Mochy on purpose; the application ID is `com.concord.player`.
- `concord-mobile/modules/` — code built into the app. `api` is the contract every module is written
  against; `bridge` loads a module that ships its own code as a zip.
- `concord-mobile/providers/` — one module per external service. Code that came from another project
  keeps that project's credit.

## Before you open a pull request

1. `./gradlew :app:compileArm64FossDebugKotlin` passes.
2. `./gradlew :app:lintUniversalFossDebug` is no worse than before.
3. You tested on a phone, and you say which one in the PR.
4. You did not touch the version number, signing, the application ID, CI workflows, translations
   (`values-*/`) or the database schema without saying why first.
5. No secret, key or `local.properties` content is in the diff.
6. If AI helped, say so plainly, and say what was tested and what was not.

## Commit messages

Short subject in the form `area: what changed`, written as a sentence in plain words, then a body
that explains why if it is not obvious. Existing history is the style guide:

```
apple: an add sets the row's source, so it shows in the library at once
video: Stop video releases the video session
```

## House rules

Concord is free and stays free. No paywalls, no ads, no premium tier. Keep Mochy's credit in place,
including in the README, the About screen and the store description. These come from `AGENTS.md` and
they are not negotiable.
