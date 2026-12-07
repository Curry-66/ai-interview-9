// PNG 读写 + 水印修补：右下角的 "AI生成 WORKBUDDY" 白色水印压在暗色木纹上。
// 做法：把水印矩形区域用同一片区域上方的干净像素做垂直镜像覆盖，
// 木纹是横向纹理，垂直镜像后接缝不可见。
import fs from 'node:fs';
import zlib from 'node:zlib';

const file = process.argv[2];
const out = process.argv[3];

const buf = fs.readFileSync(file);
const width = buf.readUInt32BE(16);
const height = buf.readUInt32BE(20);
const colorType = buf[25];
const channels = colorType === 6 ? 4 : colorType === 2 ? 3 : 1;

// 收集 IDAT
let off = 8;
const idat = [];
while (off < buf.length) {
  const len = buf.readUInt32BE(off);
  const type = buf.toString('ascii', off + 4, off + 8);
  if (type === 'IDAT') idat.push(buf.subarray(off + 8, off + 8 + len));
  if (type === 'IEND') break;
  off += 12 + len;
}

// 解码（逐行 filter）
const raw = zlib.inflateSync(Buffer.concat(idat));
const stride = width * channels;
const px = Buffer.alloc(height * stride);
let pos = 0;
for (let y = 0; y < height; y++) {
  const ft = raw[pos++];
  const line = raw.subarray(pos, pos + stride);
  pos += stride;
  const cur = px.subarray(y * stride, (y + 1) * stride);
  const prev = y > 0 ? px.subarray((y - 1) * stride, y * stride) : Buffer.alloc(stride);
  for (let i = 0; i < stride; i++) {
    const a = i >= channels ? cur[i - channels] : 0;
    const b = prev[i];
    const c = i >= channels ? prev[i - channels] : 0;
    let v = line[i];
    if (ft === 1) v += a;
    else if (ft === 2) v += b;
    else if (ft === 3) v += (a + b) >> 1;
    else if (ft === 4) {
      const p = a + b - c;
      const pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
      v += (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
    }
    cur[i] = v & 255;
  }
}

// 定位水印：右下角区域的亮像素簇
const get = (x, y) => {
  const i = y * stride + x * channels;
  return [px[i], px[i + 1], px[i + 2]];
};
let minX = 1e9, maxX = -1, minY = 1e9, maxY = -1;
for (let y = Math.floor(height * 0.93); y < height; y++) {
  for (let x = Math.floor(width * 0.85); x < width; x++) {
    const p = get(x, y);
    // 水印文字是中性偏亮的白/灰，明显高于周围木纹
    if (p[0] > 110 && p[1] > 110 && p[2] > 110) {
      if (x < minX) minX = x; if (x > maxX) maxX = x;
      if (y < minY) minY = y; if (y > maxY) maxY = y;
    }
  }
}
if (minX > maxX) { minX = width - 90; maxX = width - 1; minY = height - 74; maxY = height - 1; }
console.log('水印 bbox:', { minX, maxX, minY, maxY }, '图:', width + 'x' + height);

// 修补：以水印区域上方 90px 处同样宽度的干净带做垂直镜像覆盖
const pad = 8;
const rx1 = Math.max(0, minX - pad);
const rx2 = Math.min(width - 1, maxX + pad);
const ry1 = Math.max(0, minY - pad);
const ry2 = Math.min(height - 1, maxY + pad);
const shift = 90; // 从上方取样带
console.log('修补区:', { rx1, rx2, ry1, ry2 }, '取样偏移:', shift);

for (let y = ry1; y <= ry2; y++) {
  const srcY = y - shift;
  if (srcY < 0) continue;
  for (let x = rx1; x <= rx2; x++) {
    const si = srcY * stride + x * channels;
    const di = y * stride + x * channels;
    px[di] = px[si]; px[di + 1] = px[si + 1]; px[di + 2] = px[si + 2];
    if (channels === 4) px[di + 3] = px[si + 3];
  }
}

// 重新编码
function crc32(b) {
  let c, table = [];
  for (let n = 0; n < 256; n++) {
    c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c >>> 0;
  }
  let crc = 0xffffffff;
  for (let i = 0; i < b.length; i++) crc = table[(crc ^ b[i]) & 0xff] ^ (crc >>> 8);
  return (crc ^ 0xffffffff) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
const ihdr = Buffer.alloc(13);
ihdr.writeUInt32BE(width, 0); ihdr.writeUInt32BE(height, 4);
ihdr[8] = 8; ihdr[9] = colorType; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
// 每行前置 filter 字节 0
const outRaw = Buffer.alloc(height * (stride + 1));
for (let y = 0; y < height; y++) {
  outRaw[y * (stride + 1)] = 0;
  px.copy(outRaw, y * (stride + 1) + 1, y * stride, (y + 1) * stride);
}
const png = Buffer.concat([
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
  chunk('IHDR', ihdr),
  chunk('IDAT', zlib.deflateSync(outRaw, { level: 9 })),
  chunk('IEND', Buffer.alloc(0)),
]);
fs.writeFileSync(out, png);
console.log('已写出:', out, (png.length / 1024).toFixed(0) + 'KB');
