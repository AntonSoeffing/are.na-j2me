# Status and handoff (2026-11-30)

Read with `PLAN.md` (design) and `device-notes.md` (measurements from the phone).

## Next: M4, voice and gallery
M0 to M3 are done. The user reported on 2026-11-30 that app **0.3.1** works on the phone, and it is merged into `master`. Start M4 on a new branch from `master`; give the next phone build version 0.4.0.

M4 (see `PLAN.md`): hold-to-record voice capture, and a gallery picker with streaming upload. The two home tiles are greyed and only show a notice.

Starting points:
- **Check first, from the PC:** whether Are.na accepts and plays `audio/amr` (open since M0). The phone lists only `amr`, `amr-nb` and `pcm` for audio, so a refusal changes the voice design. Uploads go to the test channel only.
- **Gallery:** the original file is streamed to S3 (`net/RequestBody`, which is opened again for every try). The outbox so far keeps media bytes in RMS (`store/Outbox`, `store/Item`), so it needs a kind of item that points to a file. Camera pictures are in `file:///c:/camera/`, the memory card is `file:///e:/`.
- **Voice:** `build.ps1` needs the recording permission in the JAD.
- The upload content type and the file name in `sync/Uploader` are fixed to JPEG.

Later, asked for by the user: a settings screen (with a choice of start screen) and dark mode.

## Two computers
The user works on this project from two PCs.
- Pull at the start of a session. Before changing PCs, commit and push (when the user agrees).
- Both PCs need the same `signing\` folder, or an update from one may not install over a build from the other. The current one has the keys of 2026-11-30 ("Arena J2ME Root 2"); the phone has that root and runs builds signed with it.
- [ ] Copy it to the other PC, replacing the older `signing\` there. Until then, do not put a build from that PC on the phone.
- Each PC has its own `arena-token.txt`.

## Done
- **M0:** `build.ps1`, probe MIDlet, PC test harness, image host TLS check. The AMR upload check is still open, and the user ranks it low (voice is M4).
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

## Things to know
**Not built**
- Voice and gallery (M4); browsing, server search in the picker (M5).
- Not testable on this phone, accepted: creating a channel without a connection (the phone does not start without a SIM).
- Camera zoom on the volume keys.
- Offline channel creation: unlike captures, a new channel is not queued.
- The recording permission is not yet in the JAD.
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
- Test uploads go only to the private channel `are.na-j2me-test` (id 6075269). Write access is confirmed. It holds a few test blocks.

**Performance**
- New connection about 4-5 s on EDGE, request on an open one 0.4-2.4 s.
- EDGE connections sometimes fail or stall.

**Commands**
- Build: `.\build.ps1` (app), `-Target probe`. Bump the version in `build.ps1` for each update that goes on the phone.
- PC tests: `.\desktop\test.ps1` (`-Offline` skips the live servers, `-Account` also reads the real channel list, `-Upload` creates two blocks in the test channel). It lists the MIDP-free sources it compiles.
- Emulator tests: `.\tools\emulator-test.ps1`. Drives the app by key codes with real RMS and file access, a made-up server, editor and camera, then the emulator's camera and one real TLS connection with an invalid token. Screen pictures land in `build\emulator-run`. The user need not touch it.
- By hand: `emulator.exe -Xdevice:SonyEricsson_JP8_240x320_Emu -Xdomain:maximum -classpath <full path>\dist\Arena.jar arena.midlet.ArenaMidlet` (in `C:\SonyEricsson\JavaME_SDK_CLDC\WTK2\bin`). Stop the `emulator` and `zayit` processes afterwards.
- Deploy: USB mass storage, overwrite **both** `.jar` and `.jad` in `other` on the drive labelled `PHONE`, then eject it; the user opens the `.jad` on the phone. The Explorer "Eject" verb may leave it mounted: lock and dismount the volume with `DeviceIoControl`, then `IOCTL_STORAGE_EJECT_MEDIA` (size 0 afterwards).
- The user sends phone screen photos to `Downloads\dump` (create it if missing).
- Installing a root certificate needs flash mode (`device-notes.md`). On the second PC, A2Uploader is in `%USERPROFILE%\sync\temp\w910_dev\a2uploader`.
- Trusted issuers: `sh tools/make-pins.sh`.
- New signing keys, only if every copy of `signing\` is lost: `.\tools\make-signing.ps1 -Name '<a name not yet on the phone>'`.
- After installing the SE SDK, open a new terminal: the emulator needs a library folder that the installer adds to PATH.

**Working agreements**
- Commit, merge or push only when asked. Remote: private `AntonSoeffing/are.na-j2me`.
- Back up `signing\` outside git (the keys of 2026-11-30: not yet confirmed done).
