# Calotype

**Beautiful, honest photos.** An Android camera: Calotype merges bursts of RAW frames into one clean, detailed photo — and tells you exactly what it did.

- 📸 Multi-frame merge for clean faces indoors and real 2× zoom
- 🧾 A plain-language record + Content Credentials on every photo
- ♻️ Keep the raw frames and re-develop old photos when Calotype improves
- 🦮 Assist mode with spoken framing guidance for blind and low-vision users
- 🔒 All AI runs on your phone. Nothing leaves it unless you turn it on.

> Status: pre-alpha. First target device: Xiaomi Redmi Note 14 5G.

## Why it matters
- **Good photos should not need a flagship.** Most people carry mid-range phones. Their sensors can capture far more than the stock camera delivers: on the Redmi Note 14 5G the stock app smears faces indoors and gives a soft 3× zoom. Merging a burst of RAW frames recovers that detail from hardware people already own.
- **People should know what a camera did to their photo.** Phone cameras now quietly smooth skin, invent texture and rewrite scenes. Calotype never generates content. It records every step it took, in plain language and as Content Credentials (C2PA) that anyone can verify.
- **Photos should get better after they are taken.** Calotype keeps the raw frames, so an old photo can be developed again with a newer pipeline instead of being stuck with the day it was shot.
- **A camera should work for blind and low-vision people too.** Assist mode gives spoken framing guidance and uses the same pipeline, not a reduced mode.
- **Privacy should be the default, not a setting.** All AI runs on the phone. Nothing leaves it unless the user turns that feature on, one feature at a time.
- **The claims can be checked.** The image pipeline (`core/`) is open source under Apache-2.0, so anyone can verify the quality and honesty claims.

## Name
*Calotype*: Greek *kalos* "beautiful" + *typos* "impression"; Talbot's 1841 process, the first where one capture gave many good prints.
Store title `Calotype Camera: RAW & Night` · site https://calotype.codeaiforge.com · Android applicationId `com.codeaiforge.calotype`.
The name lives in one place per toolchain (`android/gradle.properties` → `app.displayName`, `core/Cargo.toml` → `workspace.metadata.product`), so a rename is a one-line change.

## Repository
| Path | What | Licence |
|---|---|---|
| `core/` | Rust image pipeline + desktop CLI | Apache-2.0 |
| `android/` | Android app (Kotlin, Compose, FSD) | Proprietary |
| `models/` | On-device ML models + model cards | See each model |
| `tools/camprobe/` | Device capability tests | Proprietary |

## Quick start
```bash
# Desktop: develop a burst of DNGs
cd core && cargo run -p calotype-cli -- develop ../tools/camprobe/samples/burst/*.dng -o out.jpg --record out.json

# Android (arm64 device connected)
./tools/scripts/build-native.sh      # cargo-ndk → jniLibs + UniFFI bindings
cd android && ./gradlew :app:installDebug
```

## Docs
- [Roadmap](https://github.com/codeaiforge/calotype/milestones) (milestones M0–M9 with acceptance criteria)
- [UI design](docs/ui-design.md) (Figma is the source of truth)
- [Architecture overview](docs/architecture/overview.md)
- [Feature-Sliced Design guide](docs/architecture/fsd-guide.md)
- [Pipeline](docs/architecture/pipeline.md)
- [ADRs](docs/adr/)
- [Privacy data inventory](docs/privacy/data-inventory.md)

## Licence
Calotype core (`core/`) is licensed under the Apache License 2.0. All other parts are © CodeAIForge, all rights reserved. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
