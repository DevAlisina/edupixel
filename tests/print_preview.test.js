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
  assert.equal(paths.length, 11);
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

test('record cards align unique subjects by ID without changing per-enrollment results', () => {
  const createCell = () => ({textContent: ''});
  const createRow = count => ({
    cells: Array.from({length: count}, createCell),
    append(cell) { this.cells.push(cell); },
    insertCell() { const cell = createCell(); this.cells.push(cell); return cell; }
  });
  const year = createRow(16), grade = createRow(15);
  const summaryRows = ['total_score', 'average_score', 'letter_grade_code', 'result_code'].map(key =>
    Object.assign(createRow(15), {dataset: {result: key}}));
  const subjectRows = [];
  const table = {
    querySelector: selector => ({'.year-row': year, '.grade-row': grade, '.summary-row': summaryRows[0]}[selector]),
    querySelectorAll: () => summaryRows,
    insertBefore: row => subjectRows.push(row)
  };
  const page = {querySelector: () => table};
  const button = {addEventListener() {}};
  const requests = [];
  const context = vm.createContext({
    document: {
      getElementById: () => button,
      createElement: tag => tag === 'tr' ? createRow(0) : createCell()
    },
    createPrintPreview: () => ({}), bindPdfExport: () => ({}),
    window: {addEventListener() {}},
    URLSearchParams, location: {search: '?student_id=1&membership_id=42'},
    fetch: path => { requests.push(path); return new Promise(() => {}); }
  });
  vm.runInContext(read('public/reports/student-record.js'), context);
  assert.deepEqual(requests, ['/api/students/1/record?membership_id=42', '/api/school-settings']);
  const results = [
    {start_date: '2023-04-01', grade_level: '4', scores: {'1': 100, '2': 80},
      total_score: 180, average_score: 90, letter_grade_code: 'A', result_code: 'PROMOTED'},
    {start_date: '2024-04-01', grade_level: '5', scores: {'2': 60, '3': 0},
      total_score: 60, average_score: 30, letter_grade_code: 'E', result_code: 'REPEAT_CLASS'}
  ];
  context.fillResultPage(page, [{id:1,name:'ریاضی'}, {id:2,name:'دری'}, {id:3,name:'علوم'}], results, 0);
  const cells = row => row.cells.map(cell => cell.textContent);
  assert.deepEqual(cells(year).slice(2, 4), ['۱۴۰۲', '۱۴۰۳']);
  assert.deepEqual(cells(grade).slice(1, 3), ['۴', '۵']);
  assert.equal(subjectRows.length, 26);
  assert.deepEqual(cells(subjectRows[0]).slice(1, 4), ['ریاضی', '۱۰۰', '']);
  assert.deepEqual(cells(subjectRows[1]).slice(1, 4), ['دری', '۸۰', '۶۰']);
  assert.deepEqual(cells(subjectRows[2]).slice(1, 4), ['علوم', '', '۰']);
  assert.deepEqual(cells(summaryRows[0]).slice(1, 3), ['۱۸۰', '۶۰']);
  assert.deepEqual(cells(summaryRows[1]).slice(1, 3), ['۹۰', '۳۰']);
  assert.deepEqual(cells(summaryRows[2]).slice(1, 3), ['الف', 'هـ']);
  assert.deepEqual(cells(summaryRows[3]).slice(1, 3), ['ارتقا صنف', 'تکرار صنف']);
  assert.equal(context.chunks(Array(27), 26).length, 2);
  assert.equal(context.chunks(Array(15), 14).length, 2);
  assert.equal(context.chunks([], 14).length, 1);
  assert.equal(context.admissionGrade({id:1, admission_year:1402},
    [{membership_id:1, start_date:'2023-04-01', grade_level:'4'}]), '4');
  assert.equal(context.admissionGrade({id:1, admission_year:1401},
    [{membership_id:1, start_date:'2023-04-01', grade_level:'4'}]), '');
});

test('spreadsheet statistics merge only administrative result counts across all grades', () => {
  const source = read('public/reports/preview.js');
  const rows = [];
  const scope = vm.createContext({
    number: value => String(value),
    cell: (row, value) => row.push(value)
  });
  vm.runInContext(
    source.slice(source.indexOf('const resultNames'), source.indexOf('const letters')) +
    source.slice(source.indexOf('function statisticsResultCode'), source.indexOf('function attendance(')) +
    source.slice(source.indexOf('function periodStatistics'), source.indexOf('async function renderSubjectList')),
    scope
  );
  const page = {querySelector: () => ({insertRow: () => {const row = []; rows.push(row); return row;}})};
  const enrollments = [
    ['SUCCESSFUL','PROMOTED'], ['NEEDS_MORE_EFFORT','CONDITIONAL'],
    ['ABSENT','DEPRIVED'], ['DEPRIVED',null], ['TRANSFERRED_OUT','TRANSFERRED_OUT'],
    ['EXCUSED','EXCUSED'], [null,null]
  ].map(([first, annual]) => ({report: {
    term_1: {result_code:first, graded_subject_count:0},
    term_2: {graded_subject_count:0},
    summary: {result_code:annual}
  }}));
  for (const grade of ['1','6','7','9','10','11','12']) {
    const data = {classroom:{grade_level:grade}, enrollments, term:'TERM_2'};
    rows.length = 0;
    scope.renderSummary(page, data, true);
    assert.deepEqual(rows[5], ['غایب','3','معذرتی','1']);
    assert.deepEqual(rows[6], ['','','محروم','2']);
    const annual = new Map(scope.periodStatistics(data));
    assert.equal(annual.get('محروم'), 2);
    assert.equal(annual.has('سه‌پارچه'), false);
    assert.equal(annual.get('معذرتی'), 1);
    assert.equal(annual.get(grade==='12'?'فارغ':'ارتقا صنف'), 1);
    data.term = 'TERM_1';
    data.enrollments = enrollments.map(student=>({report:{...student.report,summary:student.report.term_1}}));
    const first = new Map(scope.periodStatistics(data));
    assert.equal(first.get('غایب'), 3);
    assert.equal(first.has('محروم'), false);
    assert.equal(first.has('سه‌پارچه'), false);
    assert.equal(first.get('معذرتی'), 1);
    rows.length = 0;
    scope.renderSummary(page, data, false);
    assert.deepEqual(rows[6], ['','','محروم','']);
  }
  assert.equal(enrollments[4].report.summary.result_code, 'TRANSFERRED_OUT');
  assert.equal(enrollments[3].report.term_1.result_code, 'DEPRIVED');
});
