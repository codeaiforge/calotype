<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Play Console: Data safety answers (#104)

Source: [data-inventory.md](data-inventory.md). Re-answer when it changes (first expected change:
Play Billing, M14). Checked against the release APK's permissions on 2026-12-14:
`CAMERA`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_MEDIA_LOCATION`, the app's own
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; no `INTERNET`, no foreground service (`NoNetworkTest`).

## Data collection and security

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | No internet permission: nothing can be transmitted off the device. Play defines "collect" as transmitting off the device; on-device processing is not collection |
| Is all of the user data collected by your app encrypted in transit? | Not asked (no data collected) | |
| Do you provide a way for users to request that their data be deleted? | Not asked (no data collected). In the app: Privacy & legal › Delete all app data | |

## Why the sensitive permissions are not "collection"

| Permission | Use | Leaves the device? |
|---|---|---|
| Camera | Taking photos | No; the user shares photos through Android's share sheet (user-initiated sharing to another app is not "sharing" under Play's definition) |
| Location (fine, coarse), only while the camera is open, off by default | Written into the photo's EXIF when the user turns it on | No; only inside a photo the user chooses to share, with "Remove location" on by default |
| Media location | Reading a gallery photo's place to strip it when sharing | No |

## Other Play Console declarations

| Declaration | Answer |
|---|---|
| Ads | No ads |
| Foreground services | None (LiteRT's `FOREGROUND_SERVICE_DATA_SYNC` request is removed in the app manifest) |
| Background location | Not requested |
| Target audience | 13+ (not designed for children) |
| Privacy policy URL | https://codeaiforge.github.io/calotype/privacy/policy ([policy.md](policy.md), GitHub Pages from `docs/`; `calotype.codeaiforge.com` once its DNS exists) |
