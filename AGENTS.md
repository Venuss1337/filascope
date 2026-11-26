# Agent instructions

FilaScope is a client-side performance profiler for Minecraft 26.3 on Fabric. It depends on [FilaMCUI](https://github.com/Venuss1337/filamcui) for rendering, and the release JAR nests it. The layers and data definitions are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Layout

- `mixin/`: instrumentation only. It times Minecraft methods and reports to `Profiler`.
- `profiling/`: measurement, statistics, capture, sampling and configuration. It never imports Minecraft rendering or FilaMCUI.
- `ui/`: HUD, profiler screen, widgets, motion and theme. It reads the profiler and never changes recorded values.
- `client/`: Fabric entrypoint.
- `src/test/`: unit tests. `src/dev/`: game tests, benchmarks and harnesses, which are not shipped.
- `docs/`: user guide and architecture. `tools/subset_fonts.py` rebuilds the bundled Inter subsets.

## Commands

Use JDK 25 and the Gradle wrapper (`gradlew.bat` on Windows).

- `./gradlew build`: JAR with nested FilaMCUI, sources JAR and unit tests.
- `./gradlew runProfilingTest`: local-world check of the instrumentation and capture.
- `./gradlew runInterfaceTest [-PgraphicsBackend=vulkan]`: drives the interface with real input, checks lifecycles and writes screenshots to `run/interface-test/screenshots`.
- `./gradlew runInterfaceBenchmark` and `runGameplayBenchmark`: performance harnesses. They need a benchmark save. See `PERFORMANCE.md`.
- `-PfilaMcUiCheckout=../filamcui` builds against a FilaMCUI source checkout instead of the release.

Game tests need a graphical session.

## Rules

- Before touching a mixin, check the exact Minecraft 26.3 signature and original code. Preserve invocation count, behavior, exceptions and ordering.
- Durations are inclusive CPU-side times on the client thread. Keep asynchronous work out of frame totals. Report a missing measurement as missing, never as zero, including under renderer replacements.
- Keep buffers bounded, mutation on the client thread and snapshots immutable. Stack sampling stays opt-in and is described as activity, never CPU time.
- Presentation easing belongs in `ui` only. Charts and tables show raw values. Preserve spikes.
- Frames measured with the screen open must stay flagged. Keep the HUD free of frosted glass.
- Put reusable rendering in FilaMCUI, not here.
- For instrumentation changes, run `build` and `runProfilingTest`. For interface changes, run `runInterfaceTest`, inspect the screenshots, and re-run `runInterfaceBenchmark` if costs may change. Record hardware and conditions with any performance claim.
- Keep development harnesses out of the production JAR. Don't commit `run/`, `build/` or IDE state.
