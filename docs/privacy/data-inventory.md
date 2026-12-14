# Privacy data inventory

Principle: all user data stays on the device by default ([ADR-0007](../adr/0007-privacy-by-default.md)).
This table is the source for the in-app "What leaves your phone" ledger and the hosted privacy policy. Change both when you change it.

| Data | Where it lives | Leaves the phone? | Basis |
|---|---|---|---|
| Photos, DNG bursts | App storage / MediaStore | Only when the user shares | User action |
| Shared copies (Share options, screen 29) | App cache (`cache/shared/`): the JPEG or HEIC copy and, if chosen, the reference RAW frame as a DNG. Without the photo's place when "Remove location" is on (the default); a HEIC copy and the DNG never carry one. Replaced by the next share; the gallery photo is never changed | Only to the app the user picks in the system share sheet, which gets read access to those files for that share | User action |
| Photo opened for editing (Edit in another app, screen 39) | MediaStore: the gallery JPEG itself, read only | Only to the editing app the user picks, which may read that one photo and saves its own edited copy; the original and its record are not changed | User action |
| Content Credentials (C2PA) | Inside each photo: the ProcessingRecord (steps, settings, frame count, exposure compensation and where the photographer tapped to focus as a share of the frame, phone model and camera, the phone's thermal state at develop, each frame's gyro-predicted blur and sharpness, the exposure chosen for the frames with the hand's motion before the shutter in deg/s, whether Night judged the phone to be on a tripod and how many frames a Stop kept, the number of hot pixels fixed; no location, no faces) and a certificate naming only "Calotype" | With the photo, when the user shares it | Provenance ([ADR-0010](../adr/0010-c2pa-from-processing-record.md)) |
| C2PA signing key | Android Keystore (StrongBox when present); never exported. Its certificate is in app-private storage (`files/c2pa/`) | Never (only the certificate, inside shared photos) | — |
| ML inference | On device (LiteRT) | Never | — |
| Hardware snapshot (cameras, GPU, display, sensors, memory) | In memory only; debug builds also log it to logcat and show it in Settings › Developer › Hardware. Device capabilities only, no identifiers ([ADR-0029](../adr/0029-hardware-capability-layer.md)) | Never | — |
| Gyroscope samples (#100) | In memory only, while a camera screen streams: the last ~20 s of angular velocity, to predict each frame's motion blur. Only the per-frame prediction (pixels) is kept, in the ProcessingRecord; debug builds log it with the frame sharpness (`CalotypeBlur`) ([ADR-0030](../adr/0030-gyro-predicted-blur.md)) | Never (the predictions travel inside the record of a shared photo) | — |
| Hardware JPEG comparison (#112, debug builds only) | Only when a developer creates the switch file: each photo's camera-encoded and software-encoded JPEG (the photo's pixels, no metadata) in app-private storage (`files/hardware-jpeg/`), the newest five pairs; their difference is logged (`CalotypeHardwareJpeg`). Release builds never write them ([ADR-0041](../adr/0041-hardware-jpeg-through-yuv-reprocessing.md)) | Never | — |
| Face detection | On device, not stored, no identification | Never | Not biometric identification (no unique identification) |
| Assist guidance and descriptions | On device (LiteRT face, landmark and expression models; measured light, colour and sharpness); not stored | Never | — ([ADR-0020](../adr/0020-assist-on-device.md)) |
| Assist speech | Android text-to-speech, offline voices only; nothing stored | Never | — |
| Online description (Assist) | — | Not in v1: Assist describes on the phone only ([ADR-0022](../adr/0022-assist-on-device-only-v1.md)) | — |
| Crash reports | — | Off by default; opt-in | Consent |
| Location | Off by default. When the user turns on "Location in photos" (Settings, then the explanation, canvas 18, then Android's permission), the phone's place at the shutter (platform LocationManager, no Play services; at most 2 minutes old) is written into the photo's EXIF only, before signing. Never in the ProcessingRecord, Content Credentials, logs or app-private files; never in kept DNG bursts. Location updates run only while a camera screen is open; no background location ([ADR-0023](../adr/0023-location-in-exif-only.md)) | Only inside a photo the user shares, and only when they turn "Remove location" off (on by default; a selection from Photos follows "Remove place when sharing") | Consent: pre-permission explanation (canvas 18) and Android's location permission |

## Retention
- DNG bursts: kept in app-private storage, zstd-compressed, for the period chosen on Storage (screen 28): 1 day, 7 days (default), 30 days or until the user deletes them; then deleted (after a capture, or when Photos or Storage opens). Storage frees one photo's or all of them; finished photos stay. "Delete all app data" deletes them too and resets the period ([ADR-0011](../adr/0011-keep-raw-bursts.md)).
- Keep period choice: in the app's preferences until changed or until "Delete all app data".
- Self-timer choice (Off, 3 s, 10 s): in the app's preferences until changed or until "Delete all app data".
- Aspect ratio choice (4:3, 16:9, 1:1): in the app's preferences until changed or until "Delete all app data". The shape of each photo is in its ProcessingRecord (`aspect_crop` step).
- Processing records: kept with their photo; deleted with it.
- Lens calibration: k1, k2 and how bent the board's lines were, per camera, in app-private storage (`files/lens/`); no images are kept. Calibration progress (board corner positions only) is kept until the calibration is finished or discarded ([ADR-0019](../adr/0019-in-app-lens-calibration.md)).
- Consent choices: kept until changed or until "Delete all app data".

## Where network access is allowed
Only `features/describe-scene` (online path, behind consent) and opt-in crash reporting. Any other network call is a bug.
Neither exists yet, so the app requests no internet permission at all (checked by `NoNetworkTest` in
`android/app`); the in-app ledger says so. LiteRT's request for `FOREGROUND_SERVICE` and
`FOREGROUND_SERVICE_DATA_SYNC` is removed in the app manifest: it declares no service, and the app
runs none (#104).

## Required artifacts
| Artifact | Where | Status |
|---|---|---|
| In-app Privacy & legal page (canvas 16) | `pages/legal` | done (M7); ledger lists only what is true today |
| Hosted privacy policy | https://codeaiforge.github.io/calotype/privacy/policy (Play Console + in app), from [policy.md](policy.md) by GitHub Pages | done (#104); custom domain later |
| Play data safety answers | [data-safety.md](data-safety.md) | done (#104) |
| Terms of Service (Google Play trader declaration) | https://calotype.codeaiforge.com/terms | to write |
| Open-source licences screen | AboutLibraries Gradle plugin + `cargo about` for Rust ([ADR-0017](../adr/0017-licences-aboutlibraries-cargo-about.md)) | done (M7) |
| "Delete all app data" action | `pages/legal` via `features/manage-storage`: app-private files, records and settings; gallery photos stay | done (M7) |
| Recently deleted (canvas 27) | `pages/trash`: deleted photos sit in the system trash ~30 days, then Android deletes them; their records and kept raw frames go with them on the next visit. "Delete for good" and "Delete all" remove them at once | done (M10, #64) |
| Storage (canvas 28) | `pages/storage`: kept raw frames' size, the keep period, Free per photo and Free all, each confirmed once; finished photos are never deleted here | done (M10, #65) |
| Online feature consent (canvas 17) | `pages/legal`, with `features/describe-scene` | later, with an online provider (#57, ADR-0022) |
| Location explanation (canvas 18) | `pages/legal` (`LocationPage`), from Settings › Location in photos; asks via `features/grant-permissions` | done (M10, #58) |
