/* Turns a design into an installable, signed watch face APK, entirely on the phone.
   The blank template already holds the fonts and named image slots; this swaps the files in. */
const u8 = b => Uint8Array.from(atob(b), c => c.charCodeAt(0));
const cat = (...a) => { const o = new Uint8Array(a.reduce((s, x) => s + x.length, 0)); let p = 0; for (const x of a) { o.set(x, p); p += x.length; } return o; };
const le = (v, n) => { const o = new Uint8Array(n); for (let i = 0; i < n; i++) { o[i] = v % 256; v = Math.floor(v / 256); } return o; };
const CRC = (() => { const t = new Uint32Array(256); for (let i = 0; i < 256; i++) { let c = i; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; t[i] = c; } return d => { let c = ~0; for (let i = 0; i < d.length; i++) c = t[(c ^ d[i]) & 255] ^ (c >>> 8); return ~c >>> 0; }; })();
function unzipStored(b) {
  const v = new DataView(b.buffer, b.byteOffset, b.length); let e = b.length - 22; while (v.getUint32(e, true) !== 0x06054b50) e--;
  let p = v.getUint32(e + 16, true); const out = [], td = new TextDecoder();
  for (let i = v.getUint16(e + 10, true); i > 0; i--) { const n = v.getUint16(p + 28, true), size = v.getUint32(p + 24, true), at = v.getUint32(p + 42, true), s = at + 30 + v.getUint16(at + 26, true) + v.getUint16(at + 28, true); out.push({ name: td.decode(b.subarray(p + 46, p + 46 + n)), data: b.slice(s, s + size) }); p += 46 + n + v.getUint16(p + 30, true) + v.getUint16(p + 32, true); }
  return out;
}
/* smaller by half or more for text and fonts; null where this phone can't, and the file then goes as it is */
const squeeze = async d => { try { return new Uint8Array(await new Response(new Blob([d]).stream().pipeThrough(new CompressionStream('deflate-raw'))).arrayBuffer()); } catch { return null; } };
function zipStored(files) {                 // every file that isn't squeezed is 4-byte aligned, as Android requires
  const te = new TextEncoder(), body = [], dir = []; let at = 0;
  for (const f of files) {
    const n = te.encode(f.name), small = f.small && f.small.length < f.data.length ? f.small : null, out = small || f.data, pad = small ? 0 : (4 - (at + 30 + n.length) % 4) % 4, meta = cat(le(small ? 20 : 10, 2), le(0, 2), le(small ? 8 : 0, 2), le(0, 2), le(33, 2), le(CRC(f.data), 4), le(out.length, 4), le(f.data.length, 4), le(n.length, 2));
    body.push(le(0x04034b50, 4), meta, le(pad, 2), n, new Uint8Array(pad), out); dir.push(cat(le(0x02014b50, 4), le(20, 2), meta, le(0, 2), le(0, 2), le(0, 2), le(0, 2), le(0, 4), le(at, 4), n)); at += 30 + n.length + pad + out.length;
  }
  const cd = cat(...dir); return { body: cat(...body), cd, end: cat(le(0x06054b50, 4), le(0, 4), le(files.length, 2), le(files.length, 2), le(cd.length, 4), le(at, 4), le(0, 2)) };
}
async function signV2({ body, cd, end }, keys) {
  const sha = async d => new Uint8Array(await crypto.subtle.digest('SHA-256', d)), pre = (...a) => cat(...a.flatMap(x => [le(x.length, 4), x])), chunks = [];
  for (const s of [body, cd, end]) for (let i = 0; i < s.length; i += 1048576) { const c = s.subarray(i, i + 1048576); chunks.push(await sha(cat([0xa5], le(c.length, 4), c))); }
  const digest = await sha(cat([0x5a], le(chunks.length, 4), ...chunks)), alg = le(0x0103, 4), cert = u8(keys.cert);
  const signed = pre(pre(cat(alg, pre(digest))), pre(cert), new Uint8Array(0)), key = await crypto.subtle.importKey('pkcs8', u8(keys.key), { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const sig = new Uint8Array(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, signed)), v2 = pre(pre(pre(signed, pre(cat(alg, pre(sig))), u8(keys.pub)))), pair = cat(le(v2.length + 4, 8), le(0x7109871a, 4), v2), size = le(pair.length + 24, 8), block = cat(size, pair, size, new TextEncoder().encode('APK Sig Block 42'));
  const tail = end.slice(); tail.set(le(body.length + block.length, 4), 16); return cat(body, block, cd, tail);
}
/* A picture as WebP: exact if that is about as small, otherwise very slightly lossy. */
const webp = (cv, q) => new Promise((ok, no) => cv.toBlob(b => b?.type === 'image/webp' ? b.arrayBuffer().then(a => ok(new Uint8Array(a))) : no(Error('Image could not be made')), 'image/webp', q));
const webpBytes = async cv => { const [a, b] = await Promise.all([webp(cv, 1), webp(cv, .92)]); return a.length < 1500 || a.length <= b.length * 1.2 ? a : b; };
/* Every picture is made once per session: a change usually touches only a few of them */
const made = new Map(), keep = async (key, f) => { let v = made.get(key); if (!v) { v = f(); v.catch(() => made.delete(key)); if (made.size > 900) made.delete(made.keys().next().value); } else made.delete(key); made.set(key, v); return v; };
const artBytes = i => keep(['i', i.key, i.w, i.h, i.d].join('|'), () => webpBytes(raster(i)));
const layerBytes = u => /^data:image\/webp/.test(u) ? bytesOf(u) : keep('u' + u.length + u.slice(-160), async () => { const i = new Image(); i.src = u; await i.decode(); const c = canvas(i.width, i.height); c.getContext('2d').drawImage(i, 0, 0); return webpBytes(c); });      // faces saved by older versions hold PNGs
const urlOf = b => { let t = ''; for (let i = 0; i < b.length; i += 8192) t += String.fromCharCode(...b.subarray(i, i + 8192)); return 'data:image/webp;base64,' + btoa(t); };
/* Exactly what the watch gets for one face, kept so that the phone can go on showing that, whatever later versions of the app draw */
async function proofOf(design) { const c = compile(design), imgs = {}; for (const n in c.imgs) imgs[n] = urlOf(await artBytes(c.imgs[n])); return { xml: c.xml, imgs }; }
/* Writes the faces' names into the resource table's text pool, and points every unused slot at the one blank file. */
function rename(table, names, spare) {
  const v = new DataView(table.buffer, table.byteOffset, table.length), at = 12, hs = v.getUint16(at + 2, true), size = v.getUint32(at + 4, true), n = v.getUint32(at + 8, true), flags = v.getUint32(at + 16, true), start = at + v.getUint32(at + 20, true); if (!(flags & 256)) throw Error('Unexpected template');
  const td = new TextDecoder(), te = new TextEncoder(), len = (p) => table[p] & 128 ? [(table[p] & 127) << 8 | table[p + 1], p + 2] : [table[p], p + 1], put = x => x > 127 ? [128 | x >> 8, x & 255] : [x], offs = [], data = []; let q = 0;
  for (let i = 0; i < n; i++) { let p = start + v.getUint32(at + hs + i * 4, true), b; [, p] = len(p); [b, p] = len(p); let s = td.decode(table.subarray(p, p + b)); const m = /^~name(\d)~$/.exec(s); if (m) s = names[m[1]] || 'Face ' + (+m[1] + 1); s = spare.get(s) || s; const e = te.encode(s), r = Uint8Array.from([...put(s.length), ...put(e.length), ...e, 0]); offs.push(le(q, 4)); data.push(r); q += r.length; }
  const pad = new Uint8Array((4 - q % 4) % 4), pool = cat(table.subarray(at, at + hs), ...offs, ...data, pad), pv = new DataView(pool.buffer); pv.setUint32(4, pool.length, true); pv.setUint32(20, hs + n * 4, true); pv.setUint32(24, 0, true); if (pv.getUint32(12, true)) throw Error('Unexpected template');
  const out = cat(table.subarray(0, at), pool, table.subarray(at + size)); new DataView(out.buffer).setUint32(4, out.length, true); return out;
}
const bytesOf = u => u8(u.slice(u.indexOf(',') + 1));
/* set: [{ design, baked }], the first one is the face that shows */
const blank = {};                          // the empty template and the key are read once
async function buildApk(set, simple = false, base = '', safe = false) {      // safe: nothing squeezed or shared, in case a watch or the validator is picky
  const [tpl, keys] = await (blank[base] ||= Promise.all([fetch(base + 'template.apk').then(r => r.arrayBuffer()), fetch(base + 'signing.json').then(r => r.json())]).catch(e => { delete blank[base]; throw e; }));
  const make = v => compileSet(set.map(s => s.design), v), over = b => Object.keys(b.imgs).some(n => +n.slice(3) >= SLOTS); let built = make(simple); if (over(built)) built = make(true);      // very busy faces: leave out the on-watch choices
  const put = { preview: await webp(set[0].shot || await snapshot(set[0].design, set[0].baked, 320), .85) }, names = Object.keys(built.imgs), titles = [];
  if (over(built)) throw Error('These faces have too many parts. Remove a part or two and try again.');
  for (const [i, { design, baked }] of set.entries()) { put['bg' + i] = await layerBytes(baked.bg); put['aod' + i] = await layerBytes(baked.aod); if (baked.fg) put['fg' + i] = await layerBytes(baked.fg); let t = design.name || 'My face', k = 2; while (titles.includes(t)) t = `${design.name} ${k++}`; titles.push(t); }
  for (const n of names) put[n] = await artBytes(built.imgs[n]);
  const fonts = {}; for (const f of new Set(built.xml.match(/(?<=<Font family=")\w+/g))) fonts[f] = await keep('f' + f, async () => { const data = new Uint8Array(await (await fetch(`${base}fonts/${f}.ttf`)).arrayBuffer()); return { data, small: await squeeze(data) }; });
  const from = [...'f00000000'].flatMap(c => [c.charCodeAt(0), 0]), id = 'f' + Array.from(crypto.getRandomValues(new Uint8Array(4)), x => x.toString(16).padStart(2, '0')).join(''), to = [...id].flatMap(c => [c.charCodeAt(0), 0]);
  const all = unzipStored(new Uint8Array(tpl)), spare = new Map(), nameOf = f => f.name.split('/').pop().split('.')[0], blankOf = kind => all.find(f => f.name.startsWith(kind) && nameOf(f) === 'blank').name;
  for (const [kind, have] of [['res/drawable', put], ['res/font', fonts]]) for (const f of all) if (!safe && f.name.startsWith(kind) && !have[nameOf(f)] && nameOf(f) !== 'blank') spare.set(f.name, blankOf(kind));
  const files = await Promise.all(all.filter(f => !spare.has(f.name)).map(async f => {
    const k = nameOf(f); if (f.name.startsWith('res/drawable') && put[k]) return { name: f.name, data: put[k] }; if (f.name.startsWith('res/font') && fonts[k]) return { name: f.name, ...fonts[k] }; if (f.name === 'res/raw/watchface.xml') { const data = new TextEncoder().encode(built.xml); return { name: f.name, data, small: await squeeze(data) }; }
    if (f.name === 'AndroidManifest.xml' || f.name === 'resources.arsc') for (let i = 0; i + from.length <= f.data.length; i++) { let j = 0; while (j < from.length && f.data[i + j] === from[j]) j++; if (j === from.length) f.data.set(to, i); }
    return f.name === 'resources.arsc' ? { name: f.name, data: rename(f.data, titles, spare) } : f;
  }));
  if (safe) for (const f of files) delete f.small; return Object.assign(await signV2(zipStored(files), keys), { id });
}
/* A still picture of the face at 10:08 */
async function snapshot(design, layers, size = 300) {
  const host = document.createElement('div'), v = mount(host, compile(design), { ...layers, aod: '' }); v.tick(readings(new Date(), true), 0);
  const s = v.svg; s.setAttribute('width', size); s.setAttribute('height', size); s.setAttribute('xmlns', SVG); const used = [...new Set([...s.querySelectorAll('text')].map(t => t.getAttribute('font-family').slice(3, -1)))];
  const css = (await Promise.all(used.map(async f => { const b = new Uint8Array(await (await fetch(`${FONT_BASE}fonts/${f}.ttf`)).arrayBuffer()); let t = ''; for (let i = 0; i < b.length; i += 8192) t += String.fromCharCode(...b.subarray(i, i + 8192)); return `@font-face{font-family:"S ${f}";src:url(data:font/ttf;base64,${btoa(t)})}`; }))).join(''), st = document.createElementNS(SVG, 'style'); st.textContent = css; s.prepend(st);
  const im = new Image(); im.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(new XMLSerializer().serializeToString(s)); await im.decode(); await new Promise(r => setTimeout(r, 60)); const c = canvas(size); c.getContext('2d').drawImage(im, 0, 0, size, size); return c;
}
let FONT_BASE = ''; const SLOTS = 360;
