# Status and handoff (2026-11-30)

Read with `PLAN.md` (design) and `device-notes.md` (measurements from the phone).

## Done
- **M0:** `build.ps1`, probe MIDlet, PC test harness, image host TLS check. The AMR upload check is still open, and the user ranks it low (voice is M4).
- **M1:** our root certificate is on the phone; a signed JAD installed from the file manager opens port 443.
- **TLS:** `src/arena/tls` with the server check (moved up from M6). `src/arena/store/Entropy` and `SeedStore`. Verified on the phone with probe 0.3.0.
- **M2 (app core):** tested on the PC, in the emulator and on the phone (0.1.0, results in `device-notes.md`).
  - `arena.net`: HTTP/1.1 GET with keep-alive, Content-Length and chunked bodies, own gzip inflater, 3 attempts, 30 s stall guard.
  - Verified-certificate cache (`tls/CertificateCache`), kept in RMS. Only the issuer signature is skipped.
  - `arena.json`, `arena.api` (`me`, channel listing), `arena.sync.ChannelSync`.
  - Token import from `arena-token.txt` (JSR-75), refused until 32 key presses; stored in RMS.
  - Channel cache in RMS, refreshed in the background when older than 24 h or on request.
  - Canvas UI: home (D-pad cross), set-up, channel list, menu, about.

## Next
M3: text and camera capture, channel picker, outbox and uploader, the four entry MIDlets.

### Not confirmed on the phone
The user reported that 0.1.0 works, including the fetch, reopening, refresh and stop. Not mentioned: volume paging, the End key followed by a restart, whether permissions can be set to "Always allowed".
- Whether closing a socket releases a blocked read, which the stall guard relies on. Stop does not show this: the app drops the old fetch and can start a new one either way. Check it with a probe before uploads depend on it.

## Things to know
**Left for M3**
- `HttpClient` has only GET. Uploads need POST and PUT with a streamed body, and a retry rule for requests that are not safe to repeat.
- `JsonWriter` (from the plan) was not built; it is only needed for POST.
- `TinyTLS.write` sends 1 KB records, allocating and flushing each one. Improve this before measuring uploads.
- Preparing the next X25519 key while idle is not done.
- Entry by `TextBox` as a second way to set the token is not built.
- Capture tiles on the home screen are greyed; the camera key only says so.
- `build.ps1` app target needs `mmapi.jar` and the camera and recording permissions once capture is added.

**API (measured from the PC)**
- 92 channels fit one `per=100` page: 122 KB plain, 11 KB with `Accept-Encoding: gzip`, sent chunked. Stored on the phone they take 6 KB.
- On `/v3/users/{id}/contents` the `sort` parameter works backwards (`updated_at_desc` returned oldest first). The app leaves it out and sorts on the phone.
- Premium rate limit: 300 reads per 60 s (`x-ratelimit-*` headers).
- The token file is in the project root and ignored by git. Never print it. With curl, pass the header through `-K -`.
- Test uploads go only to the private channel `are.na-j2me-test` (id 6075269). Write access is not yet confirmed. Only read requests have been made.

**Performance**
- New connection about 4-5 s on EDGE, request on an open one 0.4-2.4 s: keep one session per outbox flush, consider connecting during capture.
- EDGE connections sometimes fail or stall.

**Commands**
- Build: `.\build.ps1` (app), `-Target probe`. Bump the version in `build.ps1` for each update that goes on the phone.
- PC tests: `.\desktop\test.ps1` (`-Offline` skips the live servers, `-Account` also reads the real channel list). It lists the MIDP-free sources it compiles.
- Emulator tests: `.\tools\emulator-test.ps1`. Drives the app by key codes with real RMS and file access and a made-up server, then one real TLS connection with an invalid token. Screen pictures land in `build\emulator-run`. The user need not touch it.
- By hand: `emulator.exe -Xdevice:SonyEricsson_JP8_240x320_Emu -Xdomain:maximum -classpath <full path>\dist\Arena.jar arena.midlet.ArenaMidlet` (in `C:\SonyEricsson\JavaME_SDK_CLDC\WTK2\bin`). Stop the `emulator` and `zayit` processes afterwards.
- Deploy: USB mass storage, copy **both** `.jar` and `.jad` to `other` on the drive labelled `PHONE`, then open the `.jad` on the phone. If Windows will not eject, flush with `Write-VolumeCache` and unplug.
- The user sends phone screen photos to `C:\Users\anton\Downloads\dump`.
- Trusted issuers: `sh tools/make-pins.sh`.

**Working agreements**
- Commit or push only when asked. Remote: private `AntonSoeffing/are.na-j2me`.
- Back up `signing\` outside git (not yet confirmed done).
