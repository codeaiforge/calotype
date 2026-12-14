<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Calotype privacy policy

Effective 14 December 2026. Developer: CodeAIForge. App: Calotype for Android.

**Short version: Calotype has no internet access. Nothing you photograph, and nothing about you,
is sent to us or to anyone else. Photos leave your phone only when you share them yourself.**

This policy follows the app's data inventory (`docs/privacy/data-inventory.md` in the source); when
one changes, so does the other.

## What the app collects

Nothing. Calotype does not request Android's internet permission, so it cannot send data off your
phone. There are no accounts, no analytics, no advertising and no tracking.

## What stays on your phone

| What | Where it stays | When it leaves the phone |
|---|---|---|
| Your photos and their raw frames | Your gallery, and the app's private storage | Only when you share a photo |
| Shared copies | The app's cache, replaced by your next share | Only to the app you pick in Android's share menu |
| A photo you open in another editor | Your gallery; the app only reads it | Only to the editing app you pick |
| How each photo was made (Content Credentials) | Inside the photo: the processing steps and settings, the number of frames, where you tapped to focus, the phone model, its temperature state, and how much the phone moved. No location, no faces | With the photo, when you share it |
| The key that signs Content Credentials | Android's secure key store; it never leaves the phone | Never (only its certificate, inside shared photos) |
| Face, light and sharpness analysis (Assist) | Worked out on the phone, never stored | Never |
| Spoken guidance | Android's offline text-to-speech | Never |
| Motion sensor readings | In memory while the camera is open, to predict blur | Never (only the blur estimate, inside the photo's record) |
| Lens calibration | The app's private storage: two numbers per camera, no images | Never |
| Your settings | The app's private storage | Never |

Faces are detected only to expose and colour skin well. They are not recognised, identified or
stored.

## Location

Off unless you turn on **Location in photos** in Settings, which first explains what it does and
then asks Android for permission. When on, the phone's place when you press the shutter is written
into that photo's file (EXIF) and nowhere else: not in the photo's record, Content Credentials,
logs or app files, and never in the background. When you share a photo, **Remove location** is on
by default, so the place stays out of the shared copy unless you turn that off.

## How long things are kept

- Raw frames: for the period you choose under Storage (1 day, 7 days by default, 30 days, or until
  you delete them).
- A photo's record: as long as the photo.
- Deleted photos: in Android's recently deleted area for about 30 days, then removed by Android.
- Settings and calibration: until you change them or use **Delete all app data**.

## Your control

- **Delete all app data** (Privacy & legal) removes the app's files, records and settings; your
  gallery photos stay.
- Uninstalling the app removes everything except the photos in your gallery.
- Camera and location permissions can be turned off at any time in Android's settings.

## Children

Calotype is not directed at children and collects no data from anyone.

## Changes

If a future version adds anything that leaves the phone (for example an optional online feature or
opt-in crash reports), it will ask first, this policy will say so before that version ships, and
the date above will change.

## Contact

Questions about this policy: open an issue on the app's support page, or use the contact address on
the app's Google Play listing.
