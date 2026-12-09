# Architecture overview

## Principles

1. **Layers by speed**: UI (Compose) never touches pixels; the viewfinder is a GPU surface; pixels are processed only in Rust.
2. **Zero-copy frames**: Camera2 `ImageReader` (RAW_SENSOR) → `HardwareBuffer` → Rust via `AHardwareBuffer` (no JVM byte arrays for frames).
3. **One pipeline, two hosts**: `calotype-pipeline` runs identically in `calotype-cli` (desktop, DNG files) and on the phone (via `calotype-ffi`). Every image-quality change is developed and tested on desktop first.
4. **Honest by construction**: every stage appends to a `ProcessingRecord`; the UI only displays what the record says. C2PA manifest is generated from the same record.
5. **Graceful degradation**: GPU → CPU fallback; RAW → YUV fallback; burst size adapts to thermal state.
6. **Accessibility is a feature, not a mode switch**: every control has semantics; Assist mode is built on the same entities.

## 5.1 System context

```mermaid
flowchart LR
  user([Photographer / Assist user])
  app[Calotype Android app]
  cam[(Camera HAL\nMediaTek ISP)]
  store[(MediaStore / app storage)]
  online[(Optional online\ndescription service)]
  share([Other apps / people])

  user -- taps, voice, haptics --> app
  app -- Camera2: RAW bursts, manual 3A --> cam
  app -- JPEG/HEIC + DNG + record + C2PA --> store
  app -. opt-in only, one downscaled photo .-> online
  app -- share with Content Credentials --> share
```

## 5.2 Containers

```mermaid
flowchart TB
  subgraph Android["Android app (Kotlin, proprietary)"]
    UI["Compose UI\n(FSD layers)"]
    VF["Viewfinder\nOpenGL ES surface + overlay shaders"]
    CAM["Camera controller\nCamera2 + ZSL RAW ring buffer"]
    ML["ML runtime\nLiteRT GPU delegate"]
    STO["Storage + C2PA signer"]
  end
  subgraph Core["Rust core (Apache-2.0)"]
    FFI["calotype-ffi (UniFFI)"]
    PIPE["calotype-pipeline"]
    GPU["calotype-gpu (wgpu / CPU)"]
  end
  CLI["calotype-cli (desktop)"]

  UI --> VF
  UI --> CAM
  CAM -- HardwareBuffer --> FFI
  FFI --> PIPE --> GPU
  ML -- masks, WB, faces --> FFI
  PIPE -- image + ProcessingRecord --> STO
  CLI --> PIPE
```

## 5.3 Capture → photo sequence

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant V as viewfinder page
  participant F as capture-photo feature
  participant C as shared/camera (ZSL buffer)
  participant M as shared/ml
  participant R as Rust calotype-pipeline
  participant S as shared/storage

  U->>V: press shutter
  V->>F: capture()
  F->>C: take last N RAW frames (+ metadata)
  C-->>F: Burst(frames, timestamps, gyro)
  F-->>V: haptic + "Ready for next shot" (no waiting)
  F->>M: faces, segmentation, WB on preview-size image
  M-->>F: masks + illuminant
  F->>R: develop(burst, masks, settings)
  R->>R: align → merge → demosaic → WB/CCM → local tone map → sharpen
  R-->>F: image + ProcessingRecord
  F->>S: save JPEG/HEIC + keep DNG burst + record + C2PA
  S-->>V: thumbnail ready (progress ring completes)
```

## 5.4 Processing pipeline (Rust)

```mermaid
flowchart LR
  A[RAW burst\n8–15 frames\nunderexposed] --> B[Reference frame\nselection\nsharpest via gyro + gradient]
  B --> C[Pyramid tile alignment\n4 levels, 16/32 px tiles]
  C --> D[Robust merge\nWiener / per-tile weights\nghost rejection]
  D --> E{zoom > 1.4×?}
  E -- yes --> F[Multi-frame\nsuper-resolution]
  E -- no --> G[Demosaic]
  F --> H
  G --> H["White balance + CCM\n(ML illuminant)"]
  H --> I[Local tone mapping\nexposure fusion,\nsegmentation-aware]
  I --> J[Face-aware NR + sharpen\nno smoothing on skin]
  J --> K[Lens corrections\ndistortion / shading]
  K --> L[Output + ProcessingRecord]
```

## 5.5 Capture session state machine

```mermaid
stateDiagram-v2
  [*] --> Closed
  Closed --> Opening: permission granted
  Opening --> Previewing: session configured
  Previewing --> Capturing: shutter
  Capturing --> Previewing: burst taken (processing continues in background)
  Previewing --> LongExposure: Night + tripod detected
  LongExposure --> Previewing: done / cancelled
  Previewing --> Throttled: thermal ≥ SEVERE
  Throttled --> Previewing: cooled
  Previewing --> Closed: app backgrounded
  Opening --> Error: camera unavailable
  Error --> Closed
```

## 5.6 Android module dependency graph (FSD)

```mermaid
flowchart TB
  app --> pages
  pages --> widgets
  pages --> features
  pages --> entities
  widgets --> features
  widgets --> entities
  features --> entities
  app & pages & widgets & features & entities --> shared
  shared_native["shared/native (UniFFI → Rust)"]
  shared --- shared_native
```

Rule: an arrow means "may import". Nothing points upward; slices on the same layer never import each other.

## Repository layout

The Android modules follow the FSD layers in [fsd-guide.md](fsd-guide.md); `core/` crates are described in [pipeline.md](pipeline.md).

```
calotype/
├── README.md
├── LICENSE
├── NOTICE
├── CLAUDE.md                       # instructions for Claude Code sessions
├── CONTRIBUTING.md                 # Conventional Commits, ADR process, FSD rules
├── SECURITY.md                     # vulnerability reporting, 90-day disclosure
├── CODE_OF_CONDUCT.md              # Contributor Covenant 2.1
├── .editorconfig  .gitignore  .gitattributes
├── .github/
│   ├── workflows/ci.yml
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── ISSUE_TEMPLATE/{bug.yml,feature.yml}
├── docs/                         # UI design lives in Figma, not in the repo (ADR-0014)
│   ├── architecture/
│   │   ├── overview.md
│   │   ├── fsd-guide.md
│   │   └── pipeline.md
│   ├── adr/
│   │   ├── 0000-template.md        # MADR template
│   │   └── 0001…0012-*.md
│   ├── device-notes/redmi-note-14-5g.md
│   ├── privacy/data-inventory.md
│   ├── performance-budgets.md
│   ├── ui-design.md                # index of the Figma file
│   └── VERSIONS.md                 # every pinned version + date looked up
├── core/                           # Rust workspace (Apache-2.0)
│   ├── Cargo.toml                  # workspace
│   ├── rust-toolchain.toml         # pinned stable
│   ├── deny.toml                   # cargo-deny: licenses + advisories
│   ├── crates/
│   │   ├── calotype-image/               # image types: RawFrame, Bayer, Plane<T>, metadata
│   │   ├── calotype-dng/                 # DNG read (desktop) / write helpers
│   │   ├── calotype-align/               # tile-based pyramid alignment
│   │   ├── calotype-merge/               # robust merge (Wiener / weights), super-res
│   │   ├── calotype-finish/              # demosaic, white balance, color matrix, local tone map, sharpen
│   │   ├── calotype-gpu/                 # wgpu kernels + CPU (NEON) fallbacks behind one trait
│   │   ├── calotype-pipeline/            # orchestration + ProcessingRecord (the "what was done" log)
│   │   ├── calotype-ffi/                 # UniFFI bindings for Android
│   │   └── calotype-cli/                 # desktop tool: `calotype develop burst/*.dng -o out.jpg --record out.json`
│   ├── testdata/                   # small synthetic bursts (git-lfs for real DNGs)
│   └── benches/
├── android/                        # Gradle multi-module project (proprietary)
│   ├── settings.gradle.kts  build.gradle.kts  gradle.properties
│   ├── gradle/libs.versions.toml   # version catalog — the ONLY place versions live
│   ├── build-logic/                # convention plugins (android-app, android-lib, compose, fsd-slice)
│   ├── app/                        # FSD layer: app
│   ├── pages/{viewfinder,review,gallery,settings,onboarding,legal,calibration,redevelop,assist}/
│   ├── widgets/{shutter-bar,lens-switcher,mode-strip,exposure-readout,frame-meter,processing-card,photo-record,compare-slider}/
│   ├── features/{capture-photo,switch-lens,toggle-overlays,manual-exposure,redevelop-photo,calibrate-lens,share-with-credentials,describe-scene,manage-storage,grant-permissions}/
│   ├── entities/{photo,burst,lens,camera-session,processing-record,overlay-settings,consent}/
│   ├── shared/{ui,camera,gl,native,ml,storage,c2pa,a11y,lib,config}/
│   └── baselineprofile/
├── models/                         # ML models + model cards (README per model, license, eval)
└── tools/
    ├── camprobe/                   # device capability tests (ADR-0012)
    └── scripts/                    # build-native.sh, pull-bursts.sh, golden-update.sh
```
