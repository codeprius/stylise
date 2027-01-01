{
const $ = i => document.getElementById(i), mk = (t, o = {}, ...k) => { const e = document.createElement(t); for (const [a, v] of Object.entries(o)) a in e && a !== 'style' ? e[a] = v : e.setAttribute(a, v); e.append(...k); return e; };
const Native = window.SlipringNative || null, still = matchMedia('(prefers-reduced-motion:reduce)').matches;
let img = null, theme = null, D = null, sel = 'theme', hist = [], redo = [], view = null, built = null, layers = null, layerKey = '', aod = 0, aodTo = 0, tiles = [], hero = null, saveT = 0;

/* ---------- saved faces (kept on this phone) ---------- */
let dbP; const db = () => dbP ||= new Promise((ok, no) => { const r = indexedDB.open('slipring-studio', 1); r.onupgradeneeded = () => r.result.createObjectStore('faces', { keyPath: 'id' }); r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error); });
const raw = async (mode, f) => { const s = (await db()).transaction('faces', mode).objectStore('faces'), q = f(s); return new Promise((ok, no) => { q.onsuccess = () => ok(q.result); q.onerror = () => no(q.error); }); };
const store = async (mode, f) => { const r = await raw(mode, f); if (mode === 'readwrite') cloud.soon(); return r; };      // changes go to the account a moment later
const packPic = i => { if (!i) return ''; const m = 900 / Math.max(i.width, i.height), c = canvas(Math.round(i.width * Math.min(1, m)), Math.round(i.height * Math.min(1, m))); c.getContext('2d').drawImage(i, 0, 0, c.width, c.height); return c.toDataURL('image/jpeg', .9); };
let picData = '';
const ON = '@watch', fonts = loadFonts('');      // ON is the saved copy of the face on the watch, exactly as it was sent
/* Change one saved face in place; does nothing if it was deleted meanwhile */
const patch = async (id, f) => { const s = (await db()).transaction('faces', 'readwrite').objectStore('faces'), q = s.get(id); return new Promise((ok, no) => { q.onerror = () => no(q.error); q.onsuccess = () => { if (!q.result) return ok(); const p = s.put(f(q.result)); p.onsuccess = () => { cloud.soon(); ok(); }; p.onerror = () => no(p.error); }; }); };
const everyFace = async () => { try { return (await store('readonly', s => s.getAll())).filter(r => r.id[0] !== '@').sort((a, b) => b.at - a.at); } catch { return []; } };
/* A short fingerprint of how a face looks, to know when a drawing of it is out of date */
const keyOf = r => { const { orig, id, name, ...d } = r.design, t = JSON.stringify(d) + (r.pic || '').length + (r.pic || '').slice(-4000); let a = 5381, b = 52711; for (let i = 0; i < t.length; i++) { const c = t.charCodeAt(i); a = (a * 33) ^ c; b = (b * 31) ^ c; } return 'v3' + (a >>> 0).toString(36) + (b >>> 0).toString(36); };
async function baked(r) {                    // the finished drawing, made once and kept with the face
  const key = keyOf(r); if (r.baked?.key === key) return r.baked; await fonts; r.baked = { key, ...await bake(r.design, await loadPic(r.pic).catch(() => null)) }; try { await patch(r.id, q => keyOf(q) === key ? { ...q, baked: r.baked } : q); } catch { } return r.baked;
}
/* Nothing is kept until the person saves it or puts it on the watch. `base` is how the open face looked when it was last kept */
const DRAFT = '@draft', LOCAL = ['@wait', DRAFT]; let base = '', fresh = false, known = false;
const stampOf = r => keyOf(r) + r.design.name, nowRec = () => ({ id: D.id, design: copy(D), pic: picData, at: Date.now() }), dirty = () => !!D && (fresh || stampOf(nowRec()) !== base);
/* Puts a face among the saved ones, unless a newer version of it is already there */
async function keepFace(r) {
  try { const old = await store('readonly', s => s.get(r.id)); if (!old || (old.at <= r.at && stampOf(old) !== stampOf(r))) await store('readwrite', s => s.put({ ...r, fav: !!old?.fav })); } catch { toast('This phone is not letting the app save faces.'); return false; }
  if (D?.id === r.id) { base = stampOf(r); fresh = false; known = true; marks(); } return true;
}
const undraft = () => raw('readwrite', s => s.delete(DRAFT)).catch(() => { }), persist = async () => { const ok = await keepFace(nowRec()); if (ok) await undraft(); return ok; };
const marks = () => { const b = $('keep'), done = known && !dirty(); b.disabled = done; b.textContent = done ? 'Saved' : 'Save'; }, save = () => { live.touch(); clearTimeout(saveT); saveT = setTimeout(() => D && marks(), 60); };
/* Leaving the editor: changes that already reach the watch are kept, everything else is asked about */
function leaveEdit(go) {
  if ($('edit').hidden || !D) return go(); D.name = D.name.trim() || FACES[D.face] || 'My face';
  if (live.follows) return persist().then(go); if (!dirty()) return undraft().then(go);
  ask('Save this watch face?', known ? `You changed “${D.name}”. Without saving, it goes back to how it was.` : `“${D.name}” isn’t among your faces yet.`, [['Keep editing'], ['Don’t save', () => undraft().then(go)], ['Save', async () => { if (await persist()) go(); }, 1]]);
}
/* If the phone closes the app in the middle of an edit, the next start offers what was left */
const jot = async () => { if (D && !$('edit').hidden && !live.follows && dirty()) await raw('readwrite', s => s.put({ ...nowRec(), id: DRAFT })).catch(() => { }); };
async function unfinished() {
  const r = await raw('readonly', s => s.get(DRAFT)).catch(() => null); if (!r) return; while (welcome.open() || !$('acct').hidden || $('intro') || $('dlg').open) await new Promise(k => setTimeout(k, 400)); if (!$('edit').hidden) return;
  ask('You left something unsaved', `“${r.design.name}” was open when the app closed.`, [['Throw it away', undraft], ['Keep it', async () => { if (await keepFace({ ...r, id: r.design.id })) { await undraft(); toast('Saved'); drawMine(); } }, 1]]);
}
addEventListener('visibilitychange', () => { if (document.hidden) jot().then(() => cloud.sync()).catch(() => { }); else { cloud.sync(true).catch(() => { }); Native?.watchNow?.(); } });
const loadPic = async src => { if (!src) return null; if (!/^(data|blob):/.test(src)) src = URL.createObjectURL(await (await fetch(src)).blob()); const i = new Image(); i.src = src; await i.decode(); return i; };

/* ---------- small helpers ---------- */
const toast = t => { $('toast').textContent = t; $('toast').classList.add('on'); clearTimeout(toast.t); toast.t = setTimeout(() => $('toast').classList.remove('on'), 2600); };
function ask(title, body, acts) { $('dlgT').textContent = title; $('dlgB').replaceChildren(...[].concat(body).map(b => typeof b === 'string' ? mk('p', { textContent: b }) : b)); $('dlgA').replaceChildren(...acts.map(([t, f, m]) => mk('button', { textContent: t, className: m ? 'main' : 'quiet', onclick: () => { $('dlg').close(); f && f(); } }))); if (!$('dlg').open) $('dlg').showModal(); }
$('dlg').onclick = e => { const r = $('dlg').getBoundingClientRect(); if ($('dlgA').children.length && e.target === $('dlg') && (e.clientY < r.top || e.clientY > r.bottom || e.clientX < r.left || e.clientX > r.right)) $('dlg').close(); };      // a tap outside closes it, but not while a face is being sent
const show = s => { if (s !== 'edit' && !$('edit').hidden) live.leave(); for (const k of ['start', 'faces', 'edit']) $(k).hidden = k !== s; scrollTo(0, 0); if (s !== 'edit') { D = null; view = null; } if (s !== 'edit') { live.rest(); if (s === 'start') drawMine(); } if (s !== 'faces') tiles = []; };
/* the whole app takes on the picture's theme: colours, lettering and corner style */
const SHAPES = { bold: [10, 1], refined: [3, .92], technical: [4, .92], soft: [24, .95], minimal: [14, .95], playful: [0, .74], deco: [1, .92], blueprint: [0, .84], pocket: [4, .74], drive: [8, .84], ink: [16, 1.06], glass: [12, .88] }, root = document.documentElement;
let skinKey = '', skinPic = '';
function skin(P, look, pic = skinPic) {
  const key = [P.base, P.accent, P.accent2, look, pic, P.head].join(); if (key === skinKey) return; skinKey = key; skinPic = pic;
  const b = lch(labOf(P.base)), a = lch(labOf(P.accent)), dark = b[0] < .6, h = b[1] > .02 ? b[2] : a[2], c = clamp(b[1], .012, dark ? .075 : .055), set = (k, L, m = 1) => root.style.setProperty(k, fromLch(L, c * m, h));
  if (dark) { set('--bg', .19); set('--sheet', .262); set('--well', .335); set('--line', .43); set('--ink', .965, .2); set('--soft', .78, .5); } else { set('--bg', .885); set('--sheet', .965, .5); set('--well', .9, .9); set('--line', .77); set('--ink', .2, .5); set('--soft', .42, .8); }
  const L = LOOKS[look] || LOOKS.bold, [rad, size] = SHAPES[look] || SHAPES.bold, st = root.style; st.setProperty('--accent', P.accent); st.setProperty('--on', onColor(P.accent)); st.setProperty('--strap', mix(P.accent, '#000000', lum(P.accent) > .75 ? .3 : .12)); st.setProperty('--head', `"S ${FONTS[P.head] ? P.head : L.num}"`); st.setProperty('--hs', P.head === 'terminal' ? 1.35 : P.head === 'comic' ? 1.15 : size); st.setProperty('--r', rad + 'px'); st.setProperty('--rb', Math.min(26, rad * 1.6) + 'px'); st.colorScheme = dark ? 'dark' : 'light';
  st.setProperty('--pic', skinPic ? `url(${skinPic})` : 'none'); welcome.bars(fromLch(dark ? .19 : .885, c, h), dark);
}
function plain() { skinKey = skinPic = ''; root.removeAttribute('style'); try { localStorage.removeItem('skin'); } catch { } const dark = matchMedia('(prefers-color-scheme:dark)').matches; welcome.bars(dark ? '#1d2020' : '#dfe2e0', dark); }
const tiny = i => { const c = canvas(48); placePhoto(c.getContext('2d'), i, { zoom: 1, x: 0, y: 0 }, 24, 24, 24); return c.toDataURL('image/jpeg', .8); };

/* which watch the previews are drawn as */
let model = 'w4', linked = null, seen = null; try { model = WATCHES[localStorage.getItem('watch')] ? localStorage.getItem('watch') : 'w4'; } catch { }
const dress = b => { b.querySelector(':scope > .case')?.remove(); b.insertAdjacentHTML('afterbegin', caseSvg(model)); return b; }, wear = w => dress(mk('div', { className: 'body' }, w));
function setWatch(m) { model = m; try { localStorage.setItem('watch', m); } catch { } document.querySelectorAll('.body').forEach(dress); $('watchName').textContent = WATCHES[m].name; $('watchPic').innerHTML = caseSvg(m); $('watchBtn').setAttribute('aria-label', 'Your watch: Galaxy ' + WATCHES[m].name + '. Change'); }
$('watchBtn').onclick = () => { ask('Which watch do you have?', mk('div', { className: 'models' }, ...Object.entries(WATCHES).map(([k, w]) => { const b = mk('button', { 'aria-pressed': k === model, onclick: () => { setWatch(k); $('dlg').close(); toast('Previews now show the Galaxy ' + w.name); } }); b.innerHTML = caseSvg(k); b.append(w.name); if (k === linked) b.append(mk('small', { textContent: 'Connected' })); return b; })), [['Close']]); };
/* the phone app says which watch is connected; a model picked by hand stays until the app opens again or another watch connects */
function connected({ name, model: code }) { linked = watchFor(name, code); if (linked && linked !== seen) { seen = linked; if (linked !== model) setWatch(linked); } }
const picture = src => mk('img', { className: 'still', src, alt: '', decoding: 'sync' });
const draw = (host, d, im) => { const L = layersOf(d, im); return mount(host, compile(d), { bg: L.bg.toDataURL(), aod: L.aod.toDataURL(), fg: L.fg ? L.fg.toDataURL() : '' }); };

/* ---------- picture -> theme -> six faces ---------- */
async function usePicture(src) {
  await fonts; try { const i = await loadPic(src); img = i; } catch { toast('That picture could not be opened. Try a JPG or PNG.'); return; }
  picData = packPic(img); const c = canvas(N), g = c.getContext('2d'); placePhoto(g, img, { zoom: 1, x: 0, y: 0 }, C, C, C); const a = analyse(c); theme = { a, raw: paletteFrom(a), edits: {} }; setLook(theme.best = pickLook(a)); showSix();
}
const QUIPS = { emblem: 'You, but as a crest', bold: 'Says it louder', pulse: 'Nosy, but helpful', heritage: 'Old money energy', slipring: 'Time, going in circles', orbit: 'You are the sun here' };
/* The newer styles make their own colours out of the picture's; a colour changed by hand stays */
const setLook = k => { theme.look = k; theme.palette = { ...theme.raw, ...LOOKS[k].tone?.(theme.raw), ...theme.edits }; };
function showSix() {
  show('faces'); skin(theme.palette, theme.look, tiny(img)); $('themePic').style.backgroundImage = `url(${picData})`;
  $('swatches').replaceChildren(...['base', 'accent', 'accent2', 'ink'].map(k => { const i = mk('input', { type: 'color', value: theme.palette[k], id: 'sw-' + k }), l = mk('label', {}, TOKENS[k].replace('Second accent', 'Second'), i); const set = () => { l.style.background = theme.palette[k]; l.style.color = onColor(theme.palette[k]); }; set(); i.setAttribute('aria-label', TOKENS[k] + ' colour'); i.oninput = () => { theme.edits[k] = theme.palette[k] = i.value.toUpperCase(); set(); }; i.onchange = () => { skin(theme.palette, theme.look); six(); }; return l; }));
  $('looks').replaceChildren(...Object.entries(LOOKS).sort(([a], [b]) => (b === theme.best) - (a === theme.best)).map(([k, l]) => mk('button', { textContent: l.name + (k === theme.best ? ' (best match)' : ''), 'aria-pressed': k === theme.look, onclick: () => { const x = $('looks').scrollLeft; setLook(k); showSix(); $('looks').scrollLeft = x; } }))); six();
}
function six() {
  tiles = []; $('six').replaceChildren(...generate(theme).map(d => { const w = mk('div', { className: 'watch' }), b = mk('button', { className: 'open', onclick: () => { from6 = true; openEditor(d); } }, wear(w)); b.setAttribute('aria-label', 'Edit ' + d.name); setTimeout(() => tiles.push(draw(w, d, img)), 0); return mk('figure', {}, b, mk('figcaption', { textContent: d.name }), mk('p', { className: 'quip', textContent: QUIPS[d.face] })); }));
}

/* ---------- editor ---------- */
let from6 = false;
const fixed = () => !!FIXED[D?.face], firstTab = () => fixed() ? D.parts.at(-1).id : 'theme';      // faces with a fixed layout: only a few colours change
const fitName = () => { const n = $('name'); n.style.fontSize = ''; for (let s = parseFloat(getComputedStyle(n).fontSize); n.scrollWidth > n.clientWidth && s > 14;) n.style.fontSize = --s + 'px'; };      // long names shrink to stay readable
/* a themed face saved before it had complications gets them now */
const whole = d => { if (!own(LOOKS, d.look)) d.look = 'bold'; if (!own(EFFECTS, d.bg.fx)) d.bg.fx = 'none'; if (!own(TRIMS, d.bg.trim)) d.bg.trim = 'none'; FIXED[d.face]?.parts.forEach((t, i) => { if (d.parts.some(p => p.type === t)) return; const q = make(t); d.parts.splice(i, 0, q); if (d.orig) d.orig.parts[q.id] = copy(q); }); return d; };
function openEditor(d, unkept = false) { D = whole(d); sel = firstTab(); play = null; panel.at = ''; hist = []; redo = []; aod = aodTo = 0; if (!D.orig) seal(D); skin(D.palette, D.look, img ? tiny(img) : ''); layerKey = ''; show('edit'); $('name').value = D.name; mode(0); render(); fitName(); panel(); base = stampOf(nowRec()); fresh = unkept; known = false; marks(); const id = D.id; raw('readonly', s => s.get(id)).then(r => { if (D?.id === id) { known = !!r; marks(); } }).catch(() => { }); live.enter(); }
const picKey = d => JSON.stringify([d.bg, d.palette, d.aod.bg, picData.length, d.parts.some(p => p.on && p.behind), FIXED[d.face] ? d.parts.map(p => p.type === 'trio' ? p.show : p) : 0]);
function render(fast) {
  if (!D) return; if (fixed()) { const q = D.parts.find(p => p.color); D.palette.accent = q.color; if (q.dial) D.palette.base = q.dial; } built = compile(D); const k = picKey(D);
  if (k !== layerKey) { if (fast) layers = { ...layers, bg: drawBackground(D, img).toDataURL('image/jpeg', .85), fg: '' }; else { const L = layersOf(D, img); layers = { bg: L.bg.toDataURL(), aod: L.aod.toDataURL(), fg: L.fg ? L.fg.toDataURL() : '' }; layerKey = k; } }
  view = mount($('stage'), built, layers); view.tick(readings(now()), aod); skin(D.palette, D.look); frame(); matching.peek(); $('undo').disabled = !hist.length; $('redo').disabled = !redo.length;
}
let pend = 0; const soon = fast => { if (!pend) pend = requestAnimationFrame(() => { pend = 0; render(fast); }); };
let before = null; const begin = () => before ??= JSON.stringify(D), commit = () => { const now = JSON.stringify(D); if (before && before !== now) { hist.push(before); if (hist.length > 80) hist.shift(); redo = []; save(); } before = null; render(); };
const change = f => { begin(); f(); commit(); panel(); };
const step = (from, to) => { if (!from.length) return; to.push(JSON.stringify(D)); D = JSON.parse(from.pop()); if (!['theme', 'pic', 'aod'].includes(sel) && !D.parts.some(p => p.id === sel)) sel = firstTab(); $('name').value = D.name; save(); render(); panel(); };
$('undo').onclick = () => step(hist, redo); $('redo').onclick = () => step(redo, hist);
$('name').onfocus = begin; $('name').oninput = e => { D.name = e.target.value; fitName(); marks(); }; $('name').onchange = () => { D.name = D.name.trim() || FACES[D.face] || 'My face'; $('name').value = D.name; commit(); };
const part = () => D.parts.find(p => p.id === sel), SIZE = { hands: 'len', seconds: 'len', time: 'size', markers: 'radius', reading: 'size', dial: 'size', orbit: 'r2', text: 'size', shape: 'w' };
function frame() { const p = part(), b = p && built.boxes[p.id], f = $('frame'); f.hidden = !b || !p.on || aodTo > 0 || fixed(); if (!b) return; const k = v => v / N * 100 + '%', pad = b.ring ? 0 : 10; Object.assign(f.style, { left: k(b.x - b.w / 2 - pad), top: k(b.y - b.h / 2 - pad), width: k(b.w + 2 * pad), height: k(b.h + 2 * pad), transform: `rotate(${b.rot || 0}deg)` }); f.classList.toggle('round', !!b.ring); f.firstChild.hidden = !SIZE[p.type]; }
let tileMode = false; function mode(v, t = false) { aodTo = v; tileMode = t; if (still) aod = v; $('mAwake').setAttribute('aria-pressed', !v && !t); $('mAod').setAttribute('aria-pressed', !!v); $('mTiles').setAttribute('aria-pressed', t); if (built) frame(); matching.peek(); } $('mAwake').onclick = () => mode(0); $('mAod').onclick = () => mode(1); $('mTiles').onclick = () => mode(0, true);

/* touching the watch */
const at = e => { const r = $('stage').getBoundingClientRect(); return [(e.clientX - r.left) / r.width * N, (e.clientY - r.top) / r.height * N]; };
function hit(x, y) { const near = Math.max(12, 9 * N / $('stage').clientWidth); let best = null, ba = Infinity; for (const p of D.parts) { const b = p.on && built.boxes[p.id]; if (!b) continue; const t = -(b.rot || 0) * D2R, dx = x - b.x, dy = y - b.y, u = Math.abs(dx * Math.cos(t) - dy * Math.sin(t)), v = Math.abs(dx * Math.sin(t) + dy * Math.cos(t)); const inside = b.ring ? Math.abs(Math.hypot(dx, dy) - b.w / 2) < 22 : u < b.w / 2 + near && v < b.h / 2 + near; const area = b.ring ? 60000 : b.w * b.h; if (inside && area < ba) { ba = area; best = p; } } return best; }
const ptr = new Map(); let g0 = null;
const stage = document.querySelector('.stage');
stage.onpointerdown = e => {
  if (!D) return; e.preventDefault(); stage.setPointerCapture(e.pointerId); const [x, y] = at(e); ptr.set(e.pointerId, [x, y]); const grip = e.target === $('frame').firstChild;
  if (ptr.size === 1) { if (!grip) { const h = hit(x, y); const was = sel; sel = h ? h.id : fixed() ? was : D.bg.kind === 'photo' ? 'pic' : 'theme'; if (sel !== was) panel(); frame(); } if (fixed()) { ptr.clear(); g0 = null; return; } begin(); const p = part(); g0 = { x, y, px: p ? p.x : D.bg.x, py: p ? p.y : D.bg.y, cx: D.bg.cx, cy: D.bg.cy, grip, v: p ? p[SIZE[p.type]] : D.bg.zoom, d: p ? Math.hypot(x - built.boxes[p.id].x, y - built.boxes[p.id].y) : 1 }; }
  else if (ptr.size === 2) { const [a, b] = [...ptr.values()], p = part(); g0 = { pinch: Math.hypot(a[0] - b[0], a[1] - b[1]), v: p ? p[SIZE[p.type]] : D.bg.zoom }; }
};
const resize = k => { const p = part(); if (p) { const f = SIZE[p.type]; if (!f) return; const c = PARTS[p.type].ctl.find(c => c.k === f), v = Math.round(clamp(g0.v * k, c.min, c.max) / c.step) * c.step; p[f] = +v.toFixed(2); if (p.type === 'shape' && p.kind === 'pill') p.h = clamp(Math.round(p.h), 2, 450); } else D.bg.zoom = +clamp(g0.v * k, 1, 4).toFixed(2); };
stage.onpointermove = e => {
  if (!ptr.has(e.pointerId) || !g0) return; const [x, y] = at(e); ptr.set(e.pointerId, [x, y]); const p = part();
  if (g0.pinch) { const [a, b] = [...ptr.values()]; if (b) resize(Math.hypot(a[0] - b[0], a[1] - b[1]) / g0.pinch); soon(!p); return; }
  const dx = x - g0.x, dy = y - g0.y; if (!g0.moved && Math.hypot(dx, dy) < 5) return; g0.moved = 1;
  if (g0.grip && p) resize(Math.hypot(x - built.boxes[p.id].x, y - built.boxes[p.id].y) / Math.max(12, g0.d));
  else if (p) { if (p.type === 'scale') return; let nx = Math.round(clamp(g0.px + dx, 0, N)), ny = Math.round(clamp(g0.py + dy, 0, N)); if (Math.abs(nx - C) < 7) nx = C; if (Math.abs(ny - C) < 7) ny = C; p.x = nx; p.y = ny; $('gx').hidden = nx !== C; $('gy').hidden = ny !== C; }
  else if (sel === 'pic') { if (D.bg.frame === 'circle') { D.bg.cx = Math.round(clamp(g0.cx + dx, 0, N)); D.bg.cy = Math.round(clamp(g0.cy + dy, 0, N)); } else { D.bg.x = +(g0.px + dx / C).toFixed(3); D.bg.y = +(g0.py + dy / C).toFixed(3); } }
  soon(!p);
};
const lift = e => { if (!ptr.delete(e.pointerId)) return; if (ptr.size) return; $('gx').hidden = $('gy').hidden = true; const moved = g0 && (g0.moved || g0.pinch); g0 = null; commit(); if (moved) panel(); }; stage.onpointerup = stage.onpointercancel = lift;
stage.onwheel = e => { if (fixed()) return; e.preventDefault(); begin(); const p = part(); g0 = { v: p ? p[SIZE[p.type]] : D.bg.zoom }; resize(e.deltaY < 0 ? 1.04 : 1 / 1.04); g0 = null; commit(); panel(); };
addEventListener('keydown', e => { if (!D || (fixed() && !e.ctrlKey && !e.metaKey) || /INPUT|TEXTAREA/.test(e.target.tagName) || $('dlg').open) return; const p = part(), m = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key]; if (m && p) { e.preventDefault(); const k = e.shiftKey ? 10 : 1; change(() => { p.x = clamp(p.x + m[0] * k, 0, N); p.y = clamp(p.y + m[1] * k, 0, N); }); } else if ((e.key === 'Delete' || e.key === 'Backspace') && p) change(() => { D.parts = D.parts.filter(q => q !== p); sel = 'theme'; }); else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') { e.preventDefault(); e.shiftKey ? step(redo, hist) : step(hist, redo); } });

/* ---------- controls ---------- */
const box = (label, body, out) => mk('div', { className: 'ctl' }, mk('span', {}, label, out || ''), body);
const opts = list => { const o = mk('div', { className: 'opts' }, ...list); setTimeout(() => { const s = o.querySelector('[aria-pressed=true]'); if (s) o.scrollLeft = s.offsetLeft - o.offsetLeft - o.clientWidth / 2 + s.offsetWidth / 2; }); return o; };
/* A mixing-desk fader. It moves in clicks of exactly 1: dragging never jumps, and a tap beside the cap moves it one click. */
function fader(c, o) {
  const U = c.max <= 5 ? 100 : 1, lo = Math.round(c.min * U), hi = Math.round(c.max * U); let v = clamp(Math.round(o[c.k] * U), lo, hi), x0 = 0, acc = 0, moved = 0, t = 0, held = false;
  const read = mk('b', { className: 'read' }), cap = mk('i', { className: 'cap' }, read), rail = mk('div', { className: 'rail' }, cap), f = mk('div', { className: 'fader', tabIndex: 0, id: 'c-' + c.k }, rail); f.setAttribute('role', 'slider'); f.setAttribute('aria-label', c.label); f.setAttribute('aria-valuemin', lo); f.setAttribute('aria-valuemax', hi);
  const place = () => { cap.style.left = (v - lo) / (hi - lo) * 100 + '%'; read.textContent = v + (c.unit || ''); f.setAttribute('aria-valuenow', v); f.setAttribute('aria-valuetext', read.textContent); }; place();
  const click = d => { const n = clamp(v + d, lo, hi); if (n === v) return; v = n; o[c.k] = U === 1 ? n : n / 100; place(); navigator.vibrate?.(3); soon(true); }, lit = on => { clearTimeout(t); if (on) f.classList.add('on'); else t = setTimeout(() => f.classList.remove('on'), 700); }, done = () => { if (!held) return; held = false; lit(false); commit(); headState(); };
  f.onpointerdown = e => { if (e.button) return; f.setPointerCapture(e.pointerId); held = true; begin(); lit(true); x0 = e.clientX; acc = moved = 0; };
  f.onpointermove = e => { if (!held) return; const d = e.clientX - x0; x0 = e.clientX; acc += d; moved += Math.abs(d); if (moved < 5) return; const px = Math.max(rail.clientWidth / (hi - lo), 1.6); while (acc >= px) { acc -= px; click(1); } while (acc <= -px) { acc += px; click(-1); } };
  f.onpointerup = e => { if (held && moved < 5) { const r = cap.getBoundingClientRect(); if (e.clientX > r.right) click(1); else if (e.clientX < r.left) click(-1); } done(); }; f.onpointercancel = done;
  f.onkeydown = e => { const d = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1 }[e.key]; if (!d) return; e.preventDefault(); e.stopPropagation(); if (!held) { held = true; begin(); } lit(true); click(d); }; f.onkeyup = f.onblur = done; return f;
}
/* every tab opens with its name and a Reset button */
const baseline = () => { const p = part(), O = D.orig; if (sel === 'theme') return [{ palette: D.palette, look: D.look }, { palette: O.palette, look: O.look }]; if (sel === 'pic') return [{ bg: D.bg, shadow: D.shadow }, { bg: O.bg, shadow: O.shadow }]; if (sel === 'aod') return [D.aod, O.aod]; if (p) return [{ ...p, on: 0 }, { ...(O.parts[p.id] || { ...make(p.type), id: p.id }), on: 0 }]; return [0, 0]; };
const same = (a, b) => a === b || (a && b && typeof a === 'object' && typeof b === 'object' && Object.keys({ ...a, ...b }).every(k => same(a[k], b[k])));
const headState = () => { const b = $('reset'); if (b) b.disabled = same(...baseline()); };
function resetTab() {
  const p = part(), O = copy(baseline()[1]); change(() => { if (sel === 'theme') { const raw = D.orig.raw; if (D.look !== O.look) applyLook(D, O.look); D.palette = O.palette; if (raw) D.raw = copy(raw); } else if (sel === 'pic') { if (!img && O.bg.kind === 'photo') O.bg.kind = D.bg.kind; D.bg = O.bg; D.shadow = O.shadow; } else if (sel === 'aod') D.aod = O; else if (p) { const on = p.on; for (const k in p) delete p[k]; Object.assign(p, O, { on }); } }); toast('Reset. Undo brings your changes back.');
}
const heading = n => { const b = mk('button', { id: 'reset', className: 'reset', textContent: 'Reset', onclick: resetTab }); b.setAttribute('aria-label', 'Reset ' + n); return mk('div', { className: 'tabhead' }, mk('h3', { textContent: n }), b); };
function control(c, o) {
  const v = o[c.k], set = x => change(() => o[c.k] = x);
  if (c.t === 'range') return box(c.label, fader(c, o));
  if (c.t === 'toggle') { const b = mk('button', { className: 'switch', onclick: () => set(!v) }, c.label, mk('i')); b.setAttribute('aria-pressed', !!v); return b; }
  if (c.t === 'text') { const i = mk('input', { className: 'field', id: 'c-text', value: v, maxLength: 40 }); i.setAttribute('aria-label', c.label); i.oninput = () => { begin(); o[c.k] = i.value; soon(); }; i.onchange = commit; return box(c.label, i); }
  if (c.t === 'font') return box(c.label, opts(Object.entries(FONTS).map(([k, n]) => { const b = mk('button', { textContent: n, 'aria-pressed': k === v, onclick: () => set(k) }); b.style.fontFamily = `"S ${k}"`; b.style.fontSize = '19px'; return b; })));
  if (c.set) { const dots = c.set.map(h => { const b = mk('button', { className: 'dot', 'aria-pressed': h === v, onclick: () => set(h) }); b.style.background = h; b.setAttribute('aria-label', c.label + ' ' + h); return b; }), i = mk('input', { type: 'color', value: v }), any = mk('label', { className: 'dot any' }, i); if (!c.set.includes(v)) { any.className = 'dot'; any.style.background = v; any.setAttribute('aria-pressed', 'true'); } i.setAttribute('aria-label', c.label + ', any colour'); i.oninput = () => { begin(); o[c.k] = i.value.toUpperCase(); soon(true); }; i.onchange = () => { commit(); panel(); }; return box(c.label, opts([...dots, any])); }
  if (c.t === 'color') { const known = k => D.palette[k], cur = known(v) || v, list = Object.keys(TOKENS).map(k => { const b = mk('button', { className: 'dot', 'aria-pressed': k === v, onclick: () => set(k) }); b.style.background = D.palette[k]; b.setAttribute('aria-label', TOKENS[k]); return b; }); const i = mk('input', { type: 'color', value: cur }), any = mk('label', { className: 'dot' + (known(v) ? ' any' : '') }, i); if (!known(v)) { any.style.background = v; any.setAttribute('aria-pressed', 'true'); } i.setAttribute('aria-label', c.label + ', any colour'); i.oninput = () => { begin(); o[c.k] = i.value.toUpperCase(); soon(true); }; i.onchange = () => { commit(); panel(); }; return box(c.label, opts([...list, any])); }
  if (c.t === 'pick') return box(c.label, opts(Object.entries(c.o).map(([k, n]) => { const b = mk('button', { 'aria-pressed': String(v) === k, onclick: () => set(k) }); if (c.o === HANDS) { b.className = 'draw'; const cv = canvas(100, 128), g = cv.getContext('2d'); cv.style.width = '50px'; cv.style.height = '64px'; g.scale(2, 2); g.fillStyle = getComputedStyle(document.body).color; g.translate(18, 58); g.scale(.46, .46); g.fill(handPath(k, 84, 19), 'evenodd'); g.translate(34, 0); g.fill(handPath(k, 122, 15), 'evenodd'); b.append(cv); } b.append(n); return b; })));
}
/* Another style for the open face. Going to or from one of the newer styles lays an untouched face out afresh; one you changed keeps your layout */
function relook(look) {
  const O = D.orig, again = (LOOKS[look].fx || LOOKS[D.look].fx) && img && !fixed() && D.parts.length === Object.keys(O.parts).length && D.parts.every(p => same(p, O.parts[p.id])) && same(D.bg, O.bg) && same(D.palette, O.palette);
  change(() => { if (!again) return applyLook(D, look); const cv = canvas(N); placePhoto(cv.getContext('2d'), img, { zoom: 1, x: 0, y: 0 }, C, C, C); const { id, name } = D, n = buildFace(D.face, { a: analyse(cv), palette: D.raw || D.palette, look }); delete D.raw; Object.assign(D, n, { id, name }); sel = 'theme'; });
}
const names = o => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, v.name])), GAP = [rng('dim', 'Fade', 0, .85), rng('blur', 'Blur', 0, 24), rng('sat', 'Colour strength', 0, 2), rng('tint', 'Tint with the accent', 0, 1)];
function panel() {
  if (!D) return; const tab = (id, n, o = {}) => mk('button', { textContent: n, 'aria-pressed': sel === id, className: o.off ? 'off' : '', onclick: () => { sel = id; if (id === 'aod') mode(1); else if (aodTo) mode(0); panel(); frame(); } });
  const label = p => p.type === 'reading' ? METRICS[p.metric].name : p.type === 'text' ? `“${p.text.slice(0, 12)}”` : p.type === 'time' ? { line: 'Time', stack: 'Time', hours: 'Hours', mins: 'Minutes' }[p.layout] : PARTS[p.type].name;
  $('strip').replaceChildren(...(fixed() ? [...D.parts].reverse().map(p => tab(p.id, label(p))) : [tab('theme', 'Theme'), tab('pic', 'Background'), ...D.parts.map(p => tab(p.id, label(p), { off: !p.on })), mk('button', { textContent: '+ Add', onclick: add }), tab('aod', 'Always-on')])); { const st = $('strip'), s = st.querySelector('[aria-pressed=true]'); if (s) st.scrollLeft = s.offsetLeft - st.offsetLeft - st.clientWidth / 2 + s.offsetWidth / 2; }
  const c = $('controls'), p = part(), k = []; if (panel.at !== sel) { panel.at = sel; $('scroll').scrollTop = 0; }
  if (sel === 'theme') {
    const all = D.parts.filter(p => p.type === 'reading' || (p.type === 'dial' && p.metric !== 'seconds')); if (all.length) k.push(control({ k: 'on', label: 'Show complications', t: 'toggle' }, { get on() { return all.some(p => p.on); }, set on(v) { for (const p of D.parts) if (all.some(q => q.id === p.id)) p.on = v; } }));
    k.push(box('Look', opts(Object.entries(LOOKS).map(([i, l]) => mk('button', { textContent: l.name, 'aria-pressed': D.look === i, onclick: () => relook(i) })))));
    for (const [t, n] of Object.entries(TOKENS)) { const i = mk('input', { type: 'color', value: D.palette[t], id: 'p-' + t }), d = mk('label', { className: 'dot' }, i); d.style.background = D.palette[t]; i.setAttribute('aria-label', n + ' colour'); i.oninput = () => { begin(); D.palette[t] = i.value.toUpperCase(); d.style.background = i.value; soon(true); }; i.onchange = () => { commit(); headState(); }; const r = mk('div', { className: 'switch' }, mk('span', { textContent: n }), d); k.push(r); }
    if (img) k.push(mk('div', { className: 'acts' }, mk('button', { textContent: 'Take colours from the picture again', onclick: () => { const cv = canvas(N); placePhoto(cv.getContext('2d'), img, { zoom: 1, x: 0, y: 0 }, C, C, C); change(() => { const raw = paletteFrom(analyse(cv)), L = LOOKS[D.look]; if (L.tone) D.raw = raw; Object.assign(D.palette, raw, L.tone?.(raw)); }); } })));
  } else if (sel === 'pic') {
    const b = D.bg; k.push(control({ k: 'kind', label: 'Background', t: 'pick', o: img ? { photo: 'Picture', pattern: 'Pattern' } : { pattern: 'Pattern' } }, b), mk('div', { className: 'acts' }, mk('button', { textContent: img ? 'Change picture' : 'Add a picture', onclick: () => { swap = true; $('picFile').click(); } })));
    if (b.kind === 'photo') { k.push(control({ k: 'frame', label: 'Placed as', t: 'pick', o: { full: 'Full screen', circle: 'Medallion' } }, b)); if (b.frame === 'circle') k.push(control(rng('r', 'Medallion size', 24, 215), b)); k.push(control(rng('zoom', 'Zoom', 1, 4), b), control(rng('x', 'Move sideways', -1.5, 1.5), b), control(rng('y', 'Move up or down', -1.5, 1.5), b), ...GAP.map(q => control(q, b))); }
    if (b.kind !== 'photo' || b.frame === 'circle') k.push(control({ k: 'pattern', label: 'Pattern', t: 'pick', o: PATTERNS }, b), control(col('color', 'Pattern base'), b), control(col('color2', 'Pattern lines'), b)); k.push(control({ k: 'fx', label: 'Effect', t: 'pick', o: names(EFFECTS) }, b), control({ k: 'trim', label: 'Edge', t: 'pick', o: names(TRIMS) }, b), control(tog('shadow', 'Soft glow behind text'), D));
  } else if (sel === 'aod') { k.push(control({ k: 'bg', label: 'Picture', t: 'pick', o: { outline: 'Outline', dim: 'Dimmed', none: 'Hidden' } }, D.aod), control(rng('bright', 'Time brightness', 90, 255), D.aod), control(tog('readings', 'Keep readings visible'), D.aod)); }
  else if (p) {
    const i = D.parts.indexOf(p), mv = d => () => change(() => { D.parts.splice(i, 1); D.parts.splice(clamp(i + d, 0, D.parts.length), 0, p); }); const skip = p.type === 'trio' && !p.show ? ['a', 'b', 'c'] : p.type === 'reading' ? [p.shape === 'rim' && 'rot', p.shape === 'ring' && 'rot', p.shape === 'plain' && 'level'] : p.type === 'markers' && !['numbers', 'roman'].includes(p.style) ? ['font'] : p.type === 'hands' && p.finish !== 'lume' ? ['stripe'] : p.type === 'shape' && ['circle'].includes(p.kind) ? ['h', 'rot'] : p.type === 'time' && (!img || D.bg.kind !== 'photo' || D.bg.frame === 'circle') ? ['behind'] : [];
    k.push(...PARTS[p.type].ctl.filter(q => !skip.includes(q.k)).map(q => control(q, p))); if (fixed()) k.push(mk('div', { className: 'acts' }, mk('button', { textContent: 'Play the change of hour', onclick: () => { mode(0); const n = new Date(); play = [n.setHours(n.getHours() + 1, 0, 0, 0) - 1800, performance.now()]; $('scroll').scrollTop = 0; } }))); else k.push(mk('div', { className: 'acts' }, mk('button', { textContent: p.on ? 'Hide' : 'Show', onclick: () => change(() => p.on = !p.on) }), mk('button', { textContent: 'Duplicate', onclick: () => change(() => { const q = { ...p, id: uid(), x: clamp(p.x + 24, 0, N), y: clamp(p.y + 24, 0, N) }; D.parts.splice(i + 1, 0, q); D.orig.parts[q.id] = copy(q); sel = q.id; }) }), mk('button', { textContent: 'Centre', onclick: () => change(() => { p.x = p.y = C; }) }), mk('button', { textContent: 'Forward', disabled: i === D.parts.length - 1, onclick: mv(1) }), mk('button', { textContent: 'Back', disabled: !i, onclick: mv(-1) }), mk('button', { textContent: 'Delete', onclick: () => { change(() => { D.parts.splice(i, 1); sel = 'theme'; }); toast('Deleted. Undo brings it back.'); } })));
  } c.replaceChildren(heading({ theme: 'Theme', pic: 'Background', aod: 'Always-on' }[sel] || (p ? label(p) : '')), ...k); headState();
}
function add() { ask('Add a part', Object.entries(PARTS).filter(([, p]) => !p.fixed).map(([k, p]) => mk('button', { className: 'opt', textContent: p.name, onclick: () => { $('dlg').close(); change(() => { const f = LOOKS[D.look].num, o = NEW[k].font ? { font: f } : {}; if (k === 'reading') { const used = D.parts.filter(q => q.type === 'reading').map(q => q.metric); o.metric = Object.keys(METRICS).find(m => !used.includes(m)) || 'battery'; } const q = make(k, C, C, o); D.parts.push(q); D.orig.parts[q.id] = copy(q); sel = q.id; }); } })), [['Cancel']]); }

/* ---------- sharing ---------- */
const fileOf = (d, pic) => JSON.stringify({ slipface: 1, design: d, pic }), safe = n => (n.replace(/[^\p{L}\d _.-]/gu, '').replace(/\s+/g, ' ').trim() || 'watch face');
$('share').onclick = () => shareFace(D, picData); $('keep').onclick = async () => { if (await persist()) toast('Saved to your faces'); };
async function shareFace(d, pic) {
  const t = fileOf(d, pic), n = safe(d.name) + '.stl'; if (Native) return Native.share(n, t);
  const f = new File([t], n, { type: 'application/octet-stream' }); try { if (navigator.canShare?.({ files: [f] })) { await navigator.share({ files: [f], title: d.name }); return; } } catch (e) { if (e.name === 'AbortError') return; }
  if (window.claude) {                      // the web preview saves a file instead
    const dl = await window.claude.use('downloads'); if (!dl) return ask('Sharing works in the app', 'In the phone app this sends your design as a small file that a friend can open and edit.', [['OK', null, 1]]);
    try { await dl.save({ filename: n, data: t }); toast('Saved. A friend can open it with “Open a face someone shared”.'); } catch { toast('The file was not saved.'); } return;
  } const a = mk('a', { href: URL.createObjectURL(f), download: n }); a.click(); toast('Saved as ' + n);
}
const num = (v, a, b, d) => Number.isFinite(+v) ? clamp(+v, a, b) : d;
const own = (o, k) => (typeof k === 'string' || typeof k === 'number') && Object.hasOwn(o, k);
function clean(d) {                         // shared files come from other people: keep only what we know
  if (!d || !Array.isArray(d.parts)) throw 0; const okC = (v, f) => typeof v === 'string' && (own(TOKENS, v) || /^#[0-9a-f]{6}$/i.test(v)) ? v : f, base = buildFace('emblem', { a: { calm: () => 0, subject: null, edges: 0, C: 0 }, palette: { accent: '#F7BE3B', accent2: '#8FD3F5', ink: '#FFFFFF', hands: '#FFFFFF', base: '#202428' }, look: 'bold' });
  const o = { ...base, name: String(d.name || 'Shared face').slice(0, 30), face: own(FACES, d.face) ? d.face : 'emblem', look: own(LOOKS, d.look) ? d.look : 'bold', shadow: !!d.shadow, id: uid() + uid() }; for (const k in TOKENS) if (/^#[0-9a-f]{6}$/i.test(d.palette?.[k])) o.palette[k] = d.palette[k]; if (LOOKS[o.look].tone) { o.raw = {}; for (const k in TOKENS) o.raw[k] = /^#[0-9a-f]{6}$/i.test(d.raw?.[k]) ? d.raw[k] : o.palette[k]; }
  const B = d.bg || {}; Object.assign(o.bg, { kind: B.kind === 'photo' ? 'photo' : 'pattern', frame: B.frame === 'circle' ? 'circle' : 'full', cx: num(B.cx, 0, N, C), cy: num(B.cy, 0, N, C), r: num(B.r, 24, 215, 100), zoom: num(B.zoom, 1, 4, 1), x: num(B.x, -3, 3, 0), y: num(B.y, -3, 3, 0), dim: num(B.dim, 0, .85, 0), blur: num(B.blur, 0, 24, 0), sat: num(B.sat, 0, 2, 1), tint: num(B.tint, 0, 1, 0), pattern: own(PATTERNS, B.pattern) ? B.pattern : 'plain', fx: own(EFFECTS, B.fx) ? B.fx : 'none', trim: own(TRIMS, B.trim) ? B.trim : 'none', color: okC(B.color, 'base'), color2: okC(B.color2, 'accent') }); delete o.orig;
  o.aod = { bg: ['outline', 'dim', 'none'].includes(d.aod?.bg) ? d.aod.bg : 'outline', readings: !!d.aod?.readings, bright: num(d.aod?.bright, 90, 255, 215) };
  o.parts = d.parts.slice(0, 30).filter(p => own(PARTS, p?.type)).map(p => { const q = make(p.type, num(p.x, 0, N, C), num(p.y, 0, N, C)); q.on = p.on !== false; for (const c of PARTS[p.type].ctl) { const v = p[c.k], f = q[c.k]; q[c.k] = c.t === 'range' ? num(v, c.min, c.max, f) : c.t === 'color' ? okC(v, f) : c.t === 'pick' ? (own(c.o, v) ? String(v) : f) : c.t === 'font' ? (own(FONTS, v) ? v : f) : c.t === 'toggle' ? !!v : String(v ?? f).slice(0, 40); } return q; });
  if (FIXED[o.face]) { const w = buildFace(o.face); for (const p of w.parts) { const q = o.parts.find(x => x.type === p.type); if (q) for (const c of PARTS[p.type].ctl) p[c.k] = q[c.k]; } return seal({ ...w, id: o.id, name: o.name }); }
  return seal(o);
}
const openShared = t => leaveEdit(() => takeShared(t));
async function takeShared(t) { await fonts; try { const j = JSON.parse(t), d = clean(j.design), pic = typeof j.pic === 'string' && /^data:image\/(jpeg|png|webp);base64,/.test(j.pic) ? j.pic : ''; img = await loadPic(pic); picData = pic; from6 = false; if (!img && d.bg.kind === 'photo') d.bg.kind = 'pattern'; openEditor(d, true); toast('Opened. Save it to keep it.'); } catch { toast('That file is not a Stylise face.'); } }
window.openShared = openShared; $('import').onclick = () => $('faceFile').click(); $('faceFile').onchange = async e => { const f = e.target.files[0]; e.target.value = ''; if (f) openShared(await f.text()); };

/* ---------- on to the watch ---------- */
const b64 = u => { let s = ''; for (let i = 0; i < u.length; i += 8190) s += btoa(String.fromCharCode(...u.subarray(i, i + 8190))); return s; };
const SAY = { packing: ['Making your watch face', .2], checking: ['Checking it with Google’s validator', .4], sending: ['Sending it to your watch', .65], installing: ['Installing on your watch', .85] };
/* The home screen always wears the face that was last sent. Later edits don't count until they are sent too. */
let sent = null, last1 = null;
/* What the watch holds. A delivery is written down under WAIT before it leaves and becomes ON when the watch has answered.
   If the app was closed in between, `settle` finds out at the next start, so the home screen never shows a face the watch no longer has. */
const WAIT = '@wait', record = async (set, all, id) => { const r = set[0], i = r.tiny === undefined ? await loadPic(r.pic).catch(() => null) : null; return { id: ON, from: r.id, design: copy(r.design), pic: r.pic, tiny: r.tiny ?? (i ? tiny(i) : ''), baked: r.baked, proof: await proofOf(r.design), keys: keysOf(set), count: set.length, more: all.length > set.length, apk: id, at: Date.now() }; };
const getOn = () => raw('readonly', s => s.get(ON)).catch(() => null), getWait = () => raw('readonly', s => s.get(WAIT)).catch(() => null), drop = () => raw('readwrite', s => s.delete(WAIT)).catch(() => { });
const arrived = async r => { await keepFace({ id: r.from, design: r.design, pic: r.pic, baked: r.baked, at: r.at }); await undraft(); try { await store('readwrite', s => s.put(r)); await drop(); } catch { } live.sent(r); matching.soon(); if (!$('start').hidden) drawMine(); };
const worn = async () => { if (!sent) return; const r = sent; sent = null; await arrived(r); };
let roomy = false; try { roomy = localStorage.getItem('safe') === '1'; } catch { }
/* Builds one file, writes it down and hands it to the phone app */
async function deliver(set, all) { const apk = await buildApk(set.map(r => ({ design: r.design, baked: r.baked, shot: r.shot })), simple, '', roomy), rec = await record(set, all, apk.id); await raw('readwrite', s => s.put({ ...rec, id: WAIT })).catch(() => { }); const name = set[0].design.name; Native.send ? Native.send(b64(apk), name, apk.id) : Native.install(b64(apk), name); return rec; }
/* Turned down in its small form? Then once more in the plain, larger one, and from now on always so */
const picky = m => { if (roomy || !/validator|could not install/i.test(m || '')) return false; roomy = true; try { localStorage.setItem('safe', '1'); } catch { } return true; };
/* n: what the watch says it has, and how far this phone got with its last delivery */
async function settle(n) {
  if (live.busy || sent || $('dlg').querySelector('progress')) return; const on = await getOn(), w = await getWait(), is = r => !!(r?.apk && n.pkg?.endsWith(r.apk)); elsewhere = !!n.pkg && n.active === false;
  if (w && !(n.busy && n.last === w.apk)) { if (is(w) || (!n.pkg && n.last === w.apk && /^(installing|done)$/.test(n.stage))) return arrived({ ...w, id: ON }); if (is(on) || !n.busy) await drop(); }
  if (!$('start').hidden) label(on);
}
/* The watch carries up to MOST faces: the one to show, then favourites, then the newest */
const setOf = (first, all) => [first, ...all.filter(r => r.id !== first.id).sort((a, b) => !!b.fav - !!a.fav || b.at - a.at)].slice(0, MOST), keysOf = set => set.map(r => keyOf(r) + r.design.name).sort().join() + (simple ? '!' : ''), HELP = [['The faces won’t switch', () => tryPlain()]];
/* The plain file has the faces and nothing else to customise, for watches that will not switch the full one */
let simple = false; try { simple = localStorage.getItem('plain') === '1'; } catch { }
function tryPlain() {
  const go = v => () => { simple = v; try { v ? localStorage.setItem('plain', '1') : localStorage.removeItem('plain'); } catch { } sendFaces(last1); };
  if (simple) ask('You already have the plain version', 'Your watch has the faces without the colour, background and on/off choices. You can go back to the full version.', [['Close'], ['Send the full version', go(false), 1]]);
  else ask('Send a plain version?', 'It lets you switch between your faces on the watch, but leaves out the colour, background and on/off choices there. You can still change all of that in this app.', [['Not now'], ['Send it', go(true), 1]]);
}
/* The chosen face goes alone, so it is there in seconds; the others follow in one go, see live.rest */
async function pack(first, step = () => { }) {
  const set = [first]; step(.4); await baked(first);
  return set;
}
const wornNow = (on, all) => { const id = on.from || on.design.id; return all.find(r => r.id === id) || { ...on, id }; };     // its saved face, or the copy if that was deleted
const plus = n => n > 1 ? ` and ${n - 1} more` : '', HOW = n => (n > 1 ? `Your watch now holds ${n} faces${n === MOST ? ', favourites first' : ''}. To switch between them, long-press` : 'To change it on the watch, long-press') + ' the watch face and tap Customise.';
async function sendFaces(first) {
  last1 = first; const bar = mk('progress', { value: .02, max: 1 }); ask(live.busy ? 'Finishing the last update' : 'Drawing your face', bar, []);
  try {
    await live.quiet();
    $('dlgT').textContent = 'Drawing your face'; const all = setOf(first, await everyFace()), set = await pack(first, v => bar.value = .02 + v * .16);
    if (!Native) return ask('This is the preview version', ['You can design here, but only the phone app can put faces on your watch.', 'In the app, this button builds the watch face, checks it and installs it over Bluetooth.'], [['Pretend it’s on my watch', async () => { sent = { ...await record(all, all, ''), baked: first.baked }; worn(); toast('The home screen now matches this face.'); }], ['OK', null, 1]]);
    $('dlgT').textContent = SAY.packing[0]; bar.value = SAY.packing[1]; await fonts; sent = await deliver(set, all); sent.total = all.length;
  } catch (e) { onWatch('error', e.message || 'The watch face could not be made.'); }
}
const remember = v => { try { v ? localStorage.setItem('home', JSON.stringify(v)) : localStorage.removeItem('home'); } catch { } }, caption = (name, n) => { const b = $('worn'); b.hidden = !name; b.disabled = !(n > 1); b.textContent = name ? (elsewhere ? 'Your watch is showing another watch face. From Stylise it has: ' : 'On your watch: ') + name + plus(n) : ''; };
let elsewhere = false; const label = on => { if (!on) return caption(); caption(on.design.name, on.count); if (live.busy && on.more) { $('worn').textContent = 'On your watch: ' + on.design.name + '. Your other faces are on their way.'; $('worn').disabled = true; } };
/* The watch can't tell the phone which of its faces was picked under Customise, so the person can */
$('worn').onclick = async () => {
  const on = await getOn(), all = await everyFace(), have = (on?.keys || '').split(',').concat(on?.keys?.endsWith('!') ? on.keys.slice(0, -1).split(',') : []), here = all.filter(r => have.includes(keyOf(r) + r.design.name)); if (!on || here.length < 2) return;
  const swap = r => async () => { $('dlg').close(); if (r.id === (on.from || on.design.id)) return; await baked(r); const i = await loadPic(r.pic).catch(() => null); await arrived({ ...on, from: r.id, design: copy(r.design), pic: r.pic, tiny: i ? tiny(i) : '', baked: r.baked, proof: await proofOf(r.design), at: Date.now() }); toast('The app now shows ' + r.design.name); };
  ask('Which one is your watch showing?', ['If you switched faces on the watch, tap the one it shows now. Nothing is sent.', ...here.map(r => mk('button', { className: 'opt', textContent: r.design.name, 'aria-pressed': r.id === (on.from || on.design.id), onclick: swap(r) }))], [...HELP, ['Close']]);
};
/* Shows what the phone already knows at once; the live, ticking version follows */
async function dressHome(on) {
  if (!on) { plain(); caption(); remember(); if (hero || !$('heroWatch').querySelector('.first')) { hero = null; $('heroWatch').replaceChildren(picture('samples/hero.webp')); $('heroWatch').firstChild.classList.add('first'); } return; }
  const d = on.design; if (on.tiny === undefined) { const i = await loadPic(on.pic).catch(() => null); on.tiny = i ? tiny(i) : ''; } const b = await baked(on); await loadFonts('', fontsOf(d)); if (!$('start').hidden) { skin(d.palette, d.look, on.tiny); label(on); const q = on.proof; hero = mount($('heroWatch'), q ? { xml: q.xml, imgs: {} } : compile(d), q ? { ...q.imgs, ...b } : b); hero.tick(readings(), 0); }
  remember({ palette: d.palette, look: d.look, pic: on.tiny, name: d.name, count: on.count || 1, still: b.still });
}
/* ---------- live: the face on the watch follows the editor ----------
   The watch can only swap a whole face for another, so every update is a small new watch face, sent once the hand rests.
   While editing only this one face travels; the full set goes back when the editor closes. */
const live = (() => {
  let on = null, want = true, timer = 0, busy = null, hear = null, alone = false, tries = 0, last = {}, note = ''; try { want = localStorage.getItem('live') !== '0'; } catch { }
  const whose = () => on && (on.from || on.design.id), mine = () => !!(Native && on && D && !$('edit').hidden && whose() === D.id), now = () => ({ id: D.id, design: copy(D), pic: picData, at: Date.now() });
  const say = s => { note = s; const b = $('live'); b.hidden = !mine(); b.setAttribute('aria-checked', want); b.dataset.s = want ? s : 'off'; $('liveT').textContent = !want ? 'Live off' : { wait: 'Updating watch', send: 'Updating watch', ok: 'Watch updated', bad: 'Not reached' }[s] || 'Live on watch'; if (mine() && want) $('watchState').textContent = s === 'bad' ? 'Your changes are saved here. The watch gets them as soon as it answers.' : 'Your changes go to the watch by themselves.'; };
  /* The parts of the drawing that did not change are used again */
  async function draw(r) {
    const k = picKey(r.design) + r.pic.length + r.pic.slice(-200), pic = await loadPic(r.pic).catch(() => null); if (last.k !== k) { const L = layersOf(r.design, pic); last = { k, bg: L.bg.toDataURL('image/webp', .92), aod: L.aod.toDataURL('image/webp', 1), fg: L.fg ? L.fg.toDataURL('image/webp', .92) : '' }; }
    const { bg, aod, fg } = last; r.shot = await snapshot(r.design, { bg, fg }, 320); const s = canvas(300); s.getContext('2d').drawImage(r.shot, 0, 0, 300, 300); r.baked = { key: keyOf(r), bg, aod, fg, still: s.toDataURL('image/webp', .86) }; r.tiny = pic ? tiny(pic) : '';
  }
  async function send(set, all) {
    const r = set[0]; await fonts; if (set.length < 2) await draw(r); else for (const q of set) { await baked(q); await new Promise(k => setTimeout(k)); }
    let rec; const go1 = () => new Promise((ok, no) => { hear = (s, d) => { if (s === 'done') ok(d); else if (s === 'error') no(Error(d)); }; deliver(set, all).then(q => { rec = q; }, no); }).finally(() => { hear = null; });
    const word = await go1().catch(e => { if (picky(e.message)) return go1(); throw e; });
    while (!rec) await new Promise(k => setTimeout(k, 20)); on = rec; await store('readwrite', s => s.put(on)); await drop(); if (set.length < 2) await keepFace({ id: r.id, design: r.design, pic: r.pic, baked: r.baked, at: r.at }); alone = set.length < 2; return /^Raise|^$/.test(word || '') ? '' : word;      // the watch says so if another face is showing there
  }
  const run = f => busy = f().finally(() => { busy = null; });
  function go() {
    clearTimeout(timer); if (busy || !want || !mine()) return; const r = now(), k = keyOf(r); if (k === keyOf(on)) return say('ok'); say('send');
    run(async () => send([r], setOf(r, await everyFace()))).then(hint => { tries = 0; if (mine() && keyOf(now()) !== k) go(); else if (mine()) { say('ok'); if (hint) { $('watchState').textContent = hint; toast(hint); } } else rest(); }, e => { console.warn('Live update:', e.message); if (!mine()) return rest(); say('bad'); if (++tries < 4) timer = setTimeout(go, tries * 8000); });
  }
  /* The editor is closed: give the watch its whole set again */
  async function rest() {
    if (!Native || busy || !$('edit').hidden || $('dlg').querySelector('progress')) return; const all = await everyFace(), o = await getOn(); if (!o || busy || !(o.more || (alone && want))) return; const set = setOf(want ? wornNow(o, all) : { ...o, id: o.from || o.design.id }, all); alone = false; if (keysOf(set) === o.keys) return;      // with live off, unsent changes stay here
    const going = run(() => send(set, set)); if (!$('start').hidden) label(o); going.then(() => { if (!$('start').hidden) drawMine(); }, e => { console.warn('Live update:', e.message); if (!$('start').hidden) drawMine(); });
  }
  $('live').onclick = () => { want = !want; try { want ? localStorage.removeItem('live') : localStorage.setItem('live', '0'); } catch { } if (want) { tries = 0; say(''); go(); } else { clearTimeout(timer); say('off'); $('watchState').textContent = 'Changes wait until you tap Put on watch.'; } };
  return {
    get busy() { return !!busy; }, get on() { return want; }, get follows() { return want && mine() && note !== 'bad'; }, hear: (s, d) => hear ? (hear(s, d), true) : false,
    touch() { if (!mine()) return say(''); if (!want) return say('off'); if (keyOf(now()) === keyOf(on)) { if (!busy) say(note === 'send' || note === 'wait' ? 'ok' : note === 'bad' ? '' : note); return; } tries = 0; say(busy ? 'send' : 'wait'); clearTimeout(timer); timer = setTimeout(go, 700); },
    async enter() { on = null; say(''); const o = await store('readonly', s => s.get(ON)).catch(() => null); if ($('edit').hidden) return; on = o || null; note = ''; live.touch(); },
    leave() { clearTimeout(timer); if (want && mine() && keyOf(now()) !== keyOf(on)) alone = true; $('live').hidden = true; }, rest,
    async quiet() { clearTimeout(timer); while (busy) await busy.catch(() => { }); }, sent(r) { on = r; alone = false; tries = 0; note = 'ok'; if (mine()) say(want ? 'ok' : 'off'); }
  };
})();

window.onWatch = (state, detail) => {         // called by the phone app
  if (state === 'watch') return connected(JSON.parse(detail)); if (state === 'setup') return welcome.on(JSON.parse(detail)); if (state === 'app') return welcome.app(JSON.parse(detail));
  if (state === 'now') return settle(JSON.parse(detail));
  if (state !== 'status' && live.hear(state, detail)) return;            // an update that travels by itself: no window
  if (SAY[state]) { const [t, v] = SAY[state]; $('dlgT').textContent = t; const p = $('dlgB').querySelector('progress'); if (p) p.value = v; return; }
  if ((state === 'done' || state === 'error') && !sent && !$('dlg').querySelector('progress')) { if (state === 'done') getWait().then(w => w && arrived({ ...w, id: ON })); else drop(); return; }      // started before the page was opened again
  if (state === 'error' && last1 && picky(detail)) { sent = null; return sendFaces(last1); }
  if (state === 'error') { sent = null; drop(); }
  if (state === 'done') { const n = sent?.total || sent?.count || 1, plain = n < 2 && !!FIXED[sent?.design.face], editing = !$('edit').hidden; worn().then(() => live.rest()); ask('It’s on your watch', [detail || 'Raise your wrist to see it.', ...(live.on && editing ? ['Keep editing: your changes now reach the watch by themselves.'] : []), ...(n > 1 ? [`Your other ${n > 2 ? n - 1 + ' faces follow' : 'face follows'} ${editing ? 'when you leave this page' : 'by themselves in a moment'}. Then you can switch between them: long-press the watch face and tap Customise.`] : plain ? [] : [HOW(1)])], [['Done', () => live.rest(), 1]]); } else if (state === 'status') $('watchState').textContent = detail; else ask('That didn’t work', detail, [['Close'], Native?.setupStart && /isn.t installed on it/.test(detail) ? ['Install it now', () => welcome.begin(), 1] : ['Try again', () => last1 && sendFaces(last1), 1]]);
};
$('send').onclick = () => sendFaces(nowRec());
$('resend').onclick = async () => { const on = await store('readonly', s => s.get(ON)), all = await everyFace(); if (on) sendFaces(wornNow(on, all)); };

window.openPicture = u => leaveEdit(() => { $('intro')?.remove(); welcome.leave(); from6 = false; usePicture(u); });   // a picture shared from the gallery

/* ---------- start screen ---------- */
let swap = false; $('pickPic').onclick = () => { swap = false; $('picFile').click(); };
$('picFile').onchange = async e => { const f = e.target.files[0]; e.target.value = ''; if (!f) return; const u = URL.createObjectURL(f); if (swap && D) { try { img = await loadPic(u); picData = packPic(img); layerKey = ''; change(() => { D.bg.kind = 'photo'; D.bg.zoom = 1; D.bg.x = D.bg.y = 0; }); toast('Picture changed. The outline was redrawn too.'); } catch { toast('That picture could not be opened. Try a JPG or PNG.'); } } else usePicture(u); };
const back = () => leaveEdit(() => { if (!$('edit').hidden && from6 && theme) { from6 = false; showSix(); } else show('start'); }); document.querySelectorAll('[data-go]').forEach(b => b.onclick = back); window.goBack = () => { const w = $('dlg').open ? null : account.back() ?? welcome.back(); if (w !== null) return w; if ($('dlg').open) { $('dlg').close(); return true; } if (!$('start').hidden) return false; back(); return true; };
const STAR = 'M12 2.6l2.9 6 6.5.9-4.7 4.6 1.1 6.5L12 17.5l-5.8 3.1 1.1-6.5L2.6 9.500l6.5-.9z';
const openFace = async r => { await fonts; img = await loadPic(r.pic).catch(() => null); picData = r.pic; from6 = false; openEditor(copy(r.design)); };
/* The watch at the top opens its own face. Before there is one, it opens the face in its picture */
$('heroBody').onclick = async () => { const on = await getOn(); if (on) return openFace(wornNow(on, await everyFace())); await fonts; const i = await loadPic('samples/star.jpg').catch(() => null); if (!i) return; img = i; picData = packPic(i); const c = canvas(N); placePhoto(c.getContext('2d'), i, { zoom: 1, x: 0, y: 0 }, C, C, C); const a = analyse(c); from6 = false; openEditor(generate({ a, palette: paletteFrom(a), look: pickLook(a) }).find(d => d.face === 'bold')); };
function tile(r) {
  const w = mk('div', { className: 'watch' }), open = () => openFace(r), n = r.design.name, b = mk('button', { className: 'open', onclick: open }, wear(w));
  const like = async () => { try { await patch(r.id, q => ({ ...q, fav: !r.fav })); } catch { } toast(r.fav ? 'Moved to your saved faces' : 'Added to your favourites'); drawMine(); }, star = mk('button', { className: 'star', 'aria-pressed': !!r.fav, onclick: like }); star.innerHTML = `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${STAR}"/></svg>`;
  const more = mk('button', { className: 'more', textContent: '⋯', onclick: () => ask(n, 'What would you like to do?', [['Share', () => shareFace(r.design, r.pic)], ['Rename', () => rename1(r)], ['Copy', async () => { const id = uid() + uid(); await store('readwrite', s => s.put({ ...r, id, fav: false, design: { ...r.design, id, name: (n + ' copy').slice(0, 30) }, at: Date.now() })); drawMine(); }], ['Delete', async () => { await store('readwrite', s => s.delete(r.id)); drawMine(); }], ['Put on watch', () => sendFaces(r), 1]]) });
  b.setAttribute('aria-label', 'Open ' + n); more.setAttribute('aria-label', 'More for ' + n); star.setAttribute('aria-label', 'Favourite: ' + n); return { r, w, el: mk('figure', {}, b, star, more, mk('figcaption', { textContent: n })) };
}
function rename1(r) {
  const i = mk('input', { className: 'field', value: r.design.name, maxLength: 30, autocomplete: 'off' }); i.setAttribute('aria-label', 'New name'); const name = q => ({ ...q, design: { ...q.design, name: i.value.trim() } });
  const go = async () => { if (!i.value.trim() || i.value.trim() === r.design.name) return; try { const on = await store('readonly', s => s.get(ON)); await patch(r.id, name); if (on && (on.from || on.design.id) === r.id) await patch(ON, name); toast('Renamed'); } catch { toast('The name could not be saved.'); } drawMine(); };
  i.onkeydown = e => { if (e.key === 'Enter') { e.preventDefault(); $('dlg').close(); go(); } }; ask('Rename this face', i, [['Cancel'], ['Save', go, 1]]); i.focus(); i.select();
}
let round = 0;
/* ---------- tiles that follow the face (web/tiles.js draws them, app/wear shows them) ---------- */
const matching = (() => {
  const KINDS = Object.keys(TILES), get = (k, d) => { try { return JSON.parse(localStorage.getItem(k)) ?? d; } catch { return d; } }, put = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch { } };
  let apps = (a => Array.isArray(a) && a.length ? a.filter(k => APPS.includes(k)).slice(0, 8) : [...PICKED])(get('tileApps')), goal = clamp(+get('tileGoal', 6000) || 6000, 1000, 40000), at = 0, timer = 0, peekT = 0, going = false;
  const sample = () => ({ ...FILL, goal: goal.toLocaleString(), stepsP: 6482 / goal }), toCanvas = async u => { const i = await loadPic(u), c = canvas(N); c.getContext('2d').drawImage(i, 0, 0, N, N); return c; };
  const round = (look, k) => { const c = tileShot(look, k, sample()); c.setAttribute('role', 'img'); c.setAttribute('aria-label', TILES[k] + ' tile'); return c; };
  /* the face in the editor, as tiles: tap for the next one */
  function peek() {
    const b = $('tileView'); b.hidden = !(tileMode && D); $('stage').style.visibility = b.hidden ? '' : 'hidden'; if (b.hidden) return; clearTimeout(peekT);
    const go = async () => { if (!tileMode || !D) return; const d = copy(D), pic = img; await loadFonts('', tileFonts(d)); if (!tileMode || !D) return; b.replaceChildren(round(tileLook(d, pic, apps), KINDS[at])); b.setAttribute('aria-label', TILES[KINDS[at]] + ' tile. Tap for the next tile.'); };
    b.firstChild ? peekT = setTimeout(go, 140) : go();
  }
  for (const k of ['pointerdown', 'pointermove', 'pointerup']) $('tileView').addEventListener(k, e => e.stopPropagation());      // the face underneath must not be dragged
  $('tileView').onclick = () => { at = (at + 1) % KINDS.length; clearTimeout(peekT); $('tileView').replaceChildren(); peek(); toast(TILES[KINDS[at]]); };
  const lookOf = async r => tileLook(r.design, null, apps, await toCanvas(r.baked.bg));
  async function home(on) {
    $('tilesBox').hidden = !on; if (!on) return; await baked(on); await loadFonts('', tileFonts(on.design)); const look = await lookOf(on); $('tilesRow').replaceChildren(...KINDS.map(k => mk('figure', {}, round(look, k), mk('figcaption', { textContent: TILES[k] })))); $('tilesGoal').textContent = `Step goal: ${goal.toLocaleString()}`;
  }
  /* Sent on their own, after the face has arrived, so that they never slow it down. The first look is the one the tiles wear. */
  async function toWatch() {
    if (!Native?.tiles || going) return; if (live.busy) return soon(); going = true;
    try {
      const on = await getOn(); if (!on) return; const all = await everyFace(), first = wornNow(on, all), have = (on.keys || '').replace(/!$/, '').split(','), set = [first, ...all.filter(r => r.id !== first.id && have.includes(keyOf(r) + r.design.name))].slice(0, MOST), key = JSON.stringify([2, goal, apps, set.map(r => keyOf(r) + r.design.name)]); if (key === get('tilesSent')) return;
      const looks = []; for (const r of set) { await baked(r); await loadFonts('', tileFonts(r.design)); looks.push(await tileParcel(await lookOf(r))); await new Promise(k => setTimeout(k)); }
      if (Native.tiles(JSON.stringify({ v: 1, goal, cell: CELL, across: ACROSS, sheet: SHEET, looks })) !== false) put('tilesSent', key);
    } catch (e) { console.warn('Tiles:', e.message); } finally { going = false; }
  }
  const soon = () => { clearTimeout(timer); timer = setTimeout(toWatch, 2500); }, redo = async () => { soon(); if (!$('start').hidden) home(await getOn()); };
  $('tilesApps').onclick = async () => {
    let pick = [...apps]; const on = await getOn(), look = on ? await lookOf({ design: on.design, baked: await baked(on) }) : null, box = mk('div', { className: 'apppick' }), draw = () => box.replaceChildren(...APPS.map((k, n) => { const c = canvas(CELL), b = mk('button', { 'aria-pressed': pick.includes(k), onclick: () => { if (pick.includes(k)) { if (pick.length > 1) pick = pick.filter(x => x !== k); } else if (pick.length < 8) pick.push(k); else return toast('Eight is the most. Take one out first.'); draw(); } }); if (look) c.getContext('2d').drawImage(look.icons, n % ACROSS * CELL, Math.floor(n / ACROSS) * CELL, CELL, CELL, 0, 0, CELL, CELL); b.append(c, APPNAME[k]); return b; }));
    draw(); ask('Apps on your tile', ['Pick up to eight. The first one goes in the middle.', box], [['Cancel'], ['Done', () => { apps = pick; put('tileApps', apps); redo(); }, 1]]);
  };
  $('tilesGoal').onclick = () => { const i = mk('input', { className: 'field', type: 'number', inputMode: 'numeric', min: 1000, max: 40000, step: 500, value: goal }); i.setAttribute('aria-label', 'Steps a day'); ask('Steps a day', i, [['Cancel'], ['Save', () => { goal = clamp(Math.round(+i.value) || goal, 1000, 40000); put('tileGoal', goal); redo(); }, 1]]); };
  return { peek, home, soon };
})();
async function drawMine() {
  const mine = ++round, stale = () => mine !== round || $('start').hidden; let on = null; try { on = await store('readonly', s => s.get(ON)); } catch { } if (stale()) return; await dressHome(on); matching.home(on).catch(e => console.warn('Tiles:', e.message));
  const all = await everyFace(); if (stale()) return; const tiles = all.map(tile), favs = tiles.filter(t => t.r.fav), rest = tiles.filter(t => !t.r.fav);
  for (const [box, grid, l] of [['favBox', 'favs', favs], ['mineBox', 'mine', rest]]) { $(box).hidden = !l.length; $(grid).replaceChildren(...l.map(t => t.el)); }
  $('resend').hidden = live.busy || !on || !all.length || (on.keys === keysOf(setOf(wornNow(on, all), all)) && !(on.proof && on.proof.xml !== compile(on.design).xml));      // also when this version of the app draws the face differently
  for (const { r, w } of tiles) if (r.baked) w.replaceChildren(picture(r.baked.still));                   // ready pictures first, all at once
  for (const { r, w } of tiles) { const old = r.baked?.key === keyOf(r); if (old) continue; await new Promise(k => setTimeout(k, 30)); if (stale()) return; const b = await baked(r); w.replaceChildren(picture(b.still)); }
}
for (const b of document.querySelectorAll('[data-face]')) b.onclick = async () => { await fonts; img = null; picData = ''; from6 = false; openEditor(buildFace(b.dataset.face)); };
const SAMPLES = ['star', 'ridges', 'aurora', 'night'];
$('samples').replaceChildren(...SAMPLES.map(s => { const b = mk('button', { onclick: () => usePicture(`samples/${s}.jpg`) }); b.style.backgroundImage = `url(samples/${s}.jpg)`; b.setAttribute('aria-label', 'Use the ' + s + ' picture'); return b; }));
/* one clock for everything on screen */
/* Time as the editor's preview sees it: normally now, or the last seconds of the hour while that is being played */
let play = null; const now = () => { if (!play) return new Date(); const t = performance.now() - play[1]; if (t > 12000) play = null; return play ? new Date(play[0] + t) : new Date(); };
let last = 0; const loop = t => { requestAnimationFrame(loop); if (document.hidden) return; if (aod !== aodTo) { aod = clamp(aod + (aodTo ? .07 : -.07), 0, 1); if (aodTo ? aod > .97 : aod < .03) aod = aodTo; } else if (t - last < (D ? 60 : 200)) return; last = t; const S = readings(now()); if (D && view) view.tick(S, aod < .5 ? 2 * aod * aod : 1 - (2 - 2 * aod) ** 2 / 2); else if (!$('start').hidden && hero) hero.tick(S, 0); else tiles.forEach(v => v.tick(S, 0)); };
(async () => {
  document.querySelectorAll('.body').forEach(dress); setWatch(model); let k = null; try { k = JSON.parse(localStorage.getItem('home')); localStorage.removeItem('skin'); } catch { }
  if (k?.palette && Object.keys(TOKENS).every(t => /^#[0-9A-F]{6}$/i.test(k.palette[t]))) { skin(k.palette, k.look, /^data:image\/jpeg;base64,/.test(k.pic) ? k.pic : ''); caption(k.name, k.count); $('heroWatch').replaceChildren(picture(k.still)); }
  account.init(toast, async () => (await everyFace()).length); cloud.init({ all: async () => (await raw('readonly', s => s.getAll())).filter(r => !LOCAL.includes(r.id)), put: r => raw('readwrite', s => s.put(r)), del: id => raw('readwrite', s => s.delete(id)), refresh: () => { if (!$('start').hidden) drawMine(); } });
  requestAnimationFrame(loop); if (Native?.ready) Native.ready(); await drawMine(); if (Native?.watchNow) Native.watchNow(); setTimeout(() => live.rest(), 4000); matching.soon(); unfinished();
})();
}
