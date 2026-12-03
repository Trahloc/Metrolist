# Import library data from stock Metrolist into Metroloc

Metroloc is a side-by-side Android build (`com.metrolist.music.offline`) of the same codebase as release Metrolist (`com.metrolist.music`). It does not replace the stock app. Use a Metrolist **settings backup** (`.zip`) to move library and preferences; audio files need separate handling when they lived in private app storage.

## What the built-in backup contains

Exports are created under **Settings → Backup and restore → Export backup**. The archive includes:

| Content | In backup? | Notes |
| --- | --- | --- |
| Library database (`song.db`) | Yes | Playlists, likes, play counts, history, podcast progress, lyrics cache rows, `cached_audio` metadata, formats, etc. |
| App settings (`settings.json`) | Yes | Portable preferences, including most session secrets (see login below). |
| Downloaded / cached audio **files** | No | Only paths and sizes in `cached_audio`; the zip is not a full media export. |
| Playback tee cache (`cache/playback-tee`) | No | Rebuilt during playback. |
| Image / animated-artwork caches | No | |
| `customDownloadPath` (SAF tree) | No | Excluded as device-specific; re-pick the folder in Metroloc. |
| Auto-backup copies on disk | No | Export manually from stock Metrolist. |
| Client-health / dev-only telemetry blobs | No | |

Restore validates format version and database schema, may run legacy conversion, then restarts the app and applies staged data on next launch.

## Cross-app restore (stock → Metroloc)

There is **no package name check** in restore logic. A backup from `com.metrolist.music`, `com.metrolist.music.debug`, or another flavor can be imported into `com.metrolist.music.offline` as long as the database version is not newer than the installed app.

### YouTube / account login

Session fields (`innerTubeCookie`, `visitorData`, `dataSyncId`, account display metadata, Last.fm, ListenBrainz, lyrics API keys, Discord tokens, etc.) are stored in the portable settings export as **decrypted values** and are re-encrypted with **Metroloc’s own Android Keystore** on import. You should **not** need to sign in again if the backup was taken while logged in.

If login fails after restore, use **Settings → Account** and paste a token again. Nothing in the backup is tied to the old package’s keystore alias.

### Not restored from backup (reconfigure manually)

- Custom download folder (`customDownloadPath`)
- Device Connect paired devices, Listen Together paired room code, Spotify OAuth session (partially excluded from credential export)
- Pending download queue JSON
- Auto-backup schedule state (re-enable if wanted)

### Downloaded and cached audio

Paths in `cached_audio` fall into three cases:

1. **Public Music folder** (`Music/Metrolist/Downloads` or shared cache under external media) — paths still point at the same files after restore; playback works without copying.
2. **Content `content://` URIs** (custom SAF folder) — still valid if the same tree is selected in Metroloc (**Settings → Storage**). Until you re-select the tree, downloads may show as missing.
3. **Private app storage** (`/data/.../files/downloads/` or `.../audio_cache/`) — the backup keeps the **old package’s** absolute path. Metroloc cannot read another app’s directory. On restore, Metroloc rewrites those rows to **its own** `files/downloads/` and `files/audio_cache/` layout so copied files can be found.

For case 3 you must copy audio from stock Metrolist into Metroloc’s data directory (root, `adb`, or backup tool), preserving subpaths under `files/downloads/` and `files/audio_cache/`. If you skip copying, library metadata remains but offline playback for those tracks fails until you download again.

Internal **stream cache** (not fully downloaded songs) is not in the backup; expect to re-stream or use offline-first prefetch on Metroloc.

## Recommended phone workflow

1. On **stock Metrolist**, open **Settings → Backup and restore → Export backup** and save the `.zip` outside app storage (Files, Google Drive, PC).
2. (Optional) In **Settings → Storage**, note whether downloads use internal, public Music, or a custom folder. If internal, plan the `adb` copy step below.
3. Install **Metroloc** (`offline` APK) alongside Metrolist; it appears as **Metroloc** in the launcher.
4. Open Metroloc → **Settings → Backup and restore → Restore backup** and pick the zip. Confirm; the app restarts once.
5. If you used a **custom download folder**, open **Settings → Storage** and select the same SAF folder again.
6. Enable **Offline-first queue** under **Settings → Storage** if you want Metroloc’s prefetch/fallback behavior (enabled automatically on the `offline` build variant).
7. Play a liked offline track and a streamed track to verify login and cache paths.

## ADB helpers (USB debugging)

Package names:

- Stock release: `com.metrolist.music`
- Stock debug: `com.metrolist.music.debug`
- Metroloc: `com.metrolist.music.offline`

Push a backup file to the device (then pick it from the restore UI):

```sh
adb push metrolist-backup-20260101-120000.zip /sdcard/Download/
```

Copy internal downloads from stock Metrolist into Metroloc (requires a debuggable build or root; paths adjust if your user id is not `0`):

```sh
STOCK=com.metrolist.music
METROLOC=com.metrolist.music.offline

adb shell "run-as $STOCK tar -C files -c downloads audio_cache" | \
  adb shell "run-as $METROLOC tar -C files -x"
```

`run-as` only works when the target build is debuggable (e.g. debug/offline debug builds). On a normal release-signed stock install without root, use a public Music download location before exporting the backup, or re-download inside Metroloc.

Inspect pending restore state:

```sh
adb shell run-as com.metrolist.music.offline ls -la files/no_backup/pending-restore 2>/dev/null || true
```

## What this does not do

- Merge two live libraries without restore (use export/restore, not import-from-other-app UI).
- Move iOS or desktop backups onto Android (platform field is validated; use the same platform’s app).
- Downgrade database schema (restore rejects backups newer than the installed app).

For general backup behavior see [install README](install/README.md#before-updating-or-uninstalling) and [development.md](development.md) (Backup and restore section).