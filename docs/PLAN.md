# Are.na for the Sony Ericsson W910i: initial plan

## Context
Goal: a J2ME (CLDC 1.1 / MIDP 2.0, Sony Ericsson JP-8, 240×320) Are.na client for the W910i whose main job is **very fast capture on the go**: text, voice, camera, and gallery images. Each block can go to several channels, chosen from a cached, searchable list with recent channels first. A secondary feature is simple browsing of the user's own channels. The project directory is empty (greenfield). Tooling on hand: Temurin JDK 8 and the SE SDK 2.5.0.6 at `C:\SonyEricsson\JavaME_SDK_CLDC`, which includes WTK2 with `preverify.exe`, `emulator.exe`, `JadTool.jar`, the API jars in `WTK2/lib`, `semc_ext_jp8.jar` and the emulator device `SonyEricsson_JP8_240x320`. Node, ffmpeg and openssl are installed; Ant and Gradle are not.

User decisions: **cert install + JAR signing** (data cable, edit `/tpa`); **2G/EDGE SIM**, so the app must be bandwidth-frugal and offline-first.

## Verified findings (these correct the unverified briefing)
Probed on 2026-11-30 with openssl/curl and the live OpenAPI spec:
- `api.are.na` sits behind Cloudflare. It needs **TLS 1.2 and SNI**; TLS 1.0/1.1 and no-SNI handshakes fail. So the phone's built-in HttpsConnection (SSL3/TLS 1.0) cannot be used.
- Uploads go to **`s3.amazonaws.com`**, a second TLS host with an RSA cert, via presigned PUT. Both hosts accept **`TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256` with X25519**. That one suite works on both, so no P-256 and no Bouncy Castle are needed. `ECDHE_ECDSA` with X25519 fails on both hosts.
- Cloudflare's alternate ports (8443 and others) are closed for api.are.na.
- **Bouncy Castle is not needed.** Discofi (MIT, active, github.com/gtrxAC/Discofi) contains **TinyTLS** (`src/fi/gtrxac/tinytls/`: X25519, AES128, GCM, SHA256, ~10 files, CLDC 1.0). It is proven on SE JP-6+ hardware. Its limits: suite `0xC02B` only, **no cert checking, no secure RNG**.
- **SE blocks `socket://…:443` for unsigned MIDlets.** Discofi's install method: copy a root cert plus `default_upgrade.xml` into `/tpa/preset/default` using Far Manager + SEFP2 over a DCU-60/65 cable, then install a **signed JAD from the phone browser**. Signing also allows "Always allowed" for the camera, mic and filesystem, so capture runs without prompts.
- Are.na **API v3** (`https://api.are.na/v3/openapi.json`) uses Bearer personal tokens, which need write scope. Relevant endpoints:
  - `GET /v3/me`
  - `GET /v3/users/{id}/contents?type=Channel&per=100&page=n`
  - `GET /v3/channels/{id}/contents`
  - `POST /v3/uploads/presign` → `{files:[{upload_url,key,content_type}]}`, then a PUT of the bytes to `upload_url`
  - `POST /v3/blocks {value, title?, description?, channels:[{id}] (≤20), silent?}`. `value` is either text or the S3 URL `https://s3.amazonaws.com/arena_images-temp/<key>`.
  - `/v3/search` is Premium-only. **The user has Premium**, so it is available. Parameters: `query`, `type` (Channel/Block/Text/Image/…), `scope` (`all`/`my`/`following`), `sort`, `page`, `per`. The picker's main search still stays local, because every server query costs a TLS handshake plus an EDGE round trip (several seconds) and doesn't work offline. Server search is the fallback and powers browsing (see UX).
- **W910i platform: DB3150, "A200" (A2) software platform**, not DB2020/A1. Most SE modding tools only target A1; seftool, for example, lists A1 chipsets only. **SEFP2 (Far Manager plugin) does support DB3150** for CID49/51/52 with RED/BROWN/BLUE certificates (esato t-194880), but access depends on CID and colour: retail RED phones may be **write-only** (enough to upload a cert, but you can't read back to check). Use **FAR x86, not x64**. Paths seen on A2: `/tpa/preset/custom`, `/tpa/preset/system/ams` (Java). Discofi's `/tpa/preset/default` + `default_upgrade.xml` route is the main candidate; `customize_upgrade.xml` in `/tpa/preset/custom` is the A2 alternative.
- W910i keys: soft L/R, 5-way navigation, C (clear; there is no Back key), End (closes the app), Activity menu, a side **camera key** (`-24`, JP6+), a **volume rocker** (`-36`/`-37`), and a slider keypad. The Walkman key is probably not available to MIDlets. Measured codes are in `docs/device-notes.md`; slide close/open arrive as `-44`/`-43`. The camera key (`-24`) is confirmed.

## Architecture
Single MIDlet suite, package root `arena`:
```
src/arena/
  tls/     TinyTLS (vendored, MIT header kept) + Transport interface
  net/     HttpClient (HTTP/1.1 over TLS streams), ArenaApi, Uploader (worker thread)
  json/    JsonReader (streaming pull parser), JsonWriter (string escaping)
  store/   Settings, ChannelCache, RecentChannels, Outbox (RMS + JSR-75 files), Entropy
  capture/ CameraCapture (MMAPI), VoiceCapture (MMAPI RecordControl), GalleryPicker (JSR-75)
  ui/      custom Canvas framework (screens, list, softkey bar, status/outbox badge, theme)
  midlet/  ArenaMidlet (the only entry)
desktop/   JavaSE harness: Transport over java.net.Socket for TLS/HTTP/JSON/API smoke tests
build.ps1  javac (-source/-target 1.3, bootclasspath = cldcapi11, midpapi20, mmapi, jsr75, semc_ext_jp8) → preverify → jar → JAD → JadTool sign
signing/   keystore + CA cert (gitignored), README on generating them with keytool
docs/      device-notes.md (probe results), install.md (cert + signed-JAD steps)
```

**TLS changes to TinyTLS** (TLS stays inside the app, with no proxy):
1. Offer only `0xC02F` (ECDHE_RSA) with `rsa_pkcs1_sha256`, the one signature the app can check. (Done 2026-11-30.)
2. Replace its RNG with an `Entropy` pool: a SHA-256 mix of key-event timings, `currentTimeMillis`, free-memory jitter and thread-yield counts, plus a seed persisted in RMS and re-mixed on every run. Without this, the ECDHE private key is predictable and the token can be decrypted passively.
3. Abstract the socket behind `Transport`, so the desktop harness can test the exact same code.
4. HTTP keep-alive: one TLS session per burst (one outbox flush = me/presign/blocks) to save X25519 handshakes. Handle Content-Length and chunked responses, stream every body, and never buffer whole JSON payloads.
5. Server check (moved up from M6, done 2026-11-30): the certificate must name the host, be in date, be signed by a pinned intermediate (GTS WR1-4, Amazon RSA 2048 M01-04; `tools/make-pins.sh`), and its key must have signed the ServerKeyExchange. The host-name check is essential, since those issuers sign certificates for anyone. No revocation check. A rotation toggle is not built.

## UX: built around the W910i's buttons
- **One MIDlet in the suite** (changed 2026-11-30): with the four entries planned at first, the phone asked which one to start every time. A "start in camera/note" setting can give the shortcut back (see Later).
- **Home (works with the slider closed)**: a D-pad cross. Center = camera, Up = note, Right = voice, Left = gallery, Down = browse channels. The header shows outbox status (`↑2 queued`, `✓ sent`).
- **Global keys**: camera key = open viewfinder from anywhere, press again to shoot. Soft-L = primary action (Send/Done). Soft-R = back. End closes the app, so every capture is persisted as soon as it is taken. C = delete character or deselect. Volume ± = page up/down in lists, zoom in the viewfinder.
- **Text**: native `TextBox` so the phone's T9 dictionary works (a Canvas can't provide it). Then the picker.
- **Voice**: hold Center to record, release to stop (walkie-talkie). PCM WAV via `capture://audio`, stored and sent as mu-law, or in 16 bit if chosen in the menu (changed 2026-11-30: Are.na refuses AMR). Review screen: play / re-record / send.
- **Camera**: `capture://video` viewfinder, `getSnapshot` JPEG. The default is the largest size, 1600×1200 (changed 2026-11-30; configurable). Shows a quick preview; Soft-L accepts.
- **Gallery**: JSR-75 listing of `fileconn.dir.photos` and the memory stick DCIM, newest first, as a grid with several pictures selectable (changed 2026-11-30). Small views come from the thumbnail inside the file where there is one. The original files are streamed to S3.
- **Optional title/description**: one keypress (`*`) on the review screen opens a TextBox. Otherwise it is skipped, because speed comes first.
- **Channel picker** (Canvas):
  - The list opens with **recent channels on top** (MRU in RMS), then all channels alphabetically. The last-used set is preselected; C unmarks all.
  - Center toggles selection (multi-select, cap of 20). The header shows "3 selected".
  - Slider open: **T9-style digit search**, like an old phonebook. `2` matches a/b/c at word starts, one keypress per letter, no multi-tap. `0` clears the search.
  - `#` = **send to the same channels as last time** immediately. That makes the fastest path 2 presses after capture.
  - Soft-L = Send: the item is enqueued and the app returns to home at once.
  - **New channel** (added 2026-11-30): the row above the channels asks for a name and visibility (private first), creates the channel and returns with it marked. It needs a connection.
  - **Server fallback (Premium)**: below the matches of any digit search (changed 2026-11-30; first planned only when nothing matched), the last row reads "Search Are.na...". It calls `/v3/search?type=Channel&scope=my`, then `following`. Results can be selected like cached channels and are added to the cache and MRU, so they're instant next time. A text query is needed for this, so T9 digits get converted with a multi-tap TextBox.
- **Outbox screen**: queued, uploading (with %) and failed items; retry or delete. Uploads never block the UI.
- **Browse**: channels in three tabs (mine, network, all) → channel contents as a grid of 1 to 3 columns (`per=24`, paged on demand, cached) → item view as an Are.na square. Text shows without its markup; images load only the small version, GIFs animate.
- **Search (Premium)**: a "Search my blocks" entry in Browse (`/v3/search?scope=my&type=Block`, sort `score_desc` or `created_at_desc`, `per=24`), with results opening in the same item view. From an item: "Connect to…" opens the channel picker and uses `POST /v3/connections` to re-file existing blocks, by way of the outbox.

## Data and sync
- **Token setup**: a ~40-character token is painful to type on a keypad, so the app imports `arena-token.txt`, put on the phone over USB or Bluetooth, via JSR-75 and offers to delete the file. Typing it in is not wanted (decided 2026-11-30). The token lives in RMS, mixed with a device key; true encryption without a secure element is limited, and the docs will say so.
- **ChannelCache**: compact RMS records (id, slug, title, updated_at), a full refresh in the background if older than 24 h or on demand, and a streaming parse that keeps only the needed fields. Stretch goal: channels from the user's groups (`/v3/users/{id}/groups` → group contents).
- **Outbox**: item metadata in RMS. Photo bytes go to RMS too (decided in M3: no file prompts, no leftover files); M4 gallery uploads stream the original file. The state machine is `captured → presigned(url,key,expiry) → uploaded → created`. Each step is persisted so it survives exits, and a presign is reused within 1 h. One worker thread runs it with exponential backoff and flushes whenever network calls succeed.

## Milestones
- **M0 Toolchain + probes (PC/emulator)**
  - `build.ps1`; a hello MIDlet running in the `SonyEricsson_JP8_240x320_Emu` emulator.
  - A `Probe` MIDlet that dumps system properties (`audio.encodings`, `video.snapshot.encodings`, `supports.audio.capture`, `fileconn.roots`, `fileconn.dir.photos`, `microedition.platform`, heap) to a screen and a file, with a key-code logger and a TLS smoke test (handshake time to api.are.na, s3, and the image CDN host).
  - Desktop harness: TinyTLS + `0xC02F` against both hosts.
  - With a real token from the PC: check presign with `audio/amr` (whether Are.na accepts AMR, or whether 3GP/AAC from MMAPI is better) and the image-CDN TLS.
- **M1 Signing + on-device gate**
  - Generate our own CA and signing key with keytool (SHA1withRSA, which SE requires). Build the `/tpa/preset/default` cert + `default_upgrade.xml` modelled on Discofi's INSTALL.md.
  - **Before anything else**: connect with Far Manager x86 + SEFP2 and note the W910i's CID and certificate colour (shown on connect). That tells us read/write vs write-only. Back up whatever SEFP2 can read (GDFS/FS) first. Test the SE flash-mode USB driver on Windows 11, using test-signing or an older PC/VM if it fails.
  - Ask in the Discofi community (Telegram ModdingLikeIts2009 / Discord) whether anyone has confirmed the cert install on a **DB3150/A2** phone (W910/K850/C902/W890), and in which folder.
  - Install route: first test whether a locally copied signed JAD installs as trusted. If not, serve the JAD over plain HTTP (MIME `text/vnd.sun.j2me.app-descriptor`). gtrxac.fi (also at plain-HTTP `146.59.80.3`) runs "DP File Host" at `/fh`. It hosts files and produces signed JADs with their `exp.cer`, which is the fallback if our own cert doesn't work.
  - Run Probe on the W910i and record the results in `docs/device-notes.md`.
  - **Gate:** port 443 is reachable and the handshake time is measured.
- **M2 Core**: Entropy, HttpClient, JsonReader/Writer, ArenaApi (`me`, channel listing), token import, Settings, ChannelCache sync, UI framework + home screen.
- **M3 Capture MVP**: text + camera, channel picker (MRU, T9 search, `#` repeat, new channel), Outbox + Uploader (text block; presign → S3 PUT → block).
- **M4**: voice capture (hold-to-record) and the gallery picker with streaming upload.
- **M5**: browsing (channels → contents → item view, thumbnail loading, paging), the server-search fallback in the picker, "Search my blocks", and "Connect to…" for existing blocks.
- **M6 Hardening**: memory and heap tuning, error and offline UI, battery (close sockets when idle), install docs.

## Later (asked for 2026-11-30, not scheduled)
- A settings screen, with photo size moved there and a choice of start screen (home, camera or note).
- Dark mode: done 2026-11-30.

## Verification
- **Desktop**: `desktop/` harness run with JDK 8 (token from an env var). It covers TLS handshakes to api.are.na and s3 with the modified TinyTLS, HTTP chunked and Content-Length parsing, JSON streaming over a recorded channel-list response, and an end-to-end text block plus a small JPEG upload to a test channel.
- **Emulator**: `WTK2\bin\emulator.exe -Xdevice:SonyEricsson_JP8_240x320_Emu -Xdomain:maximum -Xdescriptor:dist\arena.jad`. Run the full flows. Without `-Xdomain:maximum` the emulator blocks port 443, even for our signed JAD.
- **Device checklist** (record numbers in device-notes):
  - Handshake time.
  - Cold start → photo queued in under ~10 s and ≤5 keypresses.
  - The `#` repeat path.
  - Picker search on ~200 channels feels instant.
  - Outbox survives a phone restart.
  - Uploads finish on EDGE.
  - No permission prompts after setting "Always allowed".

## Main risks
- The SEFP2 / SE flash-mode USB driver on Windows 11, which may need test-signing or an older PC/VM. This blocks M1. Mitigation: check it early, in parallel with M0.
- **A2 platform uncertainty**: Discofi's cert method is documented generically for "JP-6+", and most of its users have A1 phones. On the W910i (DB3150/A2) the right folder or XML may differ, and a RED CID may be write-only. Mitigation: confirm the CID first, ask the community, and copy a known-good cert setup (e.g. `exp.cer`) before trying our own CA.

## Reference resources
- super-se.de link list: https://super-se.de/dokuwiki/sony_ericsson:links
- SEFP2 (DB3150 support matrix): esato archive t-194880; A2 Far guide on sonyericsson-world.com (topic 6991)
- Archived SE developer docs: developer.sonyericsson.com Java page (2006 Wayback) and se-developers.net (2010 Wayback), for JP-8 key codes, camera/MMAPI notes and the JP-8 security model
- farid1991/patch-se (A1+A2 patch sources, DB3150 install tutorial), osmocom sepk/sedbgmux (service tools)
- Discofi INSTALL.md (cert + sjad flow), gtrxac.fi/fh (plain-HTTP host + signer)
- howsmyssl.com, a handy TLS check to run through our own TLS stack later
- Installing the signed JAD needs a plain-HTTP host the phone browser can reach over cellular.
- AMR is not accepted by Are.na (checked 2026-11-30), so voice uses PCM, about 8 KB per second once halved.
- X25519 handshake cost on the ARM9 CPU (Discofi suggests it is acceptable). Keep-alive and batching soften it.
- The JP-8 heap. Mitigated by streaming everything and keeping only small records.
- Upstream changes: Cloudflare/AWS dropping suites, or the v3 API evolving. The suite list and endpoints live in one place each.
