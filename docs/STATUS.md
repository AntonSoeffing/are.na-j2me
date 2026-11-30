# Status and handoff (2026-11-30)

Read with `PLAN.md` (design) and `device-notes.md` (measurements from the phone).

## Next: M5, browsing
M0 to M4 are done and in `master`. The user reported on 2026-11-30 that app **0.4.2** works on the phone. **0.4.3** adds the voice quality setting; it is tested on the PC and in the emulator, **not yet on the phone**. Start M5 on a new branch from `master`; give the next phone build version 0.5.0.

M5 (see `PLAN.md`): browsing (channels, contents, item view with small images, paging), the server search fallback in the picker, "Search my blocks", and "Connect to..." for existing blocks.

Starting points:
- `app/ChannelsScreen.chosen` only says that opening channels comes later. Home, down, leads there.
- `api/ArenaApi` parses replies as they arrive (see `channelPage`). `hasBlock` already reads `/v3/channels/{id}/contents`, where `sort=created_at_desc` gives newest first.
- An image block has `image.small`, `medium`, `large` and `square`, each with a `src` on `images.are.na` (the probe's TLS check with our trusted issuers passed for that host). `image.src`, the original, is on a `cloudfront.net` host, not checked with our TLS. One `large` address fetched from the PC gave `image/jpeg` although it asks the server for WebP too; check what the phone gets, as it cannot show WebP, and what PNG pictures give. `app/Previews` scales pictures and turns them.
- `net/HttpClient` serves one host and one request at a time; `sync/Uploader` has its own, so browsing needs its own thread and connections.
- `app/PickerScreen` sends outbox items. "Connect to..." needs it for a block that already exists (`POST /v3/connections`).

Open from M4, not reported from the phone: a 2 minute recording (about 2 MB in 16 bit, kept in RMS), how long the gallery takes to list many pictures, pictures on the memory card.

Later, asked for by the user: a settings screen (with a choice of start screen) and dark mode. Photo size and voice quality are in the menu until then.

## Two computers
The user works on this project from two PCs.
- Pull at the start of a session. Before changing PCs, commit and push (when the user agrees).
- Both PCs need the same `signing\` folder, or an update from one may not install over a build from the other. The current one has the keys of 2026-11-30 ("Arena J2ME Root 2"); the phone has that root and runs builds signed with it.
- [ ] Copy it to the other PC, replacing the older `signing\` there. Until then, do not put a build from that PC on the phone.
- Each PC has its own `arena-token.txt`.

## Done
- **M0:** `build.ps1`, probe MIDlet, PC test harness, image host TLS check. The AMR upload check was done with M4: refused.
- **M1:** our root certificate is on the phone; a signed JAD installed from the file manager opens port 443.
- **TLS:** `src/arena/tls` with the server check (moved up from M6). `src/arena/store/Entropy` and `SeedStore`. Verified on the phone with probe 0.3.0.
- **M2 (app core):** tested on the PC, in the emulator and on the phone (0.1.0, results in `device-notes.md`).
  - `arena.net`: HTTP/1.1 with keep-alive, Content-Length and chunked bodies, own gzip inflater, 3 attempts, 30 s stall guard.
  - Verified-certificate cache (`tls/CertificateCache`), kept in RMS. Only the issuer signature is skipped.
  - `arena.json`, `arena.api`, `arena.sync.ChannelSync`.
  - Token import from `arena-token.txt` (JSR-75), refused until 32 key presses; stored in RMS.
  - Channel cache in RMS, refreshed in the background when older than 24 h or on request.
  - Canvas UI: home (D-pad cross), set-up, channel list, menu, about.
- **M3 (capture), app 0.2.0:** tested on the PC (including real uploads), in the emulator and on the phone (results in `device-notes.md`): camera, upload (15-20 s from shot to sent), permissions, note restore and sending after a restart work.
  - `HttpClient.send` (POST, PUT, streamed body, progress). A request that must not be repeated ends in `UnconfirmedException` once any of it was sent.
  - `store/Outbox`, `store/Item` (RMS stores `outbox` and `photos`), `sync/Uploader` (one thread; presign, PUT, create; pauses 10 s to 10 min).
  - Every block is created with `metadata.arena_j2me = <random mark>`. After a lost reply the uploader looks for the mark among the 40 newest blocks of the first channel before sending again.
  - Note (`TextBox`, saved every 3 s while typing), camera (`capture/MmapiCamera`), review, channel picker (recent first, digit search, `#` repeats the last send), outbox and item screens.
  - TLS sends 4 KB records from one buffer; the next X25519 key is made while the uploader is idle; it connects as soon as something is captured.
- **0.3.0 and 0.3.1**, tested on the phone:
  - One MIDlet only, so the phone no longer asks which entry to start.
  - The title bar leaves its right corner (`Theme.CORNER`) to the phone's network icon; home tiles are sized from the font.
  - "+ New channel" above the channels in the picker: name, visibility, `sync/ChannelCreation`, then back with it marked. After a lost reply it looks for its `metadata` mark in the channel list before creating again.
  - Photos are 1600x1200 by default; the picker says that C unmarks all channels; "Taking picture..." is a soft key label, clear of the viewfinder.

- **M4 (voice and gallery), app 0.4.0 to 0.4.3**. As of 0.4.0, which works on the phone:
  - Are.na refuses AMR, so voice records PCM WAV (`capture/MmapiSound`: the phone's PCM default, which is 8000 Hz, 16 bit, mono) and halves 16-bit sound to mu-law (`media/Wav`) for storing and sending. For playing it is expanded again.
  - `app/VoiceScreen`: hold the centre key, release to stop, at most 2 minutes, under 0.7 s is dropped. Pressing again also stops. If something covers the screen while starting (a permission question), recording runs until the key is pressed. Review: play, re-record, channels, `#`, `*`.
  - `files/Gallery` lists JPEG, PNG and GIF files, newest first, from `fileconn.dir.photos`, `c:/pictures/` and `DCIM/` and `pictures/` on the card, two folders deep.
  - `Item.FILE` stores only the URL; the file is streamed at upload, under its own name, and is never deleted. If it is gone, the item fails.
  - Outbox record version 2; items of 0.3 are still read. JAD has the `RecordControl` permission.
- **0.4.1:**
  - Gallery is a grid of three columns. Centre marks (at most 20), `C` unmarks, `*` views one larger, "Channels" sends the marked ones or the one under the cursor, `#` as last time. Each becomes its own block, the oldest sent first; going back from the picker drops the drafts. Small views come from the EXIF thumbnail (`media/Exif`), else files up to 1 MB are decoded (`app/Previews`).
  - "sent" shows only on the home screen, for 5 seconds. Elsewhere the badge only says what is still to be sent.
- **0.4.2**, works on the phone:
  - Previews follow the EXIF orientation (`media/Exif`, `app/Previews`).
  - In the larger view, left and right turn a JPEG by a quarter. The turn lasts for that visit of the gallery and goes with the item (outbox record version 3).
  - `media/JpegTurn` changes or adds only the orientation tag while the file is uploaded; the picture data and the file on the phone stay as they are. Are.na showed such files upright (checked from the PC with test blocks).
- **0.4.3:**
  - Menu, "Voice quality": normal (mu-law, about 8 KB a second) or 16 bit (as recorded, twice that). The phone records at 8000 Hz either way. The setting is the second byte of the `settings` store.

## Things to know
**Not built**
- Browsing, server search in the picker (M5).
- Not testable on this phone, accepted: creating a channel without a connection (the phone does not start without a SIM).
- Camera zoom on the volume keys.
- Offline channel creation: unlike captures, a new channel is not queued.
- The gallery opens every picture file for its date before showing the list; with hundreds of pictures this may be slow on the phone.
- A recording in progress is lost if the app is closed.
- Exit stops sending; queued items go out at the next start.

**Differences from the plan**
- Photos are kept in RMS only, not in JSR-75 files: no file prompts and no leftover files. A sent photo is deleted. At 1600x1200 one is roughly 500 KB, and the phone memory had about 8 MB free.

**API (measured from the PC)**
- 92 channels fit one `per=100` page: 122 KB plain, 11 KB with `Accept-Encoding: gzip`, sent chunked. Stored on the phone they take 6 KB.
- On `/v3/users/{id}/contents` the `sort` parameter works backwards (`updated_at_desc` returned oldest first). The app leaves it out and sorts on the phone. On `/v3/channels/{id}/contents`, `created_at_desc` does give newest first.
- Block `metadata` is returned in channel listings at once, also while an image is still a `PendingBlock`.
- An image block without a title gets the uploaded file's name as title; the app names files `W910i-<date>-<time>.jpg`.
- Premium limits: 300 reads and 60 writes per 60 s (`x-ratelimit-*` headers).
- The token file is in the project root and ignored by git. Never print it. With curl, pass the header through `-K -`.
- Uploads: `audio/amr`, `audio/3gpp`, `video/3gpp`, `audio/aac` and `application/octet-stream` are refused at presign ("Unsupported content type"). `audio/wav`, `audio/mpeg`, `audio/mp4` and `video/mp4` are accepted. A WAV file, PCM or mu-law, becomes an `Attachment` block served as `audio/x-wav`. The user checked on 2026-11-30 that a test tone sent this way can be heard on are.na.
- Test uploads go only to the private channel `are.na-j2me-test` (id 6075269). Write access is confirmed. It holds test blocks, among them test tones (`W910i-wav-check`, `W910i-mulaw-check`).

**Performance**
- New connection about 4-5 s on EDGE, request on an open one 0.4-2.4 s.
- EDGE connections sometimes fail or stall.

**Commands**
- Build: `.\build.ps1` (app), `-Target probe`. Bump the version in `build.ps1` for each update that goes on the phone.
- PC tests: `.\desktop\test.ps1` (`-Offline` skips the live servers, `-Account` also reads the real channel list, `-Upload` creates four blocks in the test channel). It lists the MIDP-free sources it compiles.
- Emulator tests: `.\tools\emulator-test.ps1`. Drives the app by key codes with real RMS and file access, a made-up server, editor, camera and microphone, then the emulator's camera and recorder and one real TLS connection with an invalid token. Screen pictures land in `build\emulator-run`. The user need not touch it.
- By hand: `emulator.exe -Xdevice:SonyEricsson_JP8_240x320_Emu -Xdomain:maximum -classpath <full path>\dist\Arena.jar arena.midlet.ArenaMidlet` (in `C:\SonyEricsson\JavaME_SDK_CLDC\WTK2\bin`). Stop the `emulator` and `zayit` processes afterwards.
- Deploy: USB mass storage, overwrite **both** `.jar` and `.jad` in `other` on the drive labelled `PHONE`, then eject it; the user opens the `.jad` on the phone. The Explorer "Eject" verb may leave it mounted, and so did `DeviceIoControl` with `IOCTL_STORAGE_EJECT_MEDIA` on one try. What worked then: `CM_Request_Device_Eject` (cfgmgr32) on the `USB\VID_0FCE...` mass storage device; check that the drive is no longer readable.
- The user sends phone screen photos to a `dump` folder: `%USERPROFILE%\sync\temp\w910_dev\dump` last time, `Downloads\dump` before that.
- On the PC `RMT-01`, `build\deploy.ps1` (not in git) copies both apps to the phone, checks them and removes the drive.
- Installing a root certificate needs flash mode (`device-notes.md`). On the second PC, A2Uploader is in `%USERPROFILE%\sync\temp\w910_dev\a2uploader`.
- Trusted issuers: `sh tools/make-pins.sh`.
- New signing keys, only if every copy of `signing\` is lost: `.\tools\make-signing.ps1 -Name '<a name not yet on the phone>'`.
- After installing the SE SDK, open a new terminal: the emulator needs `C:\Program Files (x86)\VoiceAge\Common`, which the installer adds to PATH. Without it the log says `Couldn't load zayitlib.dll library`. In an old terminal: `$env:PATH = "C:\Program Files (x86)\VoiceAge\Common;$env:PATH"`.

**Working agreements**
- Commit, merge or push only when asked. Remote: private `AntonSoeffing/are.na-j2me`.
- Back up `signing\` outside git (the keys of 2026-11-30: not yet confirmed done).
