<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Night mode (#76, M12): design

Status: approved, 2026-12-14. Approach A chosen by the owner (below).

## Intent

A Night mode in the viewfinder's mode strip that takes night photos **both handheld and on a
tripod** (the owner's requirement). When the phone is still, it uses much longer exposures than
Photo mode's dim-light rule allows today (12 frames × at most 167 ms = 2 s, ADR-0035), so night
scenes come out with far less noise. Like everything in Calotype, the photo is merged from real
frames and every step is recorded; nothing is invented (`generative` stays false).

Done when (issue #76): steadiness from the gyroscope chooses frame count and exposure; merge and
develop stay within the memory and time budgets; Night photos are marked for the gallery filter
and re-develop.

## Goals

- One Night mode that adapts to how still the phone is, from a hand to a tripod, with no switch.
- Handheld: longer frames than Photo mode when the hand allows, up to 4 s in total.
- Tripod (or phone resting on something): up to about 16 s in total, low ISO.
- Hot pixels from long exposures removed honestly (detected across frames, recorded).
- Figma screen 3 (node 4:149): status pill, countdown ring, Exposure / ISO / Frames chips, the
  short explanation, Stop exposure.
- Photo mode's behaviour and the hold-still path's existing rules (interruptions end a sequence
  with nothing saved; budgets in docs/performance-budgets.md) are kept.
- The record says Night (`capture_mode: "night"`), the gallery gets a Night filter, re-develop
  keeps the mode.

## Non-goals

- A single long frame (approach B), more than 12 frames (approach C), astro / star tracking.
- Making night photos brighter than the camera's own exposure (brightness is tone's job; the rule
  keeps exposure × ISO, as ADR-0035).
- Night on the front camera's screen flow, video, or Assist.
- Changes to Photo mode's rule.

## Anti-goals (a failure even if it works)

- Anything invented: no generative fill, no "AI night" detail. Hot-pixel removal only replaces a
  pixel with its same-colour neighbours and the record counts them.
- A tripod photo ruined by the press itself (the shake of tapping must not land in the frames).
- Breaking the memory budget (700 MB), or saving a half-made photo when a sequence is interrupted.

## Constraints (measured or from the phone)

- Redmi main camera: longest exposure 16 s per frame; the other cameras 0.4 s
  (`SENSOR_INFO_EXPOSURE_TIME_RANGE`). The ring holds 12 frames; 12 × 12 MP RAW develop in about
  3.2 s on the release build (docs/performance-budgets.md).
- Phones have no mechanical shutter: Figma's "last black shot" (dark frame) cannot be taken
  without covering the lens, so hot pixels are found across the frames instead.
- The exposure rule lives in the core (`calotype_pipeline::burst_exposure::plan`), shared with the
  desktop model (`calotype exposure`).
- After-press capture (`CameraController.takeManual`, ADR-0035) is all or nothing today; the
  hold-still budget is frames × exposure + 1.5 s slack.

## Approaches

| | What | Trade-off |
|---|---|---|
| **A (chosen)** | The existing exposure rule with Night limits; the gyroscope's motion decides frame length, from handheld to tripod; 12 frames; hot pixels found across frames | Reuses capture, merge, record and re-develop; memory unchanged; a bump spoils one frame, not the photo. Slightly more read noise than one long frame in near-total darkness |
| B | Tripod: one frame up to 16 s (Figma's design); handheld as A | Least read noise; but nothing to merge, hot pixels stay, a bump ruins it, highlights clip, re-develop has one frame |
| C | A with more than 12 tripod frames merged as they arrive | Lower noise; RAW frames could not all be kept for re-develop, merge reworked. Later, if A is too noisy |

Chosen A: it keeps the honest-camera model (everything merged and recorded) and the measured
budgets, and the Figma screen works with 16 s instead of 30 s.

## Design

### Exposure rule (core)

`plan` gains a mode input: `Photo` (today, unchanged) or `Night`. For Night:

- **No dim test.** Night always plans frames after the press (in bright light the ISO floor keeps
  frames short, so it degrades to a normal burst).
- **Frame length** = the longest whose predicted blur stays at 6 px (the same `blur_px` with OIS
  residual 0.4), capped by the ISO floor (exposure × ISO kept), the sensor's longest exposure and
  the **Night budget: 16 s ÷ 12 frames = 1.33 s** per frame.
- **Two regimes, chosen by motion** (the mean rate over the last 1 s, see below):
  - **Tripod** when the motion is at most **0.25 deg/s**: frames up to 1.33 s. At 0.23 deg/s the
    6 px rule itself allows 1.33 s (focal 2770 px, OIS residual 0.4), so on a still phone the
    budget, not the blur, sets the length.
  - **Handheld** otherwise: frames capped at **333 ms** (4 s in total), below what the blur rule
    alone would allow at 0.25 to 0.93 deg/s. A hand that is briefly very still must not get
    second-long frames it cannot hold; in practice the hand's motion sets a shorter length
    (about 0.2 s at 1.5 deg/s).
- **Gyroscope floor:** a still phone does not read zero (`meanRateDegPerS` removes no bias). The
  Redmi read **0.05 deg/s** while resting before the OIS A/B (`CalotypeExposure`, 2026-12-14,
  docs/tests/ois.md run), well under 0.25, so no Night-only bias correction is needed; the
  measuring step checks it on a real tripod.
- **Motion window:** Night measures over the last 1 s (Photo: 0.5 s), so a short still moment in
  the hand does not read as a tripod. Photo mode's input is unchanged.
- **No gyroscope:** Night is not offered (the mode strip leaves it out); the rule's Night branch
  returns the ring with "night, no gyroscope" for completeness. Every phone Calotype targets has one.
- Rule names in the record: "night, handheld: longest frames the motion allows", "night,
  handheld: 12 frames in the 4 s budget", "night, tripod: longest frames the motion allows",
  "night, tripod: 12 frames in the 16 s budget", "night, <regime>: longest frames at the lowest
  ISO", "night, no gyroscope: the camera's exposure".

### Press shake (tripod)

When the plan is tripod, the capture starts only once the gyroscope's rate has stayed at or
under 0.25 deg/s for 0.5 s after the press (the tap's shake has died away), at most 2 s; the status pill
says "Settling…" meanwhile. If it never settles, the plan is redone as handheld. The volume key
shutter (#102) helps the same way.

### Capture

- `takeManual` with the Night plan: 12 identical frames, AE off, focus and white balance held, OIS
  on (as ADR-0035), hold-still budget = frames × exposure + 1.5 s.
- **Stop exposure** (Figma): ends the sequence and keeps the frames already delivered if there are
  at least `MIN_FRAMES`, otherwise nothing is kept and the status says so. This relaxes
  all-or-nothing for Night's Stop only; screen leave, lens switch and timeouts stay all or nothing.
- The ring's repeating request resumes afterwards as today.
- **Interruptions keep today's after-press behaviour** (ADR-0035, `HoldStill.kt`): leaving the
  screen, the app going to the background or the screen turning off, or a lens switch, ends the
  sequence with no photo and the status "Night photo stopped"; nothing half-made is saved.
  The memory gate (ADR-0031) is checked at the press only, as today. Heat and storage alerts
  (ADR-0039) show but do not stop a sequence. Stop during "Settling…" cancels before any frame.
  The timeout is settle wait (at most 2 s) + frames × exposure + 1.5 s.

### Hot pixels (core, new step `hot_pixels`)

Before alignment, on the raw frames: a pixel is hot when it is above its four nearest same-colour
neighbours' median by more than 8 × that colour's noise (from the noise model) **in every frame**.
Hot pixels are replaced by that median in every frame. Applied when the frame exposure is ≥ 250 ms
(where the Redmi starts to show them; to be checked on the phone). The record step lists the
count and the rule. Stars on a 16 s tripod burst move about 3 px, so they are not in the same
pixel in every frame and are kept (to verify on a night sky).

### Merge and develop

Unchanged: 12 frames, the same alignment, merge and finishing steps. Memory and develop time stay
those of a 12-frame burst.

### Record

- `capture_mode: "night"` (`CaptureMode.Night`), before signing.
- `burst_exposure` as today, with the Night rule and the motion window.
- New step `hot_pixels` (count, threshold, exposure gate). Stopped early: `frames_captured` says
  how many, and `burst_exposure` notes "stopped by the user after n of 12".

### UI (Figma screen 3, node 4:149)

```
  ┌──────────────────────────────────────┐
  │   ⟂ Phone is steady · tripod mode    │   pill: tripod / "Hold steady · handheld" / "Settling…"
  │                                      │
  │            ╭────────╮                │
  │           │   12 s   │               │   countdown ring, amber, fills as frames arrive
  │           │ of 16 s · keep still │   │
  │            ╰────────╯                │
  │                                      │
  │ [Exposure 1.3 s] [ISO 135] [Frames 12]│  chips: the plan, live
  │ Holding the phone by hand? Night takes│
  │ shorter frames and combines them.     │  copy updated: no "black shot", no "15 shots"
  │          ( Stop exposure )            │
  └──────────────────────────────────────┘
```

- Mode strip: Photo · Night · Assist. Before the press Night looks like the viewfinder with the
  pill and chips showing the plan for the current motion; the countdown screen appears on press.
- Copy changes to Figma: "of 16 s" (not 30 s), "1 long" becomes "12", the explanation drops the
  black shot and 15 shots. The Figma file is updated to match (ADR-0014).
- Accessibility: the countdown is announced at start ("Night photo, 16 seconds, keep still") and
  at the end, not every second; Stop is a labelled button; reduced motion: the ring jumps.

### Gallery and re-develop

- Gallery filter chip "Night" (`PhotoKind.Night` from `CaptureMode.Night`).
- Re-develop already keeps the record's mode (`Redevelop.kt`); hot pixels are found again from the
  kept frames.

## Measuring (docs/tests/night.md)

On the Redmi, dark room and outdoors at night:
1. Tripod: Night vs Photo, same scene: shadow noise, detail, hot-pixel count; develop time and
   native heap peak (budgets).
2. Handheld: Night vs Photo, 10 shots each: noise and sharpness.
3. Press shake: tripod shots tapped vs volume key, with and without the settle wait.
4. A night sky if possible: stars kept, not removed as hot pixels.

## Left to the builder

- Module placement per FSD (rule in `calotype-pipeline`, hot pixels in `calotype-merge` or
  `calotype-image`, Night screen in `pages/viewfinder` or a new widget), names and test layout.
- Exact chip formatting, rounding of displayed exposure and ISO.
- The ADR (new ADR-0044) recording the Night rule, hot pixels and Stop.
