'use strict';

const format = new Intl.NumberFormat('fa-AF-u-nu-arabext', {maximumFractionDigits: 2, useGrouping: false});
const solar = new Intl.DateTimeFormat('fa-AF-u-ca-persian-nu-arabext', {year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'UTC'});
const resultNames = {
  PROMOTED: 'ارتقا صنف', CONDITIONAL: 'مشروط', REPEAT_CLASS: 'تکرار صنف',
  DEPRIVED: 'محروم', EXCUSED: 'معذرتی', TRANSFERRED_OUT: 'سه‌پارچه'
};
const letterNames = {A: 'الف', B: 'ب', C: 'ج', D: 'د', E: 'هـ'};
const admissionNames = {
  NEW_ADMISSION: 'جدیدالشمول', PLACEMENT: 'سویه', IMMIGRANT: 'مهاجر',
  READMISSION: 'شمولیت مجدد', TRANSFER_IN: 'نقل مکان'
};
const status = document.getElementById('overflowStatus');
const printButton = document.getElementById('printButton');
const pages = document.getElementById('recordPages');
const preview = createPrintPreview(pages);
const pdfExport = bindPdfExport(printButton, checkOverflow);

function number(value) {
  return value == null ? '' : format.format(value);
}

function solarDate(value, yearOnly = false) {
  if (!value) return '';
  const parts = solar.formatToParts(new Date(value + 'T00:00:00Z'));
  const part = key => parts.find(p => p.type === key).value;
  return yearOnly ? part('year') : [part('year'), part('month'), part('day')].join('/');
}

function fillRows(page, selector, values, column = 1) {
  page.querySelectorAll(selector).forEach((row, index) => {
    row.cells[column].textContent = values[index] ?? '';
  });
}

function admissionGrade(membership, registrations) {
  const first = registrations.find(r => r.membership_id === membership.id);
  const known = first && (membership.admission_date
    ? first.start_date <= membership.admission_date && membership.admission_date <= first.end_date
    : membership.admission_year != null &&
      solarDate(first.start_date, true) === number(membership.admission_year));
  return membership.admission_grade ?? (known ? first.grade_level : '');
}

function chunks(values, size) {
  const groups = [];
  for (let i = 0; i < values.length; i += size) groups.push(values.slice(i, i + size));
  return groups.length ? groups : [[]];
}

function fillIdentity(page, student, membership, subsequent, registrations, settings) {
  page.querySelector('[data-setting="province"]').textContent = 'ریاست معارف ' + settings.province;
  page.querySelector('[data-setting="education_office"]').textContent = 'آمریت معارف ' + settings.education_office;
  page.querySelector('[data-setting="school_name"]').textContent = settings.school_name;
  if (student.photo_path) {
    const photo = page.querySelector('.photo-placeholder img');
    photo.hidden = false;
    photo.src = student.photo_path;
  }
  fillRows(page, '.identity tbody tr', [
    [student.first_name, student.last_name].filter(Boolean).join(' '), student.father_name,
    student.grandfather_name, solarDate(student.birth_date, true), student.current_residence,
    student.permanent_residence, student.mother_tongue, student.father_tongue,
    student.electronic_tazkira_number || student.paper_tazkira_number, student.father_tazkira_number,
    student.father_education_level, student.father_occupation, membership.asas_number,
    [student.guardian_name, student.guardian_phone].filter(Boolean).join(' - ')
  ]);
  fillRows(page, '.enrollment tbody tr', [
    membership.admission_letter_number, solarDate(membership.admission_date) || number(membership.admission_year),
    admissionGrade(membership, registrations), admissionNames[membership.admission_type], membership.admission_authority
  ]);
  fillRows(page, '.enrollment tbody tr', [
    membership.dismissal_letter_number, solarDate(membership.dismissed_at), '', '', membership.dismissal_authority
  ], 2);
  fillRows(page, '.relatives tbody tr', [student.brother_name, student.paternal_uncle_name,
    student.maternal_uncle_name, student.paternal_cousin_name, student.maternal_cousin_name]);
  page.querySelectorAll('.history tbody tr').forEach((row, i) => {
    const member = subsequent[i - 2];
    if (!member) return;
    row.cells[0].textContent = member.asas_number;
    row.cells[1].textContent = [settings.school_name, member.admission_grade].filter(Boolean).join(' - ');
  });
}

function fillResultPage(page, subjects, results, subjectOffset) {
  const table = page.querySelector('.results tbody');
  function setColumns(row, values) {
    const start = row.cells.length - 14;
    values.forEach((value, i) => { row.cells[start + i].textContent = value ?? ''; });
  }
  setColumns(table.querySelector('.year-row'), results.map(r => solarDate(r.start_date, true)));
  setColumns(table.querySelector('.grade-row'), results.map(r => /^\d+$/.test(r.grade_level) ? number(r.grade_level) : r.grade_level));
  const summary = table.querySelector('.summary-row');
  for (let i = 0; i < 26; i++) {
    const subject = subjects[i];
    const row = document.createElement('tr');
    row.className = 'subject-row' + (i === 0 ? ' group-start' : '');
    row.insertCell().textContent = number(subjectOffset + i + 1);
    const label = document.createElement('th');
    label.scope = 'row';
    label.textContent = subject?.name ?? '';
    row.append(label);
    for (let j = 0; j < 14; j++)
      row.insertCell().textContent = subject ? number(results[j]?.scores[subject.id]) : '';
    table.insertBefore(row, summary);
  }
  for (const row of table.querySelectorAll('[data-result]')) {
    const key = row.dataset.result;
    setColumns(row, results.map(r => {
      if (key === 'result_code') return r.result_code === 'PROMOTED' && String(r.grade_level) === '12'
        ? 'فارغ' : resultNames[r.result_code];
      if (key === 'letter_grade_code') return letterNames[r.letter_grade_code];
      return number(r[key]);
    }));
  }
}

function pageOverflows(page) {
  return page.scrollHeight > page.clientHeight + 1 || page.scrollWidth > page.clientWidth + 1;
}
function checkOverflow() {
  if (!preview.ready) return;
  const overflow = [...pages.children].some(pageOverflows);
  status.textContent = overflow ? 'محتوا از کادر A4 بیرون زده است.' : 'قالب A4 آمادهٔ چاپ است.';
  status.classList.toggle('error', overflow);
}
async function get(path) {
  const response = await fetch('/api/' + path);
  if (response.status === 401) location.replace('/login.html');
  if (!response.ok) throw new Error('دریافت کارت سوانح با خطا روبه‌رو شد.');
  return response.json();
}

async function load() {
  const query = new URLSearchParams(location.search);
  const id = query.get('student_id');
  const membershipId = query.get('membership_id');
  if (!/^\d+$/.test(id ?? '') || !/^\d+$/.test(membershipId ?? ''))
    throw new Error('شناسهٔ شاگرد یا عضویت نامعتبر است.');
  const [record, settings] = await Promise.all([
    get('students/' + id + '/record?membership_id=' + membershipId), get('school-settings')
  ]);
  const {student, membership, newer_memberships, registrations, subjects, results} = record;
  const identity = pages.firstElementChild;
  const resultTemplate = pages.lastElementChild;
  // Keep the two original sheets for normal records; repeat a sheet only if its capacity is exceeded.
  pages.replaceChildren();
  for (const group of chunks(newer_memberships, 5)) {
    const page = identity.cloneNode(true);
    page.removeAttribute('id');
    fillIdentity(page, student, membership, group, registrations, settings);
    pages.append(page);
    await preview.checkpoint();
  }
  for (const group of chunks(results, 14)) {
    let offset = 0;
    for (const subjectGroup of chunks(subjects, 26)) {
      const page = resultTemplate.cloneNode(true);
      page.removeAttribute('id');
      fillResultPage(page, subjectGroup, group, offset);
      pages.append(page);
      offset += 26;
      await preview.checkpoint();
    }
  }
  await preview.finish(pageOverflows);
  printButton.disabled = false;
  pdfExport.sync();
  checkOverflow();
}

printButton.addEventListener('click', async () => {
  if (!preview.ready) return;
  await document.fonts.ready;
  await Promise.all([...pages.querySelectorAll('img[src]')].map(img => img.decode().catch(() => {})));
  checkOverflow();
  window.print();
});
window.addEventListener('beforeprint', checkOverflow);
load().catch(error => {
  preview.fail(error);
  status.textContent = error.message;
  status.classList.add('error');
});
