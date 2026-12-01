# concord-rust

Nothing is being built here yet. This folder exists so the decision has a home.

The current question is whether rewriting parts of Concord in Rust is worth it, not whether Rust
is nice. Right now the answer is unmeasured, so the first deliverable is a report, not code:

1. Baseline numbers from the Android app on a real phone: cold start, time-to-first-content on
   Home / Browse / a large playlist, scroll frame timing, APK size, memory, battery over 30 minutes.
2. Where that time actually goes: Apple API round-trips, JSON parsing of the large page payloads,
   artwork fetch and decode, Room/SQLite.
3. A verdict per component: port it, or leave it alone.

Only if a component owns a large share of the cost and sits behind a clean Kotlin interface does it
get ported, through `concord-ffi` (UniFFI), and re-measured against the same baseline.

Not candidates: Compose UI, and playback (Media3/ExoPlayer stays in Kotlin).

Report goes in `../docs/rust/`.
