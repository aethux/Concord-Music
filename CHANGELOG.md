# Changelog

Concord starts from Mochy 8.2.1. Mochy's own history lives upstream at
https://github.com/realidkroo/mochy-music and is not repeated here.

The format is roughly [Keep a Changelog](https://keepachangelog.com/). Dates are the tag dates.

## Unreleased

### Changed

- The repo is a monorepo: the Android app moved to `concord-mobile/`, research notes moved under
  `docs/`, and `concord-rust/` and `concord-desktop/` were added as placeholders.
- CI builds from `concord-mobile/` and no longer runs on docs-only or Rust-only changes.
- `PROJECT_INFO.md` rewritten as the project map, with real tag dates and correct doc paths.

### Added

- `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`.

## 0.1.1 — 2026-11-29

### Added

- A video row for every song, in the sheet and in the player.
- A video picker on the player itself.

### Fixed

- The player now knows which song a playing video belongs to.
- Stop video stops and releases the session instead of starting it again.
- Stopping a video also clears the stored pick.
- Home and Browse re-check the Apple Music session when they come back.
- Adding an Apple song sets the row's source, so it shows in the library immediately.
- An `AM_` row is treated as an Apple song whatever it was stamped before.
- Real library membership, date-added order, and writes that actually land.

### Removed

- Temporary `ConcordVideo` logging.

## 0.1.0 — 2026-11-28

First Concord release.

### Added

- Home and Browse pages built on the Apple Music session.
- Apple library writes: add, save an album, heart a song, and the first song in an empty playlist.
- A song Apple drops leaves the local library.
- Artists: one row per act, merge results reported instead of zero, and a song's artist follows its
  own credit line.
- Apple downloads resolve from the row's own audio source.
- Widget dashboard card and a one-row version, with the player's transport buttons.
- Discord presence sends the app secret and asks for scopes that exist.
- In-app updater that watches 0.x releases.

### Changed

- Release keystore kept out of git.
