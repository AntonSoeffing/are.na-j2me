// How well do the phone's recordings transcribe? Takes one recording from the
// private channel are.na-j2me-test, sends it to Cloudflare Workers AI and prints
// the text. Changes nothing on Are.na. Prints no token.
//
// usage: node worker/quality-test.js [block id] [--dry] [--pcm] [--language=de]
//   without an id, the newest recording that is not one of the upload checks
//   --file      takes a WAV file on this PC instead of a block: --file=memo.wav
//   --dry       stops before sending anything to Cloudflare
//   --pcm       sends 16 bit sound even if the recording is compressed
//   --language  tells Whisper the language instead of letting it find out
//   --hint      words likely to occur, to be spelled right: --hint="Are.na, ..."
//
// Needs arena-token.txt in the project folder and, unless --dry, the Worker in
// worker/quality running on this PC with a signed-in Wrangler:
//   npx wrangler login
//   cd worker/quality && npx wrangler dev --port 8787
'use strict';
const fs = require('fs');
const path = require('path');

// Set ARENA_TEST_CHANNEL to the id of a private channel of yours.
const TEST_CHANNEL = Number(process.env.ARENA_TEST_CHANNEL || 6075269);
const LOCAL = 'http://127.0.0.1:8787/';
// What desktop/UploadSmoke writes under its recordings of a tone.
const SMOKE = 'Upload test from the J2ME code';
const ROOT = path.join(__dirname, '..');

const args = process.argv.slice(2);
const flag = (name) => args.includes('--' + name);
const language = (args.find((a) => a.startsWith('--language=')) || '').split('=')[1];
const hint = args.filter((a) => a.startsWith('--hint=')).map((a) => a.slice(7))[0];
const wanted = Number(args.find((a) => /^\d+$/.test(a)) || 0);
const local = args.filter((a) => a.startsWith('--file=')).map((a) => a.slice(7))[0];

function lines(name) {
    const file = path.join(ROOT, name);
    if (!fs.existsSync(file)) throw new Error(name + ' is not in the project folder');
    return fs.readFileSync(file, 'utf8').split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
}

async function arena(route) {
    const response = await fetch('https://api.are.na' + route, {
        headers: { Authorization: 'Bearer ' + lines('arena-token.txt')[0], 'User-Agent': 'ArenaJ2ME-transcribe' },
    });
    if (!response.ok) throw new Error('Are.na replied ' + response.status);
    return response.json();
}

async function recording() {
    const { data } = await arena(`/v3/channels/${TEST_CHANNEL}/contents?per=50&sort=created_at_desc`);
    const found = data.find((b) => b.attachment && b.attachment.file_extension === 'wav'
        && (wanted ? b.id === wanted : !(b.description && b.description.plain.startsWith(SMOKE))));
    if (!found) throw new Error(wanted ? 'no recording ' + wanted + ' in the test channel'
        : 'no recording in the test channel yet, apart from the upload checks');
    return found;
}

// The format and the samples of a WAV file: PCM (1) or mu-law (7).
function parse(file) {
    if (file.toString('ascii', 0, 4) !== 'RIFF' || file.toString('ascii', 8, 12) !== 'WAVE') {
        throw new Error('not a WAV file');
    }
    let format, data;
    for (let at = 12; at + 8 <= file.length;) {
        const name = file.toString('ascii', at, at + 4);
        const size = file.readUInt32LE(at + 4);
        const body = file.subarray(at + 8, at + 8 + size);
        if (name === 'fmt ') {
            format = { code: body.readUInt16LE(0), channels: body.readUInt16LE(2), rate: body.readUInt32LE(4), bits: body.readUInt16LE(14) };
        } else if (name === 'data') {
            data = body;
        }
        at += 8 + size + (size & 1);
    }
    if (!format || !data) throw new Error('an incomplete WAV file');
    return { ...format, data, seconds: data.length / (format.rate * format.channels * format.bits / 8) };
}

// A mu-law file as 16 bit PCM.
function expand(wav) {
    const out = Buffer.alloc(44 + wav.data.length * 2);
    out.write('RIFF', 0);
    out.writeUInt32LE(out.length - 8, 4);
    out.write('WAVEfmt ', 8);
    out.writeUInt32LE(16, 16);
    out.writeUInt16LE(1, 20);
    out.writeUInt16LE(wav.channels, 22);
    out.writeUInt32LE(wav.rate, 24);
    out.writeUInt32LE(wav.rate * wav.channels * 2, 28);
    out.writeUInt16LE(wav.channels * 2, 32);
    out.writeUInt16LE(16, 34);
    out.write('data', 36);
    out.writeUInt32LE(wav.data.length * 2, 40);
    for (let i = 0; i < wav.data.length; i++) {
        const u = ~wav.data[i] & 255;
        const size = (((u & 15) << 3) + 132) << ((u >> 4) & 7);
        out.writeInt16LE(u & 128 ? 132 - size : size - 132, 44 + 2 * i);
    }
    return out;
}

async function transcribe(file) {
    const asked = new URLSearchParams();
    if (language) asked.set('language', language);
    if (hint) asked.set('hint', hint);
    const url = LOCAL + (String(asked) ? '?' + asked : '');
    const started = Date.now();
    let response;
    try {
        response = await fetch(url, { method: 'POST', body: file });
    } catch (e) {
        throw new Error('the Worker in worker/quality is not running on port 8787');
    }
    const reply = await response.json().catch(() => ({}));
    if (!reply.ok) {
        throw new Error('Workers AI failed: ' + (reply.error || 'reply ' + response.status));
    }
    return { ...reply.result, took: Date.now() - started };
}

(async () => {
    let name, file;
    if (local) {
        name = path.basename(local);
        file = fs.readFileSync(local);
    } else {
        const block = await recording();
        const response = await fetch(block.attachment.url, { headers: { 'User-Agent': 'ArenaJ2ME-transcribe' } });
        if (!response.ok) throw new Error('the recording could not be fetched: ' + response.status);
        name = block.id + ' "' + block.title + '"';
        file = Buffer.from(await response.arrayBuffer());
    }
    const wav = parse(file);
    const kind = wav.code === 7 ? 'mu-law' : wav.code === 1 ? 'PCM' : 'format ' + wav.code;
    console.log(`recording ${name}: ${wav.seconds.toFixed(1)} s, ${kind}, ${wav.rate} Hz, ${Math.round(file.length / 1024)} KB`);
    const expanded = flag('pcm') && wav.code === 7;
    const sent = expanded ? expand(wav) : file;
    if (flag('dry')) {
        console.log(`would send ${Math.round(sent.length / 1024)} KB of ${expanded ? 'PCM' : kind}; nothing was sent`);
        return;
    }
    const result = await transcribe(sent);
    const info = result.transcription_info || {};
    console.log(`sent as ${expanded ? 'PCM' : kind}, answered in ${result.took} ms`);
    console.log(`language: ${info.language || 'not said'}${info.language_probability ? ' (' + Math.round(info.language_probability * 100) + '% sure)' : ''}`);
    console.log('text:\n' + (result.text || '(nothing)'));
})().catch((e) => {
    console.error(e.message);
    process.exit(1);
});
