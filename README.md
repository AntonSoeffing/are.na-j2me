# Are.na for the Sony Ericsson W910i

An [Are.na](https://www.are.na) client for a 2008 feature phone, written in Java ME (CLDC 1.1 / MIDP 2.0). Its main job is **fast capture on the go**: write a note, take a photo, record a voice memo or pick pictures and videos from the gallery, and send each to one or several channels. It also browses your channels, searches Are.na and shows blocks.

> **Unofficial.** This is a hobby project. It is not made, endorsed or supported by Are.na. "Are.na" is their name; it is used here only to say what the app talks to.

![The app's screens: home, channels, a grid, a picture, a text block, a memo archive, a poster grid, a photo, a recording and the dark theme](docs/screenshots/overview.png)

*Screens from the emulator, with made-up channels. All of them are 240x320, as the phone draws them. More in [`docs/screenshots`](docs/screenshots).*

## What it does
- **Capture** (the home screen is a cross: Note, Gallery, Camera, Voice, Channels)
  - **Note**: type text; it is saved as you type.
  - **Camera**: 640x480 up to 1600x1200 (the default).
  - **Voice**: hold the centre key to record, up to 2 minutes. Are.na refuses AMR, so it records WAV (mu-law, or 16 bit if you choose).
  - **Gallery**: a grid of the pictures and videos on the phone; mark up to 20 and send them in one go. JPEGs can be turned before sending without re-encoding. Videos (3GP, MP4) are sent as they are, without a preview; whether one plays on are.na depends on the browser and on what the phone recorded it with.
  - Each can go to **several channels**. The picker lists recent ones first and finds the rest by T9 digit search. A new channel can be made from there.
- **Outbox**: everything is queued on the phone and sent in the background, with retries. It survives bad EDGE connections, a lost reply (nothing is sent twice) and restarts.
- **Browse and search**: your channels, the network you follow and all of Are.na; channels as a grid of 1 to 3 columns; a block as the Are.na square, with its info and every channel it is in. Connect a block to more channels, or remove it from some. Animated GIFs play. Emoji are drawn. There is a dark theme.
- **Cache**: pictures and channel pages are cached in memory and in the phone's record store, with a limit you set.
- **Low-end care**: it copes with running out of memory and storage, with no signal, and saves battery by stopping the viewfinder and animations when idle.
- **Voice memos to text** (optional, not part of the app): a small Cloudflare Worker, in [`worker/`](worker), turns your recordings into text blocks.

The code is at **version 0.11.1**; the [prebuilt release](https://github.com/AntonSoeffing/are.na-j2me/releases/latest) is 0.9.0, without videos. It has been used on one W910i; see [what has and has not been tried](docs/STATUS.md). Other Sony Ericsson Java Platform 8 phones may work too (K850, W890, C902 and so on), but nothing here was tried on them.

## How it works, in short
A 2008 phone cannot talk to today's web with what it has: its own HTTPS speaks TLS 1.0, and Are.na needs TLS 1.2. So the app carries **its own TLS 1.2 client** (X25519, AES-128-GCM; based on [TinyTLS](https://github.com/gtrxAC/Discofi)) and checks the servers' certificates against a short list of pinned issuers. The phone also only lets a **signed** app open network connections without asking at every step, and only trusts a signature that leads to a root certificate on the phone. That is why installing involves **making your own signing key and putting its root certificate onto the phone** (step 4 below). There is no way around this on this phone.

More: [`docs/PLAN.md`](docs/PLAN.md) (design and decisions), [`docs/device-notes.md`](docs/device-notes.md) (measurements from the phone), [`docs/STATUS.md`](docs/STATUS.md) (state, API findings, working notes), [`src/arena/tls/README.md`](src/arena/tls/README.md) (TLS).

## You need
**A phone**
- A **Sony Ericsson W910i** with a **SIM** (it does not start without one) that has mobile data.
- The date and time set correctly. With a wrong date, servers' certificates are refused.
- A USB cable.
- This was done on a CID 52, RED certificate phone. Other CIDs and certificate colours were not tried, and step 4 may differ on them.

**A Windows PC**
- **JDK 8** (Eclipse Temurin 8 works), for `javac`, `jar` and `keytool`. Newer JDKs cannot target the old class format.
- The **Sony Ericsson Java ME SDK for CLDC, 2.5.0.x** (tested with 2.5.0.6). It provides `preverify`, `JadTool`, the API jars and the emulator. Sony does not seem to offer it any more; look for the file `semc_java_me_cldc_sdk_*` (the installer puts it in `C:\SonyEricsson\JavaME_SDK_CLDC`). Treat anything you download from an unofficial site with care.
- For the phone step only: the **Gordon's Gate flash driver** and **A2Uploader**, two old Sony Ericsson community tools. They have no official home either; use the community's pages (for example the se-nse.net forum) and scan what you download.
- Only for the emulator tests and the Worker: **Node.js**; for the emulator tests also **ffmpeg**.

**An Are.na account**
- A **personal access token with write access**: create one in your Are.na account settings (the API is described at [dev.are.na](https://dev.are.na)). Searching Are.na needs a Premium account.

## Quick path: the prebuilt release
If you only want to use the app, take the files from the [latest release](https://github.com/AntonSoeffing/are.na-j2me/releases/latest) instead of building it. You then need **no JDK and no Sony Ericsson SDK**, but you still need the phone, the cable, the flash tools of step 4 (they run on Windows only; a Windows virtual machine or a borrowed PC will do) and an Are.na token.

1. Download the release's zip (or the files in it) and check them against `SHA256SUMS.txt`: `Get-FileHash Arena.jar` in PowerShell, or `sha256sum -c SHA256SUMS.txt`.
2. Do **step 4 below** with the release's `arena-ca2.cer` and `default_upgrade.xml`, which are the root certificate and its XML file. Both go to `/tpa/preset/default` on the phone.
3. Do **step 6** (copy `Arena.jar` and `Arena.jad`, install, permissions) and **step 7** (token).

> **What you are trusting.** The release is signed with a key that its maker, and only its maker, holds. Putting its root certificate on your phone means the phone will trust **any** Java app signed with that key as if it were a trusted one: it opens the network, files and camera without asking. The key is kept for this app only, but you have to take that on trust. If you would rather not, build the app yourself with your own key (the steps below); that costs more setup, and nobody else's key ends up on your phone.
>
> The certificate goes in for Java apps only (not for websites or system files), and an app still has to be installed by you. The XML marks it as removable, so it should be possible to delete it from the phone's certificate list, the one where step 4 checks its name; I have not tried that. A reflash removes it too.
>
> The release was built from the commit named in its `NOTICE.txt`, with `tools/make-release.ps1`.

## Install, building it yourself
The full version, with the troubleshooting table, is in [`docs/install.md`](docs/install.md). Read step 4 before you start: it writes to the phone's system files.

**1. Get the code**

    git clone https://github.com/AntonSoeffing/are.na-j2me.git
    cd are.na-j2me

Open PowerShell in that folder. If Windows refuses to run the scripts ("running scripts is disabled"), allow them for this window only:

    Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass

**2. Tell the scripts where your tools are** (only if they are not in the default places `C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot` and `C:\SonyEricsson\JavaME_SDK_CLDC\WTK2`):

    $env:JAVA8_HOME = 'C:\path\to\jdk8'
    $env:WTK2_HOME  = 'C:\path\to\JavaME_SDK_CLDC\WTK2'

**3. Make your signing keys** (once; every PC you build on needs the same ones)

    .\tools\make-signing.ps1 -Name 'My Arena Root'

This writes `signing\` (a keystore, its password, and `signing\phone\` with the certificate and an XML file for the phone). **Back `signing\` up and keep it private**: whoever has it can sign apps that your phone will then trust. It is not in git, and must never be. If you lose it, make new keys with a new name and redo step 4.

**4. Put the root certificate on the phone** (once; flashing the phone wipes it)

This is the risky step. A wrong file in the wrong place can leave a phone that does not start. Back up first, and only do it on a phone you can afford to reflash.

1. Install the Gordon's Gate flash driver.
2. Switch the phone off, hold **C**, and plug in the USB cable (flash mode).
3. Open A2Uploader and its "FileSystem tool". **Back up `/tpa/preset`** to your PC first.
4. Copy both files from `signing\phone\` (`arena-ca2.cer` and `default_upgrade.xml`) into `/tpa/preset/default` on the phone.
5. Unplug and switch the phone on. It reads the XML file and removes it.
6. Check that your certificate's name is listed in the phone's security settings. The certificates that were already on the phone stay.

(The method comes from [Discofi](https://github.com/gtrxAC/Discofi), a Discord client for the same family of phones. Its install notes describe it for other models.)

**5. Build the app**

    .\build.ps1

This makes `dist\Arena.jar` and `dist\Arena.jad`, signed with your key. For every later update that goes onto the phone, raise `Version` in `build.ps1` first.

**6. Copy it to the phone and install**
1. Connect the phone as a USB drive (mass storage).
2. Copy **both** `dist\Arena.jar` and `dist\Arena.jad` into the folder `other` on it.
3. Eject the drive ("safely remove") before you unplug.
4. On the phone, open `Arena.jad` in the file manager and install. No web server is needed.
5. When the phone asks whether the app may use the network, read or write files, take pictures or record, choose **"yes, and never ask again"**. Otherwise it asks while you capture.

To update, overwrite both files and open the `.jad` again; keep the data if the phone asks.

Optional, if you have somewhere to put files online: your builds can **update themselves over the air**. They then look once a day, say so, and install after you agree. It takes a host the phone can reach over plain HTTP and an `update.txt` naming it; see the head of `tools/publish.ps1`. The prebuilt release has no updater.

**7. Give the app your token**
1. Save the token, on its own, in a text file named `arena-token.txt`, and copy it into the phone's `other` folder.
2. Start the app and press keys until it says 32 of 32. Their timing seeds the encryption.
3. Choose **Import**, then **Delete** to remove the file from the phone.

The app keeps the token mixed with a key particular to the phone. That is **not real encryption**: someone who can read the phone's file system could recover it. If you lose the phone, revoke the token on are.na. Menu, "Remove token" removes it from the app.

## Using it
The home screen is a cross: **up** Note, **left** Gallery, **centre** Camera, **right** Voice, **down** Channels. In the picker, digits search, `#` repeats the last choice, `C` clears marks. In grids, `1` and `3` change the number of columns and `0` reloads. The menu has the photo size, voice quality, theme and cache limit.

## Build and test
Everything runs from PowerShell in the project folder.

| Command | What it does |
|---|---|
| `.\build.ps1` | The app: `javac`, `preverify`, `jar`, JAD, signing. `-NoSign` skips signing; `-Target probe` builds the device probe |
| `.\desktop\test.ps1 -Offline` | About 74,000 checks on the PC for the code that needs no MIDP: TLS and crypto, HTTP, JSON, the API, sync, GIF and WAV handling. No network, no account |
| `.\desktop\test.ps1` | The same, then a real TLS connection to Are.na and S3 |
| `.\desktop\test.ps1 -Account -Upload -Browse` | Also use your token on Are.na. `-Upload` creates four blocks in one private test channel of yours, `-Browse` reads it. **Set `$env:ARENA_TEST_CHANNEL` to the id of a private channel you made for this** |
| `.\tools\emulator-test.ps1` | Drives the whole app in the SE emulator by key codes, against a made-up server (needs Node and ffmpeg). Pictures of the screens go to `build\emulator-run` |
| `.\tools\showcase.ps1` | Makes the presentation screenshots (needs a token, only to fetch public pictures; see the head of the script) |
| `.\tools\publish.ps1` | Puts your own build online for the phone to update itself from (see the head of the script) |
| `.\tools\make-release.ps1` | For the maintainer: builds the files of a public release with the separate release keys in `signing-release\` (see the head of the script) |
| `sh tools/make-pins.sh` | Rebuilds the list of trusted certificate issuers (`src/arena/tls/Pins.java`) |

The emulator needs `C:\Program Files (x86)\VoiceAge\Common` on `PATH`, which the SDK installer adds. In a terminal opened before the installation, add it by hand (`$env:PATH = "C:\Program Files (x86)\VoiceAge\Common;$env:PATH"`); the sign is the log line `Couldn't load zayitlib.dll library`.

## What is where
| Folder | Contents |
|---|---|
| `src/arena/` | The app: `api` (Are.na API), `app` (screens), `capture` (camera, sound), `files`, `json`, `media` (GIF, JPEG, WAV, emoji), `midlet`, `net` (HTTP over our TLS), `store` (record store, outbox, cache), `sync` (loading and uploading), `tls`, `ui` |
| `res/emoji/` | Emoji pictures (Twemoji), made by `tools/make-emoji.js` |
| `desktop/` | The PC tests |
| `emutest/` | The emulator test and the showcase, with a fake Are.na server, camera and microphone |
| `probe/` | A small MIDlet that measures what the phone can do |
| `worker/` | The optional transcription Worker for Cloudflare |
| `tools/` | Signing keys, trusted issuers, emoji, screenshots, emulator runs |
| `docs/` | Install guide, plan, status, device notes, screenshots |

## Transcribing voice memos (optional)
`worker/` is a separate [Cloudflare Worker](https://developers.cloudflare.com/workers/) that runs every minute on **your own Cloudflare account**, uses Workers AI (Whisper) to turn new voice memos into **text blocks** in the channels they are in, and files the recordings in an archive channel. The recording is sent to Cloudflare for this. Read [`worker/README.md`](worker/README.md) first; before deploying, set `ARCHIVE` in `worker/wrangler.jsonc` to the id of a private channel of yours (the value in the repository is the author's) and give the Worker its own Are.na token as a secret.

## Security
- Your token is stored on the phone mixed with a device key, which is obscuring it rather than encrypting it (see step 7).
- Servers are checked against pinned issuers (Google Trust Services, Amazon), not the phone's trust list. If a host moves to another issuer the app says "Certificate issuer is not trusted" until the list is updated (`tools/make-pins.sh`). Revocation is not checked.
- TLS 1.2 with one cipher suite. The TLS code is a small, home-made stack for a platform that has nothing better; it has been tested against the real servers and against its own test suite, but it has **not been audited**.
- The signing key in `signing\` is as powerful as a root certificate on your phone. Keep it private.
- If you find a security problem, please report it privately through the repository's **Security** tab ("Report a vulnerability") rather than in a public issue.

## Contributing
This is a personal project, shared as it is. Bug reports are welcome, especially with the exact words the phone showed and what Menu, "About" says (it names the phone's own error). Pull requests are welcome too, but there is no promise to merge them, and anything that needs a real phone cannot be checked by the tests alone. [`docs/STATUS.md`](docs/STATUS.md) lists what is known and what is not built.

## Credits and licences
- The app: [MIT](LICENSE), copyright 2026 Anton Söffing.
- `src/arena/tls/` is based on **TinyTLS** from [Discofi](https://github.com/gtrxAC/Discofi) by gtrxAC (MIT; `src/arena/tls/LICENSE.TinyTLS`). The method for the root certificate comes from Discofi too.
- The emoji in `res/emoji/` are **Twemoji** 15.1.0 from [jdecked/twemoji](https://github.com/jdecked/twemoji), copyright Twitter, Inc. and other contributors, licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), here shrunk to 16x16 and put on sheets (`res/emoji/LICENSE.txt`).
- The screenshots in `docs/screenshots` show made-up channel names and texts. The pictures in them come from public channels of the author's Are.na account and belong to their respective makers.
