# ADR-0031: The next shot is taken when memory allows
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Issue #74 (Figma screen 7, "After the shutter"): while a photo develops, the user frames and takes
the next one; "the next capture is allowed when memory allows (docs/performance-budgets.md)".

What the queue holds, from the code (`features/capture-photo`, `shared/camera`):
- Develops run one at a time on `CalotypeCore.queue`. A shot's frames are copied out of the camera
  (about 288 MB native for 12 × 12 MP RAW16) only when its turn comes, after the previous develop has
  freed its frames.
- A waiting shot keeps its frames in the RAW `ImageReader`, whose buffers (ring + 2) are allocated
  when the session starts. While they are held, the ring cannot refill past 2 frames, below the
  shutter's 4-frame minimum. So the queue is at most one photo developing and one waiting; the count
  badge shows 2.
- One develop's peak native heap is 524–599 MB on the Redmi since M6.1 (log line
  `peak native heap … MB`), budget 700 MB.

So queued shots do not stack their develops; the risk is the system itself running short while
we develop (other apps, a smaller phone), when the low-memory killer would end the app mid-develop
and lose the photo.

`Hardware.memory.memoryClassMb` (ADR-0029) is the Java heap limit per app. The develop's memory is
native (`Debug.getNativeHeapAllocatedSize`), which the memory class does not limit, so it cannot
answer this. The total RAM in the snapshot is fixed and says nothing about what is free now.

## Decision
- **Rule** (`nextShotFits`, `features/capture-photo/lib/NextShot.kt`): the first shot is always
  allowed (nothing of ours is in memory, so waiting frees nothing). Another shot, while photos are
  pending, is allowed when the system is not reporting low memory and
  `availMem − threshold ≥ 700 MB`, i.e. it can still host one develop at the budgeted peak before
  the low-memory killer's threshold.
- **Live reading** from shared/hardware: `freeMemory(context)` (`ActivityManager.MemoryInfo`:
  `availMem`, `threshold`, `lowMemory`). It lives next to the `Hardware` snapshot, so Konsist rule 8
  holds; it is not part of the snapshot, which is fixed per process.
- **When**: at the shutter, and every 500 ms while photos are pending, so the shutter turns off
  before it is pressed. Each wait logs `capture: next shot waits for memory (N MB to spare, a develop
  needs 700 MB)` once.
- **What the user sees**: the status pill of screen 7 turns from green "Ready for the next shot" to
  amber "Waiting for memory", the line under the shutter says "The phone is low on memory. Next shot
  in a moment.", and the shutter is disabled with TalkBack state "Waiting for memory". The pill is a
  polite live region, so TalkBack announces the change.

## Consequences
### Positive
- The rule follows the measured develop peak and the system's own low-memory threshold, on any phone.
- The user is told why the shutter is off, instead of the app being killed mid-develop.
### Negative
- On the Redmi (gigabytes free in normal use) the wait is rarely seen; checking it on the phone
  needs memory pressure from other apps.
- If the develop peak grows, `DEVELOP_RESERVE_MB` must follow the budget.

## Alternatives considered
- **A fixed queue limit from the memory class or total RAM:** the memory class limits the Java heap,
  not the native develop; total RAM ignores what other apps use.
- **Our own native heap only (`Debug.getNativeHeapAllocatedSize`):** says what we use, not what the
  system can still give.
- **Copying waiting bursts into native memory to free the camera buffers sooner:** would stack
  288 MB per waiting shot on top of the develop, the very case this rule avoids.
