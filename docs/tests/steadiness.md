# Steadiness arc and volume-key shutter (#102)

The shutter ring's amber arc shows how steady the hand is: full when one burst frame at the
camera's current exposure would blur by at most 6 px (the burst rule's budget, ADR-0035), empty at
18 px or more, from the last 0.3 s of the gyroscope (ADR-0040). The volume keys take a photo while
the viewfinder is shown. Unit tests: `SteadinessTest` (the fill), `VolumeKeysTest` (the keys),
`SteadinessA11yTest` (state "Steady" / "Hold still" with hysteresis (steady from 0.9, back below 0.7, held 1 s), no live region, no animation when animations are off).

## Method (on the Redmi, coordinator)
Debug build; `adb logcat -s CalotypeBlur CalotypeExposure` for each burst's predicted blur.
1. Arc vs motion: hold the phone still, then sway slowly, then shake; note the arc (full / part / empty)
   with the gyro rate in `CalotypeExposure` (`motion=`). Expect full below about the rate where
   rate × focal × exposure = 6 px (1.77 deg/s at 70 ms and focal 2770 px, 4.4 deg/s with OIS).
2. Arc full vs not: 20 bursts each in dim light (1/14 to 1/25 s), tapping with the arc full, and
   tapping with the arc below half. Per burst: predicted blur of the reference frame
   (`CalotypeBlur`), and sharpness of the result (as in sharp-tile-merge.md).
3. Tap vs volume key: 20 bursts each, same scene, arc full at the press. Same two numbers.
4. Animations off (Settings > Accessibility > Remove animations): the arc must jump, not ease.
5. TalkBack: focus the shutter; it reads "Take photo", then "Steady" or "Hold still". No
   announcements while the arc moves. Volume keys elsewhere (Settings, Photos) still change the volume.

## Results (Redmi, 2026-12-14, dim room, handheld, OIS on)

30 bursts, shutter fired by `adb shell input keyevent 24` (the volume-key path) every 12 s: 20
held still, then 10 moving the phone on purpose. The arc at the press is logged by debug builds
(`CalotypeExposure: press: steadiness=…`). "Reference blur" is the gyro's `predicted_blur_px` of the
reference frame (`CalotypeBlur`); it ignores OIS, so it reads about 2× the burst plan's `blur_px`.

| Arc at the press | Bursts | Gyro rate at the press (deg/s) | Reference blur, median (px) | Result |
|---|---|---|---|---|
| Full (1.0) | 20 | 1.2–2.4 (one 3.9) | 11.7 | 19 of 20 taken after the press (167 ms frames, ISO ~1100); sharp |
| Part (0.62–0.98) | 5 | 5.3–9.8 | 20.9 | short ring frames (60 ms, ISO ~3000) |
| Below half (0–0.37) | 5 | 12–21.6 | 38.1 | ring frames; visibly smeared |

- **The arc tracks motion.** The fill falls steadily as the rate rises: full up to about 5 deg/s at the
  60 ms preview exposure (expected 4.4 deg/s at 70 ms, so 5.2 at 60 ms), empty from about 15 deg/s.
  The reference blur doubles from full to part, and again from part to below half.
- **Full at the press does not guarantee a still burst.** One of the 20 full presses moved during the
  2 s after the press (reference blur 27, frames 40–100 px); the frame scoring dropped the worst.
- **Result sharpness.** Detail per contrast (face-test.py's `detail`) ranked the moving shots *higher*
  (0.19–0.21 against 0.16): the moving shots point at other, higher-contrast parts of the room, and
  their ISO 3000 noise adds gradients. A centre crop of a full-arc shot next to a below-half one shows
  the opposite (sharp vs. smeared text). The proxy does not work across different framings; the
  reference blur is the measure here.
- **Volume key:** fired the shutter on all 30 presses with the viewfinder shown.

Still to do (needs a hand on the phone): tap vs. volume key (step 3), animations off (step 4) and
TalkBack (step 5). Steps 1–2 are done above.
