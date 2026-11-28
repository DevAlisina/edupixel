const pages = document.getElementById('reportPages');
const template = document.getElementById('reportTemplate');
const feedback = document.getElementById('overflowStatus');
const printButton = document.getElementById('printReport');
const formatter = new Intl.NumberFormat('fa-AF-u-nu-arabext', { maximumFractionDigits: 2, useGrouping: false });
const resultNames = {
  SUCCESSFUL: 'موفق', NEEDS_MORE_EFFORT: 'تلاش بیشتر', ABSENT: 'غایب',
  PROMOTED: 'ارتقا صنف', REPEAT_CLASS: 'تکرار صنف', CONDITIONAL: 'مشروط',
  EXCUSED: 'معذرتی', DEPRIVED: 'محروم', TRANSFERRED_OUT: 'سه‌پارچه'
};
const letters = { A: 'الف', B: 'ب', C: 'ج', D: 'د', E: 'هـ' };

function number(value) {
  return value == null ? '' : formatter.format(value);
}

function words(score) {
  if (score == null) return '';
  const units = ['صفر', 'یک', 'دو', 'سه', 'چهار', 'پنج', 'شش', 'هفت', 'هشت', 'نه',
    'ده', 'یازده', 'دوازده', 'سیزده', 'چهارده', 'پانزده', 'شانزده', 'هفده', 'هجده', 'نوزده'];
  const tens = ['', '', 'بیست', 'سی', 'چهل', 'پنجاه', 'شصت'];
  const [integer, fraction] = Number(score.toFixed(2)).toString().split('.');
  const n = Number(integer);
  const whole = units[n] ?? (tens[Math.floor(n / 10)] + (n % 10 ? ' و ' + units[n % 10] : ''));
  return fraction ? whole + ' ممیز ' + [...fraction].map(digit => units[Number(digit)]).join(' ') : whole;
}

function chunks(rows, limit) {
  const groups = [];
  for (let i = 0; i < rows.length; i += limit) groups.push(rows.slice(i, i + limit));
  return groups.length ? groups : [[]];
}

function cell(row, value, { tag = 'td', colspan = 1, rowspan = 1, style = '', vertical = false } = {}) {
  const element = document.createElement(tag);
  if (colspan > 1) element.colSpan = colspan;
  if (rowspan > 1) element.rowSpan = rowspan;
  if (style) element.className = style;
  if (vertical) {
    const label = document.createElement('span');
    label.className = 'v-text';
    label.textContent = value;
    element.append(label);
  } else {
    element.textContent = value ?? '';
  }
  row.append(element);
}

function fill(page, field, value) {
  for (const node of page.querySelectorAll('[data-' + field + ']')) node.textContent = value ?? '';
}

function makePage(data) {
  const page = template.content.querySelector('.report-page').cloneNode(true);
  fill(page, 'province', 'ریاست معارف ' + data.settings.province);
  fill(page, 'office', 'آمریت معارف ' + data.settings.education_office);
  fill(page, 'school', data.settings.school_name);
  fill(page, 'period', data.term === 'TERM_2' ? 'امتحانات سالانه' : 'امتحانات چهارونیم‌ماهه');
  return page;
}

function fillGradeColumn(column, data, { subject, students, offset }) {
  fill(column, 'period', data.term === 'TERM_2' ? 'امتحانات سالانه' : 'امتحانات چهارونیم‌ماهه');
  fill(column, 'class', 'شقه نمرات صنف: ' + data.classroom.name);
  fill(column, 'subject', subject.subject_name);
  fill(column, 'teacher', subject.teacher_name || 'تعیین نشده');
  const body = column.querySelector('tbody');
  for (let i = 0; i < 40; i++) {
    const student = students[i];
    const marks = student?.report.subjects.find(row => row.subject_id === subject.subject_id);
    const score = data.term === 'TERM_2' ? marks?.term2_score : marks?.term1_score;
    const row = body.insertRow();
    cell(row, number(offset + i + 1), { style: 'col-num' });
    cell(row, student?.first_name);
    cell(row, student?.father_name);
    cell(row, student?.asas_number, { style: 'col-asas' });
    if (student?.asas_number != null) row.lastElementChild.title = student.asas_number;
    for (let part = 0; part < 4; part++) cell(row, '');
    cell(row, number(score));
    cell(row, words(score));
  }
}

function renderGradeSheets(data) {
  const groups = chunks(data.enrollments, 40);
  const subjects = data.subjects.length ? data.subjects : [{}];
  const columns = subjects.flatMap(subject => groups.map((students, index) => ({
    subject, students, offset: index * 40
  })));
  for (const [first, second] of chunks(columns, 2)) {
    const page = makePage(data);
    const primary = page.querySelector('[data-primary]');
    const secondary = page.querySelector('[data-second]');
    if (second) secondary.append(...[...primary.children].map(node => node.cloneNode(true)));
    fillGradeColumn(primary, data, first);
    if (second) fillGradeColumn(secondary, data, second);
    pages.append(page);
  }
}

function renderSummary(page, data, annual) {
  const summary = page.querySelector('[data-summary]');
  const first = data.enrollments.map(student => student.report.term_1);
  const second = data.enrollments.map(student => ({
    graded_subject_count: student.report.term_2?.graded_subject_count,
    result_code: student.report.summary.result_code
  }));
  function value(list, code) {
    if (code === 'ENROLLED') return number(list.length);
    if (code === 'EXAM') return number(list.filter(row => row.graded_subject_count > 0).length);
    return code ? number(list.filter(row => row.result_code === code).length) : '';
  }
  const groups = [
    ['تعداد داخله', 'ENROLLED', 'تعداد داخله', 'ENROLLED'],
    ['شامل امتحان', 'EXAM', 'شامل امتحان', 'EXAM'],
    ['موفق', 'SUCCESSFUL', 'ارتقا صنف', 'PROMOTED'],
    ['تلاش بیشتر', 'NEEDS_MORE_EFFORT', 'تکرار صنف', 'REPEAT_CLASS'],
    ['معذرتی', 'EXCUSED', 'مشروط', 'CONDITIONAL'],
    ['غایب', 'ABSENT', 'معذرتی', 'EXCUSED'],
    ['', null, 'محروم', 'DEPRIVED']
  ];
  for (const [label1, code1, label2, code2] of groups) {
    const row = summary.insertRow();
    for (const valueText of [label1, value(first, code1), label2, annual ? value(second, code2) : '']) {
      cell(row, valueText);
    }
  }
}

function attendance(student, term, key, index) {
  const value = student?.[term + '_' + key];
  const mask = student?.[term + '_attendance_mask'];
  return value > 0 || (mask & (1 << index)) ? value : null;
}

function annualInstructionalDays(classroom) {
  const { term1_instructional_days: first, term2_instructional_days: second } = classroom;
  return first != null && second != null ? first + second : null;
}

function renderLedger(page, data, students, offset, subjects, annual) {
  const body = page.querySelector('[data-ledger]');
  const slots = Array.from({ length: 7 }, (_, index) => students[index]);
  const header = (row, value, options = {}) => cell(row, value, { tag: 'th', ...options });
  const rowCount = 7 + subjects.length + 4 + 5;
  function identity(label, display, { first = false, group = false, grouped = false, style = 'id-val' } = {}) {
    const row = body.insertRow();
    row.className = 'row-id';
    if (group) header(row, 'شهرت', { vertical: true, rowspan: 3 });
    header(row, label, { colspan: grouped ? 1 : 2 });
    slots.forEach((student, index) => {
      cell(row, student ? display(student, index) : '', { colspan: 3, tag: first ? 'th' : 'td', style });
      if (index === slots.length - 1) return;
      if (first) cell(row, '', { style: 'spacer-top' });
      if (group) cell(row, '', { style: 'spacer-body', rowspan: rowCount - 1 });
    });
  }
  identity('شماره', (_, index) => number(offset + index + 1), { first: true });
  identity('اسم', student => student.first_name, { group: true, grouped: true });
  identity('نام پدر', student => student.father_name, { grouped: true });
  identity('نام پدر کلان', student => student.grandfather_name, { grouped: true });
  identity('نمبر اساس', student => student.asas_number);
  identity('نمبر تذکره', student => student.national_id, { style: 'tazkira-val' });

  const headings = body.insertRow();
  headings.className = 'row-subheaders';
  header(headings, 'مضامین', { colspan: 2 });
  for (const _ of slots) {
    for (const label of ['چهارونیم‌ماهه', 'سالانه', 'نمرات نهایی']) header(headings, label, { vertical: true });
  }
  function valuesRow(style, label, values, mergeFinal = false, grouped = false, group = false) {
    const row = body.insertRow();
    row.className = style;
    if (group) header(row, 'ضوابط حاضری', { rowspan: 5, vertical: true });
    header(row, label, { colspan: grouped ? 1 : 2 });
    for (const student of slots) {
      values(student).forEach((value, index) => {
        cell(row, value, { colspan: mergeFinal && index === 1 ? 2 : 1 });
      });
    }
  }
  for (const subject of subjects) {
    valuesRow('row-subject', subject.subject_name, student => {
      const marks = subject.subject_id == null ? null
        : student?.report.subjects.find(item => item.subject_id === subject.subject_id);
      return [number(marks?.term1_score), number(marks?.term2_score), number(marks?.final_score)];
    });
  }
  for (const [label, key, style] of [['مجموعه نمرات', 'total_score', 'row-total'], ['اوسط نمرات', 'average_score', 'row-avg']]) {
    valuesRow(style, label, student => [number(student?.report.term_1[key]),
      number(student?.report.term_2?.[key]), annual ? number(student?.report.summary[key]) : '']);
  }
  valuesRow('row-result', 'نتیجه', student => [
    resultNames[student?.report.term_1.result_code], annual ? resultNames[student?.report.summary.result_code] : ''
  ], true);
  valuesRow('row-grade', 'درجه', student => [
    letters[student?.report.term_1.letter_grade_code], annual ? letters[student?.report.summary.letter_grade_code] : ''
  ], true);
  valuesRow('row-att', 'ایام سال تعلیمی', student => [
    student ? number(data.classroom.term1_instructional_days) : '',
    annual && student ? number(data.classroom.term2_instructional_days) : '',
    annual && student ? number(annualInstructionalDays(data.classroom)) : ''
  ], false, true, true);
  Object.entries({ present: 'حاضر', absent: 'غیرحاضر', sick: 'مریض', leave: 'رخصت' })
    .forEach(([key, label], index) => {
      valuesRow('row-att', label, student => {
        const first = attendance(student, 'term1', key, index);
        const second = annual ? attendance(student, 'term2', key, index) : null;
        return [number(first), number(second), first != null && second != null ? number(first + second) : ''];
      }, false, true);
    });
}

function reportAcademicYear(classroom) {
  let year;
  try {
    year = formatAcademicYear(classroom.start_date, classroom.end_date);
  } catch (error) {
    if (!classroom.academic_year_name) throw error;
    year = classroom.academic_year_name;
  }
  return year;
}

function renderResults(data) {
  const annual = data.term === 'TERM_2';
  const year = reportAcademicYear(data.classroom);
  const subjects = Array.from({ length: Math.max(16, data.subjects.length) },
    (_, index) => data.subjects[index] ?? {});
  chunks(data.enrollments, 7).forEach((students, index) => {
    const page = makePage(data);
    fill(page, 'class', 'صنف: ' + data.classroom.name);
    fill(page, 'year', 'سال تعلیمی: ' + year);
    fill(page, 'homeroom', 'نگران صنف: ' + (data.classroom.homeroom_teacher_name ?? ''));
    renderSummary(page, data, annual);
    renderLedger(page, data, students, index * 7, subjects, annual);
    pages.append(page);
  });
}

function periodStatistics(data) {
  const annual = data.term === 'TERM_2';
  const resultCodes = annual
    ? ['PROMOTED', 'REPEAT_CLASS', 'CONDITIONAL', 'EXCUSED', 'DEPRIVED', 'TRANSFERRED_OUT']
    : ['SUCCESSFUL', 'NEEDS_MORE_EFFORT', 'EXCUSED', 'ABSENT'];
  const results = data.enrollments.map(student => student.report.summary.result_code);
  return [
    ['تعداد داخله', data.enrollments.length],
    ['شامل امتحان', data.enrollments.filter(student =>
      (annual ? student.report.term_2 : student.report.term_1)?.graded_subject_count > 0).length],
    ...resultCodes.map(code => [resultNames[code], results.filter(result => result === code).length])
  ];
}

function renderSubjectList(data) {
  const annual = data.term === 'TERM_2';
  const year = reportAcademicYear(data.classroom);
  const subjects = Array.from({ length: Math.max(16, data.subjects.length) }, (_, i) => data.subjects[i] ?? {});
  const attendanceFields = ['present', 'absent', 'sick', 'leave'];
  const stats = periodStatistics(data);

  chunks(data.enrollments, 33).forEach((students, index) => {
    const page = makePage(data);
    fill(page, 'class', 'صنف: ' + data.classroom.name);
    fill(page, 'year', 'سال تعلیمی: ' + year);
    for (const [label, value] of stats) {
      const item = document.createElement('span');
      const count = document.createElement('strong');
      item.textContent = label + ' ';
      count.textContent = number(value);
      item.append(count);
      page.querySelector('[data-stats]').append(item);
    }

    const widths = [6, 21, 21, 21, 14, ...subjects.map(() => 6), 10, 10, 16, 7, 7, 7, 7, 7, 7, 18];
    const totalWidth = widths.reduce((sum, width) => sum + width, 0);
    for (const width of widths) {
      const column = document.createElement('col');
      column.style.width = (width / totalWidth * 100) + '%';
      page.querySelector('colgroup').append(column);
    }
    const head = page.querySelector('thead');
    const top = head.insertRow();
    function header(row, text, colspan = 1, rowspan = 1, vertical = false) {
      cell(row, text ?? '', { tag: 'th', colspan, rowspan, vertical });
    }
    header(top, 'شماره', 1, 2, true);
    header(top, 'شهرت', 3);
    header(top, 'نمبر اساس', 1, 2);
    for (const subject of subjects) header(top, subject.subject_name, 1, 2, true);
    for (const label of ['مجموعه نمرات', 'اوسط نمرات', 'نتیجه', 'درجه']) header(top, label, 1, 2, true);
    header(top, 'ضوابط حاضری', 5);
    header(top, 'ملاحظات', 1, 2);
    const subhead = head.insertRow();
    for (const label of ['نام', 'نام پدر', 'نام پدر کلان']) header(subhead, label);
    for (const label of ['ایام تعلیمی', 'حاضر', 'غیرحاضر', 'مریض', 'رخصت']) header(subhead, label, 1, 1, true);

    const body = page.querySelector('tbody');
    students.forEach((student, rowIndex) => {
      const row = body.insertRow();
      const marks = new Map(student.report.subjects.map(mark => [mark.subject_id, mark]));
      const summary = student.report.summary;
      const days = attendanceFields.map((field, fieldIndex) => {
        const first = attendance(student, 'term1', field, fieldIndex);
        if (!annual) return first;
        const second = attendance(student, 'term2', field, fieldIndex);
        return first == null || second == null ? null : first + second;
      });
      const instruction = annual ? annualInstructionalDays(data.classroom)
        : data.classroom.term1_instructional_days
          ?? (days.every(value => value != null) ? days.reduce((sum, value) => sum + value, 0) : null);
      const values = [
        number(index * 33 + rowIndex + 1), student.first_name, student.father_name, student.grandfather_name,
        student.asas_number, ...subjects.map(subject => {
          const grade = marks.get(subject.subject_id);
          return number(annual ? grade?.final_score : grade?.term1_score);
        }),
        number(summary.total_score), number(summary.average_score), resultNames[summary.result_code],
        letters[summary.letter_grade_code], number(instruction), ...days.map(number), ''
      ];
      for (const value of values) cell(row, value);
    });
    pages.append(page);
  });
}

function renderResultsSummary(data) {
  const annual = data.term === 'TERM_2';
  const classroom = data.classroom;
  const year = reportAcademicYear(classroom);
  const groups = chunks(data.enrollments, 25);
  groups.forEach((students, index) => {
    const page = makePage(data);
    fill(page, 'page-number', number(index + 1));
    fill(page, 'class', 'صنف: ' + classroom.name);
    fill(page, 'year', 'سال تعلیمی: ' + year);
    fill(page, 'page-statement', 'فهرست صنف ' + classroom.name + ' در ' + number(groups.length) + ' ورق ترتیب و تقدیم است.');
    fill(page, 'homeroom', 'امضاء و نام نگران صنف: ' + (classroom.homeroom_teacher_name ?? ''));
    renderSummary(page, data, annual);

    const body = page.querySelector('.kholas-table tbody');
    for (let i = 0; i < 25; i++) {
      const student = students[i];
      const summary = student?.report.summary;
      const row = body.insertRow();
      const values = [
        student ? number(index * 25 + i + 1) : '', student?.first_name,
        student?.father_name, student?.grandfather_name, student?.asas_number,
        student?.national_id, number(summary?.total_score), number(summary?.average_score),
        resultNames[summary?.result_code], letters[summary?.letter_grade_code]
      ];
      values.forEach((value, column) => cell(row, value, { style: column >= 6 ? 'td-bold' : '' }));
    }
    pages.append(page);
  });
}

function renderCover(data) {
  const page = makePage(data);
  fill(page, 'class', data.classroom.name);
  fill(page, 'year', reportAcademicYear(data.classroom));
  fill(page, 'homeroom', data.classroom.homeroom_teacher_name);
  pages.append(page);
}

function renderReview(data) {
  const page = makePage(data);
  const stats = periodStatistics(data);
  fill(page, 'class', 'صنف: ' + data.classroom.name);
  fill(page, 'year', 'سال تعلیمی: ' + reportAcademicYear(data.classroom));
  fill(page, 'homeroom', data.classroom.homeroom_teacher_name);
  for (const field of ['committee_member_1', 'committee_member_2', 'committee_member_3',
    'head_teacher', 'academic_director', 'principal']) {
    fill(page, field.replace(/_/g, '-'), data.settings[field]);
  }
  fill(page, 'student-count', number(data.enrollments.length));
  fill(page, 'list-pages', number(chunks(data.enrollments, 33).length));
  fill(page, 'ledger-pages', number(chunks(data.enrollments, 7).length));
  for (const row of page.querySelectorAll('[data-review-stats]')) {
    row.style.setProperty('--stat-count', stats.length);
    for (const [label, value] of stats) {
      const box = document.createElement('div');
      const title = document.createElement('span');
      const count = document.createElement('span');
      box.className = 'stat-box';
      title.className = 'stat-label';
      title.textContent = label;
      count.className = 'stat-val';
      count.textContent = number(value);
      box.append(title, count);
      row.append(box);
    }
  }
  pages.append(page);
}

function renderResultLists(data) {
  const annual = data.term === 'TERM_2';
  const groups = annual ? [
    ['شاگردان ناکام و محروم', [['REPEAT_CLASS', 'ناکام'], ['DEPRIVED']]],
    ['شاگردان مشروط و معذرتی', [['CONDITIONAL'], ['EXCUSED']]],
    ['شاگردان کامیاب', [['PROMOTED', 'کامیاب']]]
  ] : [
    ['شاگردان نیازمند تلاش بیشتر و غایب', [['NEEDS_MORE_EFFORT'], ['ABSENT']]],
    ['شاگردان معذرتی', [['EXCUSED']]],
    ['شاگردان موفق', [['SUCCESSFUL']]]
  ];
  const students = data.enrollments.map((student, index) => ({
    student, index, code: student.report.summary.result_code
  }));
  const otherCodes = [...new Set(students.map(({ code }) => code))].filter(code =>
    !groups.some(([, results]) => results.some(([key]) => key === code)));
  if (otherCodes.length) {
    groups.push(['شاگردان با سایر وضعیت‌ها', otherCodes.map(code => [code])]);
  }

  const year = reportAcademicYear(data.classroom);
  const pageSize = 51;
  for (const [title, results] of groups) {
    const members = students.filter(({ code }) => results.some(([key]) => key === code));
    const sheets = chunks(members, pageSize);
    sheets.forEach((sheet, pageIndex) => {
      const page = makePage(data);
      fill(page, 'list-title', 'فهرست ' + title);
      fill(page, 'class', 'صنف: ' + data.classroom.name);
      fill(page, 'year', 'سال تعلیمی: ' + year);
      const pageNumber = sheets.length > 1
        ? ' — صفحهٔ ' + number(pageIndex + 1) + ' از ' + number(sheets.length) : '';
      fill(page, 'list-footer', 'فهرست ' + title + ' صنف ' + data.classroom.name + pageNumber);

      const counts = page.querySelector('[data-counts]');
      for (const [code, label] of results) {
        const row = counts.insertRow();
        cell(row, 'تعداد ' + (label ?? resultNames[code] ?? 'بدون نتیجه'));
        cell(row, number(members.filter(member => member.code === code).length), { style: 'count-val' });
      }

      const body = page.querySelector('.list-table tbody');
      for (let slot = 0; slot < pageSize; slot++) {
        const entry = sheet[slot];
        const student = entry?.student;
        const row = body.insertRow();
        cell(row, entry ? number(entry.index + 1) : '', { style: 'td-num' });
        cell(row, [student?.first_name, student?.last_name].filter(Boolean).join(' '), { style: 'td-name' });
        cell(row, student?.father_name, { style: 'td-name' });
        cell(row, student?.grandfather_name, { style: 'td-name' });
        cell(row, student?.asas_number, { style: 'td-asas' });
        cell(row, student?.national_id, { style: 'td-tazkira' });
        row.lastElementChild.dir = 'ltr';
        cell(row, entry ? (resultNames[entry.code] ?? 'بدون نتیجه') : '');
        cell(row, '');
      }
      pages.append(page);
    });
  }
}

async function getReportData(path) {
  const response = await fetch('/api/' + path);
  if (response.status === 401) location.replace('/login.html');
  if (!response.ok) throw new Error('گزارش صنف دریافت نشد.');
  return response.json();
}

async function getCoverData(id) {
  const [classroom, settings] = await Promise.all([
    getReportData('classes/' + id), getReportData('school-settings')
  ]);
  const year = await getReportData('academic-years/' + classroom.academic_year_id);
  return { classroom: { ...classroom, start_date: year.start_date, end_date: year.end_date }, settings };
}

let requiresReview = false;

function blockStalePrint(selector) {
  const notice = document.createElement('p');
  notice.id = 'printReviewNotice';
  notice.hidden = true;
  notice.textContent = 'این نتیجه نیازمند بررسی مجدد است. برای چاپ، نتیجه را در EduPixel دوباره قطعی کنید.';
  const style = document.createElement('style');
  style.textContent = '@media print { ' + selector + ' { display: none !important; } #printReviewNotice { display: block !important; } }';
  document.head.append(style);
  document.body.append(notice);
}

function checkOverflow() {
  if (requiresReview) {
    feedback.textContent = 'ورودی‌ها بعد از قطعی‌سازی تغییر کرده‌اند. برای چاپ رسمی، نتیجه را دوباره قطعی کنید.';
    feedback.classList.add('error');
    return;
  }
  const overflow = [...pages.children].some(page =>
    page.scrollHeight > page.clientHeight + 1 || page.scrollWidth > page.clientWidth + 1
    || [...page.querySelectorAll('.shaga-table, .list-table')].some(table =>
      table.getBoundingClientRect().bottom > table.parentElement.getBoundingClientRect().bottom + 1));
  feedback.textContent = overflow ? 'محتوا از کادر A4 بیرون زده است.' : 'قالب A4 آمادهٔ چاپ است.';
  feedback.classList.toggle('error', overflow);
}

async function load() {
  const query = new URLSearchParams(location.search);
  const id = query.get('class_id');
  const term = query.get('term');
  const kind = document.body.dataset.report;
  const cover = kind === 'cover';
  if (!/^\d+$/.test(id ?? '') || (!cover && !['TERM_1', 'TERM_2'].includes(term))) {
    throw new Error(cover ? 'صنف را در پنل انتخاب کنید.' : 'صنف و دورهٔ امتحان را در پنل انتخاب کنید.');
  }
  const data = cover ? await getCoverData(id) : await getReportData('classes/' + id + '/reports?term=' + term + (['results', 'summary'].includes(kind) ? '&layout=three-years' : kind === 'review' ? '&layout=review' : ''));
  const render = {
    grades: renderGradeSheets, results: renderResults, subjects: renderSubjectList,
    summary: renderResultsSummary, cover: renderCover, review: renderReview,
    'result-lists': renderResultLists
  };
  document.title += ' · ' + data.classroom.name;
  const grade = String(data.classroom.grade_level);
  const grade12 = ['results', 'summary', 'review'].includes(kind) && grade === '12';
  if (kind === 'review' && ['10', '11', '12'].includes(grade)) await renderUpperReview(data, grade12);
  else if (grade12 && kind === 'summary') await renderUpperSummary(data, true);
  else if (grade12) await renderGrade12(data);
  else if (kind === 'summary' && ['10', '11'].includes(grade)) await renderUpperSummary(data, false);
  else if (kind === 'results' && ['10', '11'].includes(grade)) await renderGrade10And11(data);
  else render[kind](data);

  requiresReview = ['results', 'summary', 'review', 'result-lists'].includes(kind) && data.enrollments.some(({report}) =>
    report.term_1_needs_review || ((grade12 || term === 'TERM_2') && report.term_2_needs_review));
  if (grade12) requiresReview ||= data.enrollments.some(student => Object.values(student.history).some(({report}) => report.term_1_needs_review || report.term_2_needs_review));
  printButton.disabled = requiresReview;
  if (requiresReview) blockStalePrint('#reportPages');
  checkOverflow();
  document.fonts.ready.then(checkOverflow);
}

printButton.addEventListener('click', async () => {
  if (requiresReview) return;
  await document.fonts.ready;
  window.print();
});
window.addEventListener('beforeprint', checkOverflow);
load().catch(error => {
  feedback.textContent = error.message;
  feedback.classList.add('error');
});
