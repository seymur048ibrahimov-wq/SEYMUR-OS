'use strict';
/*
 * S Phone 3D ikon dəsti. Hər ikon S Phone üçün ayrıca çəkilib: öz rəngi, öz materialı, öz forması var.
 * Həcm üç qatla yaranır: plitənin yan divarı, üz səthi və üstündə qalxan fiqur (yan divar + üz + parıltı).
 * Bütün ölçülər 100 x 100 sahəsindədir.
 */

const gradients = new Map();
// Eyni rəng cütü üçün bir qradiyent yaradılır və səhifədəki ümumi <defs> siyahısına yazılır
function grad(a, b, dir = 'v') {
  const id = 'g' + dir + (a + b).replace(/[^0-9a-f]/gi, '');
  if (!gradients.has(id)) {
    const xy = dir === 'v' ? 'x1="0" y1="0" x2="0" y2="1"' : dir === 'h' ? 'x1="0" y1="0" x2="1" y2="0"' : 'x1="0" y1="0" x2="1" y2="1"';
    const node = dir === 'r'
      ? `<radialGradient id="${id}" cx=".34" cy=".28" r=".8"><stop stop-color="${a}"/><stop offset="1" stop-color="${b}"/></radialGradient>`
      : `<linearGradient id="${id}" ${xy}><stop stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient>`;
    gradients.set(id, node);
    const defs = document.getElementById('defs3d');
    if (defs) defs.insertAdjacentHTML('beforeend', node);
  }
  return `url(#${id})`;
}

// Fiqurun həcmi: aşağıya doğru yan divar, sonra üz səthi
function solid(shape, face, side, depth = 4) {
  let out = '';
  for (let i = depth; i > 0; i -= 1) out += `<g transform="translate(0 ${i})" fill="${side}">${shape}</g>`;
  return out + `<g fill="${face}">${shape}</g>`;
}
const shadow = (cx, cy, rx, ry = rx / 3.4) => `<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" fill="${shadeFill()}"/>`;
function shadeFill() {
  const id = 'gshade';
  if (!gradients.has(id)) {
    const node = `<radialGradient id="${id}"><stop stop-color="#04100b" stop-opacity=".42"/><stop offset="1" stop-color="#04100b" stop-opacity="0"/></radialGradient>`;
    gradients.set(id, node);
    const defs = document.getElementById('defs3d');
    if (defs) defs.insertAdjacentHTML('beforeend', node);
  }
  return `url(#${id})`;
}
function fade(from, to) {
  const id = 'gf' + String(from).replace('.', '') + String(to).replace('.', '');
  if (!gradients.has(id)) {
    const node = `<linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1"><stop stop-color="#fff" stop-opacity="${from}"/><stop offset="1" stop-color="#fff" stop-opacity="${to}"/></linearGradient>`;
    gradients.set(id, node);
    const defs = document.getElementById('defs3d');
    if (defs) defs.insertAdjacentHTML('beforeend', node);
  }
  return `url(#${id})`;
}

// Plitə: yan divar, üz, üst parıltı və incə kənar işığı
function tile(top, bottom, edge, art, radius = 27) {
  return `<svg viewBox="0 0 100 100" aria-hidden="true">
<rect x="3" y="8" width="94" height="90" rx="${radius}" fill="${edge}"/>
<rect x="3" y="2" width="94" height="91" rx="${radius}" fill="${grad(top, bottom, 'd')}"/>
<path d="M${3 + radius} 4H${97 - radius}C${97 - radius / 3} 4 95 ${4 + radius / 3} 95 ${2 + radius}V40C70 52 34 52 5 40V${2 + radius}C5 ${4 + radius / 3} ${3 + radius / 3} 4 ${3 + radius} 4Z" fill="${fade(0.34, 0.02)}"/>
${art}
<rect x="4" y="3" width="92" height="89" rx="${radius - 1}" fill="none" stroke="${fade(0.85, 0.12)}" stroke-width="1.5"/></svg>`;
}

const txt = (x, y, size, fill, value, weight = 700) => `<text x="${x}" y="${y}" text-anchor="middle" font-family="sans-serif" font-size="${size}" font-weight="${weight}" fill="${fill}">${value}</text>`;

function gearPath(cx, cy, outer, inner, teeth) {
  const step = Math.PI * 2 / teeth, pts = [];
  for (let i = 0; i < teeth; i += 1) {
    [[inner, 0], [outer, 0.16], [outer, 0.46], [inner, 0.62]].forEach(([r, f]) => {
      const a = i * step + f * step;
      pts.push((cx + r * Math.cos(a)).toFixed(1) + ' ' + (cy + r * Math.sin(a)).toFixed(1));
    });
  }
  return `M${pts.join('L')}Z`;
}
function gear(cx, cy, outer, teeth, face, side, hub) {
  return solid(`<path d="${gearPath(cx, cy, outer, outer * 0.76, teeth)}" stroke-linejoin="round"/>`, face, side, 4)
    + `<circle cx="${cx}" cy="${cy}" r="${outer * 0.4}" fill="${side}"/><circle cx="${cx}" cy="${cy + 1.4}" r="${outer * 0.32}" fill="${hub}"/>`;
}

// Saat əqrəbləri canlıdır: tick() onları hər dəqiqə yeniləyir
function clockAngles(now = new Date()) {
  const m = now.getMinutes();
  return { h: (now.getHours() % 12) * 30 + m / 2, m: m * 6 };
}
// Batareya rəngi: az (20%-ə qədər) qırmızı, orta sarı, 80%-dən yuxarı yaşıl
const BATTERY = { low: ['#ff8a80', '#e5261c'], mid: ['#ffe45c', '#f2ae00'], high: ['#6bf29a', '#17a84c'] };
const batteryPair = (level) => BATTERY[level >= 80 ? 'high' : level > 20 ? 'mid' : 'low'];
const batteryColor = (level) => level >= 80 ? '#2fd266' : level > 20 ? '#ffc400' : '#ff3b30';
// Telefonun hazırkı enerjisi; status yenilənəndə dəyişir
const power = { level: 100, charging: false };

const WEEKDAYS = ['Bazar', 'B. ertəsi', 'Ç. axşamı', 'Çərşənbə', 'C. axşamı', 'Cümə', 'Şənbə'];

const ART = {
  phone: () => tile('#5ff0b0', '#0e8f5e', '#075c3d', shadow(52, 80, 28)
    + `<g transform="translate(17 11) scale(1.12)">${solid('<path d="M12 6c3-1.5 6.2-.3 7.6 2.6l5 11.2c1.1 2.4.4 4.7-1.6 6.200l-4.400 3.400c3.800 7.8 9.900 13.900 17.7 17.700l3.4-4.4c1.500-2 3.800-2.700 6.2-1.6l11.2 5c2.900 1.4 4.1 4.600 2.6 7.6-2.300 4.700-6.600 7.5-11.800 6.9C26.500 58 6 37.500 3.400 16.100 2.8 10.900 7.3 8.300 12 6z" transform="translate(2 -2) scale(.94)"/>', grad('#ffffff', '#d3f6e6'), '#0a7b52', 5)}</g>`
    + `<g fill="none" stroke="#fff" stroke-width="4" stroke-linecap="round"><path d="M58 28a14 14 0 0 1 14 14" opacity=".85"/><path d="M60 15a26 26 0 0 1 25 25" opacity=".5"/></g>`),

  messages: () => tile('#ffffff', '#cfeee0', '#8cc4ac', shadow(52, 81, 32)
    + solid('<path d="M46 17h26a14 14 0 0 1 14 14v6a14 14 0 0 1-10 13.4V61L63 51H46a14 14 0 0 1-14-14v-6a14 14 0 0 1 14-14z"/>', grad('#8fb8ff', '#3f6fe0'), '#2a4fae', 4)
    + solid('<path d="M28 35h28a15 15 0 0 1 15 15v4a15 15 0 0 1-15 15H38L21 81l3-14.500A15 15 0 0 1 13 54v-4a15 15 0 0 1 15-15z"/>', grad('#52e6a4', '#119a68'), '#0b6a48', 5)
    + [28, 42, 56].map((x) => `<circle cx="${x}" cy="53.500" r="4.800" fill="#0b6a48" opacity=".45"/><circle cx="${x}" cy="52" r="4.600" fill="${grad('#ffffff', '#d8f5e8', 'r')}"/>`).join('')),

  camera: () => tile('#6d747c', '#1d2125', '#0b0d0f', shadow(50, 82, 34)
    + `<circle cx="50" cy="51" r="33" fill="#0b0d0f"/><circle cx="50" cy="47" r="33" fill="${grad('#f2f5f7', '#7c858d', 'd')}"/>
<circle cx="50" cy="47" r="27" fill="${grad('#32383e', '#0b0d0f', 'd')}"/><circle cx="50" cy="47" r="22" fill="none" stroke="#59626a" stroke-width="1.200" stroke-dasharray="2 2.600"/>
<circle cx="50" cy="47" r="18" fill="${grad('#7fd9ff', '#1a1050', 'r')}"/><circle cx="50" cy="47" r="8" fill="#060818"/><circle cx="54" cy="52" r="5" fill="#b46cff" opacity=".38"/>
<ellipse cx="42" cy="39" rx="7" ry="4.500" transform="rotate(-38 42 39)" fill="#fff" opacity=".8"/><circle cx="58" cy="54" r="2" fill="#fff" opacity=".6"/>
<circle cx="81" cy="18" r="6" fill="#0b0d0f"/><circle cx="81" cy="16.500" r="5.500" fill="${grad('#fff4c2', '#f0a21c', 'r')}"/>`),

  gallery: () => tile('#fdf8ff', '#e3d6f7', '#b3a0d6', shadow(51, 83, 34)
    + `<g transform="rotate(-16 42 46)">${solid('<rect x="18" y="19" width="50" height="46" rx="8"/>', grad('#ffd36e', '#ff8a3d'), '#c8601f', 3)}</g>`
    + `<g transform="rotate(12 56 46)">${solid('<rect x="31" y="20" width="50" height="46" rx="8"/>', grad('#ff8fc2', '#c0489b'), '#8a2d6e', 3)}</g>`
    + solid('<rect x="21" y="28" width="58" height="49" rx="9"/>', '#ffffff', '#b9adcf', 5)
    + `<rect x="26" y="33" width="48" height="39" rx="5" fill="${grad('#8fd8ff', '#e6f7ff')}"/><circle cx="62" cy="44" r="7" fill="${grad('#fff3a6', '#ffb21c', 'r')}"/>
<path d="M26 68l15-18 11 12 8-7 14 14v-1a4 4 0 0 1-4 4H30a4 4 0 0 1-4-4z" fill="${grad('#47c98a', '#15714c')}"/>`),

  clock: () => {
    const a = clockAngles();
    return tile('#39456b', '#10152a', '#070a16', shadow(50, 83, 34)
      + `<circle cx="50" cy="52" r="35" fill="#8a93ad"/><circle cx="50" cy="47" r="35" fill="${grad('#ffffff', '#c3cbe0', 'd')}"/><circle cx="50" cy="47" r="29" fill="${grad('#e7ebf6', '#ffffff')}"/>
<circle cx="50" cy="47" r="26" fill="none" stroke="#1a2038" stroke-width="3.600" stroke-dasharray="1.400 12.214" stroke-dashoffset=".700"/>
<g stroke-linecap="round"><path class="hh" d="M50 47V32" stroke="#141a30" stroke-width="5" transform="rotate(${a.h} 50 47)"/><path class="mh" d="M50 47V24" stroke="#141a30" stroke-width="3.400" transform="rotate(${a.m} 50 47)"/><path d="M50 55L50 23" stroke="#ff5a36" stroke-width="1.600" transform="rotate(138 50 47)"/></g>
<circle cx="50" cy="47" r="4" fill="#ff5a36"/><circle cx="50" cy="46" r="1.600" fill="#fff"/>`);
  },

  calendar: () => {
    const now = new Date();
    return tile('#ffffff', '#e4e8ee', '#aab3c0', shadow(50, 86, 34)
      + solid('<rect x="17" y="21" width="66" height="63" rx="12"/>', '#ffffff', '#c3cad6', 5)
      + `<path d="M17 33a12 12 0 0 1 12-12h42a12 12 0 0 1 12 12v8H17z" fill="${grad('#ff7a6b', '#d8342a')}"/>`
      + txt(50, 36.500, 11, '#fff', WEEKDAYS[now.getDay()]) + txt(50, 74.500, 34, '#b9c0cc', now.getDate()) + txt(50, 73, 34, '#1b2230', now.getDate())
      + [33, 67].map((x) => `<rect x="${x - 3.500}" y="12" width="7" height="18" rx="3.500" fill="#59616f"/><rect x="${x - 3.500}" y="11" width="7" height="16" rx="3.500" fill="${grad('#f5f7fa', '#8f98a8', 'h')}"/>`).join(''));
  },

  settings: () => tile('#eef2f5', '#a9b4bf', '#6f7a86', shadow(48, 80, 33)
    + gear(41, 42, 29, 9, grad('#77828f', '#252b33', 'd'), '#12161b', grad('#cdd6de', '#8c98a4'))
    + gear(69, 64, 19, 8, grad('#6ff0b8', '#0f8d5f', 'd'), '#075c3d', grad('#eafff5', '#a7e6cb'))),

  browser: () => tile('#7cc8ff', '#1747c4', '#0d2f86', shadow(50, 82, 32)
    + `<g transform="rotate(-24 50 49)"><path d="M8 49a42 14 0 0 1 84 0" fill="none" stroke="#ffd36e" stroke-width="4" stroke-linecap="round" opacity=".7"/></g>
<circle cx="50" cy="49" r="29" fill="${grad('#c8f4ff', '#1a5fd0', 'r')}"/>
<g fill="none" stroke="#fff" stroke-width="1.800" opacity=".75"><path d="M21 49h58M26 34q24 9 48 0M26 64q24-9 48 0M50 20v58"/><ellipse cx="50" cy="49" rx="15" ry="29"/></g>
<ellipse cx="39" cy="33" rx="11" ry="6" transform="rotate(-34 39 33)" fill="#fff" opacity=".55"/>
<g transform="rotate(-24 50 49)"><path d="M92 49a42 14 0 0 1-84 0" fill="none" stroke="${grad('#fff1c2', '#ffa928', 'h')}" stroke-width="5" stroke-linecap="round"/></g>
<circle cx="83" cy="26" r="7" fill="${grad('#fff6cf', '#f59a14', 'r')}"/>`),

  calculator: () => tile('#5a4f44', '#1c1813', '#0c0a07', [[18, 17, '+'], [52, 17, '−'], [18, 51, '×'], [52, 51, '=']].map(([x, y, s]) => {
    const hot = s === '=';
    return shadow(x + 15, y + 33, 18, 5) + solid(`<rect x="${x}" y="${y}" width="30" height="26" rx="8"/>`, hot ? grad('#ffb056', '#f06a0c') : grad('#fffaf0', '#dcd2c0'), hot ? '#a64506' : '#8d8372', 6) + txt(x + 15, y + 20, 23, hot ? '#fff' : '#3a3128', s, 600);
  }).join('')),

  files: () => tile('#fff6dd', '#f4d58f', '#c9a14e', shadow(50, 83, 34)
    + solid('<path d="M15 27a7 7 0 0 1 7-7h17l8 8h31a7 7 0 0 1 7 7v33H15z"/>', grad('#d99a2b', '#b3761a'), '#865510', 4)
    + `<g transform="rotate(-7 48 42)"><rect x="25" y="27" width="44" height="36" rx="4" fill="#fff"/><path d="M31 35h28M31 42h22" stroke="#9fb4c9" stroke-width="3" stroke-linecap="round"/></g>`
    + `<g transform="rotate(5 56 46)"><rect x="33" y="33" width="43" height="32" rx="4" fill="#eef6ff"/></g>`
    + solid('<path d="M12 47a7 7 0 0 1 7-7h62a7 7 0 0 1 7 7l-3 24a8 8 0 0 1-8 7H23a8 8 0 0 1-8-7z"/>', grad('#ffd45e', '#f2a516'), '#a96c06', 5)
    + `<rect x="38" y="53" width="24" height="7" rx="3.500" fill="#fff" opacity=".75"/>`),

  contacts: () => tile('#b79bff', '#4a2db8', '#2f1b7c', shadow(50, 83, 32)
    + solid('<path d="M20 77c1-18 13-27 30-27s29 9 30 27c0 3-3 5-6 5H26c-3 0-6-2-6-5z"/>', grad('#ffffff', '#cbbcff'), '#7a60d6', 4)
    + `<circle cx="50" cy="36" r="18" fill="#7a60d6"/><circle cx="50" cy="32" r="18" fill="${grad('#ffffff', '#c3b0ff', 'r')}"/><ellipse cx="44" cy="24" rx="7" ry="4" transform="rotate(-30 44 24)" fill="#fff"/>`),

  mail: () => tile('#6fe4f2', '#0b7898', '#064f66', shadow(50, 80, 36)
    + solid('<rect x="14" y="26" width="72" height="49" rx="9"/>', grad('#ffffff', '#dcecf4'), '#8fb5c6', 6)
    + `<path d="M17 72l25-23M83 72L58 49" stroke="#b4cfdc" stroke-width="2.400" stroke-linecap="round"/>
<path d="M16 29q2-3 7-3h54q5 0 7 3L55 54q-5 4-10 0z" fill="${grad('#ffffff', '#c7dfea')}" stroke="#9dc0d0" stroke-width="1.400"/>
<circle cx="50" cy="57" r="10" fill="#9c1f1a"/><circle cx="50" cy="55" r="9.500" fill="${grad('#ff8a7a', '#cf2b22', 'r')}"/><circle cx="50" cy="55" r="4" fill="none" stroke="#ffd0c9" stroke-width="1.800"/>`),

  music: () => tile('#ff9db0', '#c92458', '#85133a', shadow(46, 82, 34)
    + `<circle cx="44" cy="53" r="32" fill="#050505"/><circle cx="44" cy="49" r="32" fill="${grad('#4a4a52', '#0c0c10', 'd')}"/>
<g fill="none" stroke="#fff" stroke-opacity=".14" stroke-width="1"><circle cx="44" cy="49" r="27"/><circle cx="44" cy="49" r="22"/><circle cx="44" cy="49" r="17"/></g>
<path d="M44 49L18 33a31 31 0 0 1 15-14z" fill="#fff" opacity=".16"/><circle cx="44" cy="49" r="12" fill="${grad('#ffd36e', '#ff7a2f', 'd')}"/><circle cx="44" cy="49" r="3" fill="#1a1a1e"/>`
    + solid('<path d="M62 18l24-6v9l-17 4.500v27h-7z"/><ellipse cx="59" cy="53" rx="10" ry="8"/>', grad('#ffffff', '#ffd9e2'), '#9c1846', 4)),

  maps: () => tile('#d9f7b8', '#5aa54b', '#396e2f', shadow(50, 83, 36)
    + solid('<path d="M13 43l24-9 26 9 24-9v36l-24 9-26-9-24 9z"/>', '#f4efdc', '#a99c78', 5)
    + `<path d="M37 34l26 9v36l-26-9z" fill="#dcd4b8"/><path d="M13 62l24-8 26 14 24-10" fill="none" stroke="#ffb238" stroke-width="4.500" stroke-linejoin="round"/><path d="M22 41l8 30M70 40l-5 36" stroke="#8cc7ee" stroke-width="3.200"/>`
    + shadow(52, 62, 13, 4) + solid('<path d="M52 10c-11 0-19 8.500-19 19 0 13 19 31 19 31s19-18 19-31c0-10.500-8-19-19-19z"/>', grad('#ff7d6e', '#d52f24'), '#8c1b14', 4)
    + `<circle cx="52" cy="29" r="8" fill="#8c1b14"/><circle cx="52" cy="28" r="7" fill="${grad('#ffffff', '#ffe0dc', 'r')}"/>`),

  notes: () => tile('#ffe97a', '#efab00', '#a97700', shadow(48, 85, 32)
    + solid('<rect x="19" y="20" width="53" height="62" rx="8"/>', grad('#ffffff', '#f6f1e2'), '#bfae7c', 5)
    + `<path d="M29 39h33M29 50h33M29 61h20" stroke="#b9c6d6" stroke-width="3.400" stroke-linecap="round"/>`
    + [28, 40, 52, 64].map((x) => `<rect x="${x - 2.500}" y="13" width="5" height="14" rx="2.500" fill="${grad('#f1f3f5', '#6e747c', 'h')}"/>`).join('')
    + `<g transform="rotate(40 68 54)">${solid('<path d="M62 20h13v50l-6.500 13-6.500-13z"/>', grad('#4fa8ff', '#1c63c9', 'h'), '#123f82', 4)}<path d="M62 70h13l-6.500 13z" fill="#f0cfa0"/><path d="M66 78.500h5.200l-2.700 5.500z" fill="#33291f"/><rect x="62" y="18" width="13" height="9" rx="3" fill="#ff7f93"/></g>`),

  weather: () => tile('#a6e2ff', '#2574d0', '#154d94', shadow(50, 83, 34)
    + `<circle cx="63" cy="35" r="21" fill="#e07c07"/><circle cx="63" cy="32" r="21" fill="${grad('#fff7b0', '#ffa416', 'r')}"/>
<g stroke="#ffe27a" stroke-width="4" stroke-linecap="round"><path d="M63 5v1M86 14l-1 1M91 33h-1M39 14l1 1"/></g>`
    + solid('<path d="M30 76a17 17 0 0 1-2-33.900A21 21 0 0 1 68 47a14.500 14.500 0 0 1-1 29z"/>', grad('#ffffff', '#cfe6fa'), '#7ea9d4', 6)
    + `<ellipse cx="38" cy="48" rx="11" ry="6" transform="rotate(-24 38 48)" fill="#fff"/>`),

  video: () => tile('#8a62b5', '#27103f', '#150724', shadow(50, 84, 34)
    + solid('<rect x="17" y="41" width="66" height="39" rx="9"/>', grad('#3b3f47', '#15171b'), '#05060a', 5)
    + `<g transform="rotate(-13 20 37)">${solid('<rect x="17" y="23" width="66" height="15" rx="4"/>', '#f5f6f8', '#8c929c', 4)}<path d="M27 23h10l-8 15H19zM47 23h10l-8 15H39zM67 23h10l-8 15H59z" fill="#17191d"/></g>`
    + `<circle cx="50" cy="60" r="13" fill="${grad('#ff8a7a', '#d02c3c', 'd')}"/><path d="M46 53.500c0-1.600 1.500-2.300 2.800-1.500l8.700 6c1.200.8 1.200 2.300 0 3.100l-8.700 6c-1.300.8-2.800.1-2.8-1.500z" fill="#fff"/>`),

  recorder: () => tile('#ff8577', '#ab1d18', '#6f0e0b', shadow(50, 86, 25)
    + `<path d="M26 46c0 15 10 25 24 25s24-10 24-25M50 71v12M37 83h26" fill="none" stroke="#6f0e0b" stroke-width="6" stroke-linecap="round" transform="translate(0 3)"/><path d="M26 46c0 15 10 25 24 25s24-10 24-25M50 71v12M37 83h26" fill="none" stroke="#fff" stroke-width="5.500" stroke-linecap="round"/>`
    + solid('<rect x="36" y="12" width="28" height="49" rx="14"/>', grad('#fbfcfd', '#8d949e', 'h'), '#555c66', 4)
    + `<path d="M39 25h22M37 33h26M37 41h26M39 49h22" stroke="#4d545e" stroke-width="2.200" stroke-linecap="round" opacity=".75"/><rect x="42" y="16" width="6" height="26" rx="3" fill="#fff" opacity=".75"/>`),

  energy: () => {
    const level = Math.max(0, Math.min(100, power.level)), [light, dark] = batteryPair(level), fill = Math.max(5, Math.round(55 * level / 100));
    return tile('#3a4640', '#0a100d', '#030504', shadow(50, 85, 28)
      + `<rect x="41" y="9" width="18" height="12" rx="4" fill="${grad('#e8edf0', '#7d878f', 'h')}"/>`
      + solid('<rect x="28" y="18" width="44" height="64" rx="13"/>', grad('#dfe7e3', '#8b9791', 'h'), '#414a45', 4)
      + `<rect x="33" y="22" width="34" height="55" rx="9" fill="#101714"/><rect x="33" y="${77 - fill}" width="34" height="${fill}" rx="${Math.min(9, fill / 2)}" fill="${grad(light, dark)}"/><rect x="36" y="25" width="7" height="49" rx="3.500" fill="#fff" opacity=".28"/>`
      + (power.charging
        ? solid('<path d="M55 27L36 54h12l-4 22 20-29H52z" stroke-linejoin="round"/>', grad('#ffffff', '#e6f0ea'), '#2c3a33', 3)
        : txt(50, 58.500, level > 99 ? 17 : 21, '#06100b', level) + txt(50, 57, level > 99 ? 17 : 21, '#fff', level)));
  },

  // S Phone-un öz mağaza ikonu: kəhrəba çanta və parıltı
  store: () => tile('#8f7dff', '#2d1b9c', '#190d63', shadow(50, 85, 34)
    + `<path d="M36 39v-7c0-9 6-16 14-16s14 7 14 16v7" fill="none" stroke="#a65a00" stroke-width="6.500" stroke-linecap="round" transform="translate(0 3)"/><path d="M36 39v-7c0-9 6-16 14-16s14 7 14 16v7" fill="none" stroke="${grad('#fff0b8', '#ffab1f', 'h')}" stroke-width="6" stroke-linecap="round"/>`
    + solid('<path d="M23 36h54l5 38a9 9 0 0 1-9 10H27a9 9 0 0 1-9-10z"/>', grad('#ffd566', '#ff8a14', 'd'), '#a65400', 5)
    + `<path d="M23 36h54l1 8H22z" fill="#fff" opacity=".28"/><circle cx="36" cy="43" r="3.400" fill="#8a4300"/><circle cx="64" cy="43" r="3.400" fill="#8a4300"/>`
    + solid('<path d="M50 47c2.2 9 5 11.8 14 14-9 2.2-11.800 5-14 14-2.2-9-5-11.8-14-14 9-2.2 11.800-5 14-14z"/>', '#ffffff', '#b96000', 3)),

  security: () => tile('#64d8c4', '#0a6a5c', '#05453b', shadow(50, 85, 28)
    + solid('<path d="M50 14l31 11v21c0 19-13 32-31 38-18-6-31-19-31-38V25z" stroke-linejoin="round"/>', grad('#ffffff', '#bfe9df', 'd'), '#35877a', 5)
    + `<path d="M50 23l22 8v15c0 14-9 24-22 29z" fill="#0e8775" opacity=".22"/><path d="M36 48l10 10 19-20" fill="none" stroke="#0c7a69" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>`),

  compass: () => tile('#43474f', '#101216', '#060709', shadow(50, 83, 34)
    + `<circle cx="50" cy="51" r="34" fill="#6c5316"/><circle cx="50" cy="47" r="34" fill="${grad('#ffe9a8', '#b8871f', 'd')}"/><circle cx="50" cy="47" r="28" fill="${grad('#ffffff', '#dfe4ea')}"/>
<g transform="rotate(38 50 47)"><path d="M50 22l8 25H42z" fill="${grad('#ff7a6b', '#c9241a')}"/><path d="M50 72l-8-25h16z" fill="${grad('#5b6472', '#1d222b')}"/></g><circle cx="50" cy="47" r="4.500" fill="#e8b93e"/>`),

  app: () => tile('#c8d0cc', '#68736e', '#46504b', [[20, 18, '#ffffff', '#dce5e0'], [53, 18, '#7cf0bd', '#17976a'], [20, 50, '#ffd36e', '#e08a12'], [53, 50, '#a9c1ff', '#4f6fd6']].map(([x, y, a, b]) =>
    shadow(x + 14, y + 33, 17, 5) + solid(`<rect x="${x}" y="${y}" width="27" height="26" rx="8"/>`, grad(a, b, 'd'), '#39433e', 5)).join(''))
};

/* ---------- Menyu və ayarlar üçün 3D düymə ikonları ---------- */
const GLYPHS = {
  wifi: '<path d="M3 9c5-5 13-5 18 0M6.500 12.800c3.200-3 7.800-3 11 0"/><path class="s" d="M12 20l-3.300-3.700c1.900-1.700 4.700-1.700 6.600 0z"/>',
  data: '<path d="M5 19v-3M10 19v-6M15 19V9M20 19V5" stroke-width="3"/>',
  bluetooth: '<path d="M7 7.500l10 9-5 4.500V3l5 4.500-10 9"/>',
  airplane: '<path class="s" d="M12 3c1 0 1.500 1 1.500 2v5l7 4v2l-7-2v4l2 2v1l-3.500-1-3.500 1v-1l2-2v-4l-7 2v-2l7-4V5c0-1 .5-2 1.500-2z"/>',
  nfc: '<path d="M6 8.500c2 2 2 5 0 7M10 6c3.500 3.500 3.500 8.500 0 12M14 3.500c5 5 5 12 0 17"/>',
  torch: '<path class="s" d="M8 3h8v4l-1.500 3v11h-5V10L8 7z"/>',
  display: '<circle class="s" cx="12" cy="12" r="4.200"/><path d="M12 2.500v2M12 19.500v2M2.500 12h2M19.500 12h2M5.300 5.300l1.400 1.400M17.300 17.300l1.400 1.400M5.300 18.700l1.400-1.400M17.300 6.700l1.400-1.400"/>',
  sound: '<path class="s" d="M4 9h4l5-4v14l-5-4H4z"/><path d="M16 9c1.500 1.500 1.500 4.500 0 6M19 6.500c3 3 3 8 0 11"/>',
  bell: '<path class="s" d="M12 3c-4 0-6 3-6 6.500V13l-2 3.500h16L18 13V9.500C18 6 16 3 12 3z"/><path d="M10 20c1 1.300 3 1.300 4 0"/>',
  vibrate: '<rect class="s" x="8" y="4" width="8" height="16" rx="2.500"/><path d="M4.500 8.500v7M19.500 8.500v7M1.800 10.500v3M22.200 10.500v3"/>',
  silent: '<path class="s" d="M12 3c-4 0-6 3-6 6.500V13l-2 3.500h16L18 13V9.500C18 6 16 3 12 3z"/><path d="M3.500 3.500l17 17"/>',
  moon: '<path class="s" d="M20 14.500A8.500 8.500 0 0 1 9.500 4a8.500 8.500 0 1 0 10.500 10.500z"/>',
  rotate: '<rect x="8.500" y="8.500" width="7" height="7" rx="1.500"/><path d="M4 10a8.500 8.500 0 0 1 14.500-4M20 14a8.500 8.500 0 0 1-14.500 4M18.800 2.500V6.300H15M5.200 21.500v-3.800H9"/>',
  battery: '<rect x="2.500" y="7" width="17" height="10" rx="3"/><rect class="s" x="5" y="9.500" width="9" height="5" rx="1.500"/><path d="M22 10.500v3"/>',
  leaf: '<path class="s" d="M20 4c-9 0-15 4-15 11 0 2 1 3.500 2 4.500C9 14 12 11 16 9c-3 3-6 7-7 11.500 7 .5 11-5 11-16.500z"/>',
  camera: '<path d="M3.500 8H7l2-3h6l2 3h3.500v11.500h-17z"/><circle class="s" cx="12" cy="13.300" r="3.600"/>',
  calculator: '<rect x="5" y="3" width="14" height="18" rx="3"/><path d="M8.500 7.500h7"/><path d="M8.800 12.500h.1M12 12.500h.1M15.200 12.500h.1M8.800 16.500h.1M12 16.500h.1M15.200 16.500h.1" stroke-width="2.600"/>',
  alarm: '<circle cx="12" cy="13" r="7.500"/><path d="M12 9v4l3 2M3.500 6.500L7 3.500M20.500 6.500L17 3.500"/>',
  settings: '<path d="M4 7h16M4 17h16"/><circle class="s" cx="15" cy="7" r="3"/><circle class="s" cx="9" cy="17" r="3"/>',
  apps: '<rect class="s" x="4" y="4" width="7" height="7" rx="2.200"/><rect class="s" x="13" y="4" width="7" height="7" rx="2.200"/><rect class="s" x="4" y="13" width="7" height="7" rx="2.200"/><rect x="13.800" y="13.800" width="5.400" height="5.400" rx="1.600"/>',
  privacy: '<path d="M12 3l8 3v5c0 5-3.500 8.500-8 10-4.500-1.500-8-5-8-10V6zM8.800 12l2.200 2.200 4.200-4.400"/>',
  lock: '<rect class="s" x="5" y="10" width="14" height="11" rx="3"/><path d="M8 10V7.500a4 4 0 0 1 8 0V10"/>',
  home: '<path d="M3.500 11.500L12 4l8.500 7.500M5.500 10.500V20h13v-9.500"/><path class="s" d="M10 20v-5h4v5z"/>',
  grid: '<path d="M5 5h.1M12 5h.1M19 5h.1M5 12h.1M12 12h.1M19 12h.1M5 19h.1M12 19h.1M19 19h.1" stroke-width="3.600"/>',
  image: '<rect x="3.500" y="4.500" width="17" height="15" rx="3.500"/><circle class="s" cx="9" cy="9.500" r="1.800"/><path class="s" d="M5 18l5.500-6 4 4 2-2 3 4z"/>',
  menu: '<rect class="s" x="4" y="3.500" width="7" height="9" rx="2.500"/><rect class="s" x="13" y="3.500" width="7" height="5" rx="2"/><rect class="s" x="13" y="10.500" width="7" height="10" rx="2.500"/><rect class="s" x="4" y="14.500" width="7" height="6" rx="2"/>',
  book: '<path d="M3 5c3-1.500 6-1.500 9 .5 3-2 6-2 9-.5v13c-3-1.500-6-1.500-9 .5-3-2-6-2-9-.5zM12 5.500v13"/>',
  smart: '<path class="s" d="M10 3l1.800 5.200L17 10l-5.200 1.800L10 17l-1.800-5.200L3 10l5.200-1.800z"/><path class="s" d="M18 14l.9 2.600 2.600.9-2.600.9L18 21l-.9-2.600-2.600-.9 2.600-.9z"/>',
  disk: '<ellipse cx="12" cy="6" rx="7.500" ry="3"/><path d="M4.500 6v12c0 4 15 4 15 0V6M4.500 12c0 4 15 4 15 0"/>',
  ram: '<rect x="6.500" y="6.500" width="11" height="11" rx="2.500"/><path d="M9.500 3v3M14.500 3v3M9.500 18v3M14.500 18v3M3 9.500h3M3 14.500h3M18 9.500h3M18 14.500h3"/>',
  device: '<rect x="6.500" y="3" width="11" height="18" rx="3"/><path d="M10.500 18h3"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5.500M12 7.500v.1"/>',
  location: '<path d="M12 3c-4 0-7 3-7 7 0 5 7 11 7 11s7-6 7-11c0-4-3-7-7-7z"/><circle class="s" cx="12" cy="10" r="2.600"/>',
  general: '<circle cx="12" cy="12" r="3.500"/><path d="M12 2.500v3M12 18.500v3M2.500 12h3M18.500 12h3M5.300 5.300l2.1 2.100M16.600 16.600l2.100 2.100M5.300 18.700l2.100-2.100M16.600 7.400l2.100-2.100"/>',
  globe: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c-6 5-6 13 0 18M12 3c6 5 6 13 0 18"/>',
  keyboard: '<rect x="2.500" y="6" width="19" height="12" rx="3"/><path d="M6 10h.1M9.500 10h.1M13 10h.1M16.500 10h.1M7.500 14.500h9" stroke-width="2.200"/>',
  access: '<circle class="s" cx="12" cy="4.500" r="2"/><path d="M4.500 8.500c5 1.500 10 1.500 15 0M12 10v5M12 15l-3.500 6M12 15l3.500 6"/>',
  user: '<circle class="s" cx="12" cy="8" r="4.200"/><path class="s" d="M4 21c.5-5 4-7 8-7s7.500 2 8 7z"/>',
  update: '<path d="M12 4v11M7.500 11l4.500 4.500 4.500-4.500M5 20h14"/>',
  code: '<path d="M8.500 7L3.500 12l5 5M15.500 7l5 5-5 5"/>',
  search: '<circle cx="10.500" cy="10.500" r="6.500"/><path d="M15.500 15.500L20.500 20.500"/>',
  open: '<path d="M8 16L17 7M9.500 6.500H17.500V14.500"/><path d="M6 10v8h8"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  minus: '<path d="M5 12h14"/>',
  front: '<path d="M5 4.500h14M12 20V9M7 13.500L12 8.500l5 5"/>',
  reset: '<path d="M4 12a8 8 0 1 0 2.500-5.800M4 3.500v4.700h4.700"/>',
  play: '<path class="s" d="M8 5.500v13l11-6.500z"/>',
  pause: '<path d="M8.500 6v12M15.500 6v12" stroke-width="3.600"/>',
  star: '<path class="s" d="M12 3l2.700 5.700 6.300.8-4.600 4.300 1.200 6.200-5.600-3.100-5.600 3.100 1.200-6.200L3 9.500l6.300-.8z"/>',
  phone: '<path class="s" d="M6.500 3l3 .8 1.200 4-2 1.700c1.2 2.600 3.200 4.6 5.8 5.800l1.700-2 4 1.200.8 3c-.4 2.200-2 3.500-4 3.500C9.500 21 3 14.500 3 7c0-2 1.300-3.600 3.500-4z"/>',
  messages: '<path class="s" d="M5 4h14a2.500 2.500 0 0 1 2.500 2.500v8A2.500 2.500 0 0 1 19 17h-8l-5.500 4 1-4H5a2.500 2.500 0 0 1-2.500-2.500v-8A2.500 2.500 0 0 1 5 4z"/>',
  trash: '<path d="M4.500 6.500h15M9.500 6V4h5v2M6.500 6.500l1 14h9l1-14M10 10.500v6M14 10.500v6"/>',
  folder: '<path class="s" d="M3 6.500A2 2 0 0 1 5 4.500h4.500l2 2.500H19a2 2 0 0 1 2 2v8.500a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  prev: '<path class="s" d="M19 6v12l-8.500-6zM11.500 6v12L3 12z"/>',
  next: '<path class="s" d="M5 6v12l8.500-6zM12.500 6v12L21 12z"/>'
};
const COLOR = {
  wifi: ['#5ab8ff', '#1763d6'], data: ['#5fe39b', '#0f8f55'], bluetooth: ['#7d9bff', '#3346c9'], airplane: ['#ffb45a', '#e0660a'], nfc: ['#62dccc', '#0e8578'],
  torch: ['#ffd95e', '#e09400'], display: ['#6fd0ff', '#1b7fc4'], sound: ['#ff8fab', '#d42d63'], bell: ['#ff7f6e', '#d22f24'], vibrate: ['#c18cff', '#7432cf'],
  silent: ['#9aa6b4', '#556170'], moon: ['#9d8cff', '#4a30b8'], rotate: ['#ff9d66', '#d9531a'], battery: ['#52e09a', '#0d8a55'], leaf: ['#a8e063', '#4c9417'],
  camera: ['#8d97a2', '#333a42'], calculator: ['#ffab54', '#d96500'], alarm: ['#ff8a5c', '#cc3b12'], settings: ['#aab4be', '#59636e'], apps: ['#b498ff', '#6440c9'],
  privacy: ['#55d3bd', '#0b7a68'], lock: ['#6c86a8', '#2b405c'], home: ['#4fdcae', '#0e8663'], grid: ['#8f9dff', '#4251c4'], image: ['#ff9ad0', '#c03488'],
  menu: ['#58cfe8', '#0f7e9c'], book: ['#e9b072', '#a9661f'], smart: ['#4fe3a8', '#0a6e4a'], disk: ['#e59ac0', '#9c3f70'], ram: ['#79d8cb', '#218578'],
  device: ['#8d97a2', '#333a42'], info: ['#aab4be', '#59636e'], location: ['#7ed957', '#2f8a14'], general: ['#aab4be', '#59636e'], globe: ['#6cb6ff', '#1f66c4'],
  keyboard: ['#9aa6b4', '#4a5666'], access: ['#62a8ff', '#1457c9'], user: ['#b79bff', '#5b3fc4'], update: ['#52d6e8', '#0b8096'], code: ['#6a7480', '#222a33'],
  search: ['#aab4be', '#59636e'], open: ['#4fc9a0', '#127a5f'], plus: ['#5fe39b', '#0f8f55'], minus: ['#ff8a80', '#c53a32'], front: ['#b498ff', '#6440c9'],
  reset: ['#ff9d66', '#c94a14'], star: ['#ffd95e', '#e09400'], batHigh: BATTERY.high, batMid: ['#ffd633', '#d99400'], batLow: BATTERY.low, phone: ['#5fe39b', '#0f8f55'], messages: ['#6cb6ff', '#1f66c4'], trash: ['#ff8a80', '#c53a32'], folder: ['#ffca5c', '#d28a06'], play: ['#ff8fab', '#d42d63'], pause: ['#ff8fab', '#d42d63'], prev: ['#ff8fab', '#d42d63'], next: ['#ff8fab', '#d42d63'], off: ['#d9dfdc', '#97a29d']
};
const svg = (name) => `<svg class="i" viewBox="0 0 24 24">${GLYPHS[name]}</svg>`;
// 3D düymə: rəngli qübbə, yan divar və kölgəli ağ nişan
function chip3d(name, cls = '', color = name, round = false) {
  const [top, bottom] = COLOR[color] || COLOR.settings;
  const r = round ? 19 : 12;
  return `<span class="c3 ${cls}"><svg viewBox="0 0 40 42" aria-hidden="true"><rect x="1" y="4" width="38" height="37" rx="${r}" fill="${bottom}"/><rect x="1" y="4" width="38" height="37" rx="${r}" fill="#000" opacity=".28"/>
<rect x="1" y="1" width="38" height="37" rx="${r}" fill="${grad(top, bottom, 'd')}"/><ellipse cx="20" cy="10" rx="${round ? 12 : 15}" ry="7" fill="${fade(0.42, 0.02)}"/>
<rect x="1.600" y="1.600" width="36.800" height="35.800" rx="${r - 0.6}" fill="none" stroke="${fade(0.75, 0.05)}" stroke-width="1.100"/>
<g class="gl" transform="translate(8 9.400)" style="color:#04140c;opacity:.34">${GLYPHS[name]}</g><g class="gl" transform="translate(8 7.600)" style="color:#fff">${GLYPHS[name]}</g></svg></span>`;
}
