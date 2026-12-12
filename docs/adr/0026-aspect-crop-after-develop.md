# ADR-0026: Photo shape as a recorded crop after develop; resolution stated, not offered
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Issue #73 (Figma screen 33, Photo options) offers aspect ratios 4:3, 16:9 and 1:1 and states the
resolution. The sensor and its RAW stream are 4:3 (4000 × 3000 on the reference phone). The photo
must say what was done to it (ProcessingRecord, ADR-0010), re-develop must give the same photo
again (ADR-0011), and nothing may be added to the picture (ADR-0008). Zoom (#71) adds its own crop
to the develop at the same time.

## Decision
- **The shape is a crop of the developed, upright photo**, the develop's last step, named
  `aspect_crop` and kept separate from zoom's crop (it runs after any zoom crop). It is a centred
  window of the largest size of that shape: only the side that is too long is cut, nothing is
  scaled up. Its record step names the shape and the sizes before and after (`aspect`, `from`,
  `to`, `offset`, `upscaled: false`). 4:3 on a 4:3 sensor records the step with nothing cut.
- **The RAW capture stays full-sensor.** Every frame is kept whole (ADR-0011); re-develop reads the
  shape from the old record's `aspect_crop` step and applies it again. Records without the step
  (before #73) re-develop at the sensor's shape, as before.
- **The viewfinder dims what the crop removes** rather than changing the preview stream, so
  framing and the photo match without reconfiguring the camera session.
- **The choice is the user's, kept in preferences** (`photo_aspect`, `self_timer`); 4:3 and Off by
  default; "Delete all app data" resets them.
- **Resolution is stated from the camera's characteristics, not offered.** The card reads the
  largest RAW_SENSOR size (12 MP on the reference phone) and any larger size the camera admits to
  (maximum-resolution pixel array, slow high-resolution JPEG/YUV sizes, ultra-high-resolution RAW).
  The reference phone's 108 MP mode exists only in a vendor stream configuration and in no public
  characteristic (docs/device-notes/redmi-note-14-5g.md), so its card says "12 MP · 4000 × 3000
  RAW" and that no larger size is offered; Figma screen 33 was changed to that copy.
- **Self-timer (#72)**: when the countdown ends the zero-shutter-lag ring is emptied and refilled
  (up to 2 s) before the frames are taken, so no frame from before the end is merged.

## Consequences
### Positive
- Cropping in the core keeps the desktop CLI (`calotype develop --aspect 16:9`), the record and
  Content Credentials in step; a shape can be changed later by re-developing the kept burst.
- Zoom and aspect merge as two independent steps.
### Negative
- A 16:9 or 1:1 photo develops the whole sensor and then discards a quarter of it: no time is
  saved. 16:9 from the 12 MP sensor is 2250 × 4000 (9 MP); 1:1 is 3000 × 3000 (9 MP).
- The self-timer's photo waits for a fresh ring (about 0.4 s at 30 fps) after the count reaches 0.
## Alternatives considered
- **Crop the RAW frames before merge**: faster, but the kept burst would lose the cut area or
  carry a second crop; the record would describe a different input.
- **A smaller RAW stream size in the chosen shape**: depends on what each camera lists, and would
  reconfigure the preview and RAW streams on every choice.
- **Hard-coding "108 MP" for the reference phone**: not something the app can know from the
  camera; stating only what the camera reports keeps the card true on every phone.
