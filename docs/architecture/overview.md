# Architecture overview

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
