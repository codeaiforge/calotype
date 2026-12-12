# Feature-Sliced Design (FSD) in Calotype

FSD organises code by **layers** (how broad a responsibility is), **slices** (business domain) and **segments** (technical role). We adapt it from its web origins to Android Gradle modules.

## Layers (top may import bottom, never the reverse)

| Layer | Gradle path | Holds | Example slices |
|---|---|---|---|
| **app** | `:app` | Application, DI graph, navigation host, theme, global providers | — |
| **pages** | `:pages:<slice>` | One screen = one slice; composes widgets & features | viewfinder, review, gallery, trash, storage, settings, onboarding, legal, calibration, redevelop, assist, help, hardware (debug only) |
| **widgets** | `:widgets:<slice>` | Large self-contained UI blocks reused across pages | shutter-bar, lens-switcher, mode-strip, exposure-readout, frame-meter, processing-card, photo-record, compare-slider |
| **features** | `:features:<slice>` | One user action with business value | capture-photo, switch-lens, toggle-overlays, manual-exposure, redevelop-photo, calibrate-lens, share-with-credentials, edit-in-another-app, describe-scene, manage-storage, grant-permissions |
| **entities** | `:entities:<slice>` | Business objects + their state & small UI | photo, burst, lens, camera-session, processing-record, overlay-settings, consent |
| **shared** | `:shared:<segment>` | No business logic; infrastructure | ui (design system), camera, gl, native, ml, storage, c2pa, a11y, lib, config, hardware |

(The deprecated FSD `processes` layer is not used.)

## Segments inside a slice (Kotlin packages)

```
features/capture-photo/src/main/kotlin/com/codeaiforge/calotype/features/capturephoto/
├── api/          ← PUBLIC API: the only package other modules may import
│   └── CapturePhoto.kt        (interface + @Composable entry points + public models)
├── ui/           ← internal composables
├── model/        ← internal state holders (ViewModel / StateFlow), reducers
├── data/         ← internal repositories / data sources (FSD "api" segment = backend access)
├── lib/          ← internal helpers
└── config/       ← internal constants, feature flags
```

Everything outside `api/` is `internal`. Module visibility plus the Konsist rules enforce it.

## Rules (enforced in CI by Konsist + Gradle)

1. **Downward imports only**: `app → pages → widgets → features → entities → shared`.
2. **No cross-imports within a layer**: `:features:capture-photo` must not depend on `:features:switch-lens`. Combine them in a widget or page instead.
3. **Public API only**: imports from another slice must target `…<slice>.api.*`.
4. **shared has no business words**: no `Photo`, `Burst`, `Lens` types in `shared`.
5. **Pixels never enter Compose**: only `shared/gl` and `shared/native` touch frame buffers.
6. **State flows down, events flow up**: pages own screen state; features expose `suspend` actions + `StateFlow`.
7. **Each page slice has an `a11y` test** (TalkBack labels, touch targets ≥ 48 dp).
8. **Hardware is probed in `shared/hardware`** (Camera2 ids and characteristics in `shared/camera`): other slices ask the `Hardware` snapshot (ADR-0029). Applies to new code; older probes are listed in the Konsist rule until migrated.

## Mapping the design canvas to slices

| Canvas screen | Page | Main widgets | Features | Entities |
|---|---|---|---|---|
| 1 Viewfinder | viewfinder | exposure-readout, frame-meter, lens-switcher, mode-strip, shutter-bar | capture-photo, switch-lens, toggle-overlays | camera-session, lens, overlay-settings |
| 2 Review | review | compare-slider, photo-record | edit-in-another-app | photo, processing-record |
| 3 Night | viewfinder (night state) | processing-card | capture-photo | burst |
| 4 Pro | viewfinder (pro state) | exposure-readout | manual-exposure, toggle-overlays | camera-session |
| 5/15 Assist | assist | shutter-bar | describe-scene, capture-photo | photo, consent |
| 6 First launch | onboarding | — | grant-permissions | consent |
| 7 After the shutter | viewfinder | processing-card | capture-photo | burst |
| 8 Photos | gallery | — | redevelop-photo, manage-storage | photo |
| 9 Settings | settings | — | toggle-overlays, manage-storage | consent, overlay-settings |
| 10 Heat + storage | viewfinder (alerts) | — | manage-storage | camera-session |
| 11 Camera access off | onboarding (denied) | — | grant-permissions | consent |
| 12 Re-develop | redevelop | compare-slider | redevelop-photo | burst, processing-record |
| 13 Calibration | calibration | — | calibrate-lens | lens |
| 14 Photo record | review (sheet) | photo-record | share-with-credentials | processing-record |
| 16–18 Privacy/legal | legal | — | grant-permissions | consent |
| 25 Photo viewer | viewer | photo-record | share-with-credentials, edit-in-another-app | photo, processing-record |
| 29 Share options | viewer (sheet) | — | share-with-credentials | photo, burst, processing-record, consent |
| 36 Camera in use | onboarding (busy; also from Assist, Calibration) | — | — | — (shared/camera `CameraState.InUse`) |
| 38 No RAW on this phone | onboarding (no RAW, once) | — | — | — (shared/camera `cameraFacts`) |
| 39 Edit in another app | review, viewer (sheet) | — | edit-in-another-app | photo |
| 32 Self-timer countdown | viewfinder (timer) | shutter-bar | capture-photo | camera-session |
| 33 Photo options | viewfinder (sheet) | — | capture-photo, redevelop-photo | camera-session, processing-record |
| 43 How Calotype works | help (from Settings › Help) | — | — | — |
