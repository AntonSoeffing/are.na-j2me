# Installing Are.na on the W910i

From a fresh checkout to a running app. The short version is in the `README.md`; this is the detailed one, with what to do when something fails. Measurements and the history of what was tried on the phone are in `device-notes.md`.

Steps 1 and 3 are needed once. After a phone flash, do 3 to 6 again: flashing wipes the certificate, the app and its data.

## What you need
**Phone**
- A Sony Ericsson W910i with a SIM (it does not start without one) that has mobile data.
- The date and time set correctly. With a wrong date, servers' certificates are refused.
- A USB cable.
- This was done on a CID 52, RED certificate phone. Other CIDs or certificate colours were not tried.

**PC (Windows)**
- JDK 8 (Temurin 8 works; newer JDKs cannot compile for the old class format). The scripts look for it at `C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot`.
- The Sony Ericsson Java ME SDK for CLDC 2.5.0.x (tested with 2.5.0.6), looked for at `C:\SonyEricsson\JavaME_SDK_CLDC`. Sony does not seem to offer it any more; the installer is a file called `semc_java_me_cldc_sdk_*`.
- If yours are elsewhere, set `JAVA8_HOME` (the JDK folder) and `WTK2_HOME` (the `WTK2` folder inside the SDK) in the PowerShell window before running any script:

      $env:JAVA8_HOME = 'C:\path\to\jdk8'
      $env:WTK2_HOME  = 'C:\path\to\JavaME_SDK_CLDC\WTK2'

- If PowerShell says "running scripts is disabled", allow them for that window only: `Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass`.
- For step 3: the Gordon's Gate flash driver and A2Uploader, old Sony Ericsson community tools without an official home. Download them with care and scan them.
- Only for the emulator tests: Node and ffmpeg. The emulator needs `C:\Program Files (x86)\VoiceAge\Common` on `PATH` (the SDK installer adds it; in a terminal opened earlier, add it by hand), or its log says `Couldn't load zayitlib.dll library`.

**Are.na**
- A personal access token with write access. Searching needs a Premium account.

## 1. Signing keys
The phone only lets a **signed** app open the connections it needs, and only trusts a signature that leads to a root certificate you have put on it. The keys are in `signing\`, which is not in git.

- If you have a `signing\` folder (from another PC or a backup), copy it into the project. Every PC must have the same one.
- Otherwise make new keys, with a name that is not on the phone yet:

      .\tools\make-signing.ps1 -Name 'My Arena Root'

Back `signing\` up outside the project. Whoever has it can sign apps that your phone will trust, so keep it private. If it is lost, make new keys and repeat step 3.

## 2. Build
    .\build.ps1

This makes `dist\Arena.jar` and `dist\Arena.jad`, signed. Raise `Version` in `build.ps1` for every update that goes onto the phone.

## 3. Root certificate on the phone
This writes to the phone's system files. A wrong file in the wrong place can leave a phone that does not start; back up first, and do it only on a phone you can afford to reflash. The method is Discofi's (https://github.com/gtrxAC/Discofi); its install notes cover other models.

1. Install the Gordon's Gate flash driver.
2. Put the phone in flash mode: switch it off, hold **C**, plug in the cable.
3. Open A2Uploader's "FileSystem tool". Back up `/tpa/preset` first.
4. Copy both files of `signing\phone` (`arena-ca2.cer` and `default_upgrade.xml`) to `/tpa/preset/default`.
5. Unplug and switch the phone on. It reads the XML file and removes it.
6. Check that the certificate's name is listed in the phone's security settings.

The certificates already on the phone are kept.

## 4. Copy and install the app
1. Connect the phone as a USB drive (mass storage).
2. Copy **both** `dist\Arena.jar` and `dist\Arena.jad` into the folder `other` on it.
3. Eject the drive ("safely remove") before unplugging.
4. On the phone, open `Arena.jad` in the file manager and install.

No web server is needed.

**Updating:** overwrite both files and open the `.jad` again; keep the data if asked. The phone asks this when the new version is signed with other keys.

## 5. Permissions
When the phone asks whether the app may use the network, read or write files, take pictures or record, choose **"yes, and never ask again"**. Otherwise it asks while you are capturing.

The question about reading files can also come while browsing: the app measures the free room before caching.

## 6. Token
1. Save the token, alone, in a text file named `arena-token.txt`.
2. Copy it into the phone's `other` folder (the top folder of the phone or card works too).
3. Start the app and press keys until it says 32 of 32. Their timing seeds the encryption.
4. Choose **Import**, then **Delete** to remove the file from the phone.

The app keeps the token mixed with a key particular to the phone. That is **not** real encryption: someone who can read the phone's file system could recover it. If the phone is lost, revoke the token on are.na. Menu, "Remove token" removes it from the app.

## Transcribing voice memos (optional)
A separate Cloudflare Worker turns voice memos into text blocks. See `../worker/README.md`.

## If something goes wrong
| What you see | What it means, and what to do |
|---|---|
| The app installs but cannot connect at all, or the install is refused | The root certificate is missing (step 3), or the app was signed with keys that do not belong to it |
| "No connection" | No data network, or the server cannot be reached. Menu, "About" shows the phone's own words for the last failure |
| "Connection stalled" | Nothing arrived for 30 s, common on EDGE. Try again; queued captures are retried by themselves |
| "Certificate is not valid today. Check the phone's date." | Set the date and time |
| "Certificate issuer is not trusted" | A server moved to another certificate issuer. Change the issuers listed in `tools/make-pins.sh`, run `sh tools/make-pins.sh`, rebuild and update (see `src/arena/tls/README.md`) |
| "Token not accepted. Import a new one." | The token was revoked or mistyped. Repeat step 6 |
| "No arena-token.txt found on the phone" | Check the name and the folder, and that the drive was ejected |
| "Network access was not allowed" | Allow it in the app's permissions on the phone |
| "Not enough room on the phone" | Delete files. Menu, "Cache limit" can be lowered or set to off |

When reporting a fault, note the exact words on the screen and what "About" shows.
