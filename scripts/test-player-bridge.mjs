// SPDX-License-Identifier: GPL-3.0-only
// Execute the actual inline provider scripts with SDK doubles; no network required.
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';

const kotlin = readFileSync(new URL('../app/src/main/java/tv/jumpflix/player/EmbedDocument.kt', import.meta.url), 'utf8');
const templates = kotlin.match(/if \(source.kind == "youtube"\) """([\s\S]*?)"""\.trimIndent\(\) else """([\s\S]*?)"""\.trimIndent/);
assert.ok(templates, 'Provider templates found');
function document(kind, sdk) {
  const frame = { contentWindow: {} };
  const listeners = {};
  const sandbox = { window: {}, document: { getElementById: () => frame }, setInterval() {}, ...sdk };
  sandbox.window.addEventListener = (name, callback) => { listeners[name] = callback; };
  const context = vm.createContext(sandbox);
  const html = templates[kind === 'youtube' ? 1 : 2]
    .replaceAll('$id', '"testVideoId"').replaceAll('$start', '0')
    .replaceAll('${source.providerId}', '123456').replaceAll('${vimeoHash}', '').replaceAll('${start}', '0');
  for (const script of html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/g)) vm.runInContext(script[1], context);
  return { ...sandbox, listeners, frame };
}
const flush = () => new Promise(resolve => setImmediate(resolve));

test('YouTube delegates its controls to JUMPFLIX while SDK commands still drive playback', () => {
  let options;
  const video = { position: 20, duration: 60, state: 1, muted: false, rate: 1,
    getCurrentTime() { return this.position; }, getDuration() { return this.duration; },
    getPlayerState() { return this.state; }, getPlaybackRate() { return this.rate; },
    isMuted() { return this.muted; }, getAvailablePlaybackRates() { return [1, 2]; },
    pauseVideo() { this.state = 2; }, playVideo() { this.state = 1; },
    seekTo(value) { this.position = value; }, setPlaybackRate(value) { this.rate = value; },
    mute() { this.muted = true; }, unMute() { this.muted = false; }
  };
  const page = document('youtube', { YT: { Player: function (_, config) { options = config; return video; } } });
  page.onYouTubeIframeAPIReady(); options.events.onReady();
  assert.equal(options.playerVars.controls, 0, 'The embedded player must not add a second control bar');
  assert.equal(options.playerVars.fs, 0, 'Fullscreen belongs to the native player');
  assert.equal(options.playerVars.origin, 'https://www.jumpflix.tv');
  const command = (name, value) => page.window.jumpflixCommand({ name, value });
  command('toggle'); assert.equal(video.state, 2); assert.equal(page.window.jumpflixState.paused, true);
  command('toggle'); assert.equal(video.state, 1); assert.equal(page.window.jumpflixState.paused, false);
  command('pause'); command('pause'); assert.equal(video.state, 2);
  command('play'); command('play'); assert.equal(video.state, 1);
  command('relative', -100); assert.equal(video.position, 0);
  command('seek', 100); assert.equal(video.position, 60);
  command('rate', 1.5); assert.equal(video.rate, 1);
  command('rate', 2); assert.equal(video.rate, 2);
  command('mute'); assert.equal(page.window.jumpflixState.muted, true);
  video.state = 2; options.events.onStateChange();
  assert.equal(page.window.jumpflixState.ended, false);
  video.state = 0; options.events.onStateChange();
  assert.equal(page.window.jumpflixState.ended, true);
  command('play'); assert.equal(page.window.jumpflixState.ended, false);
});

function vimeoPage() {
  const events = {};
  const video = { position: 20, duration: 60, paused: false, muted: false,
    on(name, callback) { events[name] = callback; }, ready: () => Promise.resolve(),
    getDuration() { return Promise.resolve(this.duration); }, getCurrentTime() { return Promise.resolve(this.position); },
    getPaused() { return Promise.resolve(this.paused); }, getMuted() { return Promise.resolve(this.muted); },
    getPlaybackRate: () => Promise.resolve(1),
    setCurrentTime(value) { this.position = value; return Promise.resolve(value); },
    setMuted(value) { this.muted = value; events.volumechange(); return Promise.resolve(value); },
    play() { this.paused = false; events.play(); return Promise.resolve(); },
    pause() { this.paused = true; events.pause(); return Promise.resolve(); },
    setPlaybackRate: () => Promise.reject(new Error('Owner disabled speed'))
  };
  return { page: document('vimeo', { Vimeo: { Player: function () { return video; } } }), video, events };
}

test('Android Vimeo marks an actual end, never just a paused position', async () => {
  const { page, events } = vimeoPage(); await flush();
  events.play(); events.timeupdate({ seconds: 60, duration: 60 }); events.pause();
  assert.equal(page.window.jumpflixState.ended, false);
  events.ended(); assert.equal(page.window.jumpflixState.ended, true);
  events.play(); assert.equal(page.window.jumpflixState.ended, false);
});

test('Vimeo mute, seeking, and unavailable speed keep playback state intact', async () => {
  const { page, video } = vimeoPage(); await flush();
  const command = async (name, value) => { page.window.jumpflixCommand({ name, value }); await flush(); };
  await command('toggle'); assert.equal(page.window.jumpflixState.paused, true);
  await command('play'); await command('play'); assert.equal(video.paused, false);
  await command('pause'); await command('pause'); assert.equal(video.paused, true);
  await command('relative', 100); assert.equal(video.position, 60);
  await command('seek', -100); assert.equal(video.position, 0);
  await command('mute'); assert.equal(page.window.jumpflixState.muted, true);
  await command('rate', 2);
  assert.equal(page.window.jumpflixState.controlError, true);
  assert.equal(page.window.jumpflixState.error, undefined);
  assert.equal(page.window.jumpflixState.ready, true);
});

test('Vimeo ignores spoofed messages but reports early owner privacy failures', async () => {
  const { page } = vimeoPage();
  const message = { event: 'error', data: { name: 'PrivacyError', method: 'play' } };
  page.listeners.message({ origin: 'https://evil.test', source: page.frame.contentWindow, data: message });
  assert.equal(page.window.jumpflixState.error, undefined);
  page.listeners.message({ origin: 'https://player.vimeo.com', source: {}, data: message });
  assert.equal(page.window.jumpflixState.error, undefined);
  page.listeners.message({ origin: 'https://player.vimeo.com', source: page.frame.contentWindow, data: JSON.stringify(message) });
  await flush();
  assert.equal(page.window.jumpflixState.errorName, 'PrivacyError');
  assert.equal(page.window.jumpflixState.ready, false);
});

test('An early lifecycle pause survives Vimeo SDK initialization', async () => {
  const { page, video } = vimeoPage();
  page.window.jumpflixCommand({ name: 'pause' }); await flush();
  assert.equal(video.paused, true);
});

// Use the desktop fallback's actual scripts, without starting a browser or loading a remote SDK.
const desktop = readFileSync(new URL('../desktop/src/main/kotlin/tv/jumpflix/desktop/DesktopPlayer.kt', import.meta.url), 'utf8');
function desktopPlayer(marker, overrides) {
  const scripts = [...desktop.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(match => match[1]);
  const context = vm.createContext({ window: {}, document: { getElementById: () => ({}) }, ...overrides });
  for (const match of ['function report(', marker]) {
    const script = scripts.find(body => body.includes(match));
    assert.ok(script, match);
    vm.runInContext(script.replaceAll('$start', '0').replaceAll('$url', '"https://example.test/film.mp4"')
      .replaceAll('${source.kind == "hls"}', 'false'), context);
  }
  return context;
}

test('Desktop YouTube credit seek calls the player and reports the new position', () => {
  let time = 0, tick, reported, state;
  const target = { seekTo(seconds, allow) { assert.equal(allow, true); time = seconds; },
    getCurrentTime: () => time, getDuration: () => 400 };
  const page = desktopPlayer('function onYouTubeIframeAPIReady', {
    setInterval(callback) { tick = callback; },
    YT: { Player: function (_, options) { options.events.onReady({ target }); state = options.events.onStateChange; } }
  });
  page.window.jumpflixPosition = seconds => { reported = seconds; };
  page.onYouTubeIframeAPIReady();
  page.window.jumpflixSeek(208);
  tick();
  assert.equal(reported, 208);
  const messages = [];
  page.window.jumpflixPlayerStatus = status => messages.push(status);
  for (const data of [1, 2, 3, 0]) state({ data });
  assert.deepEqual(messages, ['playing', 'pause', 'ended']);
});

test('Desktop Vimeo seek and playback updates stay connected', () => {
  let update, reported;
  const page = desktopPlayer('const vimeo =', { Vimeo: { Player: function () {
    this.on = (event, callback) => { if (event === 'timeupdate') update = callback; };
    this.setCurrentTime = seconds => update({ seconds, duration: 400 });
  } } });
  page.window.jumpflixPosition = seconds => { reported = seconds; };
  page.window.jumpflixSeek(34);
  assert.equal(reported, 34);
});

test('Desktop direct video allows returning to the first credit after resume', () => {
  const video = { addEventListener() {}, currentTime: 84 };
  const page = desktopPlayer('const video =', { document: { getElementById: () => video } });
  page.window.jumpflixSeek(0);
  assert.equal(video.currentTime, 0);
});

test('Desktop does not trigger autoplay on transient HLS ended events or seeks', () => {
  const events = {}, messages = [];
  const video = { addEventListener(name, fn) { events[name] = fn; }, currentTime: 85, duration: 100, ended: true };
  const page = desktopPlayer('const video =', { document: { getElementById: () => video } });
  page.window.jumpflixPlayerStatus = status => messages.push(status);
  events.playing(); events.ended(); events.pause();
  video.currentTime = 100; video.seeking = true; events.ended();
  assert.deepEqual(messages, ['playing', 'pause']);
  video.seeking = false; events.ended();
  assert.equal(messages.at(-1), 'ended');
});

test('Hosted player only forwards verified endings from the media player', () => {
  const events = {}, messages = [];
  const bridge = desktop.match(/const val hostedPlayerEvents = """([\s\S]*?)"""/)[1];
  vm.runInNewContext(bridge, { window: { jumpflixPlayerStatus: name => messages.push(name) },
    document: { addEventListener(name, fn) { events[name] = fn; } } });
  const target = { localName: 'video', currentTime: 89, duration: 90 };
  events.ended({ target });
  target.localName = 'media-player'; target.seeking = true; events.ended({ target });
  target.seeking = false; events.playing({ target }); events.ended({ target });
  assert.deepEqual(messages, ['playing', 'ended']);
});
