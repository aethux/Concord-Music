# concord-desktop

Empty on purpose. The stack is decided after the Rust evaluation, not before.

The two candidates, so the decision is not reopened from scratch later:

- **Tauri + the `concord-rust` core + a web UI.** Reuses whatever core comes out of the Rust work,
  small binaries, and it can do what Cider does for playback: MusicKit JS inside a webview.
- **Compose Multiplatform.** Reuses the existing Kotlin UI almost for free, but playback and
  Apple auth on macOS are the hard parts, and it exercises none of the Rust work.

Mobile stability comes first, then the Rust verdict, then this.
