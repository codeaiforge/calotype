# ADR-0042: Overlap alignment on the CPU with the merge on the GPU
- Status: accepted
- Date: 2026-12-13
- Deciders: Dimitris Sofianos

## Context
On the Redmi Note 14 5G, alignment runs on the CPU (1.4–1.6 s for 12 frames; the GPU kernels of
ADR-0033 are 4–5× slower on its PowerVR) and the merge on the GPU (1.1–1.2 s). They ran one after
the other, so a dim 12-frame develop took 4.37–4.91 s (median 4.66 s) against the 4.5 s budget
(#93). The merge already works one frame at a time and submits each frame's GPU work without
waiting: only the read-back at the end waits.

## Decision
- **Align frame i + 1 while the GPU merges frame i.** `Backend::merge_streamed` asks for each
  frame's offsets and sharpness weights (`next(i)`) just before it merges that frame, the reference
  first. The pipeline answers by aligning that frame (`calotype_align::Aligner`, the reference
  pyramid built once) and weighting it (`calotype_merge::SharpnessRef`, the reference's tile
  energy computed once). The GPU keeps working on the frame submitted before; no extra threads.
- **Only when the CPU aligns** (`Backend::aligns_on_cpu`). A backend that aligns on the GPU keeps
  the old order; the CPU backend's default `merge_streamed` asks for every frame first.
- **Same picture.** The same offsets and weights in the same order: a real 12-frame burst develops
  bit-identically (PSNR ∞) to the sequential path.
- **Each luma is freed once its frame is aligned and weighted** (they were freed before the merge
  allocated; now they are released during it).
- **The record.** `align` is the CPU time spent aligning; `merge` is the rest of the wall time
  (weights, the merge not hidden behind align, the read-back); both say `overlapped_*: true`. The
  steps still add up to the develop time.

## Consequences
### Positive
- Redmi, 12 frames, dim, six back-to-back shots: develop **3.80–4.25 s** (was 4.37–4.91 s);
  merge's visible part 0.49–0.59 s (was 1.07–1.23 s). Within the 4.5 s budget (#93) with the
  sharpness weights included (#101).
### Negative
- Align is about 0.1–0.15 s slower: the merge's upload copy shares the cores with it.
- Peak native heap 556–593 MB (was about 557 MB): the lumas live into the merge. Within the
  700 MB budget.
- `align` and `merge` in the record are no longer two separate wall-time spans.

## Alternatives considered
- **Align on the GPU:** measured 6.1–7.5 s on this GPU (ADR-0033).
- **A merge thread fed by a channel:** the same overlap with more moving parts; the GPU queue
  already runs behind the CPU.
- **Raise the budget to about 4.8 s:** closes #93 without making develop faster.
