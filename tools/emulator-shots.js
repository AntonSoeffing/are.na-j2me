// Turns the screen pictures in an emulator test log into PNG files.
// usage: node emulator-shots.js <log> <output directory>
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const [log, out] = process.argv.slice(2);
const lines = fs.readFileSync(log, 'latin1').split(/\r?\n/);

function chunk(type, data) {
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    let crc = ~0;
    for (const byte of body) {
        crc ^= byte;
        for (let k = 0; k < 8; k++) crc = (crc >>> 1) ^ (0xedb88320 & -(crc & 1));
    }
    const framed = Buffer.alloc(body.length + 8);
    framed.writeUInt32BE(data.length, 0);
    body.copy(framed, 4);
    framed.writeUInt32BE(~crc >>> 0, body.length + 4);
    return framed;
}

function png(width, height, pixels) {
    const header = Buffer.alloc(13);
    header.writeUInt32BE(width, 0);
    header.writeUInt32BE(height, 4);
    header[8] = 8; // bits per channel
    header[9] = 2; // RGB
    return Buffer.concat([
        Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
        chunk('IHDR', header),
        chunk('IDAT', zlib.deflateSync(pixels)),
        chunk('IEND', Buffer.alloc(0)),
    ]);
}

for (let i = 0; i < lines.length; i++) {
    const shot = /^SHOT (\S+) (\d+) (\d+)$/.exec(lines[i]);
    if (!shot) continue;
    const [, name, w, h] = shot;
    const width = Number(w);
    const height = Number(h);
    // Each row starts with a filter byte of 0.
    const pixels = Buffer.alloc(height * (1 + width * 3));
    let rows = 0;
    while (rows < height && i + 1 < lines.length) {
        const line = lines[++i];
        if (!line.startsWith('ROW ')) continue;
        let p = rows * (1 + width * 3) + 1;
        for (const run of line.slice(4).split(' ')) {
            const [count, color] = run.split(':');
            const rgb = parseInt(color, 16);
            for (let n = 0; n < Number(count); n++) {
                pixels.writeUIntBE(rgb, p, 3);
                p += 3;
            }
        }
        rows++;
    }
    fs.writeFileSync(path.join(out, name + '.png'), png(width, height, pixels));
}
