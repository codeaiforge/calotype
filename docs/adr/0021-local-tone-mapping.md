# ADR-0021: Local tone mapping by exposure fusion on a 1/8-size gain map
- Status: accepted
- Date: 2026-12-11
- Deciders: Dimitris Sofianos

## Context
Until M9 Calotype had one global exposure gain and a highlight shoulder. In scenes with a window or
sky the bright part sets the exposure and everything else is dark: on the Redmi the stock camera's
shadows were open where ours were near black (#60, side-by-side shots of a kitchen and a balcony).
The stock camera, like Google HDR+, maps tone locally. Develop is already near its 4.5 s budget
(#93), so whatever we add must cost tens of milliseconds, not hundreds.

Options studied (research notes kept outside the repo; sources: Hasinoff et al. 2016 and its
supplement, Liba et al. 2019, Mertens et al. 2007, Paris et al. 2011, Aubry et al. 2014, Chen et
al. 2007 and 2016, He et al. 2013 and 2015, Gharbi et al. 2017):
- **Full-resolution exposure fusion or local Laplacian filters:** the best-known quality, but a
  Halide local Laplacian filter took over 200 ms at 2 MP on a 2016 Pixel; at 12 MP on our GPU (weak
  storage-buffer bandwidth) and CPU this is well over budget.
- **Learned (HDRnet):** 61 ms at 12 MP on a Pixel, but needs a trained model and data we do not
  have.
- **Compute small, apply once at full size:** every method with phone timings near 12 MP does
  this (bilateral guided upsampling, HDRnet, ISP grid tone curves).

## Decision
- HDR+'s method, scaled down: two synthetic exposures of the merged image's luma, short (after the
  global gain) and long (× r), fused with Mertens' well-exposedness weight (Gaussian, σ 0.2 around
  0.5 in sRGB) in a Laplacian pyramid of up to 6 levels, on the 1/8-size luma only.
- The ratio r brings the scene's 25th-percentile luma up to linear 0.10, between 1 and 4 (HDR+ caps
  at 8 and calls its compression mild). No map when r < 1.05.
- The fused result becomes a log2 gain map (−0.5 to log2 r stops). A guided filter fits it as
  `a · log2(Y) + b` against the small log-luma (radius 6 small px, ε 0.04), and the encode pass
  applies `2^(a · log2 Y + b)` per pixel with `a`, `b` sampled bilinearly: the full-resolution luma
  decides where edges are, so the map follows them without halos.
- The lift fades out between linear 0.1 and 0.5 (after the global gain): only shadows and lower
  mid-tones are lifted, so highlights are not pushed towards white.
- The look step ends with a black-point toe below mid-grey (nothing above), so blacks stay black
  once shadows are lifted; the highlight shoulder starts at 0.7 instead of 0.8.
- Measured against the stock camera on the same scenes (not by eye): see Consequences.
- Written from the papers; no third-party code. The AGPL/GPL reimplementations (hdrplus-python,
  hdr-plus-swift, darktable) were not used.
- Every decision (ratio, levels, σ, radius, ε) is written to the `tone_local` record step.

## Consequences
### Positive
- Balcony scene (sun and shade), luma percentiles against stock: p25 49 / 50, median 89 / 93,
  p90 219 / 211; crushed shadows (≤ 8) 0.6 % / 3.6 %; clipped (≥ 250) 0.8 % / 0.7 %. Before:
  p25 36, median 57, clipped 1.0 %.
- Face test (chart, dim): detail per contrast 0.313 / stock 0.305, grain 1.18 / 2.45.
- About 250 ms on the phone (see docs/performance-budgets.md).
- No full-size intermediate image: one extra bilinear sample pair, log2 and exp2 per pixel in encode.

### Negative
- The ratio rule is a heuristic; HDR+ chooses its exposures with a model trained on ~5,000 labelled
  scenes. Expect tuning.
- Fusion at 1/8 size cannot change contrast below ~8 px; that is left to local contrast and sharpening.
- Clipped highlights still turn pink after white balance (separate issue).

## Alternatives considered
- Full-resolution exposure fusion or local Laplacian: over budget (see Context).
- A tile grid of tone curves (CLAHE-like, as ISPs do): cheaper still, but flat-looking (Night Sight
  rejected it) and needs edge-aware interpolation anyway.
- HDRnet: no training data.
