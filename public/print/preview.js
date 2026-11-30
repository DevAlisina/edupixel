'use strict';

function createPrintPreview(paper) {
  const viewport = document.querySelector('.preview-viewport');
  const stage = document.querySelector('.preview-stage');
  const toolbar = document.querySelector('.toolbar');
  const message = document.querySelector('.preview-loading-text');
  const zoomControls = document.querySelector('.preview-zoom');
  const minus = zoomControls.querySelector('[data-zoom-out]');
  const plus = zoomControls.querySelector('[data-zoom-in]');
  const reset = zoomControls.querySelector('[data-zoom-reset]');
  const min = .25, max = 2;
  let scale = 1, width = 0, height = 0, ready = false;
  let budgetStart = performance.now();

  function updateTop() {
    document.body.style.setProperty('--preview-top', toolbar.getBoundingClientRect().bottom + 16 + 'px');
  }
  new ResizeObserver(updateTop).observe(toolbar);
  updateTop();

  // Yield to an actual browser task, not just the promise/microtask queue.
  async function checkpoint() {
    if (performance.now() - budgetStart < 8) return;
    await new Promise(resolve => setTimeout(resolve, 0));
    budgetStart = performance.now();
  }

  function updateControls() {
    minus.disabled = !ready || scale <= min;
    plus.disabled = !ready || scale >= max;
    reset.disabled = !ready;
    reset.textContent = Math.round(scale * 100) + '%';
  }

  function applyScale() {
    stage.style.setProperty('--scaled-width', width * scale + 'px');
    stage.style.setProperty('--scaled-height', height * scale + 'px');
    stage.style.setProperty('--preview-scale', scale);
    updateControls();
  }

  function zoom(next, x, y) {
    if (!ready) return;
    next = Math.min(max, Math.max(min, next));
    if (Math.abs(next - scale) < .0001) return;
    const old = paper.getBoundingClientRect();
    const pointX = (x - old.left) / scale;
    const pointY = (y - old.top) / scale;
    scale = next;
    applyScale();
    const rect = paper.getBoundingClientRect();
    viewport.scrollLeft += rect.left + pointX * scale - x;
    viewport.scrollTop += rect.top + pointY * scale - y;
  }

  let wheelFrame = 0, wheelDelta = 0, wheelX = 0, wheelY = 0;
  document.addEventListener('wheel', event => {
    if (!event.ctrlKey) return;
    // Prevent Chromium's own page zoom, including while loading.
    event.preventDefault();
    if (!ready || !viewport.contains(event.target)) return;
    wheelDelta += event.deltaY * (event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? viewport.clientHeight : 1);
    wheelX = event.clientX;
    wheelY = event.clientY;
    if (!wheelFrame) wheelFrame = requestAnimationFrame(() => {
      wheelFrame = 0;
      zoom(scale * Math.exp(-wheelDelta * .0015), wheelX, wheelY);
      wheelDelta = 0;
    });
  }, { passive: false });

  function zoomCenter(next) {
    zoom(next, viewport.clientWidth / 2, (toolbar.getBoundingClientRect().bottom + viewport.clientHeight) / 2);
  }
  minus.addEventListener('click', () => zoomCenter(scale / 1.1));
  plus.addEventListener('click', () => zoomCenter(scale * 1.1));
  reset.addEventListener('click', () => zoomCenter(1));
  document.addEventListener('keydown', event => {
    if (event.ctrlKey && ['0', '+', '=', '-'].includes(event.key)) {
      event.preventDefault();
      zoomCenter(event.key === '0' ? 1 : event.key === '-' ? scale / 1.1 : scale * 1.1);
    }
  });

  let pan = null, panFrame = 0;
  function flushPan() {
    panFrame = 0;
    if (!pan) return;
    viewport.scrollLeft = pan.left + pan.x - pan.lastX;
    viewport.scrollTop = pan.top + pan.y - pan.lastY;
  }
  viewport.addEventListener('pointerdown', event => {
    if (!ready || event.pointerType !== 'mouse' || event.button !== 0 || !stage.contains(event.target)) return;
    event.preventDefault();
    viewport.focus({ preventScroll: true });
    pan = { id: event.pointerId, x: event.clientX, y: event.clientY,
      lastX: event.clientX, lastY: event.clientY, left: viewport.scrollLeft, top: viewport.scrollTop };
    viewport.setPointerCapture(event.pointerId);
    viewport.classList.add('is-panning');
  });
  viewport.addEventListener('pointermove', event => {
    if (!pan || pan.id !== event.pointerId) return;
    pan.lastX = event.clientX;
    pan.lastY = event.clientY;
    if (!panFrame) panFrame = requestAnimationFrame(flushPan);
  });
  function stopPan(event) {
    if (!pan || pan.id !== event.pointerId) return;
    if (panFrame) { cancelAnimationFrame(panFrame); flushPan(); }
    pan = null;
    viewport.classList.remove('is-panning');
  }
  for (const event of ['pointerup', 'pointercancel', 'lostpointercapture']) {
    viewport.addEventListener(event, stopPan);
  }
  viewport.addEventListener('dragstart', event => event.preventDefault());

  async function finish(pageOverflows) {
    // Trigger font discovery before waiting for the fonts used by the paper.
    width = paper.offsetWidth;
    await document.fonts.ready;
    await Promise.all([...paper.querySelectorAll('img[src]')].filter(img => img.getAttribute('src'))
      .map(img => img.decode().catch(() => {})));
    let overflow = false;
    for (const page of paper.children) {
      overflow = pageOverflows(page) || overflow;
      await checkpoint();
    }
    width = paper.offsetWidth;
    height = paper.offsetHeight;
    applyScale();
    await new Promise(resolve => setTimeout(resolve, 0));
    ready = true;
    document.body.dataset.previewState = 'ready';
    viewport.setAttribute('aria-busy', 'false');
    // Center oversized paper horizontally on first display.
    viewport.scrollLeft = Math.max(0, (viewport.scrollWidth - viewport.clientWidth) / 2);
    updateControls();
    return overflow;
  }

  function fail(error) {
    ready = false;
    document.body.dataset.previewState = 'error';
    viewport.setAttribute('aria-busy', 'false');
    message.textContent = error.message || 'آماده‌سازی پیش‌نمایش ناموفق بود.';
    updateControls();
  }

  updateControls();
  return { checkpoint, finish, fail, get ready() { return ready; },
    get scale() { return matchMedia('print').matches ? 1 : scale; } };
}
