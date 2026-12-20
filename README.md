<p align="center"><img src="docs/logo.png" width="120" alt="Smart Album logo"></p>

# Smart Album

*by [ChanduLabs](https://github.com/chandulabstech) · created by Chandramohan*

A private, fully on-device photo gallery for Android with the search and organising features of a cloud photo app,
**without an account, without uploads and without tracking**. Your photos never leave the phone.

## What it does
- **Search by what is in the photo**: "cat", "pizza", "birthday", "dog on beach 2023", "sunset", text that appears in a photo, a place, a colour or a person's name.
- **People**: finds faces, groups the same person together and lets you name them. A named person automatically gets an album.
- **Smart suggestions**: proposes albums for events, trips and themes, spots groups of look-alike faces to merge, and flags screenshots and blurry photos.
- **Timeline** with Years / Months / Days / All views, pinch to change the grid size, favourites, archive, trash and a PIN-locked folder.
- **Albums** you make yourself, automatic person albums and every folder on the phone (Camera, WhatsApp, Screenshots, ...).
- **Videos**: listed and searchable (a frame from each video is analysed) with built-in playback.
- Share, edit-with, set-as-wallpaper through your other apps.

Each photo gets 30+ catalogue entries (EXIF/camera, date and part of day, place, colours, sharpness, scene, objects, activity, food, people count, text found, ...), stored in a local database and linked to the file.

## How it works
Photos are indexed **in place** (never copied). Everything runs on the CPU using:
CLIP ViT-B/32 (ONNX Runtime) for scene/object understanding and semantic search, ML Kit for face detection, OCR and object labels,
and MobileFaceNet (ArcFace) for face matching. Results are stored with Room (SQLite).

## First run
The AI models (about 165 MB) are downloaded **once** from their original public sources (Hugging Face) and checked against a SHA-256 hash.
The only other network use is an optional once-a-day check for a newer release on GitHub (switchable off in the Library tab). Otherwise it works fully offline. Analysis takes roughly one second per photo, so a large
library needs a while (keep the phone charging).

## Requirements
Android 8.0+ (API 26), 64-bit ARM (arm64-v8a), about 3 GB RAM or more recommended. Tested on a Moto G06 Power (Android 15).

## Known limitations
- Search understands English best.
- Face grouping can mix similar-looking relatives; you can merge, rename, hide or re-group.
- No photo editor, map view or cloud backup/sync.
- Analysis is not yet scheduled in the background.

## Build
```
# JDK 17+ and the Android SDK (API 35) are required
./gradlew assembleDebug          # models are downloaded by the app on first run
./gradlew assembleRelease        # signed with keystore.properties if present, otherwise the debug key
```
For development you can place the four model files in `app/src/main/assets/` (see `ModelStore.kt` for names and URLs); bundled files are used first.
Create your own signing key; never commit it (`keystore.properties` and `*.keystore` are git-ignored).

## Privacy
See [PRIVACY.md](PRIVACY.md). Short version: no accounts, no analytics, no ads, no uploads.

## Licence
Copyright (C) 2026 Chandramohan, ChanduLabs.
Code: **GPL-3.0-or-later** (see [LICENSE](LICENSE)). Third-party components and AI models have their own licences, listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Please read the note about the face model there before redistributing.

## Support the project
Smart Album is free and open source, with no ads or tracking, so it has no income. You can help by starring the repo, reporting bugs, translating, or sharing it with someone who wants a private photo gallery.

Planned work: background indexing, better face grouping, multilingual search, replacing the non-open components (face model, ML Kit) and an independent security review. If you want to fund this work, contact ChanduLabs via [chandulabs.in](https://chandulabs.in).
