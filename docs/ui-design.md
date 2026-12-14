# UI design

**Single source of truth: the Figma file [Calotype — App UI](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI)** ([ADR-0014](adr/0014-figma-ui-source-of-truth.md)).
The repository holds no exported copy of the design. When this index and Figma disagree, Figma wins; fix the index.

Read frames with the Figma MCP tools (`get_design_context` on the node id, `get_variable_defs` for tokens). Frames are 390×844 dp (Settings 390×960); Figma px map 1:1 to dp.

## Pages

| Page | Holds |
|---|---|
| Screens | Screens 1–18 and 25–44 (41–44 marked “later”), one frame each, named `<page slice> — <number> · <title>` |
| Components | Shared components, mapped to widgets and `shared/ui`; also holds screens 19–23 (confirmations and undo) and the confirmation rule |
| Read me | Designer notes (empty at 2026-12-09) |

The Screens page also holds the designer's [Decisions — library, interactions, system](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-726) note for screens 25–44.

## Screens

| # | Frame | FSD page slice |
|---|---|---|
| 1 | [Viewfinder](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=4-2) | viewfinder |
| 2 | [Review — before/after](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=4-95) | review |
| 3 | [Night — tripod exposure](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=4-149) | viewfinder (Night mode), widgets/night-countdown |
| 4 | [Pro — manual controls](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=5-58) | viewfinder (pro) |
| 5 | [Assist — low-vision mode](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=5-174) | assist |
| 6 | [First launch](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=5-201) | onboarding |
| 7 | [After the shutter](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=6-80) | viewfinder (after shutter) |
| 7b | [Next shot waits for memory](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=63-510) | viewfinder (after shutter, ADR-0031) |
| 8 | [Photos](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=6-104) | gallery |
| 9 | [Settings (390×1051)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=6-166) | settings |
| 10 | [Heat + storage](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=7-95) | viewfinder (alerts) |
| 11 | [Camera access off](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=7-117) | onboarding (camera denied) |
| 12 | [Re-develop kept photos](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=7-130) | redevelop |
| 13 | [Ultra-wide calibration](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=8-99) | calibration |
| 14 | [Photo record + Content Credentials](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=8-179) | review (record sheet) |
| 15 | [Assist — photo description](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=9-99) | assist (result) |
| 16 | [Privacy & legal](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=9-119) | legal |
| 17 | [Online feature opt-in](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=9-166) | legal (online opt-in) |
| 18 | [Location explanation](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=7-173) | legal (location) |
| 19 | [Delete photo → Undo](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-124) | review (deleted, undo) |
| 20 | [Delete all app data](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-180) | legal (confirm delete) |
| 21 | [Free kept raw frames](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-241) | viewfinder (alerts, confirm) |
| 22 | [Stop calibration](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-278) | calibration (confirm cancel) |
| 23 | [Use new versions → Undo](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-367) | redevelop (applied, undo) |
| 24 | [Front camera (selfie)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=21-154) | viewfinder (front camera) |
| 25 | [Photo viewer (100% detail)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=37-107) | viewer |
| 26 | [Select photos](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=37-159) | gallery (select) |
| 27 | [Recently deleted](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=37-267) | trash |
| 28 | [Storage (kept raw frames)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=37-303) | storage |
| 29 | [Share options](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=37-353) | viewer (share) |
| 30 | [Tap to focus, AE/AF lock](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=38-128) | viewfinder (focus lock) |
| 31 | [Zoom (honest past 2×)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=38-235) | viewfinder (zoom) |
| 32 | [Self-timer countdown](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=38-360) | viewfinder (timer) |
| 33 | [Photo options (aspect, timer, resolution)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=38-461) | viewfinder (options) |
| 34 | [Portrait (labelled blur)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=38-575) | viewfinder (portrait) |
| 35 | [Opened from the lock screen](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-391) | viewfinder (locked) |
| 36 | [Camera in use by another app](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-491) | onboarding (camera busy) |
| 37 | [Frames could not be combined](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-504) | review (merge failed) |
| 38 | [This phone does not give apps RAW](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-565) | onboarding (no RAW) |
| 39 | [Edit in another app](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-582) | review (edit) |
| 40 | [Calotype Pro (one-time unlock)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=39-686) | pro |
| 41 | [Video recording (later)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=40-454) | viewfinder (video) |
| 42 | [Quick Settings tile + home widget (later)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=40-559) | system |
| 43 | [How Calotype works](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=40-598) | help |
| 44 | [Assist voice & haptics (later)](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=40-619) | assist (voice settings) |

## Components

| Component | Lands in |
|---|---|
| [Viewfinder image placeholder](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-2) | `shared/gl (live preview surface)` |
| [Shutter / Assist](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-4) | `widgets/shutter-bar` |
| [Shutter / Main](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-54) | `widgets/shutter-bar` |
| [Shutter / Compact](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-78) | `widgets/shutter-bar` |
| [Back button](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-6) | `shared/ui` |
| [Badge](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-9) | `shared/ui` |
| [Photo tile](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-11) | `shared/ui` |
| [Switch / On](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-13) | `shared/ui` |
| [Exposure readout](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-15) | `widgets/exposure-readout` |
| [Tool chips](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-22) | `shared/ui` |
| [Level indicator](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-31) | `shared/gl (overlay shader)` |
| [Frame buffer meter](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-34) | `widgets/frame-meter` |
| [Mode strip](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-48) | `widgets/mode-strip` |
| [Histogram](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-59) | `shared/gl (drawn as an overlay shader, ADR-0006)` |
| [Lens switcher](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=2-80) | `widgets/lens-switcher` |
| [Dialog](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-119) | `shared/ui` (`CalotypeDialog`, `DialogTone`) |
| [Snackbar / Undo](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=17-120) | `shared/ui` (`UndoSnackbar`) |
| [Camera flip](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI?node-id=21-147) | `features/switch-lens` (`CameraFlip`) |

## Tokens

Figma variables and text styles are implemented in `android/shared/ui` under the same names, so a token can be traced both ways. Read the values from Figma, not from this page.

| Family | Figma names (as of 2026-12-09) |
|---|---|
| Colour | `color/bg/canvas`, `color/surface/{1,2,4,6}`, `color/text/{primary,secondary,tertiary}`, `color/border/{default,strong}`, `color/accent/{default,tint-12}`, `color/scrim/{60,75}`, `color/white/20` |
| Radius | `radius/{6,8,12,16,22,40}` |
| Text (Inter) | `Text/12 Regular`, `Text/12 Medium`, `Text/13 Regular`, `Text/14 Medium`, `Text/14 Semibold` |
| Readout (Space Grotesk, every exposure reading) | `Readout/11 Semibold`, `Readout/12 Regular`, `Readout/13 Regular` |

Character: an honest instrument. Dark, quiet chrome; one amber accent (`color/accent/default`) used only for what is active.

## Confirmations (Figma rule, Components page)
A dialog only for what cannot be undone (delete all data, delete kept raw frames, discard calibration
progress). Everything recoverable uses the Undo snackbar instead (delete → trash, replace versions).
