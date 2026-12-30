// SPDX-License-Identifier: GPL-3.0-only
'use strict';
let fullscreen = false, hideTimer, scrubbing = false;
function setFullscreen(value) {
  fullscreen = value;
  $('expand').setAttribute('aria-label',value ? 'Exit fullscreen' : 'Fullscreen');
  $('expand').classList.toggle('active',value);
  if (playing) reveal();
}
function reveal() {
  clearTimeout(hideTimer);
  $('player').classList.remove('quiet');
  if (!playing?.running || scrubbing || !$('nextUp').hidden || $('sheet').open) return;
  hideTimer = setTimeout(()=>{
    if (playing?.running && !scrubbing && $('nextUp').hidden && !$('sheet').open)
      $('player').classList.add('quiet');
  },2000);
}
function drawableTime(seconds) {
  const t = Math.max(0, Math.floor(seconds || 0));
  return (t>=3600 ? Math.floor(t/3600)+':' : '') +
    String(Math.floor(t/60)%60).padStart(2,'0')+':'+String(t%60).padStart(2,'0');
}
function paint(p) {
  if (playing !== p) return;
  const position = scrubbing ? Number($('timeline').value) : p.position;
  $('elapsed').textContent = drawableTime(position);
  $('total').textContent = p.duration ? drawableTime(p.duration) : '--:--';
  $('timeline').disabled = !(p.duration > 0);
  if (!scrubbing) {
    $('timeline').max = String(p.duration || 1);
    $('timeline').value = String(position);
  }
  $('timeline').setAttribute('aria-valuetext',drawableTime(position));
  for (const [id,active,on,off] of [['toggle',p.running,'Pause','Play'],['sound',p.muted,'Unmute','Mute']]) {
    $(id).classList.toggle('active',!!active);
    $(id).setAttribute('aria-label',active ? on : off);
    $(id).title = active ? on : off;
  }
}
function playbackState(p,running) {
  if (playing !== p || p.running === running) return;
  p.running = running;
  if (running) { cancelNext(); p.finished = false; }
  paint(p);
  reveal();
}
function sendPlayer(p,youtube,vimeo,value) {
  if (p !== playing || !p.frame.contentWindow) return;
  const payload = p.youtube ? {event:'command',func:youtube,args:[]} : {method:vimeo,value};
  p.frame.contentWindow.postMessage(JSON.stringify(payload),p.provider);
}
function togglePlay() {
  const p = playing;
  if (!p) return;
  cancelNext();
  if (p.finished) { seekTo(p,0); p.finished = false; }
  if (p.provider) sendPlayer(p,p.running ? 'pauseVideo':'playVideo',p.running ? 'pause':'play');
  else if (p.running) p.frame.pause();
  else p.frame.play().catch(()=>{if(playing===p) $('playing').textContent='Playback unavailable. Try watching on the web.';});
  reveal();
}
function toggleMute() {
  const p = playing;
  if (!p) return;
  if (p.provider) sendPlayer(p,p.muted?'unMute':'mute','setMuted',!p.muted);
  else p.frame.muted = !p.muted;
  p.muted = !p.muted;
  paint(p);
  reveal();
}
function skip(delta) {
  if (!playing?.duration) return;
  seekTo(playing,playing.position+delta);
  reveal();
}
function present(p) {
  scrubbing = false;
  p.running = false;
  p.muted = false;
  $('player').classList.toggle('embedded',!!p.provider);
  $('playing').textContent = p.film.title;
  $('source').onclick = () => website(p.film);
  $('player').append(p.frame);
  if (!$('player').open) $('player').showModal();
  $('back').focus();
  paint(p);
  reveal();
}
$('toggle').onclick = togglePlay;
$('sound').onclick = toggleMute;
$('rewind').onclick = () => skip(-10);
$('forward').onclick = () => skip(10);
$('expand').onclick = () => send('fullscreen');
$('timeline').onpointerdown = () => { scrubbing = true; reveal(); };
$('timeline').oninput = () => {
  scrubbing = true;
  if (playing) paint(playing);
  reveal();
};
$('timeline').onchange = () => {
  const position = Number($('timeline').value);
  scrubbing = false;
  if (playing) seekTo(playing,position);
  reveal();
};
function releaseScrub() {
  if (!scrubbing) return;
  scrubbing = false;
  if (playing) paint(playing);
  reveal();
}
$('timeline').onpointercancel = $('timeline').onblur = releaseScrub;
$('timeline').onpointerup = () => setTimeout(releaseScrub,0);
for (const event of ['pointermove','pointerdown','focusin']) $('player').addEventListener(event,reveal);
$('sheet').addEventListener('close',()=>{ if (playing) reveal(); });
function playerKey(e) {
  if (!playing || $('sheet').open || e.ctrlKey || e.metaKey || e.altKey) return false;
  reveal();
  if (e.key==='Escape') {
    if (cancelNext()) { e.preventDefault(); return true; }
    if (fullscreen) { e.preventDefault(); send('exitfull'); return true; }
    return false;
  }
  if (e.target === $('timeline') && ['Home','End','ArrowLeft','ArrowRight'].includes(e.key)) return true;
  const key = e.key.toLowerCase();
  if (key===' ' || key==='k') { if (!e.repeat) togglePlay(); }
  else if (key==='m') { if (!e.repeat) toggleMute(); }
  else if (key==='f') { if (!e.repeat) send('fullscreen'); }
  else if (key==='j' || key==='l') skip(key==='j' ? -10 : 10);
  else return false;
  e.preventDefault();
  return true;
}
