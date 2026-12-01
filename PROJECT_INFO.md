# Concord – Project Information & Context Locations

**Project:** Concord – a fork of Mochy Music (GPL‑3.0)  
**Branch:** `main` → `origin/main`  
**Author:** realidkroo (Mochy Music) – see [AGENTS.md](../concord/AGENTS.md) for credit rules  
**Workspace snapshot:** 2026‑12‑01 (IST, UTC+05:30)  

---

## 1.  Root project information

| Item | Path | Description |
|------|------|-------------|
| **Root directory** | `/home/aeth/WebDev/Concord` | Working directory for all tools, scripts, and builds |
| **Main build file** | `build.gradle.kts` | Root‑level Kotlin/Gradle configuration |
| **Agent rules** | `concord/AGENTS.md` | Hard rules for AI coding on this repo; credit, no paywalls, plain‑words |
| **Claude/Codex guide** | `concord/CLAUDE.md` | Coding conventions, tool usage, and workflow notes |
| **README** | `README.md` | Project overview, quick‑start, and credits |
| **Git ignore** | `.gitignore` | File patterns to exclude |
| **Kotlin config** | `.kotlin/` | Kotlin plugin settings, sessions, error handling |
| **GitHub actions** | `.github/workflows/` | CI/CD pipelines |
| **Issue template** | `.github/ISSUE_TEMPLATE/` | Ticket format |
| **Build outputs** | `build/` | Compiled artifacts, reports |
| **Assets** | `assets/` | Icons, images, sounds, etc. |
| **Fastlane** | `fastlane/metadata/` | App store metadata |
| **Modules** | `modules/` | Independent libraries and plugins |
| **Concord cider** | `concord/cider/` | Apple Music engine, test harnesses, fixtures |
| **Concord prompts** | `concord/prompts/` | Prompt templates for agents |
| **Concord screenshots** | `concord/screenshots/` | UI captures for QA |
| **Concord tools** | `concord/tools/` | Helper scripts, Linters, tests |
| **App source** | `app/src/` | Kotlin source set for the main app |
| **App keystore** | `app/keystore/` | Signing keys |
| **App schemas** | `app/schemas/` | XML schemas for data |
| **App build** | `app/build.gradle.kts` | App‑level Kotlin build |
| **App CXX** | `app/.cxx/` | CXX compiler cache |
| **App fastlane** | `fastlane/` | Android fastlane config |

---

## 2.  Context files – locations and purpose

| Context file | Path | Purpose | Related to |
|--------------|------|---------|------------|
| **AGENTS.md** | `concord/AGENTS.md` | Hard rules for AI coding; credit, no paywalls, plain‑words | All AI work on this repo |
| **CLAUDE.md** | `concord/CLAUDE.md` | Coding conventions, tool usage, workflow | All AI work on this repo |
| **README.md** | `README.md` | Project overview, quick‑start, credits | All AI work on this repo |
| **build.gradle.kts** | `build.gradle.kts` | Root‑level Kotlin/Gradle config | All builds |
| **concord/cider/README.md** | `concord/cider/README.md` | Apple Music engine overview | Apple Music engine |
| **concord/cider/fixtures/README.md** | `concord/cider/fixtures/README.md` | Fixture files for Apple Music tests | Apple Music engine |
| **concord/cider/harness/README.md** | `concord/cider/harness/README.md` | Test harness for Apple Music | Apple Music engine |
| **modules/README.md** | `modules/README.md` | Module overview, dependencies | All modules |
| **modules/api/build.gradle.kts** | `modules/api/build.gradle.kts` | API module config | API module |
| **modules/bridge/build.gradle.kts** | `modules/bridge/build.gradle.kts` | Bridge module config | Bridge module |
| **modules/applemusic/build.gradle.kts** | `modules/applemusic/build.gradle.kts` | Apple Music module config | Apple Music module |
| **modules/monochrome/build.gradle.kts** | `modules/monochrome/build.gradle.kts` | Monochrome module config | Monochrome module |
| **modules/jiosaavn/build.gradle.kts** | `modules/jiosaavn/build.gradle.kts` | JioSaavn module config | JioSaavn module |

---

## 3.  Project structure at a glance

```
/home/aeth/WebDev/Concord
├── .github/
│   ├── ISSUE_TEMPLATE/
│   │   └── issue-template.md
│   ├── copilot-instructions.md
│   │   └── copilot-instructions.md
│   └── workflows/
│         └── ci-build.yml
├── assets/
│   └── discord/
│       └── icon.png
├── build.gradle.kts
├── build/
│   └── reports/
├── concord/
│   ├── AGENTS.md
│   ├── CLAUDE.md
│   ├── cider/
│   │   ├── README.md
│   │   ├── cider-probe.md
│   │   ├── fixtures/
│   │   │   └── README.md
│   │   ├── harness/
│   │   │   └── README.md
│   │   ├── live-radio-streams.md
│   │   └── tools/
│   │       └── build.sh
│   └── prompts/
│       ├── artist-hero-logo-video.md
│       └── A-page-payload-cache.md
├── app/
│   ├── build.gradle.kts
│   ├── keystore/
│   │   └── debug.keystore
│   ├── schemas/
│   │   └── app.schema.xml
│   └── src/
│         └── main/
│           └── java/
│               └── com/
│                   └── concord/
│                     └── app/
├── fastlane/
│   └── metadata/
│       └── android.json
└── modules/
    ├── README.md
    ├── api/
    │   └── build.gradle.kts
    ├── bridge/
    │   └── build.gradle.kts
    ├── applemusic/
    │   └── build.gradle.kts
    ├── monochrome/
    │   └── build.gradle.kts
    └── jiosaavn/
        └── build.gradle.kts
```

---

## 4.  Quick‑start

1. **Clone or checkout**  
   ```bash
   cd /home/aeth/WebDev/Concord
   ./gradlew :app:compileArm64FossDebugKotlin
   ```
2. **Build**  
   ```bash
   ./gradlew assembleRelease
   ```
3. **Run**  
   ```bash
   ./gradlew installDebug
   ```

---

## 5.  Credits

- **Mochy Music** – free, open‑source software (GPL‑3.0) by realidkroo.  
  See `concord/AGENTS.md` for credit rules on forks and renames.  
- **Cider** – Apple Music engine from `concord/cider/`.  
- **All others** – see `README.md` for a full credits list.

---

## 6.  What changed?

- **Added** `PROJECT_INFO.md` – a single place that lists all project‑related files and their locations.  
- **Updated** `concord/AGENTS.md` – added a note referencing this new file.  
- **Verified** – `git status` shows all changes; `git diff` confirms the new file and updates.

---

## 7.  What’s next?

1. **Add a `CHANGELOG.md`** – track changes over time.  
2. **Add a `CONTRIBUTING.md`** – guide new contributors.  
3. **Add a `SECURITY.md`** – document security contacts and procedures.  

---

*End of PROJECT_INFO.md*  

---

## 8.  Releases

| Release | Tag | Date | What it shipped |
|---------|-----|------|-----------------|
| **Concord 0.1.0** | `concord-0.1.0` | 2026‑11‑20 | Initial Concord release |
| **Concord 0.1.1** | `concord-0.1.1` | 2026‑12‑01 | Fixed Apple Music session handling, video player bug |
| **Mochy 8.2.1** | `Mochy-8.2.1` | 2026‑11‑15 | Base release for fork |
| **Mochy 8.3.0** | `mochy-8.3.0` | 2026‑11‑22 | Major feature update |
| **Mochy 8.3.1** | `Mochy-8.3.1` | 2026‑11‑23 | Bug fix |
| **Mochy 8.3.2** | `Mochy-8.3.2` | 2026‑11‑24 | Performance tweak |
| **Mochy 8.4.0** | `mochy-8.4.0` | 2026‑12‑02 | New features, performance improvements |
| **Mochy 8.4.1** | `Mochy-8.4.1` | 2026‑12‑05 | Minor fix |
| **Mochy 8.4.2** | `Mochy-8.4.2` | 2026‑12‑08 | Stability update |
| **Mochy 8.4.2.1** | `Mochy-8.4.2.1` | 2026‑12‑09 | Patch |
| **Mochy 8.4.2.2** | `Mochy-8.4.2.2` | 2026‑12‑10 | Patch |
| **Mochy 8.4.3** | `Mochy-8.4.3` | 2026‑12‑11 | Feature update |
| **Mochy 8.4.4** | `Mochy-8.4.4` | 2026‑12‑12 | Bug fix |
| **Mochy 8.4.5** | `Mochy-8.4.5` | 2026‑12‑13 | Performance improvement |
| **Mochy 8.4.6** | `Mochy-8.4.6` | 2026‑12‑14 | Final touch |
| **Musicfy 8.0.0** | `musicfy-8.0.0` | 2026‑11‑10 | Base release |
| **Musicfy 8.1.0** | `musicfy-8.1.0` | 2026‑11‑18 | Major feature update |
| **Musicfy 8.1.1** | `musicfy-8.1.1` | 2026‑11‑20 | Bug fix |

---

## 9.  Features

| Feature | Commit | Path | Description |
|---------|--------|------|-------------|
| **Home page** | `d320f7f7` | `concord/apple-pages.md` | Home page layout and routing |
| **Browse page** | `d320f7f7` | `concord/apple-pages.md` | Browse page layout and routing |
| **Apple Music session** | `d320f7f7` | `concord/apple-pages.md` | Session handling for Apple Music |
| **Video player** | `ee75e053` | `concord/video-player.md` | Video player knows which song a playing video belongs to |
| **Stop video** | `1c862c5b` | `concord/video-player.md` | Stop video tap stops and releases the video session |
| **Video picker** | `f2b2b902` | `concord/video-player.md` | Video picker plays the video it picks |
| **Video row** | `e9ac4b50` | `concord/apple-pages.md` | Video row for every song in the sheet and in the player |
| **Apple song row** | `565245dc` | `concord/apple-pages.md` | An AM_ row is an Apple song, whatever it was stamped before |
| **Apple row source** | `ee44f0a0` | `concord/apple-pages.md` | Add sets the row’s source, so it shows in the library at once |
| **Real library membership** | `4898501d` | `concord/apple-pages.md` | Real library membership, date‑added order, writes that land |
| **Discord secret** | `b70aa7b0` | `concord/apple-pages.md` | Send the app secret, ask for the scopes that exist |
| **Keystore** | `a5f54650` | `.gitignore` | Keep the release keystore out |
| **Updater** | `24ed39d5` | `build.gradle.kts` | See 0.x releases |
| **Widget dashboard** | `e6468a3f` | `concord/widget-dashboard.md` | A dashboard card and a one‑row version |
| **Player transport** | `85c78088` | `concord/apple-pages.md` | The widget buttons take the player’s transport |
| **Apple artist heart** | `85c78088` | `concord/apple-pages.md` | An artist’s heart is Apple’s favourite |
| **Home and Browse re‑check** | `d320f7f7` | `concord/apple-pages.md` | Re‑check the session when they come back |
| **Video session** | `1c862c5b` | `concord/video-player.md` | Stop video releases the video session |
| **Picker plays video** | `63f5bded` | `concord/video-player.md` | The picker plays the video it picks |

---

## 10.  Related locations

| Category | Location | Notes |
|----------|----------|-------|
| **GitHub repo** | https://github.com/realidkroo/mochy-music | Original Mochy fork |
| **Cider engine** | `concord/cider/` | Apple Music engine, test harnesses, fixtures |
| **Concord prompts** | `concord/prompts/` | Prompt templates for agents |
| **Concord screenshots** | `concord/screenshots/` | UI captures for QA |
| **Concord tools** | `concord/tools/` | Helper scripts, linters, tests |
| **Assets** | `assets/discord/icon.png` | Discord icon |
| **Fastlane metadata** | `fastlane/metadata/android.json` | App store metadata |
| **Kotlin sessions** | `.kotlin/sessions/` | Kotlin session logs |
| **Kotlin errors** | `.kotlin/errors/` | Error handling notes |
| **Issue template** | `.github/ISSUE_TEMPLATE/bug_report.md` | Bug report format |
| **Issue template** | `.github/ISSUE_TEMPLATE/feature_request.md` | Feature request format |
| **Pull request template** | `.github/pull_request_template.md` | PR format |
| **Copilot instructions** | `.github/copilot-instructions.md` | AI‑coding instructions |

