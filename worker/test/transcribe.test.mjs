// The Worker against made-up services: node --test worker/test/transcribe.test.mjs
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { correct, DONE, hint, MEMO, MODEL, run, TEXT, TRIES, wanted } from '../src/transcribe.mjs';

const TOKEN = 'made-up-arena-token';
const ARCHIVE = 900;
const ME = 42;

function memo(id, changes = {}) {
    return {
        id,
        type: 'Attachment',
        state: 'available',
        created_at: `2026-12-02T10:00:${String(id % 60).padStart(2, '0')}Z`,
        title: `W910i-${id}`,
        description: null,
        metadata: { arena_j2me: 'mark' + id },
        user: { id: ME },
        attachment: { file_extension: 'wav', file_size: 1000, url: `https://attachments.are.na/${id}/a.wav?1` },
        ...changes,
    };
}

/**
 * A small Are.na and the file server. Blocks and the channels they are in are kept
 * and changed as the real ones would be. `blocks` are listed newest first;
 * `places` says which channels each is in, channel 10 if nothing else.
 */
function world(blocks, { places = {}, fail = {}, text = () => 'Hello.' } = {}) {
    const store = new Map(blocks.map((b) => [b.id, structuredClone(b)]));
    // Connections: which block is in which channel, and who put it there.
    let links = [];
    let nextLink = 5000;
    let nextBlock = 700;
    const link = (block, channel, by = ME) => links.push({ id: nextLink++, block, channel, by });
    for (const b of blocks) {
        for (const place of places[b.id] ?? [10]) link(b.id, place.channel ?? place, place.by);
    }
    const calls = [];
    const logs = [];
    const asked = [];
    const reply = (body, status = 200) => ({ ok: status < 300, status, json: async () => structuredClone(body), body });

    const fetch = async (url, options = {}) => {
        const method = options.method || 'GET';
        const sent = options.body ? JSON.parse(options.body) : undefined;
        calls.push({ url, method, headers: options.headers, sent });
        for (const [part, status] of Object.entries(fail)) {
            if (`${method} ${url}`.includes(part)) return reply({}, status);
        }
        if (url.startsWith('https://attachments.are.na/')) return reply('sound ' + url);
        const { pathname, searchParams } = new URL(url);
        const [, , kind, id, sub] = pathname.split('/');
        const number = Number(id);
        if (kind === 'search') return reply({ data: blocks });
        if (kind === 'blocks' && method === 'POST') {
            const made = { id: nextBlock++, type: 'Text', metadata: sent.metadata, sent };
            store.set(made.id, made);
            for (const c of sent.channels) link(made.id, c.id);
            return reply(made, 201);
        }
        if (kind === 'blocks') {
            const block = store.get(number);
            if (!block) return reply({}, 404);
            if (sub === 'connections') {
                return reply({ data: links.filter((l) => l.block === number).map((l) => ({
                    id: l.channel, title: `Channel  ${l.channel}`, can: { add_to: l.by === ME },
                })) });
            }
            if (method === 'PUT') {
                for (const [key, value] of Object.entries(sent.metadata)) {
                    if (value === null) delete block.metadata[key];
                    else block.metadata[key] = value;
                }
            }
            return reply(block);
        }
        if (kind === 'channels') {
            // Newest first, as sort=position_desc gives them.
            const all = links.filter((l) => l.channel === number).reverse();
            const per = Number(searchParams.get('per'));
            const from = (Number(searchParams.get('page')) - 1) * per;
            return reply({
                data: all.slice(from, from + per).map((l) => ({
                    ...store.get(l.block), connection: { id: l.id, connected_by: { id: l.by } },
                })),
                meta: { has_more_pages: from + per < all.length },
            });
        }
        if (kind === 'connections' && method === 'POST') {
            const channel = sent.channel_ids[0];
            if (links.some((l) => l.block === sent.connectable_id && l.channel === channel)) return reply({}, 422);
            link(sent.connectable_id, channel);
            return reply({}, 201);
        }
        if (kind === 'connections' && method === 'DELETE') {
            assert.ok(links.some((l) => l.id === number), 'no such connection');
            links = links.filter((l) => l.id !== number);
            return { ok: true, status: 204, json: async () => { throw new Error('there is no body'); } };
        }
        throw new Error('unexpected ' + method + ' ' + url);
    };
    const AI = {
        run: async (model, input) => {
            asked.push({ model, input });
            return { text: text(Number(input.audio.body.split('/')[3])) };
        },
    };
    const go = async (env = {}) => {
        const from = calls.length;
        const results = await run({ ARENA_TOKEN: TOKEN + '\n', ARCHIVE: String(ARCHIVE), AI, ...env },
            { fetch, log: (line) => logs.push(line) });
        // Within what a free Worker may make in one run.
        assert.ok(calls.length - from + 1 < 50, `${calls.length - from} requests`);
        return results.map((r) => [r.id, r.outcome]);
    };
    return {
        calls, logs, asked, AI, fetch, go, link,
        in: (block) => links.filter((l) => l.block === block).map((l) => l.channel).sort((a, b) => a - b),
        marks: (block) => store.get(block).metadata,
        texts: () => [...store.values()].filter((b) => b.type === 'Text'),
        writes: () => calls.filter((c) => c.method !== 'GET'),
        // Takes a block out of existence.
        remove: (block) => { store.delete(block); links = links.filter((l) => l.block !== block); },
    };
}

test('only recordings that are not finished with are wanted', () => {
    assert.ok(wanted(memo(1), 0));
    const not = [
        { type: 'Text' }, { state: 'processing' }, { metadata: {} }, { metadata: null },
        { metadata: { arena_j2me: 'a', [DONE]: 'yes' } },
        { metadata: { arena_j2me: 'a', [TRIES]: 3 } },
        { attachment: null },
        { attachment: { file_extension: 'mp3', file_size: 1 } },
        { attachment: { file_extension: 'wav', file_size: 5e6 } },
    ];
    for (const change of not) assert.ok(!wanted(memo(1, change), 0), JSON.stringify(change));
    assert.ok(wanted(memo(1, { description: { markdown: 'a note' } }), 0), 'one with a description');
    assert.ok(wanted(memo(1, { metadata: { arena_j2me: 'a', [TEXT]: 7 } }), 0), 'one still to be moved');
    assert.ok(wanted(memo(1, { metadata: { arena_j2me: 'a', [TRIES]: 2 } }), 0));
    assert.ok(!wanted(memo(1), Date.parse('2026-12-03')), 'older than wanted');
});

test('first the words go where the memo is, then the memo to the archive', async () => {
    const w = world([memo(1, { description: { markdown: 'my note' } })],
        { places: { 1: [10, 20] }, text: () => ' Ein Gedanke über Arena. ' });

    assert.deepEqual(await w.go(), [[1, 'text made']]);
    const [made] = w.texts();
    assert.deepEqual(made.sent, {
        value: 'Ein Gedanke über Are.na.',
        title: 'W910i-1',
        description: 'my note',
        original_source_url: 'https://www.are.na/block/1',
        original_source_title: 'Voice memo',
        metadata: { arena_j2me: 'mark1', [MEMO]: 1 },
        channels: [{ id: 10 }, { id: 20 }],
    });
    assert.deepEqual(w.in(1), [10, 20]);
    assert.deepEqual(w.marks(1), { arena_j2me: 'mark1', [TEXT]: made.id });
    assert.equal(w.asked[0].model, MODEL);
    assert.equal(w.asked[0].input.vad_filter, true);
    assert.equal(w.asked[0].input.condition_on_previous_text, false);
    assert.equal(w.asked[0].input.audio.contentType, 'audio/wav');
    assert.equal(w.asked[0].input.initial_prompt, 'Are.na, Channel 10, Channel 20.');

    assert.deepEqual(await w.go(), [[1, 'moved']]);
    assert.deepEqual(w.in(1), [ARCHIVE]);
    assert.deepEqual(w.in(made.id), [10, 20]);
    assert.deepEqual(w.marks(1), { arena_j2me: 'mark1', [TEXT]: made.id, [DONE]: 'yes' });
    assert.equal(w.asked.length, 1);
});

test('the memo goes into the archive before it leaves anywhere', async () => {
    const w = world([memo(1)]);
    await w.go();
    await w.go();
    const order = w.writes().map((c) => c.method + ' ' + c.url.split('/v3/')[1]);
    const into = order.findIndex((c) => c === 'POST connections');
    const out = order.findIndex((c) => c.startsWith('DELETE'));
    assert.ok(into >= 0 && out > into, order.join(', '));
});

test('a memo only in the archive gets its words there', async () => {
    const w = world([memo(1)], { places: { 1: [ARCHIVE] } });
    await w.go();
    assert.deepEqual(w.texts()[0].sent.channels, [{ id: ARCHIVE }]);
    assert.deepEqual(await w.go(), [[1, 'moved']]);
    assert.deepEqual(w.in(1), [ARCHIVE]);
});

test('one memo a run, the longest waiting first', async () => {
    const w = world([memo(2), memo(1)]);
    assert.deepEqual(await w.go(), [[1, 'text made']]);
    assert.deepEqual(await w.go(), [[1, 'moved']]);
    // The search still lists the first as new; the block itself says otherwise.
    assert.deepEqual(await w.go(), [[2, 'text made']]);
    assert.deepEqual(await w.go(), [[2, 'moved']]);
    assert.deepEqual(await w.go(), []);
    assert.equal(w.texts().length, 2);
});

test('someone else’s connection and a channel without the words are left alone', async () => {
    const w = world([memo(1)], { places: { 1: [10, { channel: 30, by: 7 }] } });
    await w.go();
    assert.deepEqual(w.texts()[0].sent.channels, [{ id: 10 }]);
    w.link(1, 40);
    assert.deepEqual(await w.go(), [[1, 'moved']]);
    assert.deepEqual(w.in(1), [30, 40, ARCHIVE]);
});

test('a memo far down a channel is found, and in many channels takes several runs', async () => {
    const others = Array.from({ length: 30 }, (_, i) => memo(100 + i, { metadata: {} }));
    // The others went in after it.
    const w = world([memo(1), ...others], { places: { 1: [10, 11, 12, 13, 14, 15] } });
    await w.go();
    assert.deepEqual(await w.go(), [[1, 'moving']]);
    assert.deepEqual(w.in(1), [14, 15, ARCHIVE]);
    assert.equal(w.marks(1)[TRIES], undefined);
    assert.deepEqual(await w.go(), [[1, 'moved']]);
    assert.deepEqual(w.in(1), [ARCHIVE]);
});

test('a deleted text block leaves the memo where it is', async () => {
    const w = world([memo(1)]);
    await w.go();
    w.remove(w.texts()[0].id);
    assert.deepEqual(await w.go(), [[1, 'left in place']]);
    assert.deepEqual(w.in(1), [10]);
});

test('silence leaves the memo where it is', async () => {
    const w = world([memo(1)], { text: () => '  ' });
    assert.deepEqual(await w.go(), [[1, 'no speech']]);
    assert.equal(w.texts().length, 0);
    assert.deepEqual(w.in(1), [10]);
    assert.deepEqual(w.marks(1), { arena_j2me: 'mark1', [DONE]: 'no speech' });
});

test('a run cut off after the text block was made does not make a second', async () => {
    const w = world([memo(1)]);
    // The note of the text block is the second change to the memo.
    let changes = 0;
    const cut = async (url, options) => {
        if (options?.method === 'PUT' && ++changes === 2) throw new Error('cut off');
        return w.fetch(url, options);
    };
    const first = await run({ ARENA_TOKEN: TOKEN, ARCHIVE, AI: w.AI }, { fetch: cut, log() {} });
    assert.equal(first[0].outcome, 'later');
    assert.equal(w.texts().length, 1);
    assert.deepEqual(await w.go(), [[1, 'text found']]);
    assert.equal(w.texts().length, 1);
    assert.equal(w.asked.length, 1);
    assert.deepEqual(await w.go(), [[1, 'moved']]);
});

test('the token goes to the API only, and no words into the log', async () => {
    const w = world([memo(1)], { text: () => 'A secret thought.' });
    await w.go();
    await w.go();
    for (const call of w.calls) {
        const sent = JSON.stringify(call.headers);
        if (call.url.startsWith('https://api.are.na/')) assert.ok(sent.includes(`Bearer ${TOKEN}"`), call.url);
        else assert.ok(!sent.includes(TOKEN), call.url);
    }
    assert.ok(!w.logs.join().includes('secret') && !w.logs.join().includes(TOKEN));
});

test('names to be spelled right come first in the hint', async () => {
    const w = world([memo(1)]);
    await w.go({ WORDS: 'Joaquín, Miriam' });
    assert.equal(w.asked[0].input.initial_prompt, 'Are.na, Joaquín, Miriam, Channel 10.');
});

test('a recording that fails is counted, and given up after the third time', async () => {
    const w = world([memo(2), memo(1)],
        { text: (id) => { if (id === 1) throw new Error('3030: invalid audio'); return 'ok'; } });
    for (let tries = 1; tries <= 3; tries++) {
        assert.deepEqual(await w.go(), [[1, 'failed']]);
        assert.equal(w.marks(1)[TRIES], tries);
    }
    // Then the others have their turn.
    assert.deepEqual(await w.go(), [[2, 'text made']]);
});

test('a try is counted before the model is asked', async () => {
    const w = world([memo(1)]);
    // As when Cloudflare cuts the run off: nothing after this point happens.
    w.AI.run = async () => {
        assert.equal(w.marks(1)[TRIES], 1);
        return { text: 'checked' };
    };
    assert.deepEqual(await w.go(), [[1, 'text made']]);
});

test('a recording elsewhere is not fetched', async () => {
    const w = world([memo(1, { attachment: { file_extension: 'wav', file_size: 1, url: 'https://example.org/a.wav' } })]);
    await w.go();
    assert.ok(!w.calls.some((c) => c.url.includes('example.org')));
    assert.equal(w.asked.length, 0);
});

test('a used-up allowance waits without counting against the recording', async () => {
    const w = world([memo(1)], { text: () => { throw new Error('4006: you have used up your daily free allocation of 10,000 neurons'); } });
    assert.deepEqual(await w.go(), [[1, 'later']]);
    assert.deepEqual(w.marks(1), { arena_j2me: 'mark1' });
});

test('trouble with Are.na waits, and nothing is taken away', async () => {
    for (const fail of [{ 'PUT https://api.are.na/v3/blocks/1': 500 }, { '/connections?': 429 },
        { 'POST https://api.are.na/v3/blocks': 403 }]) {
        const w = world([memo(2), memo(1)], { fail });
        assert.deepEqual(await w.go(), [[1, 'later']], JSON.stringify(fail));
        assert.equal(w.texts().length, 0);
        assert.deepEqual(w.in(1), [10]);
    }
    for (const part of ['POST https://api.are.na/v3/connections', '/channels/10/contents', 'DELETE ']) {
        const fail = {};
        const w = world([memo(1)], { fail });
        await w.go();
        fail[part] = 500;
        assert.deepEqual(await w.go(), [[1, 'later']], part);
        assert.ok(w.in(1).includes(10), part);
        delete fail[part];
        assert.deepEqual(await w.go(), [[1, 'moved']], part);
        assert.deepEqual(w.in(1), [ARCHIVE], part);
    }
    await assert.rejects(world([], { fail: { '/v3/search': 401 } }).go(), /Are.na replied 401/);
});

test('the settings narrow what is taken up', async () => {
    let w = world([memo(2), memo(1)]);
    assert.deepEqual(await w.go({ ONLY: '2, 99' }), [[2, 'text made']]);
    w = world([memo(2), memo(1)]);
    assert.deepEqual(await w.go({ SINCE: '2026-12-02T10:00:02Z' }), [[2, 'text made']]);
    w = world([memo(1)]);
    assert.deepEqual(await w.go({ DRY_RUN: '1' }), [[1, 'dry run']]);
    assert.equal(w.calls.length, 1);
    assert.equal(w.asked.length, 0);
    await assert.rejects(w.go({ SINCE: 'yesterday' }), /not a date/);
    await assert.rejects(w.go({ ARCHIVE: '' }), /ARCHIVE is not set/);
    await assert.rejects(run({ ARENA_TOKEN: ' ' }, { fetch: w.fetch, log() {} }), /not set/);
});

test('the hint holds each name once and stays short', () => {
    assert.equal(hint([]), 'Are.na.');
    assert.equal(hint(['A', 'a', ' ', null, 'B\nC']), 'Are.na, A, B C.');
    const long = hint(Array.from({ length: 200 }, (_, i) => 'Channel number ' + i));
    assert.ok(long.length < 220 && long.startsWith('Are.na, Channel number 0, ') && long.endsWith('.'));
});

test('Are.na is spelled right where no arena can be meant', () => {
    const fixed = {
        'das läuft über Arena.': 'das läuft über Are.na.',
        'Über Arena, auf arena und bei Are na': 'Über Are.na, auf Are.na und bei Are.na',
        'Post it to Arena today': 'Post it to Are.na today',
        'my Arena channel, the Arena-Kanal and an are na block': 'my Are.na channel, the Are.na-Kanal and an Are.na block',
    };
    for (const [from, to] of Object.entries(fixed)) assert.equal(correct(from), to);
    for (const kept of ['in der Arena', 'we met in the arena', 'the concert on the Arena stage', 'Arenas are big',
        'auf Arenaplatz', 'Marathon Arena', 'there are nine']) {
        assert.equal(correct(kept), kept);
    }
});
