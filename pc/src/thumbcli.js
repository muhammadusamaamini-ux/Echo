// Run by File Explorer's Echo preview (Echo.exe as Node): HEIC photo → a small BMP picture.
// thumbcli.js <photo.heic> <out.bmp> <size>
const fs = require('fs');
(async () => {
  const [src, out, sizeArg] = process.argv.slice(2);
  const size = Math.max(32, Math.min(1024, parseInt(sizeArg, 10) || 256));
  const decode = require('heic-decode');
  const { width: w, height: h, data } = await decode({ buffer: fs.readFileSync(src) });
  const px = data instanceof ArrayBuffer ? new Uint8Array(data) : data;
  const k = Math.min(1, size / Math.max(w, h));
  const W = Math.max(1, Math.round(w * k)), H = Math.max(1, Math.round(h * k));
  const row = (W * 3 + 3) & ~3;
  const bmp = Buffer.alloc(54 + row * H);
  bmp.write('BM', 0); bmp.writeUInt32LE(bmp.length, 2); bmp.writeUInt32LE(54, 10);
  bmp.writeUInt32LE(40, 14); bmp.writeInt32LE(W, 18); bmp.writeInt32LE(H, 22); bmp.writeUInt16LE(1, 26); bmp.writeUInt16LE(24, 28);
  bmp.writeUInt32LE(row * H, 34);
  // each small pixel is the average of the block of big pixels it covers
  for (let y = 0; y < H; y++) {
    const y0 = Math.floor(y / k), y1 = Math.max(y0 + 1, Math.min(h, Math.floor((y + 1) / k)));
    const o = 54 + (H - 1 - y) * row;
    for (let x = 0; x < W; x++) {
      const x0 = Math.floor(x / k), x1 = Math.max(x0 + 1, Math.min(w, Math.floor((x + 1) / k)));
      let r = 0, g = 0, b = 0, n = 0;
      const sy = Math.max(1, Math.floor((y1 - y0) / 4)), sx = Math.max(1, Math.floor((x1 - x0) / 4)); // sample a few, it's a thumbnail
      for (let yy = y0; yy < y1; yy += sy) for (let xx = x0; xx < x1; xx += sx) { const i = (yy * w + xx) * 4; r += px[i]; g += px[i + 1]; b += px[i + 2]; n++; }
      bmp[o + x * 3] = b / n; bmp[o + x * 3 + 1] = g / n; bmp[o + x * 3 + 2] = r / n;
    }
  }
  fs.writeFileSync(out, bmp);
})().then(() => process.exit(0), () => process.exit(1));
