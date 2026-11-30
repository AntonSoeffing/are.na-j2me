# Status and handoff (2026-11-30)

Read with `PLAN.md` (design) and `device-notes.md` (measurements from the phone).

## Next: test 0.3.0 first
**0.3.0 is untested on the phone. Test it, and fix what fails, before starting M4 or anything else new.** It has only passed the PC tests (`-Offline`) and the emulator tests (95 checks), with a made-up server.

This work is on branch `m3-capture`, pushed but not merged: `master` stops at app 0.1.0. Merge it once 0.3.0 has passed on the phone and the user agrees.

Build: the signed 0.3.0 is in `dist\` (not in git; `.\build.ps1` makes it again). The user installs it (see Deploy below) and sends photos.

**First: give the phone the new root certificate.** The signing keys were replaced on 2026-11-30 ("Arena J2ME Root 2", see Two computers) and the phone does not have them yet. With them, the offline and `-Account` PC tests and the 95 emulator checks pass.
- [ ] Copy `signing\phone\arena-ca2.cer` and `default_upgrade.xml` to `/tpa/preset/default` (flash mode and tool as in `device-notes.md`; A2Uploader is in `%USERPROFILE%\sync\temp\w910_dev\a2uploader`), reboot, and find the certificate in the phone's security settings. The old root can stay.
- [ ] Send anything still in the 0.2.0 outbox before installing: with a new signer the phone may refuse the update or drop the app's data. If so, remove the old app, install again and import `arena-token.txt`.

## Two computers
The user works on this project from two PCs.
- Pull at the start of a session. Before changing PCs, commit and push (when the user agrees).
- Both PCs need the same `signing\` folder, or an update from one may not install over a build from the other. The current one has the keys of 2026-11-30.
- [ ] Copy it to the other PC, replacing the older `signing\` there. Until then, do not put a build from that PC on the phone.
- Each PC has its own `arena-token.txt`.

On the phone:
- [ ] No list of entries at start; token, channels and outbox kept over the update from 0.2.0.
- [ ] Title bar text clear of the globe icon, also during an upload.
- [ ] Home tiles: "Channels" inside its box (the layout was worked out from a photo; the emulator's font is smaller).
- [ ] A note and a photo still send, as in 0.2.0 (the picker has a new first row, and the app start-up changed).
- [ ] "+ New channel" (Up once in the picker): name, then visibility; back in the picker with it marked; it is on Are.na with that visibility; the capture arrives in it.
- [ ] New channel without a connection: an error with Retry and Back, and the capture is kept.
- [ ] Photo sizes above 640x480 (Menu, "Photo size" steps through three): snapshot, preview, storing about 500 KB in RMS, upload.
- [ ] Still open from 0.1.0: volume paging.

Channel creation has **never run against the real server**: only the test channel was approved for writes. It can be tried from the PC first if the user agrees to a new private test channel. That would also confirm that the channel listing returns `metadata`, which the lost-reply check relies on (taken from the API spec).

After that:
1. M4: voice capture (hold to record) and the gallery picker with streaming upload.
2. Later, asked for by the user: settings screen (with a choice of start screen) and dark mode.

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
- **0.3.0 (written, not yet tested on the phone; see Next):**
  - One MIDlet only, so the phone no longer asks which entry to start.
  - The title bar leaves its right corner (`Theme.CORNER`) to the phone's network icon; home tiles are sized from the font.
  - "+ New channel" above the channels in the picker: name, visibility, `sync/ChannelCreation`, then back with it marked. After a lost reply it looks for its `metadata` mark in the channel list before creating again.

## Things to know
**Not built**
- Voice and gallery (M4); browsing, server search in the picker (M5).
- Camera zoom on the volume keys.
- Offline channel creation: unlike captures, a new channel is not queued.
- The recording permission is not yet in the JAD.
- Exit stops sending; queued items go out at the next start.

**Differences from the plan**
- Photos are kept in RMS only, not in JSR-75 files: no file prompts and no leftover files. M4 gallery uploads should stream the original file (`net/RequestBody`).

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
- Deploy: USB mass storage, copy **both** `.jar` and `.jad` to `other` on the drive labelled `PHONE`, then open the `.jad` on the phone. If Windows will not eject, flush with `Write-VolumeCache` and unplug.
- The user sends phone screen photos to `C:\Users\anton\Downloads\dump`.
- Trusted issuers: `sh tools/make-pins.sh`.
- New signing keys, only if every copy of `signing\` is lost: `.\tools\make-signing.ps1 -Name '<a name not yet on the phone>'`.
- After installing the SE SDK, open a new terminal: the emulator needs a library folder that the installer adds to PATH.

**Working agreements**
- Commit or push only when asked. Remote: private `AntonSoeffing/are.na-j2me`.
- Back up `signing\` outside git (the keys of 2026-11-30: not yet confirmed done).
