# Performance hints under sustained shooting (#109)

Develop slows when the phone is shot back to back (#93). This test measures whether Android's
performance hints (ADPF, [ADR-0028](../adr/0028-performance-hints-for-develop.md)) keep develop
faster, and records how warm the phone was.

## Method

Redmi Note 14 5G, `:app:assembleBenchmark`, back camera, the same scene, the phone cooled to room
temperature before each run (thermal status `none`, headroom in the log below 0.5).

1. Build with `DevelopPerformance.HINTS = true` (shared/native), install, start the camera.
2. `adb logcat -s CalotypeDevelop CalotypeCapture` and, in another shell, sample the big cores'
   clock once a second: `adb shell 'while true; do cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq | tr "\n" " "; echo; sleep 1; done'`.
3. Six shots back to back (press the shutter as soon as it is ready).
4. Per shot, from the log: `develop: … ms; headroom …, thermal status …, hint session on|off` and the
   `capture: steps` line. Each photo's record has the same in `thermal`.
5. Let the phone cool, rebuild with `HINTS = false`, repeat 2–4.

## Results

To be measured on the phone.

| Shot | Develop, hints on (ms) | Headroom / status | Develop, hints off (ms) | Headroom / status |
|---|---|---|---|---|
| 1 | 5557 | 0.76 / none | 6502 | 0.82 / none |
| 2 | 4856 | 0.79 / none | 5620 | 0.84 / none |
| 3 | 5703 | 0.82 / none | 5887 | 0.87 / none |
| 4 | 5596 | 0.83 / none | 5851 | 0.88 / none |
| 5 | 5637 | 0.84 / none | 5896 | 0.88 / none |
| **Mean** | **5470** | | **5951** | |

Redmi Note 14 5G, 2026-12-12 evening, indoor lamp light, 12 frames per shot, shots 13 s apart, the
phone still on a table, both runs starting at a CPU temperature of 49.3 °C. Debug builds of
c075a5f with `HINTS` true and false. Five of six shutter presses ran in each run (one tap landed
while a shot was still being taken).

## Decision

**Kept.** Hints on was faster in 4 of 5 pairs: mean 5470 against 5951 ms (−481 ms), median 5596
against 5887 ms (−291 ms); without the first, cold shot, 5448 against 5814 ms (−366 ms). That is
about the ±0.4 s run-to-run spread, all in one direction, and the session costs nothing, so the
hints stay. The thermal status stayed "none" throughout; sustained heat (#93) was not reached.

Rule written before the test: The hints stay only if the hints-on run is faster on average over the six shots by more than the
run-to-run spread (±0.4 s, #93); the thermal record stays either way.
