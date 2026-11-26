# Architecture

FilaScope has four layers with one-way dependencies:

| Layer | Package | Responsibility |
|---|---|---|
| Instrumentation | `dev.wiktorfila.filascope.mixin` | Mixins that time Minecraft 26.3 methods and report to the profiler. No storage or presentation. |
| Profiling | `dev.wiktorfila.filascope.profiling` | Measurement, rolling statistics, bounded capture, mod sampling and persisted configuration. No Minecraft rendering and no FilaMCUI. |
| Application UI | `dev.wiktorfila.filascope.ui` | HUD, profiler screen, pages, widgets, motion and art direction. Reads the profiler and never alters measurements. |
| Rendering | FilaMCUI (dependency) | Canvas, materials, typography and animation primitives. Contains no FilaScope logic. |

`client.FilaScopeClient` wires them together: it starts the profiler when the client starts, initializes the interface and stops the profiler at shutdown.

## Source layout

```text
src/main/java/dev/wiktorfila/filascope/
├── client/      Fabric entrypoint
├── mixin/       Minecraft, GameRenderer, LevelRenderer, ParticlesRenderState,
│                SectionRenderDispatcher, Gui and GuiRenderer timing
├── profiling/   Profiler, RollingTimes, Capture, FrameSections, ModSampler, Settings
└── ui/          Interface (keys, HUD registration, preferences), Hud, ScopeScreen,
                 LiveView, CaptureView, ModsView, SettingsView, Ui (immediate-mode
                 widgets), Theme, Anim, Scroller, Tooltip, FrameStrip, Fmt
src/main/resources/assets/filascope/font/   Inter subsets
src/test/        profiler and UI input unit tests
src/dev/         game tests, benchmarks and harnesses (not shipped)
tools/           font subsetting script
```

## Instrumentation

MixinExtras `@WrapMethod` wrappers time named 26.3 methods with exception-safe sections. Each wrapper calls its original exactly once. A SpongePowered injection after `GpuSurface.present()` marks successful presentation. Timings are CPU-side elapsed times on the client thread, including waits.

| Target | Measurement |
|---|---|
| `Minecraft.runTick(boolean)`, `renderFrame(boolean)` | Main loop envelope and successful presentation marker. |
| `Minecraft.tick()` | Individual client ticks. |
| `Minecraft.updateLevelInEngines(ClientLevel, boolean)` | Resets session state after world attachment or teardown. |
| `GameRenderer.renderLevel()` | World rendering, including nested work. |
| `LevelRenderer.submitEntities(...)`, `ParticlesRenderState.submit(...)` | CPU submission. Draws can occur later in shared passes. |
| `LevelRenderer.compileSections(...)`, `SectionRenderDispatcher.uploadTerrainBuffersToGpu()` | Render-thread scheduling, synchronous preparation and terrain uploads. Worker execution is excluded. |
| `Gui.extractRenderState(...)`, `GuiRenderer.render()` | GUI and HUD extraction, and GUI draw preparation and submission. |

Sections are inclusive. Recursion into the same section collapses to the outer call. Each frame records, per section, the first offset from loop start, the total time and the call count. Repeated calls can be disjoint, so a total is not a span. Summing parent and child sections overcounts. With Sodium installed, the vanilla terrain gauges are reported as unavailable rather than guessed.

## Definitions

| Reading | Meaning |
|---|---|
| Frame time | Wall time of a completed main client loop that presented. Includes ticks, render preparation, submission, presentation and the frame limiter. Startup, minimized, failed and unpresented loops are excluded. |
| FPS | Current is 1e9 / latest frame ns. Average is 1e9 / mean frame ns. |
| Window | The last 1,200 frames, and independently the last 1,200 client ticks, by default. |
| P95 / P99 | Nearest rank at `ceil(p × n)`. Needs at least 20 / 100 frames. |
| 1% / 0.1% low | Inverse mean of the slowest `ceil(n / 100)` / `ceil(n / 1000)` frames. Needs at least 100 / 1,000 frames. |
| Slow / stutter | Slow is at least 33.333334 ms. A stutter is at least 50 ms and at least twice the preceding rolling mean, after 20 frames. |
| Client tick | Time in an executed `Minecraft.tick()`. A loop can run zero or several. |
| Heap and GC | Heap used and max, plus summed collection counts and times since JVM start. |
| Rendering | Entities passed to vanilla submission, vanilla visible terrain sections and the section queue size. |

## Profiler API

`Profiler.client()` returns the instance after the client starts. `snapshot()`, `config()`, `installedMods()` and `attribution()` return immutable values and can be read from any thread. Controls and history and capture reads belong to the client thread.

```java
var profiler = Profiler.client().orElseThrow();
var fps = profiler.snapshot().frames().averageFps();      // OptionalDouble

var buffer = new Profiler.FrameBuffer(2048);              // reuse across frames
profiler.readHistory(buffer);                             // oldest first, no allocation
for (int i = 0; i < buffer.size(); i++) {
    long ns = buffer.durationNs(i);
    boolean slow = (buffer.flags(i) & Profiler.FLAG_SLOW) != 0;
}

profiler.startCapture();
// later, on the client thread
profiler.pauseCapture();
profiler.readCapture(buffer);                             // includes consecutive frame IDs
profiler.recordedFrame(buffer.id(buffer.size() - 1)).ifPresent(frame -> frame.sections());
```

The snapshot is published at most four times a second. Unknown gauges and unsupported JVM counters are `-1`, and missing sections are omitted. `FLAG_INTERFACE` marks frames that began or ended with FilaScope's screen open. The screen sets this through `interfaceOpen(boolean)`.

## Capture

`startCapture()` replaces the previous capture. Pause keeps frames, resume appends, stop freezes and reset clears. A capture is a ring buffer of 2,400 frames by default and up to 20,000. Frame IDs increase for the profiler's lifetime and become unavailable once evicted. Leaving or joining a world clears live history and pauses recording, but keeps captured frames.

## Mod sampling

When enabled, one daemon thread reads the client thread's stack up to ten times a second. It takes the top frame's class and attributes it only if exactly one installed mod contains that class file. A bounded 512-entry cache stores the lookups. Minecraft, Java and native classes, hidden classes and missing resources are unattributed. Classes found in several mods are ambiguous. A share is a mod's samples divided by all samples. Fewer than 30 samples are treated as insufficient.

Samples describe observed activity, including waiting. Code that mixins merge into vanilla methods and work on other threads cannot be attributed. A sample share is not CPU time.

## Interface

`ScopeScreen` owns one `MotionClock` and four pages. Input is queued and resolved during the next extraction against the layout the user saw (`Ui`). Displayed numbers are springs retargeted when a new snapshot arrives. Charts are drawn from raw frame durations. Scales ease between fixed readable steps. Closing the screen clears the interface flag and releases page buffers. Preferences live in `config/filascope-ui.properties`. The HUD is a Fabric `HudElement` that uses clear glass only, so it never triggers FilaMCUI's blur pass.

## Configuration

`config/filascope.properties` accepts `enabled` (default `true`), `historyLimit` (20–4,096, default 1,200), `captureLimit` (1–20,000, default 2,400) and `modSampling` (default `false`). Changes are saved before they are applied. Malformed files are logged and defaults are used.
