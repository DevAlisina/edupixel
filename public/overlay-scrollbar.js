/* Native scrolling, custom overlay presentation.
 * OverlayScrollbar.observe({selector, label}) opts containers in, including
 * future matching elements. Call refresh() after external layout changes,
 * destroy() to restore the native scrollbars and release all observers.
 */
(function (global) {
  'use strict';
  const RAIL = 16, MIN_THUMB = 24, STEP = 40;
  const MARK = 'data-overlay-scroll-native', BAR = 'data-overlay-scrollbar';
  const clamp = (n, min, max) => Math.max(min, Math.min(max, n));
  let nextId = 0;
  const owners = new WeakSet();
  const scrollable = value => value === 'auto' || value === 'scroll';
  const clips = value => value !== 'visible';
  const fixedContainingBlock = style => style.transform !== 'none' ||
    style.perspective !== 'none' || style.filter !== 'none' ||
    (style.backdropFilter && style.backdropFilter !== 'none') ||
    /layout|paint|strict|content/.test(style.contain) ||
    /transform|perspective|filter|contain/.test(style.willChange) ||
    (style.contentVisibility && style.contentVisibility !== 'visible');

  function geometry(length, viewport, extent) {
    const max = Math.max(0, extent - viewport);
    const inset = length >= 2 * RAIL + MIN_THUMB ? RAIL : 0;
    const available = Math.max(0, length - 2 * inset);
    const thumb = Math.min(available, Math.max(MIN_THUMB, available * viewport / Math.max(1, extent)));
    return { max, inset, thumb, travel: Math.max(0, available - thumb) };
  }

  function observe({selector = '[data-overlay-scroll]', ignoreMutation = () => false, label = axis =>
    axis === 'vertical' ? 'Vertical scroll' : 'Horizontal scroll'} = {}) {
    const doc = global.document, root = doc.documentElement;
    if (!global.ResizeObserver || !global.MutationObserver || !global.matchMedia)
      return {refresh() {}, destroy() {}};
    const entries = new Map();
    const fine = global.matchMedia('(any-pointer: fine)');
    const forced = global.matchMedia('(forced-colors: active)');
    let frame = 0, dirty = true, fullUpdate = true, destroyed = false;
    const scrollTargets = new Set();

    function schedule(rescan = false, scrollTarget = null) {
      if (destroyed) return;
      dirty ||= rescan;
      if (scrollTarget) scrollTargets.add(scrollTarget);
      else fullUpdate = true;
      if (!frame) frame = global.requestAnimationFrame(update);
    }

    function eligible(el) {
      if (!fine.matches || forced.matches || !el.isConnected || !el.getClientRects().length ||
          !(el instanceof global.HTMLElement)) return null;
      const isRoot = el === doc.scrollingElement;
      const style = global.getComputedStyle(el);
      const rootStyle = global.getComputedStyle(root);
      if (el === doc.body && !isRoot && rootStyle.overflowX === 'visible' &&
          rootStyle.overflowY === 'visible') return null;
      const effective = isRoot && style.overflowX === 'visible' && style.overflowY === 'visible'
        ? global.getComputedStyle(doc.body) : style;
      const permits = value => scrollable(value) || (isRoot && value === 'visible');
      const x = permits(effective.overflowX), y = permits(effective.overflowY);
      if (!x && !y) return null;
      if ((x && el.clientWidth < MIN_THUMB + RAIL + 1) ||
          (y && el.clientHeight < MIN_THUMB + RAIL + 1)) return null;
      const host = isRoot ? doc.body : el;
      // Fixed overlays cannot safely use viewport coordinates inside a transformed scroller.
      for (let p = host; p; p = p.parentElement) {
        if (fixedContainingBlock(global.getComputedStyle(p))) return null;
      }
      return { x, y, rtl: style.direction === 'rtl', isRoot, host };
    }

    function box(el, isRoot = false) {
      if (isRoot) return {left: 0, top: 0, right: root.clientWidth, bottom: root.clientHeight};
      const r = el.getBoundingClientRect();
      const left = r.left + el.clientLeft, top = r.top + el.clientTop;
      return {left, top, right: left + el.clientWidth, bottom: top + el.clientHeight};
    }

    function clipBox(entry, rect) {
      const visible = box(root, true);
      for (let p = entry.el.parentElement; p && p !== root; p = p.parentElement) {
        const style = global.getComputedStyle(p), b = box(p);
        if (clips(style.overflowX)) {
          visible.left = Math.max(visible.left, b.left);
          visible.right = Math.min(visible.right, b.right);
        }
        if (clips(style.overflowY)) {
          visible.top = Math.max(visible.top, b.top);
          visible.bottom = Math.min(visible.bottom, b.bottom);
        }
        // A modal lives in the browser top layer, outside the page's clipping chain.
        if (p.matches('dialog:modal')) break;
      }
      return 'inset(' + [visible.top - rect.top, rect.right - visible.right,
        rect.bottom - visible.bottom, visible.left - rect.left].map(v => Math.max(0, v) + 'px').join(' ') + ')';
    }

    function makeBar(entry, axis) {
      const vertical = axis === 'vertical', el = entry.el;
      const bar = doc.createElement('div'), thumb = doc.createElement('div');
      const arrows = ['start', 'end'].map(side => {
        const arrow = doc.createElement('div');
        arrow.setAttribute('data-overlay-scroll-arrow', side);
        arrow.setAttribute('aria-hidden', 'true');
        return arrow;
      });
      bar.setAttribute(BAR, axis);
      bar.hidden = true;
      bar.tabIndex = 0;
      bar.setAttribute('role', 'scrollbar');
      bar.setAttribute('aria-orientation', axis);
      bar.setAttribute('aria-controls', el.id);
      bar.setAttribute('aria-label', label(axis, el));
      bar.setAttribute('aria-valuemin', '0');
      bar.setAttribute('aria-valuemax', '100');
      thumb.setAttribute('data-overlay-scroll-thumb', '');
      thumb.setAttribute('aria-hidden', 'true');
      bar.append(arrows[0], thumb, arrows[1]);

      let metrics, drag, repeat, timeout;
      const coordinate = event => vertical ? event.clientY : event.clientX;
      const position = () => vertical ? el.scrollTop :
        (entry.config.rtl ? metrics.max + el.scrollLeft : el.scrollLeft);
      function move(value) {
        if (!metrics) return;
        value = clamp(value, 0, metrics.max);
        // Native scroll is the sole source of truth, including RTL negative scrollLeft.
        if (vertical) el.scrollTop = value;
        else el.scrollLeft = entry.config.rtl ? value - metrics.max : value;
        schedule(false, el);
      }
      function stop() {
        drag = null;
        bar.removeAttribute('data-dragging');
        clearTimeout(timeout); clearInterval(repeat);
      }
      bar.addEventListener('pointerdown', event => {
        if (event.button !== 0 || !metrics || event.pointerType === 'touch') return;
        event.preventDefault();
        bar.focus({preventScroll: true});
        bar.setPointerCapture(event.pointerId);
        bar.setAttribute('data-dragging', '');
        if (event.target === thumb) {
          drag = {pointer: coordinate(event), position: position()};
          return;
        }
        const before = event.target === arrows[0] ||
          (event.target === bar && coordinate(event) < metrics.start + metrics.inset +
           metrics.travel * position() / metrics.max);
        const arrow = arrows.includes(event.target);
        const step = (before ? -1 : 1) * (arrow ? STEP : metrics.viewport);
        const action = () => move(position() + step);
        action();
        if (arrow) timeout = setTimeout(() => { repeat = setInterval(action, 65); }, 350);
      });
      bar.addEventListener('pointermove', event => {
        if (drag && metrics.travel) move(drag.position +
          (coordinate(event) - drag.pointer) * metrics.max / metrics.travel);
      });
      for (const type of ['pointerup', 'pointercancel', 'lostpointercapture']) bar.addEventListener(type, stop);
      bar.addEventListener('keydown', event => {
        if (!metrics) return;
        let value = position();
        switch (event.key) {
          case 'ArrowUp': if (!vertical) return; value -= STEP; break;
          case 'ArrowDown': if (!vertical) return; value += STEP; break;
          case 'ArrowLeft': if (vertical) return; value -= STEP; break;
          case 'ArrowRight': if (vertical) return; value += STEP; break;
          case 'PageUp': value -= metrics.viewport; break;
          case 'PageDown': value += metrics.viewport; break;
          case 'Home': value = !vertical && entry.config.rtl ? metrics.max : 0; break;
          case 'End': value = !vertical && entry.config.rtl ? 0 : metrics.max; break;
          default: return;
        }
        event.preventDefault(); move(value);
      });

      return {bar, update(rect, viewport, extent) {
        const length = vertical ? rect.bottom - rect.top : rect.right - rect.left;
        metrics = {...geometry(length, viewport, extent), viewport,
          start: vertical ? rect.top : rect.left};
        const visible = metrics.max > 0 && length > 0 && rect.right > rect.left && rect.bottom > rect.top;
        bar.hidden = !visible;
        if (!visible) { stop(); return; }
        Object.assign(bar.style, {left: rect.left + 'px', top: rect.top + 'px',
          width: rect.right - rect.left + 'px', height: rect.bottom - rect.top + 'px',
          clipPath: clipBox(entry, rect)});
        const ratio = clamp(position() / metrics.max, 0, 1);
        thumb.style[vertical ? 'height' : 'width'] = metrics.thumb + 'px';
        thumb.style[vertical ? 'top' : 'left'] = metrics.inset + metrics.travel * ratio + 'px';
        bar.toggleAttribute('data-compact', metrics.inset === 0);
        bar.setAttribute('aria-valuenow', String(Math.round(100 *
          (!vertical && entry.config.rtl ? 1 - ratio : ratio))));
      }, scrolling(active) { bar.toggleAttribute('data-scrolling', active); },
      destroy() { stop(); bar.remove(); }};
    }

    function release(entry) {
      entry.el.removeAttribute(MARK);
      clearTimeout(entry.scrollTimer);
      for (const b of Object.values(entry.bars)) b.destroy();
      entry.bars = {};
      entry.config = null;
    }
    function remove(entry) {
      release(entry);
      entry.resize.disconnect();
      if (entry.generatedId && entry.el.id === entry.generatedId) entry.el.removeAttribute('id');
      entries.delete(entry.el); owners.delete(entry.el);
    }
    function mount(el) {
      if (owners.has(el)) return;
      const entry = {el, bars: {}, resize: new global.ResizeObserver(() => schedule())};
      entries.set(el, entry); owners.add(el);
      entry.resize.observe(el);
      return entry;
    }
    function observeChildren(entry) {
      const children = new Set([...entry.el.children].filter(el => !el.hasAttribute(BAR)));
      if (entry.el === doc.scrollingElement) {
        for (const child of doc.body.children) if (!child.hasAttribute(BAR)) children.add(child);
      }
      for (const child of entry.children || []) if (!children.has(child)) entry.resize.unobserve(child);
      for (const child of children) if (!entry.children?.has(child)) entry.resize.observe(child);
      entry.children = children;
    }
    function update() {
      frame = 0;
      if (dirty) {
        dirty = false;
        const selected = new Set(doc.querySelectorAll(selector));
        for (const entry of entries.values()) if (!selected.has(entry.el)) remove(entry);
        for (const el of selected) if (!entries.has(el)) mount(el);
        for (const entry of entries.values()) observeChildren(entry);
      }
      const all = fullUpdate, targets = [...scrollTargets];
      fullUpdate = false; scrollTargets.clear();
      for (const entry of entries.values()) {
        const {el} = entry;
        if (!all && !targets.some(target => target === el || target.contains?.(el))) continue;
        const config = eligible(el);
        if (!config) { if (entry.config) release(entry); continue; }
        entry.config = config;
        if (!el.id) {
          do { entry.generatedId = 'overlay-scroll-' + ++nextId; } while (doc.getElementById(entry.generatedId));
          el.id = entry.generatedId;
        }
        for (const [axis, enabled] of [['vertical', config.y], ['horizontal', config.x]]) {
          if (enabled) {
            const b = entry.bars[axis] ||= makeBar(entry, axis);
            if (b.bar.getAttribute('aria-controls') !== el.id) b.bar.setAttribute('aria-controls', el.id);
            if (b.bar.parentElement !== config.host) config.host.append(b.bar);
          } else if (entry.bars[axis]) {
            entry.bars[axis].destroy(); delete entry.bars[axis];
          }
        }
        // If CSS didn't load, fail open instead of hiding working native bars.
        if (Object.values(entry.bars).some(b => global.getComputedStyle(b.bar).position !== 'fixed')) {
          release(entry); continue;
        }
        if (!el.hasAttribute(MARK)) el.setAttribute(MARK, '');
        const b = box(el, config.isRoot);
        const width = b.right - b.left, height = b.bottom - b.top;
        const hasX = config.x && el.scrollWidth > width;
        const hasY = config.y && el.scrollHeight > height;
        if ((hasX && width < MIN_THUMB + RAIL + 1) ||
            (hasY && height < MIN_THUMB + RAIL + 1)) {
          release(entry); continue;
        }
        const side = config.rtl ? b.left : b.right - RAIL;
        entry.bars.vertical?.update({left: side, right: side + RAIL, top: b.top,
          bottom: b.bottom - (hasX ? RAIL : 0)}, height, el.scrollHeight);
        entry.bars.horizontal?.update({left: b.left + (hasY && config.rtl ? RAIL : 0),
          right: b.right - (hasY && !config.rtl ? RAIL : 0), top: b.bottom - RAIL,
          bottom: b.bottom}, width, el.scrollWidth);
      }
    }
    function onScroll(event) {
      const entry = entries.get(event.target === doc ? doc.scrollingElement : event.target);
      if (entry) {
        for (const b of Object.values(entry.bars)) b.scrolling(true);
        clearTimeout(entry.scrollTimer);
        entry.scrollTimer = setTimeout(() => {
          for (const b of Object.values(entry.bars)) b.scrolling(false);
        }, 550);
      }
      schedule(false, event.target === doc ? root : event.target);
    }
    const mutation = new global.MutationObserver(records => {
      if (records.some(r => {
        if (r.target.closest?.('[' + BAR + ']') || r.attributeName === MARK || ignoreMutation(r)) return false;
        if (r.type === 'childList') {
          const changed = [...r.addedNodes, ...r.removedNodes];
          return changed.some(n => !n.hasAttribute?.(BAR)) ||
            [...entries.values()].some(e => Object.values(e.bars).some(b => !b.bar.isConnected));
        }
        return true;
      })) schedule(true);
    });
    const onResize = () => schedule(true);
    mutation.observe(root, {subtree: true, childList: true, attributes: true, characterData: true});
    doc.addEventListener('scroll', onScroll, true);
    global.addEventListener('resize', onResize);
    fine.addEventListener('change', onResize); forced.addEventListener('change', onResize);
    schedule();
    return {refresh: onResize, destroy() {
      destroyed = true; global.cancelAnimationFrame(frame); mutation.disconnect();
      doc.removeEventListener('scroll', onScroll, true);
      global.removeEventListener('resize', onResize);
      fine.removeEventListener('change', onResize); forced.removeEventListener('change', onResize);
      for (const entry of entries.values()) remove(entry);
    }};
  }

  global.OverlayScrollbar = Object.freeze({observe});
})(window);
