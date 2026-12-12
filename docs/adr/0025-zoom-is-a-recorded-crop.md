# ADR-0025: Zoom is a recorded centre crop, previewed by the GL viewfinder
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Issue #71 (Figma screen 31) adds pinch and ruler zoom to the viewfinder. The reference phone's
main RAW is a 50 MP sensor binned to 4000 × 3000; multi-frame super-resolution measured no added
detail on it (#98). So every zoom on the main camera is a crop of the merged photo, and the only
honest choices are where the crop happens, how the preview shows it, and how the photo says so
(ADR-0008: no upscaling that invents texture).

Two ways to preview the crop:
- `CONTROL_ZOOM_RATIO` on the repeating request: the camera crops its own preview.
- A centre crop in the GL viewfinder shader (ADR-0006), which already maps the camera texture to
  the view.

## Decision
- The zoom is one value across the back cameras: 0.6× is the ultra-wide, 1× the main camera,
  1×–5× a centre crop of the main camera's photo, to a tenth. A pinch or the ruler crossing
  halfway between lenses switches camera; a lens tap goes to that lens's own zoom.
- The crop is applied in the Rust core as the last step of `develop`, on the upright photo:
  `Settings::crop_zoom` keeps the centre 1/zoom at its own pixel count (2.6× of 12 MP = 1.8 MP).
  The `crop` step records the zoom, the rectangle, the source and output sizes and
  `"upscaled": false`. Re-develop reads the zoom back from the photo's record.
- The preview crops in the GL shader (`ViewfinderSurface(zoom = …)`), not with
  `CONTROL_ZOOM_RATIO`, because:
  - the RAW stream, the ZSL frame ring and 3A stay exactly as they are: a request change would
    alter what is metered and, on a logical camera, may move to another physical lens;
  - the preview shows the same centre window the core keeps, with no reconfiguration or lag;
  - past 2× the preview is visibly softer, as the photo will be: no in-camera processing makes
    the preview look better than the result.
- Past 2× (the crop keeps under 3 MP, fewer pixels than the phone's screen) the ruler is grey and
  a note names the crop's megapixels. UI copy never claims added or multi-frame detail; Figma
  screen 31's copy was changed to match.

## Consequences
### Positive
- What the viewfinder shows, what the photo keeps and what the record says are the same value.
- Zooming costs nothing in the camera session; the crop step is a memory copy.
### Negative
- The whole photo is still developed before the crop, so a zoomed photo takes as long as a
  full one (cropping earlier would also change what tone mapping meters).
- The preview stream is not re-requested at higher resolution when zoomed: at 5× the preview is
  a 288 × 216 window of the 1440 × 1080 stream.

## Alternatives considered
- `CONTROL_ZOOM_RATIO`: rejected for the reasons above.
- Upscaling the crop back to 12 MP: rejected (ADR-0008); it adds pixels, not detail.
- Multi-frame super-resolution: measured no gain on binned RAW (#98); revisit with unbinned RAW.
