// SPDX-License-Identifier: GPL-3.0-only
'use strict';
const $ = id => document.getElementById(id);
const send = message => window.ipc.postMessage(message);
const nav = ['home', 'search', 'list', 'account'];
const text = (tag, content, cls = '') => {
  const node = document.createElement(tag);
  node.className = cls;
  node.textContent = content;
  return node;
};
const fold = s => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
const byline = film => [film.year, film.duration, ...film.creators || []].filter(Boolean).join('  ·  ');
let films = [], rows = [], screen = 'home', detail = null, origin, limit = 30;
let guestList = new Set();
try { guestList = new Set(JSON.parse(localStorage.getItem('saved') || '[]')); } catch {}
// The engine's default lazy-loading margin can download several screens of full-size posters.
const visible = new IntersectionObserver(entries => {
  for (const {target, isIntersecting} of entries) {
    if (!isIntersecting || !target.isConnected) continue;
    visible.unobserve(target);
    target.src = target.dataset.src;
  }
}, {rootMargin:'100px'});
function poster(film, cls = '') {
  const img = document.createElement('img');
  img.alt = '';
  img.className = cls;
  img.decoding = 'async';
  if (/^https:\/\//i.test(film.thumbnail)) {
    if (cls) img.src = film.thumbnail;
    else { img.dataset.src = film.thumbnail; visible.observe(img); }
  } else img.src = '/popcorn.png';
  img.onerror = () => { img.onerror = null; img.src = '/popcorn.png'; };
  return img;
}
function button(label, action, cls) {
  const b = text('button', label, cls);
  b.onclick = action;
  return b;
}
function nativeVideo(film) {
  return !film.paid && ['direct','hls'].includes(film.playback?.kind) && /^https:\/\//i.test(film.playback.url);
}
function embed(film) {
  if (film.paid || !film.playback) return;
  const {kind, url} = film.playback;
  let u;
  try { u = new URL(url); } catch { return; }
  if (u.protocol !== 'https:' || u.username || u.password) return;
  if (kind === 'youtube' && /^(www\.)?youtube\.com$/.test(u.hostname)) {
    const id = u.searchParams.get('v');
    if (/^[\w-]{11}$/.test(id)) return 'https://www.youtube.com/embed/' + id + '?autoplay=1&playsinline=1';
  }
  if (kind === 'vimeo' && /^(www\.|player\.)?vimeo\.com$/.test(u.hostname)) {
    const parts = u.pathname.match(/^\/(?:video\/)?(\d+)(?:\/([a-f0-9]+))?\/?$/i);
    if (!parts) return;
    const hash = u.searchParams.get('h') || parts[2];
    return 'https://player.vimeo.com/video/' + parts[1] + '?autoplay=1' +
      (/^[a-f0-9]{6,64}$/i.test(hash) ? '&h=' + hash : '');
  }
}
function website(film) { send('title:' + film.type + '/' + film.slug); }
function hero(film) {
  const panel = $('hero');
  panel.replaceChildren();
  panel.hidden = !film;
  if (!film) return;
  const actions = text('div', '', 'actions');
  if (detail) actions.append(button('← Back', back));
  if (film.type === 'series') {
    actions.append(button('Episodes', () => $('seasons')?.querySelector('button')?.focus(), 'primary'));
  } else {
    actions.append(playButton(film));
  }
  actions.append(saveButton(film));
  if (member && detail) actions.append(button('Lists',()=>community('me',film)));
  if (detail && member && film.type === 'movie') actions.append(watchedButton(film));
  panel.append(poster(film,'backdrop'), poster(film,'cover'),
    text('small', detail ? film.type.toUpperCase() : 'FEATURED FILM'),
    text('h1',film.title), text('div',byline(film),'meta'),
    text('p',film.description || ''), actions);
}
function back() {
  if (!detail) return navigate('home');
  detail = null;
  render();
  const card = [...$(origin.area).querySelectorAll('[data-id]')].find(c => c.dataset.id === origin.id);
  window.scrollTo(0,origin.y);
  (card || $(screen)).focus({preventScroll:true});
}
function show(film) {
  const area = document.activeElement.closest('section')?.id || 'browse';
  origin = {id:film.id, y:window.scrollY, area};
  $('profile').hidden = $('continuing').hidden = true;
  detail = film;
  hero(film);
  showExtra(film);
  $('browse').hidden = true;
  window.scrollTo(0,0);
  $('hero').querySelector('.primary').focus();
}
let exploreOrder = [];
function shuffleExplore() {
  const others = films.slice(6).map(f=>f.id);
  for (let i=others.length-1;i>0;i--) {
    const j = Math.floor(Math.random()*(i+1));
    [others[i],others[j]] = [others[j],others[i]];
  }
  exploreOrder = others;
}
$('shuffle').onclick = () => { shuffleExplore(); limit = 30; render(); $('shuffle').focus({preventScroll:true}); };
function homeRows() {
  if (films.length <= 6) return films;
  if (!exploreOrder.length) shuffleExplore();
  const byId = new Map(films.slice(6).map(f=>[f.id,f]));
  const ordered = [];
  for (const id of exploreOrder) {
    if (byId.has(id)) { ordered.push(byId.get(id)); byId.delete(id); }
  }
  return [...films.slice(0,6), ...ordered, ...byId.values()];
}
function cards(from = 0) {
  const chunk = document.createDocumentFragment();
  const picks = document.createDocumentFragment();
  const term = fold($('query').value.trim());
  for (let i=from; i<Math.min(limit,rows.length); i++) {
    const film = rows[i];
    const card = button('',() => show(film),'card');
    card.dataset.id = film.id;
    card.append(poster(film), text('span',film.title));
    if (historyFor(film)?.seen) card.append(text('b','✓ Watched','seen'));
    if (screen === 'search') {
      const song = songMatch(film,term);
      if (song) card.append(text('span','♫ '+song.title+' · '+song.artist,'track'));
    }
    (screen === 'home' && i >= 6 ? picks : chunk).append(card);
  }
  $('grid').append(chunk);
  $('picks').append(picks);
  $('explore').hidden = screen !== 'home' || rows.length <= 6;
  $('more').hidden = rows.length <= limit;
}
function render() {
  $('extra').hidden = true;
  $('extra').replaceChildren();
  $('profile').hidden = screen !== 'account';
  $('browse').hidden = screen === 'account';
  $('continuing').hidden = true;
  $('hero').hidden = screen === 'account';
  $('namedLists').hidden = screen !== 'list' || !member;
  $('query').hidden = screen !== 'search';
  nav.forEach(id => $(id).setAttribute('aria-current',String(screen === id)));
  if (screen === 'account') { showProfile(); return; }
  if (screen === 'search') loadMusic();
  const term = fold($('query').value.trim());
  rows = screen === 'list' ? films.filter(f => isSaved(f)) :
    screen === 'search' ? films.filter(f => f.keywords.includes(term) || songMatch(f,term)) : homeRows();
  showMatches(term);
  const picks = screen === 'home' ? films.filter(f => (embed(f) || nativeVideo(f)) && f.thumbnail && !historyFor(f)?.seen && (!member || member.history)) : [];
  hero(picks[Math.floor(Date.now()/86400000) % picks.length]);
  $('heading').textContent = screen === 'home' ? 'New' : screen === 'list' ?
    (rows.length ? 'My list' : 'Your list is empty') : rows.length + ' results';
  visible.disconnect();
  $('grid').replaceChildren();
  $('picks').replaceChildren();
  cards();
  if (screen === "home") showContinue();
}
function navigate(id) {
  if (id !== 'account') $('password').value = '';
  if (id !== 'search') $('query').value = '';
  targetEpisode = null;
  screen = id;
  detail = null;
  limit = 30;
  render();
  window.scrollTo(0,0);
  if (id === 'search') $('query').focus(); else $(id).focus();
}
for (const id of nav) $(id).onclick = () => navigate(id);
$('full').onclick = () => send('fullscreen');
$('query').oninput = () => { limit = 30; render(); };
$('more').onclick = () => {
  const prev = limit;
  limit += 30;
  cards(prev);
  $('browse').querySelectorAll('.card')[prev]?.focus();
};
document.addEventListener('keydown', e => {
  if (e.key === 'F11') { e.preventDefault(); send('fullscreen'); return; }
  if (playerKey(e)) return;
  if (e.key === 'Escape') {
    e.preventDefault();
    if ($('sheet').open) $('sheet').close();
    else if (cancelNext()) return;
    else if ($('player').open) $('player').close();
    else if (detail || screen !== 'home') back();
    else send('exitfull');
    return;
  }
  if (e.target.matches('textarea,select') || (e.target.matches('input') && ['ArrowLeft','ArrowRight'].includes(e.key))) return;
  if (!e.key.startsWith('Arrow') || e.target.matches('video')) return;
  const root = $('sheet').open ? $('sheet') : $('player').open ? $('player') : document;
  const rect = document.activeElement.getBoundingClientRect();
  const horizontal = ['ArrowLeft','ArrowRight'].includes(e.key);
  const sign = ['ArrowLeft','ArrowUp'].includes(e.key) ? -1 : 1;
  let best, score = Infinity;
  for (const item of root.querySelectorAll('button:not(:disabled),input,textarea,select')) {
    if (!item.offsetWidth || item === document.activeElement) continue;
    const b = item.getBoundingClientRect();
    const x = b.left - rect.left + (b.width - rect.width)/2;
    const y = b.top - rect.top + (b.height - rect.height)/2;
    const distance = (horizontal ? x : y) * sign;
    const offset = Math.abs(horizontal ? y : x);
    if (distance < 1 || (horizontal && offset > 50)) continue;
    if (distance + offset * 2 < score) { best = item; score = distance + offset * 2; }
  }
  e.preventDefault();
  best?.focus();
});
let snapshot;
function receive(items, live, probe) {
  const serialized = JSON.stringify(items);
  const changed = snapshot !== serialized;
  snapshot = serialized;
  const current = document.activeElement;
  if (changed) films = items.map(f => ({...f,keywords:fold([f.title,...f.creators || [],...f.starring || []].join(' '))}));
  if (changed && screen === 'account' && !detail && member) showProfile();
  if (changed && !detail && screen !== 'account' && !$('player').open) {
    const focus = current.dataset.id;
    const action = [...document.querySelectorAll('.actions button')].indexOf(current);
    render();
    if (focus) ([...$('browse').querySelectorAll('.card')].find(c => c.dataset.id === focus) || $(screen)).focus({preventScroll:true});
    else if (action >= 0) document.querySelectorAll('.actions button')[action]?.focus({preventScroll:true});
    else if (!live) $('home').focus();
  }
  if (probe) requestAnimationFrame(() => requestAnimationFrame(() => {
    send('probe:' + (live ? 'live' : 'saved') + ' titles=' + films.length + ' cards=' +
      $('grid').children.length + ' hero=' + !!$('hero').offsetHeight +
      ' requestedPosters=' + document.querySelectorAll('.card img[src]').length);
  }));
}
// player.js sends ready once all local scripts have loaded.
