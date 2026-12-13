
    const iconNames = {
      settings: 'settings-01', calendar: 'calendar-03', teacher: 'teacher',
      school: 'school', subjects: 'book-open-01', people: 'user-group',
      register: 'user-add-01', attendance: 'calendar-check-in-01', grades: 'notebook-01',
      print: 'printer', key: 'key-01', logout: 'logout-01', close: 'cancel-01',
      profile: 'user-03', next: 'arrow-left-01', home: 'home-01', add: 'add-01', back: 'arrow-right-01', edit: 'edit-02', help: 'help-circle'
    };
    const workflow = [
      ['school-settings', 'پیکربندی مکتب', 'settings'],
      ['teachers', 'اساتید', 'teacher'],
      ['academic-years', 'سال تحصیلی', 'calendar'],
      ['classes', 'کلاس‌ها', 'school'],
      ['subjects', 'دروس', 'subjects'],
      ['class-subjects', 'دروس کلاس‌ها', 'subjects'],
      ['students', 'دانش‌آموزان', 'people'],
      ['enrollments', 'ثبت‌نام', 'register'],
      ['attendance', 'ضوابط حاضری', 'attendance'],
      ['grades', 'نمرات', 'grades'],
      ['print', 'برگه‌های اداری', 'print'],
      ['users', 'کاربران', 'key']
    ];
    const account = [
      ['settings', 'تنظیمات', 'settings'],
      ['help', 'راهنما', 'help'],
      ['password', 'تغییر گذرواژه', 'key'],
      ['logout', 'خروج از حساب کاربری', 'logout']
    ];
    const actions = [
      ['grades/bulk', 'نمرات دانش‌آموزان', 'grades'],
      ['attendance/bulk', 'ضوابط حاضری دانش‌آموزان', 'attendance'],
      ['enrollments', 'ثبت‌نام‌های دانش‌آموزان', 'register'],
      ['print', 'برگه‌های اداری', 'print']
    ];
    const setupSteps = [
      {
        description: 'برای شروع فعالیت، اول اساتید را بسازید.',
        action: ['teachers/new', 'ایجاد اساتید', 'teacher'],
        destination: 'teachers'
      },
      {
        description: 'پس از آن سال تحصیلی که می‌خواهید اطلاعات مربوط به آن سال شود را بسازید.',
        action: ['academic-years/new', 'ایجاد سال تحصیلی', 'calendar'],
        destination: 'academic-years'
      },
      {
        description: 'پس از آن کلاس مربوط را بسازید. از همین بخش می‌توانید هر کلاس را به‌صورت چند گروه بسازید، مانند نهم الف، نهم ب و دیگر موارد.',
        action: ['classes/new', 'ایجاد کلاس', 'school'],
        destination: 'class-records'
      },
      {
        description: 'پس از آن اقدام به ساخت اسامی دروس موجود کنید. در این بخش فقط دروس یکتا را بسازید، مانند ریاضی، دری و دیگر موارد. دقت کنید دروس را تکراری نسازید، مانند ریاضی نهم، ریاضی دهم و دیگر موارد؛ بلکه یکتا بسازید.',
        action: ['subjects/new', 'ایجاد درس', 'subjects'],
        destination: 'subjects'
      },
      {
        description: 'سپس، دروس را به کلاس‌های مختلف متصل نموده و اساتید اختصاصی تعیین کنید. مانند درس ریاضی برای صنف نهم الف، استاد رضایی؛ درس ریاضی برای صنف دهم ب، استاد اکبری.',
        action: ['class-subjects/new', 'اتصال دروس به کلاس‌ها', 'subjects'],
        destination: 'class-subjects'
      }
    ];
    const studentSetupSteps = [
      {
        description: 'برای شروع فعالیت، اطمینان حاصل کنید که مراحل مربوط به تنظیم کلاس‌ها را انجام داده‌اید.',
        action: ['guide/classes', 'صفحه مراحل تنظیم کلاس‌ها', 'school'],
        destination: 'classes'
      },
      {
        description: 'در گام نخست، اطلاعات ثابت دانش‌آموزان که اطلاعات هویتی آنها می‌باشند و تا آخر دوره تحصیل بروز نمی‌شوند را ثبت کنید، مانند علی محمدی، زهرا صادقی و دیگر موارد.',
        action: ['students/new', 'ثبت اطلاعات هویتی دانش‌آموز', 'people'],
        destination: 'student-records'
      },
      {
        description: 'در گام بعدی، برای اینکه سامانه بتواند تشخیص دهد هر دانش‌آموز مربوط کدام کلاس در کدام سال تحصیلی است، دانش‌آموز را باید در کلاس‌هایی که در بخش مراحل تنظیم کلاس‌ها ساخته‌اید ثبت‌نام کنید. مانند: علی احمدی ثبت‌نام سال ۱۴۰۳ در کلاس نهم ب، زهرا صادقی ثبت‌نام کلاس پنجم الف در سال ۱۴۰۳.',
        action: ['enrollments/new', 'ثبت‌نام دانش‌آموز در کلاس', 'register'], destination:'enrollments'
      },
      {
        description: 'سپس، از طریق بخش ضوابط حاضری، می‌توانید ضوابط حاضری دانش‌آموز را مدیریت کنید. مانند: علی احمدی، حاضر ۱۰ روز، غیر حاضر ۱ روز، مریض صفر روز، رخصت ۰ روز در دوره چهارونیم ماه. علی احمدی حاضر ۲۰ روز، غیر حاضر ۲ روز، مریض ۳ روز، رخصت ۱ روز در دوره سالانه.',
        action: ['attendance/manage', 'ثبت و مدیریت ضوابط حاضری دانش‌آموز', 'attendance'], destination:'attendance'
      },
      {
        description: 'سپس می‌توانید نمرات دانش‌آموز را به تفکیک دوره چهارونیم ماهه و سالانه ثبت و مدیریت کنید:',
        action: ['grades/manage', 'ثبت و مدیریت نمرات دانش‌آموز', 'grades'], destination:'grades'
      }
    ];
    const extendedGroups = [
      [
        ['report/cover', 'جلد جدول نتایج', 'subjects'],
        ['report/results', 'جدول نتایج', 'grades'],
        ['report/opinion', 'برگه نظریه', 'print'],
        ['report/result-list', 'فهرست جدول نتیجه', 'grades'],
        ['report/subject-list', 'فهرست مضمون‌وار', 'subjects'],
        ['report/students-by-result', 'فهرست دانش‌آموزان به تفکیک نتیجه', 'people']
      ],
      [
        ['report/grade12-summary', 'آمار عمومی نتایج کلاس‌های دوازدهم', 'grades'],
        ['report/grade12-single', 'آمار تکی نتایج کلاس دوازدهم', 'grades']
      ],
      [
        ['report/marks-slip', 'شقه نمرات', 'print']
      ]
    ];
    const byId = id => document.getElementById(id);
    const icon = (name, small = false) => '<span class="icon' + (small ? ' small' : '') + '" aria-hidden="true"><i class="hgi hgi-stroke hgi-' + iconNames[name] + '"></i><svg viewBox="0 0 24 24"><use href="#' + name + '"></use></svg></span>';
    const List = {
      renderRows(rows, variant = 'section') {
        return rows.map(([id, label, symbol]) => '<button type="button" class="ui-list-row' + (id === 'logout' ? ' logout' : '') + '" data-target="' + id + '">' + icon(symbol) + '<span class="ui-list-label">' + label + '</span>' + (variant === 'actions' ? icon('next', true) : '') + '</button>').join('');
      },
      renderGroups(groups) {
        return groups.map(rows => '<div class="ui-list ui-list--section">' + this.renderRows(rows) + '</div>').join('');
      },
      createAction({ label, symbol, detail, checked, onClick }) {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'ui-list-row';
        button.innerHTML = icon(symbol);
        const text = document.createElement('span');
        text.className = 'ui-list-label';
        text.textContent = label;
        if (detail) {
          const secondary = document.createElement('span');
          secondary.className = 'ui-list-label-detail';
          secondary.textContent = detail;
          text.append(secondary);
        }
        button.append(text);
        if (typeof checked === 'boolean') {
          button.setAttribute('role', 'switch');
          button.setAttribute('aria-checked', String(checked));
          const mark = document.createElement('span');
          mark.className = 'ui-switch-mark';
          mark.setAttribute('aria-hidden', 'true');
          button.append(mark);
        } else {
          button.insertAdjacentHTML('beforeend', icon('next', true));
        }
        button.addEventListener('click', onClick);
        return button;
      }
    };
    const workflowGroups = [
      workflow.slice(0, 2),
      [...workflow.slice(2, 6), ['timetable','برنامه زمانی','calendar']],
      workflow.slice(6, 10),
      workflow.slice(10, 11),
      workflow.slice(11)
    ];
    const accountGroups = [account.slice(0, 1), account.slice(1)];
    byId('workflowMenu').innerHTML = List.renderGroups(workflowGroups);
    byId('accountMenu').innerHTML = List.renderGroups(accountGroups);
    byId('quickActions').innerHTML = List.renderRows(actions, 'actions');
    byId('extendedActions').innerHTML = extendedGroups.map(group => '<div class="ui-list ui-list--actions">' + List.renderRows(group, 'actions') + '</div>').join('');
    const Guide = {
      render(container, steps, completion) {
        const fragment = document.createDocumentFragment();
        steps.forEach(step => {
          const section = document.createElement('section');
          section.className = 'setup-step';
          const description = document.createElement('p');
          description.textContent = step.description;
          const actionList = document.createElement('div');
          actionList.className = 'ui-list ui-list--actions';
          actionList.innerHTML = List.renderRows([step.action], 'actions');
          section.append(description, actionList);
          fragment.append(section);
        });
        const complete = document.createElement('p');
        complete.className = 'setup-complete';
        complete.textContent = completion;
        fragment.append(complete);
        container.replaceChildren(fragment);
      }
    };
    Guide.render(byId('classSetupGuide'), setupSteps, 'تبریک! شما کلاس‌های خود را موفقانه ساختید! :)');
    Guide.render(byId('studentSetupGuide'), studentSetupSteps, 'تبریک! شما موفقانه دانش‌آموز ساختید و اطلاعات کامل آن را مدیریت کردید!');
    byId('classActions').innerHTML = List.renderRows([...setupSteps.map(step => step.destination === 'class-records' ? ['class-records','کلاس‌ها','school'] : step.action), ['timetable','برنامه زمانی','calendar']], 'actions');
    byId('studentActions').innerHTML = List.renderRows(studentSetupSteps.slice(1).map(step => step.destination === 'student-records' ? ['student-records','اطلاعات هویتی دانش‌آموزان','people'] : step.destination === 'enrollments' ? ['enrollments','ثبت‌نام‌ها','register'] : step.action), 'actions');
    const pageHelp = new Map();
    for (const main of document.querySelectorAll('main')) {
      const content = [...main.querySelectorAll(':scope > .ui-operation-intro:not(.ui-workspace-caption), :scope > .ui-subject-examples, :scope > .extended-intro')];
      if (content.length) {
        pageHelp.set(main, content);
        content.forEach(node => node.remove());
      }
    }
    for (const [id, steps] of [['classes-page', setupSteps], ['students-page', studentSetupSteps]]) {
      pageHelp.set(byId(id), steps.map(step => {
        const p = document.createElement('p'); p.textContent = step.description; return p;
      }));
    }
    for (const id of ['classes-page', 'students-page', 'extended-page']) {
      const page = byId(id), heading = page.querySelector('h1');
      const bar = document.createElement('div'); bar.className = 'ui-hub-heading';
      heading.before(bar); bar.append(heading);
      const button = document.createElement('button');
      button.type = 'button'; button.className = 'ui-icon-button'; button.dataset.icon = 'help';
      button.setAttribute('aria-label', 'راهنمای صفحه'); button.setAttribute('aria-haspopup', 'dialog');
      button.setAttribute('aria-controls', 'pageHelpModal');
      button.addEventListener('click', () => showPageHelp(page, button));
      bar.append(button);
    }
    document.querySelectorAll('[data-icon]').forEach(el => el.innerHTML = icon(el.dataset.icon));
    function updateIcons() {
      document.querySelectorAll('.icon').forEach(el => {
        const i = el.querySelector('i');
        const glyph = getComputedStyle(i, '::before').content;
        const family = getComputedStyle(i).fontFamily;
        if (glyph && !['none', 'normal', '""'].includes(glyph) && document.fonts.check('20px ' + family)) el.classList.add('font-ready');
      });
    }
    if (document.fonts) document.fonts.ready.then(updateIcons);
    window.addEventListener('load', updateIcons);
    class SelectComponent {
      static active = null;

      constructor(field) {
        this.field = field;
        this.native = field.querySelector('select');
        this.label = field.querySelector('label');
        this.label.id = this.native.id + '-label';
        this.button = document.createElement('button');
        this.button.type = 'button';
        this.button.className = 'ui-select-trigger';
        this.button.id = this.native.id + '-trigger';
        this.button.setAttribute('role', 'combobox');
        this.button.setAttribute('aria-haspopup', 'listbox');
        this.button.setAttribute('aria-expanded', 'false');
        this.valueNode = document.createElement('span');
        this.valueNode.className = 'ui-select-value';
        this.valueNode.id = this.native.id + '-value';
        this.button.setAttribute('aria-labelledby', this.label.id + ' ' + this.valueNode.id);
        this.button.append(this.valueNode);
        this.panel = document.createElement('div');
        this.panel.className = 'ui-select-popup';
        this.panel.id = this.native.id + '-listbox';
        this.panel.setAttribute('role', 'listbox');
        this.panel.setAttribute('aria-labelledby', this.label.id);
        this.panel.hidden = true;
        this.button.setAttribute('aria-controls', this.panel.id);
        this.field.append(this.button);
        this.native.hidden = true;
        this.label.htmlFor = this.button.id;
        this.field.classList.add('is-enhanced');
        (field.closest('dialog') || document.body).append(this.panel);
        this.native.addEventListener('change', () => this.sync());
        this.button.addEventListener('click', () => this.isOpen ? this.close() : this.open());
        this.button.addEventListener('keydown', event => this.onKey(event));
        this.panel.addEventListener('pointerdown', event => {
          if (event.target.closest('[role="option"]') && event.pointerType === 'mouse') event.preventDefault();
        });
        this.panel.addEventListener('click', event => {
          const row = event.target.closest('[role="option"]');
          if (row && row.getAttribute('aria-disabled') !== 'true') this.choose(Number(row.dataset.index));
        });
        this.sync();
      }
      get isOpen() { return !this.panel.hidden; }
      get value() { return this.native.value; }
      focus() { this.button.focus(); }

      sync() {
        const option = this.native.options[this.native.selectedIndex];
        this.valueNode.textContent = option ? option.label : '';
        this.button.title = this.valueNode.textContent;
        this.button.disabled = this.native.disabled;
        if (this.isOpen) {
          this.renderOptions();
          this.place();
        }
      }

      renderOptions() {
        this.panel.replaceChildren();
        this.highlightedRow = null;
        this.rows = Array.from(this.native.options, (option, index) => {
          const row = document.createElement('div');
          row.className = 'ui-select-option';
          row.id = this.panel.id + '-' + index;
          row.dataset.index = index;
          row.setAttribute('role', 'option');
          row.setAttribute('aria-selected', String(index === this.native.selectedIndex));
          if (option.disabled) row.setAttribute('aria-disabled', 'true');
          const text = document.createElement('span');
          text.textContent = option.label;
          row.append(text);
          const check = document.createElement('span');
          check.className = 'ui-option-check';
          check.setAttribute('aria-hidden', 'true');
          check.textContent = '✓';
          row.append(check);
          this.panel.append(row);
          return row;
        });
      }

      viewport() {
        const viewport = window.visualViewport;
        return viewport
          ? { left: viewport.offsetLeft, top: viewport.offsetTop, width: viewport.width, height: viewport.height }
          : { left: 0, top: 0, width: document.documentElement.clientWidth, height: window.innerHeight };
      }

      place() {
        if (!this.isOpen) return;
        const view = this.viewport();
        const trigger = this.field.getBoundingClientRect();
        const margin = 8;
        const gap = 4;
        const bottomEdge = view.top + view.height - margin;
        const rightEdge = view.left + view.width - margin;
        if (trigger.bottom < view.top || trigger.top > bottomEdge || trigger.right < view.left || trigger.left > rightEdge) {
          this.close();
          return;
        }
        const width = Math.max(0, Math.min(Math.max(200, trigger.width), view.width - margin * 2));
        const left = Math.max(view.left + margin, Math.min(trigger.right - width, rightEdge - width));
        const below = Math.max(0, bottomEdge - trigger.bottom - gap);
        const above = Math.max(0, trigger.top - view.top - margin - gap);
        this.panel.style.width = width + 'px';
        this.panel.style.maxHeight = '300px';
        const idealHeight = Math.min(this.panel.scrollHeight + 2, 300);
        const up = below < idealHeight && above > below;
        const available = up ? above : below;
        if (available < 36) {
          this.close();
          return;
        }
        this.panel.style.left = left + 'px';
        this.panel.style.maxHeight = Math.min(300, available) + 'px';
        this.panel.style.top = (up ? trigger.top - gap - this.panel.offsetHeight : trigger.bottom + gap) + 'px';
        this.panel.dataset.placement = up ? 'top' : 'bottom';
      }

      open() {
        if (this.button.disabled || !this.native.options.length) return;
        if (SelectComponent.active && SelectComponent.active !== this) SelectComponent.active.close();
        SelectComponent.active = this;
        this.renderOptions();
        this.panel.hidden = false;
        this.button.setAttribute('aria-expanded', 'true');
        this.field.classList.add('is-open');
        this.place();
        if (!this.isOpen) return;
        const first = this.native.selectedIndex;
        this.highlight(first >= 0 && !this.native.options[first].disabled ? first : this.enabledIndices()[0]);
      }

      close() {
        this.panel.hidden = true;
        if (this.rows) { this.panel.replaceChildren(); this.rows = null; this.highlightedRow = null; }
        this.button.setAttribute('aria-expanded', 'false');
        this.button.removeAttribute('aria-activedescendant');
        this.field.classList.remove('is-open');
        if (SelectComponent.active === this) SelectComponent.active = null;
      }

      choose(index) {
        if (!this.native.options[index] || this.native.options[index].disabled) return;
        const different = this.native.selectedIndex !== index;
        this.native.selectedIndex = index;
        this.close();
        this.sync();
        this.focus();
        if (different) {
          this.native.dispatchEvent(new Event('input', { bubbles: true }));
          this.native.dispatchEvent(new Event('change', { bubbles: true }));
        }
      }

      enabledIndices() {
        return Array.from(this.native.options).map((option, index) => option.disabled ? -1 : index).filter(index => index >= 0);
      }

      highlight(index) {
        if (!this.rows || !this.rows[index]) return;
        this.index = index;
        if (this.highlightedRow !== this.rows[index]) {
          this.highlightedRow?.classList.remove('is-highlighted');
          this.highlightedRow = this.rows[index];
          this.highlightedRow.classList.add('is-highlighted');
        }
        const row = this.rows[index];
        this.button.setAttribute('aria-activedescendant', row.id);
        if (row.offsetTop < this.panel.scrollTop) this.panel.scrollTop = row.offsetTop;
        else if (row.offsetTop + row.offsetHeight > this.panel.scrollTop + this.panel.clientHeight) {
          this.panel.scrollTop = row.offsetTop + row.offsetHeight - this.panel.clientHeight;
        }
      }

      onKey(event) {
        const key = event.key;
        if (key === 'Tab') { this.close(); return; }
        if (key === 'Escape' && this.isOpen) { event.preventDefault(); event.stopPropagation(); this.close(); return; }
        if (key === 'Enter' && !this.isOpen && this.field.closest('.ui-data-grid')) return;
        if (key === 'Enter' || key === ' ') {
          event.preventDefault();
          this.isOpen ? this.choose(this.index) : this.open();
          return;
        }
        const indices = this.enabledIndices();
        if (!indices.length) return;
        if (['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(key)) {
          event.preventDefault();
          if (!this.isOpen) { this.open(); return; }
          const pos = indices.indexOf(this.index);
          const next = key === 'Home' ? 0 : key === 'End' ? indices.length - 1
            : Math.max(0, Math.min(indices.length - 1, pos + (key === 'ArrowDown' ? 1 : -1)));
          this.highlight(indices[next]);
        } else if (key.length === 1 && !event.ctrlKey && !event.altKey && !event.metaKey) {
          clearTimeout(this.searchTimer);
          this.searchText = (this.searchText || '') + key.toLocaleLowerCase();
          this.searchTimer = setTimeout(() => this.searchText = '', 650);
          const match = indices.find(index => this.native.options[index].label.toLocaleLowerCase().startsWith(this.searchText));
          if (match !== undefined) {
            event.preventDefault();
            if (!this.isOpen) this.open();
            this.highlight(match);
          }
        }
      }

      destroy() {
        this.close();
        clearTimeout(this.searchTimer);
        this.panel.remove();
      }

      static mount(root = document) {
        return Array.from(root.querySelectorAll('[data-ui-select]'), field => new SelectComponent(field));
      }
    }

    document.addEventListener('pointerdown', event => {
      const current = SelectComponent.active;
      if (current && !current.field.contains(event.target) && !current.panel.contains(event.target)) current.close();
    });
    document.addEventListener('focusin', event => {
      const current = SelectComponent.active;
      if (current && !current.field.contains(event.target) && !current.panel.contains(event.target)) current.close();
    });
    const repositionSelect = () => SelectComponent.active && SelectComponent.active.place();
    window.addEventListener('resize', repositionSelect);
    window.addEventListener('scroll', event => {
      const current = SelectComponent.active;
      if (current && event.target !== current.panel) current.place();
    }, true);
    if (window.visualViewport) {
      window.visualViewport.addEventListener('resize', repositionSelect);
      window.visualViewport.addEventListener('scroll', repositionSelect);
    }

    class ModalComponent {
      constructor(element) {
        this.element = element;
        this.closeButton = element.querySelector('[data-modal-close]');
        if (this.closeButton) this.closeButton.addEventListener('click', () => this.close());
        element.addEventListener('click', event => {
          if (event.target !== element) return;
          const rect = element.getBoundingClientRect();
          if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) this.close();
        });
        element.addEventListener('close', () => {
          if (SelectComponent.active && element.contains(SelectComponent.active.field)) SelectComponent.active.close();
          document.body.style.overflow = document.querySelector('dialog[open]') ? 'hidden' : '';
          if (this.trigger && this.trigger.getClientRects().length) this.trigger.focus();
        });
      }
      get open() { return this.element.open; }
      show(trigger) {
        if (this.open) return;
        if (SelectComponent.active) SelectComponent.active.close();
        this.trigger = trigger || document.activeElement;
        this.previousOverflow = document.body.style.overflow;
        this.element.showModal();
        const content = this.element.querySelector('.ui-modal-content');
        if (content) content.scrollTop = 0;
        document.body.style.overflow = 'hidden';
        if (this.closeButton) this.closeButton.focus();
      }
      close() {
        if (SelectComponent.active && this.element.contains(SelectComponent.active.field)) SelectComponent.active.close();
        if (this.open) this.element.close();
      }
    }

    const selectors = SelectComponent.mount();
    const classroom = selectors.find(component => component.native.id === 'classroom');
    const workspaceYear = selectors.find(component => component.native.id === 'workspaceYear');
    const term = selectors.find(component => component.native.id === 'term');
    function updateExtendedWorkspace() {
      const status = byId('extendedWorkspace');
      if (!classroom.value) {
        status.textContent = 'هنوز صنف و سال تحصیلی را انتخاب نکرده‌اید.';
        return;
      }
      const classOption = classroom.native.options[classroom.native.selectedIndex];
      const className = classOption.label;
      const year = workspaceYear.native.selectedOptions[0]?.label || '';
      const period = term.value === 'TERM_1' ? 'چهار و نیم ماه' : term.native.options[term.native.selectedIndex].label;
      const classLabel = document.createElement('strong');
      classLabel.textContent = className + (year ? ' سال تعلیمی ' + year : '');
      const periodLabel = document.createElement('strong');
      periodLabel.textContent = period;
      status.replaceChildren('شما درون محیط کاری کلاس ', classLabel, ' در دوره ', periodLabel, ' هستید.');
    }
    classroom.native.addEventListener('change', updateExtendedWorkspace);
    term.native.addEventListener('change', updateExtendedWorkspace);
    updateExtendedWorkspace();
    const pageHelpModal = new ModalComponent(byId('pageHelpModal'));
    function showPageHelp(page, trigger) {
      const content = pageHelp.get(page);
      if (!content) return;
      byId('pageHelpTitle').textContent = 'راهنما — ' + (page.getAttribute('aria-label') || page.querySelector('h1')?.textContent || '');
      byId('pageHelpContent').replaceChildren(...content.map(node => node.cloneNode(true)));
      pageHelpModal.show(trigger);
    }
    const modal = new ModalComponent(byId('profileModal'));
    const trigger = byId('profileButton');
    trigger.addEventListener('click', () => modal.show(trigger));
    class EditableTable {
      static instances = [];

      constructor({ container, body, empty, actions, columns, rows = [], createRow, prepareCommit, validateRow, prepareValidation, onCommit, onInvalid, onCancel, onRowOpen, rowLinkKey = 'first_name', rowLinkHash, fixedRows = false, pageSize = 0, appendGuard, appendAction, appendOnly = false }) {
        Object.assign(this, { container, body, empty, actions, columns, rows, createRow, prepareCommit, validateRow, prepareValidation, onCommit, onInvalid, onCancel, onRowOpen, rowLinkKey, rowLinkHash, fixedRows, pageSize, appendGuard, appendAction, appendOnly });
        EditableTable.instances.push(this);
        this.draft = null;
        this.selection = null;
        this.pageIndex = 0;
        this.selectionRows = new Map();
        this.implicitRows = new Map();
        this.table = body.closest('table');
        this.gridPage = container.closest('main');
        this.gridPage.classList.add('ui-grid-page');
        container.classList.add('ui-data-grid');
        container.parentElement.classList.add('ui-grid-content');
        this.columnGroup = document.createElement('colgroup');
        this.table.prepend(this.columnGroup);
        this.initGridSurface();
        container.addEventListener('click', event => this.onBlankGridClick(event));
        body.addEventListener('keydown', event => this.onGridKey(event));
        this.editors = [];
        this.controls = [];
        container.addEventListener('ui-table:edit', () => this.beginEdit());
        container.addEventListener('ui-table:add', () => this.addRow());
        container.addEventListener('ui-table:commit', () => this.commit());
        container.addEventListener('ui-table:cancel', () => this.cancel());
        this.confirmButton = actions.querySelector('[data-table-confirm]');
        this.confirmLabel = this.confirmButton.textContent;
        this.confirmButton.addEventListener('click', () => this.selection ? this.selection.confirm([...this.selection.ids]) : this.commit());
        const selectRow = event => {
          if (!this.selection) return;
          const row = event.target.closest('tr[aria-selected]');
          const entry = row && this.selectionRows.get(row.dataset.record);
          if (!entry || entry.element !== row) return;
          if (event.type === 'keydown') {
            if (event.key !== ' ' && event.key !== 'Enter') return;
            event.preventDefault();
          }
          this.toggleSelection(entry.id);
        };
        body.addEventListener('click', selectRow);
        body.addEventListener('keydown', selectRow);
        actions.querySelector('[data-table-cancel]').addEventListener('click', () => this.selection ? this.endSelection() : this.cancel());
        this.render();
      }

      get editing() { return this.draft !== null; }
      get pageCount() { return this.pageSize ? Math.max(1, Math.ceil(this.rows.length / this.pageSize)) : 1; }

      visibleRows(data) {
        if (this.editing || !this.pageSize) return data;
        this.pageIndex = Math.max(0, Math.min(this.pageIndex, this.pageCount - 1));
        const start = this.pageIndex * this.pageSize;
        return data.slice(start, start + this.pageSize);
      }

      updateSelectionCount() {
        const label = this.selection ? this.confirmLabel + ' (' + this.selection.ids.size.toLocaleString('fa-AF') + ')' : this.confirmLabel;
        if (this.confirmButton.textContent !== label) this.confirmButton.textContent = label;
      }

      syncGridColumns() {
        const widths = this.columns.map(column => {
          if (column.key === 'photo') return 126;
          if (column.key === 'avatar') return 78;
          if (column.key === 'id') return 78;
          if (column.key === 'studentId' || column.key === 'student') return 200;
          if (column.key === 'exception') return 100;
          if (column.type === 'number' || column.inputMode === 'numeric') return 112;
          return 164;
        });
        const signature = widths.join(',');
        if (signature === this.gridSignature) return;
        this.gridSignature = signature;
        let total = 0;
        const length = n => 'calc(var(--ui-scale) * ' + n + 'px)';
        this.columnGroup.replaceChildren(...widths.map(width => {
          const col = document.createElement('col'); col.style.width = length(width);
          total += width; return col;
        }));
        this.table.style.setProperty('--grid-table-width', length(total));
      }

      initGridSurface() {
        const ns = 'http://www.w3.org/2000/svg';
        this.gridSurface = document.createElement('div');
        this.gridSurface.className = 'ui-grid-surface';
        const lines = document.createElementNS(ns, 'svg');
        lines.setAttribute('class', 'ui-grid-lines');
        lines.setAttribute('aria-hidden', 'true');
        lines.setAttribute('focusable', 'false');
        this.gridPath = document.createElementNS(ns, 'path');
        lines.append(this.gridPath);
        this.table.before(this.gridSurface);
        this.gridSurface.append(lines, this.table);
        this.gridObserver = new ResizeObserver(() => this.scheduleGridLines());
        this.gridObserver.observe(this.gridSurface);
        this.gridObserver.observe(this.table);
      }

      scheduleGridLines() {
        if (!this.gridSurface || this.gridFrame) return;
        this.gridFrame = requestAnimationFrame(() => {
          this.gridFrame = 0;
          this.paintGridLines();
        });
      }

      gridColumnBounds(table = this.table.getBoundingClientRect()) {
        const rtl = getComputedStyle(this.table).direction === 'rtl';
        const count = this.columnGroup.children.length;
        const headers = this.table.tHead?.rows[0]?.cells;
        // Measure rendered header widths; col elements may have no geometry in an empty table.
        // Accumulating widths from the table edge also avoids sticky-header offsets during scrolling.
        const cells = headers?.length === count ? headers : this.columnGroup.children;
        const widths = Array.from(cells, cell => cell.getBoundingClientRect().width);
        if (widths.some(width => !Number.isFinite(width) || width <= 0)) return [];
        let edge = rtl ? table.right : table.left;
        return widths.map((width, index) => {
          const next = index === count - 1 ? (rtl ? table.left : table.right) : edge + (rtl ? -width : width);
          const bounds = {left: Math.min(edge, next), right: Math.max(edge, next)};
          edge = next;
          return bounds;
        });
      }

      paintGridLines() {
        const surface = this.gridSurface.getBoundingClientRect();
        if (!surface.width || !surface.height) return;
        const table = this.table.getBoundingClientRect();
        const style = getComputedStyle(this.container);
        const rtl = getComputedStyle(this.table).direction === 'rtl';
        const scale = Number(style.getPropertyValue('--ui-scale')) || 1;
        const rowSize = Number(style.getPropertyValue('--grid-row-size')) * scale;
        const columnSize = Number(style.getPropertyValue('--grid-extra-column-size')) * scale;
        if (!(rowSize > 0 && columnSize > 0)) return;
        const width = surface.width, height = surface.height;
        const bottom = table.bottom - surface.top;
        const edge = rtl ? table.left - surface.left : table.right - surface.left;
        const outside = rtl ? 0 : width;
        const paths = [];
        const horizontal = (y, from, to) => {
          if (y > 0 && y <= height && Math.abs(from - to) > 0.01) paths.push('M' + from + ' ' + (y - .5) + 'H' + to);
        };
        const vertical = (x, from) => {
          if (x >= 0 && x <= width && from < height) paths.push('M' + (x + (rtl ? .5 : -.5)) + ' ' + from + 'V' + height);
        };
        // Extend the actual laid-out cell boundaries, not estimated row/column positions.
        if (Math.abs(edge - outside) > 0.01) {
          for (const row of this.table.rows) horizontal(row.getBoundingClientRect().bottom - surface.top, edge, outside);
          vertical(edge, 0);
          for (let x = edge + (rtl ? -columnSize : columnSize); rtl ? x > 0 : x < width; x += rtl ? -columnSize : columnSize) vertical(x, 0);
        }
        if (bottom < height) {
          for (const bounds of this.gridColumnBounds(table)) {
            vertical((rtl ? bounds.left : bounds.right) - surface.left, bottom);
          }
          for (let y = bottom + rowSize; y <= height; y += rowSize) horizontal(y, 0, width);
        }
        const path = paths.join(' ');
        if (path !== this.lastGridPath) { this.gridPath.setAttribute('d', path); this.lastGridPath = path; }
      }

      get canAppendRows() { return !this.fixedRows && !this.selection && this.editScope == null && !this.saving; }

      onBlankGridClick(event) {
        if ((event.target !== this.container && event.target !== this.gridSurface) || this.selection || this.saving || this.editScope != null || (this.fixedRows && !this.appendAction)) return;
        if (!modernReady || !canEditTable(this)) return;
        const rect = this.table.getBoundingClientRect();
        if (event.clientY < rect.bottom || event.clientX < rect.left || event.clientX >= rect.right) return;
        if (this.appendAction) { this.appendAction(this.container); return; }
        const columnIndex = this.gridColumnBounds(rect).findIndex(bounds =>
          event.clientX >= bounds.left && event.clientX < bounds.right);
        if (columnIndex >= 0) this.addRow({columnIndex, implicit: true});
      }

      gridControls(cell) {
        return cell ? [...cell.querySelectorAll('input:not([type="hidden"]), button, select, textarea, [tabindex="0"]')]
          .filter(el => !el.disabled && el.tabIndex >= 0 && el.getClientRects().length) : [];
      }

      focusGridControl(control) {
        if (!control) return;
        control.focus({preventScroll: true});
        control.scrollIntoView({block: 'nearest', inline: 'nearest'});
      }

      onGridKey(event) {
        if (event.key !== 'Enter' && event.key !== 'Tab') return;
        if (event.defaultPrevented || event.isComposing || event.keyCode === 229 || event.ctrlKey || event.altKey || event.metaKey
            || !this.editing || this.saving || !modernReady || !canEditTable(this)) return;
        const cell = event.target.closest('td');
        const row = cell?.parentElement;
        if (!row || row.parentElement !== this.body) return;
        const controls = this.gridControls(cell);
        if (!controls.includes(event.target)) return;
        const columnIndex = cell.cellIndex;
        if (event.key === 'Enter') {
          // Keep activation keys for file pickers, action buttons, and open selection widgets.
          if (event.shiftKey || !event.target.matches('input:not([type="file"]):not([type="button"]):not([type="submit"]):not([type="checkbox"]):not([type="radio"]), [role="combobox"][aria-expanded="false"]')) return;
          event.preventDefault();
          for (let next = row.nextElementSibling; next; next = next.nextElementSibling) {
            const control = this.gridControls(next.cells[columnIndex])[0];
            if (control) { this.focusGridControl(control); return; }
          }
          if (!row.nextElementSibling && this.canAppendRows) this.addRow({columnIndex, implicit: true});
          return;
        }
        // Native Tab order covers editable controls (including compound cells), skips disabled
        // controls, and follows the table's logical column order in RTL and LTR.
        if (event.key !== 'Tab' || event.shiftKey || !this.canAppendRows || controls[controls.length - 1] !== event.target) return;
        for (let next = cell.nextElementSibling; next; next = next.nextElementSibling) {
          if (this.gridControls(next).length) return;
        }
        if (row.nextElementSibling) return;
        event.preventDefault();
        this.addRow({implicit: true});
      }

      beginEdit(id = null) {
        if (this.editing || this.selection || this.saving || !modernReady || !canEditTable(this)) return;
        this.editScope = id;
        this.implicitRows.clear();
        this.draft = this.rows.filter(row => id == null || row.id === id).map(row => ({ ...row }));
        this.render();
      }

      addRow({columnIndex = null, implicit = false} = {}) {
        if (this.selection || this.editScope != null || !modernReady || this.saving || !canEditTable(this)) return;
        if (this.fixedRows) { if (this.rows.length) this.beginEdit(); return; }
        if (this.appendGuard && !this.appendGuard()) return;
        const wasEditing = this.editing;
        if (!wasEditing) {
          this.editScope = null;
          this.implicitRows.clear();
          this.draft = this.appendOnly ? [] : this.rows.map(row => ({...row}));
        }
        const row = this.createRow();
        this.draft.push(row);
        if (implicit) this.implicitRows.set(row, JSON.stringify(row));
        if (wasEditing) {
          this.optionCache.clear();
          const tr = document.createElement('tr');
          this.columns.forEach(column => tr.append(this.makeCell(column, row, this.draft.length - 1)));
          this.body.append(tr);
          this.scheduleGridLines();
        } else this.render();
        const last = this.body.lastElementChild;
        const control = (columnIndex == null ? null : this.gridControls(last?.cells[columnIndex])[0]) || this.gridControls(last)[0];
        this.focusGridControl(control);
      }

      beginSelection(confirm, onEnd) {
        if (this.editing || this.selection || !this.rows.length) return false;
        this.selection = {ids: new Set(), confirm, onEnd};
        if (this.renderedRows !== this.rows) this.render(); else this.updateSelectionMode(); return true;
      }
      updateSelectionMode() {
        this.container.classList.toggle('is-selecting', Boolean(this.selection));
        for (const entry of this.selectionRows.values()) this.syncSelectionRow(entry);
        this.updateSelectionCount();
        this.updateLayout();
      }
      syncSelectionRow({id, element, link, cell}) {
        if (this.selection) {
          element.tabIndex = 0;
          element.setAttribute('aria-selected', String(this.selection.ids.has(id)));
          if (link && link.parentNode === cell) {
            const content = document.createTextNode(link.textContent);
            if (link.dir) {
              const span = document.createElement('span'); span.dir = link.dir; span.append(content); cell.replaceChildren(span);
            } else cell.replaceChildren(content);
          }
        } else {
          element.removeAttribute('tabindex');
          element.removeAttribute('aria-selected');
          if (link && link.parentNode !== cell) cell.replaceChildren(link);
        }
      }
      toggleSelection(id) {
        if (!this.selection) return;
        const ids = this.selection.ids;
        if (ids.has(id)) ids.delete(id); else ids.add(id);
        const entry = this.selectionRows.get(String(id));
        if (entry) entry.element.setAttribute('aria-selected', String(ids.has(id)));
        this.updateSelectionCount();
      }
      selectAll() {
        if (!this.selection) return;
        this.selection.ids = new Set(this.rows.map(row => row.id));
        for (const {id, element} of this.selectionRows.values()) {
          element.setAttribute('aria-selected', String(this.selection.ids.has(id)));
        }
        this.updateSelectionCount();
      }
      endSelection() {
        if (!this.selection) return;
        const callback = this.selection.onEnd; this.selection = null; if (this.renderedRows !== this.rows) this.render(); else this.updateSelectionMode(); callback?.();
      }
      static updateLayouts() {
        let anyVisible = false;
        this.instances.forEach(table => {
          const page = table.container.closest('main');
          const visible = (table.editing || table.selection) && (!page || !page.hidden);
          table.actions.hidden = !visible;
          anyVisible ||= visible;
        });
        document.body.classList.toggle('has-table-editor', anyVisible);
      }

      updateLayout() {
        EditableTable.updateLayouts();
      }

      clearEditors() {
        this.editors.forEach(editor => editor.destroy());
        this.editors = [];
        this.controls = [];
      }

      optionsFor(column) {
        if (!this.optionCache.has(column)) {
          const options = typeof column.options === 'function' ? column.options() : (column.options || []);
          this.optionCache.set(column, {options, labels: new Map(options.map(option => [String(option.value), option.label]))});
        }
        return this.optionCache.get(column).options;
      }
      optionLabel(column, value) {
        this.optionsFor(column);
        return this.optionCache.get(column).labels.get(String(value));
      }

      makeCell(column, row, index) {
        const cell = document.createElement('td');
        if (column.renderCell) { column.renderCell(cell, row, this.editing, index, this); return cell; }
        if (!this.editing || column.readonly || (column.key==='studentId' && row.id!=null) || (this.body.id==='studentTableBody'&&column.key==='asas_number'&&row.id!=null)) {
          const value = row[column.key];
          const label = column.type === 'select'
            ? this.optionLabel(column, value)
            : undefined;
          const text = value === '' || value == null ? '—' : (label ?? value);
          if (column.dir) {
            const content = document.createElement('span');
            content.dir = column.dir;
            content.textContent = text;
            cell.style.textAlign = column.dir === 'ltr' ? 'left' : 'right';
            cell.append(content);
          } else cell.textContent = text;
          return cell;
        }
        cell.classList.add('ui-table-edit-cell');
        const id = this.body.id + '-' + index + '-' + column.key;
        let control, field;
        if (column.type === 'select') {
          field = document.createElement('div');
          field.className = 'ui-select-field ui-table-select';
          const label = document.createElement('label');
          label.className = 'ui-visually-hidden';
          label.htmlFor = id;
          label.textContent = column.label + '، ردیف ' + (index + 1);
          const select = document.createElement('select');
          select.id = id;
          this.optionsFor(column).forEach(option => {
            const el = document.createElement('option');
            el.value = option.value;
            el.textContent = option.label;
            select.append(el);
          });
          select.value = row[column.key] ?? '';
          select.addEventListener('change', () => { row[column.key] = select.value; if (select.value) editor.button.removeAttribute('aria-invalid'); });
          const arrow = document.createElement('span');
          arrow.className = 'ui-select-arrow';
          arrow.setAttribute('aria-hidden', 'true');
          field.append(label, select, arrow);
          cell.append(field);
          const editor = new SelectComponent(field);
          this.editors.push(editor);
          control = editor.button;
          if (column.required) control.setAttribute('aria-required', 'true');
        } else {
          control = document.createElement('input');
          control.type = column.type || 'text';
          control.id = id;
          control.className = 'ui-table-input';
          control.value = row[column.key] ?? '';
          control.dir = column.dir || 'auto';
          control.autocomplete = 'off';
          if (column.maxLength) control.maxLength = column.maxLength;
          if (column.placeholder) control.placeholder = column.placeholder;
          if (column.inputMode) control.inputMode = column.inputMode;
          for (const attribute of ['min','max','step']) if (column[attribute] != null) control[attribute] = column[attribute];
          if (column.required) control.required = true;
          control.setAttribute('aria-label', column.label + '، ردیف ' + (index + 1));
          control.addEventListener('input', () => {
            row[column.key] = control.value;
            if (control.value.trim()) control.removeAttribute('aria-invalid');
          });
          cell.append(control);
        }
        this.controls.push({ index, column, control });
        return cell;
      }

      render() {
        if (this.saving && this.editing) return;
        this.clearEditors();
        this.optionCache = new Map();
        const data = this.editing ? this.draft : this.rows;
        this.renderedRows = this.editing ? null : this.rows;
        this.container.hidden = false;
        this.syncGridColumns();
        if (this.empty) this.empty.hidden = this.editing || data.length > 0;
        this.container.classList.toggle('is-editing', this.editing);
        this.container.classList.toggle('is-selecting', Boolean(this.selection));
        const fragment = document.createDocumentFragment();
        const visible = this.visibleRows(data);
        this.selectionRows.clear();
        visible.forEach((row, index) => {
          const tr = document.createElement('tr');
          this.columns.forEach(column => {
            const cell = this.makeCell(column, row, index);
            if (!this.editing && !column.renderCell) cell.title = cell.textContent;
            tr.append(cell);
          });
          if (!this.editing) {
            tr.dataset.record = row.id;
            const entry = {id: row.id, element: tr};
            this.selectionRows.set(String(row.id), entry);
            if (this.onRowOpen) {
              tr.addEventListener('click', event => { if (!this.selection && !event.target.closest('a,button,input')) this.onRowOpen(row); });
              const cell = tr.cells[this.columns.findIndex(column => column.key === this.rowLinkKey)];
              if (cell) {
                const link = document.createElement('a');
                link.className = 'ui-record-link'; link.href = this.rowLinkHash ? this.rowLinkHash(row) : '#student-profile/' + row.id;
                link.textContent = cell.textContent;
                const contentDirection = cell.firstElementChild?.getAttribute('dir');
                if (contentDirection) link.dir = contentDirection;
                link.addEventListener('click', event => { event.preventDefault(); if (!this.selection) this.onRowOpen(row); });
                cell.replaceChildren(link);
                Object.assign(entry, {link, cell});
              }
            }
            this.syncSelectionRow(entry);
          }
          fragment.append(tr);
        });
        this.body.replaceChildren(fragment);
        this.scheduleGridLines();
        this.updateSelectionCount();
        if(this.body.id==='studentTableBody'&&typeof renderStudentPager==='function')renderStudentPager(this);
        this.updateLayout();
      }

      async commit() {
        if (!this.editing || this.saving || !modernReady) return;
        const beforeTrim = this.draft.length;
        this.draft = this.draft.filter(row => {
          if (!this.implicitRows.has(row) || this.implicitRows.get(row) !== JSON.stringify(row)) return true;
          this.implicitRows.delete(row); return false;
        });
        const trimmed = this.draft.length !== beforeTrim;
        if (trimmed) {
          if (!this.draft.length) { this.cancel(); return; }
          this.render();
        }
        const invalid = [], invalidControls = new Set(), controlsByRow = new Map();
        const addInvalid = (entry, message) => {
          if (!entry || invalidControls.has(entry.control)) return;
          invalidControls.add(entry.control);
          invalid.push({...entry, message});
        };
        for (const entry of this.controls) {
          if (!controlsByRow.has(entry.index)) controlsByRow.set(entry.index, new Map());
          controlsByRow.get(entry.index).set(entry.column.key, entry);
          if (entry.column.required && !String(this.draft[entry.index][entry.column.key] ?? '').trim()) addInvalid(entry);
        }
        for (const entry of this.controls) {
          if (entry.control.validity && !entry.control.validity.valid) addInvalid(entry, entry.control.validationMessage);
        }
        if (this.validateRow) {
          const validationContext = this.prepareValidation?.(this.draft);
          this.draft.forEach((row, index) => {
            this.validateRow(row, index, this.draft, validationContext).forEach(issue => {
              addInvalid(controlsByRow.get(index)?.get(issue.key), issue.message);
            });
          });
        }
        this.controls.forEach(({ control }) => control.removeAttribute('aria-invalid'));
        if (invalid.length) {
          invalid.forEach(({ control }) => control.setAttribute('aria-invalid', 'true'));
          const first = invalid[0];
          first.control.focus();
          if (this.onInvalid) this.onInvalid(first.column, first.index, first.message);
          return;
        }
        const cleaned = this.draft.map(row => {
          const result = { ...row };
          this.columns.forEach(column => {
            if (!column.readonly && typeof result[column.key] === 'string') result[column.key] = result[column.key].trim();
          });
          return result;
        });
        const scoped = this.editScope;
        this.saving = true;
        SelectComponent.active?.close();
        this.actions.querySelectorAll('button').forEach(button=>button.disabled=true);
        this.body.inert = true;
        const enabled = [...this.body.querySelectorAll('input,button,select,textarea')].filter(control => !control.disabled);
        enabled.forEach(control => control.disabled = true);
        try {
          await persistTable(this, cleaned);
          this.draft=null; this.editScope=null; this.implicitRows.clear();
          await refreshAfterTableSave(this);
          if(this===studentTable&&scoped!=null)openStudentProfile(scoped);
          else renderPage(readRoute());
          toast('اطلاعات ذخیره شد.');
        } catch(error) {
          toast(error.message);
        } finally {
          this.saving=false;
          this.body.inert = false;
          enabled.forEach(control => control.disabled = false);
          this.actions.querySelectorAll('button').forEach(button=>button.disabled=false);
        }
      }

      cancel() {
        if (!this.editing || this.saving) return;
        const scoped = this.editScope;
        for (const row of this.draft) if (row.photoFile) URL.revokeObjectURL(row.photo);
        this.draft = null;
        this.editScope = null;
        this.implicitRows.clear();
        this.render();
        if (this.onCancel) this.onCancel(scoped);
      }
    }

    function countKeys(keys) {
      const counts = new Map();
      for (const key of keys) if (key) counts.set(key, (counts.get(key) || 0) + 1);
      return counts;
    }

    function assignTableIds(rows) {
      let nextId = rows.reduce((max, row) => Math.max(max, row.id || 0), 0);
      return rows.map(row => ({ ...row, id: row.id || ++nextId }));
    }

    const avatarPresets = ['bears', 'patchwork', 'landscape', 'stack', 'planets-1', 'planets-2'];
    const avatarPresetUrl = name => '/avatars/' + name + '.svg';
    function ownAvatar(row, resource) {
      return {ref: row?.avatar_ref || null, url: row?.avatar_ref ? '/api/' + resource + '/' + row.id + '/avatar' : null};
    }
    function renderAvatar(element, choice) {
      element.replaceChildren();
      if (!choice?.url && !choice?.file) { element.innerHTML = icon('profile'); return; }
      const img = document.createElement('img');
      img.className = 'ui-avatar-image'; img.alt = '';
      const local = choice.file ? URL.createObjectURL(choice.file) : null;
      const release = () => { if (local) URL.revokeObjectURL(local); };
      img.addEventListener('load', release, {once:true});
      img.addEventListener('error', () => { release(); if (element.contains(img)) element.innerHTML = icon('profile'); }, {once:true});
      img.src = local || choice.url;
      element.append(img);
    }

    class AvatarPicker {
      constructor(element) {
        this.modal = new ModalComponent(element);
        this.preview = byId('avatarPreview');
        this.upload = byId('avatarUpload');
        this.options = avatarPresets.map(name => {
          const button = document.createElement('button');
          button.type = 'button'; button.className = 'ui-avatar-option';
          button.setAttribute('aria-label', 'تصویر آماده ' + (avatarPresets.indexOf(name) + 1));
          renderAvatar(button, {url:avatarPresetUrl(name)});
          button.addEventListener('click', () => this.choose({ref:'preset:'+name,url:avatarPresetUrl(name)}));
          byId('avatarPresets').append(button);
          return button;
        });
        this.upload.addEventListener('change', () => {
          const file = this.upload.files[0];
          if (!file) return;
          if (!['image/png','image/jpeg'].includes(file.type) || file.size > 5*1024*1024) {
            toast('عکس باید JPG یا PNG و حداکثر ۵ مگابایت باشد.');
            this.upload.value = ''; return;
          }
          this.choose({ref:'custom',file});
        });
        byId('avatarRemove').addEventListener('click', () => this.choose({ref:null}));
        byId('avatarCancel').addEventListener('click', () => this.modal.close());
        byId('avatarConfirm').addEventListener('click', () => {
          this.onConfirm?.(this.choice);
          this.modal.close();
        });
        element.addEventListener('close', () => { this.onConfirm = null; this.choice = null; this.upload.value = ''; this.preview.replaceChildren(); });
      }
      choose(choice) {
        this.choice = choice;
        if (!choice.file) this.upload.value = '';
        renderAvatar(this.preview, choice);
        this.options.forEach((button,index) => button.setAttribute('aria-pressed', String(choice.ref === 'preset:'+avatarPresets[index])));
        byId('avatarRemove').disabled = !choice.ref;
      }
      show(choice, trigger, onConfirm) {
        this.upload.value = '';
        this.onConfirm = onConfirm;
        this.choose(choice);
        this.modal.show(trigger);
      }
    }
    const avatarPicker = new AvatarPicker(byId('avatarModal'));
    function teacherAvatarCell(cell, row, editing, index) {
      const view = document.createElement(editing ? 'button' : 'span');
      view.className = 'ui-avatar-cell';
      const choice = () => row.avatarDraft || ownAvatar(row, 'teachers');
      renderAvatar(view, choice());
      if (editing) {
        view.type = 'button';
        view.setAttribute('aria-label', 'انتخاب عکس نمایه استاد، ردیف ' + (index + 1));
        view.addEventListener('click', () => avatarPicker.show(choice(), view, next => {
          row.avatarDraft = next;
          renderAvatar(view, next);
        }));
      }
      cell.append(view);
    }

    const managedUsers = [];
    const teacherTable = new EditableTable({
      container: byId('teacherTableContainer'),
      body: byId('teacherTableBody'),
      empty: byId('teacherEmpty'),
      actions: byId('teacherTableActions'),
      columns: [
        { key: 'id', label: 'شناسه', readonly: true },
        { key: 'avatar', label: 'تصویر', renderCell: teacherAvatarCell },
        { key: 'fullName', label: 'نام کامل', type: 'text', required: true, maxLength: 150 },
        { key: 'username', label: 'نام کاربری', type: 'select', dir: 'auto', options: () => [{value:'',label:'—'}, ...managedUsers.map(row=>({value:row.username,label:row.username}))] }
      ],
      createRow: () => ({ id: null, fullName: '', username: '' }),
      prepareCommit: assignTableIds,
      onInvalid(column, index) {
        toast('نام کامل استاد را در ردیف ' + (index + 1).toLocaleString('fa-AF') + ' وارد کنید.');
      },
      onCommit() { toast('اطلاعات اساتید ثبت شد.'); }
    });
    function addTeacherRow() {
      teacherTable.container.dispatchEvent(new Event('ui-table:add'));
    }
    byId('teacherEmptyAdd').addEventListener('click', addTeacherRow);

    const solarCalendar = new Intl.DateTimeFormat('fa-AF-u-ca-persian-nu-latn', {
      timeZone: 'UTC', year: 'numeric', month: 'numeric', day: 'numeric'
    });
    function solarDateKey(value) {
      const normalized = String(value || '').trim().replace(/[۰-۹٠-٩]/g, digit => String(digit.charCodeAt(0) & 15));
      const match = normalized.match(/^([0-9]{4})[-/]([0-9]{1,2})[-/]([0-9]{1,2})$/);
      if (!match) return null;
      const [, year, month, day] = match.map(Number);
      if (year < 1200 || year > 1599 || month < 1 || month > 12 || day < 1 || day > 31) return null;
      const target = year * 10000 + month * 100 + day;
      const dayMs = 86400000;
      let low = Date.UTC(year + 621, 2, 15) / dayMs;
      let high = low + 381;
      while (low <= high) {
        const middle = Math.floor((low + high) / 2);
        const p = Object.fromEntries(solarCalendar.formatToParts(new Date(middle * dayMs))
          .filter(part => ['year', 'month', 'day'].includes(part.type))
          .map(part => [part.type, Number(part.value)]));
        const key = p.year * 10000 + p.month * 100 + p.day;
        if (key === target) return target;
        if (key < target) low = middle + 1;
        else high = middle - 1;
      }
      return null;
    }
    function normalizeSolarDate(value) {
      const key = String(solarDateKey(value));
      return key.slice(0, 4) + '/' + key.slice(4, 6) + '/' + key.slice(6);
    }
    const academicYearTable = new EditableTable({
      container: byId('academicYearTableContainer'),
      body: byId('academicYearTableBody'),
      empty: byId('academicYearEmpty'),
      actions: byId('academicYearTableActions'),
      columns: [
        { key: 'id', label: 'شناسه', readonly: true },
        { key: 'name', label: 'نام', type: 'text', required: true, maxLength: 80 },
        { key: 'startDate', label: 'تاریخ شروع', type: 'text', required: true, dir: 'ltr', placeholder: '1405/01/01', maxLength: 10 },
        { key: 'endDate', label: 'تاریخ پایان', type: 'text', required: true, dir: 'ltr', placeholder: '1405/09/30', maxLength: 10 }
      ],
      createRow: () => ({ id: null, name: '', startDate: '', endDate: '' }),
      validateRow(row) {
        const issues = [];
        const start = solarDateKey(row.startDate);
        const end = solarDateKey(row.endDate);
        if (row.startDate && start === null) issues.push({ key: 'startDate', message: 'تاریخ شروع شمسی معتبر وارد کنید.' });
        if (row.endDate && end === null) issues.push({ key: 'endDate', message: 'تاریخ پایان شمسی معتبر وارد کنید.' });
        if (start !== null && end !== null && end < start) issues.push({ key: 'endDate', message: 'تاریخ پایان نباید قبل از تاریخ شروع باشد.' });
        return issues;
      },
      prepareCommit(rows) {
        return assignTableIds(rows.map(row => ({ ...row, startDate: normalizeSolarDate(row.startDate), endDate: normalizeSolarDate(row.endDate) })));
      },
      onInvalid(column, index, message) {
        toast(message || column.label + ' را در ردیف ' + (index + 1).toLocaleString('fa-AF') + ' وارد کنید.');
      },
      onCommit() { syncWorkspaceChoices(); toast('اطلاعات سال تحصیلی ثبت شد.'); }
    });
    function addAcademicYearRow() {
      academicYearTable.container.dispatchEvent(new Event('ui-table:add'));
    }
    byId('academicYearEmptyAdd').addEventListener('click', addAcademicYearRow);

    const integerValue = (value) => {
      const text = String(value ?? '').trim().replace(/[۰-۹٠-٩]/g, digit => String(digit.charCodeAt(0) & 15));
      return /^\d+$/.test(text) && Number.isSafeInteger(Number(text)) ? Number(text) : null;
    };
    const yearOptions = () => [
      { value: '', label: 'انتخاب سال تعلیمی' },
      ...academicYearTable.rows.map(row => ({ value: String(row.id), label: row.name }))
    ];
    const teacherOptions = () => [
      { value: '', label: 'انتخاب استاد' },
      ...teacherTable.rows.map(row => ({ value: String(row.id), label: row.fullName }))
    ];
    const classNumberColumns = [
      ['term1Days', 'ایام چهارونیم ماه'],
      ['annualDays', 'ایام سالانه'],
      ['term1Deprivation', 'ایام محرومی چهار و نیم ماه'],
      ['annualDeprivation', 'ایام محرومی سالانه']
    ];
    const classTable = new EditableTable({
      container: byId('classTableContainer'),
      body: byId('classTableBody'),
      empty: byId('classEmpty'),
      actions: byId('classTableActions'),
      columns: [
        { key: 'name', label: 'نام نمایشی', type: 'text', required: true, maxLength: 100 },
        { key: 'grade', label: 'پایه', type: 'text', required: true, inputMode: 'numeric', dir: 'ltr', maxLength: 2 },
        { key: 'group', label: 'گروه', type: 'text', required: true, maxLength: 30 },
        {key:'shift',label:'شیفت',type:'text',maxLength:60},
        { key: 'yearId', label: 'سال تعلیمی', type: 'select', required: true, options: yearOptions },
        ...classNumberColumns.map(([key, label]) => ({ key, label, type: 'text', inputMode: 'numeric', dir: 'ltr', maxLength: 4 })),
        { key: 'teacherId', label: 'استاد نگران', type: 'select', options: teacherOptions },
        { key: 'committee1', label: 'هیئت اول', type: 'text', maxLength: 150 },
        { key: 'committee2', label: 'هیئت دوم', type: 'text', maxLength: 150 },
        { key: 'committee3', label: 'هیئت سوم', type: 'text', maxLength: 150 },
        {key:'academicDirector',label:'مدیر تدریسی',type:'text',maxLength:150},
        {key:'headTeacher',label:'سرمعلم',type:'text',maxLength:150}
      ],
      createRow: () => ({
        id: null, name: '', grade: '', group: '', yearId: '',
        term1Days: '', annualDays: '', term1Deprivation: '', annualDeprivation: '',
        teacherId: '', committee1: '', committee2: '', committee3: '',shift:'',academicDirector:'',headTeacher:''
      }),
      validateRow(row) {
        const issues = [];
        const grade = integerValue(row.grade);
        if (row.grade !== '' && (grade === null || grade < 1 || grade > 12))
          issues.push({ key: 'grade', message: 'پایه باید عدد صحیح بین ۱ تا ۱۲ باشد.' });
        if (row.yearId && !academicYearTable.rows.some(year => String(year.id) === String(row.yearId)))
          issues.push({ key: 'yearId', message: 'یک سال تعلیمی ثبت‌شده را انتخاب کنید.' });
        classNumberColumns.forEach(([key, label]) => {
          if (String(row[key] ?? '').trim() && integerValue(row[key]) === null)
            issues.push({ key, message: label + ' باید یک عدد صحیح نامنفی باشد.' });
        });
        if (row.teacherId && !teacherTable.rows.some(teacher => String(teacher.id) === String(row.teacherId)))
          issues.push({ key: 'teacherId', message: 'یک استاد ثبت‌شده را انتخاب کنید.' });
        return issues;
      },
      prepareCommit(rows) {
        return assignTableIds(rows.map(row => {
          const result = { ...row, grade: integerValue(row.grade) };
          classNumberColumns.forEach(([key]) => { result[key] = integerValue(row[key]); });
          return result;
        }));
      },
      onInvalid(column, index, message) {
        if (column.key === 'yearId' && !academicYearTable.rows.length) {
          toast('ابتدا از صفحه ایجاد سال تحصیلی، یک سال تعلیمی بسازید.');
          return;
        }
        toast(message || column.label + ' را در ردیف ' + (index + 1).toLocaleString('fa-AF') + ' وارد کنید.');
      },
      onCommit() { syncWorkspaceChoices(); toast('اطلاعات کلاس‌ها ثبت شد.'); }
    });
    function addClassRow() {
      classTable.container.dispatchEvent(new Event('ui-table:add'));
    }
    byId('classEmptyAdd').addEventListener('click', addClassRow);
    const subjectNameKey = name => String(name ?? '').trim().normalize('NFKC')
      .replace(/ك/g, 'ک').replace(/ي/g, 'ی').replace(/\s+/g, ' ').toLocaleLowerCase('fa-AF');
    const subjectTable = new EditableTable({
      container: byId('subjectTableContainer'),
      body: byId('subjectTableBody'),
      empty: byId('subjectEmpty'),
      actions: byId('subjectTableActions'),
      columns: [
        { key: 'id', label: 'شناسه', readonly: true },
        { key: 'name', label: 'نام', type: 'text', required: true, maxLength: 120 }
      ],
      createRow: () => ({ id: null, name: '' }),
      prepareValidation: rows => countKeys(rows.map(row => subjectNameKey(row.name))),
      validateRow(row, index, rows, counts) {
        const key = subjectNameKey(row.name);
        return key && counts.get(key) > 1
          ? [{ key: 'name', message: 'نام درس باید یکتا باشد؛ این درس بیش از یک بار وارد شده است.' }]
          : [];
      },
      prepareCommit: assignTableIds,
      onInvalid(column, index, message) {
        toast(message || 'نام درس را در ردیف ' + (index + 1).toLocaleString('fa-AF') + ' وارد کنید.');
      },
      onCommit() { toast('اطلاعات دروس ثبت شد.'); }
    });
    function addSubjectRow() {
      subjectTable.container.dispatchEvent(new Event('ui-table:add'));
    }
    byId('subjectEmptyAdd').addEventListener('click', addSubjectRow);

    const demoClassOptions = Array.from(classroom.native.options).slice(1).map(option => ({value: option.value, label: option.label}));
    function replaceOptions(component, options, selected) {
      component.native.replaceChildren(...options.map(({value,label}) => new Option(label, value)));
      component.native.value = options.some(option => String(option.value) === String(selected)) ? selected : options[0]?.value || '';
      component.sync();
    }
    function syncWorkspaceChoices() {
      const currentYear = workspaceYear.value;
      const years = [{value:'',label:'انتخاب سال تعلیمی'}, ...academicYearTable.rows.map(row => ({value:String(row.id),label:row.name}))];
      replaceOptions(workspaceYear, years, currentYear);
      const classOptions = classTable.rows.filter(row => String(row.yearId) === workspaceYear.value).map(row => ({value:String(row.id),label:row.name}));
      replaceOptions(classroom, [{value:'',label:'انتخاب صنف'}, ...classOptions], classroom.value);
      classroom.native.disabled = !workspaceYear.value;
      classroom.sync();
      updateExtendedWorkspace();
    }
    workspaceYear.native.addEventListener('change', () => { classroom.native.value = ''; syncWorkspaceChoices(); });
    syncWorkspaceChoices();

    function photoView(value, small = false) {
      const el = document.createElement(value ? 'img' : 'div');
      el.className = 'ui-photo' + (small ? ' ui-photo--small' : '');
      if (value) {
        if (small) { el.loading = 'lazy'; el.decoding = 'async'; }
        el.src = value; el.alt = 'عکس دانش‌آموز';
      }
      else { el.innerHTML = icon('profile'); el.setAttribute('aria-label','بدون عکس'); }
      return el;
    }
    function studentPhotoCell(cell, row, editing, index) {
      const preview = photoView(row.photo, true);
      if (!editing) { cell.append(preview); return; }
      cell.classList.add('ui-table-edit-cell');
      const wrap = document.createElement('div'); wrap.className = 'ui-photo-editor';
      const picker = document.createElement('input'); picker.type = 'file'; picker.accept = 'image/png,image/jpeg';
      picker.setAttribute('aria-label', 'عکس دانش‌آموز، ردیف ' + (index + 1));
      const remove = document.createElement('button'); remove.type = 'button'; remove.className = 'ui-text-action'; remove.textContent = 'حذف عکس'; remove.hidden = !row.photoFile;
      picker.addEventListener('change', () => {
        const file = picker.files[0]; if (!file) return;
        if (!['image/png','image/jpeg'].includes(file.type) || file.size > 5*1024*1024) { toast('عکس باید JPG یا PNG و حداکثر ۵ مگابایت باشد.'); picker.value = ''; return; }
        if (row.photoFile) URL.revokeObjectURL(row.photo);
        row.photoFile=file; row.photo = URL.createObjectURL(file);
        wrap.firstElementChild.replaceWith(photoView(row.photo,true)); remove.hidden = false;
      });
      remove.addEventListener('click', () => { if (row.photoFile) URL.revokeObjectURL(row.photo); row.photo = row.photo_path || ''; row.photoFile=null; picker.value = ''; wrap.firstElementChild.replaceWith(photoView(row.photo,true)); remove.hidden = true; });
      wrap.append(preview,picker,remove); cell.append(wrap);
    }
    const identityFields = [["photo", "عکس"], ["first_name", "نام"], ["last_name", "نام خانوادگی"], ["father_name", "نام پدر"], ["grandfather_name", "نام پدر بزرگ"], ["first_name_en", "نام انگلیسی"], ["last_name_en", "نام خانوادگی انگلیسی"], ["father_name_en", "نام پدر انگلیسی"], ["grandfather_name_en", "نام پدر بزرگ انگلیسی"], ["father_occupation", "شغل پدر"], ["birth_date", "تاریخ تولد"], ["asas_number", "شناسه اساس"], ["admission_year", "سال شمولیت"], ["admission_grade", "صنف شمولیت"], ["admission_section", "شعبه شمولیت"], ["permanent_residence", "سکونت اصلی"], ["current_residence", "سکونت فعلی"], ["electronic_tazkira_number", "شناسه تذکره الکترونیک"], ["paper_tazkira_number", "شناسه تذکره کاغذی"], ["paper_tazkira_volume", "جلد تذکره کاغذی"], ["paper_tazkira_page", "صفحه تذکره کاغذی"], ["paper_tazkira_record", "ثبت تذکره کاغذی"], ["brother_name", "نام برادر"], ["paternal_uncle_name", "نام کاکا"], ["paternal_cousin_name", "نام پسر کاکا"], ["maternal_uncle_name", "نام ماما"], ["maternal_cousin_name", "نام پسر ماما"], ["relative_phone", "شماره تماس آشنایان"], ["blood_group", "گروه خون"], ["disability_type", "معلولیت"], ["orphan_type", "یتیم"], ["mother_tongue", "زبان مادری"], ["father_tongue", "زبان پدری"], ["father_tazkira_number", "شناسه تذکره پدر"], ["guardian_phone", "شماره تماس سرپرست"], ["admission_type", "نوع شمولیت"], ["admission_date", "تاریخ شمولیت"], ["admission_letter_number", "نمبر مکتوب شمولیت"], ["admission_authority", "مرجع شمولیت"], ["father_education_level", "درجه تحصیل پدر"]];
    const admissionOptions = [{value:'',label:'—'}, ...['جدیدالشمول','سویه','مهاجر','شمولیت مجدد','نقل مکان'].map(value => ({value,label:value}))];
    const bloodOptions = [{value:'',label:'—'}, ...['A+','A-','B+','B-','AB+','AB-','O+','O-'].map(value => ({value,label:value}))];
    const identityColumns = identityFields.map(([key,label]) => {
      if (key === 'photo') return {key,label,renderCell:studentPhotoCell};
      const column = {key,label,type:'text',maxLength:200,required:['first_name','father_name','asas_number'].includes(key)};
      if (key.endsWith('_en') || ['birth_date','admission_date','admission_year','asas_number','electronic_tazkira_number','paper_tazkira_number','paper_tazkira_volume','paper_tazkira_page','paper_tazkira_record','father_tazkira_number','relative_phone','guardian_phone'].includes(key)) column.dir = 'ltr';
      if (['birth_date','admission_date'].includes(key)) { column.placeholder='1400/01/01'; column.maxLength=10; }
      if (key === 'admission_year') { column.inputMode='numeric'; column.maxLength=4; }
      if (['relative_phone','guardian_phone'].includes(key)) column.inputMode='tel';
      if (key === 'admission_type' || key === 'blood_group') { column.type='select'; column.options=key==='admission_type'?admissionOptions:bloodOptions; }
      return column;
    });
    const asasKey = value => String(value || '').trim().replace(/[۰-۹٠-٩]/g, digit => String(digit.charCodeAt(0)&15));
    const studentAsasKeys = row => new Set([row.asas_number, ...(row.membershipHistory||[]).map(m=>m.asas_number)].map(asasKey));
    let profileId = null;
    const studentTable = new EditableTable({
      container: byId('studentTableContainer'), body: byId('studentTableBody'), empty: byId('studentEmpty'), actions: byId('studentTableActions'),
      columns: identityColumns, pageSize: 50, appendOnly: true,
      createRow: () => ({id:null, ...Object.fromEntries(identityFields.map(([key]) => [key,'']))}),
      prepareValidation(rows) {
        const editedIds = new Set(rows.map(row => row.id));
        const others = studentTable.rows.filter(row => !editedIds.has(row.id));
        return countKeys([...rows, ...others].flatMap(row => [...studentAsasKeys(row)]));
      },
      validateRow(row,index,rows,counts) {
        const issues = [];
        const key = asasKey(row.asas_number);
        if (key && counts.get(key) > 1) issues.push({key:'asas_number',message:'شناسه اساس باید یکتا باشد.'});
        for (const key of ['birth_date','admission_date']) if (row[key] && solarDateKey(row[key])===null) issues.push({key,message:'تاریخ شمسی معتبر وارد کنید.'});
        if (row.admission_year && (integerValue(row.admission_year) === null || String(row.admission_year).length!==4)) issues.push({key:'admission_year',message:'سال شمولیت باید چهار رقم باشد.'});
        return issues;
      },
      prepareCommit(rows) { return assignTableIds(rows.map(row => ({...row,birth_date:row.birth_date ? normalizeSolarDate(row.birth_date):'',admission_date:row.admission_date?normalizeSolarDate(row.admission_date):'',guardian_name:null}))); },
      onInvalid(column,index,message) { toast(message || column.label + ' را در ردیف ' + (index+1).toLocaleString('fa-AF') + ' وارد کنید.'); },
      onCommit(rows,scoped) { toast('اطلاعات دانش‌آموزان ثبت شد.'); if (scoped != null) openStudentProfile(scoped); },
      onCancel(scoped) { if (scoped != null) openStudentProfile(scoped); },
      onRowOpen(row) { openStudentProfile(row.id); }
    });
    function addStudentRow() { studentTable.container.dispatchEvent(new Event('ui-table:add')); }
    byId('studentEmptyAdd').addEventListener('click',addStudentRow);
    function openStudentProfile(id) { profileId = Number(id); navigate('student-profile'); }
    // Presentation-only grouping; labels remain shared with the student records table.
    const studentProfileIdentityGroups = [
      ['asas_number','first_name_en','last_name_en','father_name_en','grandfather_name_en','birth_date','father_occupation','disability_type','father_tongue','father_education_level'],
      ['electronic_tazkira_number','paper_tazkira_number',['paper_tazkira_volume','paper_tazkira_page','paper_tazkira_record'],'brother_name','paternal_uncle_name','paternal_cousin_name','orphan_type','mother_tongue'],
      ['maternal_uncle_name','maternal_cousin_name','relative_phone','guardian_phone','permanent_residence','current_residence','blood_group','father_tazkira_number']
    ];
    const studentProfileAdmissionGroups = [
      ['admission_year','admission_grade','admission_section'],
      ['admission_type','admission_date'],
      ['admission_letter_number','admission_authority']
    ];
    const studentProfileLabels = new Map(identityFields);
    const detailValue = value => value == null || value === '' ? '—' : String(value);
    function studentProfilePairs(row, group) {
      return group.map(key => Array.isArray(key)
        ? ['جلد، صفحه، شماره ثبت',key.map((field,index) => ['جلد','صفحه','شماره ثبت'][index]+': '+detailValue(row[field])).join(' · ')]
        : [studentProfileLabels.get(key),row[key]]);
    }
    function createStudentDetailTable(pairs) {
      const wrap=document.createElement('div');
      wrap.className='ui-detail-table-wrap';
      const table=document.createElement('table');
      table.className='ui-table ui-detail-table';
      for (const [label,value] of pairs) {
        const group=table.createTBody(), th=document.createElement('th');
        th.scope='rowgroup'; th.textContent=label;
        group.insertRow().append(th);
        const td=group.insertRow().insertCell();
        td.dir='auto'; td.textContent=detailValue(value);
      }
      wrap.append(table);
      return wrap;
    }
    function renderStudentProfile() {
      const row = studentTable.rows.find(item=>item.id===profileId);
      const head = byId('studentProfileIdentity'), details = byId('studentProfileDetails'), admission = byId('studentProfileAdmission');
      head.replaceChildren(); details.replaceChildren(); admission.replaceChildren(); byId('membershipHistory').replaceChildren();
      if (!row) { head.textContent='دانش‌آموز یافت نشد.'; return; }
      const text = document.createElement('div'), name = document.createElement('h1'), family = document.createElement('p');
      name.textContent=[row.first_name,row.last_name].filter(Boolean).join(' ');
      family.textContent='نام پدر: '+(row.father_name||'—')+' · نام پدر بزرگ: '+(row.grandfather_name||'—');
      text.append(name,family); head.append(photoView(row.photo),text);
      details.append(...studentProfileIdentityGroups.map(group=>createStudentDetailTable(studentProfilePairs(row,group))));
      admission.append(...studentProfileAdmissionGroups.map(group=>createStudentDetailTable(studentProfilePairs(row,group))));
      renderMembershipHistory(row);
    }
    class ToolbarComponent {
      constructor(element) { this.element=element; this.track=element.querySelector('.ui-toolbar-track'); }
      setActions(actions) {
        this.track.replaceChildren(...actions.map(action=>{
          const button=document.createElement('button'); button.type='button'; button.className='ui-toolbar-action'+(action.icon?' ui-toolbar-action--icon':'');
          button.setAttribute('aria-label',action.label); button.title=action.label;
          if (action.icon) button.innerHTML=icon(action.icon); else button.textContent=action.label;
          if (action.run) button.addEventListener('click',event => action.run(event.currentTarget));
          else button.setAttribute('aria-disabled','true');
          return button;
        }));
      }
      show(visible) { this.element.hidden=!visible; }
    }
    class StudentActionForm {
      constructor(element) {
        this.modal = new ModalComponent(element);
        this.form = byId('studentActionForm');
        this.content = byId('studentActionFields');
        this.title = byId('studentActionTitle');
        byId('studentActionCancel').addEventListener('click', () => this.modal.close());
        this.form.addEventListener('submit', event => { event.preventDefault(); this.commit(); });
      }
      open(action, trigger) {
        const student = studentTable.rows.find(row => row.id === profileId);
        if (!student) return;
        if (studentTable.editing) { toast('ابتدا تغییرات جدول را تأیید یا لغو کنید.'); return; }
        this.studentId = student.id;
        this.action = action;
        const withdrawal = action === 'withdraw';
        this.title.textContent = withdrawal ? 'منفک' : 'تغییر اساس';
        const fields = withdrawal ? [
          {key:'date',label:'تاریخ',date:true,required:true},
          {key:'letter',label:'شماره مکتوب'},
          {key:'authority',label:'مرجع'}
        ] : [
          {key:'asas_number',label:'شماره اساس',required:true},
          {key:'admission_date',label:'تاریخ شمولیت',date:true},
          {key:'admission_letter_number',label:'شماره مکتوب'},
          {key:'admission_authority',label:'مرجع'}
        ];
        this.content.replaceChildren();
        const appendField = spec => {
          const field = document.createElement('div'); field.className = 'ui-field';
          const label = document.createElement('label');
          const input = document.createElement('input');
          input.id = 'student-action-' + spec.key; input.name = spec.key;
          label.htmlFor = input.id; label.textContent = spec.label;
          input.type = 'text'; input.dir = spec.date || spec.key === 'asas_number' || spec.numeric ? 'ltr' : 'auto';
          input.maxLength = spec.date ? 10 : spec.numeric ? 4 : 200;
          if (spec.numeric) input.inputMode = 'numeric';
          if (spec.date) input.placeholder = '1405/01/01';
          if (spec.required) input.setAttribute('aria-required','true');
          if (withdrawal && student.withdrawal) input.value = student.withdrawal[spec.key] || '';
          const error = document.createElement('p'); error.className = 'ui-field-message'; error.id = input.id + '-error'; error.hidden = true; error.setAttribute('role','alert');
          input.setAttribute('aria-describedby',error.id);
          input.addEventListener('input', () => { field.classList.remove('is-invalid'); input.removeAttribute('aria-invalid'); error.hidden = true; });
          field.append(label,input); this.content.append(field,error);
          return {spec,field,input,error};
        };
        this.fields = fields.map(appendField);
        if (!withdrawal) {
          const note = document.createElement('p'); note.className = 'ui-form-note';
          note.textContent = 'در صورتی که دانش‌آموز استثنا است و اطلاعات فوق نیاز به ورود دستی دارد، در غیر آن صورت خالی بگذارید. صنف و شعبه و سال شمولیت دستی تنها در صورتی نیاز است که دانش‌آموز از قبل در سیستم سابقه نداشته باشد. در غیر این صورت سیستم خودکار از طریق ثبت‌نام‌ها، صنف دانش‌آموز را تعیین می‌کند.';
          this.content.append(note);
          this.fields.push(...[
            {key:'admission_grade',label:'صنف شمولیت'},
            {key:'admission_section',label:'شعبه شمولیت'},
            {key:'admission_year',label:'سال شمولیت',numeric:true}
          ].map(appendField));
        }
        this.modal.show(trigger);
      }
      async commit() {
        const student = studentTable.rows.find(row => row.id === this.studentId);
        if (!student || profileId !== this.studentId || studentTable.editing) { this.modal.close(); return; }
        const values = {}; let firstInvalid = null;
        const normalizeAsas = value => String(value || '').trim().replace(/[۰-۹٠-٩]/g, digit => String(digit.charCodeAt(0)&15));
        for (const {spec,field,input,error} of this.fields) {
          const value = input.value.trim(); let message = '';
          if (spec.required && !value) message = spec.label + ' را وارد کنید.';
          else if (spec.date && value && solarDateKey(value) === null) message = 'تاریخ شمسی معتبر وارد کنید.';
          else if (spec.numeric && value && (integerValue(value) === null || integerValue(value) < 1 || value.length !== 4)) message = 'سال شمولیت باید چهار رقم معتبر باشد.';
          else if (spec.key === 'asas_number' && studentTable.rows.some(row => row.id !== student.id && [row.asas_number,...(row.membershipHistory||[]).map(m=>m.asas_number)].some(n=>normalizeAsas(n)===normalizeAsas(value)))) message = 'شناسه اساس باید یکتا باشد.';
          field.classList.toggle('is-invalid',Boolean(message));
          error.hidden = !message; error.textContent = message;
          if (message) { input.setAttribute('aria-invalid','true'); firstInvalid ||= input; }
          else { input.removeAttribute('aria-invalid'); values[spec.key] = spec.date && value ? normalizeSolarDate(value) : value; }
        }
        if (firstInvalid) { firstInvalid.focus(); return; }
        try {
          await persistMembership(student,this.action,values);
          await reloadModernData();
          renderStudentProfile();
          this.modal.close();
          toast('اطلاعات شمولیت ذخیره شد.');
        }catch(error){toast(error.message);}
      }
    }
    const studentActionForm = new StudentActionForm(byId('studentActionModal'));
    const profileToolbar = new ToolbarComponent(byId('profileToolbar'));
    profileToolbar.setActions([
      {label:'سوانح',run:()=>openStudentRecordPreview(profileId)}, {label:'ثبت‌نام',run:()=>{navigate('enrollments');if(guardClass()){addEnrollment();const row=enrollmentTable.draft?.[enrollmentTable.draft.length-1];if(row){row.studentId=String(profileId);enrollmentTable.render();}}}},
      {label:'تغییر اساس',run:trigger=>studentActionForm.open('change-asas',trigger)},
      {label:'منفک',run:trigger=>studentActionForm.open('withdraw',trigger)},
      {label:'ویرایش',icon:'edit',run:()=>{navigate('student-records');studentTable.beginEdit(profileId);}}
    ]);

    class ClassSubjectAssignments {
      constructor({ container, empty, modalElement }) {
        this.container = container;
        this.empty = empty;
        this.modal = new ModalComponent(modalElement);
        this.content = byId('classSubjectModalContent');
        this.title = byId('classSubjectModalTitle');
        this.records = new Map();
        this.orders = new Map();
        this.editors = new Map();
        modalElement.addEventListener('close', () => this.clearEditors());
        byId('classSubjectEmptyAdd').addEventListener('click', () => navigate('class-records'));
      }

      classList(container, onPick) {
        const grades = new Map();
        const rows = classTable.rows;
        rows.forEach(row => {
          if (!grades.has(row.grade)) grades.set(row.grade, []);
          grades.get(row.grade).push(row);
        });
        const fragment = document.createDocumentFragment();
        [...grades.entries()].sort(([a], [b]) => a - b).forEach(([grade, classes]) => {
          const section = document.createElement('section');
          section.className = 'ui-grade-group';
          const heading = document.createElement('h2');
          heading.textContent = 'پایه ' + Number(grade).toLocaleString('fa-AF');
          const list = document.createElement('div');
          list.className = 'ui-list ui-list--actions';
          classes.forEach(row => {
            const duplicate = rows.some(other => other.id !== row.id && other.name === row.name);
            const year = duplicate ? academicYearTable.rows.find(year => String(year.id) === String(row.yearId))?.name : '';
            const button = List.createAction({
              label: row.name, symbol: 'school', detail: year,
              onClick: event => onPick(row, event.currentTarget)
            });
            button.dataset.classId = String(row.id);
            list.append(button);
          });
          section.append(heading, list);
          fragment.append(section);
        });
        container.replaceChildren(fragment);
        updateIcons();
      }

      render() {
        const available = classTable.rows.length > 0;
        this.empty.hidden = available;
        this.container.hidden = !available;
        this.classList(this.container, (row, button) => this.openClass(row, button));
      }

      clearEditors() {
        this.editors.forEach(editor => editor.destroy());
        this.editors.clear();
      }

      showPicker(trigger) {
        if (!classTable.rows.length) {
          navigate('class-records');
          return;
        }
        this.clearEditors();
        this.title.textContent = 'انتخاب کلاس';
        const description = document.createElement('p');
        description.className = 'ui-assignment-description';
        description.textContent = 'کلاسی را که می‌خواهید دروس آن را تعیین کنید، انتخاب کنید.';
        const list = document.createElement('div');
        list.className = 'ui-grade-groups';
        this.content.replaceChildren(description, list);
        this.classList(list, row => this.openClass(row, trigger));
        this.modal.show(trigger);
      }

      openClass(row, trigger) {
        this.clearEditors();
        this.title.textContent = row.name;
        const description = document.createElement('p');
        description.className = 'ui-assignment-description';
        description.textContent = 'برای تعیین دروس به این صنف، روی هر درس کلیک کنید.';
        this.content.replaceChildren(description);
        if (!subjectTable.rows.length) {
          const empty = document.createElement('div');
          empty.className = 'ui-empty-state';
          const message = document.createElement('p');
          message.textContent = 'شما تا هنوز درسی نساخته‌اید';
          const add = document.createElement('button');
          add.type = 'button';
          add.className = 'ui-text-action';
          add.innerHTML = '<span class="ui-text-action-label">یکی بسازید</span>' + icon('add');
          add.addEventListener('click', () => { this.modal.close(); navigate('subjects'); });
          empty.append(message, add);
          this.content.append(empty);
        } else {
          const list = document.createElement('div');
          list.className = 'ui-list ui-list--actions';
          if (!this.records.has(row.id)) this.records.set(row.id, new Map());
          const assigned = this.records.get(row.id);
          subjectTable.rows.forEach(subject => {
            const entry = document.createElement('div');
            entry.className = 'ui-list-entry';
            const teacher = document.createElement('div');
            teacher.className = 'ui-assigned-teacher';
            teacher.hidden = !assigned.has(subject.id);
            const button = List.createAction({
              label: subject.name, symbol: 'subjects', checked: assigned.has(subject.id),
              onClick: async () => {
                const enabled = !assigned.has(subject.id);
                if(!enabled&&!confirm('حذف درس و سوابق نمرات مرتبط؟'))return;
                try{button.disabled=true;await saveAssignment(row.id,subject.id,enabled?{teacher_id:null,sort_order:0}:null);}catch(error){toast(error.message);return;}finally{button.disabled=false;}
                if (enabled) assigned.set(subject.id, '');
                else { assigned.delete(subject.id); this.orders.get(row.id)?.delete(subject.id); }
                button.setAttribute('aria-checked', String(enabled));
                teacher.hidden = !enabled;
                if (enabled) this.makeTeacherSelect(row.id, subject.id, teacher, assigned);
                else {
                  this.editors.get(subject.id)?.destroy();
                  this.editors.delete(subject.id);
                  teacher.replaceChildren();
                }
              }
            });
            entry.append(button, teacher);
            list.append(entry);
          });
          this.content.append(list);
          subjectTable.rows.forEach((subject, index) => {
            if (assigned.has(subject.id)) this.makeTeacherSelect(row.id, subject.id, list.children[index].lastElementChild, assigned);
          });
        }
        updateIcons();
        if (this.modal.open) {
          this.content.scrollTop = 0;
          this.modal.closeButton.focus();
        } else this.modal.show(trigger);
      }

      makeTeacherSelect(classId, subjectId, container, assigned) {
        this.editors.get(subjectId)?.destroy();
        const field = document.createElement('div');
        field.className = 'ui-field ui-select-field';
        const select = document.createElement('select');
        select.id = 'assignment-teacher-' + classId + '-' + subjectId;
        const label = document.createElement('label');
        label.htmlFor = select.id;
        label.textContent = 'استاد مضمون';
        teacherOptions().forEach(option => {
          const el = document.createElement('option');
          el.value = option.value;
          el.textContent = option.label;
          select.append(el);
        });
        if (!teacherTable.rows.length) select.options[0].textContent = 'ابتدا استاد بسازید';
        select.value = assigned.get(subjectId) || '';
        select.disabled = !teacherTable.rows.length;
        select.addEventListener('change',async()=>{
          const previous=assigned.get(subjectId);
          try{await saveAssignment(classId,subjectId,{teacher_id:select.value?Number(select.value):null});assigned.set(subjectId,select.value);}
          catch(error){select.value=previous||'';editor.sync();toast(error.message);}
        });
        const arrow = document.createElement('span');
        arrow.className = 'ui-select-arrow';
        arrow.setAttribute('aria-hidden', 'true');
        field.append(label, select, arrow);
        const orderField=document.createElement('div');orderField.className='ui-field';
        const orderLabel=document.createElement('label');orderLabel.textContent='ترتیب';
        const order=document.createElement('input');order.id='assignment-order-'+classId+'-'+subjectId;orderLabel.htmlFor=order.id;order.type='number';order.min='0';order.step='1';order.inputMode='numeric';order.dir='ltr';
        if(!this.orders.has(classId))this.orders.set(classId,new Map());
        const orders=this.orders.get(classId);order.value=orders.get(subjectId)??0;
        order.addEventListener('change',async()=>{if(!order.validity.valid||order.value===''){order.value=orders.get(subjectId)??0;toast('ترتیب باید عدد صحیح نامنفی باشد.');return;}try{await saveAssignment(classId,subjectId,{sort_order:Number(order.value)});orders.set(subjectId,Number(order.value));}catch(error){order.value=orders.get(subjectId)??0;toast(error.message);}});
        orderField.append(orderLabel,order);container.replaceChildren(field,orderField);
        const editor = new SelectComponent(field);
        this.editors.set(subjectId, editor);
      }
    }

    const classSubjectAssignments = new ClassSubjectAssignments({
      container: byId('classSubjectGroups'),
      empty: byId('classSubjectEmpty'),
      modalElement: byId('classSubjectModal')
    });
    // Academic records share the selected class, but attendance and marks are period-specific.
    const enrollmentStore = new Map(), attendanceStore = new Map(), markStore = new Map();
    let nextEnrollmentId = 0, enrollmentProfileId = null, academicRoute = null;
    const selectedClass = () => classTable.rows.find(row => String(row.id) === classroom.value && String(row.yearId) === workspaceYear.value);
    const classKey = () => selectedClass()?.id ?? null;
    const currentEnrollments = () => enrollmentStore.get(classKey()) || [];
    const periodName = period => period === 'TERM_1' ? 'چهار و نیم ماه' : 'سالانه';
    const periodKey = (id, period = term.value) => `${id}:${period}`;
    let indexedStudentRows, studentsById, cachedStudentOptions;
    function studentIndex() {
      if (indexedStudentRows !== studentTable.rows) {
        indexedStudentRows = studentTable.rows;
        studentsById = new Map(indexedStudentRows.map(row => [String(row.id), row]));
        cachedStudentOptions = null;
      }
      return studentsById;
    }
    const studentName = (id, full = false) => {
      const row = studentIndex().get(String(id));
      return row ? [row.first_name, ...(full ? [row.last_name] : []), row.father_name, ...(full ? [row.grandfather_name] : [])].filter(Boolean).join(' - ') : '—';
    };
    const studentOptions = () => {
      studentIndex();
      return cachedStudentOptions ||= [{value:'',label:'انتخاب دانش‌آموز'}, ...indexedStudentRows.map(row => ({value:String(row.id),label:studentName(row.id,true)}))];
    };
    const assignedSubjects = () => {
      const assigned = classSubjectAssignments.records.get(classKey());
      return subjectTable.rows.filter(row => assigned?.has(row.id)&&canWriteSubject(classKey(),row.id)).sort((a,b)=>(classSubjectAssignments.orders.get(classKey())?.get(a.id)??0)-(classSubjectAssignments.orders.get(classKey())?.get(b.id)??0)||a.id-b.id);
    };
    const attendanceKeys = ['present','absent','sick','leave'];
    const emptyAttendance = () => ({present:'',absent:'',sick:'',leave:'',exception:false});
    const attendanceComplete = (record, period) => {
      const row = attendanceStore.get(periodKey(record.id,period));
      return Boolean(row && attendanceKeys.every(key => row[key] !== '' && integerValue(row[key]) !== null));
    };
    const readiness = (record, period) => {
      const subjects = assignedSubjects();
      const marks = markStore.get(periodKey(record.id,period)) || {};
      return attendanceComplete(record,period) && subjects.length > 0 && subjects.every(subject => marks[subject.id] != null && marks[subject.id] !== '');
    };
    function statusCell(cell, row, period, editing, index, table) {
      const first = period === 'TERM_1', key = first ? 'term1_status' : 'term2_status';
      const annualAllowed = !['REGISTERED','DEPRIVED'].includes(row.term1_status ?? 'REGISTERED');
      if (!editing || (!first && !annualAllowed)) {
        cell.textContent = resultStatus(row,period);
        return;
      }
      const current = row[key] ?? (first ? 'REGISTERED' : '');
      const original = table.rows.find(record => record.id === row.id)?.[key];
      const options = first ? ['REGISTERED','ABSENT','TRANSFERRED_OUT'] : ['', 'REGISTERED','TRANSFERRED_OUT'];
      // Existing calculated decisions may be kept, but only administrative decisions can be selected manually.
      if (original && !options.includes(original)) options.unshift(original);
      if (!options.includes(current)) options.unshift(current);
      cell.classList.add('ui-table-edit-cell');
      const field = document.createElement('div');
      field.className = 'ui-select-field ui-table-select';
      const select = document.createElement('select');
      select.id = table.body.id + '-' + index + '-' + key;
      const label = document.createElement('label');
      label.className = 'ui-visually-hidden';
      label.htmlFor = select.id;
      label.textContent = 'وضعیت ' + periodName(period) + '، ردیف ' + (index + 1);
      select.replaceChildren(...options.map(value => new Option(value ? resultStatus({...row,[key]:value},period) : 'تعیین نشده', value)));
      select.value = current;
      const arrow = document.createElement('span');
      arrow.className = 'ui-select-arrow';
      arrow.setAttribute('aria-hidden','true');
      field.append(label,select,arrow);
      cell.append(field);
      const editor = new SelectComponent(field);
      table.editors.push(editor);
      table.controls.push({index,column:table.columns.find(column=>column.key===key),control:editor.button});
      select.addEventListener('change', () => {
        row[key] = select.value || null;
        if (first) {
          if (['REGISTERED','DEPRIVED'].includes(row[key])) row.term2_status = null;
          table.render();
          byId(select.id+'-trigger')?.focus();
        }
      });
    }
    const enrollmentColumns = [
      {key:'id',label:'شناسه',readonly:true},
      {key:'studentId',label:'دانش‌آموز',type:'select',required:true,options:studentOptions},
      {key:'readiness',label:'آمادگی نتیجه',readonly:true,renderCell:(cell,row)=>{cell.textContent = row.id == null ? '—' : (readinessLabels.get(row.id)||'در حال بررسی');}},
      {key:'term1_status',label:'وضعیت چهار و نیم ماه',renderCell:(cell,row,editing,index,table)=>statusCell(cell,row,'TERM_1',editing,index,table)},
      {key:'term2_status',label:'وضعیت سالانه',renderCell:(cell,row,editing,index,table)=>statusCell(cell,row,'TERM_2',editing,index,table)},
      {key:'term1_remarks',label:'ملاحظات چهار و نیم ماه',type:'text',maxLength:120},{key:'term2_remarks',label:'ملاحظات سالانه',type:'text',maxLength:120}
    ];
    const tableElements = prefix => ({container:byId(prefix+'Container'),body:byId(prefix+'Body'),empty:byId(prefix+'Empty'),actions:byId(prefix+'Actions')});
    const academicInvalid = (column,index,message) => toast(message || column.label+' را در ردیف '+(index+1).toLocaleString('fa-AF')+' بررسی کنید.');
    function prepareEnrollmentValidation(rows) {
      const current = currentEnrollments(), classId = classKey(), yearId = selectedClass()?.yearId;
      const draftIds = new Set(rows.map(row=>row.id));
      const sameClass = countKeys([...rows, ...current.filter(row=>!draftIds.has(row.id))].map(row=>String(row.studentId)));
      const classesInYear = new Set(classTable.rows.filter(row=>row.yearId===yearId && row.id!==classId).map(row=>row.id));
      const otherClass = new Set();
      for (const id of classesInYear) for (const row of enrollmentStore.get(id)||[]) otherClass.add(String(row.studentId));
      return {sameClass, otherClass, previous: new Map(current.map(row=>[row.id,row])), students:studentIndex()};
    }
    const enrollmentValidate = (row,index,rows,context) => {
      const issues = [], id=String(row.studentId);
      if (row.studentId && !context.students.has(id)) issues.push({key:'studentId',message:'یک دانش‌آموز ثبت‌شده را انتخاب کنید.'});
      if (row.studentId && context.sameClass.get(id)>1) issues.push({key:'studentId',message:'این دانش‌آموز قبلاً در این کلاس ثبت‌نام شده است.'});
      if (row.studentId && context.otherClass.has(id)) issues.push({key:'studentId',message:'این دانش‌آموز در همین سال تعلیمی در کلاس دیگری ثبت‌نام شده است.'});
      const previous = context.previous.get(row.id);
      if (previous && String(previous.studentId)!==id && (Object.values(previous.finalized||{}).some(Boolean) || ['TERM_1','TERM_2'].some(p=>attendanceStore.has(periodKey(row.id,p))||markStore.has(periodKey(row.id,p))))) issues.push({key:'studentId',message:'این ثبت‌نام دارای سوابق است؛ تغییر دانش‌آموز امکان‌پذیر نیست.'});
      return issues;
    };
    const enrollmentTable = new EditableTable({...tableElements('enrollment'),columns:enrollmentColumns,appendGuard:canAppendEnrollment,
      rowLinkKey:'studentId',rowLinkHash:row=>'#enrollment-profile/'+row.id,onRowOpen:row=>{enrollmentProfileId=row.id; navigate('enrollment-profile');},
      createRow:()=>({id:null,studentId:'',finalized:{},term1_status:'REGISTERED',term2_status:null,term1_remarks:'',term2_remarks:''}),validateRow:enrollmentValidate,prepareValidation:prepareEnrollmentValidation,onInvalid:academicInvalid,
      prepareCommit:rows=>rows.map(row=>({...row,id:row.id ?? ++nextEnrollmentId,membershipNumber:row.membershipNumber??(studentTable.rows.find(st=>String(st.id)===String(row.studentId))?.membershipNumber||1)})),
      onCommit(rows){enrollmentStore.set(classKey(),rows);toast('ثبت‌نام‌ها ذخیره شدند.');},onCancel(){refreshEnrollmentToolbar();}
    });
    const enrollmentProfileTable = new EditableTable({...tableElements('enrollmentProfile'),columns:enrollmentColumns,fixedRows:true,createRow:()=>({}),validateRow:enrollmentValidate,prepareValidation:prepareEnrollmentValidation,onInvalid:academicInvalid,
      onCommit(rows){enrollmentStore.set(classKey(),currentEnrollments().map(record=>record.id===enrollmentProfileId ? rows[0] : record));toast('ثبت‌نام به‌روزرسانی شد.');}
    });
    const enrollmentToolbar = new ToolbarComponent(byId('enrollmentToolbar'));
    const enrollmentProfileToolbar = new ToolbarComponent(byId('enrollmentProfileToolbar'));
    const finalizeModal = new ModalComponent(byId('finalizeModal'));
    function guardClass() {
      if (!selectedClass()) {toast('ابتدا سال تعلیمی و یک کلاس ثبت‌شده را در صفحه خانه انتخاب کنید.');navigate('dashboard');return false;}
      return true;
    }
    function canAppendEnrollment() {
      if (!guardClass()) return false;
      if (!studentTable.rows.length) {toast('ابتدا اطلاعات هویتی دانش‌آموز را ثبت کنید.');navigate('student-records');return false;}
      return true;
    }
    function addEnrollment() { enrollmentTable.addRow(); }
    async function removeEnrollments(ids) {
      if(!ids.length){toast('حداقل یک ثبت‌نام را انتخاب کنید.');return false;}
      if(!confirm('ثبت‌نام‌ها و نمرات و ضوابط مرتبط حذف شوند؟'))return false;
      try{for(const id of ids)await modernApi('/api/enrollments/'+id,'DELETE');await reloadModernData();return true;}
      catch(error){toast(error.message);await reloadModernData();return false;}
    }
    function finalizeEnrollments(ids,trigger,after) {
      if(!ids.length){toast('حداقل یک ثبت‌نام را انتخاب کنید.');return;}
      const list=document.createElement('div');list.className='ui-list ui-list--actions';
      for(const period of ['TERM_1','TERM_2'])list.append(List.createAction({label:periodName(period),symbol:'grades',onClick:async()=>{
        finalizeModal.close();let complete=0,failed=0;
        for(const id of ids){try{await modernApi('/api/enrollments/'+id+'/result/finalize','POST',{term:period});complete++;}catch(error){failed++;toast(error.message);}}
        after?.();await reloadModernData();renderPage(readRoute());toast(complete+' ثبت‌نام قطعی شد؛ '+failed+' ناموفق.');
      }}));
      byId('finalizeContent').replaceChildren(list);updateIcons();finalizeModal.show(trigger);
    }
    function startEnrollmentSelection(mode) {
      if (enrollmentTable.editing || !enrollmentTable.rows.length) {toast('ابتدا ثبت‌نام‌ها را آماده کنید.');return;}
      if (enrollmentTable.beginSelection(async ids=>{
        if (mode==='delete') {if(await removeEnrollments(ids)){enrollmentTable.endSelection();renderPage('enrollments');}}
        else finalizeEnrollments(ids,byId('enrollmentActions').querySelector('[data-table-confirm]'),()=>enrollmentTable.endSelection());
      },refreshEnrollmentToolbar)) refreshEnrollmentToolbar();
    }
    function refreshEnrollmentToolbar() {
      enrollmentToolbar.setActions(enrollmentTable.selection ? [{label:'انتخاب همه',run:()=>enrollmentTable.selectAll()}] : [
        {label:'حذف',run:()=>startEnrollmentSelection('delete')},
        {label:'ویرایش',run:()=>{if(enrollmentTable.rows.length)enrollmentTable.beginEdit();}},
        {label:'قطعی‌سازی جمعی',run:trigger=>{if(!enrollmentTable.editing)finalizeEnrollments(currentEnrollments().map(row=>row.id),trigger);}},
        {label:'قطعی‌سازی تکی',run:()=>startEnrollmentSelection('finalize')}
      ]);
    }
    refreshEnrollmentToolbar();
    enrollmentProfileToolbar.setActions([
      {label:'حذف',run:async()=>{if(!enrollmentProfileTable.editing && await removeEnrollments([enrollmentProfileId]))navigate('enrollments');}},
      {label:'ویرایش',run:()=>{if(enrollmentProfileTable.rows.length)enrollmentProfileTable.beginEdit();}},
      {label:'کارنامه',run:()=>openExistingPreview('/transcript/?enrollment_id='+enrollmentProfileId)},
      {label:'قطعی‌سازی',run:trigger=>{if(!enrollmentProfileTable.editing&&enrollmentProfileTable.rows.length)finalizeEnrollments([enrollmentProfileId],trigger);}}
    ]);
    function exceptionCell(cell,row,editing) {
      const button=document.createElement('button');button.type='button';button.className='ui-table-switch';button.setAttribute('role','switch');button.setAttribute('aria-label','استثنا');button.setAttribute('aria-checked',String(Boolean(row.exception)));button.disabled=!editing;
      const mark=document.createElement('span');mark.className='ui-switch-mark';mark.setAttribute('aria-hidden','true');button.append(mark);cell.append(button);
      button.addEventListener('click',()=>{row.exception=!row.exception;button.setAttribute('aria-checked',String(row.exception));});
    }
    const attendanceColumns=[{key:'studentId',label:'دانش‌آموز',readonly:true,renderCell:(cell,row)=>cell.textContent=studentName(row.studentId)},...attendanceKeys.map((key,i)=>({key,label:['حاضر','غیرحاضر','مریض','رخصت'][i],type:'number',min:0,step:1,dir:'ltr'})),{key:'exception',label:'استثنا',renderCell:exceptionCell}];
    const attendanceTable=new EditableTable({...tableElements('attendance'),columns:attendanceColumns,fixedRows:true,createRow:()=>({}),onInvalid:academicInvalid,
      validateRow(row){
        if(attendanceKeys.every(key=>row[key]===''))return [];
        const invalid=attendanceKeys.filter(key=>row[key]!==''&&integerValue(row[key])===null);
        if(invalid.length)return invalid.map(key=>({key,message:'روزها باید عدد صحیح نامنفی باشند.'}));
        const expected=selectedClass()?.[term.value==='TERM_1'?'term1Days':'annualDays'];
        if(expected==null||expected==='')return [{key:'present',message:'ابتدا ایام تعلیمی این دوره را در اطلاعات صنف تعیین کنید.'}];
        const total=attendanceKeys.reduce((sum,key)=>sum+(integerValue(row[key])??0),0);
        return !row.exception && expected!=null && total!==Number(expected) ? [{key:'present',message:'مجموع روزها باید برابر ایام دوره ('+expected+') باشد؛ برای دانش‌آموز استثنا سوئیچ را فعال کنید.'}] : [];
      },
      onCommit(rows){for(const row of rows){const key=periodKey(row.id);const values=Object.fromEntries(attendanceKeys.map(field=>[field,row[field]===''?'':integerValue(row[field])]));const old=attendanceStore.get(key)||emptyAttendance(), next={...values,exception:row.exception};const changed=[...attendanceKeys,'exception'].some(field=>old[field]!==next[field]);if(attendanceKeys.every(field=>next[field]==='')&&!next.exception)attendanceStore.delete(key);else attendanceStore.set(key,next);const enrollment=currentEnrollments().find(record=>record.id===row.id);if(changed&&enrollment?.finalized?.[term.value])enrollment.finalized={...enrollment.finalized,[term.value]:false};}toast('ضوابط حاضری ذخیره شد.');}
    });
    const annualExceptions=new Map();
    function annualExceptionCell(cell,row,editing,index){
      exceptionCell(cell,row,editing);
      const button=cell.querySelector('button');
      button.addEventListener('click',()=>{for(const input of cell.parentElement.querySelectorAll('input[type=number]'))input.max=row.exception?100:60;});
    }
    const marksTable=new EditableTable({...tableElements('marks'),columns:[],fixedRows:true,createRow:()=>({}),onInvalid:academicInvalid,
      onCommit(rows){const annual=term.value==='TERM_2';for(const record of currentEnrollments()){
        const key=periodKey(record.id),previous=markStore.get(key)||{},values={...previous};
        const studentRow=annual?rows.find(row=>row.id===record.id):null;
        if(annual&&!studentRow)continue;
        for(const subject of assignedSubjects()){
          const raw=annual?studentRow['subject_'+subject.id]:rows.find(row=>row.id===subject.id)?.['student_'+record.id];
          values[subject.id]=raw==null||raw===''?'':Number(raw);
        }
        let changed=Object.keys(values).some(id=>(previous[id]??'')!==values[id]);
        if(annual){changed||=Boolean(annualExceptions.get(record.id))!==Boolean(studentRow.exception);annualExceptions.set(record.id,Boolean(studentRow.exception));}
        if(Object.values(values).every(value=>value===''))markStore.delete(key);else markStore.set(key,values);
        if(changed&&record.finalized?.[term.value])record.finalized={...record.finalized,[term.value]:false};
      }toast('نمرات ذخیره شد.');}
    });
    const originalMakeCell=marksTable.makeCell.bind(marksTable);
    marksTable.makeCell=(column,row,index)=>{const cell=originalMakeCell(column,row,index);if(term.value==='TERM_2'&&column.key.startsWith('subject_')){const input=cell.querySelector('input');if(input)input.max=row.exception?100:60;}return cell;};
    function updateMarksTable(){
      if(marksTable.editing)return;
      const records=currentEnrollments(),subjects=assignedSubjects(),annual=term.value==='TERM_2';
      const previousRows=marksTable.rows, previousColumns=marksTable.columns;
      if(annual){marksTable.columns=[{key:'student',label:'دانش‌آموز',readonly:true},...subjects.map(subject=>({key:'subject_'+subject.id,label:subject.name,type:'number',min:0,max:60,step:'any',dir:'ltr'})),{key:'exception',label:'استثنا',renderCell:annualExceptionCell}];
        marksTable.rows=records.length&&subjects.length?records.map(record=>({id:record.id,student:studentName(record.studentId),exception:!!annualExceptions.get(record.id),...Object.fromEntries(subjects.map(subject=>['subject_'+subject.id,markStore.get(periodKey(record.id))?.[subject.id]??'']))})):[];
      }else{marksTable.columns=[{key:'subject',label:'درس',readonly:true},...records.map(record=>({key:'student_'+record.id,label:studentName(record.studentId),type:'number',min:0,max:40,step:'any',dir:'ltr'}))];
        marksTable.rows=records.length&&subjects.length?subjects.map(subject=>({id:subject.id,subject:subject.name,...Object.fromEntries(records.map(record=>['student_'+record.id,markStore.get(periodKey(record.id))?.[subject.id]??'']))})):[];}
      const sameColumns=previousColumns.length===marksTable.columns.length&&previousColumns.every((c,i)=>c.key===marksTable.columns[i].key&&c.label===marksTable.columns[i].label);
      const sameRows=previousRows.length===marksTable.rows.length&&previousRows.every((row,i)=>Object.keys(row).length===Object.keys(marksTable.rows[i]).length&&Object.keys(row).every(key=>row[key]===marksTable.rows[i][key]));
      if(sameColumns&&sameRows&&marksTable.renderedRows===previousRows){marksTable.rows=previousRows;marksTable.columns=previousColumns;return;}
      const tr=document.createElement('tr');for(const [index,column] of marksTable.columns.entries()){const th=document.createElement('th');th.scope='col';if(index===0&&!annual){th.className='ui-marks-corner';th.innerHTML='<span>نمره</span><span>درس</span>';}else th.textContent=column.label;tr.append(th);}
      byId('marksHead').replaceChildren(tr);marksTable.render();
    }
    function editAttendance(){if(!guardClass())return;const days=selectedClass()?.[term.value==='TERM_1'?'term1Days':'annualDays'];if(days==null||days===''){toast('ابتدا ایام تعلیمی این دوره را در اطلاعات صنف تعیین کنید.');return;}if(!attendanceTable.rows.length){navigate('enrollments');return;}attendanceTable.beginEdit();}
    function editMarks(){if(!guardClass())return;if(!marksTable.rows.length){navigate(currentEnrollments().length?'class-subjects':'enrollments');return;}marksTable.beginEdit();}
    byId('enrollmentEmptyAdd').addEventListener('click',addEnrollment);
    byId('enrollmentProfileEmptyAdd').addEventListener('click',()=>navigate('enrollments'));
    byId('attendanceEmptyAdd').addEventListener('click',editAttendance);
    byId('marksEmptyAdd').addEventListener('click',editMarks);
    function prepareAcademicPage(destination){
      if(academicRoute!==destination){
        const previous={'enrollments':enrollmentTable,'enrollment-profile':enrollmentProfileTable,'attendance':attendanceTable,'grades':marksTable}[academicRoute];
        if(previous?.selection)previous.endSelection();if(previous?.editing)previous.cancel();
        academicRoute=destination;
      }
      enrollmentToolbar.show(destination==='enrollments'&&modernAccount.is_admin);enrollmentProfileToolbar.show(destination==='enrollment-profile');
      const prefix={'enrollments':'enrollment','enrollment-profile':'enrollmentProfile','attendance':'attendance','grades':'marks'}[destination];if(!prefix)return;
      const cls=selectedClass(); const context=byId(prefix+'Context');
      context.textContent=cls ? `${cls.name} · سال تعلیمی ${workspaceYear.native.selectedOptions[0]?.label||''}${['attendance','grades'].includes(destination)?' · '+periodName(term.value):''}${destination==='grades'?' · نمره از '+(term.value==='TERM_1'?'۰ تا ۴۰':'۰ تا ۶۰ (استثنا: تا ۱۰۰)'):''}`:'ابتدا یک کلاس ثبت‌شده و سال تعلیمی را در صفحه خانه انتخاب کنید.';
      if(destination==='enrollments'){if(!enrollmentTable.editing&&!enrollmentTable.selection){enrollmentTable.rows=currentEnrollments();enrollmentTable.render();}refreshEnrollmentToolbar();}
      if(destination==='enrollment-profile'&&!enrollmentProfileTable.editing){enrollmentProfileTable.rows=currentEnrollments().filter(row=>row.id===enrollmentProfileId);enrollmentProfileTable.render();}
      if(destination==='attendance'&&!attendanceTable.editing){attendanceTable.rows=currentEnrollments().map(row=>({id:row.id,studentId:row.studentId,...(attendanceStore.get(periodKey(row.id))||emptyAttendance())}));attendanceTable.render();}
      if(destination==='grades')updateMarksTable();
    }

    let toastTimer;
    function toast(message) {
      clearTimeout(toastTimer);
      byId('toastMsg').textContent = message;
      byId('toast').hidden = false;
      toastTimer = setTimeout(() => byId('toast').hidden = true, 4400);
    }
    byId('closeToast').addEventListener('click', () => { clearTimeout(toastTimer); byId('toast').hidden = true; });
    class BottomNavigation {
      constructor(element, onNavigate) {
        this.element = element;
        this.items = Array.from(element.querySelectorAll('[data-nav]'));
        this.items.forEach(item => item.addEventListener('click', () => {
          onNavigate(item.dataset.nav, item.lastElementChild.textContent);
        }));
      }
      select(destination) {
        this.items.forEach(item => {
          if (item.dataset.nav === destination) item.setAttribute('aria-current', 'page');
          else item.removeAttribute('aria-current');
        });
      }
    }
    const userEditModal = new ModalComponent(byId('userEditModal'));
    const userDeleteModal = new ModalComponent(byId('userDeleteModal'));
    let nextUserId = 1, editedUserId = null, userAvatarDraft = null, userRecordSaved = false;
    function editUserAvatar(event) {
      const row = managedUsers.find(item=>item.id===editedUserId);
      avatarPicker.show(userAvatarDraft || ownAvatar(row, 'users'), event.currentTarget, choice=>{userAvatarDraft=choice;renderAvatar(byId('userAvatarButton'),choice);});
    }
    byId('userAvatarButton').addEventListener('click',editUserAvatar);
    byId('userAvatarEdit').addEventListener('click',editUserAvatar);
    const userDate = () => {const parts=Object.fromEntries(solarCalendar.formatToParts(new Date()).map(part=>[part.type,part.value]));return `${parts.year}/${parts.month.padStart(2,'0')}/${parts.day.padStart(2,'0')}`;};
    const userTable = new EditableTable({
      container:byId('userTableContainer'),body:byId('userTableBody'),empty:byId('userEmpty'),actions:byId('userTableActions'),rows:managedUsers,
      columns:[{key:'id',label:'شناسه',readonly:true},{key:'username',label:'نام کاربری',readonly:true,dir:'auto'},{key:'status',label:'وضعیت',readonly:true},{key:'created',label:'تاریخ ثبت',readonly:true,dir:'ltr'},{key:'updated',label:'تاریخ آخرین تغییر شمسی',readonly:true,dir:'ltr'}],
      fixedRows:true,appendAction:trigger=>openUser(null,trigger),createRow:()=>({}),rowLinkKey:'username',rowLinkHash:()=> '#users',onRowOpen:row=>openUser(row.id)
    });
    function openUser(id,trigger) {
      const row = managedUsers.find(item=>item.id===id);
      editedUserId = row?.id ?? null;
      userRecordSaved = false; userAvatarDraft = null;
      renderAvatar(byId('userAvatarButton'),ownAvatar(row,'users'));
      byId('userEditTitle').textContent = row ? 'ویرایش کاربر' : 'افزودن کاربر';
      byId('userName').value = row?.username || '';
      byId('userPassword').value = '';
      byId('userPassword').placeholder = row ? 'برای حفظ گذرواژه فعلی خالی بگذارید' : '';
      byId('userDelete').hidden=!row||!!row.is_admin;byId('userActive').checked=row?!!row.is_active:true;byId('userActive').disabled=!!row?.is_admin;
      for (const input of [byId('userName'),byId('userPassword')]) {input.removeAttribute('aria-invalid');input.closest('.ui-field').classList.remove('is-invalid');}
      userEditModal.show(trigger);
    }
    function userInvalid(input,message) {input.setAttribute('aria-invalid','true');input.closest('.ui-field').classList.add('is-invalid');input.focus();input.setCustomValidity(message);input.reportValidity();input.setCustomValidity('');toast(message);}
    byId('userEmptyAdd').addEventListener('click',event=>openUser(null,event.currentTarget));
    byId('userCancel').addEventListener('click',()=>userEditModal.close());
    for (const input of [byId('userName'),byId('userPassword')]) input.addEventListener('input',()=>{input.removeAttribute('aria-invalid');input.closest('.ui-field').classList.remove('is-invalid');});
    byId('userEditModal').addEventListener('close',()=>{byId('userPassword').value='';userAvatarDraft=null;});
    byId('userForm').addEventListener('submit',async event=>{
      event.preventDefault();
      const username=byId('userName').value.trim(),password=byId('userPassword').value;
      if(!username)return userInvalid(byId('userName'),'نام کاربری را وارد کنید.');
      if(editedUserId==null&&!password)return userInvalid(byId('userPassword'),'گذرواژه را وارد کنید.');
      const save=event.target.querySelector('[type="submit"]');
      if(save.disabled)return;
      save.disabled=true;
      try{
        const saved=await modernApi('/api/users'+(editedUserId!=null?'/'+editedUserId:''),editedUserId!=null?'PATCH':'POST',{username,...(password?{password}:{}),is_active:byId('userActive').checked});
        editedUserId=saved.id; userRecordSaved=true;
        byId('userPassword').value='';
        if(userAvatarDraft)await persistAvatar('users',saved.id,userAvatarDraft);
        userAvatarDraft=null;
        await reloadModernData();userEditModal.close();userTable.render();toast('اطلاعات کاربر ذخیره شد.');
      }catch(error){
        if(userRecordSaved){
          try{await reloadModernData();userTable.render();}catch{}
        }
        toast(userRecordSaved?'اطلاعات کاربر ثبت شد؛ '+error.message:error.message);
      }
      finally{save.disabled=false;}
    });
    byId('userDelete').addEventListener('click',event=>{
      const row=managedUsers.find(item=>item.id===editedUserId); if(!row)return;
      byId('userDeleteMessage').textContent='آیا می‌خواهید کاربر «'+row.username+'» را حذف کنید؟';
      userDeleteModal.show(event.currentTarget);
    });
    byId('userDeleteCancel').addEventListener('click',()=>userDeleteModal.close());
    byId('userDeleteConfirm').addEventListener('click',async()=>{
      const row=managedUsers.find(item=>item.id===editedUserId);if(!row)return;
      try{await modernApi('/api/users/'+row.id,'DELETE');await reloadModernData();userDeleteModal.close();userEditModal.close();userTable.render();toast('کاربر حذف شد.');}
      catch(error){toast(error.message);}
    });
    class DraftForm {
      constructor({form,save,cancel,initial,read,write,onSave,validate}) {
        Object.assign(this,{form,save,cancel,read,write,onSave,validate});this.saved={...initial};
        form.addEventListener('input',()=>this.refresh());
        form.addEventListener('change',()=>this.refresh());
        cancel.addEventListener('click',()=>this.reset());
        form.addEventListener('submit',async event=>{
          event.preventDefault();if(!this.dirty||this.saving)return;
          const value=this.read();if(this.validate&&!this.validate(value))return;
          this.saving=true;this.save.disabled=this.cancel.disabled=true;
          try{await this.onSave?.(value);this.saved={...value};this.reset();}catch(error){toast(error.message);}finally{this.saving=false;this.refresh();}
        });
        this.reset();
      }
      get dirty(){return JSON.stringify(this.saved)!==JSON.stringify(this.read());}
      refresh(){this.save.disabled=this.cancel.disabled=!this.dirty;}
      reset(){this.write(this.saved);this.refresh();}
    }
    const schoolFields=['schoolFullName','schoolProvince','schoolDistrict','schoolPrincipal'];
    const schoolDraft = new DraftForm({form:byId('schoolForm'),save:byId('schoolSave'),cancel:byId('schoolCancel'),
      initial:{schoolFullName:byId('schoolName').textContent,schoolProvince:'',schoolDistrict:'',schoolPrincipal:''},
      read:()=>Object.fromEntries(schoolFields.map(id=>[id,byId(id).value])),
      write:value=>schoolFields.forEach(id=>byId(id).value=value[id]),
      validate:value=>{if(value.schoolFullName.trim())return true;byId('schoolFullName').focus();toast('نام کامل مکتب را وارد کنید.');return false;},
      onSave:async value=>{const saved=await modernApi('/api/school-settings','PUT',{school_name:value.schoolFullName,province:value.schoolProvince,education_office:value.schoolDistrict,principal:value.schoolPrincipal});byId('schoolName').textContent=saved.school_name;toast('اطلاعات مکتب ذخیره شد.');}
    });
    const networkAll=byId('networkAll'),networkMdns=byId('networkMdns'),networkDomain=byId('networkDomain');
    function readNetwork(){return {all:networkAll.getAttribute('aria-checked')==='true',mdns:networkMdns.getAttribute('aria-checked')==='true',domain:networkDomain.value};}
    function showNetwork(){
      const value=readNetwork();byId('domainWrap').hidden=!value.mdns;
      const status=byId('networkInterfaces');status.replaceChildren(document.createTextNode('تنظیم انتخاب‌شده: '+(value.all?'0.0.0.0':'127.0.0.1')+':'+(location.port||80)));
      const runtime=window.edupixelNetworkRuntime;
      for(const endpoint of runtime?.endpoints||[]){const line=document.createElement('bdi');line.textContent=endpoint.interface+' — '+endpoint.address+':'+runtime.port+' · '+endpoint.state;status.append(line);}
      if(runtime?.diagnostics?.length){const details=document.createElement('details'),summary=document.createElement('summary'),pre=document.createElement('pre');summary.textContent='جزئیات mDNS';pre.style.whiteSpace='pre-wrap';pre.textContent=runtime.diagnostics.join('\n');details.append(summary,pre);status.append(details);}
    }
    const networkDraft=new DraftForm({form:byId('networkForm'),save:byId('networkSave'),cancel:byId('networkCancel'),initial:{all:false,mdns:false,domain:'edupixel.local'},read:readNetwork,
      write:value=>{networkAll.setAttribute('aria-checked',String(value.all));networkMdns.setAttribute('aria-checked',String(value.mdns));networkDomain.value=value.domain;showNetwork();},
      validate:value=>{if(!value.mdns||/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.local$/i.test(value.domain.trim()))return true;networkDomain.focus();toast('نام دامنه محلی معتبر مانند edupixel.local وارد کنید.');return false;},
      onSave:async value=>{const saved=await modernApi('/api/technical-settings','PUT',{all_interfaces:value.all,mdns_name:value.mdns?value.domain:''});window.edupixelNetworkRuntime=saved.mdns_runtime;showNetwork();toast('تنظیمات ذخیره شد. برای اعمال تغییرات شبکه برنامه را دوباره اجرا کنید.');}
    });
    for(const button of [networkAll,networkMdns])button.addEventListener('click',()=>{button.setAttribute('aria-checked',String(button.getAttribute('aria-checked')!=='true'));showNetwork();networkDraft.refresh();});
    const passwordForm=byId('passwordForm');
    function resetPasswordForm(){passwordForm.reset();for(const button of passwordForm.querySelectorAll('.password-toggle')){const input=byId(button.getAttribute('aria-controls'));input.type='password';input.removeAttribute('aria-invalid');button.setAttribute('aria-pressed','false');button.setAttribute('aria-label','نمایش گذرواژه');button.querySelector('.eye-slash').setAttribute('hidden','');}}
    for(const button of passwordForm.querySelectorAll('.password-toggle')) button.addEventListener('click',()=>{
      const input=byId(button.getAttribute('aria-controls')),visible=input.type==='password';input.type=visible?'text':'password';button.setAttribute('aria-pressed',String(visible));button.setAttribute('aria-label',visible?'پنهان کردن گذرواژه':'نمایش گذرواژه');button.querySelector('.eye-slash').toggleAttribute('hidden',!visible);
    });
    for(const input of passwordForm.querySelectorAll('input')) input.addEventListener('input',()=>input.removeAttribute('aria-invalid'));
    let passwordReturn='dashboard';
    byId('passwordBack').addEventListener('click',()=>navigate(passwordReturn));
    passwordForm.addEventListener('submit',async event=>{
      event.preventDefault();const current=byId('currentPassword'),next=byId('newPassword');
      if(!current.value||!next.value){const input=!current.value?current:next;input.setAttribute('aria-invalid','true');input.focus();toast('گذرواژه فعلی و جدید را وارد کنید.');return;}
      if(current.value===next.value){next.setAttribute('aria-invalid','true');next.focus();toast('گذرواژه جدید باید متفاوت باشد.');return;}
      try{await modernApi('/api/auth/password','POST',{current_password:current.value,password:next.value});resetPasswordForm();navigate(passwordReturn);toast('گذرواژه تغییر کرد.');}catch(error){toast(error.message);}
    });
    let settingsRoute=null;
    function prepareSettingsPage(destination){
      if(settingsRoute!==destination){
        if(settingsRoute==='school-settings')schoolDraft.reset();
        if(settingsRoute==='settings')networkDraft.reset();
        if(settingsRoute==='password')resetPasswordForm();
        if(destination==='password')passwordReturn=settingsRoute&&settingsRoute!=='password'?settingsRoute:'dashboard';
        settingsRoute=destination;
      }
      if(destination==='teachers')teacherTable.render();
    }
    function membershipSnapshot(student){return {membershipNumber:student.membershipNumber||1,asas_number:student.asas_number,admission_type:student.admission_type,admission_date:student.admission_date,admission_year:student.admission_year,admission_grade:student.admission_grade,admission_section:student.admission_section,admission_letter_number:student.admission_letter_number,admission_authority:student.admission_authority,withdrawal:student.withdrawal?{...student.withdrawal}:null};}
    function renderMembershipHistory(student){
      const root=byId('membershipHistory');root.replaceChildren();
      for(const m of [...(student.membershipHistory||[]),membershipSnapshot(student)]){
        const section=document.createElement('section');section.className='ui-membership-section';const title=document.createElement('h3');title.textContent='شماره اساس: '+(m.asas_number||'—');section.append(title);
        const registrations=[...enrollmentStore].flatMap(([cid,records])=>records.filter(record=>String(record.studentId)===String(student.id)&&(record.membershipNumber||1)===m.membershipNumber).map(record=>({classroom:classTable.rows.find(c=>c.id===cid),record}))).filter(e=>e.classroom).sort((a,b)=>String(academicYearTable.rows.find(y=>String(y.id)===String(a.classroom.yearId))?.name||'').localeCompare(String(academicYearTable.rows.find(y=>String(y.id)===String(b.classroom.yearId))?.name||'')));
        const first=registrations[0]?.classroom,year=academicYearTable.rows.find(y=>String(y.id)===String(first?.yearId));
        const born=solarDateKey(student.birth_date)==null?'':normalizeSolarDate(student.birth_date),admitted=solarDateKey(m.admission_date)==null?'':normalizeSolarDate(m.admission_date);let age='—';if(born&&admitted&&solarDateKey(born)!=null&&solarDateKey(admitted)!=null){const b=born.split('/'),a=admitted.split('/');const years=Number(a[0])-Number(b[0])-(a.slice(1).join('/')<b.slice(1).join('/')?1:0);if(years>=0)age=years.toLocaleString('fa-AF');}else if(born&&/^\d{4}$/.test(String(m.admission_year||'').replace(/[۰-۹٠-٩]/g,d=>String(d.charCodeAt(0)&15)))){const years=Number(String(m.admission_year).replace(/[۰-۹٠-٩]/g,d=>String(d.charCodeAt(0)&15)))-Number(born.slice(0,4));if(years>=0)age=years.toLocaleString('fa-AF')+' (تقریبی)';}
        const grid=document.createElement('div');grid.className='ui-student-profile-grid';
        function subgroup(label,content){
          const block=document.createElement('section'),heading=document.createElement('h4');
          heading.textContent=label;block.append(heading,content);grid.append(block);
        }
        subgroup('شمولیت',createStudentDetailTable([['سال',m.admission_year||year?.name],['نوع',m.admission_type],['تاریخ',m.admission_date],['سن',age],['صنف',m.admission_grade||first?.grade],['شعبه',m.admission_section||first?.group],['شماره مکتوب',m.admission_letter_number],['مرجع',m.admission_authority]]));
        subgroup('انفکاک',createStudentDetailTable([['تاریخ',m.withdrawal?.date],['شماره',m.withdrawal?.letter],['مرجع',m.withdrawal?.authority]]));
        const wrap=document.createElement('div');wrap.className='ui-detail-table-wrap';const table=document.createElement('table');table.className='ui-table ui-detail-table';const tr=table.createTHead().insertRow();for(const label of ['صنف','سال تعلیمی']){const th=document.createElement('th');th.scope='col';th.textContent=label;tr.append(th);}const body=table.createTBody();for(const {classroom:cls} of registrations){const row=body.insertRow();row.insertCell().textContent=cls.name;row.insertCell().textContent=academicYearTable.rows.find(y=>String(y.id)===String(cls.yearId))?.name||'—';}if(!registrations.length){const cell=body.insertRow().insertCell();cell.colSpan=2;cell.textContent='ثبت‌نامی وجود ندارد.';}wrap.append(table);subgroup('ثبت‌نام‌ها',wrap);section.append(grid);root.append(section);
      }
    }
    function openExistingPreview(path){window.open(new URL(path,location.origin).href,'_blank','noopener');}
    function openStudentRecordPreview(id){const student=studentTable.rows.find(row=>row.id===id);if(!student)return;openExistingPreview('/reports/student-record.html?student_id='+id+'&membership_id='+(student.membership_id??id));}
    const reportPaths={'report/cover':'cover','report/results':'results','report/opinion':'review','report/result-list':'summary','report/subject-list':'subjects','report/students-by-result':'result-lists','report/grade12-summary':'grade12-statistics-all','report/grade12-single':'grade12-statistics','report/marks-slip':'grades'};
    function openClassReport(id){const cls=selectedClass();if(!cls){toast('ابتدا کلاس ثبت‌شده را در خانه انتخاب کنید.');return;}const path=reportPaths[id];if(path.startsWith('grade12-statistics')&&(String(cls.grade)!=='12'||term.value!=='TERM_2')){toast('آمار دوازدهم برای دوره سالانه صنف دوازدهم است.');return;}const q=new URLSearchParams({class_id:cls.id});if(path!=='cover')q.set('term',term.value);openExistingPreview('/reports/'+path+'.html?'+q);}
    const recordToolbars = [
      {page:'student-records', table:studentTable, resource:'students', toolbar:new ToolbarComponent(byId('studentToolbar')),
        leadingActions:[{label:'ورود اطلاعات از طریق اکسل',run:()=>{if(studentTable.editing){toast('ابتدا تغییرات جدول را تأیید یا لغو کنید.');return;}navigate('excel-import');}}]},
      {page:'teachers', table:teacherTable, resource:'teachers', toolbar:new ToolbarComponent(byId('teacherToolbar'))},
      {page:'academic-years', table:academicYearTable, resource:'academic-years', toolbar:new ToolbarComponent(byId('academicYearToolbar'))},
      {page:'class-records', table:classTable, resource:'classes', toolbar:new ToolbarComponent(byId('classToolbar'))},
      {page:'subjects', table:subjectTable, resource:'subjects', toolbar:new ToolbarComponent(byId('subjectToolbar'))}
    ];
    // Excel mapping and canvas interface adapted from public/excel-import.js.
    let excelImportCleanup=null;
    function closeExcelImport(){if(excelImportCleanup)excelImportCleanup();excelImportCleanup=null;}
    const ExcelMapping=(()=>{
      const colName=c=>{let label='';for(c++;c>0;c=Math.floor((c-1)/26))label=String.fromCharCode(65+(c-1)%26)+label;return label;};
      const colIndex=label=>[...label.toUpperCase()].reduce((n,ch)=>n*26+ch.charCodeAt(0)-64,0)-1;
      function range(text){const match=/^([A-Z]+)(\d+):([A-Z]+)(\d+)$/i.exec(text.trim());if(!match)throw new Error('محدوده را مانند B8:B62 وارد کنید.');const[a,b]=[colIndex(match[1]),colIndex(match[3])],[r,s]=[Number(match[2])-1,Number(match[4])-1];return{c0:Math.min(a,b),c1:Math.max(a,b),r0:Math.min(r,s),r1:Math.max(r,s)};}
      const address=r=>colName(r.c0)+(r.r0+1)+':'+colName(r.c1)+(r.r1+1);
      function extract(keys,mappings,cells,start,end){if(!Number.isInteger(start)||!Number.isInteger(end)||start<0||end<start||end-start>=1000)throw new Error('محدوده باید بین ۱ تا ۱۰۰۰ ردیف باشد.');const rows=[];for(let r=start;r<=end;r++){const values=keys.map(key=>{const mapped=mappings[key];if(!mapped)return '';const parts=[];for(let c=mapped.c0;c<=mapped.c1;c++){const value=String(cells[r+':'+c]??'').replace(/[\r\n\t]+/g,' ').trim();if(value)parts.push(value);}return parts.join('، ');});if(values.some(Boolean))rows.push(values);}return rows;}
      const columnX=(column,width,cellWidth,gutter,scroll,rtl)=>rtl?width-gutter-(column+1)*cellWidth+scroll:gutter+column*cellWidth-scroll;
      const columnAt=(x,width,cellWidth,gutter,scroll,rtl)=>Math.floor(((rtl?width-x:x)-gutter+scroll)/cellWidth);
      return{colName,colIndex,range,address,extract,columnX,columnAt};
    })();
    async function openStandaloneWorkbook(file){return openWorkbookWorker(file);}
    function renderExcelImport(area){
      const fields=identityColumns.filter(f=>f.key!=='photo').map(f=>({name:f.key,label:f.label,required:f.required}));
      area.innerHTML=`<section class="excel-import">
      <header class="excel-tools"><a class="excel-button" href="#student-records">بازگشت</a><strong>ورود مستقیم اکسل</strong><label class="excel-button excel-file">انتخاب فایل <input type="file" accept=".xlsx,.xlsm,.xls,.xlsb" aria-label="انتخاب فایل اکسل"></label><select data-sheet aria-label="صفحه اکسل" disabled></select><span data-filename></span><span class="excel-spacer"></span><button type="button" data-apply class="excel-primary" disabled>اعمال به جدول</button></header>
      <div class="excel-tools"><button type="button" data-mode="pan" aria-pressed="true">پیمایش</button><button type="button" data-mode="select" aria-pressed="false">انتخاب محدوده</button><button type="button" data-zoom="-1" aria-label="کوچک‌نمایی">−</button><button type="button" data-zoom="0" aria-label="بازنشانی زوم">۱۰۰٪</button><button type="button" data-zoom="1" aria-label="بزرگ‌نمایی">+</button><label>شروع <input data-start type="number" min="1" value="1"></label><label>پایان <input data-end type="number" min="1" value="1"></label><button type="button" data-rtl aria-pressed="false" aria-label="نمایش جدول از راست به چپ">RTL</button><button type="button" data-toggle aria-expanded="true">فیلدها</button></div>
      <div class="excel-body"><aside class="excel-mappings" aria-label="نگاشت فیلدها"><div class="excel-range-tools"><p data-active-field></p><div class="excel-range"><input data-range dir="ltr" placeholder="B8:B62" aria-label="محدوده سلول‌ها"><button type="button" data-set>تأیید</button><button type="button" data-clear>پاک</button></div></div><div data-fields aria-label="فیلدهای دانش‌آموز"></div></aside><div class="excel-viewport" tabindex="0" aria-label="پیش‌نمایش فقط خواندنی اکسل"><div class="excel-space"></div><canvas aria-hidden="true"></canvas></div></div><div class="excel-status" role="status" aria-live="polite" aria-atomic="true"></div></section>`;
      const root=area.querySelector('.excel-import'),find=selector=>root.querySelector(selector),viewport=find('.excel-viewport'),canvas=find('canvas'),spacer=find('.excel-space'),ctx=canvas.getContext('2d');
      const status=find('[role=status]'),start=find('[data-start]'),end=find('[data-end]'),rangeInput=find('[data-range]'),sheets=find('[data-sheet]');
      let workbook,sheet,mappings={},active=fields[0].name,mode='pan',scale=1,selection=null,frame=0,closed=false,rtl=false,toastTimer,loadToken=0;const touches=new Map();let drag=null,pinch=null;
      function message(value,kind='info',persistent=false){clearTimeout(toastTimer);status.textContent=value;status.dataset.kind=kind;status.classList.add('visible');if(!persistent)toastTimer=setTimeout(()=>status.classList.remove('visible'),kind==='error'?6500:3500);}
      const horizontalScroll=()=>Math.max(0,rtl?-viewport.scrollLeft:viewport.scrollLeft),scrollHorizontally=value=>{viewport.scrollLeft=(rtl?-1:1)*Math.max(0,value);};
      const getRows=()=>({r0:Number(start.value)-1,r1:Number(end.value)-1}),size=()=>({w:108*scale,h:24*scale,head:28,left:42}),selectedRange=()=>mappings[active]?{...mappings[active],...getRows()}:null;
      const fieldList=find('[data-fields]');for(const field of fields){const button=document.createElement('button');button.type='button';button.dataset.field=field.name;const label=document.createElement('span');label.textContent=field.label+(field.required?' *':'');const value=document.createElement('b');value.dir='ltr';button.append(label,value);fieldList.append(button);}
      function updateFields(){const rows=getRows();for(const button of fieldList.children){const name=button.dataset.field;button.setAttribute('aria-pressed',String(active===name));button.querySelector('b').textContent=mappings[name]?ExcelMapping.address({...mappings[name],...rows}):'—';}find('[data-active-field]').textContent=fields.find(field=>field.name===active).label;rangeInput.value=selectedRange()?ExcelMapping.address(selectedRange()):'';find('[data-apply]').disabled=!sheet||fields.some(f=>f.required&&!mappings[f.name]);schedule();}
      function chooseMode(value){mode=value;root.querySelectorAll('[data-mode]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.mode===mode)));viewport.dataset.mode=mode;}
      function resize(){const{w,h,head,left}=size();spacer.style.width=(left+(sheet?.cols||1)*w)+'px';spacer.style.height=(head+(sheet?.rows||1)*h)+'px';schedule();}
      function schedule(){if(!frame&&!closed)frame=requestAnimationFrame(draw);}
      function draw(){frame=0;const width=viewport.clientWidth,height=viewport.clientHeight,dpr=window.devicePixelRatio||1;if(!width||!height)return;canvas.style.width=width+'px';canvas.style.height=height+'px';canvas.style.transform=`translate(${viewport.scrollLeft}px,${viewport.scrollTop}px)`;canvas.width=Math.ceil(width*dpr);canvas.height=Math.ceil(height*dpr);ctx.setTransform(dpr,0,0,dpr,0,0);ctx.fillStyle='#fff';ctx.fillRect(0,0,width,height);if(!sheet)return;
        const{w,h,head,left}=size(),sx=horizontalScroll(),sy=viewport.scrollTop,gutterX=rtl?width-left:0,gridX=rtl?0:left,cellX=c=>ExcelMapping.columnX(c,width,w,left,sx,rtl),c0=Math.max(0,Math.floor(sx/w)),c1=Math.min(sheet.cols-1,Math.ceil((sx+width-left)/w)),r0=Math.max(0,Math.floor(sy/h)),r1=Math.min(sheet.rows-1,Math.ceil((sy+height-head)/h)),chosen=selection||selectedRange();
        ctx.font=`${Math.max(7,11*scale)}px Vazirmatn,sans-serif`;ctx.textBaseline='middle';ctx.save();ctx.beginPath();ctx.rect(gridX,head,Math.max(0,width-left),Math.max(0,height-head));ctx.clip();
        for(let r=r0;r<=r1;r++)for(let c=c0;c<=c1;c++){const x=cellX(c),y=head+r*h-sy;if(chosen&&r>=chosen.r0&&r<=chosen.r1&&c>=chosen.c0&&c<=chosen.c1){ctx.fillStyle='#d8eae4';ctx.fillRect(x,y,w,h);}ctx.strokeStyle='#d6dfd9';ctx.strokeRect(x+.5,y+.5,w,h);const value=sheet.cells[r+':'+c];if(value){ctx.save();ctx.beginPath();ctx.rect(x+3,y,w-6,h);ctx.clip();ctx.fillStyle='#24352f';ctx.direction=/[\u0600-\u06ff]/.test(value)?'rtl':'ltr';ctx.textAlign=ctx.direction==='rtl'?'right':'left';ctx.fillText(value,ctx.direction==='rtl'?x+w-4:x+4,y+h/2);ctx.restore();}}
        for(const merge of sheet.merges||[]){if(merge.e.r<r0||merge.s.r>r1||merge.e.c<c0||merge.s.c>c1)continue;const x=cellX(rtl?merge.e.c:merge.s.c),y=head+merge.s.r*h-sy,mw=(merge.e.c-merge.s.c+1)*w,mh=(merge.e.r-merge.s.r+1)*h;ctx.fillStyle=chosen&&chosen.r0<=merge.e.r&&chosen.r1>=merge.s.r&&chosen.c0<=merge.e.c&&chosen.c1>=merge.s.c?'#d8eae4':'#fff';ctx.fillRect(x,y,mw,mh);ctx.strokeStyle='#d6dfd9';ctx.strokeRect(x+.5,y+.5,mw,mh);const value=sheet.cells[merge.s.r+':'+merge.s.c];if(value){ctx.save();ctx.beginPath();ctx.rect(x+3,y,mw-6,mh);ctx.clip();ctx.fillStyle='#24352f';ctx.direction=/[\u0600-\u06ff]/.test(value)?'rtl':'ltr';ctx.textAlign='center';ctx.fillText(value,x+mw/2,y+mh/2);ctx.restore();}}
        ctx.restore();ctx.fillStyle='#edf2ef';ctx.fillRect(0,0,width,head);ctx.fillRect(gutterX,0,left,height);ctx.direction='ltr';ctx.textAlign='center';ctx.fillStyle='#33443c';ctx.strokeStyle='#c5d0c9';for(let c=c0;c<=c1;c++){const x=cellX(c);ctx.strokeRect(x+.5,0,w,head);ctx.fillText(ExcelMapping.colName(c),x+w/2,head/2);}for(let r=r0;r<=r1;r++){const y=head+r*h-sy;ctx.strokeRect(gutterX,y+.5,left,h);ctx.fillText(String(r+1),gutterX+left/2,y+h/2);}ctx.fillStyle='#e0e8e3';ctx.fillRect(gutterX,0,left,head);}
      function setScale(value,x=viewport.clientWidth/2,y=viewport.clientHeight/2){const before=size(),oldX=horizontalScroll(),oldY=viewport.scrollTop,anchor=rtl?viewport.clientWidth-x:x;scale=Math.max(.35,Math.min(3,value));resize();scrollHorizontally((oldX+anchor-before.left)*scale/(before.w/108)-anchor+before.left);viewport.scrollTop=(oldY+y-before.head)*scale/(before.h/24)-y+before.head;find('[data-zoom="0"]').textContent=Math.round(scale*100)+'٪';}
      function point(event){const rect=viewport.getBoundingClientRect(),{w,h,left,head}=size(),x=event.clientX-rect.left-viewport.clientLeft,y=event.clientY-rect.top-viewport.clientTop;return{x,y,c:Math.max(0,Math.min(sheet.cols-1,ExcelMapping.columnAt(x,viewport.clientWidth,w,left,horizontalScroll(),rtl))),r:Math.max(0,Math.min(sheet.rows-1,Math.floor((y+viewport.scrollTop-head)/h))),header:y<head};}
      function selectRange(value){if(!sheet)throw new Error('ابتدا فایل را انتخاب کنید.');if(![value.r0,value.r1,value.c0,value.c1].every(Number.isSafeInteger)||value.r0<0||value.r1>=sheet.rows||value.c0<0||value.c1>=sheet.cols||value.r1-value.r0>=1000)throw new Error('محدوده نامعتبر است یا بیش از ۱۰۰۰ ردیف دارد.');if(value.c0!==value.c1&&!['current_residence','permanent_residence'].includes(active))throw new Error('برای این فیلد فقط یک ستون انتخاب کنید.');if(Object.keys(mappings).length&&(value.r0!==getRows().r0||value.r1!==getRows().r1))throw new Error('ردیف شروع و پایان باید برای همه فیلدها یکسان باشد.');start.value=value.r0+1;end.value=value.r1+1;mappings[active]={c0:value.c0,c1:value.c1};selection=null;updateFields();message('محدوده '+fields.find(field=>field.name===active).label+' ثبت شد.','success');}
      function attempt(fn){try{fn();}catch(error){message(error.message,'error');selection=null;schedule();}}
      async function loadSheet(name){const token=++loadToken;sheet=null;mappings={};selection=null;start.value=end.value=1;updateFields();resize();message('در حال خواندن صفحه…','info',true);try{const data=await workbook.sheet(name);if(closed||token!==loadToken)return;sheet=data;viewport.scrollLeft=viewport.scrollTop=0;end.value=Math.min(sheet.rows,1000);updateFields();resize();message('محدوده ردیف‌ها و ستون هر فیلد را تعیین کنید.');}catch(e){if(!closed&&token===loadToken)message(e.message,'error');}}
      find('input[type=file]').addEventListener('change',async event=>{const file=event.target.files[0];if(!file)return;if(file.size>32*1024*1024){message('حداکثر حجم فایل ۳۲ مگابایت است.','error');return;}const token=++loadToken;sheet=null;mappings={};selection=null;sheets.disabled=true;updateFields();resize();find('[data-filename]').textContent=file.name;message('در حال خواندن فایل…','info',true);try{const book=await openStandaloneWorkbook(file);if(closed||token!==loadToken){book.close();return;}workbook?.close();workbook=book;sheets.replaceChildren(...book.sheets.map(s=>new Option(s.name+(s.hidden?' (مخفی)':''),s.name)));sheets.disabled=false;sheets.value=(book.sheets.find(s=>!s.hidden)||book.sheets[0])?.name||'';if(sheets.value)loadSheet(sheets.value);}catch(error){if(!closed&&token===loadToken)message(error.message,'error');}});
      sheets.addEventListener('change',()=>loadSheet(sheets.value));fieldList.addEventListener('click',event=>{const button=event.target.closest('[data-field]');if(!button)return;active=button.dataset.field;selection=null;chooseMode('select');updateFields();});find('[data-set]').addEventListener('click',()=>attempt(()=>selectRange(ExcelMapping.range(rangeInput.value))));root.addEventListener('keydown',event=>{if(event.key==='Enter'&&!event.isComposing&&(event.target===rangeInput||event.target===viewport)){event.preventDefault();find('[data-set]').click();}});find('[data-clear]').addEventListener('click',()=>{delete mappings[active];selection=null;updateFields();});[start,end].forEach(input=>input.addEventListener('change',()=>{selection=null;updateFields();}));root.querySelectorAll('[data-mode]').forEach(b=>b.addEventListener('click',()=>chooseMode(b.dataset.mode)));root.querySelectorAll('[data-zoom]').forEach(b=>b.addEventListener('click',()=>setScale(+b.dataset.zoom?scale*Math.pow(1.2,+b.dataset.zoom):1)));find('[data-rtl]').addEventListener('click',event=>{const offset=horizontalScroll();rtl=!rtl;viewport.dir=rtl?'rtl':'ltr';event.currentTarget.setAttribute('aria-pressed',String(rtl));scrollHorizontally(offset);schedule();});find('[data-toggle]').addEventListener('click',event=>{const panel=find('.excel-mappings');panel.hidden=!panel.hidden;event.target.setAttribute('aria-expanded',String(!panel.hidden));schedule();});viewport.addEventListener('scroll',schedule,{passive:true});viewport.addEventListener('wheel',event=>{if(event.ctrlKey){event.preventDefault();const rect=viewport.getBoundingClientRect();setScale(scale*Math.exp(-event.deltaY*.002),event.clientX-rect.left-viewport.clientLeft,event.clientY-rect.top-viewport.clientTop);}else if(event.shiftKey){event.preventDefault();const delta=event.deltaY||event.deltaX,unit=event.deltaMode===1?16:event.deltaMode===2?viewport.clientWidth:1;scrollHorizontally(horizontalScroll()+delta*unit);}},{passive:false});
      canvas.addEventListener('pointerdown',event=>{if(!sheet||event.button!==0)return;viewport.focus({preventScroll:true});canvas.setPointerCapture(event.pointerId);touches.set(event.pointerId,point(event));if(touches.size===2){const[a,b]=[...touches.values()];pinch={distance:Math.hypot(a.x-b.x,a.y-b.y),scale};drag=null;selection=null;return;}const p=point(event);drag={p,id:event.pointerId,sx:horizontalScroll(),sy:viewport.scrollTop};if(mode==='select'){selection={r0:p.header?getRows().r0:p.r,r1:p.header?getRows().r1:p.r,c0:p.c,c1:p.c};schedule();}});
      canvas.addEventListener('pointermove',event=>{if(!touches.has(event.pointerId)||!sheet)return;const p=point(event);touches.set(event.pointerId,p);if(pinch&&touches.size===2){const[a,b]=[...touches.values()];if(pinch.distance>0)setScale(pinch.scale*Math.hypot(a.x-b.x,a.y-b.y)/pinch.distance,(a.x+b.x)/2,(a.y+b.y)/2);return;}if(!drag||drag.id!==event.pointerId)return;if(mode==='pan'){scrollHorizontally(drag.sx+(rtl?p.x-drag.p.x:drag.p.x-p.x));viewport.scrollTop=drag.sy+drag.p.y-p.y;}else{selection={c0:Math.min(p.c,drag.p.c),c1:Math.max(p.c,drag.p.c),r0:drag.p.header?getRows().r0:Math.min(p.r,drag.p.r),r1:drag.p.header?getRows().r1:Math.max(p.r,drag.p.r)};rangeInput.value=ExcelMapping.address(selection);schedule();}});
      function release(event){touches.delete(event.pointerId);if(pinch){if(!touches.size)pinch=null;drag=null;return;}if(drag?.id===event.pointerId&&mode==='select'&&selection){if(event.type==='pointerup'){viewport.focus({preventScroll:true});rangeInput.value=ExcelMapping.address(selection);message('با Enter یا دکمه تأیید، محدوده را ثبت کنید.');}else selection=null;schedule();}drag=null;}canvas.addEventListener('pointerup',release);canvas.addEventListener('pointercancel',release);
      find('[data-apply]').addEventListener('click',()=>attempt(()=>{if(selection)throw new Error('ابتدا محدوده انتخاب‌شده را تأیید یا پاک کنید.');if(!sheet||fields.some(f=>f.required&&!mappings[f.name]))throw new Error('فیلدهای الزامی را تعیین کنید.');const{r0,r1}=getRows();if(r1>=sheet.rows)throw new Error('ردیف پایان خارج از صفحه است.');const keys=fields.map(f=>f.name),rows=ExcelMapping.extract(keys,mappings,sheet.cells,r0,r1);if(!rows.length)throw new Error('هیچ اطلاعاتی در محدوده انتخاب‌شده یافت نشد.');navigate('student-records');studentTable.editScope=null;studentTable.draft=[];for(const values of rows){const row=studentTable.createRow();keys.forEach((k,i)=>row[k]=values[i]);studentTable.draft.push(row);}studentTable.render();toast(rows.length.toLocaleString('fa-AF')+' ردیف از اکسل وارد شد. اطلاعات را بررسی کنید.');}));
      const observer=new ResizeObserver(schedule);observer.observe(viewport);excelImportCleanup=()=>{closed=true;loadToken++;workbook?.close();observer.disconnect();clearTimeout(toastTimer);if(frame)cancelAnimationFrame(frame);};chooseMode('pan');updateFields();resize();message('فایل اکسل را انتخاب کنید. اطلاعات تا ذخیره نهایی ثبت نمی‌شود.');
    }

    const pages = {
      timetable: {element:byId('timetable-page'),title:'برنامه زمانی | ادوپیکسل',hash:'#timetable',parent:'classes',breadcrumb:'برنامه زمانی'},
      help: {element:byId('help-page'), title:'راهنما | ادوپیکسل',hash:'#help',parent:'dashboard',breadcrumb:'راهنما'},
      'excel-import': {element:byId('excel-import-page'),title:'ورود اطلاعات از اکسل | ادوپیکسل',hash:'#excel-import'},
      users: {element:byId('users-page'), title:'کاربران | ادوپیکسل',hash:'#users',parent:'dashboard',breadcrumb:'کاربران',addLabel:'افزودن کاربر',add:trigger=>openUser(null,trigger)},
      'school-settings': {element:byId('school-settings-page'),title:'پیکربندی مکتب | ادوپیکسل',hash:'#school-settings',parent:'dashboard',breadcrumb:'پیکربندی مکتب'},
      settings: {element:byId('settings-page'),title:'تنظیمات | ادوپیکسل',hash:'#settings',parent:'dashboard',breadcrumb:'تنظیمات'},
      password: {element:byId('password-page'),title:'تغییر گذرواژه | ادوپیکسل',hash:'#password'},
      dashboard: { element: byId('dashboard-home'), title: 'ادوپیکسل', hash: '#home' },
      classes: { element: byId('classes-page'), title: 'کلاس‌ها | ادوپیکسل', hash: '#classes' },
      students: { element: byId('students-page'), title: 'دانش‌آموز | ادوپیکسل', hash: '#students' },
      extended: { element: byId('extended-page'), title: 'صفحات گسترده | ادوپیکسل', hash: '#extended' },
      teachers: {
        element: byId('teachers-page'),
        title: 'اساتید | ادوپیکسل',
        hash: '#teachers',
        parent: 'classes',
        breadcrumb: 'ایجاد اساتید',
        addLabel: 'افزودن استاد',
        add: addTeacherRow
      },
      'academic-years': {
        element: byId('academic-years-page'),
        title: 'سال تحصیلی | ادوپیکسل',
        hash: '#academic-years',
        parent: 'classes',
        breadcrumb: 'ایجاد سال تحصیلی',
        addLabel: 'افزودن سال تحصیلی',
        add: addAcademicYearRow
      },
      'class-records': {
        element: byId('class-records-page'),
        title: 'ایجاد کلاس | ادوپیکسل',
        hash: '#class-records',
        parent: 'classes',
        breadcrumb: 'ایجاد کلاس',
        addLabel: 'افزودن کلاس',
        add: addClassRow
      },
      subjects: {
        element: byId('subjects-page'),
        title: 'ایجاد درس | ادوپیکسل',
        hash: '#subjects',
        parent: 'classes',
        breadcrumb: 'ایجاد درس',
        addLabel: 'افزودن درس',
        add: addSubjectRow
      },
      'student-records': { element:byId('student-records-page'), title:'ثبت دانش‌آموز | ادوپیکسل', hash:'#student-records', parent:'students', breadcrumb:'ثبت دانش‌آموز', addLabel:'افزودن دانش‌آموز', add:addStudentRow },
      'student-profile': { element:byId('student-profile-page'), title:'نمایه دانش‌آموز | ادوپیکسل', hash:'#student-profile', parent:'student-records', breadcrumb:'نمایه دانش‌آموز' },
      enrollments: {element:byId('enrollments-page'),title:'ثبت‌نام‌ها | ادوپیکسل',hash:'#enrollments',parent:'students',breadcrumb:'ثبت‌نام‌ها',addLabel:'افزودن ثبت‌نام',add:addEnrollment},
      'enrollment-profile': {element:byId('enrollment-profile-page'),title:'نمایه ثبت‌نام | ادوپیکسل',hash:'#enrollment-profile',parent:'enrollments',breadcrumb:'نمایه ثبت‌نام'},
      attendance: {element:byId('attendance-page'),title:'ضوابط حاضری | ادوپیکسل',hash:'#attendance',parent:'students',breadcrumb:'ضوابط حاضری',addLabel:'ویرایش ضوابط حاضری',add:editAttendance},
      grades: {element:byId('grades-page'),title:'نمرات | ادوپیکسل',hash:'#grades',parent:'students',breadcrumb:'نمرات',addLabel:'ویرایش نمرات',add:editMarks},
      'class-subjects': {
        element: byId('class-subjects-page'),
        title: 'دروس کلاس‌ها | ادوپیکسل',
        hash: '#class-subjects',
        parent: 'classes',
        breadcrumb: 'اتصال دروس به کلاس‌ها',
        addLabel: 'افزودن درس به کلاس',
        add: trigger => classSubjectAssignments.showPicker(trigger)
      }
    };
    class PageBar {
      constructor(element) {
        this.element = element;
        this.breadcrumb = byId('operationBreadcrumb');
        this.addButton = byId('operationAdd');
        this.helpButton = byId('operationHelp');
        this.helpButton.addEventListener('click', () => { if (this.page) showPageHelp(this.page.element, this.helpButton); });
        this.backButton = byId('operationBack');
        this.backButton.addEventListener('click', () => { if (this.page) navigate(this.page.parent); });
        this.addButton.addEventListener('click', () => {
          if (this.page && this.page.add) this.page.add(this.addButton);
        });
      }
      render(page) {
        this.page = page.parent ? page : null;
        this.element.hidden = !this.page;
        document.body.classList.toggle('has-page-bar', Boolean(this.page));
        if (!this.page) return;
        const parent = pages[page.parent];
        const link = document.createElement('a');
        link.href = parent.hash;
        link.textContent = page.parent === 'dashboard' ? 'خانه' : parent.element.querySelector('h1')?.textContent || parent.breadcrumb || parent.element.getAttribute('aria-label');
        link.addEventListener('click', event => {
          event.preventDefault();
          navigate(page.parent);
        });
        const separator = document.createElement('span');
        separator.textContent = '»';
        separator.setAttribute('aria-hidden', 'true');
        const current = document.createElement('span');
        current.setAttribute('aria-current', 'page');
        current.textContent = page.breadcrumb;
        this.breadcrumb.replaceChildren(link, separator, current);
        this.helpButton.hidden = !pageHelp.has(page.element);
        this.addButton.hidden = !page.add || !canEditPage(page) || (page === pages['student-records'] && studentTable.editScope != null);
        this.addButton.setAttribute('aria-label', page.addLabel || 'افزودن');
      }
    }
    const pageBar = new PageBar(byId('operationBar'));
    const bottomNavigation = new BottomNavigation(byId('bottomNav'), (destination, label) => {
      if (Object.prototype.hasOwnProperty.call(pages, destination)) {
        navigate(destination);
      } else {
        toast(label + ' — پیش‌نمایش طراحی');
      }
    });
    function renderPage(destination, moveFocus = false) {
      if (!Object.prototype.hasOwnProperty.call(pages, destination) || !allowedPage(destination)) destination = 'dashboard';
      if (SelectComponent.active) SelectComponent.active.close();
      if (modal.open) modal.close();
      if (pageHelpModal.open) pageHelpModal.close();
      if (classSubjectAssignments.modal.open) classSubjectAssignments.modal.close();
      if (studentActionForm.modal.open) studentActionForm.modal.close();
      if (finalizeModal.open) finalizeModal.close();
      if (userDeleteModal.open) userDeleteModal.close();
      if (avatarPicker.modal.open) avatarPicker.modal.close();
      if (userEditModal.open) userEditModal.close();
      if (timetableModal.open) timetableModal.close();
      prepareSettingsPage(destination);
      prepareAcademicPage(destination);
      Object.entries(pages).forEach(([id, page]) => {
        page.element.hidden = id !== destination;
      });
      if (destination === 'dashboard') syncWorkspaceChoices();
      if (destination === 'student-profile') renderStudentProfile();
      profileToolbar.show(destination === 'student-profile');
      for (const {page,toolbar} of recordToolbars) toolbar.show(destination===page&&modernAccount.is_admin);
      if(destination==='excel-import'){if(!excelImportCleanup)renderExcelImport(byId('excel-import-page'));}else closeExcelImport();
      document.body.classList.toggle('excel-import-view',destination==='excel-import');
      if (destination === 'extended') updateExtendedWorkspace();
      if (destination === 'class-records') classTable.render();
      if(destination==='student-records')studentTable.render();
      if(destination==='users')userTable.render();
      if(destination==='academic-years')academicYearTable.render();
      if(destination==='subjects')subjectTable.render();
      if (destination === 'class-subjects') classSubjectAssignments.render();
      if (destination === 'timetable') openTimetable();
      EditableTable.updateLayouts();
      const activeGrid = pages[destination].element.classList.contains('ui-grid-page');
      document.body.classList.toggle('grid-view', activeGrid);
      document.body.classList.toggle('grid-toolbar-view', activeGrid && Boolean(document.querySelector('.ui-toolbar:not([hidden])')));
      pageBar.render(pages[destination]);
      let root = destination; while (pages[root].parent) root = pages[root].parent;
      bottomNavigation.select(root);
      document.body.classList.toggle('password-view',destination==='password');
      byId('profileButton').hidden = ['password','excel-import'].includes(destination);
      byId('bottomNav').hidden = ['password','excel-import'].includes(destination);
      document.title = pages[destination].title;
      if (typeof modernHost !== 'undefined') modernHost.sync(destination);
      window.scrollTo(0, 0);
      document.body.scrollTop = 0;
      if (moveFocus) {
        const heading = pages[destination].element.querySelector('h1') || pages[destination].element;
        heading.setAttribute('tabindex', '-1');
        heading.focus({ preventScroll: true });
      }
    }
    function navigate(destination) {
      const page = pages[destination];
      if (!page) return;
      const hash = destination === 'student-profile' ? page.hash + '/' + profileId : destination === 'enrollment-profile' ? page.hash + '/' + enrollmentProfileId : page.hash;
      if (location.hash !== hash) location.hash = hash;
      showModernRoute(true);
    }
    const readRoute = () => { const enrollmentMatch = location.hash.match(/^#enrollment-profile\/(\d+)$/); if (enrollmentMatch) { enrollmentProfileId=Number(enrollmentMatch[1]); return 'enrollment-profile'; } const match = location.hash.match(/^#student-profile\/(\d+)$/); if (match) { profileId=Number(match[1]); return 'student-profile'; } return Object.keys(pages).find(id => pages[id].hash === location.hash) || 'dashboard'; };
    window.addEventListener('hashchange', () => {if(modernReady && location.hash !== renderedModernHash)showModernRoute();});
    byId('workspaceHomeLink').addEventListener('click', event => {
      event.preventDefault();
      navigate('dashboard');
    });
    document.addEventListener('click', event => {
      const button = event.target.closest('[data-target]');
      if (!button) return;
      const id = button.dataset.target;
      if(!modernReady)return;
      const isAction = Boolean(button.closest('#quickActions'));
      const report = extendedGroups.flat().find(item => item[0] === id);
      if (report) {
        if (!classroom.value) {
          toast('ابتدا صنف و سال تحصیلی را در صفحه خانه انتخاب کنید.');
        } else {
          openClassReport(id);
        }
        return;
      }
      const setupAction = setupSteps.concat(studentSetupSteps).find(step => step.action[0] === id);
      if (setupAction) {
        if (id === 'guide/classes') { navigate('help'); byId('classGuideTitle').scrollIntoView({block:'start'}); return; }
        if (setupAction.destination) navigate(setupAction.destination);
        else toast(setupAction.action[1] + ' — پیش‌نمایش طراحی');
        return;
      }
      if (modal.open) modal.close();
      if (['users','school-settings','settings','password','help'].includes(id)) { navigate(id); return; }
      if(id==='logout'){logoutModern();return;}
      if(id==='print'){navigate('extended');return;}
      if (id === 'students') { navigate('student-records'); return; }
      if (id === 'classes') {
        navigate('class-records');
        return;
      }
      if (['teachers', 'academic-years', 'subjects', 'class-subjects','class-records','student-records','timetable'].includes(id)) {
        navigate(id);
        return;
      }
      if (['enrollments','grades','grades/bulk','attendance','attendance/bulk'].includes(id)) { navigate(id.split('/')[0]); return; }
      if (isAction && !classroom.value) {
        classroom.focus();
        toast('ابتدا صنف و سال تحصیلی را انتخاب کنید.');
        return;
      }
      const item = (isAction ? actions : workflow.concat(account)).find(entry => entry[0] === id);
      if (item) toast(item[1] + ' — پیش‌نمایش طراحی');
    });
  