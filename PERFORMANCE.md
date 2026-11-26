# Verification and performance

## Gameplay benchmark

The ordinary client harness uses `runGameplayBaseline` and `runGameplayBenchmark`. Put identical copies of a disposable local save at `run/gameplay-baseline/saves/benchmark` and `run/gameplay-benchmark/saves/benchmark`. A save from `runProfilingTest` is suitable. Set `onboardAccessibility:false` in each local `options.txt` so Quick Play can open the save. Keep the camera stationary and window settings identical. Run baseline, installed, then baseline again, preserving each `filascope-gameplay.txt` before the next invocation. On Windows use `.\gradlew.bat`.

The baseline uses Fabric Loader's exclusion switch, with the same development probe present in both builds. The probe measures intervals between successful presentations and JVM thread-allocated bytes for the client thread. Both processes discard a 20-second warm-up. The installed run also warms the other three modes for four seconds each, then rotates a seed-263 balanced order through four blocks. Every mode occupies each position once and precedes each other mode once within the blocks. Each measured window has a two-second settling period and three seconds of sampling. Each of the two separate no-mod JVMs provides two reference windows. The timed windows contain no harness-initiated GC or file writes.

### November 26, 2026 results

Minecraft 26.3, Fabric Loader 0.20.1, Temurin 25.0.5, Windows 11 Pro build 26200, Core i5-12400F, Radeon RX 7600 with AMD 26.11.2, and 16 GiB RAM. Stationary local world, 854 × 480, OpenGL, VSync off and no FPS cap. Each table entry is the median of four window values. Frame counts are totals.

| Mode | Frames | Median window p50 / p95 / p99 (ms) | Median window allocations p50 / p95 (B/frame) |
|---|---:|---:|---:|
| without-filascope | 32,044 | 0.3525 / 0.6005 / 0.8590 | 110,708 / 111,484 |
| disabled | 31,771 | 0.3535 / 0.6230 / 0.8820 | 110,188 / 110,964 |
| live | 30,640 | 0.3655 / 0.6635 / 0.9210 | 110,188 / 110,964 |
| capture | 30,990 | 0.3630 / 0.6425 / 0.8885 | 110,544 / 111,320 |
| sampling | 29,066 | 0.3820 / 0.6775 / 0.9475 | 110,544 / 111,320 |

The installed-disabled p50 was about 1 µs higher than the no-mod reference (+0.3%). Its p95 was about 22.5 µs higher (+3.7%). These are cross-process comparisons. The following estimates pair each active window with disabled collection in the same block. Parentheses show the observed min–max across four paired changes.

| Active mode | Paired p50 change | Paired p95 change | Paired median allocation change |
|---|---:|---:|---:|
| live | +4.6% (-3.1% to +7.6%) | +7.8% (-3.6% to +8.9%) | 0 B/frame |
| capture | +2.7% (-1.5% to +5.8%) | +5.7% (-7.9% to +10.4%) | 0 B/frame |
| sampling | +7.5% (+0.8% to +16.4%) | +10.8% (+1.1% to +21.2%) | 8 B/frame |

This experiment estimates active costs on one short, uncapped workload. The observed ranges describe four pairs and provide no statistical confidence bounds. The disabled cross-process difference is smaller than the spread across no-mod windows. The sampling mode had the largest paired median cost and showed the most tail sensitivity. These results do not establish equivalent costs on busy worlds, different machines or capped frame rates. Raw run files are under `run/final-validation` for this measurement.

## Attribution

The original 80 samples kept only counts, so their exact top frames cannot be reconstructed. An independent 25-stack probe in a stationary local world with Sodium reproduced the pattern. In the first probe, 15 leaves were in JDK Unsafe, eight were in Minecraft, one was in LWJGL and one was in fastutil. The profiler classified its own 25 samples as unattributed. A second stationary probe did see two Sodium leaves, and the profiler recorded 42 unknown, two Sodium and one Fabric Rendering API sample out of 45.

For a positive control, `runFinalValidation` invoked Sodium 0.9.3's actual `RadixSort.sortIndirect` on the client thread for five seconds over 65,536 deterministically generated keys. Reflection was confined to the development harness. The class's code source was the installed Sodium JAR. The validation run classified 45 of 45 samples as Sodium, with zero ambiguous samples. This verified the installed-JAR lookup without changing production attribution. The conservative leaf policy deliberately avoids assigning JVM waits, native calls, shared libraries and vanilla methods to a mod based on an ancestor frame. Samples still describe observed stack activity, including waits, and should never be treated as exact CPU accounting.

## Lifecycle and retention

Place Sodium 0.9.3+mc26.3 in `run/profiling-final/mods` and run `./gradlew runFinalValidation`. The harness reopens the same save, churns captures, disconnects while recording, disables sampling, and checks after each teardown. It records Java heap usage after two GC requests, surviving weak references to closed client levels, and the number of live sampler threads. This is a JVM heap check and does not measure native allocations or graphics-driver residency.

A separate deterministic storage test pushes 10,000 records through the default 2,400-frame ring, verifies the oldest retained ID and confirms that an evicted ID cannot be selected. The live stress run uses a 256-frame ring to force eviction under the test client's frame pacing.

The completed run took 116.72 seconds and covered 16 reopen/disconnect cycles and 208 capture starts. It verified eviction at capacity, preserved paused captures across disconnect and found zero live sampler threads and zero reachable closed client levels at every checkpoint. Post-GC heap ranged from 245.79 to 247.81 MiB. It started at 246.03 MiB and ended at 247.14 MiB, a net increase of 1.11 MiB within the observed range. The checkpoints fluctuated rather than showing sustained growth. This is evidence for the tested lifecycle paths over this run, with long-session and native-memory retention still unmeasured. Raw checkpoints are in `run/profiling-final/final-validation.txt`. The final build passed with 11 isolated tests and resolved FilaMCUI from both a source checkout and a local Maven artifact.

## Interface cost

`runInterfaceBenchmark` loads the stationary benchmark save at 1920 × 1080 with the automatic GUI scale (4), OpenGL, VSync off and the uncapped limit used by the gameplay harness. Profiling and a 20,000-frame capture run in every mode, so section times come from the same instrumentation. `hud-off` hides the HUD. `hud` shows the default HUD, with frame rate, frame time and the graph. `screen-live` and `screen-capture` open the profiler on those pages, over the running world, with frosted glass. After a 20-second warm-up and four seconds of exposure to each mode, a seed-263 balanced order runs four blocks of 2-second settling and 3-second windows. Entries are medians of four windows. GUI extraction and draw are FilaScope's own per-frame section times (`Gui.extractRenderState` and `GuiRenderer.render`), which include vanilla HUD work in every mode. Allocation is client-thread bytes per presented frame.

### November 27, 2026 results

Same machine as above: Core i5-12400F, Radeon RX 7600 with AMD 26.11.2, 16 GiB RAM, Windows 11 Pro build 26200, Temurin 25.0.5.

| Mode | Frames | Frame interval p50 / p95 / p99 (ms) | GUI extract p50 / p95 (µs) | GUI draw p50 / p95 (µs) | Allocation p50 (B/frame) |
|---|---:|---:|---:|---:|---:|
| hud-off | 29,135 | 0.392 / 0.609 / 0.835 | 20.2 / 33.1 | 48.2 / 132.3 | 115,616 |
| hud | 27,945 | 0.408 / 0.626 / 0.843 | 40.1 / 63.2 | 59.0 / 133.6 | 121,484 |
| screen-live | 17,626 | 0.651 / 0.933 / 1.226 | 182.4 / 271.0 | 152.1 / 271.1 | 211,116 |
| screen-capture | 17,531 | 0.655 / 0.936 / 1.248 | 227.3 / 311.7 | 133.3 / 234.2 | 192,076 |

The HUD added about 20 µs of GUI extraction and 11 µs of GUI draw at the median, and about 16 µs to the median frame interval. It allocated 5.9 KB more per frame. The open profiler added about 160–207 µs of extraction and 85–104 µs of draw. Its median frame interval was about 0.26 ms longer, which also includes the shared backdrop downsample and blur at this resolution. It allocated 76–95 KB more per frame, mostly frame-owned glyph runs, chart columns and GUI states. Every window was stable across the four blocks. Live readings while the screen is open include this cost and are labelled as such. The HUD measures itself. Its cost is small at these frame rates but is part of every reading taken with it visible.

These are CPU-side and frame-interval measurements of one stationary scene on one machine. GPU time for the GUI passes was not isolated in FilaScope. FilaMCUI's own benchmark reports GPU timings for comparable surfaces. The frosted backdrop's two half-resolution textures occupied 4,147,200 bytes at this resolution while the screen was open and were released on close. One 1 MiB glyph page was resident throughout. Results at capped frame rates, in busy worlds or on other hardware were not measured. Raw windows are in `run/interface-benchmark/filascope-interface-benchmark.txt`.

## Interface lifecycle

`runInterfaceTest` passed on OpenGL and Vulkan with the same results. Six isolated lifecycles were each followed by garbage collection: plain open and close, typing a filter, two GUI-scale changes, a window resize, a resource reload while open, and cycling every page. None left the screen reachable. The full run opened 19 screens, including twelve rapid open-and-close cycles, an interrupted close and a disconnect with the profiler open. After it returned to the title screen, all 19 were unreachable. Closing released the backdrop each time, and frames after closing no longer carried the interface flag. A mouse click on a capture bar selected that frame.

During development, the check showed that Minecraft's mouse handler keeps the last screen whose `mouseClicked` returned true, for double-click detection, until the next consumed click. FilaScope queues clicks itself and reports them as unconsumed. A closed screen also releases its pages and their buffers. Inspected screenshots from the latest OpenGL run are under `run/interface-test/screenshots`. The Vulkan run produced matching images. They cover each page at GUI scales 2, 3 and 4, an 854 × 480 window, the title-screen panorama, the Clear and Solid qualities, a first frame with reduced motion, and mid-animation opening and navigation. The game test advances frames with its tick loop, so screenshot timing approximates rather than reproduces interactive pacing.

## Dedicated multiplayer

The disposable loopback server startup stopped at Minecraft's EULA requirement. Dedicated-server compatibility was skipped at the user's direction. The completed lifecycle checks use the integrated singleplayer server.
