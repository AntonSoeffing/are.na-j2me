// Finds the phone app's new voice memos on Are.na, has Whisper transcribe them,
// puts the words as a text block where the memo is, and then moves the memo to an
// archive channel. Everything it needs from outside is passed in, so that it can
// be tested without either service.

export const MODEL = '@cf/openai/whisper-large-v3-turbo';
const API = 'https://api.are.na';
// The only server a recording is fetched from. It is not sent the token.
const FILES = 'https://attachments.are.na/';
const USER_AGENT = 'ArenaJ2ME-transcribe';
// Block metadata. The app marks what it makes with the first; the others are ours.
const APP_MARK = 'arena_j2me';
/** On a memo that is finished with, saying how it ended. */
export const DONE = 'arena_j2me_transcribed';
/** On a memo whose words are written: the id of the text block. */
export const TEXT = 'arena_j2me_text';
/** On that text block: the id of its memo. */
export const MEMO = 'arena_j2me_memo';
export const TRIES = 'arena_j2me_tries';
const MOST_TRIES = 3;
// Two minutes of 16 bit sound, which is what the app records at most, is 2 MB.
const MOST_BYTES = 4 * 1024 * 1024;
// Each run does one step for one memo, as a long transcription alone takes most of
// the processor time a free Worker has. Memos looked at to find that one:
const MOST_LOOKED_AT = 5;
// Channels a memo is taken out of in one run, and how far down each it is looked
// for. A free Worker may make 50 requests.
const MOST_MOVES = 4;
const PAGE = 12;
const MOST_PAGES = 5;
// Kept short: with a long list of names Whisper makes sentences up.
const MOST_HINT = 200;

// What the words go for when the daily allowance or a rate limit is reached.
const NOT_NOW = /neuron|allocation|quota|rate limit|too many|capacity|429|3040|3036/i;

/**
 * One run. env: ARENA_TOKEN, AI and ARCHIVE (the id of the channel memos are moved
 * to); optionally SINCE (a date; older memos are left alone), WORDS (names to be
 * spelled right, comma separated), ONLY (block ids, comma separated) and DRY_RUN.
 */
export async function run(env, { fetch, log }) {
    const token = String(env.ARENA_TOKEN || '').trim();
    if (!token) throw new Error('ARENA_TOKEN is not set');
    const archive = Number(env.ARCHIVE);
    if (!archive) throw new Error('ARCHIVE is not set');
    const api = client(token, fetch);
    const since = env.SINCE ? Date.parse(env.SINCE) : 0;
    if (Number.isNaN(since)) throw new Error('SINCE is not a date');
    const only = String(env.ONLY || '').split(',').map(Number).filter(Boolean);

    const found = await api('GET', '/v3/search?query=*&type=Attachment&scope=my&ext=wav'
        + '&sort=created_at_desc&per=24');
    const waiting = found.data
        .filter((block) => wanted(block, since) && (!only.length || only.includes(block.id)))
        // The longest waiting first.
        .reverse()
        .slice(0, MOST_LOOKED_AT);
    if (env.DRY_RUN) {
        log(`waiting: ${waiting.map((b) => b.id).join(', ') || 'nothing'}`);
        return waiting.map((block) => ({ id: block.id, outcome: 'dry run' }));
    }
    for (const listed of waiting) {
        // The search may lag behind; the block itself says how things stand.
        const block = await api('GET', `/v3/blocks/${listed.id}`);
        if (!wanted(block, since)) continue;
        const outcome = await step(block, { env, api, fetch, log, archive });
        return [{ id: block.id, outcome }];
    }
    return [];
}

/** Whether a block is a recording of the app's that is not finished with. */
export function wanted(block, since) {
    const file = block.attachment;
    const marks = block.metadata || {};
    return block.type === 'Attachment' && !!file && file.file_extension === 'wav'
        && block.state === 'available' && file.file_size <= MOST_BYTES
        && !!marks[APP_MARK] && marks[DONE] === undefined
        && !(Number(marks[TRIES]) >= MOST_TRIES)
        && Date.parse(block.created_at) >= since;
}

// The next thing to do for one memo: write its words, or else move it.
async function step(block, world) {
    const { api, log } = world;
    const before = Number(block.metadata[TRIES]) || 0;
    let outcome;
    try {
        // Counted before anything else: a run that Cloudflare cuts off gets no
        // chance to say so, and would otherwise be repeated for ever.
        await mark(api, block.id, { [TRIES]: before + 1 });
        outcome = block.metadata[TEXT]
            ? await move(block, block.metadata[TEXT], world)
            : await transcribe(block, before, world);
    } catch (error) {
        const why = String(error.message || error);
        if (error.fromArena || NOT_NOW.test(why)) {
            // A used-up allowance says nothing about this recording.
            if (!error.fromArena) await mark(api, block.id, { [TRIES]: before || null });
            log(`block ${block.id}: later (${why})`);
            return 'later';
        }
        log(`block ${block.id}: failed, try ${before + 1} of ${MOST_TRIES} (${why})`);
        return 'failed';
    }
    // Never the words themselves: logs are kept.
    log(`block ${block.id}: ${outcome}`);
    return outcome;
}

async function transcribe(block, before, { env, api, fetch, archive }) {
    const channels = await channelsOf(api, block.id);
    // The words go where the memo is; into the archive if it is nowhere else.
    let targets = channels.filter((c) => c.id !== archive && c.can?.add_to !== false).map((c) => c.id);
    if (!targets.length) targets = [archive];

    // A run cut off after making the text block must not make a second one.
    if (before) {
        const made = await findIn(api, targets[0], (item) => item.metadata?.[MEMO] === block.id, 1);
        if (made) {
            await mark(api, block.id, { [TEXT]: made.id, [TRIES]: null });
            return 'text found';
        }
    }

    const url = block.attachment.url;
    if (!url.startsWith(FILES)) throw new Error('the recording is somewhere unexpected');
    const response = await fetch(url, { headers: { 'User-Agent': USER_AGENT } });
    if (!response.ok) throw new Error(`the recording could not be fetched: ${response.status}`);
    const words = String(env.WORDS || '').split(',');
    const result = await env.AI.run(MODEL, {
        // Passed on as it arrives. Turning it into base64 text, the model's other
        // form, took 31 ms of processor time for 2 MB; a free Worker has 10.
        audio: { body: response.body, contentType: 'audio/wav' },
        vad_filter: true,
        // Otherwise a sentence made up in a quiet end tends to be repeated.
        condition_on_previous_text: false,
        // The channels it was put in say something about which names may occur.
        initial_prompt: hint([...words, ...channels.map((c) => c.title)]),
    });
    const text = correct(String(result.text || '').trim());
    // Nothing to put in its place, so the memo stays where it is.
    if (!text) {
        await mark(api, block.id, { [DONE]: 'no speech', [TRIES]: null });
        return 'no speech';
    }

    const made = await api('POST', '/v3/blocks', {
        value: text,
        title: block.title || undefined,
        description: block.description?.markdown || undefined,
        // The way back to the sound, for checking the words against it.
        original_source_url: `https://www.are.na/block/${block.id}`,
        original_source_title: 'Voice memo',
        // With the app's own mark: a phone that lost the reply to its upload looks
        // for that in the channel, and would otherwise send the memo again.
        metadata: { [APP_MARK]: block.metadata[APP_MARK], [MEMO]: block.id },
        channels: targets.map((id) => ({ id })),
    });
    await mark(api, block.id, { [TEXT]: made.id, [TRIES]: null });
    return 'text made';
}

// Into the archive first and only then out of the others, so that the memo is never
// without a channel.
async function move(block, text, { api, archive }) {
    let holding;
    try {
        holding = new Set((await channelsOf(api, text)).map((c) => c.id));
    } catch (error) {
        if (error.status !== 404) throw error;
        // The text block has been deleted: the memo stays where it is.
        await mark(api, block.id, { [DONE]: 'left in place', [TRIES]: null });
        return 'left in place';
    }
    const channels = (await channelsOf(api, block.id)).map((c) => c.id);
    if (!channels.includes(archive)) {
        try {
            await api('POST', '/v3/connections',
                { connectable_id: block.id, connectable_type: 'Block', channel_ids: [archive] });
        } catch (error) {
            // It is there already.
            if (error.status !== 422) throw error;
        }
    }
    // Only a channel that has the words loses the memo.
    const leaving = channels.filter((id) => id !== archive && holding.has(id));
    let removed = 0;
    for (const channel of leaving.slice(0, MOST_MOVES)) {
        const found = await findIn(api, channel,
            (item) => item.id === block.id && item.type !== 'Channel', MOST_PAGES);
        // Someone else's connection is not ours to take away.
        if (found && found.connection?.connected_by?.id === block.user.id) {
            await api('DELETE', `/v3/connections/${found.connection.id}`);
            removed++;
        }
    }
    if (leaving.length > MOST_MOVES && removed) {
        await mark(api, block.id, { [TRIES]: null });
        return 'moving';
    }
    await mark(api, block.id, { [DONE]: 'yes', [TRIES]: null });
    const kept = leaving.length - removed;
    return kept ? `moved, but still in ${kept} other` : 'moved';
}

async function channelsOf(api, block) {
    return (await api('GET', `/v3/blocks/${block}/connections?per=20`)).data;
}

// The first entry of a channel that matches, looking from the top.
async function findIn(api, channel, matches, pages) {
    for (let page = 1; page <= pages; page++) {
        const reply = await api('GET',
            `/v3/channels/${channel}/contents?per=${PAGE}&page=${page}&sort=position_desc`);
        const found = reply.data.find(matches);
        if (found) return found;
        if (!reply.meta.has_more_pages) break;
    }
    return null;
}

// A null value takes the key away.
function mark(api, block, metadata) {
    return api('PUT', `/v3/blocks/${block}`, { metadata });
}

/**
 * Words likely to occur, to be spelled right. A sentence rather than a bare list,
 * which also gets the punctuation right.
 */
export function hint(names) {
    const seen = new Set();
    let list = '';
    for (const name of names) {
        const clean = String(name || '').replace(/\s+/g, ' ').trim();
        if (!clean || seen.has(clean.toLowerCase())) continue;
        if (list.length + clean.length + 2 > MOST_HINT) break;
        seen.add(clean.toLowerCase());
        list += (list ? ', ' : '') + clean;
    }
    return list ? `Are.na, ${list}.` : 'Are.na.';
}

/**
 * Whisper writes "Arena" for Are.na. Only where it can hardly mean an arena is it
 * put right: after a preposition with no article, and before "channel" or "block".
 */
export function correct(text) {
    return text
        .replace(/(^|[^\p{L}])((?:auf|über|via|bei|on|onto|to|from)\s+)Are ?na(?![\p{L}])/giu, '$1$2Are.na')
        .replace(/(^|[^\p{L}])Are ?na(?=[ -](?:channels?|blocks?|Kanal|Kanäle|Block|Blöcke)(?![\p{L}]))/giu, '$1Are.na')
        .replace(/(^|[^\p{L}])Are na(?![\p{L}])/gu, '$1Are.na');
}

// Requests to the API, which is sent the token and nothing else is.
function client(token, fetch) {
    return async (method, route, body) => {
        let response;
        try {
            response = await fetch(API + route, {
                method,
                headers: {
                    Authorization: `Bearer ${token}`,
                    'User-Agent': USER_AGENT,
                    Accept: 'application/json',
                    ...(body ? { 'Content-Type': 'application/json' } : {}),
                },
                body: body ? JSON.stringify(body) : undefined,
            });
        } catch (error) {
            throw Object.assign(new Error(`Are.na could not be reached: ${error.message}`), { fromArena: true });
        }
        if (!response.ok) {
            throw Object.assign(new Error(`Are.na replied ${response.status} to ${method} ${route.split('?')[0]}`),
                { fromArena: true, status: response.status });
        }
        return response.status === 204 ? null : response.json();
    };
}
