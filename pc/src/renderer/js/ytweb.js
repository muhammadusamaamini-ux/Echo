// YouTube inside Echo (like the phone): browse and search YouTube in Echo itself, and a Download button
// on every video saves it as audio (joins your songs, and syncs to your phone) or as video (Videos › Echo).
'use strict';

const YTW = { url: 'https://www.youtube.com/', jobs: new Map(), seq: 0 };
const UA = navigator.userAgent.replace(/ (Electron|Echo|echo)\/\S+/g, '');

function ytVideoId(url) {
  const m = /(?:[?&]v=|youtu\.be\/|\/shorts\/|\/live\/|\/embed\/)([A-Za-z0-9_-]{11})/.exec(url || '');
  return m ? m[1] : null;
}

/** Opens YouTube in a new Echo tab. A search text or a YouTube link both work. */
function openYouTube(urlOrSearch) {
  let url = 'https://www.youtube.com/';
  if (urlOrSearch) {
    const t = String(urlOrSearch).trim();
    url = /^https?:\/\//.test(t) ? t : 'https://www.youtube.com/results?search_query=' + encodeURIComponent(t);
  }
  go('ytweb', url);
}

/** One YouTube page (with its own back/forward and Download button) for a tab. */
function buildYtPane(startUrl, tab) {
  const wv = document.createElement('webview');
  wv.setAttribute('partition', 'persist:youtube'); // stays signed in, like a browser
  wv.setAttribute('useragent', UA);
  wv.setAttribute('src', startUrl);
  wv.className = 'ytweb';
  const go = (t) => wv.loadURL(/^https?:\/\//.test(t) ? t : 'https://www.youtube.com/results?search_query=' + encodeURIComponent(t));
  const addr = el('input.addr', { type: 'text', value: startUrl, spellcheck: false, placeholder: 'Search YouTube or paste a link',
    onkeydown: (e) => { if (e.key === 'Enter') { const t = addr.value.trim(); if (t) go(t); } } });
  const dl = el('button.btn.primary.dlbtn', { onclick: () => ytDownload(wv.getURL(), wv.getTitle()) }, '⬇ Download');
  dl.style.display = ytVideoId(startUrl) ? '' : 'none';
  const back = iconBtn('back', 'Back', () => wv.canGoBack() && wv.goBack());
  const fwd = iconBtn('back', 'Forward', () => wv.canGoForward() && wv.goForward());
  fwd.firstChild.style.transform = 'scaleX(-1)';
  const bar = el('div.webbar', back, fwd,
    iconBtn('update', 'Reload', () => wv.reload()),
    iconBtn('home', 'YouTube home', () => wv.loadURL('https://www.youtube.com/')),
    addr, dl);
  const update = () => {
    let u = '';
    try { u = wv.getURL(); } catch (e) { return; }
    if (document.activeElement !== addr) addr.value = u;
    dl.style.display = ytVideoId(u) ? '' : 'none';
  };
  wv.addEventListener('did-navigate', update);
  wv.addEventListener('did-navigate-in-page', update); // YouTube changes pages without reloading
  wv.addEventListener('page-title-updated', (e) => {
    update();
    tab.webTitle = (e.title || 'YouTube').replace(/^\(\d+\)\s*/, '').replace(/ - YouTube$/, '') || 'YouTube';
    renderTabBar();
  });
  // music in Echo pauses while a YouTube video plays
  wv.addEventListener('media-started-playing', () => { if (!audio.paused) audio.pause(); });
  return el('div.webwrap.tabpane', bar, wv);
}

// ---------- downloading ----------

async function ytDownload(url, pageTitle) {
  const id = ytVideoId(url);
  if (!id) { toast('Open a video first'); return; }
  const clean = 'https://www.youtube.com/watch?v=' + id;
  const wait = progressBox('Getting the video\'s details…');
  wait.set(30, (pageTitle || '').replace(/ - YouTube$/, '') || 'One moment');
  const info = await api.ytInfo(clean);
  wait.close();
  if (!info || info.error) { alertBox('Can\'t download', (info && info.error) || 'Something went wrong.'); return; }
  const opts = [{ label: '🎵 Audio (M4A) — joins your Echo songs', audio: true }];
  for (const h of info.heights.filter((x) => x <= 1080)) opts.push({ label: `🎬 Video ${h}p (MP4)`, height: h });
  if (opts.length === 1) opts.push({ label: '🎬 Video (MP4)', height: 720 });
  const i = await choose(info.title, opts.map((o) => o.label), 'Save as:');
  if (i < 0) return;
  // you choose the folder (and name); Echo remembers the folder for next time
  const opt = opts[i];
  const sys = await api.info();
  const key = opt.audio ? 'ytAudioDir' : 'ytVideoDir';
  const dir = L.prefs[key] || (opt.audio ? sys.music : sys.videos) + '\\Echo';
  const ext = opt.audio ? 'm4a' : 'mp4';
  const name = info.title.replace(/[\\/:*?"<>|]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 120) || 'YouTube';
  const dest = await api.saveDialog({ title: opt.audio ? 'Save the audio' : 'Save the video', defaultPath: dir + '\\' + name + '.' + ext,
    filters: [opt.audio ? { name: 'Audio (M4A)', extensions: ['m4a'] } : { name: 'Video (MP4)', extensions: ['mp4'] }] });
  if (!dest) return;
  L.prefs[key] = dest.replace(/[\\/][^\\/]*$/, '');
  save();
  opt.dest = dest;
  startYtJob(clean, info, opt);
}

function startYtJob(url, info, opt) {
  const id = 'y' + (++YTW.seq);
  const row = el('div.dlrow');
  const name = el('div.dlname', (opt.audio ? '🎵 ' : '🎬 ') + info.title);
  const stat = el('div.dlstat', 'Starting…');
  const bar = el('div.bar', el('i'));
  const x = iconBtn('close', 'Cancel', () => { api.ytCancel(id); row.remove(); tidyDl(); dlUpdate(id, { state: 'failed', error: 'Cancelled' }); });
  row.append(el('div.dlhead', name, x), bar, stat);
  dlPanel().appendChild(row);
  YTW.jobs.set(id, { row, stat, bar });
  const rec = dlRecord({ id, url, title: info.title, audio: !!opt.audio, dest: opt.dest });
  toast('Downloading to ' + (opt.dest || '').replace(/[\\/][^\\/]*$/, ''));
  api.ytDownload(id, url, { audio: !!opt.audio, height: opt.height, title: info.title, dest: opt.dest }).then(async (r) => {
    YTW.jobs.delete(id);
    if (!row.isConnected) return; // cancelled
    if (!r || !r.ok) {
      r = r || {};
      dlUpdate(id, { state: 'failed', error: r.cancelled ? 'Cancelled' : (r.error || 'Download failed') });
      stat.textContent = 'Failed';
      row.classList.add('err');
      if (!r.cancelled) alertBox('Download failed', r.error || 'Try again in a little while.');
      setTimeout(() => { row.remove(); tidyDl(); }, 8000);
      return;
    }
    bar.firstChild.style.width = '100%';
    dlUpdate(id, { state: 'done', pct: 100, path: r.path });
    if (opt.audio) {
      const s = { id: localSongId(r.path), source: 'file', path: r.path, uri: await api.fileUrl(r.path), title: info.title,
        artist: info.author, album: 'YouTube', duration: Math.round((info.duration || 0) * 1000), added: Date.now() };
      addSong(s);
      save();
      if (NAV.view === 'songs' || NAV.view === 'home') refreshView();
      stat.innerHTML = '';
      stat.append('Saved · in your songs ', el('a', { href: '#', onclick: (e) => { e.preventDefault(); api.showInFolder(r.path); } }, 'Show in folder'), ' · ', el('a', { href: '#', onclick: (e) => { e.preventDefault(); playList([song(s.id) || s], 0); } }, 'Play'));
    } else {
      VIDS = null; // the Videos page shows it next time
      const v = { path: r.path, url: await api.fileUrl(r.path), name: r.path.split(/[\\/]/).pop() };
      stat.innerHTML = '';
      stat.append('Saved ', el('a', { href: '#', onclick: (e) => { e.preventDefault(); newTab({ view: 'video', arg: { list: [v], i: 0 } }); } }, 'Watch'),
        ' · ', el('a', { href: '#', onclick: (e) => { e.preventDefault(); api.showInFolder(r.path); } }, 'Show in folder'));
    }
    setTimeout(() => { row.remove(); tidyDl(); }, 30000);
  });
}

function dlPanel() {
  let p = $('#dlPanel');
  if (!p) { p = el('div#dlPanel'); document.body.appendChild(p); }
  return p;
}
function tidyDl() { const p = $('#dlPanel'); if (p && !p.children.length) p.remove(); }

api.onYtdlProgress((id, p) => {
  const j = YTW.jobs.get(id);
  if (!j) return;
  j.bar.firstChild.style.width = Math.min(100, p.pct || 0) + '%';
  j.stat.textContent = p.step || (Math.round(p.pct || 0) + '%' + (p.size ? ' of ' + p.size : ''));
  dlUpdate(id, { state: 'running', pct: p.pct || 0, step: j.stat.textContent });
});

// ---------- Downloads page: everything downloaded, with progress (like Chrome's Downloads) ----------
function dlList() { if (!Array.isArray(L.prefs.downloads)) L.prefs.downloads = []; return L.prefs.downloads; }
function dlActive() { return dlList().filter((d) => d.state === 'running' || d.state === 'waiting').length; }
function dlRecord(d) {
  const list = dlList();
  list.unshift(Object.assign({ state: 'waiting', pct: 0, step: 'Starting…', time: Date.now() }, d));
  if (list.length > 200) list.length = 200;
  save(); dlBadge();
  return list[0];
}
let dlSaveAt = 0;
function dlUpdate(id, ch) {
  const d = dlList().find((x) => x.id === id);
  if (!d) return;
  Object.assign(d, ch);
  if (ch.state !== 'running' || Date.now() - dlSaveAt > 3000) { dlSaveAt = Date.now(); save(); }
  dlBadge();
}
function dlBadge() {
  const b = $('#dlBadge'); if (!b) return;
  const n = dlActive();
  b.style.display = n ? '' : 'none'; b.textContent = n;
}
// a download that was going when Echo closed (or the PC slept) can't carry on: say so, with "Try again"
function dlStartup() { let ch = false; for (const d of dlList()) if (d.state === 'running' || d.state === 'waiting') { d.state = 'failed'; d.error = 'Stopped before it finished (Echo was closed or the internet dropped)'; ch = true; } if (ch) save(); dlBadge(); }

function downloadsView() {
  main.appendChild(head('Downloads',
    el('button.btn.primary', { onclick: () => go('ytweb') }, '+ Download from YouTube'),
    el('button.btn', { onclick: () => { L.prefs.downloads = dlList().filter((d) => d.state === 'running' || d.state === 'waiting'); save(); refreshView(); } }, 'Clear finished')));
  const box = el('div.dllist');
  main.appendChild(box);
  const draw = () => {
    if (NAV.view !== 'downloads') { clearInterval(timer); return; }
    box.innerHTML = '';
    const list = dlList();
    if (!list.length) { box.appendChild(el('div.empty', 'Nothing downloaded yet. Videos and songs you download from YouTube show here, with their progress.')); return; }
    for (const d of list) {
      const running = d.state === 'running' || d.state === 'waiting';
      let line, cls = '';
      if (running) line = d.step || 'Starting…';
      else if (d.state === 'done') { line = '✓ Saved · ' + (d.path || ''); cls = '.ok'; }
      else { line = '✕ ' + (d.error || 'Failed'); cls = '.err'; }
      const acts = [];
      if (running) acts.push(el('button.btn.small', { onclick: () => { api.ytCancel(d.id); const j = YTW.jobs.get(d.id); if (j) j.row.remove(); tidyDl(); dlUpdate(d.id, { state: 'failed', error: 'Cancelled' }); draw(); } }, 'Cancel'));
      if (d.state === 'done' && d.path) {
        acts.push(el('button.btn.small', { onclick: async () => {
          if (d.audio) { const s = L.songs.find((x) => x.path === d.path); if (s) { playList([s], 0); return; } }
          const url = await api.fileUrl(d.path); newTab({ view: 'video', arg: { list: [{ path: d.path, url, name: d.title }], i: 0 } });
        } }, d.audio ? '▶ Play' : '▶ Watch'));
        acts.push(el('button.btn.small', { onclick: () => api.showInFolder(d.path) }, 'Show in folder'));
      }
      if (d.state === 'failed' && d.url) acts.push(el('button.btn.small.primary', { onclick: () => ytDownload(d.url, d.title) }, '↻ Try again'));
      if (!running) acts.push(el('button.btn.small', { title: 'Remove from this list (the file stays)', onclick: () => { L.prefs.downloads = dlList().filter((x) => x !== d); save(); draw(); } }, '✕'));
      box.appendChild(el('div.dlitem.glass' + cls,
        el('div.dlhead', el('div.dlname', (d.audio ? '🎵 ' : '🎬 ') + d.title), el('div.row', { style: { gap: '6px' } }, acts)),
        running ? el('div.bar', el('i', { style: { width: Math.min(100, d.pct || 0) + '%' } })) : null,
        el('div.dlstat', line + ' · ' + new Date(d.time).toLocaleString())));
    }
  };
  const timer = setInterval(draw, 700);
  draw();
}
