<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Night mode on the phone (#76, ADR-0044)

Redmi Note 14 5G, release build, main camera. Night chosen in the mode strip; the debug log
`CalotypeExposure` gives each burst's plan and `files/records` its record.

## Method

"Tripod" here means the phone lying still on a table or ledge: no tripod is at hand, and the rule
only reads the gyroscope.

1. **Tripod:** phone resting on a table in a dark room, then outdoors at night. 5 Night shots and 5 Photo
   shots of the same scene. Compare shadow noise and detail; read `hot_pixels.count`, develop
   time and the native heap peak (`capture:` log). Budgets: develop ≤ 4.5 s, heap ≤ 700 MB.
2. **Handheld:** 10 Night and 10 Photo shots, same scene: noise and sharpness; the plan must say
   "night, handheld".
3. **Press shake:** 5 tripod shots tapped and 5 with the volume key; read whether the settle wait
   ended in time (plan stays tripod) and the first frame's predicted blur.
4. **Night sky** if possible: stars are kept, not counted as hot pixels.
5. **Gyroscope floor on a tripod:** the plan's motion must read ≤ 0.25 deg/s.
6. **Stop:** Stop after about half the frames: the photo says "stopped after n of 12"; Stop
   while "Settling…" saves nothing.

## Results

Not measured yet: needs the owner with the phone in the dark.

| Check | Night | Photo | Pass |
|---|---|---|---|
| Tripod: plan (exposure / ISO / frames) | | | |
| Tripod: develop time | | | ≤ 4.5 s |
| Tripod: native heap peak | | | ≤ 700 MB |
| Tripod: hot pixels found | | — | |
| Tripod: gyroscope at rest | | — | ≤ 0.25 deg/s |
| Handheld: noise / sharpness | | | |
| Press shake: tap vs volume key | | — | |
| Night sky: stars kept | | — | |
| Stop: frames kept | | — | |
