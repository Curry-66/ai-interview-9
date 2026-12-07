// 通用 PNG 解码 + 亮度分析
import fs from 'node:fs';
import zlib from 'node:zlib';

export function decodePNG(file) {
  const buf = fs.readFileSync(file);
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
  return { W, H, ch, px };
}

export function lum(img, x, y) {
  const i = (y * img.W + x) * img.ch;
  return 0.2126 * img.px[i] + 0.7152 * img.px[i + 1] + 0.0722 * img.px[i + 2];
}

// 每 rowStep 行输出一次：该行内最亮像素的 x、亮度，以及平均亮度
export function rowProfile(img, x0, x1, y0, y1, rowStep = 1) {
  const out = [];
  for (let y = y0; y < y1; y += rowStep) {
    let maxL = -1, maxX = -1, sum = 0, n = 0;
    for (let x = x0; x < x1; x++) {
      const L = lum(img, x, y);
      sum += L; n++;
      if (L > maxL) { maxL = L; maxX = x; }
    }
    out.push({ y, maxL: Math.round(maxL), maxX, avgL: Math.round(sum / n) });
  }
  return out;
}

export function colProfile(img, x0, x1, y0, y1, colStep = 1) {
  const out = [];
  for (let x = x0; x < x1; x += colStep) {
    let maxL = -1, maxY = -1, sum = 0, n = 0;
    for (let y = y0; y < y1; y++) {
      const L = lum(img, x, y);
      sum += L; n++;
      if (L > maxL) { maxL = L; maxY = y; }
    }
    out.push({ x, maxL: Math.round(maxL), maxY, avgL: Math.round(sum / n) });
  }
  return out;
}

// 全图最亮的 N 个像素（带最小间距去重）
export function topBright(img, N = 15, minDist = 20) {
  const cand = [];
  for (let y = 0; y < img.H; y += 2) for (let x = 0; x < img.W; x += 2) {
    cand.push({ x, y, L: lum(img, x, y) });
  }
  cand.sort((a, b) => b.L - a.L);
  const picked = [];
  for (const c of cand) {
    if (picked.every(p => Math.abs(p.x - c.x) > minDist || Math.abs(p.y - c.y) > minDist)) {
      picked.push(c);
      if (picked.length >= N) break;
    }
  }
  return picked;
}

if (process.argv[2] === 'top') {
  const img = decodePNG(process.argv[3]);
  console.log('size', img.W, img.H);
  console.log('top bright:', JSON.stringify(topBright(img, Number(process.argv[4]) || 12)));
}
