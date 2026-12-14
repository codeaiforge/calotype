<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Play Store listing (#105)

Paste into Play Console › Grow › Store presence › Main store listing. Every claim is backed by a
measurement or a test in this repo (source in brackets; brackets are not part of the text).

## App name (30 max)

Calotype: Honest Camera

## Short description (80 max)

A camera that combines many RAW frames into one clean photo, and shows its work.

## Full description (4000 max)

Calotype is a camera that tells you what it did.

Every time you press the shutter, Calotype takes up to 12 RAW frames, lines them up and averages them into one photo with less noise and more detail. Then it writes down every step it took, and that record travels with the photo. [ProcessingRecord, docs/tests/sharp-tile-merge.md]

NOTHING INVENTED
No generative AI. Nothing is added to your photo that the camera did not see. Each photo lists what was done to it: how many frames were merged, the tone and colour steps, and that no detail was invented. [ProcessingRecord `generative: false`]

CONTENT CREDENTIALS
Photos carry signed Content Credentials (C2PA), so anyone can check how a photo was made and whether it was edited later. [ADR-0010]

BUILT FOR STEADY HANDS AND DIM ROOMS
• The amber ring around the shutter fills when your hand is steady enough for a sharp photo. [docs/tests/steadiness.md]
• Press a volume key to take a photo without touching the screen. [docs/tests/steadiness.md]
• In dim light with a steady hand, Calotype takes longer frames after the press for less noise. [docs/tests/burst-exposure.md]
• Optical stabilisation stays on for every frame. [docs/tests/ois.md]
• A 12-frame photo is ready in about 3 seconds on a Redmi Note 14 5G. [docs/performance-budgets.md, release build]

ASSIST
Spoken and haptic guidance that tells you where to move the phone and how the light is, worked out on the phone. [ADR-0020]

YOUR PHOTOS, YOUR WAY
• Keep the RAW frames for 1, 7 or 30 days, and re-develop a photo later.
• Share as JPEG or a smaller HEIC, and add the RAW frame as a DNG.
• Open a photo in your favourite editor; your original stays as it was.
• Get deleted photos back from Recently deleted.

PRIVATE BY DESIGN
Calotype does not ask for internet access, so nothing you photograph is sent anywhere. No accounts, no ads, no tracking. Location in photos is off unless you turn it on, and shared copies leave the place out by default. [NoNetworkTest, docs/privacy/policy.md]

Calotype is named after the paper-negative process William Henry Fox Talbot patented in 1841.

Requires a 64-bit (arm64) Android 12 or newer phone with a camera that delivers RAW frames.

## Category, contact, links

| Field | Value |
|---|---|
| App or game | App |
| Category | Photography |
| Tags | Camera, Photo editor (pick the closest Play offers) |
| Email | the address in [policy.md](../privacy/policy.md) |
| Website | https://github.com/codeaiforge/calotype |
| Privacy policy | https://codeaiforge.github.io/calotype/privacy/policy |

## Graphics

| Asset | File | Play's rule |
|---|---|---|
| App icon | [app-icon-512.png](../design/app-icon-512.png) | 512 × 512, 32-bit PNG |
| Feature graphic | [feature-graphic.png](../design/feature-graphic.png) | 1024 × 500, 24-bit PNG |
| Phone screenshots | `docs/store/screenshots/` (`tools/scripts/store-screenshot.sh`) | 2–8, 9:16, long side ≤ 2 × short side |

## Content rating (IARC questionnaire)

| Question | Answer |
|---|---|
| Category | All other app types |
| Violence, sexuality, language, controlled substances, gambling | No |
| Do users interact or exchange content? | No (sharing goes through Android's share sheet to other apps) |
| Does the app share the user's current location with other users? | No |
| Does the app allow purchases of digital goods? | No (revisit with Play Billing, M14) |
| Unrestricted internet access? | No |

Expected rating: Everyone / PEGI 3.

## Other App content declarations

| Declaration | Answer |
|---|---|
| Ads | No |
| Target audience | 13–15, 16–17, 18+; "could appeal to children": No |
| Data safety | [data-safety.md](../privacy/data-safety.md) |
| Government app, financial features, health | No |
| News app | No |

## Testing tracks

1. Internal testing: upload the release workflow's `.aab`, add yourself as tester, install from the
   opt-in link on the Redmi (done-when of #105).
2. Closed testing next, with the devices of #106.
