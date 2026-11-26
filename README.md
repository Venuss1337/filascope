# FilaScope

[![Release](https://img.shields.io/github/v/release/Venuss1337/filascope)](https://github.com/Venuss1337/filascope/releases/latest)
[![Build](https://github.com/Venuss1337/filascope/actions/workflows/build.yml/badge.svg)](https://github.com/Venuss1337/filascope/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Minecraft 26.3](https://img.shields.io/badge/Minecraft-26.3-62B47A)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/loader-Fabric-DBD0B4)](https://fabricmc.net/)

FilaScope is a lightweight performance profiler for the Minecraft client. It measures every presented frame, client tick and key rendering stage. Captures let you inspect individual frames, and sampled activity shows which installed mods were running. Results appear in a glass interface drawn natively in Minecraft with [FilaMCUI](https://github.com/Venuss1337/filamcui). Everything runs on your machine. There are no accounts, uploads or external services.

**[Download](https://github.com/Venuss1337/filascope/releases/latest)** · **[User guide](docs/USER_GUIDE.md)** · **[Architecture](docs/ARCHITECTURE.md)** · **[Changelog](CHANGELOG.md)**

![The FilaScope Live page with frame rate, frame-time history and readings](docs/images/live.jpg)

## Features

- **Live FPS and frame times.** Average FPS, 1% and 0.1% lows, a frame-time distribution, and a five-second strip in which each frame is as wide as it lasted. Spikes are never averaged away.
- **Percentiles and readings.** P95, P99 and longest frame, client tick times, heap and garbage collection, vanilla rendering counts and the latest frame's sections.
- **Captures and frame inspection.** Record gameplay, step through every frame, jump between slow frames and see when each instrumented stage ran within a frame.
- **Mod attribution.** Optional, lightweight stack sampling that shows which installed mods' code was observed running. It is clearly labelled as sampled activity, not CPU time.
- **Gameplay HUD.** A compact overlay for any corner of the screen, with frame rate, frame time, a frame graph and optional tick and memory readings.
- **Honest measurements.** Mixin-based timing of Minecraft's own methods, with stutter detection and a flag on every frame measured while FilaScope's screen was open.
- **Native interface.** Frosted glass, crisp typography and fluid, interruptible animation with a reduced-motion option, drawn without a browser runtime.

<p>
  <img src="docs/images/capture.jpg" width="49%" alt="The Capture page with a selected frame and its section timeline">
  <img src="docs/images/mods.jpg" width="49%" alt="The Mods page with sampled activity">
</p>
<p>
  <img src="docs/images/settings.jpg" width="49%" alt="The Settings page">
  <img src="docs/images/hud-gameplay.jpg" width="49%" alt="The gameplay HUD in a world">
</p>

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.1 or newer for **Minecraft 26.3**.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) 0.167.0+26.3 or newer in your `mods` folder.
3. Download `filascope-1.0.0.jar` from the [latest release](https://github.com/Venuss1337/filascope/releases/latest) and put it in `mods`.

FilaScope includes FilaMCUI, so you don't need to download it separately. Minecraft 26.3 requires Java 25, which the official launcher provides.

## Use

| Key | Action |
|---|---|
| **F6** | Open or close FilaScope |
| **F7** | Show or hide the HUD |
| *unbound* | Start or stop a capture while playing |

Keys can be changed under *Options → Controls → Key Binds → FilaScope*. The [user guide](docs/USER_GUIDE.md) explains every reading and walks through recording and inspecting gameplay.

## How it measures

Frame time is the wall time of each main client loop that presented a frame. It includes ticking, rendering, presentation and Minecraft's frame limiter. MixinExtras wrappers time client ticks, world rendering, entity and particle submission, terrain preparation and uploads, and GUI extraction and drawing. Each wrapper calls the original method exactly once. These are CPU-side times on the client thread. GPU execution and worker threads are not included. Definitions and the instrumented methods are listed in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

The world keeps running while FilaScope is open, and its own interface adds work. Readings taken with the screen open are labelled. Frames recorded with it open are marked. To profile ordinary gameplay, start a capture, close FilaScope, play, then reopen it to inspect the frames. Measured costs are in [PERFORMANCE.md](PERFORMANCE.md).

## Configuration

Settings are changed in the profiler and saved to `config/filascope.properties` (profiling) and `config/filascope-ui.properties` (interface). Profiling can be turned off entirely. Mod sampling is off until you enable it.

## Build from source

```bash
./gradlew build             # mod JAR, sources JAR and unit tests
./gradlew runClient         # development client
./gradlew runInterfaceTest  # drives the interface in a local world and takes screenshots
```

Use JDK 25 (`gradlew.bat` on Windows). The build downloads the FilaMCUI release named in `gradle.properties`. To work on both projects together, pass `-PfilaMcUiCheckout=../filamcui`. See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

FilaScope is released under the [MIT License](LICENSE). Copyright © 2026 Wiktor Fila. It bundles FilaMCUI (MIT) and subsets of the Inter typeface (SIL Open Font License 1.1). See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
