// Client behaviour shared by every page. Each block checks that its elements exist.
const root = document.documentElement;
const ds = root.dataset;
const reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
const $ = <T extends Element = HTMLElement>(sel: string, el: ParentNode = document) => el.querySelector<T>(sel);
const $$ = <T extends Element = HTMLElement>(sel: string, el: ParentNode = document) => [...el.querySelectorAll<T>(sel)];

/* ---------- theme ---------- */
const mq = matchMedia('(prefers-color-scheme: dark)');
const themeBtn = $('#theme-btn');
const isDark = () => { const t = root.getAttribute('data-theme'); return t ? t === 'dark' : mq.matches; };
function paintTheme() {
  const dark = isDark();
  root.classList.toggle('is-dark', dark);
  themeBtn?.setAttribute('aria-label', dark ? ds.toLight! : ds.toDark!);
}
themeBtn?.addEventListener('click', () => {
  const next = isDark() ? 'light' : 'dark';
  root.setAttribute('data-theme', next);
  try { localStorage.setItem('hb-theme', next); } catch { /* storage blocked */ }
  paintTheme();
});
mq.addEventListener?.('change', paintTheme);
paintTheme();

/* ---------- mobile menu ---------- */
const menuBtn = $('#menu-btn'), mobileNav = $('#mobile-nav');
menuBtn?.addEventListener('click', () => {
  const open = mobileNav!.hidden;
  mobileNav!.hidden = !open;
  menuBtn.setAttribute('aria-expanded', String(open));
  menuBtn.querySelector('use')!.setAttribute('href', open ? '#i-close' : '#i-menu');
});
mobileNav?.addEventListener('click', (e) => { if ((e.target as Element).closest('a')) menuBtn?.click(); });

/* keep the guide tab when switching language */
$$('[data-lang-switch]').forEach((a) => a.addEventListener('click', () => {
  if (location.hash) (a as HTMLAnchorElement).href = (a as HTMLAnchorElement).href.split('#')[0] + location.hash;
}));

/* ---------- OS-aware download button ---------- */
const heroBtn = $<HTMLAnchorElement>('#hero-dl');
if (heroBtn) {
  const ua = navigator.userAgent;
  const txt = $('#hero-dl-text')!;
  if (/Android/i.test(ua)) { heroBtn.href = ds.apk!; txt.textContent = ds.dlAndroid!; }
  else if (/Windows/i.test(ua)) { heroBtn.href = ds.installer!; txt.textContent = ds.dlWindows!; }
  else if (/Linux/i.test(ua)) { heroBtn.href = ds.appimage!; txt.textContent = ds.dlLinux!; }
}

/* ---------- number of visits ---------- */
const visits = $('#visits');
if (visits) fetch(visits.dataset.from!).then((r) => (r.ok ? r.json() : null)).then((j) => {
  const count = String(j?.count ?? '').trim();
  if (!/[1-9]/.test(count)) return;
  visits.textContent = (count === '1' ? visits.dataset.one! : visits.dataset.many!).replace('#', count);
  visits.hidden = false;
}).catch(() => { /* offline or blocked: the line stays hidden */ });

/* ---------- copy buttons ---------- */
const toast = $('#toast');
let toastTimer: number | undefined;
function showToast(msg: string) {
  if (!toast) return;
  toast.textContent = msg; toast.classList.add('show');
  clearTimeout(toastTimer); toastTimer = window.setTimeout(() => toast.classList.remove('show'), 1600);
}
function selectText(el: Element) {
  const r = document.createRange(); r.selectNodeContents(el.querySelector('span, code') || el);
  const s = getSelection(); s?.removeAllRanges(); s?.addRange(r);
}
document.addEventListener('click', (e) => {
  // Only real copy buttons: <html> also carries a data-copy label for the UI.
  const b = (e.target as Element).closest<HTMLElement>('button[data-copy]');
  if (!b) return;
  const v = b.dataset.copy!, holder = b.closest('.hash-row') || b;
  const done = () => {
    b.classList.add('done'); setTimeout(() => b.classList.remove('done'), 1400);
    showToast(v.length > 24 ? ds.copied! : ds.copiedVal!.replace('{v}', v));
  };
  try { navigator.clipboard.writeText(v).then(done, () => selectText(holder)); } catch { selectText(holder); }
});

/* ---------- tablists ---------- */
function wireTabs(tabs: HTMLElement[], onSelect?: (tab: HTMLElement, user: boolean) => void) {
  function select(tab: HTMLElement, focus = false, user = false) {
    tabs.forEach((t) => {
      const on = t === tab;
      t.setAttribute('aria-selected', String(on)); t.tabIndex = on ? 0 : -1;
      document.getElementById(t.getAttribute('aria-controls')!)!.hidden = !on;
    });
    if (focus) tab.focus();
    onSelect?.(tab, user);
  }
  tabs.forEach((t, i) => {
    t.addEventListener('click', () => select(t, false, true));
    t.addEventListener('keydown', (e) => {
      const step = ({ ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 } as Record<string, number>)[e.key];
      if (!step) return;
      e.preventDefault();
      select(tabs[(i + step + tabs.length) % tabs.length], true, true);
    });
  });
  return select;
}

/* guide tabs, synced with the URL hash (#host, #android, #windows, #console) */
const guideTabs = $$('.tabs [role="tab"]');
if (guideTabs.length) {
  const select = wireTabs(guideTabs, (tab, user) => {
    if (user) history.replaceState(null, '', '#' + tab.dataset.key);
  });
  const fromHash = () => {
    const tab = guideTabs.find((t) => t.dataset.key === location.hash.slice(1));
    if (tab) select(tab);
  };
  fromHash();
  addEventListener('hashchange', fromHash);
}

/* ---------- videos: one big button, then the browser's own controls ---------- */
$$('.film').forEach((f) => {
  const v = $<HTMLVideoElement>('video', f)!, b = $('.play', f)!;
  v.controls = false;
  b.addEventListener('click', () => { v.controls = true; v.play(); v.focus(); });
  v.addEventListener('play', () => { b.hidden = true; $$<HTMLVideoElement>('.film video').forEach((o) => { if (o !== v) o.pause(); }); });
  v.addEventListener('ended', () => { b.hidden = false; v.controls = false; v.load(); });
});

/* ---------- guide pictures: next and back ---------- */
$$('.walk').forEach((walk) => {
  const list = $('ol', walk)!, [back, next] = $$<HTMLButtonElement>('button', walk), at = $('span', walk)!, n = list.children.length;
  const now = () => Math.round(list.scrollLeft / (list.clientWidth || 1));
  const move = (d: number) => list.scrollTo({ left: ((now() + d + n) % n) * list.clientWidth, behavior: reduce ? 'auto' : 'smooth' });
  back.addEventListener('click', () => move(-1)); next.addEventListener('click', () => move(1));
  list.addEventListener('scroll', () => { at.textContent = `${now() + 1} / ${n}`; back.disabled = now() === 0; next.disabled = now() === n - 1; }, { passive: true });
});

/* ---------- FAQ search ---------- */
const search = $<HTMLInputElement>('#faq-q');
if (search) {
  const items = $$('#faq-list .qa'), empty = $('#faq-empty')!;
  search.addEventListener('input', () => {
    const q = search.value.trim().toLowerCase();
    let shown = 0;
    items.forEach((d) => { const ok = !q || d.textContent!.toLowerCase().includes(q); d.hidden = !ok; if (ok) shown++; });
    empty.hidden = shown > 0;
  });
}

/* ---------- header: scroll progress + shadow ---------- */
// The line under the header is redrawn on every step, which slows scrolling on phones: only computers get it.
const top = $('.top'), prog = matchMedia('(hover: hover)').matches ? $('#progress') : null;
let ticking = false;
function onScroll() {
  ticking = false;
  if (prog) {
    const h = root.scrollHeight - innerHeight;
    prog.style.setProperty('--p', String(h > 0 ? Math.min(1, scrollY / h) : 0));
  }
  top?.classList.toggle('scrolled', scrollY > 8);
}
addEventListener('scroll', () => { if (!ticking) { ticking = true; requestAnimationFrame(onScroll); } }, { passive: true });
onScroll();

/* ---------- pointer spotlight on cards ---------- */
$$('.dl-card, .panel').forEach((c) => c.addEventListener('pointermove', (e) => {
  const r = c.getBoundingClientRect();
  c.style.setProperty('--mx', `${e.clientX - r.left}px`); c.style.setProperty('--my', `${e.clientY - r.top}px`);
}));

if (!reduce) {
  /* cards turn toward the pointer */
  if (matchMedia('(hover: hover)').matches) $$('.tilt').forEach((c) => {
    c.addEventListener('pointermove', (e) => {
      const r = c.getBoundingClientRect();
      c.style.setProperty('--ry', `${(((e.clientX - r.left) / r.width - 0.5) * 12).toFixed(2)}deg`);
      c.style.setProperty('--rx', `${((0.5 - (e.clientY - r.top) / r.height) * 12).toFixed(2)}deg`);
    });
    c.addEventListener('pointerleave', () => { c.style.removeProperty('--ry'); c.style.removeProperty('--rx'); });
  });

  if ('IntersectionObserver' in window) {
    /* scroll reveal: content stays visible at rest; the animation only plays as it enters the screen */
    const io = new IntersectionObserver((es) => es.forEach((e) => {
      if (!e.isIntersecting) return;
      e.target.classList.add('in'); io.unobserve(e.target);
    }), { threshold: 0.12 });
    const groups: [string, boolean][] = [['.film', true], ['.race', false], ['.tiles li', false], ['.guide-grid', true], ['.cta .wrap > *', false], ['.dl-card', false], ['.qa', false], ['.log > li', false]];
    groups.forEach(([sel, scale]) => $$(sel).forEach((el, i) => {
      if (el.getBoundingClientRect().top < innerHeight * 0.9) return;
      el.classList.add(scale ? 'reveal-scale' : 'reveal');
      el.style.setProperty('--i', String(i % 6));
      io.observe(el);
    }));

  }
} else {
  $$<SVGSVGElement>('svg').forEach((s) => s.pauseAnimations?.());
}
