'use strict';

const assert = require('node:assert/strict');
const {readFileSync, readdirSync} = require('node:fs');
const {join} = require('node:path');
const {test} = require('node:test');
const vm = require('node:vm');
const root = join(__dirname, '..');
const read = path => readFileSync(join(root, path), 'utf8');
const shared = read('public/pdf-export.js');
const binding = read('windows/desktop/src/bridge/javascript_bridge.cpp').match(/R"JS\(([\s\S]*?)\)JS"/)[1];

function fixture(nativePdf, options = {}) {
  let click;
  const button = {
    hidden: true, disabled: true, attributes: {},
    dataset: {pageSize: 'A4', orientation: 'landscape', fileName: 'results.pdf'},
    setAttribute(name, value) { this.attributes[name] = value; },
    removeAttribute(name) { delete this.attributes[name]; },
    addEventListener(name, handler) { assert.equal(name, 'click'); click = handler; }
  };
  const print = {disabled: true};
  const status = {textContent: ''};
  let checks = 0;
  const document = {
    getElementById: id => ({exportPdf: button, pdfExportStatus: status}[id]),
    fonts: {ready: options.fonts || Promise.resolve()},
    querySelectorAll: () => [{decode: async () => {}}]
  };
  const ctx = vm.createContext({window: nativePdf && {EduPixel: {pdf: nativePdf}} || {}, document});
  vm.runInContext(shared, ctx);
  const control = ctx.bindPdfExport(print, () => checks++);
  return {button, print, status, control, click, get checks() { return checks; }};
}

test('all printable routes have a separate PDF control and matching paper size', () => {
  const reports = readdirSync(join(root, 'public/reports')).filter(name => name.endsWith('.html'))
    .map(name => 'public/reports/' + name);
  const pages = [...reports, 'public/transcript/index.html'].filter(path => /id="print(?:Report|Button)"/.test(read(path)));
  assert.equal(pages.length, 11);
  for (const path of pages) {
    const html = read(path);
    const [, size, orientation] = html.match(/@page\s*\{\s*size:\s*(A[45])\s+(portrait|landscape)/);
    assert.match(html, new RegExp('id="exportPdf" data-page-size="' + size + '" data-orientation="' + orientation + '"'));
    assert.match(html, /src="\/pdf-export\.js" defer/);
    assert.match(html, /id="exportPdf"[^>]*hidden disabled/);
  }
  assert.match(read('src/Main.java'), /"\/pdf-export\.js"/);
  for (const path of ['public/reports/preview.js', 'public/transcript/preview.js']) {
    assert.match(read(path), /window\.print\(\);/);
    assert.match(read(path), /printButton\.disabled = requiresReview;\n\s*pdfExport\.sync\(\);/);
  }
});

test('ordinary browsers retain the existing print action without a native PDF control', () => {
  const f = fixture(undefined);
  f.print.disabled = false;
  f.control.sync();
  assert.equal(f.button.hidden, true);
  assert.equal(f.click, undefined);
});

test('export is unavailable until printable, then passes the requested layout', async () => {
  const requests = [];
  const f = fixture({export: async options => { requests.push(options); return {status: 'saved'}; }});
  assert.equal(f.button.hidden, false);
  assert.equal(f.button.disabled, true);
  await f.click();
  assert.equal(requests.length, 0);
  f.print.disabled = false;
  f.control.sync();
  await f.click();
  assert.deepEqual(JSON.parse(JSON.stringify(requests)), [
    {pageSize: 'A4', orientation: 'landscape', suggestedFileName: 'results.pdf'}
  ]);
  assert.equal(f.checks, 1);
  assert.match(f.status.textContent, /PDF/);
  assert.equal(f.button.disabled, false);
});

test('duplicate calls and newly blocked reports do not open a save dialog', async () => {
  let resume;
  let calls = 0;
  const f = fixture({export: async () => { calls++; return {status: 'saved'}; }},
    {fonts: new Promise(resolve => { resume = resolve; })});
  f.print.disabled = false;
  f.control.sync();
  const pending = f.click();
  assert.equal(f.button.disabled, true);
  await f.click();
  f.print.disabled = true;
  resume();
  await pending;
  assert.equal(calls, 0);
  assert.equal(f.button.disabled, true);
});

test('cancel is neutral and failure restores the button with a user-facing message', async () => {
  let fail = false;
  const f = fixture({export: async () => {
    if (fail) throw new Error('PDF_EXPORT_FAILED');
    return {status: 'cancelled'};
  }});
  f.print.disabled = false;
  f.control.sync();
  await f.click();
  assert.equal(f.status.textContent, '');
  fail = true;
  await f.click();
  assert.match(f.status.textContent, /ناموفق/);
  assert.equal(f.button.disabled, false);
  assert.equal(f.button.attributes['aria-busy'], undefined);
});

test('the injected Promise binding sends a single nonpersistent request and preserves errors', async () => {
  let captured;
  let fail = false;
  const window = {
    edupixelNativeQuery(args) {
      captured = args;
      if (fail) args.onFailure(400, 'INVALID_PDF_OPTIONS');
      else args.onSuccess('cancelled');
    }
  };
  vm.runInNewContext(binding, {window});
  const options = {pageSize: 'A5', orientation: 'portrait', suggestedFileName: 'report.pdf'};
  const result = await window.EduPixel.pdf.export(options);
  assert.equal(result.status, 'cancelled');
  assert.equal(captured.persistent, false);
  assert.deepEqual(JSON.parse(captured.request), {method: 'pdf.export', options});
  assert.equal(Object.isFrozen(window.EduPixel.pdf), true);
  fail = true;
  await assert.rejects(window.EduPixel.pdf.export(options), error =>
    error.code === 400 && error.message === 'INVALID_PDF_OPTIONS');
});

test('result templates preserve header cells and reverse only the vertical labels', () => {
  for (const file of ['grade7-9-template', 'grade10-11-template', 'grade12-template']) {
    const html = read('public/reports/' + file + '.html');
    assert.match(html, /writing-mode: vertical-rl/);
    assert.doesNotMatch(html, /transform: rotate\(180deg\)/);
    assert.match(html, /<tr class="row-h-sub">[\s\S]*?ایام سال تعلیمی[\s\S]*?رخصت[\s\S]*?<\/tr>/);
  }
  const primary = read('public/reports/grade1-6-template.html');
  assert.match(primary, /@page\s*\{\s*size:\s*A4 landscape/);
  assert.match(primary, /\.v-text\s*\{[^}]*writing-mode: vertical-rl;[^}]*transform: rotate\(180deg\)/);
  assert.equal((primary.match(/data-field="subject"/g) || []).length, 13);
  assert.equal((primary.match(/rowspan="29" class="spacer-col"/g) || []).length, 7);
  assert.match(primary, /data-field="days"[\s\S]*?ایام سال تعلیمی[\s\S]*?data-field="leave"[\s\S]*?رخصت/);

  const css = read('public/reports/results.html');
  assert.doesNotMatch(css, /\.ledger-table tr:last-child th/);
  assert.doesNotMatch(css, /\.ledger-table tr:first-child td/);
});
