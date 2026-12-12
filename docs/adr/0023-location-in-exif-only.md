# ADR-0023: Location in photos: platform LocationManager, EXIF only, signed, removed on share
- Status: accepted
- Date: 2026-12-11
- Deciders: Dimitris Sofianos

## Context
Issue #58 adds "Location in photos" (Figma screens 9, 18 and 29). The app is on-device only and
requests no internet access (ADR-0007, ADR-0022). Photos are signed with Content Credentials built
from the ProcessingRecord (ADR-0010), and a shared copy must still verify. A place is personal data:
it should exist only where the user expects it (the photo file) and leave the phone only when the
user chooses.

## Decision
- **Off by default.** Settings › Privacy › "Location in photos" opens the explanation (screen 18)
  first; its "Continue to Android permission" asks for ACCESS_FINE_LOCATION and
  ACCESS_COARSE_LOCATION (approximate alone is accepted) plus ACCESS_MEDIA_LOCATION. "Not now", a
  refusal or a later revoke leave it off; nothing else changes. No background location.
- **Source: the platform `LocationManager`** (FUSED_PROVIDER where the phone has it, else GPS and
  network), no Google Play services and no network call by the app. Updates run only while a camera
  screen (viewfinder, Assist) is started; at the shutter the latest fix is used if it is at most
  2 minutes old, otherwise the photo has no place. The shutter never waits for a fix.
- **Where it is written: the JPEG's EXIF GPS tags only**, with the platform `android.media.ExifInterface`
  (temporary file in the cache, no new dependency), *before* the Content Credentials are attached, so
  the signature covers it. Never in the ProcessingRecord, the C2PA manifest, logs or app-private
  files. Kept DNG bursts and the review "before" image get none. Re-developing copies the GPS tags
  from the current photo into the new one, again before signing.
- **Sharing.** Share options shows "Remove location" (on by default, from screen 18's "Remove place
  when sharing") when the photo has GPS tags. Removing it: drop the credentials, delete every GPS
  tag (which drops the GPS directory), then sign again if "Attach photo record" is on. A HEIC copy is
  re-encoded from pixels and has no EXIF. A selection shared from Photos follows the same setting.
  The gallery original is never changed.
- **Reading back.** Android zeroes the EXIF place of gallery files for apps without
  ACCESS_MEDIA_LOCATION, even for files the app made; zeroed bytes would break the signature. With
  the permission the app reads its photos with `MediaStore.setRequireOriginal`. Without it, a photo
  whose place cannot be read is always shared without the GPS tags and re-signed.

## Consequences
### Positive
- No network, no Play services, no server: the ledger can still say "Internet access: not requested".
- The place is inside the file the user owns and nowhere else; shared copies drop it by default and
  still verify.
### Negative
- Without Play services the first fix can be slow on some phones; early shots may have no place.
- Removing the place re-signs the copy with the phone's key, so the copy's manifest is a new one
  (same record, new signature time).
- ACCESS_MEDIA_LOCATION is only granted alongside photo-library access, which the app does not
  ask for. On the reference phone (2026-12-12) it stayed denied with no prompt. So the app cannot
  read the place back from its own photos: "Remove location" off still removes it from shared
  copies, and a re-developed version has no place. Accepted: nothing leaks, and asking for the
  whole photo library just to keep the place is not worth it.

## Alternatives considered
- **Fused Location Provider (Play services):** faster fixes, but a proprietary dependency that talks
  to Google; rejected for an on-device-only app.
- **Place in the ProcessingRecord / C2PA assertion:** would travel with every shared copy and could
  not be removed without changing the record; rejected.
- **androidx.exifinterface:** a new dependency for what the platform class already does.
- **Writing the place after signing:** the signature would no longer match the file.
