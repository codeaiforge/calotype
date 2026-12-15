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

## Tap vs. volume key (Redmi, 2026-12-15, dim room, handheld, OIS on)

Step 3, by hand: the shutter tapped, then a volume key pressed, meant to wait for a full arc each
time. The arc was not visible on the phone yet (fixed below), so the presses waited on nothing; the
arc's value at each press is logged all the same. The
press kind is read from the system's input log (`MIUIInput`: a touch `ACTION_UP` or a `KeyEvent`
just before each `press:` line). 38 bursts: 16 taps, then 22 volume-key presses.

| Press | Bursts | Arc at the press | Gyro rate at the press, median (deg/s) | Burst source | Reference blur, median (px) | Frame blur, median (px) | Frames dropped, median |
|---|---|---|---|---|---|---|---|
| Tap | 16 | full on 12, ≥ 0.9 on 15 | 3.1 | 9 after the press (99–167 ms, ISO 2300–3900), 7 ring | 7.8 | 12.8 | 3.5 |
| Volume key | 22 | full on 0, ≥ 0.9 on 2 (0.0–0.97) | 8.7 | all 22 ring (60–70 ms, ISO 3400–6600) | 7.0 | 15.4 | 6 |

- **Pressing the side key shakes the phone more than tapping the screen.** The arc was never full at
  a key press, though it was full before it: the squeeze reaches the gyroscope's last 0.3 s before
  the key event does. (With `adb shell input keyevent`, no finger, the arc was full on 19 of 20.)
- **The ring keeps key presses sharp.** The shake makes every key burst take ring frames from before
  the press, so the reference blur is no worse than a tap's (7.0 against 7.8 px). The cost is noise:
  ring frames are 60–70 ms at about ISO 5500, against 99–167 ms at about ISO 3000 for taps that waited.
- **One burst (a tap) took a stray frame as its reference:** frame 1 of `085732_494` was 10 ms at
  ISO 100 among 113 ms frames (sharpness 0, predicted blur 1.1 px, so the least blurred). The photo
  is one dark frame lifted 16×. Fixed in the pipeline: frames far from the burst's exposure are left out.

## The arc on the phone (2026-12-15)

The arc had never shown on the Redmi: two bugs, both fixed.
- **Drawn under the ring.** `Modifier.border` draws over the content, so the 4 dp grey ring hid the
  4 dp amber arc exactly (a faint amber fringe only). The ring is now drawn behind it.
  `SteadinessArcPixelTest` reads the top of the ring at fill 1: grey before, amber after.
- **Blinking out.** The fill needs the newest RAW frame's exposure, and that frame often arrives
  before its capture result: 30% of the 100 ms polls had no exposure, so no arc, and none for
  seconds after the camera opened. The last exposure is kept until the camera closes: 0 of 60
  polls without a fill after.

## Animations off and TalkBack (Redmi, 2026-12-15)

- **Step 4, animations off** (all three animation scales 0): the arc jumps to each new fill. Pass.
- **Step 5, TalkBack:** the shutter reads "Take photo", then "Steady"; moving the phone with the
  shutter focused announced nothing; outside Calotype the volume keys changed the volume. Pass.
  The EV slide does not follow one-finger drags under TalkBack, as TalkBack takes them; its
  actions ("Brighter", "Darker", "Focus on the centre", "Lock focus and exposure") do the same.
