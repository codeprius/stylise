/* The opening: a watch ticks its last five seconds, and when the hands meet at 12 the dial opens into the app.
   The app loads underneath meanwhile, so this never waits for it. A tap skips it. */
{
  const box = document.getElementById('intro'), end = () => box.remove(), root = document.documentElement, TICK = 210;
  if (matchMedia('(prefers-reduced-motion:reduce)').matches) end();
  else {
    let model = 'w4'; try { model = localStorage.getItem('watch') || 'w4'; const k = JSON.parse(localStorage.getItem('home')); if (k?.palette && /^#[0-9A-F]{6}$/i.test(k.palette.accent)) root.style.setProperty('--accent', k.palette.accent); } catch { }
    const marks = Array.from({ length: 60 }, (_, i) => `<path d="M0 -${i % 5 ? 188 : 190}V-${i % 15 ? i % 5 ? 182 : 170 : 160}" stroke="${i % 5 ? '#5a6165' : '#e9ecea'}" stroke-width="${i % 15 ? i % 5 ? 2 : 5 : 8}" stroke-linecap="round" transform="rotate(${i * 6})"/>`).join(''), hand = (id, len, w, c, a) => `<g id="${id}" style="transform:rotate(${a}deg)"><path d="M0 26V-${len}" stroke="${c}" stroke-width="${w}" stroke-linecap="round"/></g>`;
    box.innerHTML = `<div class="body">${caseSvg(model)}<div class="watch"><svg viewBox="-225 -225 450 450">${marks}${hand('iH', 100, 13, '#e9ecea', 359.5)}${hand('iM', 158, 9, '#e9ecea', 353.5)}${hand('iS', 182, 4, 'var(--accent)', 330)}<circle r="11" fill="var(--accent)"/><circle r="4" fill="#07090a"/></svg></div></div>`;
    const go = (id, from, to, delay, ms = 130) => box.querySelector('#' + id).animate([{ transform: `rotate(${from}deg)` }, { transform: `rotate(${to + (to - from) * .22}deg)`, offset: .6 }, { transform: `rotate(${to}deg)` }], { duration: ms, delay, fill: 'forwards', easing: 'ease-out' });
    for (let i = 0; i < 5; i++) go('iS', 330 + i * 6, 336 + i * 6, 160 + i * TICK);
    const noon = 160 + 4 * TICK; go('iM', 353.5, 360, noon); go('iH', 359.5, 360, noon);
    const r = Math.hypot(innerWidth, innerHeight) / 2 + 40, far = { delay: noon + 260, duration: 460, fill: 'forwards', easing: 'cubic-bezier(.6,0,.3,1)' };
    box.querySelector('.body').animate([{ transform: 'none' }, { transform: `scale(${(r * 2 / Math.min(innerWidth * .54, 250)).toFixed(2)})` }], far);
    box.animate([{ '--hole': '0px' }, { '--hole': r + 'px' }], far).finished.then(end, end);
    box.onpointerdown = end; setTimeout(end, 3500);
  }
}
