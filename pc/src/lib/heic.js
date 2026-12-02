// iPhone photos (.heic / .heif): Windows and Chromium can't show them, so Echo turns them into a JPG copy
// (kept in Echo's own folder; the original is never changed). Uses libheif compiled to WebAssembly, so it
// works without the "HEIF Image Extensions" from the Microsoft Store.
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const isHeic = (p) => /\.(heic|heif)$/i.test(p || '');
let decode = null;
const busy = new Map();

/** RGBA pixels → a JPG file, using Electron's own image tools. */
function writeJpeg(nativeImage, rgba, w, h, out, maxSide) {
  const bgra = Buffer.alloc(w * h * 4);
  for (let i = 0; i < w * h * 4; i += 4) { bgra[i] = rgba[i + 2]; bgra[i + 1] = rgba[i + 1]; bgra[i + 2] = rgba[i]; bgra[i + 3] = 255; }
  let img = nativeImage.createFromBitmap(bgra, { width: w, height: h });
  if (maxSide && Math.max(w, h) > maxSide) { const k = maxSide / Math.max(w, h); img = img.resize({ width: Math.round(w * k), height: Math.round(h * k), quality: 'good' }); }
  fs.writeFileSync(out, img.toJPEG(90));
}

/** The JPG copy of a HEIC photo (made once, then reused). Returns its path, or null if it can't be read. */
async function toJpeg(p, cacheDir, nativeImage) {
  let st;
  try { st = fs.statSync(p); } catch (e) { return null; }
  fs.mkdirSync(cacheDir, { recursive: true });
  const out = path.join(cacheDir, crypto.createHash('md5').update(p + '|' + st.mtimeMs + '|' + st.size).digest('hex') + '.jpg');
  if (fs.existsSync(out)) return out;
  if (busy.has(out)) return busy.get(out);
  const job = (async () => {
    try {
      if (!decode) decode = require('heic-decode');
      const buffer = await fs.promises.readFile(p); // a OneDrive "online only" file downloads here
      const { width, height, data } = await decode({ buffer });
      writeJpeg(nativeImage, data instanceof ArrayBuffer ? new Uint8Array(data) : data, width, height, out, 0);
      return out;
    } catch (e) { return null; } finally { busy.delete(out); }
  })();
  busy.set(out, job);
  return job;
}

module.exports = { isHeic, toJpeg };
