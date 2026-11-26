# Changelog

All notable changes are listed here. The project follows [Semantic Versioning](https://semver.org/).

## [1.0.0] - 2026-11-27

First release for Minecraft 26.3 with Fabric.

### Profiling

- Frame timing of every presented main loop, client tick timing, and per-frame sections for world rendering, entity and particle submission, terrain preparation and uploads, and GUI extraction and drawing.
- Rolling statistics: current and average FPS, 1% and 0.1% lows, P95, P99, min, max, and slow-frame and stutter counts.
- Bounded captures of up to 20,000 frames with pause, resume, stop and reset.
- Heap, garbage collection and vanilla rendering gauges.
- Optional sampled mod activity with unattributed and ambiguous buckets.

### Interface

- Gameplay HUD with frame rate, frame time, a time-proportional frame graph, and optional tick and memory rows in any corner.
- Profiler screen with Live, Capture, Mods and Settings pages, frosted glass, Inter typography and interruptible animation.
- Capture inspector with overview, frame-by-frame navigation, slow-frame jumping and section timelines.
- Frames measured with the profiler open are flagged and labelled.
- Frosted, Clear and Solid glass and a reduced-motion setting.

### Distribution

- Single JAR with FilaMCUI 1.0.0 nested.

[1.0.0]: https://github.com/Venuss1337/filascope/releases/tag/v1.0.0
