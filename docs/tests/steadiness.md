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

## Results (to fill in)

| Case | Bursts | Reference blur, median (px) | Result sharpness, median | Notes |
|---|---|---|---|---|
| Arc full, tap | | | | |
| Arc below half, tap | | | | |
| Arc full, volume key | | | | |
| Arc full: rate at which it drops below full (deg/s), OIS on / off | | | | |
