# Grams

**Your phone's gallery, backed up to a private Telegram group, and synced back to every phone you own.**

Grams is an Android app for Pixels and other recent Android phones (Android 13+). When you take a photo,
Grams sends it to a Telegram group through a bot you control. Other phones linked to the same bot and group
see the whole library as lightweight previews and can pull down the full-quality original whenever you want
it, or automatically.

The interface is monochrome and HeroUI-inspired, with halftone dot screens rendered live on the GPU.

**[Download the latest APK](https://github.com/hosfinni/Grams-Mobile/releases/latest)**

**On a PC?** [Grams for Linux](https://github.com/hosfinni/Grams-Desktop) is the desktop edition for Arch Linux.
It backs up your Pictures and Screenshots folders (and any other folder you choose) into the same group and
library.

![Grams: welcome, library (light and dark), sync and settings](docs/screenshots.jpg)

<sub>Screenshots from the CI emulator run, using the debug build's demo data (the abstract "photos" are generated test images).</sub>

---

## Features

- **Lossless backup.** Every photo and video is sent with `sendDocument` and content-type detection
  turned off, so Telegram stores the exact original bytes. Nothing is recompressed, and EXIF data, including
  GPS, is kept (Grams requests `ACCESS_MEDIA_LOCATION` and reads the unredacted original).
- **Instant upload.** A small foreground service watches MediaStore and starts uploading the moment the camera
  finishes writing a file. Newest items always jump the queue, even during a large backlog. Without the
  service, a MediaStore content-trigger job takes over within seconds, and an hourly job acts as a safety net.
- **Reverse sync.** Link another phone to the same bot and group to see everything:
  - *Previews*: only the small JPEG thumbnail (≤ 320 px) is downloaded per item, so the library is cheap to
    browse.
  - *Originals*: every original is downloaded into `Pictures/Grams` automatically. Each one is verified
    against the uploader's SHA-256 before it's published to the gallery.
  - Opening a cloud photo shows its plain preview immediately, downloads the original with a bottom
    progress bar, then replaces the preview after decoding. Viewing uses a bounded temporary cache;
    use Download original to save it to the phone gallery. Failed downloads keep the preview and offer Retry.
  - Any single item can be saved on demand from the viewer, or many at once with multi-select.
  - If you delete a backed-up file in another gallery app, Grams keeps the cloud entry and skips
    automatic restoration. Open it to view the original, or choose **Download original** to restore
    it. The trash button **inside Grams** asks to delete both phone and Telegram copies.
- **Folders.** In **Library → Folders → New folder**, enter a name and optionally turn on **Require
  unlock**. Long-press photos, tap the folder icon, and pick a destination. To move photos back,
  select them inside the folder and choose **Library**. A photo belongs to one folder at a time.
  - Locked folders use Android's strong biometric or device PIN, pattern or password. Anyone who can
    unlock the device this way can open them. Leaving the folder, switching tabs or backgrounding
    Grams closes the folder. Folder names remain visible.
  - Organization and locking apply to this installation. The lock controls access in the Grams UI.
    It does not encrypt files or hide originals in Telegram, other apps or other devices. Backups
    continue, and saving an original makes it available to other gallery apps. Disconnecting,
    clearing app data or uninstalling removes these local assignments and locks.
- **Big files.** The official Bot API only lets bots download files up to 20 MB, so anything larger is split
  into 19 MB parts and reassembled on download. With a self-hosted
  [telegram-bot-api](https://github.com/tdlib/telegram-bot-api) server, files up to 2 GB are sent whole.
- **Resumable.** Uploads, split parts and downloads survive the app being killed. Interrupted parts resume,
  and half-written downloads are cleaned up.
- **De-duplication.** Items are identified by the SHA-256 of their bytes, so the same photo is never uploaded
  twice, including photos that came down from the cloud.
- **Controls.** Folder selection, photos and/or videos, back up everything or only new shots, Wi-Fi only,
  videos on Wi-Fi only, charging only, pause, silent uploads, and a custom Bot API server.

## How it works

```
 Phone A ──sendDocument──▶  Telegram group  ◀──getFile── Phone B
    │                        │  photo files (originals + 320px thumbnails)
    └──edit/pin──▶  📌 grams-library.json.gz   ◀──getChat── (reads the pinned index)
```

Bots can't read a chat's history, but they *can* read the chat's pinned message. Grams uses that.

1. Each upload is a document message. Telegram returns a `file_id` for the original and one for the thumbnail
   that Grams attaches.
2. Grams keeps a **library index** (gzipped JSON listing every item's checksum, name, size, capture time,
   dimensions, device and Telegram file ids) as a pinned document in the group. After uploading, a device
   reads the current index, merges in its new entries and replaces the pinned file in place
   (`editMessageMedia`).
3. Every device reads the pinned index (`getChat` → `pinned_message`) to learn about items from other devices,
   then fetches previews or originals with `getFile`.
4. Merges are per-entry last-writer-wins with tombstones for deletions. If two phones publish at the same
   moment, each one re-reads the index a few seconds later. If its entries are missing it publishes again, so
   the index always converges on the union.

`file_id`s belong to the bot that created them, so **every device must use the same bot token**.

## Setup

1. **Install the app.** Download `grams-<version>.apk` from the
   [latest release](https://github.com/hosfinni/Grams-Mobile/releases/latest) on your phone and open it. Or build
   it yourself (see below). A build of the very latest commit is in the `grams-apk` artifact of the latest
   [Android workflow run](https://github.com/hosfinni/Grams-Mobile/actions/workflows/android.yml).
2. **Create a bot.** Open [@BotFather](https://t.me/BotFather), send `/newbot`, and copy the token into Grams.
3. **Link a group.** Tap *Add @yourbot to a group* in Grams. Telegram opens a group picker and suggests admin
   rights for the bot (pin and delete messages). Keep them. Back in Grams the group appears automatically.
   A new private group just for Grams is best. Don't pin other messages there, because the library index
   needs to be the most recent pin.
4. **Allow access** to photos and videos (full access, not "selected photos"), photo locations and
   notifications.
5. **Choose how this phone syncs**: back up all camera photos or only new ones, and whether photos from your
   other phones show up as previews or full originals.

On your other phones, install Grams and use **the same bot token and the same group**.

For reliable background uploads, set Grams' battery usage to *Unrestricted* (Sync → Battery usage).

## Limits worth knowing

- Telegram limits bots to roughly 20 messages per minute per group. A large first backup takes a while: Grams
  respects the server's `retry_after` and keeps going. Instant uploads of new shots aren't affected in
  practice.
- The official Bot API caps uploads at 50 MB per request and downloads at 20 MB per file, hence the 19 MB parts.
  Parts of a split video show up in the group as `name.mp4.001`, `.002`, and so on. Use a self-hosted Bot API
  server to send big videos whole.
- Trash deletes the selected files from this phone (after Android confirms) and their Telegram file
  messages. Other phones keep copies already saved there. A cloud entry is removed only after every
  file message is confirmed gone; failures are shown instead of silently hiding the photo. Telegram
  bots cannot delete messages older than 48 hours: delete those file messages in Telegram, then retry
  trash in Grams to update the library index. Canceling Android confirmation keeps cloud copies.

## Privacy and security

- The bot token is encrypted with an AES-GCM key held in the Android Keystore and excluded from Android
  backups.
- Grams only talks to the Bot API endpoint you configure (`api.telegram.org` by default). There are no
  analytics, no third-party services, and no servers of its own.
- Anyone with the bot token, or anyone in the group, can see your photos. Keep the group private and the
  token secret.

## Building

Requirements: JDK 17 and the Android SDK (compile SDK 36). Then run:

```bash
./gradlew testDebugUnitTest      # unit tests (index merge, Telegram client)
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
```

Each setup step has expandable instructions, including permission choices and troubleshooting.

CI also boots Pixel emulators on Android 13 (API 33) and Android 14 (API 34), walks through every screen using the debug build's demo mode
(`.github/scripts/smoke.sh`), fails the run if the app crashes, and prints compact screenshots into the log.

Both build types are signed with the development key in `app/grams-dev.keystore`, so every CI build installs
over the previous one. Before you distribute the app to anyone else, replace it with your own key
(`signingConfigs` in `app/build.gradle.kts`).

### Project layout

```
app/src/main/java/app/grams/
├── telegram/   Bot API client (OkHttp + kotlinx.serialization), flood-wait handling
├── manifest/   Library index format, gzip codec, merge rules
├── data/       Room catalogue (local media, cloud items, upload parts, activity log), settings, token store
├── media/      MediaStore scanning, hashing, thumbnails, gallery writer, preview cache + Coil fetchers
├── sync/       Sync engine, library index sync, WorkManager jobs, instant-upload service, notifications
└── ui/         Compose UI: theme, icons, AGSL halftone shaders, Hero components, screens
```

## Releasing

1. In `app/build.gradle.kts`, raise `versionCode` by one and set `versionName` to the new version.
2. Commit, then tag and push: `git tag v1.1.0 && git push origin main v1.1.0`.

The Android workflow builds and tests the tag, runs the emulator smoke test, and publishes
`grams-<version>.apk` as a [GitHub release](https://github.com/hosfinni/Grams-Mobile/releases). It refuses to
publish if the tag doesn't match `versionName`, so a release never ships under the wrong number.

## Credits

Fonts: [Archivo](https://github.com/Omnibus-Type/Archivo), [Geist and Geist Mono](https://github.com/vercel/geist-font),
all under the SIL Open Font License (see `licenses/`). Icons are drawn in the style of [Lucide](https://lucide.dev).

