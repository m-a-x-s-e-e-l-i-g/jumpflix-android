// SPDX-License-Identifier: GPL-3.0-only
'use strict';
let music, loadingMusic = false, musicFailed = false;
let sheet = null;
const spotCache = new Map();
const personKey = name => fold(name.trim().replace(/&/g,' and ')).replace(/[^\p{L}\p{N}]+/gu,' ').trim();
const songMatch = (film,term) => term && music?.[film.id]?.find(s=>s.keywords.includes(term));

function loadMusic() {
  if (music || loadingMusic || musicFailed || !capability) return;
  loadingMusic = true;
  command('music');
}
function openSheet(type,film,title) {
  sheet = {type,film};
  $('sheetTitle').textContent = title;
  $('sheetBody').replaceChildren();
  $('sheet').showModal();
  $('sheet').scrollTop = 0;
  $('closeSheet').focus();
}
$('closeSheet').onclick = () => $('sheet').close();
$('sheet').onclose = () => { if (!$('sheet').open) sheet = null; };

function person(name) {
  const key = personKey(name);
  const titles = field => films.filter(f=>f[field]?.some(n=>personKey(n)===key));
  openSheet('person',null,name);
  for (const [field,label] of [['creators','Filmmaker'],['starring','Athlete']]) {
    const matches = titles(field);
    if (!matches.length) continue;
    const list = text('div','');
    $('sheetBody').append(text('h3',label+' · '+matches.length),list);
    appendPages(list,matches,film=>{
      const link = button([film.title,film.year].filter(Boolean).join(' · '),()=>{
        $('sheet').close();
        if (detail?.id === film.id) return;
        show(film);
      },'entry');
      return link;
    });
  }
}
function showMatches(term) {
  const panel = $('matches');
  panel.replaceChildren();
  panel.hidden = screen !== 'search' || !term;
  if (panel.hidden) return;
  const names = new Map();
  for (const film of films) {
    for (const name of [...film.creators || [], ...film.starring || []]) {
      const key = personKey(name);
      if (key && key.includes(term)) names.set(key,name);
    }
    if (names.size >= 6) break;
  }
  if (names.size) {
    const group = text('div','','actions');
    for (const name of [...names.values()].slice(0,6)) group.append(button(name,()=>person(name)));
    panel.append(text('h2','People'),group);
  }
  if (loadingMusic) panel.append(text('p','Searching soundtracks…'));
  if (musicFailed) panel.append(retryMusic());
}
function retryMusic() {
  return button('Retry soundtrack search',()=>{
    musicFailed = false;
    loadMusic();
    if (sheet?.type === 'credits') drawCredits();
    else showMatches(fold($('query').value.trim()));
  });
}
function addDiscovery(panel,film) {
  const actions = text('div','','actions');
  actions.append(button('Reviews',()=>{
    openSheet('reviews',film,'Reviews');
    sheet.seen = new Set();
    loadReviews(0);
  }));
  if (film.type === 'movie') actions.append(button('Spots & songs',()=>credits(film)));
  panel.append(actions);
  for (const [field,label] of [['creators','Filmmakers'],['starring','Athletes']]) {
    const names = [...new Set(film[field] || [])].filter(name=>name.trim());
    if (!names.length) continue;
    const line = text('div','','actions people');
    line.append(text('strong',label));
    for (const name of names) line.append(button(name,()=>person(name)));
    panel.append(line);
  }
}

function loadReviews(offset) {
  sheet.offset = offset;
  sheet.footer = text('p','Loading reviews…');
  $('sheetBody').append(sheet.footer);
  command('reviews',{id:sheet.film.id,offset});
}
function reviewPage(data,offset) {
  if (sheet.offset !== offset) return;
  sheet.footer.remove();
  const panel = $('sheetBody');
  let first;
  for (const review of data?.entries || []) {
    if (sheet.seen.has(review.id)) continue;
    sheet.seen.add(review.id);
    const article = text('article','');
    article.tabIndex = -1;
    article.append(text('strong',review.author),text('span',review.date?.slice(0,10) || ''),
      text('p',review.body));
    panel.append(article);
    first ||= article;
  }
  if (!data || data.more) {
    const more = button(data ? 'More reviews' : 'Retry loading reviews',()=>{
      more.remove();
      loadReviews(data ? offset+10 : offset);
    });
    panel.append(more);
    first ||= more;
  } else if (!sheet.seen.size) panel.append(text('p','No reviews yet.'));
  if (offset) first?.focus();
}

function credits(film) {
  openSheet('credits',film,film.type === 'series' ? 'Spots' : 'Spots & songs');
  if (film.type === 'movie') loadMusic();
  if (!spotCache.has(film.id)) command('spots',{id:film.id});
  drawCredits();
}
function clockTime(s) {
  return Math.floor(s/60)+':'+String(Math.floor(s%60)).padStart(2,'0');
}
function drawCredits() {
  const {film} = sheet;
  const panel = $('sheetBody');
  const focus = panel.contains(document.activeElement) && document.activeElement.textContent;
  panel.replaceChildren();
  function entries(label,items,retry) {
    panel.append(text('h3',label));
    if (items === null) return panel.append(retry);
    if (!items) return panel.append(text('p','Loading…'));
    if (!items.length) return panel.append(text('p','No '+label.toLowerCase()+' listed yet.'));
    for (const item of [...items].sort((a,b)=>(a.start ?? Infinity)-(b.start ?? Infinity))) {
      const title = [item.title,item.artist].filter(Boolean).join(' · ');
      if (!Number.isFinite(item.start) || (!embed(film) && !nativeVideo(film))) {
        panel.append(text('div',title,'entry'));
        continue;
      }
      panel.append(button(clockTime(item.start)+'    '+title,()=>{
        $('sheet').close();
        if (playing?.film.id === film.id) seekTo(playing,item.start);
        else play(film,item.start);
      },'entry'));
    }
  }
  entries('Spots',spotCache.get(film.id),button('Retry spots',()=>{
    spotCache.delete(film.id);
    command('spots',{id:film.id});
    drawCredits();
  }));
  if (film.type === 'movie') entries('Songs',musicFailed ? null : music && (music[film.id] || []),retryMusic());
  if (focus) [...panel.querySelectorAll('button')].find(b=>b.textContent===focus)?.focus({preventScroll:true});
}
function discoveryReply({op,id,offset,data}) {
  if (op === 'music') {
    loadingMusic = false;
    musicFailed = !data;
    if (data) {
      music = data;
      for (const songs of Object.values(data)) {
        for (const s of songs) s.keywords = fold(s.title+' '+s.artist);
      }
    }
    if (screen === 'search' && !detail && !$('sheet').open) {
      const active = document.activeElement.dataset.id;
      const name = $('matches').contains(document.activeElement) && document.activeElement.textContent;
      render();
      if (active) [...$('grid').children].find(c=>c.dataset.id===active)?.focus({preventScroll:true});
      if (name) [...$('matches').querySelectorAll('button')].find(b=>b.textContent===name)?.focus({preventScroll:true});
    }
  } else if (op === 'spots') {
    spotCache.set(id,data);
  }
  if (!$('sheet').open || (op !== 'music' && sheet?.film?.id !== id)) return;
  if (sheet.type === 'credits' && op !== 'reviews') drawCredits();
  if (sheet.type === 'reviews' && op === 'reviews') reviewPage(data,offset);
}
