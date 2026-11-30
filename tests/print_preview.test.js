'use strict';

const assert = require('node:assert/strict');
const {readFileSync, readdirSync} = require('node:fs');
const {join} = require('node:path');
const {test} = require('node:test');
const vm = require('node:vm');
const read = path => readFileSync(join(__dirname, '..', path), 'utf8');

test('all printable routes use the same viewer, start busy and retain their print rules', () => {
  const paths = [...readdirSync(join(__dirname, '../public/reports'))
    .filter(name => name.endsWith('.html')).map(name => 'public/reports/' + name),
    'public/transcript/index.html'].filter(path => /id="print(?:Report|Button)"/.test(read(path)));
  assert.equal(paths.length, 10);
  for (const path of paths) {
    const html = read(path);
    assert.match(html, /data-preview-state="loading"/);
    assert.match(html, /class="preview-viewport"[^>]+aria-busy="true"/);
    assert.match(html, /class="preview-document"/);
    assert.match(html, /href="\/print\/preview\.css"/);
    assert.match(html, /src="\/print\/preview\.js" defer/);
    assert.match(html, /@page\s*\{\s*size:\s*A[45]/);
    assert.match(html, /id="print(?:Report|Button)" disabled/);
  }
  assert.match(read('src/Main.java'), /"\/print\/preview\.js", "\/print\/preview\.css"/);
});

function fixture() {
  const create = () => ({
    events: {}, style: {setProperty() {}}, setAttribute() {},
    classList: {add() {}, remove() {}},
    addEventListener(type, fn) { this.events[type] = fn; },
    contains() {return true;}, focus() {}, setPointerCapture() {},
    getBoundingClientRect() {return {left: 16, top: 80, bottom: 64};}
  });
  const [viewport, stage, toolbar, message, minus, plus, reset, paper, body] = Array.from({length: 9}, create);
  Object.assign(viewport, {clientWidth: 800, clientHeight: 600, scrollWidth: 1200, scrollLeft: 0, scrollTop: 0});
  Object.assign(paper, {offsetWidth: 1123, offsetHeight: 1600, children: [{}, {}], querySelectorAll: () => []});
  body.dataset = {previewState: 'loading'};
  const document = Object.assign(create(), {body, fonts: {ready: Promise.resolve()}, querySelector: sel => ({
    '.preview-viewport': viewport, '.preview-stage': stage, '.toolbar': toolbar, '.preview-loading-text': message,
    '.preview-zoom': {querySelector: sel => ({'[data-zoom-in]': plus, '[data-zoom-out]': minus, '[data-zoom-reset]': reset}[sel])}
  })[sel]});
  let time = 0, frame, printed = false;
  const context = vm.createContext({document, performance: {now: () => time}, ResizeObserver: class {observe() {}},
    setTimeout, requestAnimationFrame: fn => {frame = fn; return 1;}, cancelAnimationFrame() {}, matchMedia: () => ({matches: printed})});
  vm.runInContext(read('public/print/preview.js'), context);
  return {preview: context.createPrintPreview(paper), viewport, document, body, message, minus, plus, reset,
    tick: () => {const fn = frame; frame = null; fn();}, setPrint: v => printed = v, setTime: v => time = v};
}

test('preview stays busy until all pages are validated then supports bounded document-only zoom', async () => {
  const f = fixture();
  assert.equal(f.preview.ready, false);
  assert.equal(f.plus.disabled, true);
  let checks = 0;
  const overflow = await f.preview.finish(() => ++checks === 2);
  assert.equal(checks, 2);
  assert.equal(overflow, true);
  assert.equal(f.body.dataset.previewState, 'ready');
  assert.equal(f.preview.ready, true);
  let prevented = false;
  f.document.events.wheel({ctrlKey:true, preventDefault:()=>prevented=true, deltaY:-10000, clientX:300, clientY:200});
  f.tick();
  assert.equal(prevented, true);
  assert.equal(f.preview.scale, 2);
  assert.equal(f.reset.textContent, '200%');
  assert.equal(f.plus.disabled, true);
  f.setPrint(true);
  assert.equal(f.preview.scale, 1);
  f.setPrint(false);
  f.reset.events.click();
  assert.equal(f.preview.scale, 1);
});

test('drag updates internal scroll; failed loading never enables zoom', async () => {
  const f = fixture();
  await f.preview.finish(() => false);
  const p = f.viewport;
  const start = p.scrollLeft;
  p.events.pointerdown({pointerType:'mouse', button:0, pointerId:1, clientX:300, clientY:300, preventDefault() {}});
  p.events.pointermove({pointerId:1, clientX:100, clientY:150});
  f.tick();
  assert.equal(p.scrollLeft, start + 200);
  assert.equal(p.scrollTop, 150);
  p.events.pointerup({pointerId:1});
  f.preview.fail(new Error('test'));
  assert.equal(f.body.dataset.previewState, 'error');
  assert.equal(f.message.textContent, 'test');
  assert.equal(f.plus.disabled, true);
});
