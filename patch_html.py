from pathlib import Path
p=Path('/mnt/data/index.html')
s=p.read_text(encoding='utf-8')
old="""/* ---------- mesin audio: <audio> + Web Audio (analyser) ---------- */
const audio = new Audio();
audio.preload = 'auto';
audio.setAttribute('playsinline', '');
let AC = null, analyser = null, srcNode = null, preGain = null, boostF = null, outGain = null, fbuf = null, graphFailed = false;
"""
new="""/* ---------- mesin audio: Web Audio pada web, Media3 native di APK ---------- */
const NATIVE = !!(window.PemutarNative && typeof window.PemutarNative.selectTrack === 'function');
function makeNativeAudioFacade() {
  const events = new EventTarget();
  let currentTime = 0, duration = 0, paused = true, ended = false, volume = 1;
  const api = {
    addEventListener: events.addEventListener.bind(events),
    removeEventListener: events.removeEventListener.bind(events),
    dispatchEvent: events.dispatchEvent.bind(events),
    load() {}, removeAttribute() {}, setAttribute() {},
    play() { return Promise.resolve(!!window.PemutarNative.play()); },
    pause() { window.PemutarNative.pause(); },
    _update(s) {
      currentTime = Math.max(0, Number(s.time) || 0);
      duration = Math.max(0, Number(s.duration) || duration);
      const wasPlaying = !paused, wasEnded = ended;
      paused = !s.playing; ended = !!s.ended;
      if (wasPlaying !== !paused) {
        events.dispatchEvent(new Event(paused ? 'pause' : 'play'));
        if (!paused) events.dispatchEvent(new Event('playing'));
      }
      events.dispatchEvent(new Event('timeupdate'));
      if (ended && !wasEnded) events.dispatchEvent(new Event('ended'));
    },
    _reset() { currentTime = 0; duration = 0; paused = true; ended = false; events.dispatchEvent(new Event('pause')); }
  };
  Object.defineProperties(api, {
    currentTime: { get: () => currentTime, set: v => { currentTime = Math.max(0, Number(v) || 0); window.PemutarNative.seek(currentTime); } },
    duration: { get: () => duration },
    paused: { get: () => paused },
    ended: { get: () => ended },
    volume: { get: () => volume, set: v => { volume = Math.max(0, Math.min(1, Number(v) || 0)); window.PemutarNative.setVolume(volume); } },
    src: { get: () => '', set: _v => {} }
  });
  return api;
}
const audio = NATIVE ? makeNativeAudioFacade() : new Audio();
if (!NATIVE) { audio.preload = 'auto'; audio.setAttribute('playsinline', ''); }
if (NATIVE) {
  window.__nativePlaybackUpdate = state => audio._update(state || {});
  window.__nativePlaybackError = message => toast(String(message || 'Pemutar Android mengalami kesalahan.'));
}
let AC = null, analyser = null, srcNode = null, preGain = null, boostF = null, outGain = null, fbuf = null, graphFailed = false;
"""
assert old in s
s=s.replace(old,new)
s=s.replace("function ensureGraph() {\n  if (AC) return true;", "function ensureGraph() {\n  if (NATIVE) return false;\n  if (AC) return true;")
s=s.replace("function setBoost(f, gdb) {\n  if (!AC) return;", "function setBoost(f, gdb) {\n  if (NATIVE) { window.PemutarNative.setBoost(f, gdb); return; }\n  if (!AC) return;")
old="""  if (t.del) { audio.removeAttribute('src'); audio.load(); syncPlay(); return; }
  try {
    const url = await trackURL(t);
    if (seq !== loadSeq) return;
    audio.src = url; audio.load();
    if (autoplay) await play();
  } catch (e) { toast('Gagal memuat lagu ini.'); }
"""
new="""  if (t.del) { audio.removeAttribute('src'); audio.load(); if (NATIVE) audio._reset(); syncPlay(); return; }
  try {
    if (NATIVE) {
      const ok = window.PemutarNative.selectTrack(t.id, t.title || '', t.artist || '', t.album || '', Number(t.dur) || 0);
      if (!ok) { toast('File audio native tidak ditemukan. Impor ulang file M4A ini.'); return; }
      audio._update({ time: 0, duration: t.dur || 0, playing: false, ended: false });
      if (autoplay) await play();
      return;
    }
    const url = await trackURL(t);
    if (seq !== loadSeq) return;
    audio.src = url; audio.load();
    if (autoplay) await play();
  } catch (e) { toast('Gagal memuat lagu ini.'); }
"""
assert old in s
s=s.replace(old,new)
s=s.replace("""  ensureGraph();
  try {
    if (AC && AC.state !== 'running') await AC.resume();
    await audio.play();
""","""  if (!NATIVE) {
    ensureGraph();
    if (AC && AC.state !== 'running') await AC.resume();
  }
  try {
    await audio.play();
""")
s=s.replace("function setupMediaSession(t) {\n  if (!('mediaSession' in navigator)) return;", "function setupMediaSession(t) {\n  if (NATIVE || !('mediaSession' in navigator)) return;")
s=s.replace("if ('mediaSession' in navigator) {\n  const A =", "if (!NATIVE && 'mediaSession' in navigator) {\n  const A =")
s=s.replace("function startBoost(p) {\n  if (!ensureGraph()) { toast('Boost butuh Web Audio, belum tersedia di browser ini.'); return; }\n  if (AC.state !== 'running') AC.resume();", "function startBoost(p) {\n  if (!NATIVE && !ensureGraph()) { toast('Boost butuh Web Audio, belum tersedia di browser ini.'); return; }\n  if (!NATIVE && AC.state !== 'running') AC.resume();")
# Add file save helper before ingest function.
needle="""async function ingest(file, alb, prog) {
"""
helper="""async function persistNativeAudio(id, blob) {
  if (!NATIVE) return true;
  const bridge = window.PemutarNative, chunkSize = 48 * 1024;
  if (!bridge.beginTrack(id, blob.size)) return false;
  try {
    for (let offset = 0; offset < blob.size; offset += chunkSize) {
      const bytes = new Uint8Array(await blob.slice(offset, Math.min(offset + chunkSize, blob.size)).arrayBuffer());
      let binary = '';
      for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
      if (!bridge.appendTrackChunk(id, btoa(binary))) throw new Error('Gagal menyimpan potongan audio.');
    }
    if (!bridge.finishTrack(id)) throw new Error('Gagal menyelesaikan penyimpanan audio.');
    return true;
  } catch (e) { try { bridge.cancelTrack(id); } catch (_) {} return false; }
}

async function ingest(file, alb, prog) {
"""
assert needle in s
s=s.replace(needle,helper)
old="""  if (!DB.ok && !LIB.warned) { LIB.warned = true; toast('Browser ini tidak menyimpan lagu secara permanen. Lagu hilang saat halaman ditutup.'); }
  if (await DB.put('audio', { id, blob })) { await DB.put('tracks', trackDoc(t)); await saveAlbums(); }
  return t;
"""
new="""  if (!DB.ok && !LIB.warned) { LIB.warned = true; toast('Browser ini tidak menyimpan lagu secara permanen. Lagu hilang saat halaman ditutup.'); }
  if (await DB.put('audio', { id, blob })) { await DB.put('tracks', trackDoc(t)); await saveAlbums(); }
  if (NATIVE && !(await persistNativeAudio(id, blob))) {
    toast('Lagu tercatat, tetapi salinan pemutar Android gagal disimpan. Coba impor ulang.');
  }
  return t;
"""
assert old in s
s=s.replace(old,new)
# Remove native saved song file when deleted.
s=s.replace("""    DB.del('tracks', t.id); DB.del('audio', t.id);
    const u = t.url, o = t.own;""","""    DB.del('tracks', t.id); DB.del('audio', t.id);
    if (NATIVE) { try { window.PemutarNative.deleteTrack(t.id); } catch (_) {} }
    const u = t.url, o = t.own;""")
# Service worker unnecessary inside native app; already skipped by user agent but make explicit.
p.write_text(s,encoding='utf-8')
print('patched',len(s),'bytes')
