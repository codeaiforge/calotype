# Calotype

**Beautiful, honest photos.** An Android camera: Calotype merges bursts of RAW frames into one clean, detailed photo — and tells you exactly what it did.

- 📸 Multi-frame merge for clean faces indoors and real 2× zoom
- 🧾 A plain-language record + Content Credentials on every photo
- ♻️ Keep the raw frames and re-develop old photos when Calotype improves
- 🦮 Assist mode with spoken framing guidance for blind and low-vision users
- 🔒 All AI runs on your phone. Nothing leaves it unless you turn it on.

> Status: pre-alpha. First target device: Xiaomi Redmi Note 14 5G.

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
- [Architecture overview](docs/architecture/overview.md)
- [Feature-Sliced Design guide](docs/architecture/fsd-guide.md)
- [Pipeline](docs/architecture/pipeline.md)
- [ADRs](docs/adr/)
- [Privacy data inventory](docs/privacy/data-inventory.md)

## Licence
Calotype core (`core/`) is licensed under the Apache License 2.0. All other parts are © CodeAIForge, all rights reserved. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
