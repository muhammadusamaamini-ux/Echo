// Photos: your pictures by folder, a viewer (zoom, next/previous, slideshow), and the way into the
// photo editor (peditor.js) and the collage maker (collage.js).
'use strict';

let PICS = null; // what was found last time (scanned again with ↻ or when folders change)
const PSEL = { on: false, paths: new Set() }; // "Select" mode: tick photos for a collage or to delete

async function scanPhotos(force) {
  if (PICS && !force) return PICS;
  const sys = await api.info();
  const dirs = (L.photoDirs.length || L.prefs.photoDirsSet) ? L.photoDirs : [sys.pictures, sys.desktop, sys.downloads];
  PICS = dirs.length ? ((await api.scanImages(dirs)) || []) : [];
  return PICS;
}

/** Opens an item from a mixed list: videos in Echo's video player (← → seek, ↑ ↓ volume, hover preview), photos in the photo viewer. */
function openMedia(list, i) {
  const p = list[i];
  if (p.video) { const vids = list.filter((x) => x.video); go('video', { list: vids, i: vids.indexOf(p) }); return; }
  const pics = list.filter((x) => !x.video);
  go('photo', { list: pics, i: pics.indexOf(p) });
}

/** Photos and videos together (videos carry video: true), like a phone's gallery. */
async function scanMedia(force) {
  const [pics, vids] = await Promise.all([scanPhotos(force), scanVideos(force)]);
  const seen = new Set();
  const out = [];
  const hidden = new Set(L.prefs.hiddenAlbums || []); // albums removed from Echo (the files stay on the PC)
  for (const p of pics) if (!seen.has(p.path) && !hidden.has(p.folderPath)) { seen.add(p.path); out.push(p); }
  for (const v of vids) if (!seen.has(v.path) && !hidden.has(v.folderPath)) { seen.add(v.path); out.push(Object.assign(v, { video: true })); }
  return out;
}
const isCameraFolder = (fp) => /camera|dcim|screenshots|screen recordings/i.test(fp || '');

const PHOTO_SORTS = [['newest', 'Newest first'], ['oldest', 'Oldest first'], ['name', 'Name (A–Z)'], ['nameDesc', 'Name (Z–A)'],
  ['biggest', 'Size (largest first)'], ['smallest', 'Size (smallest first)']];
const PFOLDER_SORTS = [['name', 'Name (A–Z)'], ['nameDesc', 'Name (Z–A)'], ['most', 'Most photos first'], ['newest', 'Newest photos first'], ['biggest', 'Size (largest first)']];

function sortPhotos(list, mode) {
  const m = { newest: 'modified', oldest: 'modifiedOld' }[mode] || mode;
  return sortVideos(list, m); // same fields as videos: name, mtime, size
}

// small pictures load as they scroll into view
const photoObserver = new IntersectionObserver((entries) => {
  for (const en of entries) {
    if (!en.isIntersecting) continue;
    const img = en.target;
    photoObserver.unobserve(img);
    api.imageThumb(img._p.path, img._p.mtime).then((u) => { if (u) img.src = u; });
  }
}, { root: null, rootMargin: '600px' });
function thumbImg(p) {
  const img = el('img.pthumb', { alt: '', draggable: false });
  img._p = p;
  photoObserver.observe(img);
  return img;
}

function photosView(arg) {
  const folderPath = arg && arg.folder;
  if (folderPath) main.appendChild(el('div.crumbs', el('a', { onclick: () => go('photos') }, 'Albums')));
  const selBtn = folderPath ? el('button.btn' + (PSEL.on ? '.on' : ''), { onclick: () => { PSEL.on = !PSEL.on; PSEL.paths.clear(); refreshView(); } }, PSEL.on ? 'Done' : 'Select') : null;
  main.appendChild(head(folderPath ? folderPath.split(/[\\/]/).pop() : 'Albums',
    folderPath ? sortButton('p:' + folderPath, PHOTO_SORTS, 'newest') : sortButton('pfolders', PFOLDER_SORTS, 'name'),
    selBtn,
    folderPath ? null : el('button.btn', { onclick: addPhotoFolder }, '+ Photo folder'),
    folderPath ? null : el('button.btn', { title: 'Remove folders from Echo (your files stay on the PC)', onclick: manageAlbumFolders }, '− Remove folder'),
    el('button.btn', { title: 'Look for new photos and videos', onclick: () => { PICS = null; VIDS = null; refreshView(); } }, '↻'),
    folderPath ? null : el('button.btn', { title: 'Video folders, with filter and network streams', onclick: () => go('videos') }, 'Videos by folder'),
    el('button.btn', { onclick: openPhotoFiles }, 'Open photo'),
    el('button.btn', { onclick: () => go('peditor') }, '✏ Edit a photo'),
    el('button.btn.primary', { onclick: () => go('collage') }, '▦ Make a collage')));
  const box = el('div', el('div.empty', 'Looking for photos and videos…'));
  main.appendChild(box);
  scanMedia(false).then((pics) => {
    if (NAV.view !== 'photos') return;
    box.innerHTML = '';
    if (!folderPath) {
      const groups = new Map();
      for (const p of pics) { if (!groups.has(p.folderPath)) groups.set(p.folderPath, []); groups.get(p.folderPath).push(p); }
      const nv = pics.filter((p) => p.video).length;
      box.appendChild(el('div.sub', { style: { marginBottom: '14px' } }, `${plural(pics.length - nv, 'photo')} and ${plural(nv, 'video')} in ${plural(groups.size, 'album')} · photos from: `,
        ...((L.photoDirs.length || L.prefs.photoDirsSet) ? L.photoDirs.map((d, i) => el('span', i ? ', ' : '', el('a', { style: { color: 'var(--glow)', cursor: 'pointer' }, title: 'Right-click to stop looking here',
          oncontextmenu: (e) => menu(e, [['Stop looking in this folder', () => { L.photoDirs.splice(i, 1); save(); PICS = null; refreshView(); }]]) }, d)))
          : ['your Pictures, Desktop and Downloads folders'])));
      if (!pics.length) { box.appendChild(el('div.empty', 'No photos found. Use "+ Photo folder" to choose where your photos are.')); return; }
      const wrap = el('div.cards.photo');
      const sorted = sortVideoFolders([...groups.entries()], getSort('pfolders', 'name'));
      sorted.sort((a, b) => (isCameraFolder(b[0]) ? 1 : 0) - (isCameraFolder(a[0]) ? 1 : 0)); // camera folders first, like a gallery
      for (const [fp, ps] of sorted) {
        const newest = ps.filter((p) => !p.video).sort((a, b) => b.mtime - a.mtime)[0] || ps[0];
        const art = el('div.art', newest.video ? null : thumbImg(newest));
        if (newest.video) lazyThumb(art, newest, true);
        const nv2 = ps.filter((p) => p.video).length, np = ps.length - nv2;
        wrap.appendChild(el('div.card', { onclick: () => go('photos', { folder: fp }),
          oncontextmenu: (e) => menu(e, [['Open', () => go('photos', { folder: fp })], ['Show in folder', () => api.showInFolder(ps[0].path)], '-',
            ['Remove from Echo (files stay on your PC)', () => hideAlbum(fp)]]) },
          el('div.art-wrap', art), el('div.name', fp.split(/[\\/]/).pop()),
          el('div.meta', [np ? plural(np, 'photo') : '', nv2 ? plural(nv2, 'video') : ''].filter(Boolean).join(' · ') + ' · ' + fp)));
      }
      box.appendChild(wrap);
      return;
    }
    const ps = sortPhotos(pics.filter((p) => p.folderPath === folderPath), getSort('p:' + folderPath, 'newest'));
    if (!ps.length) { box.appendChild(el('div.empty', 'No photos here.')); return; }
    box.appendChild(photoGrid(ps));
    if (PSEL.on) box.appendChild(photoSelBar(ps));
  });
}

function photoGrid(ps) {
  const grid = el('div.pgrid');
  ps.forEach((p, i) => {
    const tick = el('div.ptick', '✓');
    let pic;
    if (p.video) { // a video: its picture and length
      pic = el('div.pthumb.vthumb', { style: { background: grad(p.name) } });
      const badge = el('div.pdur', '▶');
      lazyThumb(pic, p, false, badge);
      pic.appendChild(badge);
    } else pic = thumbImg(p);
    const cell = el('div.card.pcell' + (PSEL.paths.has(p.path) ? '.sel' : ''), {
      title: p.name,
      onclick: () => {
        if (PSEL.on) { if (PSEL.paths.has(p.path)) PSEL.paths.delete(p.path); else PSEL.paths.add(p.path); cell.classList.toggle('sel'); updateSelBar(); return; }
        openMedia(ps, i);
      },
      oncontextmenu: (e) => photoMenu(e, ps, i),
    }, pic, PSEL.on ? tick : null, el('div.name', p.name));
    grid.appendChild(cell);
  });
  return grid;
}

function photoSelBar(ps) {
  const n = el('b', '0');
  const bar = el('div.pselbar', n, el('span', ' selected'),
    el('button.btn', { onclick: () => { ps.forEach((p) => PSEL.paths.add(p.path)); refreshView(); } }, 'Select all'),
    el('button.btn', { onclick: () => deletePhotos(ps.filter((p) => PSEL.paths.has(p.path))) }, 'Delete'),
    el('button.btn.primary', { onclick: () => {
      const chosen = ps.filter((p) => PSEL.paths.has(p.path) && !p.video); // collages are made from photos
      if (chosen.length < 2 || chosen.length > 9) { toast('Choose 2 to 9 photos for a collage (videos can\'t go in one)'); return; }
      PSEL.on = false; PSEL.paths.clear();
      go('collage', { photos: chosen.map((p) => p.path) });
    } }, '▦ Make a collage'));
  bar._n = n;
  setTimeout(updateSelBar, 0);
  return bar;
}
function updateSelBar() { const b = $('.pselbar'); if (b) b._n.textContent = String(PSEL.paths.size); }

function photoMenu(e, ps, i) {
  const p = ps[i];
  menu(e, [
    [p.video ? 'Play' : 'Open', () => openMedia(ps, i)],
    ...(p.video ? [['Edit video', () => go('veditor', { files: [p.path] })]]
      : [['Edit', () => go('peditor', { path: p.path })], ['Make a collage with it…', () => go('collage', { photos: [p.path] })]]),
    ['Show in folder', () => api.showInFolder(p.path)],
    '-',
    ['Delete…', () => deletePhotos([p])],
  ]);
}

async function deletePhotos(list) {
  if (!list.length) return;
  if (!await confirmBox(list.length === 1 ? 'Delete this photo?' : `Delete ${list.length} photos?`,
    'They go to the Recycle Bin, so you can get them back from there.', 'Delete')) return;
  let n = 0;
  for (const p of list) { if (await api.trashFile(p.path)) n++; }
  const gone = new Set(list.map((x) => x.path));
  PICS = PICS ? PICS.filter((x) => !gone.has(x.path)) : null;
  if (typeof VIDS !== 'undefined' && VIDS) VIDS = VIDS.filter((x) => !gone.has(x.path));
  PSEL.paths.clear();
  toast(plural(n, 'photo') + ' moved to the Recycle Bin');
  refreshView();
}

async function addPhotoFolder() {
  const r = await api.open({ title: 'Choose a folder with photos', properties: ['openDirectory', 'multiSelections'] });
  if (!r || !r.length) return;
  if (!L.photoDirs.length && !L.prefs.photoDirsSet) { const sys = await api.info(); L.photoDirs.push(...[sys.pictures, sys.desktop, sys.downloads].filter(Boolean)); } // keep the usual folders too
  const paths = r.map((d) => (typeof d === 'string' ? d : d.path));
  for (const d of paths) if (!L.photoDirs.includes(d)) L.photoDirs.push(d);
  // a folder you add again comes back even if you'd removed it before
  L.prefs.hiddenAlbums = (L.prefs.hiddenAlbums || []).filter((h) => !paths.some((d) => h === d || h.startsWith(d + '\\') || h.startsWith(d + '/')));
  save();
  toast(paths.length === 1 ? 'Added ' + paths[0].split(/[\\/]/).pop() : 'Added ' + paths.length + ' folders');
  PICS = null;
  refreshView();
}

async function openPhotoFiles() {
  const r = await api.openDialog({ title: 'Open photos', properties: ['openFile', 'multiSelections'],
    filters: [{ name: 'Photos', extensions: ['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'avif', 'jfif'] }] });
  if (!r || !r.length) return;
  const list = await Promise.all(r.map(async (p) => ({ path: p, name: p.split(/[\\/]/).pop().replace(/\.[^.]+$/, ''), url: await api.fileUrl(p), folderPath: p.replace(/[\\/][^\\/]*$/, ''), size: 0, mtime: 0 })));
  go('photo', { list, i: 0 });
}

// ---------- the viewer ----------
const PV = { zoom: 1, x: 0, y: 0, rot: 0, show: null };

function photoView(arg) {
  const { list } = arg;
  let i = Math.max(0, Math.min(arg.i, list.length - 1));
  PV.zoom = 1; PV.x = 0; PV.y = 0; PV.rot = 0;
  const img = el('img.pvimg', { draggable: false, alt: '' });
  const vid = el('video.pvimg', { controls: true, autoplay: true });
  const stage = el('div.pvstage', img, vid);
  const title = el('div.pvtitle');
  const counter = el('div.dim');
  const info = el('div.dim.pvinfo');
  const apply = () => { img.style.transform = `translate(${PV.x}px, ${PV.y}px) scale(${PV.zoom}) rotate(${PV.rot}deg)`; };
  const load = () => {
    const p = list[i];
    arg.i = i;
    PV.zoom = 1; PV.x = 0; PV.y = 0; PV.rot = 0; apply();
    title.textContent = p.name;
    counter.textContent = `${i + 1} of ${list.length}`;
    vid.pause();
    img.style.display = p.video ? 'none' : '';
    vid.style.display = p.video ? '' : 'none';
    playerBtn.style.display = p.video ? '' : 'none';
    if (p.video) { // videos play right here; "Video player" opens the full player
      if (!audio.paused) audio.pause();
      vid.src = p.url;
      vid.onloadedmetadata = () => { info.textContent = `Video · ${fmtTime(vid.duration * 1000)} · ${vid.videoWidth} × ${vid.videoHeight}` + (p.size ? ' · ' + fmtSize(p.size) : '') + (p.mtime ? ' · ' + new Date(p.mtime).toLocaleString() : ''); };
      vid.onerror = () => { info.textContent = 'This video plays in the video player (press "Video player").'; };
      img.removeAttribute('src');
    } else {
      vid.removeAttribute('src'); vid.load();
      const want = p;
      if (/\.hei[cf]$/i.test(p.path || '')) { // iPhone photo: shown from a JPG copy Echo makes
        info.textContent = 'Opening iPhone photo…';
        api.fileUrl(p.path).then((u) => { if (list[i] !== want) return; if (u) img.src = u; else info.textContent = 'Couldn\'t open this iPhone photo (is it downloaded from OneDrive?).'; });
      }
      img.onload = () => { info.textContent = `${img.naturalWidth} × ${img.naturalHeight}` + (p.size ? ' · ' + fmtSize(p.size) : '') + (p.mtime ? ' · ' + new Date(p.mtime).toLocaleString() : ''); };
      if (!/\.hei[cf]$/i.test(p.path || '')) img.src = p.url;
    }
    renderTabBar();
  };
  const step = (d) => { if (list.length > 1) { i = (i + d + list.length) % list.length; load(); } };
  const zoomBy = (k, cx, cy) => {
    const r = stage.getBoundingClientRect();
    const ox = (cx ?? r.left + r.width / 2) - (r.left + r.width / 2), oy = (cy ?? r.top + r.height / 2) - (r.top + r.height / 2);
    const z = Math.max(1, Math.min(12, PV.zoom * k));
    PV.x = ox - (ox - PV.x) * (z / PV.zoom); PV.y = oy - (oy - PV.y) * (z / PV.zoom);
    PV.zoom = z;
    if (z === 1) { PV.x = 0; PV.y = 0; }
    apply();
  };
  stage.addEventListener('wheel', (e) => { if (list[i].video) return; e.preventDefault(); zoomBy(e.deltaY < 0 ? 1.15 : 1 / 1.15, e.clientX, e.clientY); }, { passive: false });
  stage.addEventListener('dblclick', (e) => { if (PV.zoom > 1) { PV.zoom = 1; PV.x = 0; PV.y = 0; apply(); } else zoomBy(2.5, e.clientX, e.clientY); });
  let drag = null;
  stage.addEventListener('pointerdown', (e) => { if (PV.zoom > 1) { drag = { x: e.clientX - PV.x, y: e.clientY - PV.y }; stage.setPointerCapture(e.pointerId); } });
  stage.addEventListener('pointermove', (e) => { if (drag) { PV.x = e.clientX - drag.x; PV.y = e.clientY - drag.y; apply(); } });
  stage.addEventListener('pointerup', () => { drag = null; });
  const slideBtn = el('button.btn', { onclick: () => toggleShow() }, '▶ Slideshow');
  const playerBtn = el('button.btn', { onclick: () => { const vids = list.filter((x) => x.video); vid.pause(); go('video', { list: vids, i: vids.indexOf(list[i]) }); } }, '▶ Video player');
  const toggleShow = () => {
    if (PV.show) { clearInterval(PV.show); PV.show = null; slideBtn.textContent = '▶ Slideshow'; return; }
    PV.show = setInterval(() => { if (NAV.view !== 'photo') { clearInterval(PV.show); PV.show = null; return; } step(1); }, 3500);
    slideBtn.textContent = '⏸ Stop slideshow';
  };
  const bar = el('div.pvbar',
    iconBtn('back', 'Back (Esc)', () => goBack()), el('div.pvtt', title, counter),
    el('button.btn', { title: 'Previous (←)', onclick: () => step(-1) }, '‹'), el('button.btn', { title: 'Next (→)', onclick: () => step(1) }, '›'),
    el('button.btn', { title: 'Zoom out (−)', onclick: () => zoomBy(1 / 1.25) }, '−'), el('button.btn', { title: 'Zoom in (+)', onclick: () => zoomBy(1.25) }, '+'),
    el('button.btn', { title: 'Turn (R) — only while viewing; use Edit to save it turned', onclick: () => { PV.rot = (PV.rot + 90) % 360; apply(); } }, '⟳'),
    slideBtn, playerBtn,
    el('button.btn', { onclick: () => go(list[i].video ? 'veditor' : 'peditor', list[i].video ? { files: [list[i].path] } : { path: list[i].path }) }, '✏ Edit'),
    iconBtn('more', 'More', (e) => menu(e, [
      ['Make a collage with it…', () => go('collage', { photos: [list[i].path] })],
      ['Show in folder', () => api.showInFolder(list[i].path)],
      '-',
      ['Delete…', () => delCurrent()],
    ])));
  const delCurrent = async () => {
    const p = list[i];
    if (!await confirmBox('Delete this photo?', 'It goes to the Recycle Bin, so you can get it back from there.', 'Delete')) return;
    if (!await api.trashFile(p.path)) { toast('Couldn\'t delete it'); return; }
    if (PICS) PICS = PICS.filter((x) => x.path !== p.path);
    list.splice(i, 1);
    if (!list.length) goBack(); else { i = Math.min(i, list.length - 1); load(); }
  };
  main.appendChild(el('div.pview', bar, stage, info));
  PV.keys = (e) => {
    const k = e.key;
    if (k === 'ArrowRight' || k === 'PageDown') step(1);
    else if (k === 'ArrowLeft' || k === 'PageUp') step(-1);
    else if (k === 'Home') { i = 0; load(); }
    else if (k === 'End') { i = list.length - 1; load(); }
    else if (k === '+' || k === '=') zoomBy(1.25);
    else if (k === '-') zoomBy(1 / 1.25);
    else if (k === '0') { PV.zoom = 1; PV.x = 0; PV.y = 0; apply(); }
    else if (k === 'r' || k === 'R') { PV.rot = (PV.rot + 90) % 360; apply(); }
    else if (k === 'e' || k === 'E') go(list[i].video ? 'veditor' : 'peditor', list[i].video ? { files: [list[i].path] } : { path: list[i].path });
    else if (k === ' ') { if (list[i].video) { if (vid.paused) vid.play(); else vid.pause(); } else toggleShow(); }
    else if (k === 'Delete') delCurrent();
    else if (k === 'Escape') goBack();
    else return false;
    e.preventDefault();
    return true;
  };
  load();
}


// ---------- Photos: everything by day, like a phone's gallery ----------
function galleryView() {
  const camera = !!L.prefs.galleryCamera;
  const chip = (on, label, val) => el('div.chip' + (on ? '.on' : ''), { onclick: () => { L.prefs.galleryCamera = val; save(); refreshView(); } }, label);
  main.appendChild(head('Photos',
    el('button.btn', { title: 'Look for new photos and videos', onclick: () => { PICS = null; VIDS = null; refreshView(); } }, '↻'),
    el('button.btn', { onclick: () => go('photos') }, 'Albums'),
    el('button.btn.primary', { onclick: () => go('collage') }, '▦ Make a collage')));
  main.appendChild(el('div.row', { style: { gap: '8px', marginBottom: '10px' } }, chip(!camera, 'All photos & videos', false), chip(camera, 'Camera & screenshots', true)));
  const box = el('div', el('div.empty', 'Looking for photos and videos…'));
  main.appendChild(box);
  scanMedia(false).then((items) => {
    if (NAV.view !== 'gallery') return;
    let list = camera ? items.filter((p) => isCameraFolder(p.folderPath)) : items.slice();
    list.sort((a, b) => b.mtime - a.mtime);
    box.innerHTML = '';
    const nv = list.filter((p) => p.video).length;
    box.appendChild(el('div.sub', { style: { marginBottom: '6px' } }, list.length ? `${plural(list.length - nv, 'photo')} · ${plural(nv, 'video')}` : (camera ? 'No camera photos or videos found. Try "All photos & videos".' : 'No photos or videos found. Add folders in Albums.')));
    // days, shown a few hundred at a time as you scroll
    const dayOf = (t) => { const d = new Date(t); const today = new Date(); const y = new Date(); y.setDate(today.getDate() - 1);
      if (d.toDateString() === today.toDateString()) return 'Today'; if (d.toDateString() === y.toDateString()) return 'Yesterday';
      return d.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }); };
    let at = 0, curDay = null, grid = null;
    const more = () => {
      const end = Math.min(list.length, at + 300);
      for (; at < end; at++) {
        const p = list[at];
        const d = dayOf(p.mtime);
        if (d !== curDay) { curDay = d; box.insertBefore(el('div.gday', d), sentinel); grid = el('div.pgrid.gal'); box.insertBefore(grid, sentinel); }
        const idx = at;
        let pic;
        if (p.video) { pic = el('div.pthumb.vthumb', { style: { background: grad(p.name) } }); const badge = el('div.pdur', '▶'); lazyThumb(pic, p, false, badge); pic.appendChild(badge); }
        else pic = thumbImg(p);
        grid.appendChild(el('div.card.pcell', { title: p.name, onclick: () => openMedia(list, idx), oncontextmenu: (e) => photoMenu(e, list, idx) }, pic, el('div.name', p.name)));
      }
      if (at >= list.length) sentinel.remove();
    };
    const sentinel = el('div', { style: { height: '1px' } });
    box.appendChild(sentinel);
    new IntersectionObserver((en, obs) => { if (en[0].isIntersecting) { more(); if (at >= list.length) obs.disconnect(); } }, { rootMargin: '800px' }).observe(sentinel);
    more();
  });
}


/** Takes an album out of Echo only: nothing on the PC is moved or deleted. */
function hideAlbum(fp) {
  L.prefs.hiddenAlbums = [...new Set([...(L.prefs.hiddenAlbums || []), fp])];
  save();
  toast('Removed ' + fp.split(/[\\/]/).pop() + ' from Echo · your files are untouched');
  refreshView();
}

/** The folders Echo looks in, and albums you removed: remove or bring back (only inside Echo). */
async function manageAlbumFolders() {
  const sys = await api.info();
  const body = el('div');
  const draw = () => {
    body.innerHTML = '';
    body.appendChild(el('p.dim', 'Removing only takes it out of Echo. Nothing is deleted or moved on your PC, and you can bring it back here any time.'));
    body.appendChild(el('h4', 'Folders Echo looks in for photos'));
    const dirs = (L.photoDirs.length || L.prefs.photoDirsSet) ? L.photoDirs : [sys.pictures, sys.desktop, sys.downloads].filter(Boolean);
    for (const d of dirs) body.appendChild(el('div.row', { style: { gap: '10px', alignItems: 'center', margin: '6px 0' } },
      el('div.grow', d), el('button.btn.small', { onclick: () => {
        if (!L.photoDirs.length) L.photoDirs = dirs.slice();
        L.photoDirs = L.photoDirs.filter((x) => x !== d);
        L.prefs.photoDirsSet = true; // even if none are left, don't fall back to the usual folders
        save(); PICS = null; draw();
      } }, 'Remove')));
    const vdirs = (L.videoDirs.length || L.prefs.videoDirsSet) ? L.videoDirs : [sys.videos, sys.downloads].filter(Boolean);
    body.appendChild(el('h4', 'Folders Echo looks in for videos'));
    for (const d of vdirs) body.appendChild(el('div.row', { style: { gap: '10px', alignItems: 'center', margin: '6px 0' } },
      el('div.grow', d), el('button.btn.small', { onclick: () => {
        if (!L.videoDirs.length) L.videoDirs = vdirs.slice();
        L.videoDirs = L.videoDirs.filter((x) => x !== d);
        L.prefs.videoDirsSet = true;
        save(); VIDS = null; draw();
      } }, 'Remove')));
    const hid = L.prefs.hiddenAlbums || [];
    if (hid.length) {
      body.appendChild(el('h4', 'Albums you removed'));
      for (const h of hid) body.appendChild(el('div.row', { style: { gap: '10px', alignItems: 'center', margin: '6px 0' } },
        el('div.grow', h), el('button.btn.small', { onclick: () => { L.prefs.hiddenAlbums = hid.filter((x) => x !== h); save(); draw(); } }, 'Bring back')));
    }
    body.appendChild(el('p.dim', { style: { marginTop: '12px' } }, 'To remove one album, you can also right-click it in Albums.'));
  };
  draw();
  await dialog({ title: 'Remove folders from Echo', body, wide: true, buttons: [{ text: 'Done', primary: true, value: true }] });
  refreshView();
}
