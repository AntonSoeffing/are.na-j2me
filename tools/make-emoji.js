// Makes the app's emoji pictures from the Twemoji set (graphics CC-BY 4.0, see
// res/emoji/LICENSE.txt). Run it again only to change the set.
//
// usage: node make-emoji.js <Twemoji's assets/72x72 folder> <output folder>
//
// Out come sheets of 16 x 16 pictures, 256 to a sheet (0.png, 1.png, ...), and
// index.bin: a count and then that many ascending keys, one for each picture in
// sheet order. A key is a code point, or for a flag FLAGS plus the two letters.
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const SIZE = 16;
const COLUMNS = 16;
const PER_SHEET = COLUMNS * COLUMNS;
const FLAGS = 0x200000;
const LETTER_A = 0x1f1e6;

const [input, output] = process.argv.slice(2);

// The key of a file, or null for one that is left out: sequences other than
// flags, skin tones, and the signs phones have in their own fonts.
function keyOf(name) {
    const points = name.replace(/\.png$/, '').split('-').map((p) => parseInt(p, 16));
    const letter = (p) => p >= LETTER_A && p < LETTER_A + 26;
    if (points.length === 2 && points.every(letter)) {
        return FLAGS + (points[0] - LETTER_A) * 26 + (points[1] - LETTER_A);
    }
    if (points.length !== 1 || points[0] < 0x2300
            || (points[0] >= 0x1f3fb && points[0] <= 0x1f3ff)) {
        return null;
    }
    return points[0];
}

// An 8-bit PNG with a palette or in colour, as RGBA.
function readPng(file) {
    const data = fs.readFileSync(file);
    let at = 8;
    let width, height, depth, type;
    let palette, alphas;
    const packed = [];
    while (at < data.length) {
        const length = data.readUInt32BE(at);
        const name = data.toString('ascii', at + 4, at + 8);
        const body = data.subarray(at + 8, at + 8 + length);
        if (name === 'IHDR') {
            width = body.readUInt32BE(0);
            height = body.readUInt32BE(4);
            depth = body[8];
            type = body[9];
            if (body[12] !== 0) throw new Error('interlaced: ' + file);
        } else if (name === 'PLTE') {
            palette = body;
        } else if (name === 'tRNS') {
            alphas = body;
        } else if (name === 'IDAT') {
            packed.push(body);
        }
        at += 12 + length;
    }
    const channels = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 }[type];
    if (depth !== 8 && type !== 3 && type !== 0) throw new Error('depth ' + depth + ': ' + file);
    const stride = Math.ceil(width * channels * depth / 8);
    const step = Math.max(1, channels * depth / 8);
    const raw = zlib.inflateSync(Buffer.concat(packed));
    const rows = Buffer.alloc(stride * height);
    for (let y = 0; y < height; y++) {
        const filter = raw[y * (stride + 1)];
        for (let i = 0; i < stride; i++) {
            const value = raw[y * (stride + 1) + 1 + i];
            const left = i >= step ? rows[y * stride + i - step] : 0;
            const up = y > 0 ? rows[(y - 1) * stride + i] : 0;
            const corner = y > 0 && i >= step ? rows[(y - 1) * stride + i - step] : 0;
            let guess = 0;
            if (filter === 1) guess = left;
            else if (filter === 2) guess = up;
            else if (filter === 3) guess = (left + up) >> 1;
            else if (filter === 4) {
                const p = left + up - corner;
                const a = Math.abs(p - left), b = Math.abs(p - up), c = Math.abs(p - corner);
                guess = a <= b && a <= c ? left : b <= c ? up : corner;
            }
            rows[y * stride + i] = (value + guess) & 255;
        }
    }
    const rgba = Buffer.alloc(width * height * 4);
    for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
            const out = (y * width + x) * 4;
            if (type === 3 || type === 0) {
                const bit = x * depth;
                const v = (rows[y * stride + (bit >> 3)] >> (8 - depth - (bit & 7))) & ((1 << depth) - 1);
                if (type === 3) {
                    palette.copy(rgba, out, v * 3, v * 3 + 3);
                    rgba[out + 3] = alphas && v < alphas.length ? alphas[v] : 255;
                } else {
                    rgba.fill(Math.round(v * 255 / ((1 << depth) - 1)), out, out + 3);
                    rgba[out + 3] = 255;
                }
            } else {
                const from = y * stride + x * channels;
                const grey = type === 4;
                for (let c = 0; c < 3; c++) rgba[out + c] = rows[from + (grey ? 0 : c)];
                rgba[out + 3] = type === 6 ? rows[from + 3] : type === 4 ? rows[from + 1] : 255;
            }
        }
    }
    return { width, height, rgba };
}

// Shrinks to SIZE by averaging areas. Pixels hardly there become wholly
// see-through (null); the rest are [red, green, blue, alpha].
function shrink(image) {
    const out = [];
    const sx = image.width / SIZE, sy = image.height / SIZE;
    for (let y = 0; y < SIZE; y++) {
        for (let x = 0; x < SIZE; x++) {
            const sum = [0, 0, 0, 0];
            for (let v = Math.floor(y * sy); v < Math.ceil((y + 1) * sy); v++) {
                const h = Math.min(v + 1, (y + 1) * sy) - Math.max(v, y * sy);
                for (let u = Math.floor(x * sx); u < Math.ceil((x + 1) * sx); u++) {
                    const area = h * (Math.min(u + 1, (x + 1) * sx) - Math.max(u, x * sx));
                    const i = (v * image.width + u) * 4;
                    const a = image.rgba[i + 3] / 255 * area;
                    for (let c = 0; c < 3; c++) sum[c] += image.rgba[i + c] * a;
                    sum[3] += a;
                }
            }
            const alpha = sum[3] / (sx * sy);
            out.push(alpha < 0.06 ? null
                : [0, 1, 2].map((c) => Math.round(sum[c] / sum[3])).concat(
                    alpha > 0.94 ? 255 : Math.round(alpha * 255)));
        }
    }
    return out;
}

// A palette of at most `most` colours with alpha for these, by splitting the
// widest box.
function medianCut(pixels, most) {
    let boxes = [pixels];
    const spread = (box) => {
        let best = [0, 0];
        for (let c = 0; c < 4; c++) {
            let low = 255, high = 0;
            for (const p of box) {
                if (p[c] < low) low = p[c];
                if (p[c] > high) high = p[c];
            }
            if (high - low > best[0]) best = [high - low, c];
        }
        return best;
    };
    let spreads = [spread(pixels)];
    while (boxes.length < most) {
        let pick = -1, score = 0;
        boxes.forEach((box, i) => {
            const s = spreads[i][0] * Math.sqrt(box.length);
            if (s > score) {
                score = s;
                pick = i;
            }
        });
        if (pick < 0) break;
        const c = spreads[pick][1];
        const sorted = boxes[pick].slice().sort((a, b) => a[c] - b[c]);
        let middle = sorted.length >> 1;
        while (middle < sorted.length - 1 && sorted[middle][c] === sorted[0][c]) middle++;
        const halves = [sorted.slice(0, middle), sorted.slice(middle)];
        boxes.splice(pick, 1, ...halves);
        spreads.splice(pick, 1, ...halves.map(spread));
    }
    return boxes.map((box) => [0, 1, 2, 3].map(
        (c) => Math.round(box.reduce((s, p) => s + p[c], 0) / box.length)));
}

function chunk(type, data) {
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const framed = Buffer.alloc(body.length + 8);
    framed.writeUInt32BE(data.length, 0);
    body.copy(framed, 4);
    framed.writeUInt32BE(zlib.crc32(body) >>> 0, body.length + 4);
    return framed;
}

function sheet(pictures) {
    const width = COLUMNS * SIZE;
    const height = Math.ceil(pictures.length / COLUMNS) * SIZE;
    const palette = medianCut(pictures.flat().filter((p) => p), 255);
    const nearest = new Map();
    const index = (p) => {
        const key = ((p[0] << 16) | (p[1] << 8) | p[2]) * 256 + p[3];
        if (!nearest.has(key)) {
            let best = 0, distance = Infinity;
            palette.forEach((q, i) => {
                const d = 3 * (p[0] - q[0]) ** 2 + 4 * (p[1] - q[1]) ** 2 + 2 * (p[2] - q[2]) ** 2
                    + 6 * (p[3] - q[3]) ** 2;
                if (d < distance) {
                    distance = d;
                    best = i;
                }
            });
            nearest.set(key, best + 1);
        }
        return nearest.get(key);
    };
    // Each row starts with a filter byte of 0. Entry 0 of the palette is see-through.
    const rows = Buffer.alloc(height * (width + 1));
    pictures.forEach((pixels, n) => {
        pixels.forEach((p, i) => {
            const x = (n % COLUMNS) * SIZE + (i % SIZE);
            const y = Math.floor(n / COLUMNS) * SIZE + Math.floor(i / SIZE);
            rows[y * (width + 1) + 1 + x] = p ? index(p) : 0;
        });
    });
    const header = Buffer.alloc(13);
    header.writeUInt32BE(width, 0);
    header.writeUInt32BE(height, 4);
    header[8] = 8;
    header[9] = 3;
    return Buffer.concat([
        Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
        chunk('IHDR', header),
        chunk('PLTE', Buffer.from([[255, 255, 255], ...palette.map((q) => q.slice(0, 3))].flat())),
        chunk('tRNS', Buffer.from([0, ...palette.map((q) => q[3])])),
        chunk('IDAT', zlib.deflateSync(rows, { level: 9 })),
        chunk('IEND', Buffer.alloc(0)),
    ]);
}

const chosen = fs.readdirSync(input).filter((n) => n.endsWith('.png'))
    .map((name) => ({ name, key: keyOf(name) }))
    .filter((e) => e.key !== null)
    .sort((a, b) => a.key - b.key);
fs.mkdirSync(output, { recursive: true });
const index = Buffer.alloc(4 + 4 * chosen.length);
index.writeInt32BE(chosen.length, 0);
chosen.forEach((e, i) => index.writeInt32BE(e.key, 4 + 4 * i));
fs.writeFileSync(path.join(output, 'index.bin'), index);
let bytes = index.length;
for (let first = 0; first < chosen.length; first += PER_SHEET) {
    const png = sheet(chosen.slice(first, first + PER_SHEET)
        .map((e) => shrink(readPng(path.join(input, e.name)))));
    fs.writeFileSync(path.join(output, first / PER_SHEET + '.png'), png);
    bytes += png.length;
}
console.log(chosen.length + ' pictures, ' + Math.ceil(bytes / 1024) + ' KB');
