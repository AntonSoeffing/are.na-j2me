// Makes the data for the presentation screenshots (tools\showcase.ps1).
// Pictures come from the public "my work" channels of the account in arena-token.txt
// (visibility "closed": anyone may look); channels, titles and texts are made up.
// usage: node showcase-data.js <project root> <output directory>
// Writes the files the showcase server serves from the MIDlet's JAR, under <out>/s/.
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const [root, out] = process.argv.slice(2);
const token = fs.readFileSync(path.join(root, 'arena-token.txt'), 'utf8').trim();
const dir = path.join(out, 's');
const cache = path.join(root, 'build', 'showcase-cache');
fs.mkdirSync(dir, { recursive: true });
fs.mkdirSync(cache, { recursive: true });

async function api(p) {
    const r = await fetch('https://api.are.na' + p, { headers: { Authorization: 'Bearer ' + token } });
    if (!r.ok) throw new Error(p + ' ' + r.status);
    return r.json();
}

// Public channels whose pictures are used, and the names the showcase gives them.
const SOURCES = { tesseract: 5392165, posters: 5410535, stills: 5412608, slides: 5410698, league: 5412757, morph: 3678911 };

function ffmpeg(src, dst, side, quality) {
    execFileSync('ffmpeg', ['-y', '-loglevel', 'error', '-i', src, '-vf',
        `scale='min(${side},iw)':'min(${side},ih)':force_original_aspect_ratio=decrease:flags=lanczos`,
        '-q:v', String(quality), '-pix_fmt', 'yuvj420p', dst]);
}

async function pictures(name) {
    const list = [];
    let page = 1;
    for (;;) {
        const j = await api(`/v3/channels/${SOURCES[name]}/contents?per=50&page=${page}&sort=position_desc`);
        for (const b of j.data) if (b.image && b.image.src) list.push(b);
        if (!j.meta || !j.meta.has_more_pages) break;
        page++;
    }
    return list;
}

async function fetchFile(url, file) {
    if (fs.existsSync(file)) return;
    const r = await fetch(url);
    if (!r.ok) throw new Error(url + ' ' + r.status);
    fs.writeFileSync(file, Buffer.from(await r.arrayBuffer()));
}

let nextId = 90001;
const images = {}; // key -> true
const pool = {};   // name -> [{key, width, height, title}]

async function load(name, titles) {
    const list = await pictures(name);
    pool[name] = [];
    let n = 0;
    for (const b of list) {
        const key = 'i' + (nextId++);
        const orig = path.join(cache, b.id + '.' + (b.image.content_type.split('/')[1] || 'png'));
        await fetchFile(b.image.src, orig);
        ffmpeg(orig, path.join(dir, key + '-s.jpg'), 120, 4);
        ffmpeg(orig, path.join(dir, key + '-l.jpg'), 240, 3);
        images[key] = true;
        pool[name].push({ key, title: titles ? (titles[n] || b.title) : b.title, w: b.image.width, h: b.image.height });
        n++;
    }
}

const b64 = (s) => Buffer.from(s).toString('base64');
const src = (key) => 'https://images.are.na/' + b64(`{"bucket":"arena_images","key":"${key}","edits":{}}`);

const NOW = Date.parse('2026-12-02T10:00:00Z');
const ago = (hours) => new Date(NOW - hours * 3600e3).toISOString().replace(/\.\d+Z/, 'Z');

let blockId = 7000;
function image(p, desc, hours) {
    return { id: blockId++, type: 'Image', title: p.title, image: { small: { src: src(p.key) } },
        description: desc ? { plain: desc } : null, user: { name: 'Mira Keller' }, created_at: ago(hours) };
}
function text(words, hours, title) {
    return { id: blockId++, type: 'Text', title: title || null, content: { plain: words },
        user: { name: 'Mira Keller' }, created_at: ago(hours) };
}
function link(title, url, hours) {
    return { id: blockId++, type: 'Link', title, image: null, source: { url },
        user: { name: 'Mira Keller' }, created_at: ago(hours) };
}
function memo(title, hours, size) {
    return { id: blockId++, type: 'Attachment', title, attachment: { filename: 'W910i-' + title + '.wav', file_size: size },
        user: { name: 'Mira Keller' }, created_at: ago(hours) };
}

function write(name, value) {
    fs.writeFileSync(path.join(dir, name), typeof value === 'string' ? value : JSON.stringify(value));
}

(async () => {
    await load('tesseract', ['Local view', 'Overview', 'Context menu open', 'Latent mode', 'Detail view', 'Basket']);
    await load('posters', null);
    await load('stills', null);
    await load('slides', null);
    await load('league', null);
    await load('morph', null);

    const T = pool.tesseract, P = pool.posters, S = pool.stills, L = pool.slides, G = pool.league, M = pool.morph;
    const poster = (i) => ({ ...P[i % P.length], title: 'Sheet ' + String(i + 1).padStart(2, '0') });
    const still = (i) => ({ ...S[i % S.length], title: 'Take ' + (i + 1) });
    const slide = (i) => ({ ...L[i % L.length], title: 'Slide ' + (i + 1) });
    const frame = (i) => ({ ...G[i % G.length], title: 'Frame ' + (i + 1) });

    // Channels: id, title, visibility, contents (newest first), description.
    const channels = [
        { id: 1001, title: 'moodboard: spring', vis: 'private', hours: 2,
          desc: 'Things that make me want to start something.',
          blocks: [
            image(still(0), 'Found on the way to the lab.', 3),
            text('Make it feel like a tool you have owned for ten years.\nWorn at the edges, never in the way.', 5, 'Note to self'),
            image(poster(3), null, 20),
            link('How a small keyboard changed my writing', 'https://example.org/small-keyboards', 22),
            image(T[1], 'Overview, second pass.', 26),
            memo('voice memo 0412', 30, 41200),
            image(still(4), null, 44),
            image(poster(9), null, 48),
            image(frame(0), null, 52),
            image(slide(2), null, 70),
            image(poster(14), null, 75),
            image(still(7), null, 80),
          ] },
        { id: 1002, title: 'interface studies', vis: 'closed', hours: 6,
          desc: 'Screens from the basket and latent-mode prototype.',
          blocks: [T[0], T[1], T[2], T[3], T[4], T[5]].map((p, i) => image(p, null, 6 + i * 9)) },
        { id: 1003, title: 'posters', vis: 'public', hours: 30,
          desc: 'Worn surfaces, set in type.',
          blocks: P.map((p, i) => image(poster(i), null, 30 + i * 4)) },
        { id: 1004, title: 'film stills', vis: 'private', hours: 55,
          desc: 'Frames from the city walk.', blocks: S.map((p, i) => image(still(i), null, 55 + i * 2)) },
        { id: 1005, title: 'slide decks', vis: 'private', hours: 90, desc: '',
          blocks: L.map((p, i) => image(slide(i), null, 90 + i * 2)) },
        { id: 1006, title: 'league graphics', vis: 'closed', hours: 120, desc: '',
          blocks: G.map((p, i) => image(frame(i), null, 120 + i * 3)) },
        { id: 1007, title: 'memo archive', vis: 'private', hours: 8,
          desc: 'Voice memos, written out a minute after they are recorded.',
          blocks: [
            text('Pick up the print proofs on Thursday and ask whether the matte paper comes in A2.', 8),
            text('Idea for the cover: only the title, set very large, the rest of the page empty.', 31),
            text('Call Jonas about the exhibition wall. Bring the drill.', 55),
            text('The bus ride is the best time for thinking about the structure of the thesis.', 80),
          ] },
        { id: 1008, title: 'reading list', vis: 'private', hours: 40, desc: 'To read, mostly on the bus.',
          blocks: [
            link('The Design of Everyday Things', 'https://example.org/doet', 40),
            link('Calm technology principles', 'https://example.org/calm', 60),
            link('On keeping a commonplace book', 'https://example.org/commonplace', 70),
            text('Reread chapter 4 before Friday.', 75),
          ] },
        { id: 1009, title: 'ideas', vis: 'private', hours: 100, desc: '',
          blocks: [text('A phone that only does the few things I actually use.', 100),
                   text('Collect first, sort later.', 130)] },
        { id: 1010, title: 'acronym morphs', vis: 'closed', hours: 400, desc: '',
          blocks: M.map((p, i) => image(p, null, 400 + i)) },
        { id: 1011, title: 'weekend trip', vis: 'private', hours: 140, desc: '', blocks: [] },
        { id: 1012, title: 'typefaces', vis: 'public', hours: 170, desc: '', blocks: [] },
        { id: 1013, title: 'sound walks', vis: 'private', hours: 200, desc: '', blocks: [] },
        { id: 1014, title: 'recipes', vis: 'private', hours: 260, desc: '', blocks: [] },
    ];

    // One page of the account's channels, as /v3/users/<id>/contents gives them.
    write('channels.json', { meta: { total_count: channels.length, has_more_pages: false },
        data: channels.map((c) => ({ id: c.id, type: 'Channel', slug: 'c' + c.id, title: c.title,
            visibility: c.vis, updated_at: ago(c.hours), counts: { contents: c.blocks.length } })) });
    write('me.json', { id: 42, type: 'User', name: 'Mira Keller' });

    for (const c of channels) {
        const per = 24;
        const pages = Math.max(1, Math.ceil(c.blocks.length / per));
        for (let p = 1; p <= pages; p++) {
            const slice = c.blocks.slice((p - 1) * per, p * per);
            write(`c${c.id}-p${p}.json`, { meta: { total_count: c.blocks.length, has_more_pages: p < pages },
                data: slice.map((b, i) => ({ ...b, connection: { id: 50000 + b.id } })) });
        }
        write(`c${c.id}.json`, { id: c.id, type: 'Channel', title: c.title, visibility: c.vis,
            owner: { name: 'Mira Keller' }, description: c.desc ? { plain: c.desc } : null,
            counts: { blocks: c.blocks.length, channels: 0, collaborators: c.vis === 'public' ? 3 : 1 },
            created_at: '2025-03-14T09:12:00Z', updated_at: ago(c.hours) });
    }
    // What a search for a word finds, and the channels others follow.
    const found = channels[2].blocks.slice(0, 10).concat(channels[0].blocks.slice(0, 2));
    write('search.json', { meta: { total_count: found.length, has_more_pages: false },
        data: found.map((b) => ({ ...b, connection: { id: 60000 + b.id } })) });
    write('network.json', { meta: {}, data: [
        { id: 2001, type: 'Channel', title: 'type specimens', visibility: 'public', can: { add_to: false } },
        { id: 2002, type: 'Channel', title: 'brutalist web', visibility: 'public', can: { add_to: false } },
        { id: 2003, type: 'Channel', title: 'quiet interfaces', visibility: 'public', can: { add_to: true } },
        { id: 2004, type: 'Channel', title: 'field recordings', visibility: 'public', can: { add_to: true } },
        { id: 2005, type: 'Channel', title: 'small objects', visibility: 'public', can: { add_to: false } },
    ] });
    // The channels a block is in.
    write('connections.json', { meta: { total_count: 3, has_more_pages: false }, data: [
        { id: 1001, type: 'Channel', title: 'moodboard: spring', visibility: 'private', counts: { contents: 12 } },
        { id: 1003, type: 'Channel', title: 'posters', visibility: 'public', counts: { contents: 29 } },
        { id: 2003, type: 'Channel', title: 'quiet interfaces', visibility: 'public', counts: { contents: 214 } },
    ] });

    // A photo for the camera, and pictures for the phone's gallery.
    const photos = S.slice(0, 9);
    for (let i = 0; i < photos.length; i++) {
        const p = photos[i];
        const big = path.join(dir, p.key + '-l.jpg');
        fs.copyFileSync(big, path.join(dir, `photo${i}.jpg`));
    }
    // A camera shot at 320x240.
    execFileSync('ffmpeg', ['-y', '-loglevel', 'error', '-i', path.join(dir, S[2].key + '-l.jpg'), '-vf',
        'scale=320:240:force_original_aspect_ratio=increase,crop=320:240', '-q:v', '3', path.join(dir, 'camera.jpg')]);
    // The files a JAR lists, since a MIDlet cannot list its own resources.
    write('files.txt', fs.readdirSync(dir).filter((f) => f.startsWith('photo')).join('\n'));
    console.log('ok', Object.keys(images).length, 'pictures');
})().catch((e) => { console.error(e); process.exit(1); });
