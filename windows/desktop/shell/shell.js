(() => {
    'use strict';
    const nativeQuery = window.edupixelNativeQuery;
    const request = method => new Promise((resolve, reject) => nativeQuery({
        request: JSON.stringify({ method, version: 1 }), persistent: false,
        onSuccess: resolve,
        onFailure: (code, message) => reject(Object.assign(new Error(message), { code }))
    }));
    const capabilities = Object.freeze({ profile: true, menu: true, search: true, windowFrame: true });
    let connection, root, shadow, header, observer, generation = 0;
    let state = {}, searchSequence = 0;
    const byId = id => shadow.getElementById(id);
    const text = (value, max = 200) => typeof value === 'string' ? value.slice(0, max) : '';
    const icon = path => '<svg viewBox="0 0 24 24" aria-hidden="true">' + path + '</svg>';
    const icons = {
        person: icon('<circle cx="12" cy="7.5" r="3.5"/><path d="M4.5 20v-1.5a5 5 0 0 1 5-5h5a5 5 0 0 1 5 5V20"/>'),
        search: icon('<circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.5 15.5 5 5"/>'),
        min: icon('<path d="M5 12h14"/>'),
        max: icon('<rect x="5" y="5" width="14" height="14"/>'),
        restore: icon('<path d="M8 5h11v11M5 8h11v11H5z"/>'),
        close: icon('<path d="m5 5 14 14M19 5 5 19"/>')
    };
    const styles = `__SHELL_CSS__`;
    const layout = `
      <header dir="rtl">
        <div class="titlebar">
          <div class="heading">
            <img class="logo" alt="" width="21" height="17">
            <span class="title">ادوپیکسل</span>
            <button id="profile" class="profile" title="حساب کاربری" aria-label="حساب کاربری" hidden>
              <span class="avatar">${icons.person}</span><span class="identity"><strong id="name"></strong><span id="username" dir="ltr"></span></span>
            </button>
          </div>
          <div class="search" id="search" hidden>
            <div class="field">${icons.search}<input id="query" type="search" placeholder="جستجو در ادوپیکسل" aria-label="جستجوی سراسری" autocomplete="off"><kbd>Ctrl K</kbd><select id="scope" aria-label="دامنهٔ جستجو"></select></div>
            <div class="results popup" id="results" hidden></div>
          </div>
          <div class="controls">
            <button data-window="minimize" title="کوچک‌سازی" aria-label="کوچک‌سازی">${icons.min}</button>
            <button data-window="toggleMaximize" id="maximize" title="بزرگ‌سازی" aria-label="بزرگ‌سازی">${icons.max}</button>
            <button data-window="close" class="close" title="بستن" aria-label="بستن">${icons.close}</button>
          </div>
        </div>
        <nav id="menus" aria-label="منوی اصلی" hidden></nav>
      </header>`;
    const logos = { light: 'data:image/svg+xml,' + encodeURIComponent(`__BLUE_LOGO__`), dark: 'data:image/svg+xml,' + encodeURIComponent(`__WHITE_LOGO__`) };
    function mount() {
        root = document.createElement('div');
        root.setAttribute('data-edupixel-shell', '');
        shadow = root.attachShadow({ mode: 'closed' });
        const style = document.createElement('style');
        style.textContent = styles;
        shadow.append(style);
        const container = document.createElement('div');
        container.innerHTML = layout;
        shadow.append(container);
        header = shadow.querySelector('header');
        document.body.append(root);
        observer = new ResizeObserver(() => {
            if (header) document.documentElement.style.setProperty('--edupixel-host-inset-top', header.offsetHeight + 'px');
        });
        observer.observe(header);
        document.documentElement.style.setProperty('--edupixel-host-inset-top', header.offsetHeight + 'px');
        applyTheme();
        byId('profile').addEventListener('click', () => invoke('profile.open'));
        let dragStart = null;
        const caption = event => !event.target.closest('button,input,select,.search,nav');
        header.addEventListener('mousedown', event => {
            if (event.isTrusted && event.button === 0 && caption(event))
                dragStart = { x: event.clientX, y: event.clientY };
        });
        header.addEventListener('mousemove', event => {
            if (!dragStart || !(event.buttons & 1) || !event.isTrusted) { dragStart = null; return; }
            if (Math.hypot(event.clientX - dragStart.x, event.clientY - dragStart.y) < 4) return;
            dragStart = null;
            request('shell.drag').catch(() => {});
        });
        header.addEventListener('mouseup', () => { dragStart = null; });
        header.addEventListener('mouseleave', () => { dragStart = null; });
        header.addEventListener('dblclick', event => {
            if (event.isTrusted && caption(event)) {
                event.preventDefault();
                request('shell.toggleMaximize').then(refreshWindow).catch(() => {});
            }
        });
        header.querySelectorAll('[data-window]').forEach(button => button.addEventListener('click', () => {
            request('shell.' + button.dataset.window).then(refreshWindow).catch(() => {});
        }));
        const query = byId('query');
        query.addEventListener('focus', runSearch);
        query.addEventListener('input', runSearch);
        byId('scope').addEventListener('change', runSearch);
        query.addEventListener('keydown', event => {
            if (event.key === 'ArrowDown') {
                const first = byId('results').querySelector('button');
                if (first) { event.preventDefault(); first.focus(); }
            } else if (event.key === 'Enter') {
                event.preventDefault();
                byId('results').querySelector('button')?.click();
            }
        });
        document.addEventListener('pointerdown', outside, true);
        document.addEventListener('keydown', keydown, true);
        window.addEventListener('resize', refreshWindow);
        refreshWindow();
    }
    const media = matchMedia('(prefers-color-scheme: dark)');
    function applyTheme() {
        if (!header) return;
        const theme = state.theme === 'dark' || state.theme === 'light' ? state.theme : media.matches ? 'dark' : 'light';
        header.dataset.theme = theme;
        header.querySelector('.logo').src = logos[theme];
    }
    media.addEventListener('change', applyTheme);
    function refreshWindow() {
        if (!shadow) return;
        request('shell.status').then(status => {
            if (!shadow) return;
            const button = byId('maximize');
            button.innerHTML = status === 'maximized' ? icons.restore : icons.max;
            button.title = status === 'maximized' ? 'بازگرداندن اندازه' : 'بزرگ‌سازی';
            button.setAttribute('aria-label', button.title);
        }).catch(() => {});
    }
    function closePopups() {
        if (!shadow) return;
        ++searchSequence;
        byId('results').hidden = true;
        byId('search').classList.remove('open');
        shadow.querySelectorAll('.menu-panel').forEach(panel => { panel.hidden = true; });
        shadow.querySelectorAll('.menu-button').forEach(button => button.setAttribute('aria-expanded', 'false'));
    }
    function outside(event) {
        if (root && !event.composedPath().includes(root)) closePopups();
    }
    function keydown(event) {
        if (!shadow) return;
        if (event.key === 'Escape' && shadow.activeElement) {
            closePopups();
            shadow.activeElement.blur();
        }
        if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k' && !byId('search').hidden) {
            if (document.querySelector('dialog[open]')) return;
            event.preventDefault();
            byId('query').focus();
            byId('query').select();
        }
    }
    function invoke(id) {
        closePopups();
        if (!connection || typeof connection.onCommand !== 'function') return;
        Promise.resolve().then(() => connection?.onCommand(id)).catch(() => {});
    }
    function renderMenus() {
        const nav = byId('menus');
        nav.replaceChildren();
        const menus = Array.isArray(state.menus) ? state.menus.slice(0, 12) : [];
        for (const menu of menus) {
            if (!menu || !text(menu.label) || !Array.isArray(menu.items)) continue;
            const wrapper = document.createElement('div');
            wrapper.className = 'menu';
            const button = document.createElement('button');
            button.className = 'menu-button';
            button.textContent = text(menu.label);
            button.setAttribute('aria-expanded', 'false');
            const panel = document.createElement('div');
            panel.className = 'menu-panel popup';
            panel.hidden = true;
            for (const item of menu.items.slice(0, 30)) {
                if (!item || !text(item.id) || !text(item.label)) continue;
                const child = document.createElement('button');
                child.textContent = text(item.label);
                child.disabled = item.enabled === false;
                child.addEventListener('click', () => invoke(item.id));
                panel.append(child);
            }
            button.addEventListener('click', () => {
                const opening = panel.hidden;
                closePopups();
                panel.hidden = !opening;
                button.setAttribute('aria-expanded', String(opening));
                if (opening && panel.getBoundingClientRect().left < 0) panel.style.right = 'auto', panel.style.left = '0';
            });
            wrapper.append(button, panel);
            nav.append(wrapper);
        }
        nav.hidden = !nav.children.length;
    }
    async function runSearch() {
        if (!shadow || !connection || byId('search').hidden) return;
        closePopups();
        const token = ++searchSequence;
        const results = byId('results');
        const query = byId('query').value.slice(0, 200);
        byId('search').classList.add('open');
        results.hidden = false;
        results.textContent = 'در حال جستجو…';
        try {
            const rows = await connection.onSearch({ query, scope: byId('scope').value, limit: 20 });
            if (!shadow || token !== searchSequence) return;
            results.replaceChildren();
            for (const row of (Array.isArray(rows) ? rows.slice(0, 20) : [])) {
                if (!row || !text(row.id) || !text(row.label)) continue;
                const button = document.createElement('button');
                const label = document.createElement('span');
                const detail = document.createElement('small');
                label.textContent = text(row.label);
                detail.textContent = text(row.detail);
                button.append(label, detail);
                button.addEventListener('click', () => {
                    byId('query').value = '';
                    invoke(row.id);
                });
                results.append(button);
            }
            if (!results.children.length) results.textContent = query.trim() ? 'نتیجه‌ای پیدا نشد.' : 'عبارتی برای جستجو وارد کنید.';
        } catch {
            if (shadow && token === searchSequence) results.textContent = 'جستجو انجام نشد.';
        }
    }
    function update(next) {
        if (!connection || !shadow || !next || typeof next !== 'object') throw new Error('Host connection is not active');
        state = { ...state, ...next };
        const profile = state.profile;
        byId('profile').hidden = !profile || profile.visible === false;
        byId('name').textContent = text(profile?.name);
        byId('username').textContent = text(profile?.username);
        const scopes = byId('scope');
        const previous = scopes.value;
        scopes.replaceChildren();
        for (const row of (Array.isArray(state.searchScopes) ? state.searchScopes.slice(0, 12) : [])) {
            if (row && text(row.id) && text(row.label)) scopes.add(new Option(text(row.label), text(row.id)));
        }
        if ([...scopes.options].some(option => option.value === previous)) scopes.value = previous;
        byId('search').hidden = state.searchEnabled === false || !scopes.length || typeof connection.onSearch !== 'function';
        closePopups();
        renderMenus();
        applyTheme();
        return Promise.resolve({ profile: !byId('profile').hidden, menu: !byId('menus').hidden, search: !byId('search').hidden });
    }
    function removeShell() {
        observer?.disconnect();
        root?.remove();
        root = shadow = header = observer = null;
        document.removeEventListener('pointerdown', outside, true);
        document.removeEventListener('keydown', keydown, true);
        window.removeEventListener('resize', refreshWindow);
        document.documentElement.style.removeProperty('--edupixel-host-inset-top');
        state = {};
    }
    async function disconnect() {
        ++generation;
        connection = null;
        removeShell();
        await request('shell.detach');
    }
    async function connect(options) {
        if (options?.version !== 1 || typeof options.onCommand !== 'function') throw new Error('Unsupported host contract');
        if (connection) throw new Error('Host already connected');
        const token = ++generation;
        connection = options;
        try {
            mount();
            await request('shell.attach');
            if (token !== generation) throw new Error('Host connection cancelled');
            refreshWindow();
            return Object.freeze({ version: 1, capabilities, update, disconnect });
        } catch (error) {
            if (token === generation) {
                connection = null;
                removeShell();
                await request('shell.detach').catch(() => {});
            }
            throw error;
        }
    }
    Object.defineProperty(window, 'EduPixel', {
        value: Object.freeze({ host: Object.freeze({ version: 1, capabilities, connect }) }),
        writable: false, configurable: false
    });
})();
