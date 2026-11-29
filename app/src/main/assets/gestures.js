'use strict';
/*
 * iPhone tipli çıxış jestləri: aşağıdakı düz xətdən yuxarı sürüşdürmək əsas ekrana qaytarır,
 * sol və ya sağ kənardan içəri sürüşdürmək bir addım geri aparır.
 * Telefonda Android-in tam ekran jestləri açıqdırsa, eyni işi sistem özü görür və xətt gizlədilir.
 */
function sGestures({ active, back, home, used }) {
  const style = document.createElement('style');
  style.textContent = `:root{--hb:22px}body.sysgesture{--hb:0px}
#homebar{position:fixed;z-index:45;left:50%;bottom:var(--bottom,0px);width:190px;height:24px;margin-left:-95px;padding:0;border:0;background:none;touch-action:none;display:none}
#homebar::after{content:'';display:block;width:134px;height:5px;margin:0 auto;border-radius:3px;background:var(--barc,#0d100e);box-shadow:0 0 0 1px rgba(255,255,255,.35);transition:transform .15s}
#homebar.show{display:block}body.sysgesture #homebar{display:none}
#edgehint{position:fixed;z-index:46;top:0;left:0;width:44px;height:44px;margin-top:-22px;border-radius:50%;display:grid;place-items:center;font:600 26px/1 sans-serif;color:#fff;background:rgba(15,22,19,.82);box-shadow:0 6px 18px rgba(0,0,0,.3);opacity:0;pointer-events:none}`;
  document.head.appendChild(style);
  const bar = document.createElement('button'); bar.id = 'homebar'; bar.setAttribute('aria-label', 'Əsas ekrana çıx');
  const hint = document.createElement('div'); hint.id = 'edgehint';
  document.body.append(bar, hint);

  // Ev xətti
  let from = null;
  bar.addEventListener('pointerdown', (e) => { from = e.clientY; bar.setPointerCapture(e.pointerId); });
  bar.addEventListener('pointermove', (e) => { if (from !== null) bar.style.transform = `translateY(${Math.max(-60, Math.min(0, e.clientY - from))}px)`; });
  const release = (e) => {
    if (from === null) return;
    const dy = e.clientY - from; from = null; bar.style.transform = '';
    if (e.type === 'pointerup' && dy < -26) home();
  };
  bar.addEventListener('pointerup', release); bar.addEventListener('pointercancel', release);
  bar.addEventListener('keydown', (e) => { if (e.key === 'Enter') home(); });

  // Kənardan geri
  let edge = null;
  const hide = () => { hint.style.opacity = 0; edge = null; };
  window.addEventListener('touchstart', (e) => {
    hide();
    if (e.touches.length !== 1 || !active() || e.target.closest('input[type=range],[data-slider],#homebar')) return;
    const t = e.touches[0], side = t.clientX <= 24 ? 1 : t.clientX >= innerWidth - 24 ? -1 : 0;
    if (side) edge = { x: t.clientX, y: t.clientY, side, live: false, far: 0 };
  }, { passive: true, capture: true });
  window.addEventListener('touchmove', (e) => {
    if (!edge) return;
    const t = e.touches[0], dx = (t.clientX - edge.x) * edge.side, dy = Math.abs(t.clientY - edge.y);
    if (!edge.live) {
      if (dy > 24 && dy > dx) { hide(); return; }
      if (dx < 14 || dx < dy * 1.2) return;
      edge.live = true; if (used) used();
    }
    if (e.cancelable) e.preventDefault();
    edge.far = dx;
    const out = Math.min(dx, 90) * .55;
    hint.textContent = edge.side > 0 ? '‹' : '›';
    hint.style.opacity = Math.min(1, dx / 60);
    hint.style.transform = `translate(${edge.side > 0 ? out - 38 : innerWidth - 6 - out}px,${edge.y}px) scale(${dx > 60 ? 1.12 : .92})`;
  }, { passive: false, capture: true });
  window.addEventListener('touchend', () => { const done = edge && edge.live && edge.far > 60; hide(); if (done) back(); }, { passive: true, capture: true });
  window.addEventListener('touchcancel', hide, { passive: true, capture: true });
  return { show: (on) => bar.classList.toggle('show', on) };
}
