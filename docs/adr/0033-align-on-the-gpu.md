# ADR-0033: Align on the GPU, one workgroup per tile from workgroup memory
- Status: rejected as the default (measured on the Redmi Note 14 5G, 2026-12-12); the GPU path stays behind `CALOTYPE_ALIGN=gpu`
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Alignment is the largest develop step on the Redmi Note 14 5G: 1.5–1.7 s for 12 frames on the CPU,
with merge (1.3–1.5 s) already on the GPU and develop at 4.3–5.7 s against the 4.5 s budget (#111).
The first GPU alignment (M6.1, #52) matched the CPU but took 7.2 s on the phone's PowerVR
BXM-8-256: it read every reference and frame sample from storage buffers once per candidate offset
(~22 k reads per 16 × 16 tile at the finest level), and this GPU reads only ~0.7 G samples/s from
storage buffers. It also read each level's offsets back to the CPU for the next level's median, and
submitted every dispatch on its own.

## Decision
- **Each sample is read from a buffer once per tile.** One 64-invocation workgroup aligns one tile
  of one level in one dispatch: it loads the reference tile (18 × 18 with the gradient border) and a
  25 × 25 frame window around the chosen guess into workgroup memory, scores every candidate offset
  from there, and at the finest level runs the Lucas–Kanade refinement from the same window. About
  1.2–1.7 k buffer reads per tile instead of ~22 k.
- **Same results as the CPU.** Same guesses in the same order (the coarser level's median first,
  then its 3 × 3 tiles), same strict-< ties, the same small-motion prior at the coarsest level, the
  same "infinite when under half the tile is inside the frame" rule and the same refinement. Only
  the order of float sums differs. A repeated guess is scored once (it cannot win a strict <).
- **Few passes, no readbacks between levels.** The coarser level's median is found on the GPU with
  a histogram (coarse offsets are whole pixels within ±22 px for the default 4 levels; the kernels
  accept parameters only while that stays within ±127). The Gaussian pyramid step is one dispatch
  per level (both blur passes from workgroup memory). Per frame: upload the luma, build its pyramid,
  align 4 levels, in one submission; at most two frames in flight; the offsets of all frames are
  read back once.
- **Small workgroup memory.** ~6.6 KB per workgroup: pixel counts inside the frame are worked out,
  not summed. On the desktop iGPU, 8 → 10.6 KB nearly doubled the time.
- **Radius-2 fast path.** Where every candidate is inside the frame (almost every tile), one
  invocation scores the five candidates of one search row over two tile rows, keeping a sliding run
  of five frame samples in registers: 36 workgroup reads per row instead of 160.
- **Sharpness weights stay on the CPU** (`calotype_merge::sharpness_weights`, #101) from the
  half-size lumas the CPU already holds for reference selection; only the offsets come back.
- **Gate and switch.** At backend selection the GPU aligns the self-test burst and must match the
  CPU within 0.05 px, or alignment stays on the CPU. `calotype_gpu::ALIGN_ON_GPU` is the default
  (on, pending the phone); `CALOTYPE_ALIGN=cpu|gpu` overrides it for A/B runs. The `align` record
  step names the backend that aligned and, on the GPU, its time split (`upload`, `encode_submit`,
  `gpu_wait`, `total`).

## Consequences
### Positive
- Desktop, 12 × 12 MP (`calotype bench`, median of three): GTX 1060 534 → 69 ms (CPU 220–435 ms
  on 20 threads); UHD 630 iGPU 1,792 → 427 ms.
- Parity: offsets within 2.2e-5 px of the CPU on a 6-frame handheld burst (lavapipe, UHD 630,
  GTX 1060), merged photo 149–150 dB PSNR against the CPU-aligned one; the 48-case shift property
  test passes on the GPU.
- The CPU is free during align (for the models, or the next shot's copy).

### Negative
- Two alignment implementations to keep in step (the CPU one stays the reference and fallback).
- On the desktop iGPU, GPU alignment is still slower than a 20-thread desktop CPU: whether it wins
  depends on the GPU; on the phone the models (LiteRT on the GPU) run during align and now share
  the GPU with it.
- The kernels cover 16 × 16 tiles, ≥ 2 levels, radius ≤ 4 coarse and ≤ 2 fine; other parameters
  align on the CPU.

## Alternatives considered
- **Strip partial sums per candidate from buffers** (M6.1, kept until now): 7.2 s on the phone,
  load-bound.
- **A workgroup reduction per candidate:** 8.8 s on the phone (M6.1).
- **Textures instead of buffers:** an `r32float` texture read 2.5× slower than a buffer on the
  PowerVR (M6.1).
- **Sharpness weights on the GPU from the GPU pyramid:** saves no readback (the CPU holds the
  lumas for reference selection anyway) and the weights cost 7–11 % of the CPU align.
- **Timing CPU against GPU alignment at start-up and picking the faster:** noisy (the start-up runs
  alongside the model compile) and costs time on every cold start; the phone measurement and a
  constant are simpler.


## Measured on the Redmi Note 14 5G (2026-12-12)

Four settled 12-frame indoor shots, debug build 8a76f51, PowerVR BXM-8-256: align 6081, 7547, 7511,
7401 ms on the GPU against 1.5-1.7 s on the CPU the same day; develop 9.5-11.2 s. The GPU path is
4-5× slower on this GPU, so `ALIGN_ON_GPU` is false and alignment stays on the CPU. The kernels,
parity tests and the `CALOTYPE_ALIGN=gpu` override stay for other phones (#106).
