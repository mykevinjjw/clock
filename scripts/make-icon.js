// 產生 build/icon.png（256x256 鬧鐘圖示），不依賴任何套件
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const S = 256;
const px = new Uint8Array(S * S * 4);

function blend(x, y, r, g, b, a) {
  if (x < 0 || y < 0 || x >= S || y >= S || a <= 0) return;
  const i = (y * S + x) * 4;
  const da = px[i + 3] / 255, sa = Math.min(a, 1);
  const oa = sa + da * (1 - sa);
  for (const [k, c] of [[0, r], [1, g], [2, b]]) {
    px[i + k] = Math.round((c * sa + px[i + k] * da * (1 - sa)) / (oa || 1));
  }
  px[i + 3] = Math.round(oa * 255);
}
// 以距離函式畫形狀，邊緣做抗鋸齒
function shape(dist, color) {
  for (let y = 0; y < S; y++) for (let x = 0; x < S; x++) {
    const d = dist(x + 0.5, y + 0.5);
    blend(x, y, ...color, Math.max(0, Math.min(1, 0.5 - d)));
  }
}
const circle = (cx, cy, r) => (x, y) => Math.hypot(x - cx, y - cy) - r;
const segment = (ax, ay, bx, by, w) => (x, y) => {
  const dx = bx - ax, dy = by - ay;
  const t = Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)));
  return Math.hypot(x - ax - t * dx, y - ay - t * dy) - w / 2;
};

const blue = [79, 156, 255], dark = [26, 29, 36], white = [232, 234, 237];
const cx = 128, cy = 140;

shape(circle(62, 58, 30), blue);            // 左鈴
shape(circle(194, 58, 30), blue);           // 右鈴
shape(segment(80, 210, 62, 238, 14), blue); // 左腳
shape(segment(176, 210, 194, 238, 14), blue);
shape(circle(cx, cy, 98), blue);            // 外框
shape(circle(cx, cy, 82), dark);            // 錶面
for (let h = 0; h < 12; h++) {              // 刻度
  const a = (h / 12) * Math.PI * 2;
  const r1 = h % 3 === 0 ? 60 : 66, r2 = 74;
  shape(segment(cx + Math.sin(a) * r1, cy - Math.cos(a) * r1, cx + Math.sin(a) * r2, cy - Math.cos(a) * r2, h % 3 === 0 ? 8 : 5), white);
}
shape(segment(cx, cy, cx, cy - 52, 11), white);      // 分針
shape(segment(cx, cy, cx + 36, cy + 14, 11), white); // 時針
shape(circle(cx, cy, 9), blue);

// 編碼 PNG
function crc32(buf) {
  let c, crc = 0xffffffff;
  for (const b of buf) {
    c = (crc ^ b) & 0xff;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    crc = (crc >>> 8) ^ c;
  }
  return (crc ^ 0xffffffff) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
const raw = Buffer.alloc((S * 4 + 1) * S);
for (let y = 0; y < S; y++) {
  raw[y * (S * 4 + 1)] = 0;
  Buffer.from(px.buffer, y * S * 4, S * 4).copy(raw, y * (S * 4 + 1) + 1);
}
const ihdr = Buffer.alloc(13);
ihdr.writeUInt32BE(S, 0); ihdr.writeUInt32BE(S, 4);
ihdr[8] = 8; ihdr[9] = 6; // 8-bit RGBA
const png = Buffer.concat([
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
  chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0)),
]);
const out = path.join(__dirname, '..', 'build', 'icon.png');
fs.mkdirSync(path.dirname(out), { recursive: true });
fs.writeFileSync(out, png);
console.log('wrote', out);

// ---- 產生 icon.ico（內含 256/64/32/16 四種尺寸的 PNG）----
function downsample(src, from, to) {
  const k = from / to, out = new Uint8Array(to * to * 4);
  for (let y = 0; y < to; y++) for (let x = 0; x < to; x++) {
    let r = 0, g = 0, b = 0, a = 0;
    for (let yy = 0; yy < k; yy++) for (let xx = 0; xx < k; xx++) {
      const i = ((y * k + yy) * from + (x * k + xx)) * 4, al = src[i + 3];
      r += src[i] * al; g += src[i + 1] * al; b += src[i + 2] * al; a += al;
    }
    const o = (y * to + x) * 4;
    out[o] = a ? Math.round(r / a) : 0; out[o + 1] = a ? Math.round(g / a) : 0; out[o + 2] = a ? Math.round(b / a) : 0;
    out[o + 3] = Math.round(a / (k * k));
  }
  return out;
}
function encodePng(pixels, size) {
  const raw = Buffer.alloc((size * 4 + 1) * size);
  for (let y = 0; y < size; y++) Buffer.from(pixels.buffer, pixels.byteOffset + y * size * 4, size * 4).copy(raw, y * (size * 4 + 1) + 1);
  const hdr = Buffer.alloc(13);
  hdr.writeUInt32BE(size, 0); hdr.writeUInt32BE(size, 4); hdr[8] = 8; hdr[9] = 6;
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', hdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}
const sizes = [256, 64, 32, 16];
const pngs = sizes.map(s => encodePng(s === S ? px : downsample(px, S, s), s));
const dir = Buffer.alloc(6); dir.writeUInt16LE(0, 0); dir.writeUInt16LE(1, 2); dir.writeUInt16LE(sizes.length, 4);
let offset = 6 + 16 * sizes.length;
const entries = sizes.map((s, i) => {
  const e = Buffer.alloc(16);
  e[0] = s === 256 ? 0 : s; e[1] = s === 256 ? 0 : s; e.writeUInt16LE(1, 4); e.writeUInt16LE(32, 6);
  e.writeUInt32LE(pngs[i].length, 8); e.writeUInt32LE(offset, 12); offset += pngs[i].length;
  return e;
});
const icoPath = path.join(__dirname, '..', 'build', 'icon.ico');
fs.writeFileSync(icoPath, Buffer.concat([dir, ...entries, ...pngs]));
console.log('wrote', icoPath);
