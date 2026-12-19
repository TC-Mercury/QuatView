# QuatView

![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62B47A?style=flat-square)
![NeoForge](https://img.shields.io/badge/NeoForge-Java%2021-E07A2F?style=flat-square)
![GLSL](https://img.shields.io/badge/Shaders-GLSL%20150%20%7C%20OpenGL%20FBO-00D2EB?style=flat-square)

**QuatView** is a 6-DoF quaternion camera engine, flight controller, and multi-pass GLSL optical post-processing suite built for **Minecraft 1.21.1 (NeoForge)**.

Designed around real-time computer graphics and flight-control principles, it replaces Minecraft's Euler-clamped camera with a gimbal-lock-free unit quaternion pipeline, paired with a custom quadrotor testbed, an off-screen Picture-in-Picture (PiP) nose camera, and tactical avionics overlays.

---

## Showcase

[![QuatView Showcase](https://img.youtube.com/vi/UfVwFiZh2Js/maxresdefault.jpg)](https://www.youtube.com/watch?v=UfVwFiZh2Js)

> Watch the live showcase on YouTube: [QuatView Showcase](https://www.youtube.com/watch?v=UfVwFiZh2Js)

---

## Installation & Quick Start

**Requirements:** Minecraft `1.21.1`, **NeoForge**, **Java 21**, and an OpenGL 3.2+ compatible GPU.

### Option 1: Pre-built Mod (Recommended)
1. Install **Minecraft 1.21.1** with **NeoForge**.
2. Download the latest `quatview-*.jar` from the [Releases](https://github.com/TC-Mercury/QuatView/releases) page.
3. Place the `.jar` file into your `.minecraft/mods/` directory and launch the game.

### Option 2: Building from Source
```bash
git clone https://github.com/TC-Mercury/QuatView.git
cd QuatView

# Launch directly in a dev client
./gradlew runClient

# Or build a distributable .jar (output: build/libs/quatview-*.jar)
./gradlew build
```

### Getting Started In-Game
1. Summon a testbed drone:
   ```mcfunction
   /summon quatview:drone ~ ~2 ~
   ```
2. Press **`R`** to link the camera and flight controller to the nearest drone (within 64 blocks).

---

## Key Features

### 1. Gimbal-Lock-Free 6-DoF Camera Engine
- **Unit Quaternion Pipeline:** Bypasses Minecraft's Euler pitch clamping (`±90°`) by injecting double-precision positions and unit quaternions directly into `Camera` (`CameraMixin`), maintaining orthonormal basis vectors (`|q| = 1.00000`) through full vertical loops and inverted flight.
- **20 TPS → Render FPS Bridging:** Interpolates server tick snapshots via position LERP and spherical linear interpolation (SLERP) using pre-allocated scratch buffers (zero per-frame heap allocations).
- **Analytical Spring-Damper Physics:** Uses a closed-form critically damped harmonic oscillator (`SpringDamper3d`, ζ = 1.0) over camera-local offsets for overshoot-free transitions between `COCKPIT`, `CHASE`, and `FREE_LOOK` modes, paired with a bounded acceleration-only G-force kick.
- **5-Ray Near-Plane Collision Avoidance:** Sweeps a center ray plus 4 near-plane corner rays (`CameraController` + `MinecraftCameraRaycaster`) with wall padding and asymmetric recovery (instant pull-in on obstacle hit, smooth glide-out when clear).
- **Speed-Reactive Dynamic FOV:** Smoothly scales vertical FOV based on instantaneous world velocity (`ViewportEvent.ComputeFov`).

### 2. Quaternion PD Flight Controller
- **Dual Steering Modes:**
  - `MOUSE_AIM` — War Thunder-style flight instructor with 3D aim-cone clamping (`42°`), automatic horizon leveling (faded near `±90°` pitch to avoid roll singularities), and coordinated turn banking.
  - `FPV_ACRO` — Direct 6-DoF aerobatic mouse steering with full manual pitch, yaw, and roll freedom.
- **Shortest-Arc Attitude Error:** Computes body-local error directly on S³ via `q_err = q_curr⁻¹ · q_aim` with double-cover sign correction (`w >= 0`), driving a discrete PD control law (`u = Kp · e − Kd · ω`).
- **Clean Input Isolation:** Intercepts raw mouse deltas in `EntityTurnMixin` without spinning the standing player's head and suppresses ground movement while linked, transmitting compact 28-byte binary C2S packets (`DroneInputPayload`) at 20 TPS.

### 3. Multi-Pass GLSL Optical Shaders (`optics.fsh`)
Processes the full 3D world at `RenderLevelStageEvent.Stage.AFTER_LEVEL` before 2D HUD overlays render:
- **Hardware Z-Buffer Linearization:** Inverts OpenGL's non-linear perspective depth buffer into linear view-space distance in blocks.
- **Dual-Channel 3×3 Sobel Convolution:** Fuses BT.709 luminance gradients with linearized depth discontinuities to detect both surface detail and crisp 3D silhouettes.
- **5 Real-Time Sensor Modes:** `OFF`, `FLIR_WHOT` (White-Hot thermal with atmospheric falloff, scanlines, and grain), `FLIR_IRON` (5-stop Ironbow false-color LUT), `DEPTH` (linearized depth map), and `SOBEL` (LiDAR-style edge glow).

### 4. Off-Screen FBO Picture-in-Picture (PiP) Nose Camera
- **Nested Render-to-Texture Pass:** Hooks `GameRenderer.renderLevel` (`GameRendererMixin`) to redirect `mainRenderTarget` (`MinecraftAccessor`) into a 1/3-scale off-screen `TextureTarget` (color + depth attachments) rendered from the drone's nose (`COCKPIT`, fixed `60°` lens FOV).
- **Independent Optical Pipeline:** Runs its own dedicated `PostChain` so the main viewport and top-right `NOSE CAM` can operate in completely different optical modes simultaneously.
- **OpenGL State Isolation:**
  - `RenderTargetMixin` enforces `glViewport` whenever vanilla rebinds `pipTarget` with `setViewport = false` after clearing full-screen auxiliary buffers.
  - RGB-masked alpha clear (`RenderSystem.colorMask(false, false, false, true)`) restores sky alpha to `1.0` in a single GPU call before HUD blitting.

### 5. Avionics HUD & Procedural Drone Renderer
- **Optical-Matched Tactical HUD:** Computes live pinhole focal length `f_px = (H / 2) / tan(FOV / 2)` to project a roll-stabilized artificial horizon, pitch ladder, and 3D `MOUSE_AIM` reticle accurately onto the world.
- **Live Telemetry Panel:** Displays mode, world position, raw quaternion `(w, x, y, z)`, unit norm `|q|`, forward vector, Euler attitude, active optics/control modes, speed (`b/s`), dynamic FOV, and FPS.
- **Procedural 3D Quadrotor:** `DroneRenderer` emits the chassis, optical nose sensor, tail beacon, X-frame arms, and counter-rotating blades directly via vertex buffers with SLERP smoothing and automatic self-culling in `COCKPIT` and PiP passes.

---

## Controls

| Key | Action |
| :--- | :--- |
| **`R`** | Link / disconnect nearest drone within 64 blocks |
| **`V`** | Cycle camera mode (`CHASE` → `FREE_LOOK` → `COCKPIT`) |
| **`M`** | Toggle flight control mode (`MOUSE_AIM` / `FPV_ACRO`) |
| **`G`** | Cycle main viewport optical shader (`OFF`, `FLIR_WHOT`, `FLIR_IRON`, `DEPTH`, `SOBEL`) |
| **`P`** | Toggle off-screen PiP nose camera monitor |
| **`O`** | Cycle PiP nose camera optical shader independently |
| **`H`** | Toggle top-left telemetry overlay |
| **`W` / `A` / `S` / `D`** | Forward, strafe left, reverse, strafe right (body-local thrust) |
| **`Space` / `Shift`** | Ascend / descend (body-local lift) |
| **`Mouse` / `Arrow Keys`** | Pitch & yaw steering (or 360° camera orbit in `FREE_LOOK`) |
| **`Z` / `C`** | Manual roll left / right (overrides auto-level while held) |

---

## Architecture

```text
src/main/
├── java/com/mercury/quatview/
│   ├── QuatView.java                        # Common mod entrypoint (entities & networking)
│   ├── QuatViewClient.java                  # Client hooks (HUD layers, FOV, reload listeners)
│   ├── api/
│   │   ├── ICameraTarget.java               # Engine-agnostic 6-DoF target contract
│   │   └── ICameraRaycaster.java            # Engine-agnostic raycast interface
│   ├── core/camera/                         # Pure math & control (zero Minecraft imports)
│   │   ├── CameraController.java            # SLERP, G-force kick, 5-ray collision, dynamic FOV
│   │   ├── QuaternionFlightController.java  # S³ PD attitude controller (MOUSE_AIM & FPV_ACRO)
│   │   ├── SpringDamper3d.java              # Analytical critically damped 3D oscillator
│   │   ├── CameraState.java                 # Double-precision pos + unit quaternion snapshot
│   │   └── CameraMode.java / FlightControlMode.java / VisionMode.java
│   ├── client/
│   │   ├── QuatViewCameraManager.java       # Main & PiP pass camera state router
│   │   ├── DroneControlHandler.java         # Input hijacking, hotkeys, 20 TPS PD packet loop
│   │   ├── MinecraftCameraRaycaster.java    # Voxel ClipContext adapter
│   │   ├── ModKeyMappings.java              # Key binding registration
│   │   ├── TacticalHudOverlay.java          # Pinhole-projected horizon, pitch ladder & reticle
│   │   ├── DebugHudOverlay.java             # Live quaternion & norm telemetry panel
│   │   ├── PipHudOverlay.java               # OpenGL FBO texture quad HUD monitor
│   │   ├── renderer/DroneRenderer.java      # Procedural SLERP-driven quadrotor renderer
│   │   └── shader/
│   │       ├── OpticsShaderManager.java     # Main viewport PostChain lifecycle & uniforms
│   │       └── PipCameraManager.java        # Off-screen TextureTarget FBO & nested render pass
│   ├── entity/
│   │   ├── DroneEntity.java                 # Server-authoritative 6-DoF quaternion physics
│   │   └── ModEntities.java                 # 1-tick sync interval entity registration
│   ├── network/
│   │   ├── DroneInputPayload.java           # 28-byte binary C2S flight control packet
│   │   └── ModNetwork.java
│   └── mixin/
│       ├── CameraMixin.java                 # Direct quaternion injection into vanilla Camera
│       ├── EntityTurnMixin.java             # Mouse delta interception without rotating player head
│       ├── GameRendererMixin.java           # Pre-level off-screen PiP render hook
│       ├── MinecraftAccessor.java           # Mutable mainRenderTarget accessor for FBO swap
│       └── RenderTargetMixin.java           # glViewport lock for 1/3-scale off-screen FBO
└── resources/assets/quatview/shaders/
    └── program/optics.fsh                   # GLSL 150 depth linearization, Sobel & FLIR shader
```
