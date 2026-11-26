# FilaScope user guide

FilaScope shows how smoothly Minecraft is running and helps you find what causes lag spikes. This guide needs no programming knowledge.

## Install

1. Install **Fabric Loader** for **Minecraft 26.3** with the [Fabric installer](https://fabricmc.net/use/installer/).
2. Download **Fabric API** for 26.3 from [Modrinth](https://modrinth.com/mod/fabric-api) and put it in your `mods` folder.
3. Download **`filascope-1.0.0.jar`** from the [releases page](https://github.com/Venuss1337/filascope/releases/latest) and put it in the same `mods` folder.
4. Start Minecraft with the Fabric profile.

FilaScope includes the FilaMCUI library, so those two files are all you need.

## Open the profiler and HUD

| Key | Action |
|---|---|
| **F6** | Open or close FilaScope |
| **F7** | Show or hide the small HUD while you play |
| **Tab** / **Shift+Tab** | Next or previous page |
| **Esc** | Close |

You can change these keys under *Options → Controls → Key Binds → FilaScope*. There is also a key to start or stop a capture during play. It is unbound by default.

The profiler has four pages: **Live**, **Capture**, **Mods** and **Settings**. The game keeps running behind it.

![The HUD](images/hud.jpg)

The HUD shows your average frame rate, the latest frame time and a short graph of recent frames. A red light appears while a capture is recording.

## Read the Live page

![The Live page](images/live.jpg)

**FPS (frames per second)** is how many images Minecraft draws each second. Higher is smoother.

**Frame time** is how long one frame took, in milliseconds (ms). It is the other side of FPS: 60 FPS means about 16.7 ms per frame. Frame times show problems that an average FPS hides. If 59 frames take 10 ms and one takes 200 ms, the average still looks fine, but you feel the hitch.

- **Average FPS** is calculated from the last 1,200 frames by default.
- **1% low** and **0.1% low** are the frame rate of your slowest 1% and 0.1% of frames. They show how bad the worst moments are. A big gap between the average and the lows means uneven, stuttery play.
- **Distribution** shows what share of frames fell into each speed range.
- **P95 / P99** in *Frame time* mean that 95% / 99% of frames were at or below that time.
- **Longest** is the single slowest frame in the window.

**The frame strip** shows the last five seconds, newest on the right. Each bar is one frame, as wide as it lasted and as tall as its frame time. The lines at 16.7 and 33.3 ms mark 60 FPS and 30 FPS.

- **Blue** frames are normal.
- **Amber** frames are **slow**: 33.3 ms or longer, below 30 FPS.
- **Coral** frames are **stutters**: at least 50 ms *and* at least twice as long as the frames before them. You notice these as sudden hitches.

The counts at the top right show how many slow frames and stutters are in the current window.

The lower part shows **client tick** time (the game's logic, which runs 20 times a second), **memory** use, **rendering** counts and how long each stage of the **last frame** took.

> **Note:** "Includes FilaScope" means the Live page also measures FilaScope itself. To measure normal gameplay, use a capture.

## Record gameplay with a capture

A capture saves every frame, with its timing breakdown, so you can study it later.

![An empty capture page](images/capture-empty.jpg)

1. Open FilaScope (F6) and go to **Capture**.
2. Press **Record**.
3. Close FilaScope (F6 or Esc) and play normally. Do whatever causes lag: flying over new terrain, visiting a large farm or opening a busy base.
4. Open FilaScope again and go to **Capture**.
5. Press **Pause** to keep the frames still while you look, or **Stop** to finish.

**Resume** continues a paused capture. **New capture** replaces it, and **Clear** deletes it. A capture keeps the most recent 2,400 frames by default, roughly 40 seconds at 60 FPS. You can change this in Settings. Leaving or joining a world pauses recording and keeps what you captured.

If you set a capture key in Controls, you can start and stop recording without opening FilaScope.

## Inspect slow frames

![The Capture page](images/capture.jpg)

- The **thin strip** at the top shows the whole capture. Drag the bright window to move around.
- The **large chart** shows one bar per frame. Scroll with the mouse wheel. Click a bar to select that frame, and hover to see its time.
- **Arrow keys** step one frame. **Shift + arrow** (or the double-arrow buttons) jumps to the previous or next slow frame, which is the fastest way to find problems.
- **Space** pauses or resumes recording.

Bars with a small grey line underneath were recorded while FilaScope was open. Prefer the ones without it.

### The frame timeline

![The frame inspector](images/capture-inspector.jpg)

The left side shows the selected frame's total time. The right side shows **when** each stage ran within it, from left (start of the frame) to right (end):

| Stage | What it is |
|---|---|
| Client tick | Game logic: entities, world updates, input. |
| World render | Preparing and submitting the 3D world. |
| Entity / Particle submit | Sending mobs, items and particles to be drawn. |
| Chunk prepare / Terrain upload | Scheduling and uploading new terrain. Large values while exploring are normal. |
| GUI extract / GUI draw | The HUD, menus and FilaScope. |

The **Whole frame** bar is the reference. Time not covered by any stage is mostly waiting, for example for the graphics card, presentation or the frame-rate limit. Stages can contain each other, so they don't add up to the frame. A **×N** marker means the stage ran N times in that frame.

Typical patterns: a long **client tick** points to game logic (many entities, redstone, a slow mod's tick code). Long **chunk** stages appear while loading terrain. A long frame with short stages often means waiting on the graphics card or garbage collection. Check **Memory** on the Live page.

## Mod activity

![The Mods page](images/mods.jpg)

The **Mods** page lists every installed mod. Click a row to see its description.

Turn on **Sample mod activity** to see which mods' code is running. FilaScope then looks at what the game is doing ten times a second and notes which mod each moment belongs to. After a while you get a picture of where time is commonly spent.

- **Mods**: moments inside a specific mod's code.
- **Ambiguous**: code found in more than one mod.
- **Unattributed**: Minecraft itself, Java or graphics drivers. This is usually the largest part.

The share is a mod's samples out of **all** samples. Readings stay marked as *collecting* until there are at least 30 samples.

Keep in mind that sampling is a rough guide, not a precise measurement of CPU time. It sees what the main game thread is doing, including waiting, and it cannot see work that mods add inside Minecraft's own code or on other threads. Use it to form suspicions, then confirm by removing a mod and comparing captures. Sampling has a small cost, so turn it off when you don't need it.

## Settings

![The Settings page](images/settings.jpg)

**Profiling**

- **Collect measurements** turns all profiling on or off.
- **Rolling window** sets how many recent frames the Live statistics use.
- **Capture length** sets how many frames a capture keeps. Changing it clears the current capture, so FilaScope asks you to click twice.
- **Sample mod activity** turns sampling on or off. It is the same switch as on the Mods page.

**Gameplay HUD**

- **Show HUD** (also F7).
- **Position**: click a corner of the small screen preview.
- **Contents**: the graph, frame time, tick time and memory. FPS is always shown.

**Appearance**

- **Glass**: *Frosted* blurs the world behind the profiler. *Clear* and *Solid* are simpler and slightly cheaper. The HUD always uses clear glass.
- **Reduce motion** makes values and pages change instantly, without animation.

Settings are saved automatically.

## Troubleshooting

- **FilaScope doesn't start:** check that you use Minecraft 26.3, Fabric Loader 0.20.1 or newer and Fabric API for 26.3.
- **0.1% low shows "–":** it needs at least 1,000 frames. P99 needs 100.
- **Rendering counts show "–":** they are not measured in that situation, for example outside a world or with a renderer such as Sodium.
- **Record is disabled:** turn on *Collect measurements* in Settings.
