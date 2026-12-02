(() => {
    'use strict';
    const nativeQuery = window.edupixelNativeQuery;
    const request = (method, data = {}) => new Promise((resolve, reject) => nativeQuery({
        request: JSON.stringify({ method, version: 1, ...data }), persistent: false,
        onSuccess: resolve,
        onFailure: (code, message) => reject(Object.assign(new Error(message), { code }))
    }));
    let root, shadow, header, observer, blocked = false;
    let state = {}, searchSequence = 0, focused = true, activationRevision = 0;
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
    const fontData = '__SHELL_FONT__';
    if (fontData) {
        const font = new FontFace('Vazirmatn', 'url(data:font/ttf;base64,' + fontData + ')', {weight:'100 900'});
        document.fonts.add(font);
        font.load().then(() => reportLayout()).catch(() => {});
    }
    const layout = `
      <header dir="rtl">
        <div class="titlebar">
          <div class="heading">
            <span class="logo" aria-hidden="true">__SHELL_LOGO__</span>
            <span class="title">ادوپیکسل</span>
            <button id="profile" class="profile" title="حساب کاربری" aria-label="حساب کاربری" hidden>
              <span id="avatar" class="avatar">${icons.person}</span><span class="identity"><strong id="name"></strong><span id="username" dir="ltr"></span></span>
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
            reportLayout();
        });
        observer.observe(header);
        reportLayout();
        applyTheme();
        byId('profile').addEventListener('click', () => invoke('profile.open'));
        let dragStart = null;
        const caption = event => !blocked && !event.target.closest('button,input,select,.search,nav');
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
        shadow.addEventListener('pointerdown', event => {
            if (blocked && !event.target.closest('.controls')) {
                event.preventDefault();
                request('shell.focusModal').catch(() => {});
            }
            if (!event.target.closest('.menu, .search')) closePopups();
        }, true);
        window.addEventListener('blur', () => closePopups());
        document.addEventListener('keydown', keydown, true);
        window.addEventListener('resize', () => { closePopups(); refreshWindow(); reportLayout(); });
        refreshWindow();
    }
    let lastLayout = '';
    function reportLayout() {
        if (!header) return;
        const rect = shadow.querySelector('.popup:not([hidden])')?.getBoundingClientRect();
        const d = window.devicePixelRatio || 1;
        const layout = {header: Math.ceil(header.offsetHeight*d), left: Math.floor((rect?.left||0)*d),
            top: Math.floor((rect?.top||0)*d), right: Math.ceil((rect?.right||0)*d), bottom: Math.ceil((rect?.bottom||0)*d)};
        const serialized = JSON.stringify(layout);
        if (serialized === lastLayout) return;
        lastLayout = serialized;
        request('shell.layout', layout).catch(() => { if (lastLayout === serialized) lastLayout = ''; });
    }
    const media = matchMedia('(prefers-color-scheme: dark)');
    function setActivation(value) {
        focused = value;
        header.dataset.activation = focused ? 'active' : 'inactive';
        applyTheme();
        if (!focused) closePopups();
    }
    function applyTheme() {
        if (!header) return;
        const theme = state.theme === 'dark' || state.theme === 'light' ? state.theme : media.matches ? 'dark' : 'light';
        header.dataset.theme = theme;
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
    function closePopups(report = true) {
        if (!shadow) return;
        ++searchSequence;
        byId('results').hidden = true;
        byId('search').classList.remove('open');
        closeMenus(report);
    }
    function closeMenus(report = true) {
        if (!shadow) return;
        shadow.querySelectorAll('.menu').forEach(wrapper => {
            wrapper.querySelector('.menu-panel').hidden = true;
            wrapper.querySelector('.menu-button').setAttribute('aria-expanded', 'false');
        });
        if (report) reportLayout();
    }
    function outside(event) {
        if (root && !event.composedPath().includes(root)) closePopups();
    }
    function keydown(event) {
        if (!shadow) return;
        if (blocked && event.key === 'Tab') {
            event.preventDefault();
            request('shell.focusModal').catch(() => {});
            return;
        }
        if (event.key === 'Escape') {
            closePopups();
            shadow.activeElement?.blur();
        }
        if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k' && !byId('search').hidden) {
            if (blocked) return;
            event.preventDefault();
            byId('query').focus();
            byId('query').select();
        }
    }
    function invoke(id) {
        closePopups();
        if (blocked) return;
        request('shell.command', {id}).catch(() => {});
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
            const open = () => {
                if (blocked || !panel.hidden) return;
                closePopups(false);
                panel.style.left = '';
                panel.style.right = '';
                panel.hidden = false;
                button.setAttribute('aria-expanded', 'true');
                if (panel.getBoundingClientRect().left < 0) {
                    panel.style.right = 'auto';
                    panel.style.left = '0';
                }
                reportLayout();
            };
            let mouse = false;
            wrapper.addEventListener('pointerenter', event => {
                if (event.pointerType === 'mouse') { mouse = true; open(); }
            });
            wrapper.addEventListener('pointerleave', event => {
                if (event.pointerType === 'mouse') {
                    mouse = false;
                    if (!panel.hidden) closeMenus();
                }
            });
            button.addEventListener('pointerdown', event => { mouse = event.pointerType === 'mouse'; });
            button.addEventListener('click', event => {
                if (event.detail && mouse) open();
                else if (panel.hidden) open();
                else closeMenus();
            });
            button.addEventListener('keydown', event => {
                if (event.key === 'ArrowDown') {
                    event.preventDefault();
                    open();
                    panel.querySelector('button:not(:disabled)')?.focus();
                }
            });
            wrapper.addEventListener('focusout', event => {
                if (!mouse && !wrapper.contains(event.relatedTarget) && !panel.hidden) closeMenus();
            });
            wrapper.append(button, panel);
            nav.append(wrapper);
        }
        nav.hidden = !nav.children.length;
    }
    async function runSearch() {
        if (!shadow || blocked || byId('search').hidden) return;
        closePopups();
        const token = ++searchSequence;
        const results = byId('results');
        const query = byId('query').value.slice(0, 200);
        byId('search').classList.add('open');
        results.hidden = false;
        results.textContent = 'در حال جستجو…';
        try {
            reportLayout();
            const rows = JSON.parse(await request('shell.search', {query:{query, scope:byId('scope').value, limit:20}}));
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
            reportLayout();
        } catch {
            if (shadow && token === searchSequence) { results.textContent = 'جستجو انجام نشد.'; reportLayout(); }
        }
    }
    let renderedAvatar = null;
    function renderProfileAvatar(profile) {
        const value = profile?.avatarData;
        const data = typeof value === 'string' && value.length <= 32768 &&
            /^data:image\/png;base64,[A-Za-z0-9+/]+={0,2}$/.test(value) ? value : null;
        if (renderedAvatar === data) return;
        renderedAvatar = data;
        const avatar = byId('avatar');
        if (!data) { avatar.innerHTML = icons.person; return; }
        const img = document.createElement('img');
        img.alt = '';
        img.addEventListener('error', () => { if (avatar.contains(img)) avatar.innerHTML = icons.person; }, {once:true});
        img.src = data;
        avatar.replaceChildren(img);
    }
    function update(next) {
        if (!shadow || !next || typeof next !== 'object') throw new Error('Shell is not ready');
        state = { ...state, ...next };
        const profile = state.profile;
        byId('profile').hidden = !profile || profile.visible === false;
        byId('name').textContent = text(profile?.name);
        byId('username').textContent = text(profile?.username);
        renderProfileAvatar(profile);
        const scopes = byId('scope');
        const previous = scopes.value;
        scopes.replaceChildren();
        for (const row of (Array.isArray(state.searchScopes) ? state.searchScopes.slice(0, 12) : [])) {
            if (row && text(row.id) && text(row.label)) scopes.add(new Option(text(row.label), text(row.id)));
        }
        if ([...scopes.options].some(option => option.value === previous)) scopes.value = previous;
        byId('search').hidden = state.searchEnabled === false || !scopes.length;
        closePopups();
        renderMenus();
        applyTheme();
        reportLayout();
        return { profile: !byId('profile').hidden, menu: !byId('menus').hidden, search: !byId('search').hidden };
    }
    function setBlocked(value) {
        blocked = !!value;
        if (blocked) {
            closePopups();
            if (!shadow.activeElement?.closest('.controls')) shadow.activeElement?.blur();
        }
        byId('profile').disabled = blocked;
        byId('query').disabled = blocked;
        byId('scope').disabled = blocked;
        shadow.querySelectorAll('.menu-button').forEach(button => button.disabled = blocked);
        header.classList.toggle('blocked', blocked);
    }
    Object.defineProperty(window, '__edupixelShellEvent', {value: event => {
        if (!header) return;
        if (event.type === 'activation') { ++activationRevision; setActivation(event.focused === true); }
        else if (event.type === 'update') {
            const ack = update(event.snapshot);
            setBlocked(blocked);
            request('shell.ack', {token:event.token, ack}).catch(() => {});
        } else if (event.type === 'modal') {
            const [r, g, b, a] = event.backdrop;
            header.style.setProperty('--modal-backdrop', `rgba(${r},${g},${b},${a / 255})`);
            setBlocked(event.blocked);
        }
        else if (event.type === 'dismissMenu') closeMenus();
        else if (event.type === 'dismiss') { closePopups(); shadow.activeElement?.blur(); }
        else if (event.type === 'focusSearch' && !blocked && !byId('search').hidden) {
            byId('query').focus(); byId('query').select();
        } else if (event.type === 'reset') { state = {}; update({}); setBlocked(false); header.style.removeProperty('--modal-backdrop'); }
    }});
    function start() {
        mount();
        const revision = activationRevision;
        request('shell.ready').then(status => {
            if (revision === activationRevision) setActivation(status === 'active');
        }).catch(() => {});
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start, {once:true});
    else start();
})();
