# Transcribing voice memos

A Cloudflare Worker, `arena-transcribe`, that turns the app's voice memos into text blocks on Are.na and files the recordings in an archive channel. The phone does nothing for it.

## What it does
Every minute (`src/transcribe.mjs`) it takes one step for one memo: a WAV block the app made (`metadata.arena_j2me`), recorded after `SINCE` and not finished with, the longest waiting first. It finds them through Are.na's search and reads each block again, as the search may lag.

**First run, the words:**
1. Passes the recording on to Workers AI (`@cf/openai/whisper-large-v3-turbo`) as it arrives, with a hint: "Are.na", `WORDS`, and the names of the channels the memo is in.
2. Creates a **text block** in those channels (not the archive; the archive if the memo is nowhere else), with the memo's title and description, "Voice memo" as its source (a link to the recording, for checking), and the memo's `arena_j2me` mark.
3. Notes the text block on the memo (`arena_j2me_text`).

**Second run, the move:**
1. Connects the memo to the archive (`ARCHIVE`, the private channel "memo archive").
2. Takes it out of every other channel that has the text block, where the connection is the user's. At most 4 channels a run.
3. Sets `arena_j2me_transcribed` to `yes`.

The memo stays where it is if nothing was said (`no speech`; no text block) or the text block was deleted before the move (`left in place`).

The app's mark on the text block matters: a phone that lost the reply to its upload looks for the mark among the channel's newest blocks, and would send the memo again if it were gone.

Each step is tried 3 times (`arena_j2me_tries`). The try is counted first, so that a run Cloudflare cuts off is not repeated for ever. A used-up daily allowance is not counted. A retry looks for a text block already made before making one.

To have a memo done again: delete its text block, connect it where it should be, and remove `arena_j2me_transcribed`, `arena_j2me_text` and `arena_j2me_tries` from its metadata through the API.

## Who sees what
- The recording and the hint go to Cloudflare. Its terms (read 2026-12-01) say Workers AI does not train on them or keep them.
- The text block is as visible as the channels it goes to. Its source link shows the recording's block id; the recording itself is then in a private channel.
- An Are.na token is stored at Cloudflare as the secret `ARENA_TOKEN`. It is a second token, made for this alone; locally it is in `cloudflare-transcript-token.txt` (ignored by git).
- The Worker has no address that can be called. Its logs name block ids and outcomes, never words.

## Cost
Nothing on the free plan: 10,000 neurons a day, about 3.5 hours of sound. Past that, requests fail until 00:00 UTC; the memos are taken up afterwards.

## Settings
In `wrangler.jsonc`, then deploy:
- `ARCHIVE`: the id of the channel the memos are moved to.
- `SINCE`: older recordings are left alone. Set it earlier to catch up on old memos (a memo takes two minutes; search shows only the 24 newest WAV blocks).
- `WORDS`: names to be spelled right, comma separated; the user sees no need. Keep it short: with a hint of 30 channel names Whisper made up and repeated sentences (seen 2026-12-01). `condition_on_previous_text: false` is part of the same cure.
- `triggers.crons`: empty it and deploy to pause the Worker.

## Commands
From this folder, after `npx wrangler login`:

    node --test test/transcribe.test.mjs
    npx wrangler deploy
    npx wrangler tail                 # watch the runs
    npx wrangler secret put ARENA_TOKEN < ../cloudflare-transcript-token.txt

A run on this PC: pause the deployed Worker first, or it takes up the same memos. Put `ARENA_TOKEN=...` into `.dev.vars` (ignored by git), then `npx wrangler dev --test-scheduled --var ONLY:<block ids>` and open `http://127.0.0.1:8787/__scheduled`. It writes to Are.na and uses the real archive. `--var DRY_RUN:1` only lists what is waiting. Delete `.dev.vars` afterwards. On Windows, stopping Wrangler can leave `workerd.exe` running and holding the port.

To try the model on one recording of the test channel without writing anything, see the head of `quality-test.js`.

## Turning it off
`npx wrangler delete`, revoke the second token on are.na, and `npx wrangler logout`.

## What the trials showed (2026-12-01, two real memos)
- The phone's mu-law WAV is accepted as it is; 16 bit gave the same text.
- The model takes the audio as base64 text or as binary (`{body, contentType}`), with the same result. The deployed Worker used 31 ms of processor time for 2 minutes of 16 bit as base64 (7 ms for 19 s of mu-law), and 9 ms for the same 2 minutes passed through as binary. A free Worker has 10 ms, and is let off only now and then.
- English (30 s) and German with English words (19 s) came out well. "Joaquín" was wrong unless listed in the hint.
- Left to find the language itself it does well; told "en" for German speech, it translated.
- Whisper writes "Arena"; `correct()` fixes it after prepositions and before "channel" or "block".
