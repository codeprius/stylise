/* Accounts and the cloud copy of the faces: Firebase Authentication and Firestore, through their plain web addresses.
   The phone's own copy always comes first; this compares it with what was last sent and exchanges only the differences. */
const cloud = (() => {
  const app = window.SlipringNative, on = !!(CLOUD.project && CLOUD.key && app?.http), AUTH = 'https://identitytoolkit.googleapis.com/v1/accounts:', ROOT = `projects/${CLOUD.project}/databases/(default)/documents`, DB = `https://firestore.googleapis.com/v1/${ROOT}`, NOTE = '@cloud', PIECE = 900000;
  let me = null, token = '', until = 0, box = null, busy = null, again = 0, timer = 0, state = 'off', last = 0; const heard = new Set(), calls = new Map(); let n = 0;
  const say = (s, more = '') => { state = s; heard.forEach(f => f(s, more)); };
  class Fault extends Error { constructor(code, status = 0) { super(code); this.code = code; this.status = status; } }
  window.onHttp = (id, status, text) => { const c = calls.get(id); if (!c) return; calls.delete(id); let j = null; try { j = JSON.parse(text); } catch { } if (status >= 200 && status < 300) return c[0](j); const e = Array.isArray(j) ? j[0]?.error : j?.error; c[1](new Fault(status ? String(e?.message || e?.status || 'HTTP ' + status).split(' : ')[0] : 'OFFLINE', status)); };
  const http = (method, url, body, bearer = '') => new Promise((ok, no) => { const id = ++n; calls.set(id, [ok, no]); app.http(id, method, url, typeof body === 'string' ? body : body ? JSON.stringify(body) : '', bearer); });

  /* ---------- who is it ---------- */
  const keep = (r, via = me?.via || 'password') => { me = { via, uid: r.localId || r.user_id, email: r.email || me?.email || '', refresh: r.refreshToken || r.refresh_token }; token = r.idToken || r.id_token; until = Date.now() + (+(r.expiresIn || r.expires_in) - 300) * 1000; app.secret(JSON.stringify(me)); };
  const forget = () => { me = null; token = ''; app.secret(''); };
  const auth = (what, body) => http('POST', AUTH + what + '?key=' + CLOUD.key, body);
  /* Google: Android shows its own account sheet and hands over a short-lived token meant for this project; Firebase checks it and answers like any other sign-in.
     The random word (nonce) goes in with the request and must come back inside the token, so an old token can't be played again. */
  const SITE = `https://${CLOUD.project}.firebaseapp.com`; let shop = CLOUD.google || '', asked = null;
  window.onGoogle = t => { const q = asked; asked = null; if (!q) return; const r = JSON.parse(t); r.token ? q[0](r.token) : q[1](new Fault(r.error || 'GOOGLE_FAILED')); };
  async function google(only = '') {
    if (!shop) { const r = await auth('createAuthUri', { providerId: 'google.com', continueUri: SITE + '/__/auth/handler' }).catch(e => { throw e.code === 'OPERATION_NOT_ALLOWED' ? new Fault('GOOGLE_OFF') : e; }); shop = r?.authUri ? new URL(r.authUri).searchParams.get('client_id') || '' : ''; if (!shop) throw new Fault('GOOGLE_OFF'); }
    const nonce = [...crypto.getRandomValues(new Uint8Array(24))].map(b => b.toString(16).padStart(2, '0')).join(''), token = await new Promise((ok, no) => { asked?.[1](new Fault('GOOGLE_CANCELLED')); asked = [ok, no]; app.google(shop, nonce); });
    let said = {}; try { said = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))); } catch { } if (said.nonce !== nonce) throw new Fault('GOOGLE_FAILED'); if (only && String(said.email).toLowerCase() !== only.toLowerCase()) throw new Fault('GOOGLE_WRONG');
    const r = await auth('signInWithIdp', { postBody: `id_token=${encodeURIComponent(token)}&providerId=google.com`, requestUri: SITE, returnSecureToken: true }).catch(e => { throw e.code === 'OPERATION_NOT_ALLOWED' ? new Fault('GOOGLE_OFF') : e; }); if (!r?.idToken) throw new Fault(r?.needConfirmation ? 'GOOGLE_OTHER' : 'GOOGLE_FAILED'); return r;
  }
  async function pass() {
    if (!me) throw new Fault('SIGNED_OUT'); if (Date.now() < until) return token;
    try { keep(await http('POST', 'https://securetoken.googleapis.com/v1/token?key=' + CLOUD.key, 'grant_type=refresh_token&refresh_token=' + encodeURIComponent(me.refresh))); } catch (e) { if (/TOKEN_EXPIRED|USER_DISABLED|USER_NOT_FOUND|INVALID_REFRESH_TOKEN/.test(e.code)) { forget(); say('expired'); } throw e; } return token;
  }
  const ask = async (method, path, body) => { const t = await pass(); try { return await http(method, DB + path, body, t); } catch (e) { if (e.status !== 401) throw e; until = 0; return http(method, DB + path, body, await pass()); } };

  /* ---------- faces, there and back ---------- */
  const hex = async t => [...new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(t)))].map(b => b.toString(16).padStart(2, '0')).join('');
  const home = () => `/users/${me.uid}`, where = (kind, id) => `${ROOT}${home()}/${kind}/${id}`, S = v => ({ stringValue: v }), I = v => ({ integerValue: String(Math.round(v)) });
  const commit = writes => ask('POST', ':commit', { writes });
  async function pack(r) {                  // one face as it is stored: its drawing is left out, the phone makes that again
    const { baked, tiny, proof, pic = '', id, at = 0, ...rest } = r; rest.fav = !!rest.fav; const json = JSON.stringify(rest), pid = pic ? (await hex(pic)).slice(0, 40) : ''; return { id, at, json, pic, pid, sum: (await hex(json + pid)).slice(0, 24) };
  }
  const pieces = t => t.length ? Math.ceil(t.length / PIECE) : 0;
  async function getPic(pid, count) { let t = ''; try { for (let i = 0; i < count; i++) t += (await ask('GET', `${home()}/pics/${pid}-${i}`)).fields.data.stringValue; } catch (e) { if (e.status !== 404) throw e; return ''; } return t; }
  async function pull(note, mine) {
    let changed = 0;
    for (; ;) {
      const q = { from: [{ collectionId: 'faces' }], orderBy: [{ field: { fieldPath: 'saved' }, direction: 'ASCENDING' }], limit: 40 }; if (note.since) q.where = { fieldFilter: { field: { fieldPath: 'saved' }, op: 'GREATER_THAN', value: { timestampValue: note.since } } };
      const docs = (await ask('POST', home() + ':runQuery', { structuredQuery: q })).map(x => x.document).filter(Boolean);
      for (const d of docs) {
        const f = d.fields, id = decodeURIComponent(d.name.split('/').pop()), at = +f.at.integerValue, sum = f.sum?.stringValue || '', L = mine.get(id), dirty = L && L.sum !== note.seen[id], gone = f.gone?.booleanValue;
        if (L && L.sum === sum && !gone) note.seen[id] = sum;
        else if (dirty && L.at > at) note.seen[id] = 'theirs';                       // changed here since: ours goes up next
        else if (gone) { if (L) { await box.del(id); mine.delete(id); changed++; } delete note.seen[id]; }
        else if (!L && note.seen[id] === sum) { }                                    // deleted here: that goes up next
        else {
          const r = { ...JSON.parse(f.json.stringValue), id, at, pic: f.pid.stringValue ? await getPic(f.pid.stringValue, +f.parts.integerValue) : '' }; if (!Array.isArray(r.design?.parts)) continue;
          await box.put(r); mine.set(id, await pack(r)); note.seen[id] = sum; if (r.pic) note.pics[f.pid.stringValue] = pieces(r.pic); if (id[0] !== '@') changed++; else changed ||= .5;
        }
      }
      if (docs.length) note.since = docs.at(-1).fields.saved.timestampValue; await box.put(note); if (docs.length < 40) return changed;
    }
  }
  async function push(note, mine) {
    const used = new Set([...mine.values()].map(r => r.pid)); let sent = 0;
    for (const r of mine.values()) if (note.seen[r.id] !== r.sum) {
      const parts = pieces(r.pic);
      if (parts && !note.pics[r.pid]) { for (let i = 0; i < parts; i++) await commit([{ update: { name: where('pics', `${r.pid}-${i}`), fields: { data: S(r.pic.slice(i * PIECE, (i + 1) * PIECE)) } } }]); note.pics[r.pid] = parts; }
      await commit([{ update: { name: where('faces', r.id), fields: { json: S(r.json), pid: S(r.pid), parts: I(parts), at: I(r.at), sum: S(r.sum), gone: { booleanValue: false } } }, updateTransforms: [{ fieldPath: 'saved', setToServerValue: 'REQUEST_TIME' }] }]); note.seen[r.id] = r.sum; await box.put(note); sent++;
    }
    for (const id of Object.keys(note.seen)) if (!mine.has(id)) { await commit([{ update: { name: where('faces', id), fields: { gone: { booleanValue: true }, at: I(Date.now()) } }, updateTransforms: [{ fieldPath: 'saved', setToServerValue: 'REQUEST_TIME' }] }]); delete note.seen[id]; sent++; }
    for (const pid of Object.keys(note.pics)) if (!used.has(pid)) { await commit(Array.from({ length: note.pics[pid] }, (_, i) => ({ delete: where('pics', `${pid}-${i}`) }))); delete note.pics[pid]; }
    await box.put(note); return sent;
  }
  async function run(down) {
    const uid = me.uid, all = await box.all(); let note = all.find(r => r.id === NOTE); if (note?.uid !== uid) { note = { id: NOTE, uid, since: '', seen: {}, pics: {} }; down = true; }
    const mine = new Map(); for (const r of all) if (r.id !== NOTE) mine.set(r.id, await pack(r));
    if (!down && [...mine.values()].every(r => note.seen[r.id] === r.sum) && Object.keys(note.seen).every(id => mine.has(id))) return 0;
    say('busy'); const got = down ? await pull(note, mine) : 0; if (got) box.refresh(); await push(note, mine); return got;
  }
  /* One exchange at a time; a request that arrives meanwhile is done straight after. Resolves to the number of faces that came down. */
  function sync(down = false) {
    if (!on || !me || !box) return Promise.resolve(0); if (busy) { again = Math.max(again, down ? 2 : 1); return busy; } clearTimeout(timer);
    busy = run(down).then(g => { last = Date.now(); say('ok'); return g; }, e => { if (me) say(e.code === 'OFFLINE' ? 'offline' : 'error', e.code || e.message); throw e; }).finally(() => { busy = null; if (again) { const d = again === 2; again = 0; sync(d).catch(() => { }); } }); return busy;
  }
  const soon = (wait = 4000) => { if (!on || !me) return; clearTimeout(timer); timer = setTimeout(() => sync().catch(() => { }), wait); };
  async function every(kind, f) { let page = ''; do { const r = await ask('GET', `${home()}/${kind}?pageSize=300&mask.fieldPaths=at${page && '&pageToken=' + encodeURIComponent(page)}`); if (r.documents?.length) await f(r.documents.map(d => d.name)); page = r.nextPageToken || ''; } while (page); }

  /* Faces of an earlier account that are safe in that account don't move into this one */
  const enter = async (r, via = 'password') => { keep(r, via); say('busy'); const all = await box.all(), old = all.find(q => q.id === NOTE); if (old && old.uid !== me.uid) { for (const q of all) if (q.id !== NOTE && old.seen[q.id] === (await pack(q)).sum) await box.del(q.id); await box.del(NOTE); box.refresh(); } return sync(true); };
  return {
    on, sync, soon, get state() { return state; }, listen: f => { heard.add(f); f(state, ''); }, get me() { return me; }, get last() { return last; },
    init(b) { box = b; if (!on) return; try { me = JSON.parse(app.secretRead() || 'null'); } catch { } if (me) { say('ok'); sync(true).catch(() => { }); } else say('out'); },
    signUp: async (email, password) => { const r = await auth('signUp', { email, password, returnSecureToken: true }); auth('sendOobCode', { requestType: 'VERIFY_EMAIL', idToken: r.idToken }).catch(() => { }); return enter(r); },
    get google() { return !!(on && app.googleReady?.()); }, signGoogle: async () => { const r = await google(); return { fresh: !!r.isNewUser, got: await enter(r, 'google') }; },
    signIn: async (email, password) => enter(await auth('signInWithPassword', { email, password, returnSecureToken: true })),
    reset: email => auth('sendOobCode', { requestType: 'PASSWORD_RESET', email }),
    /* Sends what is left, then takes the faces off this phone. With force, faces that never went up are lost. */
    signOut: async force => { if (!force) await sync(); clearTimeout(timer); for (const r of await box.all()) await box.del(r.id); forget(); say('out'); box.refresh(); },
    remove: async password => { if (me.via === 'google') { const r = await google(me.email); if (r.localId !== me.uid) throw new Fault('GOOGLE_WRONG'); keep(r); } else keep(await auth('signInWithPassword', { email: me.email, password, returnSecureToken: true })); clearTimeout(timer); if (busy) await busy.catch(() => { }); for (const kind of ['faces', 'pics']) await every(kind, names => commit(names.map(d => ({ delete: d })))); await auth('delete', { idToken: token }); await box.del(NOTE); forget(); say('out'); }
  };
})();
