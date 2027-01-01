/* The first screen, in red and gold: one big button puts Stylise on the watch. The app loads underneath meanwhile. */
const welcome = (() => {
  const $ = id => document.getElementById(id), box = $('welcome'), app = window.SlipringNative, can = !!app?.setupStart, under = [...document.querySelectorAll('main.screen')];
  let name = '', has = false, old = false, step = '', bars = null, slow = 0, gilt = false;
  const marks = $('wMarks'); marks.innerHTML = Array.from({ length: 60 }, (_, i) => `<path d="M0 -${i % 5 ? 143 : 145}V-${i % 5 ? 135 : 128}" stroke-width="${i % 5 ? 2 : 4}" transform="rotate(${i * 6})"/>`).join('');
  const lit = n => { [...marks.children].forEach((m, i) => m.classList.toggle('on', i < n)); };
  /* engine-turned rays behind the watch, like the ones cut into a real dial */
  const back = () => rays($('wBack'), $('wGo'));
  function rays(c, from) {
    const w = innerWidth, h = innerHeight, d = Math.min(2, devicePixelRatio || 1), r = from.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2, far = Math.hypot(w, h); c.width = w * d; c.height = h * d;
    const g = c.getContext('2d'); g.scale(d, d); g.translate(x, y); for (let i = 0; i < 120; i++) { g.save(); g.rotate(i * Math.PI / 60); for (const [o, s] of [[0, 'rgba(25,0,3,.34)'], [1.2, 'rgba(255,196,110,.13)']]) { g.strokeStyle = s; g.lineWidth = 1; g.beginPath(); for (let q = 60; q < far; q += 7) { const v = Math.sin(q / 46) * (3 + q * .028) + o; q > 60 ? g.lineTo(q, v) : g.moveTo(q, v); } g.stroke(); } g.restore(); }
  }
  const words = (t, s = '') => { $('wT').textContent = t; $('wS').textContent = s; };
  const whose = () => name ? name.replace(/\s*\(.{2,6}\)$/, '') : 'your watch';
  function rest() {                         // nothing going on
    step = ''; box.classList.remove('busy'); lit(has ? 60 : 0); $('wPair').hidden = true; $('wAlt').hidden = false;
    if (has && old) { words('Update watch', 'Adds tiles'); $('wState').textContent = `The Stylise app on ${whose()} is from before tiles. Updating keeps your face.`; $('wAlt').textContent = 'Not now'; }
    else if (has) { words('Open Stylise', 'Ready'); $('wState').textContent = `Stylise is on ${whose()}.`; $('wAlt').textContent = 'Install it on the watch again'; }
    else { words('Install on watch', 'Tap to start'); $('wState').textContent = name ? `${whose()} is connected. It needs Stylise once.` : 'Puts Stylise on your watch, straight from this phone.'; $('wAlt').textContent = 'Skip and start designing'; }
  }
  function begin() {
    if (!can) { sheet('note'); return; }
    $('wErr').textContent = ''; box.classList.add('busy'); words('Looking', 'for your watch'); $('wAlt').hidden = false; $('wAlt').textContent = 'Cancel'; $('wState').textContent = 'Keep phone and watch on the same Wi‑Fi.'; step = 'look'; app.setupStart();
  }
  function sheet(kind) { for (const k of ['pair', 'port', 'note']) $('w-' + k).hidden = k !== kind; $('wPair').hidden = false; if (kind !== 'note') $('wAlt').hidden = true; clearTimeout(slow); if (kind === 'pair') slow = setTimeout(() => $('wFar').hidden = false, 9000); }
  const stop = () => { app?.setupStop?.(); clearTimeout(slow); rest(); };
  function on(s) {                          // news from the phone app
    if (!step && s.step !== 'done') return; if (s.step !== 'pair') clearTimeout(slow); const was = step; if (s.step !== 'error') step = s.step; if (s.name) name = name || s.name;
    if (s.step === 'look') { $('wPair').hidden = true; box.classList.add('busy'); words('Looking', 'for your watch'); }
    else if (s.step === 'pair') { if ($('w-pair').hidden || $('wPair').hidden) { sheet('pair'); $('wCode').value = ''; code(); } $('wFound').textContent = s.found ? 'Watch found. Type its code.' : 'Waiting for the code on your watch'; $('wFound').classList.toggle('yes', !!s.found); box.classList.remove('busy'); if (s.found) { $('wFar').hidden = true; if (!$('wCode').value) $('wCode').focus(); } }
    else if (s.step === 'pairing') { $('wErr').textContent = ''; $('wFound').textContent = 'Introducing your phone to the watch'; }
    else if (s.step === 'port') { sheet('port'); box.classList.remove('busy'); $('wAddr2').value = s.host ? s.host + ':' : ''; $('wAddr2').focus(); }
    else if (s.step === 'copy') { $('wPair').hidden = true; $('wAlt').hidden = true; box.classList.remove('busy'); lit(Math.round(s.part * .6)); words(s.part + '%', 'sending'); $('wState').textContent = `Sending Stylise to ${whose()}. Keep it close.`; }
    else if (s.step === 'finish') { lit(60); box.classList.add('busy'); words('Installing', 'almost there'); $('wState').textContent = 'The watch is unpacking it. This can take a minute.'; }
    else if (s.step === 'done') { has = true; old = false; rest(); words('Open Stylise', 'Installed'); $('wState').textContent = 'Done. You can turn off Wireless debugging on the watch again.'; $('wAlt').hidden = true; box.classList.add('won'); setTimeout(() => box.classList.remove('won'), 1400); }
    else if (s.step === 'error') { if (was === 'pairing' || was === 'pair') { $('wErr').textContent = s.message; $('wCode').value = ''; code(); step = 'pair'; } else if (was === 'port') $('wErr2').textContent = s.message; else { rest(); words('Try again', ''); $('wState').textContent = s.message; } }
  }
  const code = () => { const v = $('wCode').value = $('wCode').value.replace(/\D/g, '').slice(0, 6); [...$('wBoxes').children].forEach((b, i) => { b.textContent = v[i] || ''; b.classList.toggle('now', i === v.length); }); if (v.length === 6) { const at = $('wFar').hidden ? '' : $('wAddr').value.trim(); if (!$('wFar').hidden && !at && !$('wFound').classList.contains('yes')) { $('wErr').textContent = 'Also type the address the watch shows with the code.'; $('wAddr').focus(); return; } step = 'pairing'; $('wCode').blur(); app?.setupPair(v, at); } };
  function show() { box.hidden = false; box.classList.remove('gone'); under.forEach(m => m.inert = true); red(); back(); rest(); }
  const red = () => { gilt = true; app?.theme?.('#5c0810', true); }, normal = () => { gilt = false; if (bars) app?.theme?.(...bars); };
  function leave() { clearTimeout(slow); if (!account.next()) { under.forEach(m => m.inert = false); normal(); } const end = () => box.hidden = true; if (matchMedia('(prefers-reduced-motion:reduce)').matches) return end(); box.classList.add('gone'); setTimeout(end, 520); }
  $('wBoxes').innerHTML = '<i></i>'.repeat(6); $('wCode').oninput = code; $('wAddr').onchange = () => { if ($('wCode').value.length === 6) code(); };
  $('wGo').onclick = () => { if (has && !old && !step) return leave(); if (step && step !== 'done') return; if (step === 'done') return leave(); begin(); };
  $('wAlt').onclick = () => step ? stop() : has && old ? leave() : has ? (has = false, begin()) : leave(); $('wNo').onclick = $('wNo2').onclick = stop; $('wOk').onclick = () => { $('wPair').hidden = true; leave(); };
  $('wGo2').onclick = () => { $('wErr2').textContent = ''; step = 'port'; app.setupConnect($('wAddr2').value.trim()); }; addEventListener('resize', () => { if (!box.hidden) back(); });
  if (location.hash === '#studio') box.hidden = true; else show();
  return {
    on, show, begin: () => { has = false; show(); begin(); }, leave: () => { if (!box.hidden) leave(); }, open: () => !box.hidden,
    app: a => { name = a.name || name; has = a.installed; old = !!a.old; if (!box.hidden && !step) rest(); }, back: () => { if (box.hidden) return null; if (step && step !== 'done' || !$('wPair').hidden) { stop(); return true; } return false; },
    bars: (...b) => { bars = b; if (!gilt) app?.theme?.(...b); }, red, normal, rays
  };
})();
