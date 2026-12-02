'use strict';

// The adapter depends on the versioned host contract, not the CEF transport.
const modernHost = (() => {
  const api = window.EduPixel?.host;
  let connection = null;
  let connectedProfile = false;
  const modalPages = new Set(['password', 'excel-import']);
  const supported = api?.version === 1 && typeof api.connect === 'function';
  const normalize = value => String(value ?? '').normalize('NFKC')
    .replace(/ي/g, 'ی').replace(/ك/g, 'ک').replace(/[۰-۹٠-٩]/g, digit => String(digit.charCodeAt(0) & 15))
    .replace(/[\u200c\u200d]/g, ' ').trim().toLowerCase();

  function updatePresentation() {
    document.body.classList.toggle('has-desktop-shell', !!connection);
    document.body.classList.toggle('host-profile', connectedProfile);
  }

  function search({ query, scope, limit }) {
    if (!modernReady || modalPages.has(readRoute())) return [];
    const needle = normalize(query);
    if (!needle) return [];
    const max = Math.max(1, Math.min(20, Number(limit) || 20));
    const rows = [];
    const include = id => scope === 'all' || scope === id;
    const append = (id, label, detail, other = '') => {
      if (rows.length < max && normalize([label, detail, other].join(' ')).includes(needle)) {
        rows.push({ id, label: String(label ?? ''), detail: String(detail ?? '') });
      }
    };
    if (include('student') && allowedPage('student-profile')) {
      for (const row of studentTable.rows) {
        append('student:' + row.id, [row.first_name, row.last_name].filter(Boolean).join(' '),
          'دانش‌آموز' + (row.father_name ? ' · ' + row.father_name : ''), row.asas_number);
        if (rows.length >= max) break;
      }
    }
    if (include('class') && allowedPage('dashboard')) {
      for (const row of classTable.rows) {
        const year = academicYearTable.rows.find(item => String(item.id) === String(row.yearId));
        append('class:' + row.id, row.name, 'صنف · ' + (year?.name || ''));
        if (rows.length >= max) break;
      }
    }
    if (include('teacher') && allowedPage('teachers')) {
      for (const row of teacherTable.rows) {
        append('page:teachers', row.fullName, 'استاد', row.username);
        if (rows.length >= max) break;
      }
    }
    if (include('subject') && allowedPage('subjects')) {
      for (const row of subjectTable.rows) {
        append('page:subjects', row.name, 'مضمون');
        if (rows.length >= max) break;
      }
    }
    if (include('page')) {
      for (const [id, page] of Object.entries(pages)) {
        if (!allowedPage(id) || modalPages.has(id) || ['student-profile', 'enrollment-profile'].includes(id)) continue;
        append('page:' + id, page.breadcrumb || page.title.split(' | ')[0], 'صفحات برنامه');
        if (rows.length >= max) break;
      }
    }
    return rows;
  }

  function command(id) {
    if (!modernReady || modalPages.has(readRoute()) || typeof id !== 'string') return;
    if (id === 'profile.open') { modal.show(); return; }
    if (id === 'test.message') { toast('ارتباط با میزبان ادوپیکسل برقرار است.'); return; }
    if (id.startsWith('page:')) {
      const page = id.slice(5);
      if (Object.hasOwn(pages, page) && allowedPage(page) && !['student-profile','enrollment-profile'].includes(page)) navigate(page);
      return;
    }
    if (id.startsWith('student:') && allowedPage('student-profile')) {
      const row = studentTable.rows.find(item => String(item.id) === id.slice(8));
      if (row) openStudentProfile(row.id);
      return;
    }
    if (id.startsWith('class:')) {
      const row = classTable.rows.find(item => String(item.id) === id.slice(6));
      if (!row) return;
      navigate('dashboard');
      workspaceYear.native.value = String(row.yearId);
      workspaceYear.native.dispatchEvent(new Event('change', { bubbles: true }));
      workspaceYear.sync();
      syncWorkspaceChoices();
      classroom.native.value = String(row.id);
      classroom.native.dispatchEvent(new Event('change', { bubbles: true }));
      classroom.sync();
      updateExtendedWorkspace();
    }
  }

  function snapshot(destination) {
    const available = !modalPages.has(destination);
    const searchScopes = [
      { id: 'all', label: 'همه‌جا' },
      { id: 'student', label: 'دانش‌آموزان' },
      { id: 'class', label: 'صنف‌ها' },
      ...(allowedPage('teachers') ? [{ id: 'teacher', label: 'اساتید' }] : []),
      ...(allowedPage('subjects') ? [{ id: 'subject', label: 'مضامین' }] : []),
      { id: 'page', label: 'صفحات برنامه' }
    ];
    return {
      profile: { name: byId('profileName').textContent, username: modernAccount.username, visible: available },
      menus: available ? [
        { id: 'test.navigation', label: 'آزمایش', items: [
          { id: 'page:dashboard', label: 'خانه' },
          { id: 'page:extended', label: 'صفحات گسترده' }
        ] },
        { id: 'test.help', label: 'راهنما', items: [
          { id: 'test.message', label: 'آزمایش ارتباط با میزبان' }
        ] }
      ] : [],
      searchEnabled: available, searchScopes
    };
  }

  let updateSequence = 0;
  async function sync(destination = readRoute()) {
    if (!connection) return;
    const token = ++updateSequence;
    try {
      const ack = await connection.update(snapshot(destination));
      if (token !== updateSequence) return;
      connectedProfile = ack?.profile === true;
      updatePresentation();
    } catch {
      if (token !== updateSequence) return;
      await disconnect();
    }
  }

  async function disconnect() {
    ++updateSequence;
    const current = connection;
    connection = null;
    connectedProfile = false;
    updatePresentation();
    if (current) await current.disconnect().catch(() => {});
  }

  async function connect() {
    if (!supported || !modernReady || connection) return;
    try {
      const candidate = await api.connect({ version: 1, onCommand: command, onSearch: search });
      if (candidate?.version !== 1 || typeof candidate.update !== 'function' || typeof candidate.disconnect !== 'function') {
        if (typeof candidate?.disconnect === 'function') await candidate.disconnect();
        return;
      }
      connection = candidate;
      updatePresentation();
      await sync();
    } catch {
      await disconnect();
    }
  }

  return Object.freeze({ connect, sync, disconnect });
})();
