// PNG 解码 → 降采样 → Paeth 重编码，输出压到 768 宽的优化版
import fs from 'node:fs';
import zlib from 'node:zlib';

const [, , inFile, outFile, targetW] = process.argv;
const buf = fs.readFileSync(inFile);
const W = buf.readUInt32BE(16), H = buf.readUInt32BE(20);
const ct = buf[25], ch = ct === 6 ? 4 : 3;

let off = 8; const idat = [];
while (off < buf.length) {
  const len = buf.readUInt32BE(off);
  const t = buf.toString('ascii', off + 4, off + 8);
  if (t === 'IDAT') idat.push(buf.subarray(off + 8, off + 8 + len));
  if (t === 'IEND') break;
  off += 12 + len;
}
const raw = zlib.inflateSync(Buffer.concat(idat));
const stride = W * ch, px = Buffer.alloc(H * stride);
let pos = 0;
for (let y = 0; y < H; y++) {
  const ft = raw[pos++]; const line = raw.subarray(pos, pos + stride); pos += stride;
  const cur = px.subarray(y * stride, (y + 1) * stride);
  const prev = y > 0 ? px.subarray((y - 1) * stride, y * stride) : Buffer.alloc(stride);
  for (let i = 0; i < stride; i++) {
    const a = i >= ch ? cur[i - ch] : 0, b = prev[i], c = i >= ch ? prev[i - ch] : 0;
    let v = line[i];
    if (ft === 1) v += a; else if (ft === 2) v += b; else if (ft === 3) v += (a + b) >> 1;
    else if (ft === 4) { const p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c); v += (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c); }
    cur[i] = v & 255;
  }
}

const NW = Number(targetW) || 768;
const NH = Math.round(H * NW / W);
const ratio = W / NW;
const stride2 = NW * ch, px2 = Buffer.alloc(NH * stride2);
for (let y = 0; y < NH; y++) for (let x = 0; x < NW; x++) {
  let r = 0, g = 0, b = 0, cnt = 0;
  for (let dy = 0; dy < ratio; dy++) for (let dx = 0; dx < ratio; dx++) {
    const sx = Math.min(W - 1, Math.floor(x * ratio) + dx);
    const sy = Math.min(H - 1, Math.floor(y * ratio) + dy);
    const i = sy * stride + sx * ch;
    r += px[i]; g += px[i + 1]; b += px[i + 2]; cnt++;
  }
  const o = y * stride2 + x * ch;
  px2[o] = Math.round(r / cnt); px2[o + 1] = Math.round(g / cnt); px2[o + 2] = Math.round(b / cnt);
  if (ch === 4) px2[o + 3] = 255;
}

function crc32(b) {
  let c, t = [];
  for (let n = 0; n < 256; n++) { c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; }
  let crc = 0xffffffff;
  for (let i = 0; i < b.length; i++) crc = t[(crc ^ b[i]) & 0xff] ^ (crc >>> 8);
  return (crc ^ 0xffffffff) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
const outRaw = Buffer.alloc(NH * (stride2 + 1));
for (let y = 0; y < NH; y++) {
  const o = y * (stride2 + 1); outRaw[o] = 4;
  const cur = px2.subarray(y * stride2, (y + 1) * stride2);
  const prev = y > 0 ? px2.subarray((y - 1) * stride2, y * stride2) : Buffer.alloc(stride2);
  for (let i = 0; i < stride2; i++) {
    const a = i >= ch ? cur[i - ch] : 0, b = prev[i], c = i >= ch ? prev[i - ch] : 0;
    const p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
    const pr = (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
    outRaw[o + 1 + i] = (cur[i] - pr) & 255;
  }
}
const ihdr = Buffer.alloc(13);
ihdr.writeUInt32BE(NW, 0); ihdr.writeUInt32BE(NH, 4);
ihdr[8] = 8; ihdr[9] = ct; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
const png = Buffer.concat([
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
  chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(outRaw, { level: 9 })), chunk('IEND', Buffer.alloc(0)),
]);
fs.writeFileSync(outFile, png);
console.log('输出:', NW + 'x' + NH, (png.length / 1024).toFixed(0) + 'KB');
