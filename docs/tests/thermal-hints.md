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
| 1 | | | | |
| 2 | | | | |
| 3 | | | | |
| 4 | | | | |
| 5 | | | | |
| 6 | | | | |

## Decision

The hints stay only if the hints-on run is faster on average over the six shots by more than the
run-to-run spread (±0.4 s, #93); the thermal record stays either way.
