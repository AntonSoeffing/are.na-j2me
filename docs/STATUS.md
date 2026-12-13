# Status and handoff (2026-12-02)

Read with `PLAN.md` (design), `device-notes.md` (measurements from the phone) and `install.md` (setting up a phone and a PC).

## Where things stand
M0 to M6 are done and in `master`, as app **0.9.0**: tested on the PC and in the emulator, and **the user reported on 2026-12-02 that 0.9.0 works on the phone** (built with the developer keys in `signing\`). The transcription Worker (further down) is also done, merged and in use. The repository is public; see "Public release".

What M6 does is under "M6" below. The user did not report details of the 0.9.0 trial; ask when convenient and record in `device-notes.md`:
- Does the camera start as quickly as before after switching itself off (two minutes idle)? Do GIFs stop after two minutes without a key and stand still during a call?
- Offline: "No connection" while browsing; a queued capture goes out soon after the signal is back.
- A 2 minute recording after much browsing; a photo at 1600x1200 likewise; going deep (channel, block, one of its channels, and so on) and back.
- About, "Memory" after a long session.

Not done: heap use has not been measured on the phone, so no limit was changed (memory cache 2 MB, GIF frames 2 MB, GIF file 1.5 MB). Also asked for by the user, not scheduled: a settings screen with a choice of start screen (photo size, voice quality, theme and cache limit are in the menu until then).

The user flashed the phone on 2026-12-01 (debranding, done outside this project's work), which wiped it. 0.8.0 was copied back afterwards and works. Another flash would again need the root certificate (`signing\phone\arena-ca2.cer` with `default_upgrade.xml`, see `device-notes.md`), the app and the token file. The firmware at the top of `device-notes.md` is the one from before.

**Reported after 0.7.0, not reproduced:** recording a memo with the storage full, it was not saved and a NullPointerException appeared on the home screen. The emulator handles full storage cleanly, so it is something the phone does. 0.8.0 turns whatever the record stores throw into ordinary errors, no longer lets one failed store at start-up drop the rest, catches errors in screens and shows where they happened ("Error in ..."), and keeps room free. Ask the user for the exact words if it shows again. The record store does overstate its room, by about 2.4 MB (`device-notes.md`), so the 0.7.0 cache, which went by that figure alone, could well have filled the storage. That does not show where the exception came from.

Not reported in detail from the phone (the user said only that 0.8.0 works); ask when convenient and record in `device-notes.md`:
- The permission question for reading files may come while browsing (free room is measured); "never ask again".
- Record a memo with little room left. Captures after the cache has been cleared.
- Tabs ("Network", "Connections 12"): nothing cut short. Outbox: the newest goes first.
- GIF speed, cache without a connection, many connections at once.
- From M4: a 2 minute recording (about 2 MB in 16 bit, kept in RMS), how long the gallery takes to list many pictures, pictures on the memory card. A memory card would give the cache more room; it only uses the phone's memory.

## Transcription Worker (live)
Asked for by the user after M5. A Cloudflare Worker, `arena-transcribe`, in `worker/` (**read its `README.md` before changing it**), runs every minute on the user's Cloudflare account. It is not part of the app. **The user reported on 2026-12-01 that it works.**
- A new voice memo gets a **text block** in the channels it is in, and a minute later the recording moves to the private channel **`memo archive`** (id 6082343) and lives only there. The user chose this so that the words show in the grid.
- Merging does not deploy it: `npx wrangler deploy` from `worker/`.
- **It also takes up test uploads:** any WAV block with the app's `arena_j2me` mark, in any channel. The tone that `desktop\test.ps1 -Upload` sends should come out as "no speech" and stay where it is (the model gave no text for a tone). A test recording with speech would end up in the user's `memo archive`.
- Processor time on the free plan (limit 10 ms a run): 6 to 7 ms for most runs, 13 ms once, which was let through. If memos start being left untranscribed, look here first (`npx wrangler tail`).
- Not asked for: converting recordings from before 2026-12-01 15:58 UTC (`SINCE`); a list of names (`WORDS`), as the user checks transcripts by hand.
- The trials left blocks in the test channel; it was empty later on 2026-12-01. Two earlier recordings of the user's have the text as their description, from the first version.

## Full storage (app 0.11.1, published 2026-12-13)
The same `store` package as takt, with the same findings. In the emulator a failed `setRecord` on a full store leaves the record listed but unreadable, which would keep every later read and write of that store failing even with room free (the "stuck even after freeing room" report). `Records.write` now adds the new record and deletes the old after, finds its value by enumeration (not as id 1), and rebuilds a store that fails for a reason other than being full. The channel list failure now says what it was: "No room to store the channel list", or "Could not store the channel list: <cause>", no longer "Network: No room..." (also for `keepFound` and `create`). `Outbox.remove` does not empty the photo store after a `load()` that did not finish. `Outbox.save` still overwrites drafts with `setRecord`: a failure there costs one draft, not the rest. Tests: `UploadTest` (unreadable outbox), and in `EmuTestMIDlet` `numberedRecord` and the refresh checks in `fullStorage`. **Not verified on the phone.**

## Over-the-air updates (app 0.11.0, 2026-12-08)
Asked for by the user, after the same in their other app worked on the phone. Tested on the PC and in the emulator, **not yet on the phone**.
- A build can look once a day for a newer version of itself. It then shows a red "update" on the home screen, puts "Update to x" at the top of the menu, and asks once over the home screen: "Install now" or "Later", silent for 3 days after that. Any other key closes the question and does what it does on the home screen, so capture is not held up.
- Installing hands the JAD's address to the phone (`platformRequest`) and closes the app; the phone downloads, checks the signature and asks.
- Only in builds signed with `signing\` when `update.txt` (not in git) names the place; releases never have it, and `make-release.ps1` checks. Publish with `.\tools\publish.ps1 -Note "..."` after raising the version.
- **Plain HTTP**, check and install: the phone's own installer cannot do today's HTTPS. The signature protects the app; the check sends no token and nothing of the user's.
- The first build with it has to reach the phone by cable or by opening the install address in the phone's browser.
- Code: `sync/Updates`, `net/PlainDialer`, `app/UpdateScreen`; state in the record store `update`.

## Videos from the gallery (app 0.10.0, 2026-12-07)
Tested on the PC and in the emulator, **not yet on the phone**. Asked for by the user.
- The gallery also lists `.3gp` and `.mp4`, and looks in `fileconn.dir.videos` and `videos/` on the card. A video is a play sign with its size: no preview, no turning, no playing.
- Are.na refuses `video/3gpp`, so both are sent as `video/mp4` under their own names. Checked from the PC with two generated 3 s clips (H.263 with AMR, MPEG-4 with AAC, both in 3GP): accepted, stored as `.mp4` attachments served as `video/quicktime`, no preview picture. They are in the test channel.
- Not known: what codecs the W910i's camera writes, and whether Are.na's page plays them (browsers generally play neither H.263 nor AMR). Nothing on the phone can convert them.
- A large video holds up the outbox while it uploads (one thread), and starts over if the connection drops.

## Public release
The repository is public (2026-12-02). Releases are signed with **separate keys**, `signing-release\` ("Arena J2ME Release 1", not in git), never with `signing\`, because whoever puts the release root on a phone trusts everything signed with it. `.\tools\make-release.ps1` builds from a clean commit into `dist-release\` (jar, jad, root certificate and XML, `NOTICE.txt`, `SHA256SUMS.txt`, a zip).
- [ ] Back up `signing-release\` outside the computer. If it is lost, no release can be signed again that phones with its root will accept.
- The code of 0.9.0 works on the user's phone, but the release build itself, signed with the release key, has not been installed there: that needs its root flashed too (a second certificate next to "Root 2"). Only the signature differs from the tested build.

## Two computers
The user works on this project from two PCs.
- Pull at the start of a session. Before changing PCs, commit and push (when the user agrees).
- Both PCs need the same `signing\` folder, or an update from one may not install over a build from the other. The current one has the keys of 2026-11-30 ("Arena J2ME Root 2"); the phone has that root and runs builds signed with it.
- [ ] Copy it to the other PC, replacing the older `signing\` there. Until then, do not put a build from that PC on the phone.
- Each PC has its own `arena-token.txt`.
- The Worker: Wrangler is logged in on one PC only (`npx wrangler login` on another before deploying). Its Are.na token, a second one, is stored at Cloudflare as the secret `ARENA_TOKEN`; the local copy, `cloudflare-transcript-token.txt` on that PC (despite the name an Are.na token), is needed only to set the secret again or to run the Worker on the PC.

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

- **M5 (browsing), app 0.5.0 to 0.8.0.** First as built; the later entries change parts of it:
  - `app/ChannelsScreen`: T9 digit search, "Search blocks..." above the channels, centre opens a channel.
  - `app/ContentsScreen`: a grid for a channel (top of the channel first) or search results (`#` changes between best match and newest). 24 a page, the next one asked for as the end comes near. Channels inside open the same way. `*` tries failed pictures again.
  - `app/EntryScreen`: one block; left and right on its square go to the neighbouring blocks, "Connect", `#` as last time.
  - "Connect to..." goes through the outbox (`Item.CONNECT`), one request per channel. Nothing is preselected in its picker.
  - A channel chosen from a server search is stored in the channel list, marked `found`, and survives refreshes while it is among the 8 recent ones.
  - `sync/Loader` (one thread, a connection per host, closed after 60 s unused) runs twice, for pages and for pictures. It and the rest of `sync` need no MIDP and are tested on the PC.

- **0.6.0** (feedback on 0.5.0):
  - **Cache:** `sync/Cache` is 2 MB in memory over `store/DiskCache` in RMS (stores `cache`, `cachelist`). It holds picture files and channel pages. A channel seen before shows at once; its first page is then checked, and further cached pages are used only if it is unchanged (`sync/Feed`). `0` in a grid reloads. Cleared with the token, from the menu, and when a capture finds no room.
  - **Block view:** a square holds the picture or words (words scroll inside it), the rest is below.
  - **Zoom:** `1` and `3` in a grid, 1 to 3 columns, remembered (third byte of `settings`).
  - **GIFs:** `media/Gif` decodes frames (matches ffmpeg pixel for pixel on 11 real files and 6 resized ones), `sync/AnimationTask` fetches progressively. Limits: 1500000 pixels, 1.5 MB fetched.
  - **Emoji:** Twemoji at 16 px in `res/emoji` (1652 pictures, 185 KB, CC-BY 4.0), made by `tools/make-emoji.js`. `media/EmojiSet` finds them; **all text a person wrote must be measured and drawn through `ui/Text`**. Of joined emoji and skin tones only the first plain picture shows. The phone's text editor still cannot show or type them.
  - **Connections:** the picker for a block marks the channels it is in (`sync/Connections`, `filter=OWN`). Unmarking removes, after a question. The outbox item (version 5) adds first, then removes. Nothing changes before "Apply"; `C` reverts.
  - **Tabs:** `app/ChannelTabsScreen` is the base of the picker and the channel list. Network lists followed channels without words (`scope=following`, newest change first). The old "Search Are.na..." row and screen are gone.

- **0.7.0** (feedback on 0.6.0):
  - **Sizes from the server:** `api/PictureAddress` asks `images.are.na` for the size shown (grid cell, or the square). A refused address falls back to the one Are.na offered.
  - **GIFs:** still in grids (first frame as JPEG); animated only in the block view, at 160 px and 64 colours. `app/Animator` keeps up to 2 MB of frames, so a short one is decoded once. Only the square is redrawn per frame.
  - **Block view:** below the square, tabs "Info" and "Connections" (all channels the block is in; centre opens one). Down moves to the tabs, then through the channels.
  - **Channel:** tabs "Blocks" and "Info" (up from the first row). `app/InfoPage`, `sync/ChannelDetails` (cached): title, owner, description, length, followers, started, modified, and "Appears in".
  - **Centred layouts**; `C` on "Network" or "All" clears the search words.
  - **Dark mode:** menu "Theme", Are.na's colours, kept as the fourth byte of `settings`. `ui/Theme` colours are no longer constants. Emoji pictures have transparency.

- **0.8.0:**
  - **Cache limit:** menu "Cache limit": off, 512 KB, 1 MB (to begin with), 2 MB, 4 MB; fifth byte of `settings`. Whatever the limit, 2 MB of the phone's memory stay free (`store/DiskCache.RESERVE`, measured with JSR-75 `availableSize`), and at most half of what the record store offers is used. A cache that has to go deletes its record stores, as deleted records may keep their room. The photo store is deleted when the outbox empties.
  - **Full storage:** `RmsBlobStore`, `Records` and `SeedStore` turn run-time exceptions into their usual ones; reading never creates a store. A recording that does not fit in 16 bit is tried again at half the size.
  - **Screens cannot crash the app:** `ui/Ui` catches what they throw and shows it. The emulator test fails if that happens anywhere.
  - **Send order:** the latest queued first (`Item.queued`, outbox version 6); items queued together keep their order.
  - Tabs never cut a label short; About shows the free room.

- **M6 (hardening), app 0.9.0** (merged; works on the phone):
  - **Memory:** `Flow.makeRoom()` drops the pictures held in memory and those of the screens under the top one (`Screen.shed()`). It runs when the camera starts, before a recording, and when `OutOfMemoryError` stops a fetch, a decode or a send, which are then tried again. Screens three or more down give up their pictures in any case. The outbox gives an item up only after running out of memory three times.
  - **Offline:** a connection that cannot be made reads "No connection" (`net/NoConnectionException`); the phone's own words are in About. A pause for network trouble ends early when browsing gets a reply, at the soonest 5 s after the failure (planned from the start, missing until now).
  - **Threads:** a loader or uploader thread ended by something unforeseen is replaced at the next call; before, browsing or sending stayed dead until a restart.
  - **Battery:** sockets already closed after 60 s unused. New: the viewfinder and animations stop after 2 minutes without a key (`Flow.idleLimit`), and animations also while covered.
  - **Install docs:** `install.md`.

- **Transcription** (2026-12-01, outside the milestones): `worker/`. First it wrote the words into the memo's description; the user then chose text blocks and an archive channel.

## Things to know
**Not built**
- Playing recordings or other attachments found while browsing, and opening a link in the phone's browser.
- A larger view of a picture than the item view's.
- A cache on the memory card; the user's phone showed none in the card slot on 2026-11-30.
- Not testable on this phone, accepted: creating a channel without a connection (the phone does not start without a SIM).
- Camera zoom on the volume keys.
- Offline channel creation: unlike captures, a new channel is not queued.
- The gallery opens every picture file for its date before showing the list; with hundreds of pictures this may be slow on the phone.
- A recording in progress is lost if the app is closed.
- Exit stops sending; queued items go out at the next start.

**Differences from the plan**
- The outbox sends the newest first (the user's choice, 2026-11-30), not the oldest.
- Photos are kept in RMS only, not in JSR-75 files: no file prompts and no leftover files. A sent photo is deleted. At 1600x1200 one is roughly 500 KB, and the phone memory had about 8 MB free.

**API (measured from the PC)**
- 92 channels fit one `per=100` page: 122 KB plain, 11 KB with `Accept-Encoding: gzip`, sent chunked. Stored on the phone they take 6 KB.
- On `/v3/users/{id}/contents` the `sort` parameter works backwards (`updated_at_desc` returned oldest first). The app leaves it out and sorts on the phone. On `/v3/channels/{id}/contents`, `created_at_desc` does give newest first.
- Block `metadata` is returned in channel listings at once, also while an image is still a `PendingBlock`.
- An image block without a title gets the uploaded file's name as title; the app names files `W910i-<date>-<time>.jpg`.
- Premium limits: 300 reads and 60 writes per 60 s (`x-ratelimit-*` headers).
- The token file is in the project root and ignored by git. Never print it. With curl, pass the header through `-K -`.
- Pictures (measured 2026-11-30): the original keeps its type (`image.src`, `content_type`). `image.small` (at most 400 x 400) of a JPEG, PNG or WebP is **JPEG bytes** from `images.are.na`, though a PNG or WebP one is still labelled with its own type; of an SVG it is PNG; WebP only comes if the request's `Accept` asks for it, so the app sends none. Resized photos arrive already upright.
- Of a **GIF**, `small` is the original file, up to several MB, on `d2w9rnfcy7mm78.cloudfront.net` (certificate from a pinned Amazon issuer). Since 0.7.0 the app asks for resized ones instead (next line); if that is refused, `media/WebPicture` reads the original's first frame and drops the connection. curl's own User-Agent got a WAF challenge there (status 202, empty); ours did not.
- `images.are.na/<base64>` takes `{"bucket":"arena_images","key":...,"edits":{...}}` with any `resize`; not part of the documented API (measured 2026-11-30). A 71 px thumbnail is 0.6-1.5 KB. For a GIF's key (the path of its `cloudfront.net` address), a resize alone gives a resized **animated** GIF (640 px, 1.7 MB becomes 160 px, 83 KB; 2-11 s the first time), `"toFormat":"jpeg"` its first frame (with only a `jpeg` edit it gives all frames in one tall strip). Without `"rotate":null` a photo comes unrotated with its EXIF.
- `/v3/channels/{id}` has counts, owner and dates; the number of followers is `meta.total_count` of `/followers`.
- `/v3/channels/{id}/contents`: `sort=position_desc` is the order of the website, newest on top. 24 entries: 78 KB plain, 5.5 KB gzip.
- `GET /v3/blocks/{id}/connections` gives channels **without** connection ids. An id comes with `connection` in a channel's contents; `DELETE /v3/connections/{id}` removes it (204). A block taken out of its last channel can be connected again.
- `POST /v3/connections` for a block already in the channel: 422, "... must be unique within the scope of a channel". `ArenaApi.connect` counts that as done.
- `/v3/search`: results have `can.add_to` for channels.
- Uploads: `audio/amr`, `audio/3gpp`, `video/3gpp`, `audio/aac` and `application/octet-stream` are refused at presign ("Unsupported content type"). `audio/wav`, `audio/mpeg`, `audio/mp4` and `video/mp4` are accepted. A WAV file, PCM or mu-law, becomes an `Attachment` block served as `audio/x-wav`. The user checked on 2026-11-30 that a test tone sent this way can be heard on are.na.
- Test uploads go only to the private channel `are.na-j2me-test` (id 6075269). Write access is confirmed. On 2026-12-01 it was **empty** (it had held test blocks and tones), so `desktop\test.ps1 -Browse` times out at its first step until the channel has blocks again; `-Upload` makes some.

**Performance**
- New connection about 4-5 s on EDGE, request on an open one 0.4-2.4 s.
- EDGE connections sometimes fail or stall.

**Commands**
- Build: `.\build.ps1` (app), `-Target probe`. Bump the version in `build.ps1` for each update that goes on the phone.
- PC tests: `.\desktop\test.ps1` (`-Offline` skips the live servers, `-Account` also reads the real channel list, `-Upload` creates four blocks in the test channel, `-Browse` browses that channel and searches, changing nothing). It lists the MIDP-free sources it compiles.
- Emulator tests: `.\tools\emulator-test.ps1`. Drives the app by key codes with real RMS and file access, a made-up server, editor, camera and microphone, then the emulator's camera and recorder and one real TLS connection with an invalid token. Screen pictures land in `build\emulator-run`. The user need not touch it.
- By hand: `emulator.exe -Xdevice:SonyEricsson_JP8_240x320_Emu -Xdomain:maximum -classpath <full path>\dist\Arena.jar arena.midlet.ArenaMidlet` (in `C:\SonyEricsson\JavaME_SDK_CLDC\WTK2\bin`). Stop the `emulator` and `zayit` processes afterwards.
- Deploy: USB mass storage, overwrite **both** `.jar` and `.jad` in `other` on the drive labelled `PHONE`, then eject it; the user opens the `.jad` on the phone. The Explorer "Eject" verb may leave it mounted, and so did `DeviceIoControl` with `IOCTL_STORAGE_EJECT_MEDIA` on one try. What worked then: `CM_Request_Device_Eject` (cfgmgr32) on the `USB\VID_0FCE...` mass storage device; check that the drive is no longer readable.
- On the user's main PC, `build\deploy.ps1` (not in git) copies both apps to the phone, checks them and removes the drive.
- Installing a root certificate needs flash mode (`device-notes.md`).- Trusted issuers: `sh tools/make-pins.sh`.
- Worker tests, no network: `node --test worker/test/transcribe.test.mjs`.
- New signing keys, only if every copy of `signing\` is lost: `.\tools\make-signing.ps1 -Name '<a name not yet on the phone>'`.
- After installing the SE SDK, open a new terminal: the emulator needs `C:\Program Files (x86)\VoiceAge\Common`, which the installer adds to PATH. Without it the log says `Couldn't load zayitlib.dll library`. In an old terminal: `$env:PATH = "C:\Program Files (x86)\VoiceAge\Common;$env:PATH"`.

**Working agreements**
- Commit, merge or push only when asked. Remote: `AntonSoeffing/are.na-j2me` on GitHub (public once published; see `README.md`). Nothing private goes into the repo: tokens, `signing\`, PC names, personal paths.
- Back up `signing\` outside git (the keys of 2026-11-30: not yet confirmed done).
