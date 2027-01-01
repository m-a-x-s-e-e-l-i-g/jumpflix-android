// SPDX-License-Identifier: GPL-3.0-only
'use strict';
let member = null, capability, google = false, busy = '', noticeTimer;
const episodes = new Map();
const historyFor = film => member?.history?.[film.id];
const isSaved = film => member ? member.saved?.includes(film.id) : guestList.has(film.id);
let probeAccount = false, retryTimer;
function connectAccount(key, probe = false) {
  capability = key;
  probeAccount = probe;
  command('resumeSession');
}
function notice(message) {
  clearTimeout(noticeTimer);
  $('notice').textContent = message || '';
  $('notice').hidden = !message;
  if (message) noticeTimer = setTimeout(() => $('notice').hidden = true, 6000);
}
function command(op, args = {}) {
  if (!capability) return notice('The app is still starting.');
  if (!['series','progress','cancel','music','reviews','spots','retryProgress'].includes(op)) {
    if (busy) return;
    busy = op;
    $('cancel').hidden = !['google','link'].includes(op);
    $('signin').querySelectorAll('button').forEach(b => b.disabled = true);
    if (op !== 'resumeSession') notice($('cancel').hidden ? 'Syncing…' : 'Continue in your browser.');
  }
  if (op === 'login' || op === 'google') args.remember = $('remember').checked;
  send('account:' + JSON.stringify({op, key:capability, owner:member?.profile.id, ...args}));
}
$('signin').onsubmit = event => {
  event.preventDefault();
  command('login', {email:$('email').value.trim(),password:$('password').value});
  $('password').value = '';
};
$('google').onclick = () => { $('password').value = ''; command('google'); };
$('restore').onclick = () => command('resumeSession');
$('cancel').onclick = () => command('cancel');
function onAccount(reply) {
  const {op, account, error} = reply;
  if (['music','spots','reviews'].includes(op)) return discoveryReply(reply);
  if (op === 'support') {
    google = reply.google;
    $('google').hidden = !google;
    if (member && screen === 'account' && !detail) showProfile();
    return;
  }
  if (op === 'series') {
    if (reply.series) episodes.set(reply.slug, reply.series);
    if (detail?.slug === reply.slug && detail.type === 'series') episodeRows(reply.series);
    return;
  }
  if (busy === op) {
    busy = '';
    $('cancel').hidden = true;
    $('signin').querySelectorAll('button').forEach(b => b.disabled = false);
  }
  if (op === 'community') return communityReply(reply);
  if (op === 'resumeSession') {
    if (probeAccount) send('probe:account-bridge-ready');
    $('restore').hidden = !!account || !error;
    if (!account) { if (error) notice(error); return; }
  }
  clearTimeout(retryTimer);
  if (account && reply.pending) {
    retryTimer = setTimeout(() => {
      if (member?.profile.id === account.profile.id) command('retryProgress');
    },30000);
  }
  const old = member?.stats?.points;
  const previous = member;
  member = account;
  if (!member && previous) {
    $('member').replaceChildren();
    $('continuing').replaceChildren();
    $('grid').replaceChildren();
    $('picks').replaceChildren();
    $('hero').replaceChildren();
    $('extra').replaceChildren();
    if (detail) showExtra(detail);
  }
  if (member || op === 'logout') {
    $('email').value = $('password').value = '';
    $('restore').hidden = true;
    $('remember').checked = false;
  }
  $('points').hidden = !member?.stats;
  $('points').textContent = member?.stats?.points ?? '';
  const gain = (member?.stats?.points || 0) - old;
  if (error) notice(error);
  else if (gain > 0) notice('+' + gain + ' XPOP');
  else if (op !== 'progress') notice(({review:'Review published',rating:'Rating saved',save:'My list updated',watched:'Marked as watched'})[op]);
  if (['progress','retryProgress'].includes(op) && $('player').open && member) return;
  if (op === 'logout' || (previous && !member)) {
    if ($('sheet').open) $('sheet').close();
    if ($('player').open) $('player').close();
    navigate('account');
    return;
  }
  if (detail) {
    if (!previous && member) showExtra(detail);
    hero(detail);
    if (op === 'review' && !error && $('reviewText') && member) $('reviewText').value = member.reviews[numberOf(detail)];
    if (detail.type === 'series' && episodes.has(detail.slug)) episodeRows(episodes.get(detail.slug));
  } else if (screen !== 'account' || member || previous) render();
}
function saveButton(film) {
  const label = () => isSaved(film) ? '✓  In my list' : '＋  My list';
  const save = button(label(), () => {
    if (member) return command('save',{id:film.id,add:!isSaved(film)});
    if (isSaved(film)) guestList.delete(film.id); else guestList.add(film.id);
    try { localStorage.setItem('saved',JSON.stringify([...guestList])); } catch {}
    save.textContent = label();
  });
  save.disabled = !!member && !member.saved;
  return save;
}
function watchedButton(film) {
  const seen = historyFor(film)?.seen;
  const b = button(seen ? '✓ Watched' : 'Mark watched', () => command('watched',{media:watchKey(film)}));
  b.disabled = !!seen || !member?.history;
  return b;
}
const numberOf = film => film.id.split(':')[1];
function showExtra(film) {
  const panel = $('extra');
  panel.replaceChildren();
  panel.hidden = false;
  addDiscovery(panel,film);
  if (film.type === 'series') {
    const seasons = text('div','Loading episodes…');
    seasons.id = 'seasons';
    panel.append(seasons);
    if (episodes.has(film.slug)) episodeRows(episodes.get(film.slug));
    else command('series',{slug:film.slug});
  }
  if (!member) return;
  const id = numberOf(film);
  panel.append(text('h2','Rate & review'));
  if (member.ratings) {
    const line = text('div','','actions');
    const select = text('select','');
    select.setAttribute('aria-label','Your rating');
    select.append(new Option('Rate this title',''));
    for (let i=1;i<=10;i++) select.append(new Option(i+' / 10',String(i)));
    select.value = String(member.ratings[id] || '');
    line.append(select,button('Save rating', () => {
      if (select.value) command('rating',{id:film.id,value:Number(select.value)});
    }));
    panel.append(line);
  }
  if (member.reviews) {
    const body = text('textarea','');
    body.id = 'reviewText';
    body.maxLength = 2000;
    body.setAttribute('aria-label','Your public review');
    body.placeholder = 'Write a public review…';
    body.value = member.reviews[id] || '';
    panel.append(text('h2','Your review'),body,button('Publish review', () => {
      if (body.value.trim()) command('review',{id:film.id,value:body.value.trim()});
    }));
  }
}
function episodeRows(series) {
  const panel = $('seasons');
  if (!panel) return;
  panel.replaceChildren();
  if (series?.id === detail.id && !series.paid) for (const season of series.seasons) {
    const playable = season.episodes.filter(e => e.playback && e.available !== false);
    if (!playable.length) continue;
    panel.append(text('h2',season.title || 'Season ' + season.number));
    for (const ep of playable) {
      const film = episodeFilm(detail,ep);
      const row = text('div','','episode');
      const play = playButton(film);
      row.append(text('strong',ep.position+'. '+ep.title),play);
      if (film.id === targetEpisode) {
        targetEpisode = null;
        requestAnimationFrame(() => { if (play.isConnected) play.focus(); });
      }
      if (member) row.append(watchedButton(film));
      panel.append(row);
    }
  }
  if (!panel.childElementCount) panel.append(button('View episodes on web ↗',()=>website(detail)));
}
function historyRows() {
  return Object.entries(member?.history || {}).sort((a,b) => b[1].time-a[1].time)
    .map(([id,h]) => ({id,h,film:films.find(f => f.id===id.split(':ep:')[0])})).filter(row => row.film);
}
let targetEpisode = null;
function historyLink(row) {
  const b = titleLink(row.film,historyLabel(row));
  b.onclick = () => {
    targetEpisode = row.id.includes(':ep:') ? row.id : null;
    show(row.film);
  };
  return b;
}
function appendPages(container, entries, create) {
  let index = 0;
  const more = button('Show more', () => append(true));
  function append(focus) {
    more.remove();
    const first = index;
    for (const entry of entries.slice(index,index+12)) {
      const item = create(entry);
      container.append(item);
      if (focus && index === first) item.focus();
      index++;
    }
    if (index < entries.length) container.append(more);
  }
  append(false);
}
function titleLink(film,label) {
  const b = button(label,()=>show(film),'entry');
  b.dataset.id = film.id;
  return b;
}
function duration(sec) {
  return Math.floor(sec/3600)+'h '+Math.floor(sec/60%60)+'m';
}
function historyLabel({film,id,h}) {
  const ep = id.includes(':ep:') ? ' · Episode ' + id.split(':ep:')[1] : '';
  return film.title+ep+(h.seen ? '  ·  Watched' : '  ·  '+Math.floor(100*h.position/h.duration)+'%');
}
function showContinue() {
  const section = $('continuing');
  const recent = historyRows().filter(r => !r.h.seen).slice(0,6);
  section.hidden = !recent.length;
  section.replaceChildren(text('h2','Continue watching'));
  for (const row of recent) section.append(historyLink(row));
}
function showProfile() {
  $('signin').hidden = !!member;
  const panel = $('member');
  panel.replaceChildren();
  panel.before($('community'));
  if (!member) return;
  const {profile,stats,ratings,reviews} = member;
  const actions = text('div','','actions');
  actions.append(button('Profile & lists',()=>community('me')),button('Sync account',()=>command('refresh')),button('Sign out',()=>command('logout')));
  if (profile.google) actions.append(text('span','Google connected'));
  else if (google) actions.append(button('Connect Google account',()=>command('link')));
  panel.append(text('small','YOUR ACCOUNT'),text('h1',profile.name),text('p',profile.email),actions);
  if (stats) {
    panel.append(text('h2',stats.points+' XPOP'));
    const metrics = text('div','','metrics');
    const c = stats.contributions;
    for (const [label,n,weight] of [['Watched',stats.watched_items,5],['Ratings',stats.ratings_count,15],
      ['Reviews',stats.reviews_count,25],['Contribution units',c.units,10]]) {
      const el = text('div','');
      el.append(text('strong',String(n)),text('span',label),text('span',n*weight+' XPOP'));
      metrics.append(el);
    }
    panel.append(metrics,text('p',duration(stats.total_position_seconds || 0)+' watched · '+
      stats.watched_movies+' / '+stats.catalog_movies+' films · '+stats.watched_series+' series · '+
      stats.watched_episodes+' / '+stats.catalog_episodes+' episodes'),
      text('p','Contributions · '+c.approved+' approved · '+c.pending+' pending · '+c.declined+' declined'));
  } else panel.append(text('p','Stats unavailable. Sync your account to try again.'));
  if (member.history) {
    panel.append(text('h2','Watch history'));
    const rows = historyRows();
    if (!rows.length) panel.append(text('p','No available titles watched yet.'));
    const historyList = text('div','');
    panel.append(historyList);
    appendPages(historyList,rows,historyLink);
  }
  if (ratings && Object.keys(ratings).length) {
    panel.append(text('h2','Ratings · '+Number(stats?.average_rating || 0).toFixed(1)+' average'));
    const bins = Array.from({length:10},(_,i)=>Object.values(ratings).filter(n=>n===i+1).length);
    const graph = text('div','','distribution');
    bins.forEach((n,i)=>{
      const bar = document.createElement('meter');
      bar.max = Math.max(1,...bins);
      bar.value = n;
      graph.append(text('span',String(i+1)),bar,text('span',String(n)));
    });
    panel.append(graph);
    const rated = text('div','');
    panel.append(rated);
    appendPages(rated,films.filter(f=>ratings[numberOf(f)]).sort((a,b)=>ratings[numberOf(b)]-ratings[numberOf(a)]),
      film => titleLink(film,film.title+' · '+ratings[numberOf(film)]+'/10'));
  }
  if (reviews && Object.keys(reviews).length) {
    panel.append(text('h2','Your reviews'));
    const reviewed = text('div','');
    panel.append(reviewed);
    appendPages(reviewed,films.filter(f=>reviews[numberOf(f)]),
      film => titleLink(film,film.title+' · '+reviews[numberOf(film)]));
  }
}
