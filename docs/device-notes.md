# W910i device notes

## Phone (Omnius Identify, 2026-11-30)
DB3150 (A2), OTP CID 52, certificate colour RED, retail, firmware R1FA036 (Vodafone PT customisation, CDA 1201-6277 R19A).

## Root certificate install (2026-11-30, done)
1. Flash driver: Gordon's Gate. Flash mode: phone off, hold **C**, plug in the cable.
2. A2Uploader "FileSystem tool" can read and write `/tpa/preset` on this phone.
3. Backup of `/tpa/preset` and `/wizard`: `Documents\w910i-backup-2026-11-30`.
4. Copied `signing/phone/arena-ca.cer` and `default_upgrade.xml` to `/tpa/preset/default`, then rebooted.
5. Result: certificate listed in the phone's security settings and in `/tpa/preset/system/security/swim/java/cdf_trusted` (ThirdParty). The phone consumed the XML. Existing certificates were kept.

## Gate: port 443 from a signed MIDlet (2026-11-30, passed)
- `ArenaProbe.jad` + `.jar` copied over USB (mass storage) to phone memory `other`, installed by opening the JAD in the file manager. No HTTP hosting was needed.
- `api.are.na:443`: open.
- `s3.amazonaws.com:443`: open.
- Not tested on the phone: whether an unsigned install is blocked.

## Probe results (2026-11-30, EDGE, from photos of the screen)
| Item | Value |
|---|---|
| Platform | SonyEricssonW910i/R1FA036, CLDC-1.1, MIDP-2.1 |
| Socket permission (signed, default) | ask |
| api.are.na open / first reply | 6136 / 6594 ms (first connection; may include the permission prompt and data attach) |
| s3.amazonaws.com open / first reply | 552 / 21437 ms (the late reply is the server waiting on a non-TLS request) |
| supports.audio.capture / video.capture | true / true |
| audio.encodings | amr, amr-nb, pcm (no AAC listed) |
| video.encodings | h263 176x144, h264 320x240 |
| video.snapshot.encodings (those seen) | jpeg 640x480, 1280x960, 1600x1200 |
| FileConnection | 1.0 |
| fileconn.dir.photos | file:///c:/camera/ |
| fileconn.dir.videos | file:///c:/videos/ |
| fileconn.dir.recordings | file:///c:/music/ |
| fileconn.dir.memorycard | file:///e:/ |
| heap total / free | 1048576 / 897408 bytes (current heap, maximum not measured) |

## Key codes (2026-11-30, full-screen Canvas, from a photo)
| Key | Code | getKeyName |
|---|---|---|
| Up / Down / Left / Right | -1 / -2 / -3 / -4 | Up / Down / Left / Right |
| Center | -5 | Fire |
| Left soft / right soft | -6 / -7 | Left action / Right action |
| C | -8 | C |
| Volume (side) up / down | -36 / -37 | SideUp / SideDown |
| Camera (side) | -24 | not recorded |
| Slide closed | -44 | UNMAPPED |
| Slide opened | -43 | UNMAPPED |
| End (red) | not delivered | closes the app |

There is no separate Back key. Activity menu key not recorded.

## TLS timings (2026-11-30, probe 0.2.0, EDGE, one run)
| Host | key (X25519 before connect) | tcp | tls | total new session | request on open session |
|---|---|---|---|---|---|
| api.are.na | 605 | 213 | 2701 | 3519 ms | 778, then 649 ms |
| s3.amazonaws.com | 559 | 1603 | 2048 | 4210 ms | 422 ms |
| images.are.na | 550 | 468 | 2540 | 3558 ms | 576 ms |

- Entropy start-up 25 ms; first data connection (warm-up) 1784 ms.
- AES-128-GCM encryption: 64 KB in 1023 ms, about 62 KB/s.
- Heap: about 10432 KB could be allocated in 64 KB blocks; total heap then 13938 KB.

## App core (Are.na 0.1.0, 2026-11-30, EDGE, reported by the user)
- Works on the phone and looks very much like the emulator.
- Fetching the channel list takes roughly 11 s (not broken down by step).
- After exit and reopening, the list is there at once.
- Refresh and Stop work.

## Emulator recorder (Are.na 0.4.0, 2026-11-30)
- `capture://audio?encoding=pcm&rate=8000&bits=16&channels=1` gives a WAV file at 8000 Hz in the SE emulator. The phone refuses that request (next section).

## Are.na 0.4.0 (2026-11-30, reported by the user)
- Voice and gallery work as intended. The review screen of a recording says 8000 Hz.

## Recording requests (probe 0.5.0, 2026-11-30, from photos)
- `audio.encodings`: `encoding=amr encoding=amr-nb encoding=pcm`, with no rates listed.
- `capture://audio?encoding=pcm&rate=<r>&bits=16&channels=1` fails with "Failed to create player" for 8000, 11025, 16000, 22050, 32000, 44100 and 48000.
- `capture://audio?encoding=pcm` gives 8000 Hz, 1 channel, 16 bit (3520 ms, 56364 bytes for a 4 s take).
- Probe 0.5.1 (reported by the user): only one request asked to speak, all others failed again. Tried: `encoding=pcm` (first in the list), the same with `&rate=` 8000, 16000, 22050 and 44100 or with `&bits=16`, and `rate=16000` alone. So no way was found to choose the rate or size from Java.

## Are.na 0.4.2 (2026-11-30, reported by the user)
- Everything works, including upright gallery pictures and turning them.

## Inner camera (probe `camprobe` 1.0.0, 2026-12-03, reported by the user)
- None of these showed the inner camera: `capture://video` (also with `?camera=front`, `?camera=secondary`, `?camera=2`, `?devcam=1`, `?width=176&height=144`), `capture://devcam0`, `devcam1`, `devcam2`, `capture://image`.
- List (C), from photos of 2026-12-04: `capture://video` OK, source 240x320. Its controls, all `com.sonyericsson.mmapi.control.*Imp`: Camera, Exposure, Flash, Focus, Snapshot, CameraVideo, ImageFormat; and one unnamed `SystemClass1475`. The standard interfaces for these offer no choice of camera.
- Not recorded: what the other addresses answered (the list photographed held only the first).
- Outside Java, a forum post reports the stock firmware recording with the inner camera through a video message (not tried here): <http://www.esato.com/board/viewtopic.php?topic=181234>.

## What the timings mean for the app
- Keep the session open for a whole outbox flush: a new one costs 3.5-4.2 s, a request on an open one 0.4-0.8 s.
- Generate the next X25519 key pair while idle (saves about 0.55 s per connection).
- Consider connecting while the user is still capturing, so sending starts at once.

## Server check and seed (probe 0.3.0, 2026-11-30, EDGE, two runs)
| Host | key / tcp / tls (of which check), run 1 | run 2 | GETs run 1 | GETs run 2 |
|---|---|---|---|---|
| api.are.na | 598 / 784 / 4092 (821) | 605 / 591 / 2911 (812) | 868, 1815 | 826, 2367 |
| s3.amazonaws.com | 544 / 765 / 10028 (843) | 621 / 711 / 3528 (811) | 2606 | 571 |
| images.are.na | failed: "Couldn't read from socket" | 629 / 593 / 3435 (831) | - | 637 |

- Server check: 0.81-0.84 s per new connection. Refusal test (no trusted issuers) passed in both runs.
- Key presses counted to 32/32, and the app still showed 32/32 ready after a restart, so the saved seed persists on the phone.
- Warm-up: 2212 ms, then 15327 ms.
- New connections can fail or stall on EDGE, so uploads need retries. The second request on the api.are.na session was slow in both runs (cause unknown).

## Closing a blocked socket (probe 0.4.0, 2026-11-30, EDGE, from photos)
- Closing the socket and its streams from another thread released a blocked read after 40 ms: it threw `java.io.InterruptedIOException: Stream closed`. The stall guard and Stop can rely on this.

| Host | key / tcp / tls (of which check) | GETs |
|---|---|---|
| api.are.na | 589 / 6549 / 3404 (810) | 677, 472 |
| s3.amazonaws.com | 551 / 544 / 2522 (825) | 226 |
| images.are.na | 748 / 351 / 2308 (832) | 516 |

- Warm-up 14642 ms. Refusal test passed.

## Capture (Are.na 0.2.0, 2026-11-30, EDGE, reported by the user and from photos)
- Camera works. Shooting takes about 5 s and uploading about 10 s; 15-20 s in total.
- Every permission prompt seen offers "yes and never ask again".
- End while typing a note: the text is offered again at the next start.
- A queued item is sent after exit and reopening.
- A suite with several MIDlets: the phone shows a list to choose from at every start.
- While data is in use the phone draws a globe icon over the top right of a full-screen canvas, about 25 x 21 px.
- The medium font is wider than the emulator's: "Channels" is about 78 px.
- Not tried: photo sizes above 640x480.

## New signing keys and Are.na 0.3.0 (2026-11-30, reported by the user)
- Second root "Arena J2ME Root 2" installed the same way as the first.
- Installing 0.3.0 signed with it over the app signed with the old key: the phone said the new version is from another source and asked whether to keep the data. "Yes" kept it.
- The title bar and home tiles look right. A note and a photo send. A new channel is created and receives the capture.
- While a picture is taken, the viewfinder covers the content area: of the text there only "Ta" showed.

## Are.na 0.3.1 (2026-11-30, reported by the user)
- Photos at 1600x1200, "Taking picture..." as a soft key label, C unmarking all channels and volume paging in lists work.

## Free room (Are.na 0.8.0, 2026-12-01, after that day's flash, from About)
| Reported | Value |
|---|---|
| Free in the phone's memory (JSR-75 `availableSize`) | 27420 KB |
| Free for records (`RecordStore.getSizeAvailable`) | 29816 KB |

- The record store offers 2396 KB more than the memory has free. With 2.6 MB really free, as on 2026-11-30, a margin like that would nearly double it, so go by `availableSize`. The two have only been compared with the phone nearly empty.
- After the flash the USB drive was 28.7 MB in all (31.6 MB before).
