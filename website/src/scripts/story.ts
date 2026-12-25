// Moves the camera through the 3D story. The scenes and their words are in Story.astro.
const story = document.querySelector<HTMLElement>('#story');
if (story) {
  const q = <T extends Element = HTMLElement>(sel: string) => story.querySelector<T>(sel)!;
  const all = <T extends Element = HTMLElement>(sel: string) => [...story.querySelectorAll<T>(sel)];
  const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const cam = q('.cam'), world = q('.world'), rush = q('.rush'), burst = q('.burst');
  const says = all('.say'), stops = all<HTMLButtonElement>('.stops button');

  // What the camera looks at (x, y, z), how it is turned (rx, ry) and how far away it is. A narrow
  // screen shows the device of the scene instead of the whole group.
  type View = { x: number; y: number; z: number; rx: number; ry: number; far: number };
  const views: [wide: View, narrow: View][] = [
    [{ x: 0, y: -400, z: 0, rx: -5, ry: -26, far: 150 }, { x: 0, y: -400, z: 0, rx: -5, ry: -24, far: 1300 }],
    [{ x: 0, y: -330, z: 0, rx: -20, ry: 24, far: 700 }, { x: 0, y: -330, z: 0, rx: -18, ry: 22, far: 650 }],
    [{ x: -330, y: -380, z: 130, rx: -11, ry: 16, far: 700 }, { x: -340, y: -330, z: 130, rx: -12, ry: 20, far: 1050 }],
    [{ x: 850, y: -330, z: 60, rx: -13, ry: -48, far: 850 }, { x: 1080, y: -300, z: 60, rx: -13, ry: -48, far: 1800 }],
    [{ x: 2350, y: -430, z: -480, rx: -12, ry: -56, far: 1750 }, { x: 2520, y: -430, z: -520, rx: -10, ry: -56, far: 2900 }],
    [{ x: 200, y: -450, z: -200, rx: -13, ry: -10, far: 2200 }, { x: 260, y: -430, z: -200, rx: -14, ry: -10, far: 3900 }],
  ];
  const narrow = matchMedia('(max-width: 900px) and (orientation: portrait)');
  let scene = 0;

  const aim = () => {
    const v = views[scene][narrow.matches ? 1 : 0];
    world.style.transform = `translateZ(${-v.far}px) rotateX(${v.rx}deg) rotateY(${v.ry}deg) translate3d(${-v.x}px, ${-v.y}px, ${-v.z}px)`;
  };
  const fit = () => {
    const { clientWidth: w, clientHeight: h } = story;
    cam.style.setProperty('--fit', String(narrow.matches ? Math.min(w / 620, h / 1250) : Math.min(w / 1500, h / 960)));
    aim();
  };

  function go(to: number, from?: Element | null) {
    to = Math.max(0, Math.min(views.length - 1, to));
    if (to === scene) return;
    const forward = to > scene;
    scene = to;
    story!.dataset.scene = String(to);
    for (let i = 1; i < views.length; i++) story!.classList.toggle(`past-${i}`, to >= i);
    // Words that leave must not keep the focus: it moves to the button at the same place.
    const held = says.some((s) => s.contains(document.activeElement));
    says.forEach((s, i) => { s.inert = i !== to; });
    if (held) says[to].querySelector<HTMLElement>('button, a')?.focus({ preventScroll: true });
    stops.forEach((b, i) => (i === to ? b.setAttribute('aria-current', 'step') : b.removeAttribute('aria-current')));
    aim();
    if (calm) return;
    rush.animate([{ transform: 'none' }, { transform: `translateZ(${forward ? -420 : 260}px) rotateZ(${forward ? -2.5 : 2.5}deg)`, offset: 0.4 }, { transform: 'none' }], { duration: 1500, easing: 'cubic-bezier(.45,0,.3,1)' });
    if (forward) {
      const box = story!.getBoundingClientRect(), r = (from ?? q('.space')).getBoundingClientRect();
      burst.style.left = `${r.left + r.width / 2 - box.left}px`; burst.style.top = `${r.top + r.height / 2 - box.top}px`;
      [...burst.children].forEach((ring, i) => ring.animate([{ transform: 'scale(0)', opacity: 0.9 }, { transform: 'scale(1)', opacity: 0 }], { duration: 1100, delay: i * 140, easing: 'cubic-bezier(.1,.6,.3,1)' }));
    }
  }

  story.addEventListener('click', (e) => {
    const t = (e.target as Element).closest<HTMLElement>('[data-next], [data-restart], [data-go]');
    if (!t) return;
    if (t.dataset.go !== undefined) go(Number(t.dataset.go), t);
    else if (t.dataset.restart !== undefined) go(0);
    else go(scene + 1, t);
  });
  addEventListener('keydown', (e) => {
    const step = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
    if (!step || e.altKey || e.ctrlKey || e.metaKey || scrollY > story.offsetHeight / 2 || (e.target as Element).closest?.('input, video')) return;
    go(scene + step);
  });

  // A swipe to the side goes on or back; up and down still scrolls the page.
  let x0 = 0, y0 = 0;
  story.addEventListener('touchstart', (e) => { x0 = e.touches[0].clientX; y0 = e.touches[0].clientY; }, { passive: true });
  story.addEventListener('touchend', (e) => {
    const dx = e.changedTouches[0].clientX - x0, dy = e.changedTouches[0].clientY - y0;
    if (Math.abs(dx) > 50 && Math.abs(dx) > 2 * Math.abs(dy)) go(scene + (dx < 0 ? 1 : -1));
  }, { passive: true });

  // The whole scene leans toward the pointer.
  if (!calm && matchMedia('(hover: hover)').matches) {
    story.addEventListener('pointermove', (e) => {
      const r = story.getBoundingClientRect();
      cam.style.setProperty('--ry', `${(((e.clientX - r.left) / r.width - 0.5) * 9).toFixed(2)}deg`);
      cam.style.setProperty('--rx', `${((0.5 - (e.clientY - r.top) / r.height) * 5).toFixed(2)}deg`);
    });
  }
  // Nothing moves while the story is out of sight.
  new IntersectionObserver(([e]) => story.classList.toggle('rest', !e.isIntersecting)).observe(story);
  new ResizeObserver(fit).observe(story);
  fit();
  requestAnimationFrame(() => requestAnimationFrame(() => story.classList.add('ready')));
}
