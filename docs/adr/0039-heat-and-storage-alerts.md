# ADR-0039: Fewer frames when the phone is hot; warn before storage runs out
- Status: accepted
- Date: 2026-12-13
- Deciders: Dimitris Sofianos

## Context
Issue #84 (screens 10 and 21). A develop merges up to 12 frames; its GPU and CPU work grows with
the frame count (ADR-0028 measured it against the thermal status and headroom). A hot phone
throttles, so the same develop takes longer and heats it more. Storage: a shot keeps a finished
photo (about 5 MB) and its raw burst for re-developing (about 119 MB for 12 frames, the app's
"kept 12 frames, 119 MB" log; ADR-0011), so a few shots fill what looks like plenty of space.

## Decision
- **Frame cap by `PowerManager` thermal status**, read at the shutter
  (`shared/hardware` `framesForThermalStatus`): none and light = 12 (the ring); moderate = 8;
  severe = 6; critical, emergency, shutdown = 4. The newest frames are kept, the others closed
  (`CameraController.takeFrames(limit)`). Light is not capped: Android uses it for "no user-visible
  effect". 4 is the fewest the shutter accepts (`MIN_FRAMES`), so a hot phone still takes photos.
  Moderate and above also show screen 10's heat alert ("Phone is warm", live region), which goes
  when the status falls.
- **The record**: the thermal status is already in the record's thermal reading and the number of
  frames in `frames_merged`; the cap itself is not a field. Adding one needs an FFI change and is
  left open; capture logs "thermal status N, at most M frames".
- **Storage alert** (`features/manage-storage`): a shot costs 5 + 119 = 124 MB. The alert shows
  when fewer than 10 shots fit (about 1.2 GB, as Figma's screen 10) in the free space of the app's
  data partition. It offers "Free N GB" when kept raw frames exist: screen 21's confirmation, then
  `KeptBursts.deleteAll()`; finished photos stay. "Not now" hides it until the app restarts. It is
  checked when the viewfinder opens and after each saved photo.
- Manual (after-the-press) sequences are not capped: they plan their own frame count (ADR-0035,
  off by default).

## Consequences
### Positive
- A hot phone does less work per shot and says why; the user keeps shooting.
- Storage runs out with a warning instead of a failed save.
### Negative
- Fewer frames merge less noise; the record shows the count.
- The thresholds come from one phone's sizes; other phones' bursts differ in size.
## Alternatives considered
- Pausing capture when hot: loses shots. Capping by thermal headroom: it is forecast and noisy
  (NaN more than once a second); the status steps are stable.
- Warning on a share of the disk: a fixed shot count says what the user cares about.
