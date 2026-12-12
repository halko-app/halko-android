// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

'use strict';

/*
 * Halko web configuration. Everything is built with DOM APIs and textContent, never innerHTML,
 * because titles and channel names come from servers and playlists we don't control.
 */

const $ = (sel) => document.querySelector(sel);

function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'text') el.textContent = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'value') el.value = v;
    else if (k === 'checked') el.checked = !!v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c == null || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

const svgNS = 'http://www.w3.org/2000/svg';
function s(tag, attrs, ...children) {
  const el = document.createElementNS(svgNS, tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'text') el.textContent = v; else el.setAttribute(k, v);
  }
  children.flat().forEach((c) => c && el.append(c));
  return el;
}

class ApiError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

/** Paint the page in the app's current theme; remembered so the next visit starts in it. */
function applyTheme(t) {
  const root = document.documentElement;
  for (const k in t.vars) root.style.setProperty(k, t.vars[k]);
  root.style.colorScheme = t.light ? 'light' : 'dark';
  try { localStorage.setItem('halko-theme', JSON.stringify(t)); } catch (e) {}
}
fetch('/api/theme').then((r) => r.ok ? r.json() : null).then((t) => { if (t) applyTheme(t); }).catch(() => {});

async function api(method, path, body) {
  const init = { method, headers: { 'Accept': 'application/json' }, credentials: 'same-origin' };
  if (method !== 'GET') {
    init.headers['X-Halko'] = '1';
    if (body !== undefined) {
      init.headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(body);
    }
  }
  const res = await fetch(path, init);
  let data = {};
  try { data = await res.json(); } catch (_) { /* empty */ }
  if (res.status === 401 && path !== '/api/pair') {
    showPair();
    throw new ApiError(401, data.error || 'Signed out');
  }
  if (!res.ok) throw new ApiError(res.status, data.error || 'Something went wrong.');
  return data;
}

let toastTimer;
function toast(message, bad) {
  const t = $('#toast');
  t.textContent = message;
  t.className = 'toast show' + (bad ? ' bad' : '');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.className = 'toast' + (bad ? ' bad' : ''); }, 3200);
}

/** Runs an action from a button, disabling it meanwhile and reporting errors. */
async function act(button, fn, success) {
  if (button) button.disabled = true;
  try {
    const r = await fn();
    if (success) toast(success);
    return r;
  } catch (e) {
    if (e.status !== 401) toast(e.message, true);
  } finally {
    if (button) button.disabled = false;
  }
}

// ---------- formatting ----------

function fmtMinutes(min) {
  if (min < 60) return [String(min), 'min'];
  const hrs = min / 60;
  return [hrs >= 10 ? Math.round(hrs).toString() : hrs.toFixed(1), 'hrs'];
}
function fmtDuration(ms) {
  const sec = Math.max(0, Math.floor(ms / 1000));
  const hh = Math.floor(sec / 3600), mm = Math.floor((sec % 3600) / 60), ss = sec % 60;
  const pad = (n) => String(n).padStart(2, '0');
  return hh ? `${hh}:${pad(mm)}:${pad(ss)}` : `${mm}:${pad(ss)}`;
}
function fmtWhen(epoch) {
  const d = new Date(epoch), now = new Date();
  const time = d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  const days = Math.round((new Date(now.toDateString()) - new Date(d.toDateString())) / 86400000);
  if (days === 0) return `Today, ${time}`;
  if (days === 1) return `Yesterday, ${time}`;
  if (days < 7) return `${d.toLocaleDateString([], { weekday: 'long' })}, ${time}`;
  return d.toLocaleDateString([], { day: 'numeric', month: 'short' });
}
function fmtAgo(epoch) {
  if (!epoch) return 'never';
  const min = Math.round((Date.now() - epoch) / 60000);
  if (min < 1) return 'just now';
  if (min < 60) return `${min} min ago`;
  const hrs = Math.round(min / 60);
  if (hrs < 48) return `${hrs} h ago`;
  return `${Math.round(hrs / 24)} days ago`;
}
const KIND_LABEL = { plex: 'Plex', silo: 'Silo', xtream: 'Xtream Codes', m3u: 'M3U' };
const kindLabel = (k) => KIND_LABEL[k] || k;
const initials = (k) => (KIND_LABEL[k] || k).slice(0, 2).toUpperCase();

// ---------- pairing ----------

// The QR code on the TV opens this page as …/#pair=12345678. The part after '#' never leaves the browser; take it
// out of the address bar and this page's history entry straight away, then send it once, through the same pairing
// call (and the same checks and limits) as a typed code.
let codeFromLink = (() => {
  if (!location.hash.startsWith('#pair=')) return null;
  const m = /^#pair=(\d{8})$/.exec(location.hash);
  history.replaceState(null, '', location.pathname + location.search);
  return m ? m[1] : null;
})();

/** Pairs with the code from the link, once: null when there was nothing to try, '' when paired, else the error. */
async function pairFromLink(paired) {
  const code = codeFromLink;
  codeFromLink = null;
  if (!code || paired) return null;
  try {
    await api('POST', '/api/pair', { code });
    return '';
  } catch (ex) {
    return `The scanned code didn’t work. ${ex.message}`;
  }
}

function showPair(message) {
  stopPolling();
  $('#app').hidden = true;
  $('#pair').hidden = false;
  const boxes = $('#code-boxes');
  if (!boxes.children.length) buildCodeBoxes(boxes);
  $('#pair-error').textContent = message || '';
  boxes.querySelector('input').focus();
}

function buildCodeBoxes(boxes) {
  const inputs = [];
  for (let i = 0; i < 8; i++) {
    const input = h('input', { type: 'text', inputmode: 'numeric', maxlength: '1', 'aria-label': `Digit ${i + 1}`, autocomplete: 'one-time-code' });
    input.addEventListener('input', () => {
      input.value = input.value.replace(/\D/g, '').slice(-1);
      if (input.value && i < 7) inputs[i + 1].focus();
      if (inputs.every((x) => x.value)) $('#pair-form').requestSubmit();
    });
    input.addEventListener('keydown', (e) => {
      if (e.key === 'Backspace' && !input.value && i > 0) inputs[i - 1].focus();
      if (e.key === 'ArrowLeft' && i > 0) inputs[i - 1].focus();
      if (e.key === 'ArrowRight' && i < 7) inputs[i + 1].focus();
    });
    input.addEventListener('paste', (e) => {
      const digits = (e.clipboardData.getData('text') || '').replace(/\D/g, '').slice(0, 8);
      if (!digits) return;
      e.preventDefault();
      digits.split('').forEach((d, j) => { if (inputs[j]) inputs[j].value = d; });
      inputs[Math.min(digits.length, 7)].focus();
      if (digits.length === 8) $('#pair-form').requestSubmit();
    });
    inputs.push(input);
    boxes.append(input);
  }
  $('#pair-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const code = inputs.map((x) => x.value).join('');
    const err = $('#pair-error');
    err.textContent = '';
    if (code.length < 8) { err.textContent = 'Enter all 8 digits.'; return; }
    const btn = $('#pair-submit');
    btn.disabled = true;
    try {
      await api('POST', '/api/pair', { code });
      inputs.forEach((x) => { x.value = ''; });
      await boot();
    } catch (ex) {
      err.textContent = ex.message;
      boxes.classList.remove('shake'); void boxes.offsetWidth; boxes.classList.add('shake');
      inputs.forEach((x) => { x.value = ''; });
      inputs[0].focus();
    } finally {
      btn.disabled = false;
    }
  });
}

// ---------- shell & routing ----------

const VIEWS = { dashboard: 'Dashboard', servers: 'Media servers', playlists: 'Playlists', keys: 'Keys & sync', lists: 'Lists', settings: 'Settings' };
const loaders = { dashboard: loadDashboard, servers: loadServers, playlists: loadPlaylists, keys: loadKeys, lists: loadLists, settings: loadSettings };

function route() {
  const view = (location.hash || '#dashboard').slice(1);
  const name = VIEWS[view] ? view : 'dashboard';
  for (const key of Object.keys(VIEWS)) $(`#view-${key}`).hidden = key !== name;
  document.querySelectorAll('#nav a').forEach((a) => a.classList.toggle('active', a.dataset.view === name));
  $('#view-title').textContent = VIEWS[name];
  document.title = `${VIEWS[name]} · Halko`;
  stopPolling();
  loaders[name]().catch((e) => { if (e.status !== 401) toast(e.message, true); });
}

let pollTimer, tickTimer, trackerPoll, syncPoll;
/** Goes up whenever polling stops, so an answer that arrives after the page changed starts no new timer. */
let pollRound = 0;
function stopPolling() {
  clearTimeout(pollTimer); clearInterval(tickTimer); clearTimeout(trackerPoll); clearTimeout(syncPoll);
  pollTimer = tickTimer = trackerPoll = syncPoll = undefined;
  pollRound++;
}

async function boot() {
  let s = await api('GET', '/api/session');
  const fromLink = await pairFromLink(s.paired);
  if (fromLink === '') s = await api('GET', '/api/session');
  $('#pair-device').textContent = s.device || 'your TV';
  if (!s.paired) { showPair(fromLink); return; }
  $('#pair').hidden = true;
  $('#app').hidden = false;
  $('#device-name').textContent = s.device;
  $('#version').textContent = `Halko ${s.version}`;
  route();
}

window.addEventListener('hashchange', route);
document.addEventListener('DOMContentLoaded', () => {
  for (const id of ['#logout', '#logout-m']) {
    $(id).addEventListener('click', async () => {
      await act(null, () => api('POST', '/api/logout'));
      showPair();
    });
  }
  $('#tv-search').addEventListener('submit', (e) => {
    e.preventDefault();
    const input = $('#tv-search-q');
    const q = input.value.trim();
    if (!q) { input.focus(); return; }
    act(e.currentTarget.querySelector('button'), () => api('POST', '/api/search', { q }), 'Searching on the TV');
  });
  boot().catch(() => toast('Can’t reach Halko. Is web configuration still on?', true));
});

// ---------- dashboard ----------

let topMode = 'titles';
let lastDash;

async function loadDashboard() {
  const round = pollRound;
  const d = await api('GET', '/api/dashboard');
  if (round !== pollRound) return;
  lastDash = d;
  renderNow(d.nowPlaying);
  renderTiles(d);
  renderChart(d.stats.days);
  renderTop();
  renderHistory(d.recent);
  const sync = d.sync;
  $('#sync-state').textContent = sync.connected
    ? [sync.services ? `${sync.services} connected` : 'Connected', sync.scrobble ? 'scrobbling on' : '', `synced ${fmtAgo(sync.lastSync)}`].filter(Boolean).join(' · ')
    : '';
  pollTimer = setTimeout(pollDashboard, 4000);
}

/** One more dashboard read; a failed one (a moment without Wi-Fi) tries again, unless the browser was signed out. */
function pollDashboard() {
  const round = pollRound;
  loadDashboard().catch((e) => {
    if (e.status !== 401 && round === pollRound) pollTimer = setTimeout(pollDashboard, 4000);
  });
}

let nowKey = '';
function renderNow(n) {
  const box = $('#now');
  clearInterval(tickTimer);
  if (!n) {
    nowKey = '';
    box.className = 'now glass idle';
    box.replaceChildren(
      h('div', null,
        h('h2', { text: 'Nothing playing right now' }),
        h('p', { class: 'muted', text: 'Start something on the TV and it will appear here.' })),
    );
    return;
  }
  const live = n.kind === 'live';
  const key = `${n.kind}|${n.title}|${n.startedAt}`;
  const fetchedAt = Date.now();
  if (key !== nowKey) {
    nowKey = key;
    const art = n.hasImage
      ? h('img', { class: 'art' + (live ? ' logo' : ''), src: `/api/now/image?k=${encodeURIComponent(key)}`, alt: '' })
      : h('div', { class: 'art' });
    box.className = 'now glass';
    box.replaceChildren(
      art,
      h('div', null,
        h('span', { class: 'eyebrow' + (live ? ' live' : '') }, h('span', { class: 'pulse' }), live ? 'Live now' : 'Now playing'),
        h('h2', { text: n.title }),
        h('div', { class: 'sub', text: n.subtitle || '' }),
        h('div', { class: 'progress' + (live ? ' live' : '') }, h('div', { id: 'now-bar' })),
        h('div', { class: 'times' }, h('span', { id: 'now-pos' }), h('span', { id: 'now-dur' }))),
    );
  }
  const tick = () => {
    const extra = live ? Date.now() - n.startedAt : Date.now() - fetchedAt;
    const pos = Math.min(n.positionMs + (live ? extra : 0), n.durationMs || Infinity);
    const bar = $('#now-bar');
    if (!bar) return;
    bar.style.width = n.durationMs ? `${(100 * pos / n.durationMs).toFixed(2)}%` : '0%';
    $('#now-pos').textContent = n.durationMs ? fmtDuration(pos) : `Watching for ${fmtDuration(Date.now() - n.startedAt)}`;
    $('#now-dur').textContent = n.durationMs ? (live ? `${fmtDuration(n.durationMs - pos)} left` : fmtDuration(n.durationMs)) : '';
  };
  tick();
  tickTimer = setInterval(tick, 1000);
}

function renderTiles(d) {
  const st = d.stats;
  const tile = (label, minutes, hint) => {
    const [v, unit] = fmtMinutes(minutes);
    return h('div', { class: 'tile glass' },
      h('div', { class: 'label', text: label }),
      h('div', { class: 'value' }, v, h('small', { text: unit })),
      h('div', { class: 'hint', text: hint }));
  };
  const share = st.totalMinutes30d ? Math.round(100 * st.liveMinutes30d / st.totalMinutes30d) : 0;
  $('#tiles').replaceChildren(
    tile('This week', st.totalMinutes7d, 'Last 7 days'),
    tile('This month', st.totalMinutes30d, 'Last 30 days'),
    tile('Movies & TV', st.mediaMinutes30d, `${d.servers} server${d.servers === 1 ? '' : 's'}`),
    tile('Live TV', st.liveMinutes30d, `${share}% of viewing`),
  );
}

function renderChart(days) {
  const map = new Map(days.map((x) => [x.day, x]));
  const cols = [];
  for (let i = 13; i >= 0; i--) {
    const dt = new Date(); dt.setHours(12, 0, 0, 0); dt.setDate(dt.getDate() - i);
    const key = `${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, '0')}-${String(dt.getDate()).padStart(2, '0')}`;
    const v = map.get(key) || { mediaMinutes: 0, liveMinutes: 0 };
    cols.push({ dt, media: v.mediaMinutes, live: v.liveMinutes });
  }
  const W = 700, H = 200, top = 12, bottom = 24, left = 34;
  const maxMin = Math.max(60, ...cols.map((c) => c.media + c.live));
  const stepH = maxMin > 600 ? 240 : maxMin > 240 ? 120 : 60;
  const yMax = Math.ceil(maxMin / stepH) * stepH;
  const plotH = H - top - bottom;
  const y = (m) => top + plotH - (m / yMax) * plotH;
  const bw = (W - left) / cols.length;
  const svg = s('svg', { viewBox: `0 0 ${W} ${H}`, preserveAspectRatio: 'none', role: 'img', 'aria-label': 'Viewing per day for the last 14 days' });
  for (let m = 0; m <= yMax; m += stepH) {
    svg.append(s('line', { class: 'grid', x1: left, x2: W, y1: y(m), y2: y(m) }));
    svg.append(s('text', { class: 'axis', x: 0, y: y(m) + 3, text: `${m / 60}h` }));
  }
  cols.forEach((c, i) => {
    const x = left + i * bw + bw * 0.18, w = bw * 0.64;
    const label = `${c.dt.toLocaleDateString([], { weekday: 'short', day: 'numeric' })}: ${c.media} min movies & TV, ${c.live} min live`;
    const g = s('g', null, s('title', { text: label }));
    if (c.media) g.append(s('rect', { class: 'bar-media', x, width: w, y: y(c.media), height: plotH + top - y(c.media), rx: 3 }));
    if (c.live) g.append(s('rect', { class: 'bar-live', x, width: w, y: y(c.media + c.live), height: y(c.media) - y(c.media + c.live), rx: 3 }));
    svg.append(g);
    if (i % 2 === 1 || cols.length < 8) {
      svg.append(s('text', { class: 'axis', x: x + w / 2, y: H - 6, 'text-anchor': 'middle', text: c.dt.toLocaleDateString([], { day: 'numeric', month: 'short' }) }));
    }
  });
  $('#chart').replaceChildren(svg);
}

function renderTop() {
  if (!lastDash) return;
  const list = topMode === 'titles' ? lastDash.stats.topTitles : lastDash.stats.topChannels;
  const ol = $('#top');
  if (!list.length) {
    ol.replaceChildren(h('li', { class: 'empty', text: topMode === 'titles' ? 'No movies or shows watched this month.' : 'No live TV watched this month.' }));
    return;
  }
  const max = Math.max(...list.map((x) => x.minutes), 1);
  ol.replaceChildren(...list.map((x) => {
    const [v, unit] = fmtMinutes(x.minutes);
    const bar = h('div');
    bar.style.width = `${(100 * x.minutes / max).toFixed(1)}%`;
    return h('li', null,
      h('span', { class: 'name', text: x.title, title: x.title }),
      h('span', { class: 'mins', text: `${v} ${unit}` }),
      h('div', { class: 'bar' }, bar));
  }));
}

document.addEventListener('click', (e) => {
  const b = e.target.closest('#top-seg button');
  if (!b) return;
  topMode = b.dataset.top;
  document.querySelectorAll('#top-seg button').forEach((x) => x.classList.toggle('on', x === b));
  renderTop();
});

/** How many recent items show before "Show all": enough to scan, short enough not to bury the page. */
const HISTORY_SHOWN = 8;
let historyAll = false;
let historyDrawn = '';

function renderHistory(items) {
  const ul = $('#history');
  // The page polls every few seconds: draw again only when the list or the button's state changed, or the focused button is replaced.
  const drawn = historyAll + '|' + JSON.stringify(items);
  if (drawn === historyDrawn) return;
  historyDrawn = drawn;
  if (!items.length) {
    ul.replaceChildren(h('li', { class: 'empty', text: 'Nothing watched yet.' }));
    return;
  }
  const shown = historyAll ? items : items.slice(0, HISTORY_SHOWN);
  const rows = shown.map((r) => {
    const live = r.kind === 'live';
    // The same colours and words as the chart's legend, not a code of letters.
    return h('li', null,
      h('span', { class: 'sw ' + (live ? 'live' : 'media'), 'aria-hidden': 'true' }),
      h('div', { class: 'meta' },
        h('div', { class: 't', text: r.subtitle ? `${r.subtitle} · ${r.title}` : r.title }),
        h('div', { class: 's', text: `${live ? 'Live TV' : 'Movies & TV'} · ${fmtWhen(r.startedAtEpochMs)}` })),
      h('div', { class: 'w', text: fmtMinutes(Math.round(r.watchedMs / 60000)).join(' ') }));
  });
  if (items.length > HISTORY_SHOWN) {
    rows.push(h('li', { class: 'more' }, h('button', {
      class: 'btn ghost small', type: 'button',
      text: historyAll ? 'Show fewer' : `Show all ${items.length}`,
      onclick: () => { historyAll = !historyAll; renderHistory(items); },
    })));
  }
  ul.replaceChildren(...rows);
}

// ---------- forms ----------

function fieldInput(f) {
  const type = f.type === 'secret' ? 'password' : f.type === 'url' ? 'url' : f.type === 'number' ? 'number' : 'text';
  if (f.type === 'boolean') {
    return h('label', { class: 'switch' }, h('input', { type: 'checkbox', name: f.key, checked: f.default === 'true' }), h('span'));
  }
  return h('input', { type, name: f.key, value: f.default || '', required: f.required, autocomplete: 'off', spellcheck: 'false' });
}

/** How to connect a service: numbered steps and the page to open, folded away once connected. */
function helpBox(help, open = true) {
  if (!help) return null;
  const box = h('details', { class: 'help' },
    h('summary', { text: 'How to connect' }),
    help.intro ? h('p', { text: help.intro }) : null,
    h('ol', null, ...help.steps.map((s) => h('li', { text: s }))),
    help.link ? h('p', null, h('a', { href: help.link, target: '_blank', rel: 'noreferrer', text: `Open ${help.linkLabel || help.link}` })) : null);
  box.open = open;
  return box;
}

/** A field with its label, and the hint on where the value comes from under it. */
function fieldRow(f) {
  return h('div', { class: 'field' }, h('label', { text: f.label }), fieldInput(f), f.hint ? h('div', { class: 'hint', text: f.hint }) : null);
}

/** A choice from a list, saved as soon as it changes. */
function choice(options, current, onChange) {
  const sel = h('select', null, ...options.map((o) => { const e = h('option', { value: String(o.value), text: o.label }); e.selected = String(o.value) === String(current); return e; }));
  sel.addEventListener('change', () => onChange(sel.value));
  return sel;
}

function settingRow(title, desc, control) {
  return h('div', { class: 'setting' }, h('div', null, h('div', { text: title }), desc ? h('div', { class: 'd', text: desc }) : null), control);
}

/** One connected service's own choices: watched history's direction, its watchlist and scrobbling. */
function serviceOptions(id, o, directions) {
  const save = (body) => act(null, async () => renderKeys(await api('POST', `/api/sync/service/${id}`, body)), 'Saved');
  const toggle = (on, key) => {
    const box = h('input', { type: 'checkbox', checked: on });
    box.addEventListener('change', () => save({ [key]: box.checked }));
    return h('label', { class: 'switch' }, box, h('span'));
  };
  return [
    settingRow('Watched history', 'Two-way, only send what you watch, only receive, or off.', choice(directions, o.direction, (v) => save({ direction: v }))),
    settingRow('Watchlist', 'Its watchlist on the Home row and the title pages\' watchlist button.', toggle(o.watchlist, 'watchlist')),
    settingRow('Scrobbling', 'Send what you\'re watching as you watch it.', toggle(o.scrobble, 'scrobble')),
  ];
}

function kindForm(kinds, onSubmit, submitLabel) {
  const wrap = h('div');
  if (!kinds.length) { wrap.append(h('p', { class: 'muted', text: 'Nothing available to add.' })); return wrap; }
  let current = kinds[0];
  const tabs = h('div', { class: 'tabs' });
  const body = h('div');
  const draw = () => {
    tabs.replaceChildren(...kinds.map((k) => h('button', {
      type: 'button', class: k === current ? 'on' : '', text: k.name,
      onclick: () => { current = k; draw(); },
    })));
    const form = h('form', { autocomplete: 'off' });
    current.fields.forEach((f) => form.append(fieldRow(f)));
    const btn = h('button', { class: 'btn primary', type: 'submit', text: submitLabel(current) });
    form.append(btn);
    form.addEventListener('submit', (e) => {
      e.preventDefault();
      const input = {};
      form.querySelectorAll('input').forEach((i) => { input[i.name] = i.type === 'checkbox' ? String(i.checked) : i.value.trim(); });
      onSubmit(current, input, btn, body);
    });
    body.replaceChildren(...[helpBox(current.help), form].filter(Boolean));
  };
  draw();
  wrap.append(tabs, body);
  return wrap;
}

/** Server type logos (Plex's and Silo's fill the whole tile). */
const LOGOS = { plex: 'logos/plex.svg', jellyfin: 'logos/jellyfin.svg', emby: 'logos/emby.svg', silo: 'logos/silo.png' };

function itemRow(kind, name, meta, actions, error) {
  return h('div', { class: 'item glass' },
    LOGOS[kind]
      ? h('div', { class: `icon ${kind}` }, h('img', { src: LOGOS[kind], alt: kindLabel(kind) }))
      : h('div', { class: `icon ${kind}`, text: initials(kind) }),
    h('div', null, h('div', { class: 'name', text: name }), h('div', { class: 'meta' + (error ? ' err' : ''), text: meta })),
    h('div', { class: 'row' }, ...actions));
}

/** A button that asks for a second click before doing something destructive. */
/** Names a server in Halko; an empty name goes back to the server's own. */
function renameButton(sv) {
  const b = h('button', { class: 'btn small', text: 'Rename' });
  b.addEventListener('click', () => {
    const name = window.prompt(`Name for this server (leave empty for “${sv.savedName}”)`, sv.customName || '');
    if (name === null) return;
    act(b, async () => renderServers(await api('POST', `/api/servers/${encodeURIComponent(sv.id)}/name`, { name })), 'Saved');
  });
  return b;
}

function confirmButton(label, fn, { style = 'btn danger small', again = 'Confirm' } = {}) {
  const b = h('button', { class: style, text: label });
  let armed;
  b.addEventListener('click', () => {
    if (!armed) {
      b.textContent = again;
      armed = setTimeout(() => { armed = undefined; b.textContent = label; }, 3000);
      return;
    }
    clearTimeout(armed); armed = undefined;
    fn(b);
  });
  return b;
}

// ---------- servers ----------

let linkPoll;
async function loadServers() {
  const d = await api('GET', '/api/servers');
  renderServers(d);
}

function renderServers(d) {
  // Priority is a fold-away section; it stays open while it's being used.
  const priority = $('#server-priority');
  const wasOpen = priority.querySelector('details')?.open;
  priority.hidden = d.servers.length < 2;
  priority.replaceChildren(h('details', { class: 'fold', open: !!wasOpen },
    h('summary', null, h('span', { class: 'fold-title', text: 'Server priority' }),
      h('span', { class: 'muted small', text: d.servers.map((sv, i) => `${i + 1}. ${sv.name}`).join('  ·  ') })),
    h('p', { class: 'muted small', text: 'When several servers have a title, a new play takes the best version; equal versions come from the highest priority. A title you\'re part-way through resumes where you were watching it.' }),
    reorderList(d.servers.map((sv, i) => ({ key: sv.id, name: sv.name, detail: `Priority ${i + 1} · ${kindLabel(sv.kind)}` })), {
      onOrder: (order) => act(null, async () => { renderServers(await api('POST', '/api/servers/order', { order })); return true; }, 'Priority saved')
        .then((saved) => { if (!saved) loadServers(); }),
    })));
  // Side menu sections: each Automatic, Always show or Off.
  const side = $('#side-menu');
  const sideOpen = side.querySelector('details')?.open;
  side.hidden = !d.sections;
  if (d.sections) {
    side.replaceChildren(h('details', { class: 'fold', open: !!sideOpen },
      h('summary', null, h('span', { class: 'fold-title', text: 'Side menu sections' }),
        h('span', { class: 'muted small', text: d.sections.filter((x) => x.showing).map((x) => x.label).join(', ') || 'None showing' })),
      h('div', { class: 'lib-places' }, ...d.sections.map((sec) => {
        const select = h('select', { 'aria-label': `When ${sec.label} shows` },
          ...d.modes.map((m) => h('option', { value: m.code, selected: m.code === sec.mode, text: m.name })));
        select.addEventListener('change', () => act(select, async () => renderServers(await api('POST', '/api/servers/section', { section: sec.code, mode: select.value })), 'Saved'));
        return h('label', { class: 'lib-place' },
          h('span', null, h('span', { class: 'name', text: sec.label }), h('span', { class: 'muted small lib-why', text: sec.detail })),
          select);
      })),
      h('p', { class: 'muted small', text: 'Kids, Anime, Sports, Foreign and Adults sit below TV Shows on the TV. Automatic shows a section once a library is placed in it (see each server\'s Libraries).' })));
  }
  const list = $('#server-list');
  const openLibs = new Set([...list.querySelectorAll('details.libraries[open]')].map((el) => el.dataset.server));
  list.replaceChildren(...(d.servers.length ? d.servers.map((sv, i) => h('div', { class: 'server' },
    itemRow(sv.kind, sv.name, d.servers.length > 1 ? `Priority ${i + 1} · ${kindLabel(sv.kind)}` : kindLabel(sv.kind), [
      renameButton(sv),
      confirmButton('Remove', (b) => act(b, async () => renderServers(await api('DELETE', `/api/servers/${encodeURIComponent(sv.id)}`)), 'Server removed')),
    ]),
    serverLibraries(sv, openLibs.has(sv.id)),
  )) : [h('div', { class: 'card glass empty', text: 'No servers yet. Add one below.' })]));
  if (!$('#server-add').dataset.built) {
    $('#server-add').dataset.built = '1';
    $('#server-add').append(kindForm(d.kinds, startLink, (k) => `Sign in to ${k.name}`));
  }
}

/** A server's libraries and where each shows in the side menu. */
function serverLibraries(sv, open) {
  const libs = sv.libraries || [];
  return h('details', { class: 'fold libraries', 'data-server': sv.id, open: !!open },
    h('summary', null, h('span', { class: 'fold-title', text: 'Libraries' }),
      h('span', { class: 'muted small', text: libs.length === 1 ? '1 library' : `${libs.length} libraries` })),
    libs.length
      ? h('div', { class: 'lib-places' }, ...libs.map((lib) => {
        const select = h('select', { 'aria-label': `Where ${lib.title} shows` },
          ...lib.choices.map((c) => h('option', { value: c.code, selected: c.code === lib.place, text: c.name })));
        select.addEventListener('change', () => act(select, async () => renderServers(await api('POST', '/api/servers/library', { key: lib.key, place: select.value })), 'Saved'));
        return h('label', { class: 'lib-place' },
          h('span', null, h('span', { class: 'name', text: lib.title }), h('span', { class: 'muted small lib-why', text: lib.detail })),
          select);
      }))
      : h('p', { class: 'muted small', text: 'No libraries found yet. They appear once the server has been read.' }),
    libs.length ? h('p', { class: 'muted small', text: 'Automatic lets Halko choose from the library\'s name, its server and what its titles are tagged with. A library in Kids, Anime, Sports, Foreign or Adults shows only in that section of the side menu, not in Movies or TV Shows. Hidden keeps it out of browsing and Home; Search still finds it.' }) : null);
}

async function startLink(kind, input, btn, body) {
  clearTimeout(linkPoll);
  const r = await act(btn, () => api('POST', '/api/servers/link', { kind: kind.kind, input }));
  if (!r) return;
  const panel = h('div', { class: 'link-code' });
  body.querySelector('.link-code')?.remove();
  body.append(panel);
  const draw = (st) => {
    if (st.state === 'code') {
      const link = h('a', { href: st.url, target: '_blank', rel: 'noopener noreferrer', text: st.url });
      panel.replaceChildren(
        h('div', { class: 'muted', text: 'Go to' }), link,
        h('div', { class: 'muted', text: 'and enter' }),
        h('div', { class: 'code', text: st.userCode }),
        h('div', { class: 'muted small', text: 'Waiting for you to approve…' }));
    } else if (st.state === 'starting') {
      panel.replaceChildren(h('div', { class: 'muted', text: 'Starting sign-in…' }));
    } else if (st.state === 'choose') {
      const boxes = st.servers.map((sv) => ({ sv, box: h('input', { type: 'checkbox', checked: sv.added, disabled: sv.added }) }));
      const add = h('button', { type: 'button', class: 'btn primary', text: 'Add' });
      add.addEventListener('click', async () => {
        const picked = boxes.filter((b) => b.box.checked).map((b) => b.sv.id);
        const done = await act(add, () => api('POST', `/api/servers/link/${st.id}/add`, { servers: picked }));
        if (done) draw(done);
      });
      panel.replaceChildren(
        h('div', { text: 'Choose the servers to add' }),
        h('div', { class: 'choose-servers' }, ...boxes.map(({ sv, box }) => h('label', { class: 'choose-server' }, box,
          h('span', null, h('span', { class: 'name', text: sv.name }), h('span', { class: 'muted small', text: sv.detail }))))),
        add);
      return;
    } else if (st.state === 'linked') {
      panel.replaceChildren(h('div', { text: st.message }));
      toast(st.message);
      loadServers();
      return;
    } else {
      panel.replaceChildren(h('div', { class: 'form-error', text: st.message || 'Sign-in failed.' }));
      return;
    }
    linkPoll = setTimeout(async () => {
      try { draw(await api('GET', `/api/servers/link/${st.id}`)); } catch (e) { panel.replaceChildren(h('div', { class: 'form-error', text: e.message })); }
    }, 2500);
  };
  draw(r);
}

// ---------- playlists ----------

async function loadPlaylists() {
  const d = await api('GET', '/api/playlists');
  renderPlaylists(d);
  await renderPlaylistUpdating();
  if (d.playlists.some((p) => p.refreshing)) pollTimer = setTimeout(() => loadPlaylists().catch(() => {}), 3000);
}

function renderPlaylists(d) {
  $('#playlist-list').replaceChildren(...(d.playlists.length ? d.playlists.map((p) => {
    const meta = p.refreshing ? 'Updating…'
      : p.error ? p.error
      : `${p.channels.toLocaleString()} channels · ${p.programmes.toLocaleString()} guide entries · updated ${fmtAgo(p.lastRefresh)}`;
    return itemRow(p.kind, p.name, `${kindLabel(p.kind)} · ${meta}`, [
      h('button', { class: 'btn small', text: 'Update', disabled: p.refreshing, onclick: (e) => act(e.currentTarget, async () => { renderPlaylists(await api('POST', `/api/playlists/${encodeURIComponent(p.id)}/refresh`)); setTimeout(() => loadPlaylists().catch(() => {}), 1500); }, 'Updating playlist') }),
      confirmButton('Remove', (b) => act(b, async () => renderPlaylists(await api('DELETE', `/api/playlists/${encodeURIComponent(p.id)}`)), 'Playlist removed')),
    ], !!p.error && !p.refreshing);
  }) : [h('div', { class: 'card glass empty', text: 'No playlists yet. Add one below.' })]));
  if (!$('#playlist-add').dataset.built) {
    $('#playlist-add').dataset.built = '1';
    $('#playlist-add').append(kindForm(d.kinds, async (kind, input, btn, body) => {
      const r = await act(btn, () => api('POST', '/api/playlists', { kind: kind.kind, input }), 'Playlist added. Loading channels…');
      if (r) {
        body.querySelectorAll('input').forEach((i) => { if (i.type !== 'checkbox') i.value = ''; });
        renderPlaylists(r);
        pollTimer = setTimeout(() => loadPlaylists().catch(() => {}), 2000);
      }
    }, () => 'Add playlist'));
  }
}

// ---------- online lists ----------

async function loadLists() {
  const [lists, rows] = await Promise.all([api('GET', '/api/lists'), api('GET', '/api/home/rows')]);
  renderLists(lists);
  renderHomeRows(rows);
}

// ---------- home screen rows: drag to reorder ----------

/** Draws the Home rows card wherever the page has one (Lists and Settings). */
function renderHomeRows(d) {
  document.querySelectorAll('.home-rows').forEach((card) => card.replaceChildren(
    h('div', { class: 'card-head' }, h('h2', { text: 'Home screen rows' }),
      h('span', { class: 'muted small', text: 'Drag a row by its handle to move it, or focus the handle and use the arrow keys. Saved as soon as you let go. Empty rows are skipped on Home.' }),
      h('span', { class: 'muted small', text: 'Home shows what you can play. Titles your servers don\u2019t have are in Discover.' })),
    homeRowList(d.rows),
    confirmButton('Reset to the default order', resetHomeOrder, { style: 'btn small', again: 'Press again to reset' })));
}

async function reloadHomeRows() {
  try { renderHomeRows(await api('GET', '/api/home/rows')); } catch (_) { /* reported by api() */ }
}

function saveHomeOrder(keys) {
  // On failure, redraw from the TV so the page doesn't show an order that wasn't saved.
  return act(null, async () => { renderHomeRows(await api('POST', '/api/home/order', { order: keys })); return true; }, 'Order saved')
    .then((saved) => { if (!saved) reloadHomeRows(); });
}

function resetHomeOrder() {
  return act(null, async () => renderHomeRows(await api('POST', '/api/home/reset')), 'Default order restored');
}

function homeRowList(rows) {
  return reorderList(rows.map((r) => ({
    key: r.key, name: r.name, tag: r.kind, detail: r.detail, shown: r.shown,
  })), {
    onOrder: saveHomeOrder,
    onShown: (r, shown) => act(null, async () => renderHomeRows(await api('POST', '/api/home/shown', { key: r.key, shown })), shown ? `${r.name} is shown` : `${r.name} is hidden`),
  });
}

/**
 * A list to put in order: drag a row by its handle (mouse, pen or touch), or focus the handle and use the arrow keys
 * (Home and End go to either end); Top and Bottom buttons too. [opts.onOrder] gets the keys after each move;
 * [opts.onShown], when given, adds a show / hide switch.
 */
function reorderList(rows, opts) {
  const list = h('ol', { class: 'reorder' });
  const keys = () => [...list.children].map((li) => li.dataset.key);
  const move = (li, to) => {
    const items = [...list.children];
    const from = items.indexOf(li);
    const target = Math.max(0, Math.min(items.length - 1, to));
    if (target === from) return false;
    list.insertBefore(li, target > from ? items[target].nextSibling : items[target]);
    return true;
  };
  for (const r of rows) {
    const grip = h('button', { class: 'grip', type: 'button', 'aria-label': `Move ${r.name}`, title: 'Drag to move' }, '⋮⋮');
    let shownSwitch = null;
    if (opts.onShown) {
      const shown = h('input', { type: 'checkbox', checked: r.shown });
      shown.addEventListener('change', () => opts.onShown(r, shown.checked));
      shownSwitch = h('label', { class: 'switch', title: 'Shown' }, shown, h('span'));
    }
    const li = h('li', { 'data-key': r.key, class: r.shown === false ? 'off' : '' },
      grip,
      h('div', { class: 'what' }, h('div', null, r.name, ' ', r.tag ? h('span', { class: 'tag', text: r.tag }) : null), r.detail ? h('div', { class: 'd', text: r.detail }) : null),
      h('div', { class: 'row' },
        h('button', { class: 'btn small ghost', type: 'button', text: 'Top', title: 'Move to the top', onclick: () => { if (move(li, 0)) opts.onOrder(keys()); } }),
        h('button', { class: 'btn small ghost', type: 'button', text: 'Bottom', title: 'Move to the bottom', onclick: () => { if (move(li, list.children.length - 1)) opts.onOrder(keys()); } }),
        shownSwitch));

    grip.addEventListener('keydown', (e) => {
      const at = [...list.children].indexOf(li);
      const to = { ArrowUp: at - 1, ArrowDown: at + 1, Home: 0, End: list.children.length - 1 }[e.key];
      if (to === undefined) return;
      e.preventDefault();
      if (move(li, to)) { grip.focus(); opts.onOrder(keys()); }
    });

    // The row follows the pointer and swaps with a neighbour past its middle.
    grip.addEventListener('pointerdown', (e) => {
      if (e.button !== 0) return;
      e.preventDefault();
      grip.setPointerCapture(e.pointerId);
      const startOrder = keys().join();
      let lastY = e.clientY;
      let offset = 0;
      li.classList.add('dragging');
      const onMove = (ev) => {
        offset += ev.clientY - lastY;
        lastY = ev.clientY;
        const prev = li.previousElementSibling;
        const next = li.nextElementSibling;
        if (next && offset > next.offsetHeight / 2) {
          list.insertBefore(next, li);
          offset -= next.offsetHeight;
        } else if (prev && offset < -prev.offsetHeight / 2) {
          list.insertBefore(li, prev);
          offset += prev.offsetHeight;
        }
        li.style.transform = `translateY(${offset}px)`;
      };
      const onUp = () => {
        grip.removeEventListener('pointermove', onMove);
        grip.removeEventListener('pointerup', onUp);
        grip.removeEventListener('pointercancel', onUp);
        li.classList.remove('dragging');
        li.style.transform = '';
        if (keys().join() !== startOrder) opts.onOrder(keys());
      };
      grip.addEventListener('pointermove', onMove);
      grip.addEventListener('pointerup', onUp);
      grip.addEventListener('pointercancel', onUp);
    });
    list.append(li);
  }
  return list;
}

/** A switch that turns an offered list on or off. */
function listSwitch(l) {
  const box = h('input', { type: 'checkbox', checked: l.on });
  box.addEventListener('change', () => act(null, async () => renderLists(await api('POST', '/api/lists/toggle', { id: l.id, on: box.checked })), box.checked ? `${l.name} is on` : `${l.name} is off`));
  return h('label', { class: 'switch' }, box, h('span'));
}

/** Offered lists under a heading for each group, each with its switch. */
function offeredRows(lists) {
  const out = [];
  let group;
  for (const l of lists) {
    if (l.group && l.group !== group) { group = l.group; out.push(h('h3', { class: 'group', text: group })); }
    out.push(settingRow(l.name, l.owner ? `By ${l.owner}` : '', listSwitch(l)));
  }
  return out;
}

function renderLists(d) {
  const on = d.lists.map((l) => {
    const counts = l.total != null ? `${l.matched} of ${l.total} on your servers` : 'Reading…';
    const meta = [l.owner ? `${l.source}, ${l.owner}` : l.source, counts, l.error || (l.upload ? 'uploaded' : `updated ${fmtAgo(l.updated)}`)];
    if (l.byTitle) meta.push('matched by title and year');
    const home = h('input', { type: 'checkbox', checked: l.onHome });
    home.addEventListener('change', () => act(null, async () => { renderLists(await api('POST', '/api/lists/home', { id: l.id, shown: home.checked })); reloadHomeRows(); }, 'Saved'));
    return h('div', { class: 'setting' },
      h('div', null, h('div', { text: l.name }), h('div', { class: 'd' + (l.error ? ' err' : ''), text: meta.join(' · ') })),
      h('div', { class: 'row' },
        h('label', { class: 'switch', title: 'On Home' }, home, h('span')),
        l.upload ? null : h('button', { class: 'btn small', text: 'Refresh', onclick: (e) => act(e.currentTarget, async () => renderLists(await api('POST', '/api/lists/refresh', { id: l.id })), 'Refreshed') }),
        confirmButton('Remove', (b) => act(b, async () => renderLists(await api('POST', '/api/lists/remove', { id: l.id })), 'Removed'))));
  });
  $('#lists-on').replaceChildren(
    h('div', { class: 'card-head' }, h('h2', { text: 'Your online lists' }), h('span', { class: 'muted small', text: 'Each is a Home row of the titles your servers have. Move them in Home screen rows above.' })),
    ...(on.length ? on : [h('div', { class: 'empty', text: 'None yet. Switch on a suggestion, or add one below.' })]));

  $('#lists-suggested').replaceChildren(
    h('div', { class: 'card-head' }, h('h2', { text: 'Suggested' }), h('span', { class: 'muted small', text: 'Ready-made lists from the services you have set up' })),
    ...(d.suggestions.length ? offeredRows(d.suggestions) : [h('div', { class: 'empty', text: 'Connect MDBList or Trakt, or add a TMDB key, under Keys & sync to see suggestions.' })]));

  $('#lists-own').hidden = !d.own.length;
  $('#lists-own').replaceChildren(h('div', { class: 'card-head' }, h('h2', { text: 'Your lists' }), h('span', { class: 'muted small', text: 'The lists on your MDBList and Trakt accounts' })), ...offeredRows(d.own));

  const add = $('#lists-add');
  if (!add.dataset.built) {
    add.dataset.built = '1';
    const address = h('input', { type: 'url', placeholder: 'https://mdblist.com/lists/someone/best-of-2020', autocomplete: 'off' });
    const source = choice([{ value: 'MDBLIST', label: 'MDBList' }, { value: 'TRAKT', label: 'Trakt' }], 'MDBLIST', () => {});
    const user = h('input', { type: 'text', placeholder: 'Their user name', autocomplete: 'off' });
    const name = h('input', { type: 'text', placeholder: 'A name for the row, such as My picks', autocomplete: 'off' });
    const file = h('input', { type: 'file', accept: '.csv,text/csv' });
    add.append(
      h('div', { class: 'card-head' }, h('h2', { text: 'Add a list' })),
      h('div', { class: 'field' }, h('label', { text: 'By address' }), address,
        h('div', { class: 'hint', text: 'An MDBList, Trakt or TMDB list address. IMDb and Letterboxd lists are added by uploading their export below.' })),
      h('button', { class: 'btn', text: 'Add list', onclick: (e) => act(e.currentTarget, async () => { renderLists(await api('POST', '/api/lists/address', { address: address.value })); address.value = ''; }, 'List added') }),
      h('div', { class: 'field' }, h('label', { text: "Another user's lists" }), h('div', { class: 'row' }, source, user),
        h('div', { class: 'hint', text: 'Their public lists on MDBList or Trakt. Switch on the ones you want.' })),
      h('button', { class: 'btn', text: 'Find their lists', onclick: (e) => act(e.currentTarget, async () => {
        const r = await api('POST', '/api/lists/user', { source: source.value, username: user.value });
        renderLists(r);
        if (!r.userResults.length) toast('No public lists found for that user.', true);
      }) }),
      h('div', { id: 'lists-user' }),
      h('div', { class: 'field' }, h('label', { text: 'Upload an export' }), name, file,
        h('div', { class: 'hint', text: 'On IMDb, open the list and choose Export. On Letterboxd, open the list and choose Export list (or Settings › Data › Export your data for your watchlist). Letterboxd exports have no IDs, so their titles are matched by title and year. Up to 2 MB.' })),
      h('button', { class: 'btn', text: 'Upload', onclick: (e) => act(e.currentTarget, async () => {
        const f = file.files[0];
        if (!f) throw new Error('Choose a file first.');
        if (f.size > 2 * 1024 * 1024) throw new Error('The file is larger than 2 MB.');
        const csv = await f.text();
        renderLists(await api('POST', '/api/lists/upload', { name: name.value || f.name.replace(/\.csv$/i, ''), csv }));
        file.value = ''; name.value = '';
      }, 'List uploaded') }),
    );
  }
  $('#lists-user').replaceChildren(...offeredRows(d.userResults));
}

// ---------- keys & sync ----------

async function loadKeys() {
  renderKeys(await api('GET', '/api/keys'));
}

function secretField(label, name, masked, placeholder) {
  return h('div', { class: 'field' },
    h('label', { text: label }),
    h('input', { type: 'password', name, placeholder: masked ? `Saved (${masked}). Leave blank to keep.` : placeholder, autocomplete: 'off' }));
}

let syncChoices = {};
function renderSync(s) {
  syncChoices = s;
  const card = $('#watched');
  card.hidden = !s.connected;
  if (!s.connected) return;
  const save = (body) => act(null, async () => renderKeys(await api('POST', '/api/sync', body)), 'Saved');
  card.replaceChildren(
    h('div', { class: 'card-head' }, h('h2', { text: 'Watched sync' }), h('span', { class: 'muted small', text: 'For every connected service; each service has its own choices below' })),
    settingRow('Sync', 'How often watched history is synced.', choice(s.intervals, s.intervalHours, (v) => save({ intervalHours: Number(v) }))),
    settingRow('A first sync looks back', 'How far back a newly connected service starts.', choice(s.lookbacks, s.lookbackDays, (v) => save({ lookbackDays: Number(v) }))),
    settingRow('Last sync', `${fmtAgo(s.lastSync)}${s.lastResult ? ` · ${s.lastResult}` : ''}`,
      h('button', { class: 'btn small', text: s.syncing ? 'Syncing…' : 'Sync now', disabled: s.syncing, onclick: (e) => act(e.currentTarget, async () => { const k = await api('POST', '/api/sync/now'); k.sync.syncing = true; renderKeys(k); watchSync(true, 3); }, 'Sync started') })),
  );
  if (!syncPoll) watchSync(s.syncing);
}

/**
 * While a sync runs, reads the keys every few seconds and redraws only the sync card, so forms being filled in elsewhere
 * keep what's typed. [grace] checks more are made even while it reads as not running, for a sync just asked for that
 * hasn't started yet (its button shows Syncing… meanwhile, so it isn't asked for twice).
 */
function watchSync(syncing, grace = 0) {
  clearTimeout(syncPoll);
  syncPoll = undefined;
  if (!syncing && grace <= 0) return;
  const round = pollRound;
  syncPoll = setTimeout(async () => {
    syncPoll = undefined;
    if (round !== pollRound || $('#view-keys').hidden) return;
    const k = await api('GET', '/api/keys').catch(() => null);
    if (round !== pollRound) return;
    if (!k) return watchSync(true, grace);
    const waiting = !k.sync.syncing && grace > 1;
    syncPoll = -1; // drawn by this watch: renderSync mustn't start another
    renderSync(waiting ? { ...k.sync, syncing: true } : k.sync);
    watchSync(k.sync.syncing, k.sync.syncing ? 0 : grace - 1);
  }, 4000);
}

/** While a sign-in waits for approval, only the tracker cards are redrawn, so other forms keep what's typed. */
function renderTrackers(list) {
  clearTimeout(trackerPoll);
  $('#trackers').replaceChildren(...list.map(trackerCard));
  if (!list.some((t) => t.starting || t.url)) return;
  const round = pollRound;
  trackerPoll = setTimeout(async () => {
    if (round !== pollRound || $('#view-keys').hidden) return;
    let k;
    try {
      k = await api('GET', '/api/keys');
    } catch (e) {
      // Signed out (the pairing screen is showing): stop. Anything else: try again.
      if (e.status === 401 || round !== pollRound) return;
      return renderTrackers(list);
    }
    if (round !== pollRound) return;
    if (k.trackers.some((t) => t.starting || t.url)) renderTrackers(k.trackers);
    else renderKeys(k);
  }, 3000);
}

function trackerCard(t) {
  const path = `/api/trackers/${t.id}`;
  const head = h('div', { class: 'card-head' }, h('h2', { text: t.label }),
    h('span', { class: 'muted small', text: t.signedIn ? `Signed in as ${t.account || t.label}` : t.tracksWatched ? 'Watched sync, watchlist and scrobbling' : 'Watchlist' }));
  const credits = { trakt: 'Halko uses Trakt but is not endorsed or certified by Trakt.', simkl: 'Powered by Simkl.', tmdb: 'Halko uses TMDB but is not endorsed or certified by TMDB.' };
  const credit = h('div', { class: 'muted small', text: credits[t.id] || '' });
  const card = (...body) => h('div', { class: 'card glass' }, head, ...body, credit);
  if (t.signedIn) {
    return card(...serviceOptions(t.id, t.options, syncChoices.directions || []), confirmButton('Sign out', (b) => act(b, async () => renderKeys(await api('DELETE', `${path}/signin`)), `Signed out of ${t.label}`)));
  }
  if (!t.code && t.url) {
    return card(
      h('p', null, 'Open ', h('a', { href: t.url, target: '_blank', rel: 'noreferrer', text: `${t.label}’s page` }), ', approve Halko there, then come back.'),
      h('button', { class: 'btn small', text: 'Cancel', onclick: (e) => act(e.currentTarget, async () => renderKeys(await api('DELETE', `${path}/signin`))) }));
  }
  if (t.code) {
    return card(
      h('p', null, 'Go to ', h('a', { href: t.url, target: '_blank', rel: 'noreferrer', text: t.url.replace('https://', '') }), ' and enter ', h('strong', { text: t.code }), '.'),
      h('button', { class: 'btn small', text: 'Cancel', onclick: (e) => act(e.currentTarget, async () => renderKeys(await api('DELETE', `${path}/signin`))) }));
  }
  const form = h('form', null,
    h('div', { class: 'field' }, h('label', { text: 'App client ID' }),
      h('input', { type: 'text', name: 'clientId', value: t.clientId || '', autocomplete: 'off', spellcheck: 'false', placeholder: t.builtIn ? 'Built in. Enter your own to replace it.' : `From ${t.registerAt}` }),
      h('div', { class: 'hint', text: 'The Client ID only, never the Client Secret. Halko checks it with the service when you save.' })),
    h('button', { class: 'btn small', type: 'submit', text: 'Save' }));
  form.addEventListener('submit', (e) => {
    e.preventDefault();
    act(form.querySelector('button'), async () => renderKeys(await api('POST', `${path}/client`, { clientId: form.clientId.value.trim() })), 'Saved');
  });
  const signIn = (t.builtIn || t.clientId)
    ? h('button', { class: 'btn primary', text: t.starting ? (t.ownClientId ? 'Getting a code…' : 'Starting…') : 'Sign in', disabled: t.starting, onclick: (e) => act(e.currentTarget, async () => renderKeys(await api('POST', `${path}/signin`))) })
    : null;
  const keyNeeded = !t.ownClientId && !t.builtIn ? h('p', { class: 'muted', text: 'Add your TMDB key on this page first.' }) : null;
  return card(...[t.error ? h('p', { class: 'err', text: t.error }) : null, t.ownClientId ? form : keyNeeded, signIn, helpBox(t.help, !t.clientId && !t.builtIn)].filter(Boolean));
}

function renderKeys(k) {
  const m = k.mdblist;
  const mdb = $('#mdblist');
  renderSync(k.sync);
  renderTrackers(k.trackers);
  if (m.connected) {
    mdb.replaceChildren(
      h('div', { class: 'card-head' }, h('h2', { text: 'MDBList' }), h('span', { class: 'muted small', text: `Signed in as ${m.account || 'MDBList user'}` })),
      ...serviceOptions('mdblist', m.options, k.sync.directions),
      confirmButton('Disconnect', (b) => act(b, async () => renderKeys(await api('DELETE', '/api/keys/mdblist')), 'MDBList disconnected')),
    );
  } else {
    const form = h('form', null,
      secretField('API key', 'apiKey', null, 'From mdblist.com › Preferences › API'),
      h('button', { class: 'btn primary', type: 'submit', text: 'Connect' }));
    form.addEventListener('submit', (e) => {
      e.preventDefault();
      const key = form.apiKey.value.trim();
      if (!key) return;
      act(form.querySelector('button'), async () => renderKeys(await api('POST', '/api/keys/mdblist', { apiKey: key })), 'MDBList connected');
    });
    mdb.replaceChildren(
      h('div', { class: 'card-head' }, h('h2', { text: 'MDBList' }), h('span', { class: 'muted small', text: 'Watched sync, watchlist, scrobbling and extra scores' })),
      helpBox(m.help),
      form);
  }

  const d = k.discover;
  const form = h('form', null,
    secretField('TMDB API key (v3 key or read access token)', 'tmdbKey', d.tmdbKey, 'From themoviedb.org › Settings › API'),
    h('button', { class: 'btn primary', type: 'submit', text: 'Save' }));
  form.addEventListener('submit', (e) => {
    e.preventDefault();
    const key = form.tmdbKey.value.trim();
    if (!key) return;
    act(form.querySelector('button[type=submit]'), async () => renderKeys(await api('POST', '/api/keys/discover', { tmdbKey: key })), 'Discover settings saved');
  });
  // Each Seerr: the server it serves (chosen here), and taking it away. Profiles sign in to it in the app.
  const seerrs = (d.seerrs || []).map((s) => {
    const rows = [h('div', { class: 'muted small', text: s.address })];
    if (s.choices.length) {
      const known = !s.server || s.choices.some((c) => c.key === s.server);
      const pick = h('select', null,
        ...(known ? [] : [h('option', { value: s.server, text: 'A server no longer added', selected: true })]),
        ...s.choices.map((c) => h('option', { value: c.key, text: c.name, selected: c.key === s.server })),
        h('option', { value: '', text: 'Any server', selected: !s.server }));
      pick.addEventListener('change', () => act(null, async () => renderKeys(await api('POST', `/api/seerr/${encodeURIComponent(s.id)}`, { server: pick.value || null })), 'Saved'));
      rows.push(h('div', { class: 'field' }, h('label', { text: 'Server it serves' }), pick));
    }
    rows.push(confirmButton('Remove', (btn) => act(btn, async () => renderKeys(await api('DELETE', `/api/seerr/${encodeURIComponent(s.id)}`)), 'Seerr removed')));
    return h('div', { class: 'setting' }, h('h3', { text: s.serves ? `Seerr for ${s.serves}` : 'Seerr' }), ...rows);
  });
  const add = h('form', null,
    h('div', { class: 'field' },
      h('label', { text: seerrs.length ? 'Add another Overseerr / Jellyseerr (one for each server, if your household runs more than one)' : 'Overseerr / Jellyseerr address (optional)' }),
      h('input', { type: 'url', name: 'seerrUrl', placeholder: 'http://192.168.1.20:5055' })),
    h('button', { class: 'btn', type: 'submit', text: 'Add' }));
  add.addEventListener('submit', (e) => {
    e.preventDefault();
    const url = add.seerrUrl.value.trim();
    if (!url) return;
    act(add.querySelector('button[type=submit]'), async () => renderKeys(await api('POST', '/api/seerr', { url })), 'Seerr added');
  });
  const leave = h('input', { type: 'checkbox', checked: !!(k.watchlist && k.watchlist.leaveWhenWatched) });
  leave.addEventListener('change', () => act(null, async () => renderKeys(await api('POST', '/api/watchlist', { leaveWhenWatched: leave.checked })), 'Saved'));
  $('#discover').replaceChildren(
    h('div', { class: 'card-head' }, h('h2', { text: 'Discover & requests' }), h('span', { class: 'muted small', text: 'TMDB for Discover and Services; Overseerr / Jellyseerr for requests' })),
    helpBox(d.tmdbHelp, !d.tmdbKey),
    helpBox({ ...d.seerrHelp, steps: d.seerrHelp.steps }, false),
    form,
    ...seerrs,
    add,
    settingRow('Watched titles leave the watchlist', 'A film once watched; a show once it has ended and every episode is watched. Halko\u2019s own watchlist only.', h('label', { class: 'switch' }, leave, h('span'))));
}

// ---------- settings ----------

const PLAYER_SETTINGS = [
  ['autoPlayNext', 'Play next episode', 'Count down and play the next episode at the credits.'],
  ['matchFrameRate', 'Match frame rate', 'Switch the TV to the video’s frame rate to avoid judder.'],
];
const LIVE_TOGGLES = [
  ['guideGrid', 'Guide as a grid', 'Off shows a channel list with now and next.'],
  ['showChannelNumbers', 'Channel numbers', 'Show numbers beside channel names.'],
  ['invertChannelSwitching', 'Invert channel switching', 'Up goes to the previous channel.'],
];
const LIVE_PLAYBACK_TOGGLES = [
  ['autoReconnect', 'Reconnect when a stream drops', 'Try again automatically after a network drop.'],
  ['autoRestartStalled', 'Restart stalled streams', 'Restart a stream that freezes or buffers for too long.'],
  ['preferSoftwareDecoder', 'Prefer software decoder', 'Try this if some channels show a black screen or stutter.'],
];
const LIVE_CHOICES = [
  ['bufferLevel', 'Buffer size', 'Larger buffers ride out a weak connection but take longer to start.'],
  ['aspectMode', 'Aspect ratio', 'How video fills the screen.'],
];
const LIVE_EXTRA_TOGGLES = [
  ['resumeLastChannel', 'Open on the last channel', 'Live TV goes straight back to the last channel watched; Back shows the guide.'],
  ['showAllAndRecentGroups', 'Recent and All categories', 'Add Recent and All channels to the guide’s categories.'],
];
const SUBTITLE_CHOICES = [
  ['subtitleSize', 'Subtitle size', 'How large subtitles are drawn.'],
  ['subtitleColour', 'Subtitle colour', 'The colour of subtitle text.'],
  ['subtitleBackground', 'Subtitle background', 'A box behind subtitle text.'],
  ['subtitleEdge', 'Subtitle edge', 'An outline or shadow around subtitle text.'],
];
/** In the order they sit on a poster: top left, top right, bottom left, bottom right, along the bottom. */
const BADGE_TOGGLES = [
  ['logos', 'Server logos instead of words', 'The server’s type as its logo.'],
  ['resolution', 'Resolution (top left)', '4K. HDR titles show their HDR badge instead.'],
  ['resolutionAll', 'Also FHD, HD and SD', 'Resolution badges below 4K too.'],
  ['hdr', 'HDR (top left)', 'Dolby Vision, HDR10 and HDR10+.'],
  ['audio', 'Audio format (top left)', 'Dolby Atmos and DTS:X.'],
  ['audioAll', 'Also other audio', 'TrueHD, DD+ 5.1 and the rest.'],
  ['versions', 'Versions (top left)', 'How many versions a title has.'],
  ['watched', 'Watched tick (top right)', 'A tick on titles you’ve watched.'],
  ['unwatched', 'Episodes left (top right)', 'How many episodes of a show are left.'],
  ['edition', 'Edition (bottom left)', 'Extended, Director’s Cut and so on.'],
  ['showStatus', 'Show status (bottom left)', 'Ended or continuing, on shows.'],
  ['contentRating', 'Age rating badge (bottom left)', 'M, MA 15+, TV-14 and so on.'],
  ['subtitles', 'Subtitles (bottom right)', 'CC when a title has subtitles.'],
  ['progress', 'Progress bar (along the bottom)', 'How far through a title you are.'],
  ['scoreLogo', 'Logo or service name beside the score', 'Which service the number comes from.'],
  ['titleColours', 'Colour names by score', 'Names under posters are coloured from red to green by the highest score.'],
  ['serverAll', 'Every server that has it', 'A server badge for each server with the title, not just the one it plays from.'],
];
const APPEARANCE_TOGGLES = [
  ['focusBackdrop', 'Backdrop follows selection', 'Home and libraries show the selected title’s artwork behind them.'],
  ['themeMusic', 'Theme music', 'Play a show’s theme on its page, where the server has one.'],
  ['hideSpoilers', 'Hide spoilers', 'Episodes you haven’t started show the show’s picture and no synopsis.'],
];
const LIVE_STEPPERS = [
  ['epgShiftHours', 'Guide time shift', 'For providers whose guide is in the wrong time zone.', -12, 12, 'h'],
  ['guidePastHours', 'Guide history', 'How far back the guide shows, for catch-up.', 0, 168, 'h'],
];

async function loadSettings() {
  const [settings, rows] = await Promise.all([api('GET', '/api/settings'), api('GET', '/api/home/rows')]);
  renderSettings(settings);
  renderHomeRows(rows);
}

function toggleRow(group, [key, label, desc], value) {
  const input = h('input', { type: 'checkbox', checked: value });
  input.addEventListener('change', () => act(null, () => api('POST', '/api/settings', { [group]: { [key]: input.checked } }), 'Saved'));
  return h('div', { class: 'setting' },
    h('div', null, h('div', { text: label }), h('div', { class: 'd', text: desc })),
    h('label', { class: 'switch' }, input, h('span')));
}

function stepperRow(group, [key, label, desc, min, max, unit], value) {
  let v = value;
  const out = h('output', { text: `${v > 0 && min < 0 ? '+' : ''}${v} ${unit}` });
  let saveTimer;
  const set = (n) => {
    v = Math.max(min, Math.min(max, n));
    out.textContent = `${v > 0 && min < 0 ? '+' : ''}${v} ${unit}`;
    clearTimeout(saveTimer);
    saveTimer = setTimeout(() => act(null, () => api('POST', '/api/settings', { [group]: { [key]: v } }), 'Saved'), 600);
  };
  return h('div', { class: 'setting' },
    h('div', null, h('div', { text: label }), h('div', { class: 'd', text: desc })),
    h('div', { class: 'stepper' },
      h('button', { type: 'button', text: '−', 'aria-label': `Decrease ${label}`, onclick: () => set(v - 1) }),
      out,
      h('button', { type: 'button', text: '+', 'aria-label': `Increase ${label}`, onclick: () => set(v + 1) })));
}

/** A menu of {label, value} choices that saves the value itself (numbers or names). */
function valueChoiceRow(group, [key, label, desc], options, value) {
  const select = h('select', { 'aria-label': label },
    ...options.map((o, i) => h('option', { value: String(i), text: o.label, selected: o.value === value })));
  select.addEventListener('change', () => act(null, () => api('POST', '/api/settings', { [group]: { [key]: options[Number(select.value)].value } }), 'Saved'));
  return h('div', { class: 'setting' },
    h('div', null, h('div', { text: label }), h('div', { class: 'd', text: desc })),
    select);
}

function choiceRow(group, [key, label, desc], labels, value) {
  const select = h('select', { 'aria-label': label },
    ...labels.map((text, i) => h('option', { value: String(i), text, selected: i === value })));
  select.addEventListener('change', () => act(null, () => api('POST', '/api/settings', { [group]: { [key]: Number(select.value) } }), 'Saved'));
  return h('div', { class: 'setting' },
    h('div', null, h('div', { text: label }), h('div', { class: 'd', text: desc })),
    select);
}

/** Preset menu plus a text box for a custom string; the app rejects anything that isn't plain printable text. */
function userAgentRow(presets, value) {
  const CUSTOM = '__custom__';
  const isPreset = presets.some((p) => p.value === value);
  const select = h('select', { 'aria-label': 'User-Agent' },
    ...presets.map((p) => h('option', { value: p.value, text: p.label, selected: p.value === value })),
    h('option', { value: CUSTOM, text: 'Custom…', selected: !isPreset }));
  const input = h('input', { type: 'text', value: isPreset ? '' : value, maxlength: '512', placeholder: 'Custom User-Agent', 'aria-label': 'Custom User-Agent', spellcheck: 'false' });
  input.hidden = isPreset;
  const save = (ua) => act(null, () => api('POST', '/api/settings', { live: { userAgent: ua } }), 'Saved');
  select.addEventListener('change', () => {
    const custom = select.value === CUSTOM;
    input.hidden = !custom;
    if (custom) input.focus(); else save(select.value);
  });
  let timer;
  input.addEventListener('input', () => {
    clearTimeout(timer);
    const v = input.value.trim();
    if (v) timer = setTimeout(() => save(v), 800);
  });
  return h('div', { class: 'setting' },
    h('div', null, h('div', { text: 'User-Agent' }), h('div', { class: 'd', text: 'Sent to IPTV providers. A playlist’s own User-Agent overrides this.' })),
    h('div', { class: 'ua' }, select, input));
}

function renderSettings(st) {
  const o = st.options;
  $('#settings-general').replaceChildren(h('h2', { text: 'This device' }),
    valueChoiceRow('general', ['country', 'Country', 'Age ratings, streaming services and release dates follow it.'], o.country, st.general.country));
  $('#settings-player').replaceChildren(h('h2', { text: 'Playback' }),
    choiceRow('player', ['introSkip', 'Skip intros and recaps', 'Show a Skip button, jump past them without asking, or leave them alone.'],
      o.introSkip, st.player.introSkip ?? 1),
    ...PLAYER_SETTINGS.map((d) => toggleRow('player', d, st.player[d[0]])),
    choiceRow('player', ['stillWatching', 'Ask if you\u2019re still watching', 'When episodes have started by themselves this many times in a row with nothing pressed, the next one waits for you.'],
      o.stillWatching, st.player.stillWatching ?? 0),
    choiceRow('player', ['cinemaTrailers', 'Cinema mode', 'Trailers of your other unwatched films before a film starts, where a server holds trailer videos.'],
      ['Off', '1 trailer', '2 trailers', '3 trailers'], st.player.cinemaTrailers ?? 0),
    choiceRow('player', ['audioPassthrough', 'Dolby and DTS passthrough', 'Send Dolby and DTS audio to your TV or receiver as-is, or decode it on this device.'],
      ['Automatic', 'Always (my receiver decodes Dolby and DTS)', 'Off (decode on this device)'], st.player.audioPassthrough ?? 0),
    h('h2', { text: 'Subtitles' }),
    ...SUBTITLE_CHOICES.map((d) => choiceRow('player', d, o[d[0]], st.player[d[0]])),
    toggleRow('player', ['subtitleChoiceFromServer', 'Use your server profile’s subtitle choices', 'When playing from Silo, Jellyfin or Emby, subtitles turn on and off by your profile’s language and mode, such as only when the audio is in another language. What you pick on this TV comes first.'], st.player.subtitleChoiceFromServer ?? true),
    toggleRow('player', ['subtitleFromServer', 'Use your Silo profile’s subtitle style', 'When playing from Silo, subtitles look the way your Silo profile (or its setting for this TV) has them.'], st.player.subtitleFromServer ?? true),
    toggleRow('player', ['subtitleFileStyles', 'Use the file’s own styles', 'Colours, positions and fonts from styled subtitle files instead of the above.'], st.player.subtitleFileStyles),
    toggleRow('player', ['subtitleAssAsAuthored', 'Styled subtitles (ASS / SSA) as the file has them', 'Fonts, positions, signs and karaoke as made. Your size, colour and edge don’t apply to them; turn this off to show their text in your style.'], st.player.subtitleAssAsAuthored ?? true),
    h('h2', { text: 'Other apps' }),
    choiceRow('player', ['externalMedia', 'Play films and shows in', 'Halko’s own player, or another video app such as VLC or MX Player. Another app picks up where you left off and tells Halko where you stopped.'],
      ['Halko', 'Another app'], st.player.externalMedia ?? 0),
    choiceRow('player', ['externalLive', 'Play live TV in', 'Halko’s own player, or another video app. The channel list stays in Halko.'],
      ['Halko', 'Another app'], st.player.externalLive ?? 0));
  $('#settings-appearance').replaceChildren(
    h('h2', { text: 'Appearance' }),
    valueChoiceRow('appearance', ['interfaceScale', 'Interface size', 'Smaller sizes fit more on every TV screen.'], o.interfaceScale, st.appearance.interfaceScale),
    valueChoiceRow('appearance', ['postersPerRow', 'Posters per row', 'In Movies and TV Shows.'], o.postersPerRow, st.appearance.postersPerRow),
    valueChoiceRow('appearance', ['defaultLibrarySection', 'Movies and TV Shows open on', 'The view Movies and TV Shows start in.'], o.defaultLibrarySection, st.appearance.defaultLibrarySection),
    ...APPEARANCE_TOGGLES.map((d) => toggleRow('appearance', d, st.appearance[d[0]])),
    h('h2', { text: 'Poster badges' }),
    choiceRow('appearance', ['badgeSize', 'Badge size', 'One size for every badge.'], ['Small', 'Medium', 'Large'], st.appearance.badgeSize ?? 1),
    choiceRow('appearance', ['badgeStyle', 'Badge style', 'How every badge is drawn.'],
      ['Standard', 'Minimal', 'Classic', 'Vibrant', 'Pill', 'Square', 'Plate', 'Band'], st.appearance.badgeStyle ?? 0),
    choiceRow('appearance', ['badgeShape', 'Shape', 'Badge corners.'], ['Style’s own', 'Pill', 'Rounded', 'Square'], st.appearance.badgeShape ?? 0),
    choiceRow('appearance', ['badgeWeight', 'Text weight', 'How heavy badge text is.'], ['Style’s own', 'Regular', 'Semibold', 'Extra bold'], st.appearance.badgeWeight ?? 0),
    choiceRow('appearance', ['badgeCaps', 'Capitals', 'Badge text in capitals.'], ['Style’s own', 'On', 'Off'], st.appearance.badgeCaps ?? 0),
    valueChoiceRow('appearance', ['score', 'Score', 'The rating shown on posters.'], o.score, st.appearance.score),
    ...BADGE_TOGGLES.map((d) => toggleRow('appearance', d, st.appearance[d[0]])),
    choiceRow('appearance', ['server', 'Server (left side)', 'Which servers a title is on, when you have more than one: their names, types or logos, on the server type’s colour.'],
      ['Off', 'Server name', 'Server type', 'Server logo'], st.appearance.server ?? 0));
  $('#settings-live').replaceChildren(
    h('h2', { text: 'Live TV & guide' }),
    ...LIVE_TOGGLES.map((d) => toggleRow('live', d, st.live[d[0]])),
    ...LIVE_EXTRA_TOGGLES.map((d) => toggleRow('live', d, st.live[d[0]])),
    valueChoiceRow('live', ['overlayTimeoutSec', 'Channel info closes after', 'How long the channel and programme details stay when nothing is pressed.'], o.overlayTimeoutSec, st.live.overlayTimeoutSec),
    ...LIVE_STEPPERS.map((d) => stepperRow('live', d, st.live[d[0]])),
    h('h2', { text: 'Live TV playback' }),
    ...LIVE_PLAYBACK_TOGGLES.map((d) => toggleRow('live', d, st.live[d[0]])),
    ...LIVE_CHOICES.map((d) => choiceRow('live', d, st.options[d[0]], st.live[d[0]])));
}

/** How playlists update, on the Playlists page beside each playlist's own Update. Drawn once, so typing isn't lost. */
async function renderPlaylistUpdating() {
  const box = $('#playlist-updating');
  if (box.dataset.built) return;
  const st = await api('GET', '/api/settings');
  box.dataset.built = '1';
  box.replaceChildren(h('h2', { text: 'Updating' }),
    toggleRow('live', ['updateOnStart', 'Update when Halko opens', 'Playlists and the guide refresh a minute after Halko opens. A phone does this only on Wi-Fi.'], st.live.updateOnStart),
    stepperRow('live', ['playlistUpdateHours', 'Update playlists every', 'How often playlists and guides refresh.', 1, 168, 'h'], st.live.playlistUpdateHours),
    toggleRow('live', ['backgroundUpdates', 'Update while Halko is closed', 'Keep playlists, the guide and watched sync up to date in the background.'], st.live.backgroundUpdates),
    userAgentRow(st.options.userAgentPresets, st.live.userAgent));
}
