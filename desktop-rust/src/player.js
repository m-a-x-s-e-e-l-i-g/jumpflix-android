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
function play(film) {
  const src = embed(film);
  if (nativeVideo(film)) return playVideo(film);
  if (!src) return website(film);
  const frame = document.createElement('iframe');
  frame.title = film.title;
  frame.referrerPolicy = 'strict-origin-when-cross-origin';
  frame.allow = 'autoplay; encrypted-media; fullscreen; picture-in-picture';
  const position = historyFor(film);
  const start = position && !position.seen ? Math.floor(position.position) : 0;
  const youtube = film.playback.kind === 'youtube';
  const provider = new URL(src).origin;
  frame.src = src + (youtube ? '&enablejsapi=1&start='+start : '#t='+start+'s');
  playing = {film,owner:member?.profile.id,frame,provider,youtube,last:start,position:0,duration:0};
  frame.onload = () => {
    const post = data => frame.contentWindow.postMessage(JSON.stringify(data),provider);
    if (youtube) post({event:'listening',id:1});
    else for (const value of ['timeupdate','pause','ended']) post({method:'addEventListener',value});
  };
  $('playing').textContent = film.title;
  $('source').onclick = () => website(film);
  $('player').append(frame);
  $('player').showModal();
  $('back').focus();
}
let hlsLibrary;
async function playVideo(film) {
  const video = document.createElement('video');
  video.controls = true;
  video.autoplay = true;
  const position = historyFor(film);
  const start = position && !position.seen ? position.position : 0;
  const p = playing = {film,owner:member?.profile.id,frame:video,last:start,position:0,duration:0};
  video.onloadedmetadata = () => { if (start) video.currentTime = start; };
  video.ontimeupdate = video.onpause = video.onended = () => {
    if (p !== playing || !Number.isFinite(video.duration)) return;
    p.position = video.currentTime;
    p.duration = video.duration;
    report(video.paused || video.ended);
  };
  $('playing').textContent = film.title;
  $('source').onclick = () => website(film);
  $('player').append(video);
  $('player').showModal();
  $('back').focus();
  video.onerror = () => { if (p === playing) $('playing').textContent = 'Playback unavailable. Try watching on the web.'; };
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
  const info = p.youtube ? data.info : data.data;
  if (!info || typeof info !== 'object') return;
  if (Number.isFinite(info.duration)) p.duration = info.duration;
  const pos = p.youtube ? info.currentTime : info.seconds;
  if (Number.isFinite(pos)) p.position = pos;
  if (p.duration > 0 && (p.youtube ? info.playerState === 0 : data.event === 'ended')) p.position = p.duration;
  report(data.event === 'pause' || info.playerState === 2);
});
$('back').onclick = () => $('player').close();
$('player').onclose = () => {
  report(true);
  playing?.hls?.destroy();
  playing?.frame.remove();
  playing = null;
  if (member) {
    if (detail) {
      hero(detail);
      if (detail.type === 'series') episodeRows(episodes.get(detail.slug));
    } else render();
    $('hero').querySelector('.primary')?.focus({preventScroll:true});
  }
};
document.addEventListener('visibilitychange', () => { if (document.hidden) report(true); });
send('ready');
