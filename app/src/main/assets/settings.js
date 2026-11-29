'use strict';
/*
 * S Phone Ayarlar. Hər bölmə ayrıca səhifədir.
 * "›" olan sətir S Phone-un öz səhifəsini, "↗" olan sətir Android-in öz ekranını açır.
 */

let pageStack = ['root'], sys = {};
const refreshSys = () => { sys = JSON.parse(Sys.state()); };

/* ---------- Sətir növləri ---------- */
function setRow({ icon, color, title, note, value, toggle, run, chevron = true, out = false, check }) {
  const b = el('button', 'set');
  if (icon) b.innerHTML = chip3d(icon, 'chip', color || icon);
  const t = el('div', 't', title); if (note) t.appendChild(el('small', '', note)); b.appendChild(t);
  if (value !== undefined && value !== '') b.appendChild(el('span', 'v', value));
  if (toggle !== undefined) { const s = el('span', 'switch' + (toggle ? ' on' : '')); b.setAttribute('role', 'switch'); b.setAttribute('aria-checked', String(toggle)); b.appendChild(s); }
  else if (check !== undefined) { b.setAttribute('aria-pressed', String(check)); b.appendChild(el('span', 'tick', check ? '✓' : '')); }
  else if (chevron) b.appendChild(el('span', out ? 'go out' : 'go', out ? '↗' : '›'));
  if (run) b.onclick = run; else b.classList.add('flat');
  return b;
}
const info = (title, value) => setRow({ title, value: String(value), chevron: false });
const link = (title, target, extra = {}) => setRow({ title, out: true, run: () => Sys.panel(target), ...extra });
const nav = (title, page, extra = {}) => setRow({ title, run: () => go(page), ...extra });
const flip = (title, on, change, extra = {}) => setRow({ title, toggle: on, run: () => { A.haptic(); change(!on); }, ...extra });
function group(box, caption, rows) {
  if (caption) box.appendChild(el('div', 'caption', caption));
  const g = el('div', 'group'); rows.filter(Boolean).forEach((r) => g.appendChild(r)); box.appendChild(g);
  return g;
}
const note = (box, text) => box.appendChild(el('div', 'note', text));

// Sürüşdürmə zolağı: dəyişiklik dərhal tətbiq olunur
function slider(id, label, value, change, { min = 0, max = 100, unit = '%', icon } = {}) {
  const wrap = el('div', 'pad slide');
  const fill = (v) => (v - min) * 100 / (max - min) + '%';
  wrap.innerHTML = `<div class="label"><span></span><span class="num">${value}${unit}</span></div><input id="${id}" type="range" min="${min}" max="${max}" value="${value}" style="--v:${fill(value)}">`;
  wrap.querySelector('span').textContent = label;
  const input = wrap.querySelector('input'); input.setAttribute('aria-label', label);
  input.oninput = () => { const v = +input.value; wrap.querySelector('.num').textContent = v + unit; input.style.setProperty('--v', fill(v)); change(v); };
  return wrap;
}
function segments(options, current, pick) {
  const box = el('div', 'seg');
  options.forEach(([value, label]) => {
    const b = el('button', value === current ? 'on' : '', label);
    b.dataset.value = value; b.setAttribute('aria-pressed', String(value === current));
    b.onclick = () => { A.haptic(); pick(value); };
    box.appendChild(b);
  });
  return box;
}
function writeGate(box) {
  if (sys.canWrite) return false;
  group(box, '', [setRow({ icon: 'lock', title: 'Dəyişməyə icazə verin', note: 'Parlaqlıq, ekranın sönmə vaxtı və fırlanma üçün bir dəfəlik icazə lazımdır', out: true, run: () => Sys.requestWrite() })]);
  return true;
}
const gbText = (bytes, unit) => `${gb(bytes, unit)} GB`;
const onOff = (v) => v ? 'Açıq' : 'Bağlı';
const stateText = { on: 'Açıq', off: 'Bağlı', none: 'Yoxdur', unknown: '' };

/* ---------- Səhifələr ---------- */
const PAGES = {};

PAGES.root = { title: 'Ayarlar', render(box) {
  const s = stats, health = smartCheck();
  const search = el('input', 'find'); search.id = 'findSetting'; search.type = 'search'; search.placeholder = 'Ayarlarda axtar'; search.autocomplete = 'off';
  box.appendChild(search);
  const found = el('div'); found.id = 'found'; box.appendChild(found);
  const main = el('div'); box.appendChild(main);
  search.oninput = () => {
    const q = fold(search.value.trim());
    found.textContent = ''; main.style.display = q ? 'none' : '';
    if (!q) return;
    const hits = INDEX.filter(([words]) => fold(words).includes(q));
    if (hits.length) group(found, '', hits.map(([words, page]) => nav(words.split('|')[0], page, { note: PAGES[page].title, icon: PAGES[page].icon })));
    else found.appendChild(el('div', 'empty', 'Belə ayar tapılmadı'));
  };

  const profile = el('button', 'group profile'); profile.id = 'profile';
  const owner = load('owner', '') || 'Mənim S Phone-um';
  profile.innerHTML = `<div class="avatar">S</div><div class="t"><strong></strong><small>S Phone OS ${VERSION}</small></div><span class="go">›</span>`;
  profile.querySelector('strong').textContent = owner;
  profile.onclick = () => go('about');
  main.appendChild(profile);

  const top = (page, extra = {}) => nav(PAGES[page].title, page, { icon: PAGES[page].icon, ...extra });
  group(main, '', [
    setRow({ icon: 'airplane', title: 'Təyyarə rejimi', value: onOff(s.airplane), out: true, run: () => A.open('airplane') }),
    top('wifi', { value: s.network === 'wifi' ? 'Qoşulub' : '' }),
    top('bluetooth', { value: stateText[sys.bluetooth] }),
    top('mobile', { value: sys.operator }),
    sys.nfc === 'none' ? null : top('nfc', { value: stateText[sys.nfc] })
  ]);
  group(main, '', [top('notify'), top('sound', { value: sys.ringer === 'silent' ? 'Səssiz' : sys.ringer === 'vibrate' ? 'Vibrasiya' : '' }), top('focus', { value: sys.dnd ? 'Açıq' : '' })]);
  group(main, '', [top('general'), top('screen'), top('home'), top('wall'), top('menu'), top('reading', { value: reading.on ? 'Açıq' : '' })]);
  group(main, '', [
    top('battery', { value: `${s.battery}%` }),
    top('storage', { value: `${gbText(s.diskFree, DISK)} boş` }),
    top('apps', { value: String(apps.length) }),
    setRow({ icon: 'smart', title: 'Ağıllı Köməkçi', note: health.tips.length ? `${health.tips.length} tövsiyə var` : 'Hər şey qaydasındadır', value: `${health.score}/100`, run: openSmart })
  ]);
  group(main, '', [top('privacy'), top('location', { value: onOff(sys.location) }), setRow({ icon: 'user', title: 'Hesablar və sinxronizasiya', out: true, run: () => Sys.panel('accounts') })]);
  group(main, '', [top('about'), setRow({ icon: 'settings', title: 'Bütün Android ayarları', out: true, run: () => A.open('settings') })]);
  note(main, '“↗” olan sətirlər Android-in öz ekranını açır: bu dəyərləri dəyişməyə tətbiqlərə icazə verilmir.');
} };

PAGES.wifi = { title: 'Wi‑Fi', icon: 'wifi', render(box) {
  group(box, '', [
    info('Vəziyyət', sys.wifi ? 'Qoşulub' : 'Qoşulmayıb'),
    sys.wifi ? info('Siqnal', ['Zəif', 'Zəif', 'Orta', 'Güclü'][stats.wifiLevel] || 'Orta') : null,
    sys.wifi && sys.ip ? info('IP ünvanı', sys.ip) : null
  ]);
  group(box, '', [link('Şəbəkə seç, aç və ya bağla', 'wifi'), link('Mobil nöqtə (hotspot)', 'hotspot')]);
} };

PAGES.bluetooth = { title: 'Bluetooth', icon: 'bluetooth', render(box) {
  group(box, '', [info('Vəziyyət', stateText[sys.bluetooth] || 'Məlum deyil')]);
  group(box, '', [link('Cihazları qoşmaq və idarə etmək', 'bluetooth')]);
} };

PAGES.mobile = { title: 'Mobil şəbəkə', icon: 'data', render(box) {
  const sim = { ready: 'Hazırdır', absent: 'SIM kart yoxdur', locked: 'PIN tələb edir', unknown: 'Məlum deyil' }[sys.sim];
  group(box, '', [
    info('Operator', sys.operator || '—'), info('SIM kart', sim),
    info('Şəbəkə növü', stats.netType || '—'),
    info('Siqnal', stats.signal >= 0 ? `${stats.signal} / 4` : '—')
  ]);
  group(box, 'Status bar', [A.netTypeAllowed()
    ? setRow({ title: '4G şəbəkənin yazısı', value: lteLabel, run: () => { A.haptic(); lteLabel = lteLabel === 'LTE' ? '4G' : 'LTE'; save('lte', lteLabel); renderStatus(); renderSettings(); } })
    : setRow({ title: 'Şəbəkə növünü göstər', note: '3G, LTE və ya 5G yazısı üçün telefon icazəsi verin', run: () => A.requestNetType() })]);
  group(box, '', [link('Mobil internet və rouminq', 'internet'), link('Operator seçimi', 'operator'), link('Data istifadəsi', 'datausage')]);
} };

PAGES.nfc = { title: 'NFC', icon: 'nfc', render(box) {
  group(box, '', [info('Vəziyyət', stateText[sys.nfc] || 'Məlum deyil')]);
  group(box, '', [link('NFC-ni aç və ya bağla', 'nfc')]);
} };

PAGES.notify = { title: 'Bildirişlər', icon: 'bell', render(box) {
  group(box, '', [
    link('Tətbiqlərin bildirişləri', 'notifications', { note: 'Hansı tətbiq bildiriş göndərə bilər' }),
    setRow({ title: 'S Phone bildirişləri', note: 'Dolma, qızma və zəif batareya xəbərdarlıqları', value: A.notificationsAllowed() ? '✓' : '', run: () => A.requestNotifications() })
  ]);
  note(box, 'Bildiriş pərdəsi Android-ə məxsusdur: ekranın yuxarısından aşağı çəkəndə açılır.');
} };

PAGES.sound = { title: 'Səs və vibrasiya', icon: 'sound', render(box) {
  box.appendChild(segments([['normal', 'Zəng'], ['vibrate', 'Vibrasiya'], ['silent', 'Səssiz']], sys.ringer, setRinger));
  const g = group(box, 'Səs səviyyəsi', []);
  [['media', 'Musiqi və video'], ['ring', 'Zəng'], ['notification', 'Bildiriş'], ['alarm', 'Zəngli saat'], ['call', 'Danışıq']].forEach(([key, label]) =>
    g.appendChild(slider('vol-' + key, label, sys.volumes[key], (v) => { Sys.setStream(key, v); sys.volumes[key] = v; if (key === 'media') stats.volume = v; })));
  group(box, '', [setRow({ title: 'Vibrasiyanı yoxla', chevron: false, run: () => Sys.vibrate() }), setRow({ title: 'Zəng melodiyası və digər səslər', out: true, run: () => A.open('sound') })]);
} };
function setRinger(mode) {
  if (mode === 'silent' && !sys.dndAccess) { Sys.requestDnd(); return; }
  if (!Sys.setRinger(mode)) Sys.requestDnd();
  refreshSys(); redraw();
}

PAGES.focus = { title: 'Narahat etməyin', icon: 'moon', render(box) {
  if (!sys.dndAccess) group(box, '', [setRow({ title: 'İcazə verin', note: 'S Phone-un bu rejimi açıb bağlaya bilməsi üçün', out: true, run: () => Sys.requestDnd() })]);
  else group(box, '', [flip('Narahat etməyin', sys.dnd, (v) => { Sys.setDnd(v); refreshSys(); sys.dnd = v; redraw(false); })]);
  group(box, '', [link('Kimlər keçə bilər və cədvəl', 'dnd')]);
} };

PAGES.general = { title: 'Ümumi', icon: 'general', render(box) {
  group(box, '', [nav('Telefon haqqında', 'about'), link('Sistem yeniləməsi', 'update')]);
  group(box, '', [
    link('Dil', 'locale', { value: sys.language }),
    link('Tarix və vaxt', 'date', { value: sys.timezone }),
    info('Saat formatı', sys.clock24 ? '24 saat' : '12 saat'),
    link('Klaviatura', 'keyboard')
  ]);
  group(box, '', [link('Əlçatanlıq', 'accessibility'), link('Mətn ölçüsü', 'textsize'), link('Standart tətbiqlər', 'defaultApps')]);
  group(box, '', [link('Ehtiyat nüsxə və sıfırlama', 'privacy'), link('Tərtibatçı ayarları', 'developer')]);
} };

PAGES.screen = { title: 'Ekran və parlaqlıq', icon: 'display', render(box) {
  const locked = writeGate(box);
  if (!locked) {
    const g = group(box, '', []);
    g.appendChild(slider('brightness', 'Parlaqlıq', sys.brightness, (v) => {
      Sys.setBrightness(v); sys.brightness = Math.max(1, v); sys.autoBrightness = false;
      const auto = box.querySelector('[role=switch] .switch'); if (auto) auto.classList.remove('on');
    }, { min: 1 }));
    g.appendChild(flip('Avtomatik parlaqlıq', sys.autoBrightness, (v) => { Sys.setAutoBrightness(v); refreshSys(); redraw(false); }));
    box.appendChild(el('div', 'caption', 'Ekran nə vaxt sönsün'));
    box.appendChild(segments([[30000, '30 san'], [60000, '1 dəq'], [120000, '2 dəq'], [300000, '5 dəq'], [600000, '10 dəq']], sys.timeout, (v) => { Sys.setTimeout(v); refreshSys(); redraw(false); }));
    group(box, '', [flip('Avtomatik fırlanma', sys.rotate, (v) => { Sys.setRotate(v); refreshSys(); redraw(false); })]);
  }
  const edge = group(box, 'Əyri ekran', []);
  edge.appendChild(slider('edge', 'Kənardan boşluq', prefs.edge, (v) => { prefs.edge = v; savePrefs(); applyPrefs(); }, { max: 24, unit: ' dp' }));
  note(box, 'Kənarları əyilən ekranda ikonlar və düymələr əyriliyə düşməsin deyə boşluğu artırın.');
  group(box, 'Jestlər', [link('Telefonun hər yerində jestlər', 'gestures', { note: 'Android-in tam ekran jestlərini seçin: digər tətbiqlərdən də aşağıdan sürüşdürüb çıxacaqsınız' })]);
  group(box, '', [nav('Oxu rejimi', 'reading', { value: reading.on ? 'Açıq' : 'Bağlı' }), link('Yeniləmə tezliyi və digər ekran ayarları', 'textsize')]);
} };

PAGES.home = { title: 'Əsas ekran və ikonlar', icon: 'grid', render(box) {
  const preview = el('div', 'preview');
  apps.filter((a) => a.id !== ENERGY).slice(0, 3).concat(apps.filter((a) => a.id === ENERGY)).forEach((a) => { const i = el('div', 'icon'); setIcon(i, a); preview.appendChild(i); });
  box.appendChild(preview);
  group(box, '', [flip('S Phone-un öz tətbiqləri', prefs.apps, setOwnApps, { note: 'Telefon, Kamera, Qalereya, Musiqi və s. Telefonun əvvəlki tətbiqləri “Tətbiqlər” siyahısında qalır' })]);
  box.appendChild(el('div', 'caption', 'İkon üslubu'));
  box.appendChild(segments([['3d', 'S Phone 3D'], ['own', 'Tətbiqin öz ikonu']], prefs.style, (v) => change('style', v)));
  group(box, '', [flip('Google ikonları dəyişməsin', prefs.google, (v) => change('google', v), { note: 'Google lisenziyalı telefonlarda Play Store və digər Google ikonları orijinal qalmalıdır' })]);
  box.appendChild(el('div', 'caption', 'Sütun sayı'));
  box.appendChild(segments([[4, '4 sütun'], [5, '5 sütun']], prefs.cols, (v) => change('cols', v)));
  box.appendChild(el('div', 'caption', 'İkon ölçüsü'));
  box.appendChild(segments([[54, 'Kiçik'], [62, 'Orta'], [68, 'Böyük']], prefs.size, (v) => change('size', v)));
  group(box, '', [flip('İkonların adı görünsün', prefs.labels, (v) => change('labels', v)), flip('RAM, yaddaş və batareya vidjetləri', prefs.widgets, (v) => change('widgets', v))]);
  group(box, '', [
    setRow({ title: 'Əsas ekran tətbiqi', value: stats.isHome ? 'S Phone OS' : 'Seçin', run: () => stats.isHome ? A.open('home') : A.requestHome() }),
    setRow({ title: 'Dok və sıralamanı ilkin vəziyyətə qaytar', chevron: false, run: () => { A.haptic(); front = DEFAULT_FRONT(); dock = defaultDock(); save('dock', dock); save('front', front); renderDock(); renderPages(); toast('Əsas ekran ilkin vəziyyətə qaytarıldı'); } })
  ]);
  note(box, 'Tətbiqi doka əlavə etmək və ya əvvələ gətirmək üçün ikonunu basıb saxlayın.');
} };
const DEFAULT_FRONT = () => ['gallery', 'music', 'contacts', 'clock', 'calendar', 'calculator', 'notes', 'files'].map((k) => 'sphone/' + k).concat(ENERGY);
function setOwnApps(on) {
  prefs.apps = on; savePrefs(); appsKey = ''; refreshApps();
  front = DEFAULT_FRONT(); dock = []; dock = defaultDock(); save('dock', dock); save('front', front);
  renderDock(); renderPages(); redraw(false);
}
function change(key, value) { prefs[key] = value; savePrefs(); applyPrefs(); renderDock(); renderPages(); redraw(false); }

PAGES.wall = { title: 'Divar kağızı və rəng', icon: 'image', render(box) {
  const list = el('div', 'walls');
  WALLS.forEach((w, i) => {
    const b = el('button', 'wp' + (prefs.wall === i ? ' sel' : ''));
    const art = el('span'); art.style.background = wallCss(w);
    b.append(art, el('small', '', w.name)); b.setAttribute('aria-pressed', String(prefs.wall === i));
    b.onclick = () => { A.haptic(); prefs.wall = i; savePrefs(); applyPrefs(); redraw(false); };
    list.appendChild(b);
  });
  box.appendChild(list);
  box.appendChild(el('div', 'caption', 'Telefona da qoy'));
  box.appendChild(segments([['lock', 'Kilid ekranı'], ['both', 'Hər ikisi']], '', (target) => { toast('Divar kağızı hazırlanır…'); Sys.setWallpaper(wallImage(WALLS[prefs.wall]), target); }));
  note(box, 'Kilid ekranı Android-ə məxsusdur, amma S Phone divar kağızı ilə eyni görünüşdə olur.');

  box.appendChild(el('div', 'caption', 'Menyu və düymə rəngi'));
  const colors = el('div', 'group pad');
  colors.innerHTML = swatches() + `<div class="label"><span>Öz rənginiz</span></div><input id="hue" class="hue" type="range" min="0" max="359" value="${accent.hue}" aria-label="Öz rənginiz">`;
  box.appendChild(colors);
  bindSwatches(colors, () => { applyPrefs(); redraw(false); });
  colors.querySelector('#hue').oninput = (e) => { const h = +e.target.value; setAccent(hsl(h, .68, .39), hsl(h, .78, .17), h); applyPrefs(); colors.querySelectorAll('.sw').forEach((w) => w.classList.remove('sel')); };
} };

PAGES.menu = { title: 'Menyu', icon: 'menu', render(box) {
  note(box, `Menyu aşağıdan yuxarı sürüşdürəndə açılır. Düymələri seçin: ən çoxu ${MAX_TILES}.`);
  group(box, `Seçilib: ${prefs.tiles.length}`, Object.keys(TILES).map((key) => {
    const on = prefs.tiles.includes(key);
    return setRow({ icon: TILES[key].glyph || TILES[key].icon, title: TILES[key].label || TILES[key].name, check: on, run: () => {
      A.haptic();
      if (on) prefs.tiles = prefs.tiles.filter((k) => k !== key);
      else if (prefs.tiles.length < MAX_TILES) prefs.tiles = prefs.tiles.concat(key);
      else { toast(`Menyuda ən çoxu ${MAX_TILES} düymə yerləşir`); return; }
      savePrefs(); redraw(false);
    } });
  }));
  group(box, '', [setRow({ title: 'İlkin düymələri qaytar', chevron: false, run: () => { prefs.tiles = DEFAULTS.tiles.slice(); savePrefs(); redraw(false); } })]);
} };

PAGES.reading = { title: 'Oxu rejimi', icon: 'book', render(box) {
  const g = group(box, '', [flip('Oxu rejimi', reading.on, (v) => { reading.on = v; applyReading(); redraw(false); }, { note: 'Ekran isti sarı rəngə çalır, göz az yorulur' })]);
  g.appendChild(slider('warmRange', 'Sarılıq', reading.level, (v) => { reading.level = v; applyReading(); }, { min: 10 }));
  const all = A.canOverlay();
  g.appendChild(setRow({ title: 'Bütün tətbiqlərdə işləsin', note: all ? 'İcazə verilib' : 'Hazırda yalnız S Phone OS daxilində. İcazə vermək üçün toxunun', value: all ? '✓' : '', out: !all, run: () => A.requestOverlay() }));
  if (!all) { note(box, RESTRICTED); group(box, '', [setRow({ title: 'S Phone OS tətbiq məlumatı', out: true, run: () => A.open('appinfo') })]); }
} };

PAGES.battery = { title: 'Batareya', icon: 'battery', render(box) {
  const s = stats;
  const head = el('div', 'group score');
  head.innerHTML = ring(s.battery || 0, batteryColor(s.battery || 0), 150) + `<strong>${s.charging ? '⚡ Enerji yığır' : 'Batareya ilə işləyir'}</strong>`;
  box.appendChild(head);
  group(box, '', [
    info('Temperatur', `${(s.temperature || 0).toFixed(1)} °C`), info('Gərginlik', `${((s.voltage || 0) / 1000).toFixed(2)} V`),
    info('Sağlamlıq', { 2: 'Yaxşı', 3: 'Həddindən isti', 4: 'Xarab', 5: 'Yüksək gərginlik', 7: 'Soyuq' }[s.health] || 'Məlum deyil'),
    link('Enerjiyə qənaət rejimi', 'batterysaver', { value: onOff(sys.powerSave) })
  ]);
  const auto = A.canOverlay();
  group(box, 'Enerji və şarj ekranı', [
    setRow({ icon: 'battery', title: 'Enerji', note: 'Görünüş, xəbərdarlıqlar və şarj tarixçəsi', run: () => A.openEnergy() }),
    setRow({ icon: 'display', title: 'Şarj ekranına bax', run: () => A.previewCharge() }),
    setRow({ icon: 'open', title: 'Şarja qoşanda özü açılsın', note: auto ? 'İcazə verilib' : 'İcazə vermək üçün toxunun', value: auto ? '✓' : '', out: !auto, run: () => A.requestOverlay() })
  ]);
  group(box, '', [setRow({ title: 'Tətbiqlərin enerji sərfi', out: true, run: () => A.open('battery') })]);
} };

PAGES.storage = { title: 'Yaddaş', icon: 'disk', render(box) {
  const s = stats;
  const card = (caption, used, total, unit) => {
    box.appendChild(el('div', 'caption', caption));
    const g = el('div', 'group pad');
    g.innerHTML = `<div class="big">${gb(used, unit)} GB<em>/ ${gb(total, unit)} GB dolu</em></div><div class="bar"><i style="width:${percent(used, total)}%"></i></div><div class="label"><span>${gb(total - used, unit)} GB boş</span><span>${percent(used, total)}%</span></div>`;
    box.appendChild(g);
  };
  card('Daxili yaddaş', s.diskTotal - s.diskFree, s.diskTotal, DISK);
  card('Operativ yaddaş (RAM)', s.ramTotal - s.ramFree, s.ramTotal, RAM);
  group(box, '', [
    setRow({ title: 'Faylları və yaddaşı idarə et', out: true, run: () => A.open('storage') }),
    setRow({ title: 'İstifadə etmədiyiniz tətbiqlər', run: openSmart })
  ]);
} };

PAGES.apps = { title: 'Tətbiqlər', icon: 'apps', render(box) {
  group(box, '', [link('Standart tətbiqlər', 'defaultApps'), link('Sistem tətbiqləri daxil bütün siyahı', 'allApps')]);
  group(box, 'Tətbiqin icazələri, yaddaşı və silinməsi', apps.filter((a) => !a.id.startsWith('sphone/')).map((a) => {
    const row = setRow({ title: a.name, out: true, run: () => A.appInfo(a.id) });
    const holder = el('div', 'chip appchip'), icon = el('div', 'icon'); holder.appendChild(icon); row.prepend(holder); setIcon(icon, a);
    return row;
  }));
} };

PAGES.privacy = { title: 'Məxfilik və təhlükəsizlik', icon: 'privacy', render(box) {
  group(box, '', [
    link('Ekran kilidi', 'security', { value: sys.secure ? 'Qurulub' : 'Qurulmayıb' }),
    link('Barmaq izi və üz', 'biometric')
  ]);
  group(box, '', [setRow({ title: 'İcazələr meneceri', out: true, run: () => A.open('privacy') }), nav('Məkan', 'location', { value: onOff(sys.location) }), link('Təhlükəsizlik ayarları', 'security')]);
  note(box, 'S Phone OS-un internet icazəsi yoxdur: topladığı heç bir məlumat telefondan kənara çıxmır.');
} };

PAGES.location = { title: 'Məkan', icon: 'location', render(box) {
  group(box, '', [info('Vəziyyət', onOff(sys.location))]);
  group(box, '', [setRow({ title: 'Məkanı aç və ya bağla', out: true, run: () => A.open('location') })]);
} };

PAGES.about = { title: 'Telefon haqqında', icon: 'device', render(box) {
  const s = stats;
  const hero = el('div', 'group about');
  hero.innerHTML = `<div class="mark">S</div><strong>S Phone OS ${VERSION}</strong><small>Android ${s.android} üzərində</small>`;
  box.appendChild(hero);
  const name = el('input', 'find'); name.id = 'owner'; name.type = 'text'; name.maxLength = 30; name.placeholder = 'Telefonun adı'; name.value = load('owner', ''); name.setAttribute('aria-label', 'Telefonun adı');
  name.oninput = () => save('owner', name.value.trim());
  box.appendChild(el('div', 'caption', 'Telefonun adı')); box.appendChild(name);
  group(box, 'Cihaz', [
    info('Model', `${s.manufacturer} ${s.model}`), info('Prosessor', `${s.chip} · ${s.cores} nüvə`), info('Arxitektura', s.abi),
    info('Operativ yaddaş', gbText(s.ramTotal, RAM)), info('Daxili yaddaş', gbText(s.diskTotal, DISK)),
    info('Ekran', `${s.screenWidth} × ${s.screenHeight} · ${s.refresh} Hz`), info('Sensorlar', s.sensors)
  ]);
  group(box, 'Proqram', [
    info('Android', `${s.android} (API ${s.sdk})`), info('Təhlükəsizlik yeniləməsi', s.patch || '—'), info('Açıq qalma müddəti', uptime(s.uptime))
  ]);
  group(box, '', [link('Sistem yeniləməsi', 'update'), setRow({ title: 'Hüquqi məlumat və IMEI', out: true, run: () => A.open('about') })]);
} };

// Axtarış siyahısı: "görünən ad|əlavə sözlər", səhifə
const INDEX = [
  ['Wi‑Fi|internet wifi şəbəkə ip', 'wifi'], ['Mobil nöqtə|hotspot paylaşım', 'wifi'], ['Bluetooth|qulaqlıq cihaz', 'bluetooth'],
  ['Mobil şəbəkə|operator sim data rouminq lte 5g', 'mobile'], ['NFC|ödəniş', 'nfc'], ['Bildirişlər', 'notify'],
  ['Səs səviyyəsi|zəng musiqi zəngli saat melodiya', 'sound'], ['Vibrasiya|səssiz', 'sound'], ['Narahat etməyin|fokus', 'focus'],
  ['Dil|klaviatura tarix vaxt saat əlçatanlıq mətn ölçüsü', 'general'], ['Sistem yeniləməsi|sıfırlama ehtiyat tərtibatçı', 'general'],
  ['Parlaqlıq|ekran sönmə fırlanma əyri kənar', 'screen'], ['Jestlər|çıxış xətt geri sürüşdürmə naviqasiya', 'screen'], ['İkonlar|əsas ekran sütun vidjet dok play google', 'home'],
  ['Divar kağızı|rəng kilid ekranı mövzu', 'wall'], ['Menyu düymələri|idarə mərkəzi', 'menu'], ['Oxu rejimi|sarı göz gecə', 'reading'],
  ['Batareya|enerji şarj temperatur qənaət', 'battery'], ['Yaddaş|ram boş yer', 'storage'], ['Tətbiqlər|silmək icazə standart', 'apps'],
  ['Məxfilik|təhlükəsizlik ekran kilidi barmaq izi', 'privacy'], ['Məkan|gps', 'location'], ['Telefon haqqında|model android prosessor ad', 'about']
];

/* ---------- Səhifələr arasında hərəkət ---------- */
function renderSettings() {
  const box = $('settings'), id = pageStack[pageStack.length - 1], page = PAGES[id];
  box.textContent = ''; box.dataset.page = id;
  const head = el('div', 'head');
  if (pageStack.length > 1) {
    const back = el('button', 'back', '‹ ' + PAGES[pageStack[pageStack.length - 2]].title);
    back.id = 'back'; back.onclick = goBack; box.appendChild(back);
  }
  head.appendChild(el('h1', '', page.title));
  const close = el('button', 'close glass', 'Bağla'); close.setAttribute('data-close', ''); head.appendChild(close);
  box.appendChild(head);
  page.render(box);
}
// Dəyər dəyişəndə səhifə yerindən tərpənmədən yenidən çəkilir
function redraw(fresh = true) {
  if (fresh) refreshSys();
  const box = $('settings'), top = box.scrollTop; renderSettings(); box.scrollTop = top;
}
let rootScroll = [];
function go(page) {
  A.haptic(); rootScroll.push($('settings').scrollTop); pageStack.push(page); refreshSys(); renderSettings();
  const box = $('settings'); box.scrollTop = 0; box.classList.remove('enter'); void box.offsetWidth; box.classList.add('enter');
}
function goBack() {
  if (pageStack.length < 2) return false;
  if (document.activeElement) document.activeElement.blur();
  pageStack.pop(); refreshStats(); refreshSys(); renderSettings(); $('settings').scrollTop = rootScroll.pop() || 0;
  return true;
}
function openSettings(page) {
  closeAll(); refreshStats(); refreshSys();
  pageStack = typeof page === 'string' ? ['root', page] : ['root']; rootScroll = [];
  renderSettings(); $('settings').scrollTop = 0; $('settings').classList.add('open'); $('status').classList.add('solid');
}
