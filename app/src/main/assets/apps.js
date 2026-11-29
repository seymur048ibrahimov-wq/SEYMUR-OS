'use strict';
/*
 * S Phone-un öz tətbiqləri. Hər tətbiqin içi ayrıca qurulub: öz rəngi, öz forması, öz düymələri.
 * Telefonun məlumatları window.Own körpüsündən gəlir (OwnBridge.kt).
 */
const Own = window.Own;
const OWN_APPS = {
  phone: 'Telefon', contacts: 'Kontaktlar', camera: 'Kamera', gallery: 'Qalereya', music: 'Musiqi', clock: 'Saat',
  calendar: 'Təqvim', calculator: 'Kalkulyator', notes: 'Qeydlər', files: 'Fayllar', recorder: 'Səsyazma', compass: 'Kompas'
};
const UI = {};
let cur = null, ownTimers = [], ownCleanups = [];

const parse = (text, fallback) => { try { return JSON.parse(text); } catch (e) { return fallback; } };
const two = (n) => String(n).padStart(2, '0');
const span = (ms) => { const s = Math.max(0, Math.floor(ms / 1000)), h = Math.floor(s / 3600); return (h ? h + ':' + two(Math.floor(s / 60) % 60) : Math.floor(s / 60)) + ':' + two(s % 60); };
const bytes = (b) => b >= 1e9 ? (b / 1e9).toFixed(1) + ' GB' : b >= 1e6 ? (b / 1e6).toFixed(1) + ' MB' : Math.max(1, Math.round(b / 1000)) + ' KB';
const dayLabel = (ms) => {
  const d = new Date(ms), today = new Date(); today.setHours(0, 0, 0, 0);
  const diff = Math.round((today - new Date(d.getFullYear(), d.getMonth(), d.getDate())) / 86400000);
  return diff === 0 ? 'Bu gün' : diff === 1 ? 'Dünən' : `${d.getDate()} ${MONTHS[d.getMonth()]}${d.getFullYear() !== today.getFullYear() ? ' ' + d.getFullYear() : ''}`;
};

/* ---------- Ümumi qabıq ---------- */
function h(tag, cls, ...children) {
  const n = document.createElement(tag); if (cls) n.className = cls;
  children.flat().forEach((c) => { if (c !== null && c !== undefined && c !== false) n.append(c.nodeType ? c : String(c)); });
  return n;
}
function btn(cls, label, run, ...children) {
  const b = h('button', cls, ...children); if (label) b.setAttribute('aria-label', label);
  b.onclick = () => { if (swiped) return; run(b); };
  return b;
}
const html = (tag, cls, markup) => { const n = h(tag, cls); n.innerHTML = markup; return n; };
const glyph = (name, cls = '') => html('span', 'gy ' + cls, svg(name));
const every = (ms, run) => { ownTimers.push(setInterval(run, ms)); };
function ownLeave() {
  ownTimers.forEach(clearInterval); ownTimers = [];
  ownCleanups.splice(0).forEach((f) => f());
}
function openOwn(key, tab) {
  if (key === 'camera') { closeAll(); Own.camera(); return; }
  closeAll();
  const app = UI[key];
  cur = { key, tab: tab || (app.tabs ? app.tabs[app.start || 0][0] : ''), stack: [] };
  $('own').dataset.app = key;
  $('own').classList.add('open');
  $('status').classList.toggle('light', !!app.dark);
  ownRender();
}
function ownRender(keep) {
  const box = $('own'), app = UI[cur.key], page = cur.stack[cur.stack.length - 1];
  const old = box.querySelector('.ab'), top = old ? old.scrollTop : 0;
  ownLeave(); box.textContent = '';
  const head = h('header', 'ah');
  if (page) head.append(btn('aback', 'Geri', ownPop, '‹ Geri'));
  const title = h('h1', '', page ? page.title : app.title ? app.title(cur) : OWN_APPS[cur.key]);
  head.append(title);
  const body = h('div', 'ab' + (page && page.cls ? ' ' + page.cls : ''));
  box.append(head, body);
  box.dataset.page = page ? page.cls || 'sub' : cur.tab;
  (page ? page.draw : app.draw)(body, head);
  if (!page && app.tabs) {
    box.append(h('nav', 'at', app.tabs.map(([k, name, icon]) => {
      const b = btn(k === cur.tab ? 'sel' : '', name, () => { A.haptic(); cur.tab = k; ownRender(); }, glyph(icon), h('span', '', name));
      b.dataset.tab = k; return b;
    })));
  }
  if (keep) body.scrollTop = top;
}
function ownPush(title, draw, cls = '') { cur.stack.push({ title, draw, cls }); ownRender(); }
function ownPop() { cur.stack.pop(); ownRender(); }
function ownBack() {
  const sheet = $('own').querySelector('.asheet');
  if (sheet) { sheet.remove(); return true; }
  if (cur && cur.stack.length) { ownPop(); return true; }
  return false;
}
// Telefondan qayıdanda siyahılar təzələnir; yazı yazılarkən toxunulmur
function ownRefresh() {
  if (!cur || !isOpen('own')) return;
  if ($('own').querySelector('input:focus,textarea:focus,.asheet,.form')) return;
  // Yenidən çəkmək gedən səs yazısını dayandırardı
  if (cur.key === 'recorder' && parse(Own.recordState(), {}).recording) return;
  ownRender(true);
}
window.onPerms = () => ownRefresh();
function gate(body, group, title, text) {
  if (Own.has(group)) return true;
  body.append(h('div', 'agate', html('div', 'agi', ART[cur.key]()), h('strong', '', title), h('p', '', text),
    btn('abig', 'İcazə ver', () => Own.ask(group), 'İcazə ver'), btn('alink', 'Tətbiq məlumatı', () => A.open('appinfo'), 'Pəncərə açılmırsa: tətbiq məlumatı → İcazələr')));
  return false;
}
function confirmSheet(text, yes, run) {
  const sheet = h('div', 'asheet', h('div', 'abox', h('p', '', text),
    btn('abig danger', yes, () => { sheet.remove(); run(); }, yes), btn('alink', 'Ləğv et', () => sheet.remove(), 'Ləğv et')));
  $('own').append(sheet);
}
const empty = (text) => h('div', 'anone', text);

/* ---------- Kontakt köməkçiləri ---------- */
let people = [];
const loadPeople = () => { people = Own.has('contacts') ? parse(Own.contacts(), []) : []; return people; };
const HUES = [262, 212, 168, 28, 338, 190, 96, 12];
const hueOf = (name) => HUES[[...name].reduce((s, c) => s + c.charCodeAt(0), 0) % HUES.length];
const avatar = (name, cls = '') => {
  const a = h('span', 'av ' + cls, (name.trim()[0] || '#').toLocaleUpperCase('az'));
  const hue = hueOf(name); a.style.background = `linear-gradient(155deg,hsl(${hue} 85% 72%),hsl(${hue} 60% 44%))`;
  return a;
};
const digits = (n) => n.replace(/[^\d]/g, '');
const personFor = (number) => {
  const tail = digits(number).slice(-9);
  return tail.length < 5 ? null : people.find((p) => p.numbers.some((n) => digits(n).slice(-tail.length) === tail));
};
function dial(number) {
  if (!number) return;
  if (!Own.has('phone')) { Own.ask('phone'); return; }
  Own.call(number);
}
function contactPage(person) {
  ownPush('Kontakt', (body) => {
    const p = people.find((x) => x.id === person.id) || person;
    const action = (icon, name, run) => btn('cact', name, run, html('i', '', chip3d(icon, '', icon, true)), h('span', '', name));
    body.append(
      h('div', 'cface', avatar(p.name, 'xl'), h('strong', '', p.name)),
      h('div', 'cacts',
        action('phone', 'Zəng', () => dial(p.numbers[0])),
        action('messages', 'Mesaj', () => p.numbers[0] ? Own.sms(p.numbers[0]) : toast('Nömrə yoxdur')),
        action('star', p.starred ? 'Favoritdən çıxar' : 'Favorit', () => { if (Own.star(p.id, !p.starred)) { p.starred = !p.starred; ownRender(true); } else toast('Dəyişmək alınmadı'); }),
        action('settings', 'Redaktə', () => Own.editContact(p.id))),
      h('div', 'acard', p.numbers.length ? p.numbers.map((n) => btn('aline', n + ' nömrəsinə zəng', () => dial(n), h('small', '', 'mobil'), h('b', '', n))) : h('div', 'aline', 'Nömrə yoxdur')));
  }, 'contact');
}
function newContactPage(number = '') {
  ownPush('Yeni kontakt', (body) => {
    const name = h('input', 'afield'), phone = h('input', 'afield');
    name.placeholder = 'Ad və soyad'; phone.placeholder = 'Telefon nömrəsi'; phone.type = 'tel'; phone.value = number;
    body.append(h('div', 'form', name, phone, btn('abig', 'Yadda saxla', () => {
      if (!name.value.trim() || !digits(phone.value)) { toast('Ad və nömrə yazın'); return; }
      if (!Own.has('contacts')) { Own.ask('contacts'); return; }
      if (Own.saveContact(name.value.trim(), phone.value.trim())) { toast('Kontakt saxlanıldı'); loadPeople(); document.activeElement.blur(); ownPop(); }
      else toast('Saxlamaq alınmadı');
    }, 'Yadda saxla')));
  });
}

/* ================= Telefon ================= */
let typed = '';
const KEYS = [['1', ''], ['2', 'ABC'], ['3', 'DEF'], ['4', 'GHI'], ['5', 'JKL'], ['6', 'MNO'], ['7', 'PQRS'], ['8', 'TUV'], ['9', 'WXYZ'], ['*', ''], ['0', '+'], ['#', '']];
UI.phone = {
  start: 2,
  tabs: [['recent', 'Son zənglər', 'alarm'], ['fav', 'Favoritlər', 'star'], ['pad', 'Klaviatura', 'grid']],
  title: (c) => ({ recent: 'Son zənglər', fav: 'Favoritlər', pad: 'Telefon' }[c.tab]),
  draw(body) {
    loadPeople();
    if (cur.tab === 'recent') {
      if (!gate(body, 'calllog', 'Son zənglər', 'Zəng tarixçəsini göstərmək üçün icazə lazımdır.')) return;
      const log = parse(Own.callLog(), []);
      if (!log.length) { body.append(empty('Hələ zəng yoxdur')); return; }
      const kinds = { 1: ['in', '↙ Gələn'], 2: ['out', '↗ Gedən'], 3: ['miss', '↙ Cavabsız'], 5: ['miss', '✕ Rədd edilib'] };
      body.append(h('div', 'acard', log.map((c) => {
        const who = c.name || (personFor(c.number) || {}).name || c.number || 'Gizli nömrə', [kind, label] = kinds[c.type] || ['in', 'Zəng'];
        const time = new Date(c.date);
        return btn('aline call ' + kind, who + ' zəng et', () => dial(c.number), avatar(who), h('span', 'at2', h('b', '', who), h('small', '', label + (c.duration ? ' · ' + span(c.duration * 1000) : ''))),
          h('small', 'when', dayLabel(c.date), h('br'), two(time.getHours()) + ':' + two(time.getMinutes())));
      })));
    } else if (cur.tab === 'fav') {
      if (!gate(body, 'contacts', 'Favoritlər', 'Favorit kontaktları göstərmək üçün icazə lazımdır.')) return;
      const fav = people.filter((p) => p.starred);
      if (!fav.length) { body.append(empty('Favorit yoxdur. Kontaktlar tətbiqində kontaktı açıb “Favorit” basın.')); return; }
      body.append(h('div', 'favs', fav.map((p) => btn('fav', p.name + ' zəng et', () => dial(p.numbers[0]), avatar(p.name, 'lg'), h('span', '', p.name)))));
    } else {
      const number = h('output', 'dnum'), who = h('div', 'dwho');
      const erase = btn('derase', 'Sil', () => { typed = typed.slice(0, -1); show(); }, '⌫');
      const show = () => {
        number.textContent = typed; number.classList.toggle('long', typed.length > 13);
        const p = personFor(typed);
        who.textContent = ''; erase.style.visibility = typed ? 'visible' : 'hidden';
        if (p) who.append(p.name); else if (digits(typed).length >= 3) who.append(btn('alink', 'Kontakta əlavə et', () => newContactPage(typed), 'Kontakta əlavə et'));
      };
      const pad = h('div', 'dpad', KEYS.map(([k, letters]) => {
        let held = false, timer = 0;
        const key = btn('dkey', k, () => { if (held) { held = false; return; } A.haptic(); if (typed.length < 24) typed += k; show(); }, h('b', '', k), h('small', '', letters));
        if (k === '0') {
          key.addEventListener('pointerdown', () => { held = false; timer = setTimeout(() => { held = true; A.haptic(); typed += '+'; show(); }, 500); });
          ['pointerup', 'pointerleave', 'pointercancel'].forEach((e) => key.addEventListener(e, () => clearTimeout(timer)));
        }
        return key;
      }));
      body.append(h('div', 'dtop', number, who), pad, h('div', 'dfoot', h('span'), btn('dcall', 'Zəng et', () => { A.haptic(); if (typed) dial(typed); else toast('Nömrə yığın'); }, glyph('phone')), erase));
      show();
    }
  }
};

/* ================= Kontaktlar ================= */
let contactQuery = '';
UI.contacts = {
  draw(body, head) {
    if (!gate(body, 'contacts', 'Kontaktlar', 'Kontaktlarınızı göstərmək üçün icazə lazımdır. Məlumat telefondan kənara çıxmır.')) return;
    loadPeople();
    head.append(btn('around', 'Yeni kontakt', () => newContactPage(), '+'));
    const search = h('input', 'afield search'); search.type = 'search'; search.placeholder = 'Axtar'; search.value = contactQuery;
    const list = h('div', 'clist');
    const draw = () => {
      list.textContent = '';
      const q = fold(contactQuery.trim()), found = people.filter((p) => !q || fold(p.name).includes(q) || p.numbers.some((n) => digits(q) && digits(n).includes(digits(q))));
      const fav = found.filter((p) => p.starred);
      if (fav.length && !q) list.append(h('div', 'cfav', fav.map((p) => btn('fav', p.name, () => contactPage(p), avatar(p.name, 'lg'), h('span', '', p.name.split(' ')[0])))));
      let letter = '', card = null;
      found.forEach((p) => {
        const letterOf = (p.name.trim()[0] || '#').toLocaleUpperCase('az'), first = /\p{L}/u.test(letterOf) ? letterOf : '#';
        if (first !== letter) { letter = first; card = h('div', 'acard'); list.append(h('div', 'cletter', letter), card); }
        card.append(btn('aline', p.name, () => contactPage(p), avatar(p.name), h('b', '', p.name)));
      });
      if (!found.length) list.append(empty(q ? 'Tapılmadı' : 'Kontakt yoxdur'));
    };
    search.oninput = () => { contactQuery = search.value; draw(); };
    body.append(search, list); draw();
  }
};

/* ================= Qalereya ================= */
const thumbs = new Map();
let shots = [], album = null, wanted = new Set(), thumbTimer = 0, viewing = 0;
window.onThumb = (key, data) => {
  thumbs.set(key, data);
  if (thumbs.size > 500) thumbs.delete(thumbs.keys().next().value);
  document.querySelectorAll(`[data-thumb="${key}"]`).forEach((n) => { n.style.backgroundImage = data ? `url(${data})` : ''; n.classList.add('ready'); });
};
const keyOf = (m) => (m.video ? 'v' : 'i') + m.id;
function wantThumb(key) {
  wanted.add(key);
  if (!thumbTimer) thumbTimer = setTimeout(() => { thumbTimer = 0; const list = [...wanted]; wanted.clear(); if (list.length) Own.thumbs(list.join(',')); }, 40);
}
function tileFor(m, run, watcher) {
  const key = keyOf(m), t = btn('shot', m.name, run);
  t.dataset.thumb = key;
  if (thumbs.get(key)) { t.style.backgroundImage = `url(${thumbs.get(key)})`; t.classList.add('ready'); } else watcher.observe(t);
  if (m.video) t.append(h('span', 'dur', '▶ ' + span(m.duration)));
  return t;
}
function lazy(root) {
  const watcher = new IntersectionObserver((entries) => entries.forEach((e) => { if (e.isIntersecting) { watcher.unobserve(e.target); wantThumb(e.target.dataset.thumb); } }), { root, rootMargin: '300px' });
  ownCleanups.push(() => watcher.disconnect());
  return watcher;
}
let shown = 90;
function shotGrid(body, list, grouped) {
  const watcher = lazy(body);
  let month = '', grid = null;
  list.slice(0, shown).forEach((m, i) => {
    const d = new Date(m.date), label = grouped ? `${MONTHS[d.getMonth()]} ${d.getFullYear()}` : '';
    if (!grid || label !== month) { month = label; if (label) body.append(h('div', 'month', label)); grid = h('div', 'shots'); body.append(grid); }
    grid.append(tileFor(m, () => viewerPage(list, i), watcher));
  });
  if (list.length > shown) body.append(btn('abig soft', 'Daha çox göstər', () => { shown += 120; ownRender(true); }, `Daha çox göstər (${list.length - shown})`));
}
function viewerPage(list, index) {
  viewing = index;
  ownPush('', (body) => {
    const m = list[viewing];
    if (!m) { setTimeout(ownPop); return; }
    const d = new Date(m.date);
    $('own').querySelector('.ah h1').textContent = `${d.getDate()} ${MONTHS[d.getMonth()]}, ${two(d.getHours())}:${two(d.getMinutes())}`;
    const img = h('img', 'view'); img.alt = m.name; img.dataset.photo = m.id;
    if (thumbs.get(keyOf(m))) img.src = thumbs.get(keyOf(m));
    const stage = h('div', 'stage', img);
    if (m.video) { stage.append(btn('bigplay', 'Videonu oxut', () => Own.playVideo(String(m.id)), glyph('play'))); if (!img.src) wantThumb(keyOf(m)); }
    else Own.photo(String(m.id));
    const step = (by) => { const next = viewing + by; if (next >= 0 && next < list.length) { viewing = next; ownRender(); } };
    let x = null;
    stage.addEventListener('pointerdown', (e) => { x = e.clientX; });
    stage.addEventListener('pointerup', (e) => { if (x === null) return; const dx = e.clientX - x; x = null; if (Math.abs(dx) > 50) step(dx < 0 ? 1 : -1); });
    const tool = (icon, name, run) => btn('vtool', name, run, glyph(icon), h('span', '', name));
    body.append(stage, h('div', 'vbar',
      tool('open', 'Paylaş', () => Own.share(keyOf(m))),
      tool('info', 'Məlumat', () => toast(`${m.name} · ${bytes(m.size)}${m.width ? ` · ${m.width}×${m.height}` : ''}`)),
      Own.canDelete() ? tool('trash', 'Sil', () => Own.remove(keyOf(m))) : null));
  }, 'viewer');
}
window.onPhoto = (id, data) => { const img = document.querySelector(`img[data-photo="${id}"]`); if (img && data) img.src = data; };
window.onMediaChanged = () => { if (!cur || cur.key !== 'gallery') return; shots = parse(Own.media(), []); cur.stack = []; ownRender(true); };
UI.gallery = {
  tabs: [['all', 'Şəkillər', 'image'], ['albums', 'Albomlar', 'menu']],
  title: (c) => c.tab === 'all' ? 'Şəkillər' : 'Albomlar',
  draw(body) {
    if (!gate(body, 'media', 'Qalereya', 'Şəkil və videolarınızı göstərmək üçün icazə lazımdır.')) return;
    shots = parse(Own.media(), []);
    if (!shots.length) { body.append(empty('Hələ şəkil yoxdur. Kamera ilə çəkin.')); return; }
    if (cur.tab === 'all') { shotGrid(body, shots, true); return; }
    const albums = new Map();
    shots.forEach((m) => { if (!albums.has(m.album)) albums.set(m.album, []); albums.get(m.album).push(m); });
    const watcher = lazy(body);
    body.append(h('div', 'albums', [...albums].map(([name, list]) => {
      const cover = tileFor(list[0], () => { shown = 90; ownPush(name || 'Albom', (b) => shotGrid(b, shots.filter((m) => m.album === name), false)); }, watcher);
      cover.setAttribute('aria-label', name);
      return h('div', 'albumbox', cover, h('b', '', name || 'Digər'), h('small', '', String(list.length)));
    })));
  }
};

/* ================= Musiqi ================= */
let tracks = [], now = {}, musicQuery = '';
const musicState = () => { now = parse(Own.musicState(), {}); return now; };
function playFrom(list, index) { A.haptic(); Own.playTracks(list.map((t) => t.id).join(','), index); setTimeout(() => { musicState(); nowPage(); }, 120); }
const cover = (title, cls = '') => { const c = h('span', 'cover ' + cls, '♪'); const hue = hueOf(title); c.style.background = `linear-gradient(150deg,hsl(${hue} 80% 66%),hsl(${(hue + 50) % 360} 70% 32%))`; return c; };
function nowPage() {
  if (cur.stack.some((p) => p.cls === 'now')) return;
  ownPush('İndi oxunur', (body) => {
    musicState();
    const disc = h('div', 'vinyl', h('div', 'label3d')), arm = h('div', 'arm'), title = h('strong'), artist = h('small'), seek = h('input'), left = h('span'), right = h('span');
    seek.type = 'range'; seek.min = 0; seek.setAttribute('aria-label', 'Musiqinin yeri');
    let dragging = false;
    seek.oninput = () => { dragging = true; left.textContent = span(+seek.value); };
    seek.onchange = () => { dragging = false; Own.musicSeek(+seek.value); };
    const playBtn = btn('mbtn main', 'Oxut və ya dayandır', () => { A.haptic(); Own.musicToggle(); setTimeout(paint, 80); });
    const mode = (key, name, text) => btn('mmode', name, () => { Own.musicMode(key === 'shuffle' ? !now.shuffle : !!now.shuffle, key === 'repeat' ? !now.repeat : !!now.repeat); setTimeout(paint, 60); }, text);
    const shuffle = mode('shuffle', 'Qarışıq', '⇄ Qarışıq'), repeat = mode('repeat', 'Təkrar', '↻ Bir mahnını təkrar et');
    const paint = () => {
      musicState();
      title.textContent = now.title || 'Mahnı seçilməyib'; artist.textContent = now.artist || '';
      disc.classList.toggle('spin', !!now.playing); arm.classList.toggle('on', !!now.playing);
      disc.firstChild.style.background = cover(now.title || ' ').style.background;
      seek.max = now.duration || 1; if (!dragging) { seek.value = now.position || 0; left.textContent = span(now.position || 0); }
      seek.style.setProperty('--v', (100 * seek.value / seek.max) + '%'); right.textContent = span(now.duration || 0);
      playBtn.innerHTML = svg(now.playing ? 'pause' : 'play'); playBtn.dataset.playing = !!now.playing;
      shuffle.classList.toggle('on', !!now.shuffle); repeat.classList.toggle('on', !!now.repeat);
    };
    body.append(h('div', 'deck', disc, arm), h('div', 'mname', title, artist), seek, h('div', 'mtime', left, right),
      h('div', 'mctl', btn('mbtn', 'Əvvəlki mahnı', () => { Own.musicPrev(); setTimeout(paint, 150); }, glyph('prev')), playBtn, btn('mbtn', 'Növbəti mahnı', () => { Own.musicNext(); setTimeout(paint, 150); }, glyph('next'))),
      h('div', 'mmodes', shuffle, repeat));
    paint(); every(500, paint);
  }, 'now');
}
UI.music = {
  dark: true,
  draw(body) {
    if (!gate(body, 'audio', 'Musiqi', 'Telefondakı mahnıları göstərmək üçün icazə lazımdır.')) return;
    tracks = parse(Own.tracks(), []);
    if (!tracks.length) { body.append(empty('Telefonda mahnı tapılmadı. Musiqi fayllarını telefona köçürün.')); return; }
    const search = h('input', 'afield search'); search.type = 'search'; search.placeholder = 'Mahnı və ya ifaçı axtar'; search.value = musicQuery;
    const list = h('div', 'tracks'), mini = h('div', 'mini-player');
    const draw = () => {
      list.textContent = '';
      const q = fold(musicQuery.trim()), found = tracks.filter((t) => !q || fold(t.title + ' ' + t.artist).includes(q));
      found.forEach((t, i) => { const row = btn('track', t.title, () => playFrom(found, i), cover(t.title), h('span', 'at2', h('b', '', t.title), h('small', '', t.artist)), h('small', '', span(t.duration))); row.dataset.id = t.id; list.append(row); });
      if (!found.length) list.append(empty('Tapılmadı'));
      mark();
    };
    const mark = () => list.querySelectorAll('.track').forEach((r) => r.classList.toggle('on', String(now.id) === r.dataset.id));
    const paint = () => {
      musicState(); mark(); mini.textContent = ''; mini.hidden = !now.id;
      if (!now.id) return;
      mini.append(btn('mopen', 'İndi oxunan', nowPage, cover(now.title), h('span', 'at2', h('b', '', now.title), h('small', '', now.artist))),
        btn('mbtn', 'Oxut və ya dayandır', () => { Own.musicToggle(); setTimeout(paint, 80); }, glyph(now.playing ? 'pause' : 'play')));
    };
    search.oninput = () => { musicQuery = search.value; draw(); };
    body.append(btn('abig', 'Hamısını qarışıq oxut', () => { Own.musicMode(true, false); playFrom(tracks, Math.floor(Math.random() * tracks.length)); }, '⇄ Hamısını qarışıq oxut'), search, list, mini);
    draw(); paint(); every(1000, () => { const before = now.id + ':' + now.playing; musicState(); if (before !== now.id + ':' + now.playing) paint(); });
  }
};

/* ================= Saat ================= */
const CITIES = [['Bakı', 'Asia/Baku'], ['İstanbul', 'Europe/Istanbul'], ['Moskva', 'Europe/Moscow'], ['Dubay', 'Asia/Dubai'], ['London', 'Europe/London'], ['Berlin', 'Europe/Berlin'], ['Nyu-York', 'America/New_York'], ['Pekin', 'Asia/Shanghai'], ['Tokio', 'Asia/Tokyo']];
const watch = { start: 0, held: 0, running: false, laps: [] };
const watchTime = () => watch.held + (watch.running ? performance.now() - watch.start : 0);
const precise = (ms) => `${two(Math.floor(ms / 60000))}:${two(Math.floor(ms / 1000) % 60)},${two(Math.floor(ms / 10) % 100)}`;
const alarmPick = load('alarmPick', { h: 7, m: 0 });
const timerPick = load('timerPick', { m: 5, s: 0 });
function stepper(label, value, max, change) {
  const out = h('output', '', two(value));
  const set = (by) => { value = (value + by + max + 1) % (max + 1); out.textContent = two(value); change(value); A.haptic(); };
  const arrow = (by, text) => {
    let timer = 0, repeated = false;
    const b = btn('', label + (by > 0 ? ' artır' : ' azalt'), () => { if (!repeated) set(by); repeated = false; }, text);
    b.addEventListener('pointerdown', () => { repeated = false; timer = setTimeout(function again() { repeated = true; set(by * (max > 30 ? 5 : 1)); timer = setTimeout(again, 200); }, 450); });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach((e) => b.addEventListener(e, () => clearTimeout(timer)));
    return b;
  };
  return h('div', 'stepper', arrow(1, '▲'), out, arrow(-1, '▼'), h('small', '', label));
}
const dialMarks = Array.from({ length: 60 }, (_, i) => `<line x1="100" y1="${i % 5 ? 16 : 14}" x2="100" y2="${i % 5 ? 20 : 26}" transform="rotate(${i * 6} 100 100)" stroke-width="${i % 5 ? 1 : 3}"/>`).join('');
UI.clock = {
  dark: true,
  tabs: [['world', 'Dünya', 'globe'], ['alarm', 'Zəng', 'alarm'], ['watch', 'Saniyəölçən', 'reset'], ['timer', 'Taymer', 'bell']],
  title: (c) => ({ world: 'Dünya saatı', alarm: 'Zəngli saat', watch: 'Saniyəölçən', timer: 'Taymer' }[c.tab]),
  draw(body) {
    if (cur.tab === 'world') {
      const face = html('div', 'face', `<svg viewBox="0 0 200 200"><circle class="plate" cx="100" cy="100" r="92"/><g class="marks">${dialMarks}</g><line class="hh" x1="100" y1="108" x2="100" y2="52"/><line class="mh" x1="100" y1="112" x2="100" y2="30"/><line class="sh" x1="100" y1="120" x2="100" y2="24"/><circle class="pin" cx="100" cy="100" r="5"/></svg>`);
      const rows = CITIES.map(([name, zone]) => { const time = h('b'), diff = h('small'); return { zone, time, diff, row: h('div', 'city', h('span', 'at2', h('strong', '', name), diff), time) }; });
      const paint = () => {
        const d = new Date(), s = d.getSeconds(), m = d.getMinutes() + s / 60;
        [['.hh', (d.getHours() % 12 + m / 60) * 30], ['.mh', m * 6], ['.sh', s * 6]].forEach(([q, a]) => face.querySelector(q).setAttribute('transform', `rotate(${a} 100 100)`));
        const wall = (zone) => new Date(d.toLocaleString('en-US', zone ? { timeZone: zone } : {}));
        rows.forEach((r) => {
          const there = wall(r.zone), hours = Math.round((there - wall()) / 1800000) / 2;
          r.time.textContent = two(there.getHours()) + ':' + two(there.getMinutes());
          r.diff.textContent = hours === 0 ? 'Sizinlə eyni vaxt' : `${hours > 0 ? '+' : '−'}${Math.abs(hours).toString().replace('.', ',')} saat`;
        });
      };
      body.append(face, h('div', 'cities', rows.map((r) => r.row))); paint(); every(1000, paint);
    } else if (cur.tab === 'alarm') {
      const keep = () => save('alarmPick', alarmPick);
      body.append(h('div', 'wheels', stepper('saat', alarmPick.h, 23, (v) => { alarmPick.h = v; keep(); }), h('i', '', ':'), stepper('dəqiqə', alarmPick.m, 59, (v) => { alarmPick.m = v; keep(); })),
        btn('abig', 'Zəngli saat qur', () => { Own.alarm(alarmPick.h, alarmPick.m); toast(`Zəng ${two(alarmPick.h)}:${two(alarmPick.m)} üçün quruldu`); }, 'Zəngli saat qur'),
        btn('abig soft', 'Bütün zənglər', () => Own.alarms(), 'Bütün zənglər ↗'),
        h('p', 'anote', 'Zənglər telefonun saat sistemində saxlanılır, ona görə tətbiq bağlı olsa da çalır.'));
    } else if (cur.tab === 'watch') {
      const time = h('div', 'wtime'), laps = h('div', 'laps'), start = btn('wbtn go', 'Başlat', () => {
        A.haptic();
        if (watch.running) { watch.held = watchTime(); watch.running = false; } else { watch.start = performance.now(); watch.running = true; }
        paint();
      }), second = btn('wbtn', 'Dövrə', () => {
        A.haptic();
        if (watch.running) watch.laps.unshift(watchTime()); else { watch.held = 0; watch.laps = []; }
        list(); paint();
      });
      const paint = () => {
        time.textContent = precise(watchTime());
        const label = watch.running ? 'Dayandır' : 'Başlat', other = watch.running ? 'Dövrə' : 'Sıfırla';
        if (start.textContent !== label) { start.textContent = label; start.setAttribute('aria-label', label); start.classList.toggle('stop', watch.running); }
        if (second.textContent !== other) { second.textContent = other; second.setAttribute('aria-label', other); }
      };
      const list = () => { laps.textContent = ''; watch.laps.forEach((t, i) => laps.append(h('div', 'lap', h('span', '', 'Dövrə ' + (watch.laps.length - i)), h('b', '', precise(t - (watch.laps[i + 1] || 0)))))); };
      body.append(time, h('div', 'wrow', second, start), laps); list(); paint(); every(47, paint);
    } else {
      const state = parse(Own.timerState(), {});
      if (state.end > Date.now()) {
        const total = state.total || 1, left = h('b'), ring = html('div', 'tring', '<svg viewBox="0 0 200 200"><circle class="track" cx="100" cy="100" r="90"/><circle class="arc" cx="100" cy="100" r="90"/></svg>');
        ring.append(left);
        const paint = () => {
          const rest = state.end - Date.now();
          if (rest <= 0) { ownRender(); return; }
          left.textContent = span(rest + 999);
          ring.querySelector('.arc').style.strokeDashoffset = 565.5 * (1 - Math.min(1, rest / total));
        };
        body.append(ring, btn('abig danger', 'Taymeri ləğv et', () => { Own.timerCancel(); ownRender(); }, 'Ləğv et'));
        paint(); every(250, paint);
      } else {
        const keep = () => save('timerPick', timerPick);
        const begin = () => {
          const ms = (timerPick.m * 60 + timerPick.s) * 1000;
          if (!ms) { toast('Vaxt seçin'); return; }
          if (!A.notificationsAllowed()) { A.requestNotifications(); toast('Taymerin xəbər verməsi üçün bildiriş icazəsi lazımdır'); return; }
          A.haptic(); Own.timer(ms); ownRender();
        };
        body.append(h('div', 'wheels', stepper('dəqiqə', timerPick.m, 180, (v) => { timerPick.m = v; keep(); }), h('i', '', ':'), stepper('saniyə', timerPick.s, 59, (v) => { timerPick.s = v; keep(); })),
          h('div', 'presets', [1, 3, 5, 10, 15, 30].map((m) => btn('', m + ' dəqiqə', () => { timerPick.m = m; timerPick.s = 0; keep(); ownRender(); }, m + ' dəq'))),
          btn('abig', 'Taymeri başlat', begin, 'Başlat'));
      }
    }
  }
};

/* ================= Təqvim ================= */
const today0 = new Date();
let calMonth = new Date(today0.getFullYear(), today0.getMonth(), 1), calDay = today0.getDate();
const cap = (s) => s[0].toLocaleUpperCase('az') + s.slice(1);
UI.calendar = {
  title: () => `${cap(MONTHS[calMonth.getMonth()])} ${calMonth.getFullYear()}`,
  draw(body, head) {
    const y = calMonth.getFullYear(), m = calMonth.getMonth(), count = new Date(y, m + 1, 0).getDate(), offset = (new Date(y, m, 1).getDay() + 6) % 7;
    calDay = Math.min(calDay, count);
    const allowed = Own.has('calendar');
    const events = allowed ? parse(Own.events(String(+new Date(y, m, 1)), String(+new Date(y, m + 1, 1))), []) : [];
    // Bütün günlük hadisələr UTC gecəyarısı ilə saxlanılır
    const startDay = (e) => { const d = new Date(e.begin); return e.allDay ? new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()) : d; };
    const onDay = (day) => events.filter((e) => { const d = startDay(e); return d.getMonth() === m && d.getDate() === day; });
    const move = (by) => { calMonth = new Date(y, m + by, 1); calDay = 1; ownRender(); };
    head.append(btn('around', 'Əvvəlki ay', () => move(-1), '‹'), btn('around', 'Növbəti ay', () => move(1), '›'));
    const t = new Date(), grid = h('div', 'cal', ['B.e', 'Ç.a', 'Çər', 'C.a', 'Cüm', 'Şən', 'Baz'].map((d) => h('small', '', d)));
    for (let i = 0; i < offset; i++) grid.append(h('span'));
    for (let day = 1; day <= count; day++) {
      const isToday = t.getFullYear() === y && t.getMonth() === m && t.getDate() === day;
      const cell = btn(`day${isToday ? ' today' : ''}${day === calDay ? ' sel' : ''}${(offset + day - 1) % 7 > 4 ? ' end' : ''}`, `${day} ${MONTHS[m]}`, () => { calDay = day; ownRender(true); }, h('b', '', day), onDay(day).length ? h('i') : null);
      grid.append(cell);
    }
    body.append(grid, h('div', 'cdate', `${calDay} ${MONTHS[m]}, ${DAYS[new Date(y, m, calDay).getDay()]}`));
    if (!allowed) body.append(btn('abig soft', 'Hadisələri göstər', () => Own.ask('calendar'), 'Hadisələri göstərmək üçün icazə ver'));
    else {
      const list = onDay(calDay);
      body.append(list.length ? h('div', 'events', list.map((e) => {
        const d = new Date(e.begin);
        return btn('event', e.title, () => Own.openEvent(String(e.id)), h('i'), h('span', 'at2', h('b', '', e.title || 'Adsız hadisə'), h('small', '', e.allDay ? 'Bütün gün' : two(d.getHours()) + ':' + two(d.getMinutes()))));
      })) : empty('Bu gün üçün hadisə yoxdur'));
    }
    body.append(btn('abig', 'Hadisə əlavə et', () => Own.addEvent(String(+new Date(y, m, calDay, 9))), '+ Hadisə əlavə et'));
  }
};

/* ================= Kalkulyator ================= */
let calc = { text: '', done: false, history: load('calcHistory', []) };
const OPS = ['+', '−', '×', '÷'];
// Hesablama: əvvəl vurma və bölmə; “a + b%” a-nın b faizini əlavə edir
function solve(text) {
  const parts = text.match(/(\d+(\.\d*)?|\.\d+)(e[+-]?\d+)?%?|[+−×÷]/g);
  if (!parts) return null;
  let i = 0, sign = 1;
  const number = () => {
    sign = 1;
    while (parts[i] === '−') { sign = -sign; i++; }
    const p = parts[i++];
    if (p === undefined || OPS.includes(p)) return null;
    const percentage = p.endsWith('%'), v = sign * parseFloat(p);
    return { v: percentage ? v / 100 : v, percentage };
  };
  const term = () => {
    let a = number(); if (!a) return null;
    while (parts[i] === '×' || parts[i] === '÷') {
      const op = parts[i++], b = number(); if (!b) return null;
      a = { v: op === '×' ? a.v * b.v : a.v / b.v, percentage: false };
    }
    return a;
  };
  let total = term(); if (!total) return null;
  let value = total.v;
  while (parts[i] === '+' || parts[i] === '−') {
    const op = parts[i++], b = term(); if (!b) return null;
    const add = b.percentage ? value * b.v : b.v;
    value = op === '+' ? value + add : value - add;
  }
  return i >= parts.length && Number.isFinite(value) ? parseFloat(value.toPrecision(12)) : null;
}
const pretty = (text) => text.replace(/\d+(\.\d*)?/g, (n) => { const [a, b] = n.split('.'); return a.replace(/\B(?=(\d{3})+(?!\d))/g, ' ') + (b !== undefined ? ',' + b : ''); });
function calcKey(k) {
  const t = calc.text, last = t.slice(-1), tail = (t.match(/(\d+(\.\d*)?)%?$/) || [''])[0];
  if (k === 'C') calc.text = '';
  else if (k === '⌫') calc.text = calc.done ? '' : t.slice(0, -1);
  else if (k === '=') {
    const v = solve(t);
    if (v === null) { if (t) toast('Hesablamaq olmur'); return; }
    if (String(v) !== t) { calc.history = [[t, String(v)]].concat(calc.history).slice(0, 20); save('calcHistory', calc.history); }
    calc.text = String(v).replace('-', '−'); calc.done = true; return;
  } else if (OPS.includes(k)) {
    if (!t) { if (k === '−') calc.text = k; }
    else if (OPS.includes(last)) calc.text = k === '−' && (last === '×' || last === '÷') ? t + k : t.replace(/[+−×÷]+$/, '') + k;
    else calc.text = t + k;
  } else if (k === '%') { if (/[\d.]$/.test(t)) calc.text = t + '%'; }
  else if (k === '±') {
    const m = t.match(/^(.*?)((\d+(\.\d*)?)%?)$/);
    if (!m) return;
    const before = m[1];
    if (/(^|[+−×÷])−$/.test(before)) calc.text = before.slice(0, -1) + m[2];
    else if (before.endsWith('+')) calc.text = before.slice(0, -1) + '−' + m[2];
    else if (before.endsWith('−')) calc.text = before.slice(0, -1) + '+' + m[2];
    else calc.text = before + '−' + m[2];
  } else {
    const base = calc.done ? '' : t;
    if (base.endsWith('%') || base.length > 40) return;
    const part = calc.done ? '' : tail;
    if (k === ',') calc.text = part.includes('.') ? base : base + (part ? '.' : '0.');
    else calc.text = part === '0' ? base.slice(0, -1) + k : base + k;
  }
  calc.done = false;
}
UI.calculator = {
  dark: true,
  draw(body) {
    const past = h('div', 'cpast'), line = h('output', 'cline'), preview = h('div', 'cpre');
    const paint = () => {
      const shownText = calc.text ? pretty(calc.text) : '0';
      line.textContent = shownText; line.className = 'cline' + (shownText.length > 14 ? ' tiny' : shownText.length > 9 ? ' small' : '');
      const v = /[+−×÷%]/.test(calc.text.slice(1)) ? solve(calc.text) : null;
      preview.textContent = v === null ? '' : '= ' + pretty(String(v).replace('-', '−'));
      past.textContent = ''; calc.history.slice(0, 4).reverse().forEach(([q, a]) => past.append(btn('', 'Nəticəni götür', () => { calc.text = a.replace('-', '−'); calc.done = true; paint(); }, `${pretty(q)} = ${pretty(a)}`)));
    };
    const keys = ['C', '±', '%', '÷', '7', '8', '9', '×', '4', '5', '6', '−', '1', '2', '3', '+', '⌫', '0', ',', '='];
    const kind = (k) => k === '=' ? 'eq' : OPS.includes(k) ? 'op' : ['C', '±', '%', '⌫'].includes(k) ? 'fn' : '';
    body.append(h('div', 'cscreen', past, line, preview), h('div', 'ckeys', keys.map((k) => btn(kind(k), k, () => { A.haptic(); calcKey(k); paint(); }, k))));
    paint();
  }
};

/* ================= Qeydlər ================= */
let noteList = load('notes', []), noteQuery = '';
const saveNotes = () => save('notes', noteList);
function notePage(id) {
  ownPush('Qeyd', (body, head) => {
    let item = noteList.find((n) => n.id === id);
    const area = h('textarea', 'paper'); area.placeholder = 'Buraya yazın…'; area.value = item ? item.text : '';
    area.oninput = () => {
      if (!item) { item = { id, text: '', time: 0 }; noteList.unshift(item); }
      item.text = area.value; item.time = Date.now(); saveNotes();
    };
    $('own').querySelector('.ah').append(btn('around', 'Qeydi sil', () => confirmSheet('Bu qeyd həmişəlik silinsin?', 'Sil', () => { noteList = noteList.filter((n) => n.id !== id); saveNotes(); document.activeElement.blur(); ownPop(); }), glyph('trash')));
    body.append(h('div', 'form full', area));
    ownCleanups.push(() => { noteList = noteList.filter((n) => n.text.trim()); saveNotes(); });
    if (!item) setTimeout(() => area.focus(), 250);
  }, 'editor');
}
UI.notes = {
  draw(body) {
    const search = h('input', 'afield search'); search.type = 'search'; search.placeholder = 'Qeydlərdə axtar'; search.value = noteQuery;
    const list = h('div', 'nlist');
    const draw = () => {
      list.textContent = '';
      const q = fold(noteQuery.trim()), found = noteList.filter((n) => !q || fold(n.text).includes(q)).sort((a, b) => b.time - a.time);
      found.forEach((n) => { const lines = n.text.trim().split('\n'); list.append(btn('ncard', lines[0], () => notePage(n.id), h('b', '', lines[0].slice(0, 60)), h('p', '', lines.slice(1).join(' ').slice(0, 90)), h('small', '', dayLabel(n.time)))); });
      if (!found.length) list.append(empty(q ? 'Tapılmadı' : 'Hələ qeyd yoxdur'));
    };
    search.oninput = () => { noteQuery = search.value; draw(); };
    body.append(search, list, btn('abig', 'Yeni qeyd', () => notePage(Date.now()), '+ Yeni qeyd')); draw();
  }
};

/* ================= Fayllar ================= */
const FOLDERS = [['Yükləmələr', 'Download', 'update'], ['Kamera', 'DCIM', 'camera'], ['Şəkillər', 'Pictures', 'image'], ['Musiqi', 'Music', 'play'], ['Videolar', 'Movies', 'next'], ['Sənədlər', 'Documents', 'book']];
const fileKind = (name) => /\.(jpe?g|png|gif|webp|heic)$/i.test(name) ? 'image' : /\.(mp3|m4a|wav|ogg|flac)$/i.test(name) ? 'play' : /\.(mp4|mkv|mov|3gp|webm)$/i.test(name) ? 'next' : /\.(pdf|docx?|xlsx?|pptx?|txt)$/i.test(name) ? 'book' : /\.(zip|rar|7z|apk)$/i.test(name) ? 'disk' : 'info';
function folderPage(path, title) {
  ownPush(title, (body) => {
    const data = parse(Own.list(path), null);
    if (!data) { body.append(empty('Bu qovluq açılmır və ya mövcud deyil')); return; }
    if (!data.items.length) { body.append(empty('Qovluq boşdur')); return; }
    body.append(h('div', 'acard', data.items.map((f) => {
      const open = () => f.dir ? folderPage(f.path, f.name) : Own.openFile(f.path);
      const row = h('div', 'frow', btn('aline', f.name, open, h('span', 'ficon', chip3d(f.dir ? 'folder' : fileKind(f.name), '', f.dir ? 'folder' : fileKind(f.name))), h('span', 'at2', h('b', '', f.name), h('small', '', f.dir ? `${f.size} element` : `${bytes(f.size)} · ${dayLabel(f.date)}`))));
      if (!f.dir) row.append(btn('fdel', f.name + ' faylını sil', () => confirmSheet(`“${f.name}” həmişəlik silinsin? Geri qaytarmaq olmayacaq.`, 'Sil', () => { toast(Own.deleteFile(f.path) ? 'Silindi' : 'Silmək alınmadı'); ownRender(true); }), glyph('trash')));
      return row;
    })));
    if (data.more) body.append(h('p', 'anote', `Daha ${data.more} element göstərilmir.`));
  });
}
UI.files = {
  draw(body) {
    if (!gate(body, 'files', 'Fayllar', 'Qovluqları göstərmək üçün açılan ekranda S Phone OS üçün “bütün fayllara giriş” icazəsini yandırın.')) return;
    const s = JSON.parse(A.stats()), used = s.diskTotal - s.diskFree;
    const bar = h('i'); bar.style.width = percent(used, s.diskTotal) + '%';
    body.append(h('div', 'fstore', h('small', '', 'Daxili yaddaş'), h('strong', '', `${gb(s.diskFree, DISK)} GB boşdur`), h('div', 'fbar', bar), h('small', '', `${gb(used, DISK)} / ${gb(s.diskTotal, DISK)} GB dolu`)),
      h('div', 'folders', FOLDERS.map(([name, path, icon]) => btn('folder', name, () => folderPage(path, name), html('i', '', chip3d(icon, '', icon)), h('span', '', name)))),
      btn('abig', 'Bütün fayllar', () => folderPage('', 'Bütün fayllar'), 'Bütün fayllar'));
  }
};

/* ================= Səsyazma ================= */
UI.recorder = {
  dark: true,
  draw(body) {
    if (!gate(body, 'mic', 'Səsyazma', 'Səs yazmaq üçün mikrofon icazəsi lazımdır.')) return;
    let state = parse(Own.recordState(), {});
    const wave = h('div', 'wave', Array.from({ length: 36 }, () => h('i'))), time = h('div', 'rtime', '0:00'), list = h('div', 'recs');
    const main = btn('rbtn', 'Yazmağa başla', () => {
      A.haptic();
      if (state.recording) Own.recordStop(); else if (!Own.recordStart()) toast('Yazmağa başlamaq alınmadı');
      refresh(true);
    }, h('i'));
    const refresh = (relist) => {
      state = parse(Own.recordState(), {});
      main.classList.toggle('on', !!state.recording); main.setAttribute('aria-label', state.recording ? 'Yazını dayandır' : 'Yazmağa başla');
      time.textContent = span(state.recording ? state.ms : 0);
      if (relist) draw();
    };
    const draw = () => {
      list.textContent = '';
      const items = parse(Own.recordings(), []);
      items.forEach((r) => {
        const playing = state.playing === r.name;
        list.append(h('div', 'rec' + (playing ? ' on' : ''), btn('rplay', playing ? 'Dayandır' : 'Oxut', () => { if (playing) Own.recordStopPlay(); else Own.recordPlay(r.name); refresh(true); }, glyph(playing ? 'pause' : 'play')),
          h('span', 'at2', h('b', '', `Yazı · ${dayLabel(r.date)} ${two(new Date(r.date).getHours())}:${two(new Date(r.date).getMinutes())}`), h('small', '', `${span(r.duration)} · ${bytes(r.size)}`)),
          btn('fdel', 'Yazını sil', () => confirmSheet('Bu səs yazısı həmişəlik silinsin?', 'Sil', () => { Own.recordDelete(r.name); refresh(true); }), glyph('trash'))));
      });
      if (!items.length) list.append(empty('Hələ səs yazısı yoxdur'));
    };
    body.append(wave, time, main, list); refresh(true);
    every(120, () => {
      const was = state.recording + ':' + state.playing; refresh(false);
      if (was !== state.recording + ':' + state.playing) draw();
      const bars = wave.children;
      for (let i = 0; i < bars.length - 1; i++) bars[i].style.height = bars[i + 1].style.height;
      bars[bars.length - 1].style.height = (state.recording ? Math.max(6, Math.min(100, state.level)) : 6) + '%';
    });
    // Tətbiqdən çıxanda yazı dayandırılıb saxlanılır
    ownCleanups.push(() => { Own.recordStop(); Own.recordStopPlay(); });
  }
};

/* ================= Kompas ================= */
const SIDES = ['Şimal', 'Şimal-şərq', 'Şərq', 'Cənub-şərq', 'Cənub', 'Cənub-qərb', 'Qərb', 'Şimal-qərb'];
UI.compass = {
  dark: true,
  draw(body) {
    const labels = [['Ş', 0], ['Şq', 90], ['C', 180], ['Q', 270]].map(([t, a]) => `<g transform="rotate(${a} 150 150)"><text x="150" y="58" class="${a ? '' : 'north'}">${t}</text></g>`).join('');
    const marks = Array.from({ length: 72 }, (_, i) => `<line x1="150" y1="14" x2="150" y2="${i % 6 ? 22 : 30}" transform="rotate(${i * 5} 150 150)"/>`).join('');
    const dialBox = html('div', 'compass', `<svg viewBox="0 0 300 300"><circle class="rim" cx="150" cy="150" r="146"/><circle class="plate" cx="150" cy="150" r="138"/><g class="rose"><g class="marks">${marks}</g>${labels}<path class="n" d="M150 76l16 74h-32z"/><path class="s" d="M150 224l-16-74h32z"/></g><circle class="pin" cx="150" cy="150" r="9"/><path class="top" d="M150 2l9 18h-18z"/></svg>`);
    const degrees = h('div', 'deg', '—'), side = h('div', 'side', 'Telefonu düz tutun');
    body.append(degrees, side, dialBox);
    let angle = 0;
    window.onHeading = (value) => {
      if (!dialBox.isConnected) return;
      // 359° → 0° keçidində əqrəb tərsinə fırlanmır
      angle += ((value - angle) % 360 + 540) % 360 - 180;
      dialBox.querySelector('.rose').style.transform = `rotate(${-angle}deg)`;
      const v = Math.round((value % 360 + 360) % 360) % 360;
      degrees.textContent = v + '°'; side.textContent = SIDES[Math.round(v / 45) % 8];
    };
    if (!Own.compass(true)) side.textContent = 'Bu telefonda kompas sensoru yoxdur';
    else body.append(h('p', 'anote', 'Dəqiqlik üçün telefonu havada səkkiz rəqəmi kimi hərəkət etdirin. Metal əşyalardan uzaq tutun.'));
    ownCleanups.push(() => Own.compass(false));
  }
};
