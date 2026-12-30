// SPDX-License-Identifier: GPL-3.0-only
'use strict';
let playing = null;
function watchKey(film) {
  if (film.type === 'series') return film.id;
  if (nativeVideo(film)) return film.id + (film.playback.kind === 'hls' ? ':hls:' : ':src:') + film.playback.url;
  const src = embed(film);
  if (!src) return film.id;
  const url = new URL(src);
  return film.id + (film.playback.kind === 'youtube' ? ':yt:' : ':vimeo:') + url.pathname.split('/').pop();
}
function playButton(film) {
  const h = historyFor(film);
  return button(!nativeVideo(film) && !embed(film) ? 'Watch on web ↗' : h?.seen ? 'Rewatch' : h ? 'Resume' : '▶  Play', () => play(film), 'primary');
}
function report(force = false) {
  const p = playing;
  if (!p || !member?.history || member.profile.id !== p.owner || historyFor(p.film)?.seen || p.done) return;
  if (!(p.duration > 0 && p.position > 0 && p.position <= p.duration)) return;
  const complete = p.position / p.duration >= .85;
  if (!complete && (p.position < 10 || (!force && Math.abs(p.position - p.last) < 10))) return;
  if (p.position === p.last) return;
  command('progress',{media:watchKey(p.film),position:p.position,duration:p.duration});
  p.last = p.position;
  p.done = complete;
}
function seekTo(p,seconds) {
  seconds = Math.max(0, Math.min(seconds,p.duration || seconds));
  if (!Number.isFinite(seconds)) return;
  if (!p.provider) { p.frame.currentTime = seconds; return; }
  const action = p.youtube ? {event:'command',func:'seekTo',args:[seconds,true]} :
    {method:'setCurrentTime',value:seconds};
  p.frame.contentWindow.postMessage(JSON.stringify(action),p.provider);
}
function play(film,at) {
  $('credits').textContent = film.type === 'movie' ? 'Spots & songs' : 'Spots';
  $('credits').onclick = () => { cancelNext(); credits(film); };
  const src = embed(film);
  if (nativeVideo(film)) return playVideo(film,at);
  if (!src) return website(film);
  const frame = document.createElement('iframe');
  frame.title = film.title;
  frame.referrerPolicy = 'strict-origin-when-cross-origin';
  frame.allow = 'autoplay; encrypted-media; fullscreen; picture-in-picture';
  const position = historyFor(film);
  const start = Math.floor(at ?? (position && !position.seen ? position.position : 0));
  const youtube = film.playback.kind === 'youtube';
  const provider = new URL(src).origin;
  frame.src = src + (youtube ? '&controls=0&enablejsapi=1&start='+start : '&controls=0#t='+start+'s');
  playing = {film,owner:member?.profile.id,frame,provider,youtube,last:start,position:0,duration:0};
  const p = playing;
  frame.onload = () => {
    if (p !== playing) return;
    const post = data => frame.contentWindow.postMessage(JSON.stringify(data),provider);
    if (youtube) {
      post({event:'listening',id:1});
      for (const event of ['onStateChange','onError']) post({event:'command',func:'addEventListener',args:[event]});
    }
    else for (const value of ['timeupdate','play','playing','pause','ended','volumechange','error']) post({method:'addEventListener',value});
  };
  present(p);
}
let hlsLibrary;
async function playVideo(film,at) {
  const video = document.createElement('video');
  video.controls = false;
  video.playsInline = true;
  video.onclick = togglePlay;
  video.autoplay = true;
  const position = historyFor(film);
  const start = at ?? (position && !position.seen ? position.position : 0);
  const p = playing = {film,owner:member?.profile.id,frame:video,last:start,position:0,duration:0};
  video.onloadedmetadata = () => {
    if (p !== playing) return;
    if (start) video.currentTime = start;
    if (Number.isFinite(video.duration)) p.duration = video.duration;
    paint(p);
  };
  video.onplaying = () => playbackState(p,true);
  video.onvolumechange = () => { p.muted = video.muted; paint(p); };
  video.ontimeupdate = video.onpause = video.onended = () => {
    if (p !== playing) return;
    playbackState(p,!video.paused && !video.ended);
    if (!Number.isFinite(video.duration)) return;
    p.position = video.currentTime;
    p.duration = video.duration;
    paint(p);
    report(video.paused || video.ended);
    if (video.ended) ended(p);
  };
  present(p);
  video.onerror = () => {
    if (p !== playing) return;
    playbackState(p,false);
    $('playing').textContent = 'Playback unavailable. Try watching on the web.';
    reveal();
  };
  if (film.playback.kind === 'direct' || video.canPlayType('application/vnd.apple.mpegurl')) {
    video.src = film.playback.url;
    return;
  }
  try {
    hlsLibrary ||= new Promise((resolve,reject) => {
      const script = document.createElement('script');
      script.onload = resolve;
      script.onerror = reject;
      script.src = '/hls.js';
      document.head.append(script);
    });
    await hlsLibrary;
    if (p !== playing) return;
    if (!Hls.isSupported()) return video.onerror();
    p.hls = new Hls({enableWorker:false});
    p.hls.on(Hls.Events.ERROR, (_,info) => { if (info.fatal) video.onerror(); });
    p.hls.attachMedia(video);
    p.hls.loadSource(film.playback.url);
  } catch { video.onerror(); }
}
window.addEventListener('message', event => {
  const p = playing;
  if (!p?.provider || event.source !== p.frame.contentWindow || event.origin !== p.provider) return;
  let data;
  try { data = typeof event.data === 'string' ? JSON.parse(event.data) : event.data; } catch { return; }
  if (!data || typeof data !== 'object') return;
  if (data.event === 'onError' || data.event === 'error') {
    playbackState(p,false);
    $('playing').textContent = 'Playback unavailable. Try watching on the web.';
    return;
  }
  const info = p.youtube && data.event === 'onStateChange' ? {playerState:data.info}
    : p.youtube ? data.info : (data.data || {});
  if (!info || typeof info !== 'object') return;
  if (Number.isFinite(info.duration)) p.duration = info.duration;
  const pos = p.youtube ? info.currentTime : info.seconds;
  if (Number.isFinite(pos)) p.position = pos;
  if (typeof info.muted === 'boolean') p.muted = info.muted;
  if (p.youtube ? info.playerState === 1 : ['play','playing'].includes(data.event)) playbackState(p,true);
  if (p.youtube ? info.playerState === 2 : data.event === 'pause') playbackState(p,false);
  const finished = p.youtube ? info.playerState === 0 : data.event === 'ended';
  if (p.duration > 0 && finished) p.position = p.duration;
  if (finished) playbackState(p,false);
  paint(p);
  report(data.event === 'pause' || info.playerState === 2);
  if (finished) ended(p);
});
$('back').onclick = () => $('player').close();
function removePlayer() {
  clearTimeout(hideTimer);
  scrubbing = false;
  cancelNext();
  report(true);
  playing?.hls?.destroy();
  playing?.frame.remove();
  playing = null;
}
$('player').onclose = () => {
  removePlayer();
  if (member) {
    if (detail) {
      hero(detail);
      if (detail.type === 'series') episodeRows(episodes.get(detail.slug));
    } else render();
    $('hero').querySelector('.primary')?.focus({preventScroll:true});
  }
};
document.addEventListener('visibilitychange', () => { if (document.hidden) report(true); });
function episodeFilm(series,ep) {
  return {...series,id:series.id+':ep:'+ep.id,title:ep.title,playback:ep.playback};
}
function successor(film) {
  if (film.type !== 'series' || film.paid) return;
  const series = episodes.get(film.slug);
  if (!series || series.paid) return;
  const order = series.seasons.flatMap(season=>season.episodes)
    .filter(ep=>ep.available !== false && ep.playback).map(ep=>episodeFilm(series,ep));
  const index = order.findIndex(ep=>ep.id===film.id);
  if (index >= 0) return order.slice(index+1).find(ep=>nativeVideo(ep) || embed(ep));
}
try {
  const saved = localStorage.getItem('autoplay');
  if (['0','5','8','15'].includes(saved)) $('delay').value = saved;
} catch {}
$('delay').onchange = () => { try { localStorage.setItem('autoplay',$('delay').value); } catch {} };
let nextTimer;
function cancelNext() {
  if ($('nextUp').hidden) return false;
  clearInterval(nextTimer);
  $('nextUp').hidden = true;
  $('playNext').onclick = null;
  $('back').focus();
  return true;
}
$('cancelNext').onclick = cancelNext;
function ended(p) {
  if (p !== playing || p.finished || !p.duration || !$('player').open) return;
  p.finished = true;
  let left = Number($('delay').value);
  if (!left || $('sheet').open) return;
  const next = successor(p.film);
  if (!next) return;
  function advance() {
    if (playing !== p || !$('player').open || $('nextUp').hidden) return;
    removePlayer();
    play(next);
  }
  const update = () => $('nextLabel').textContent = 'Up next in '+left+'s · '+next.title;
  $('playNext').onclick = advance;
  $('nextUp').hidden = false;
  $('playNext').focus();
  update();
  nextTimer = setInterval(()=>{ if (--left <= 0) advance(); else update(); },1000);
}
send('ready');
