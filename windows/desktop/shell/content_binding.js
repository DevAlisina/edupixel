(() => {
    'use strict';
    const nativeQuery = window.edupixelNativeQuery;
    const request = (method, data = {}) => new Promise((resolve, reject) => nativeQuery({
        request: JSON.stringify({method, version: 1, ...data}), persistent: false,
        onSuccess: resolve, onFailure: (code, message) => reject(Object.assign(new Error(message), {code}))
    }));
    const capabilities = Object.freeze({profile:true, menu:true, search:true, windowFrame:true});
    let session = null, observer = null, modal = false, lastModal = '';
    const media = matchMedia('(prefers-color-scheme: dark)');
    let backdropContext;
    const modalBackdrop = dialogs => {
        if (!backdropContext) {
            const canvas = document.createElement('canvas');
            canvas.width = canvas.height = 1;
            backdropContext = canvas.getContext('2d', {willReadFrequently:true});
        }
        const ctx = backdropContext;
        ctx.clearRect(0, 0, 1, 1);
        for (const dialog of dialogs) {
            ctx.fillStyle = getComputedStyle(dialog, '::backdrop').backgroundColor;
            ctx.fillRect(0, 0, 1, 1);
        }
        return Array.from(ctx.getImageData(0, 0, 1, 1).data);
    };
    const syncModal = () => {
        if (!session) return;
        const dialogs = document.querySelectorAll('dialog:modal');
        modal = dialogs.length > 0;
        const backdrop = modal ? modalBackdrop(dialogs) : [0, 0, 0, 0];
        const next = JSON.stringify({blocked:modal, backdrop});
        if (next === lastModal) return;
        lastModal = next;
        request('shell.modal', JSON.parse(next)).catch(() => {
            if (lastModal === next) lastModal = '';
        });
    };
    const dismiss = () => { if (session) request('shell.dismiss').catch(() => {}); };
    const dismissMenu = () => { if (session) request('shell.dismissMenu').catch(() => {}); };
    const key = event => {
        if (event.key === 'Escape') dismiss();
        if (session && !modal && (event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
            event.preventDefault(); request('shell.focusSearch').catch(() => {});
        }
    };
    async function disconnect() {
        session = null;
        observer?.disconnect(); observer = null;
        media.removeEventListener('change', syncModal);
        document.removeEventListener('pointerdown', dismiss, true);
        document.documentElement.removeEventListener('pointerenter', dismissMenu);
        document.removeEventListener('keydown', key, true);
        await request('shell.detach');
    }
    Object.defineProperty(window, '__edupixelHostEvent', {value: async event => {
        if (!session) return;
        if (event.type === 'command' && !modal) {
            try { await session.onCommand(event.id); } catch {}
        } else if (event.type === 'search') {
            let rows = [];
            try {
                if (!modal && typeof session.onSearch === 'function') {
                    const result = await session.onSearch(event.query);
                    if (Array.isArray(result)) rows = result.slice(0,20).map(row => ({
                        id: String(row.id ?? '').slice(0,200), label: String(row.label ?? '').slice(0,200),
                        detail: String(row.detail ?? '').slice(0,200)
                    }));
                }
            } catch {}
            await request('shell.searchResult', {token:event.token, rows}).catch(() => {});
        } else if (event.type === 'lost') {
            session = null; observer?.disconnect(); observer = null;
            media.removeEventListener('change', syncModal);
            document.removeEventListener('pointerdown', dismiss, true);
            document.documentElement.removeEventListener('pointerenter', dismissMenu);
            document.removeEventListener('keydown', key, true);
            document.body.classList.remove('has-desktop-shell','host-profile');
        }
    }});
    const preferences = Object.freeze({
        get(key) { return key === 'theme' ? request('theme.read') : Promise.reject(new Error('Unknown preference')); },
        set(key, value) { return key === 'theme' ? request('theme.write', {theme:value}) : Promise.reject(new Error('Unknown preference')); }
    });
    const host = Object.freeze({version:1, capabilities, preferences, async connect(options) {
        if (options?.version !== 1 || typeof options.onCommand !== 'function' || session) throw new Error('Unsupported or active contract');
        session = options;
        try {
            for (let attempt = 0; ; attempt++) {
                try { await request('shell.attach'); break; }
                catch (error) { if (attempt >= 30 || error.code !== 503) throw error; await new Promise(r => setTimeout(r,100)); }
            }
            modal = false;
            lastModal = '';
            observer = new MutationObserver(syncModal);
            observer.observe(document.body, {subtree:true, childList:true, attributes:true, attributeFilter:['open', 'class', 'style', 'data-theme']});
            observer.observe(document.documentElement, {attributes:true, attributeFilter:['data-theme', 'class', 'style']});
            media.addEventListener('change', syncModal);
            syncModal();
            document.addEventListener('pointerdown', dismiss, true);
            document.documentElement.addEventListener('pointerenter', dismissMenu);
            document.addEventListener('keydown', key, true);
            return Object.freeze({version:1, capabilities,
                async update(snapshot) {
                    if (!session) throw new Error('Disconnected');
                    syncModal();
                    return JSON.parse(await request('shell.update', {snapshot}));
                }, disconnect
            });
        } catch (error) { await disconnect().catch(() => {}); throw error; }
    }});
    Object.defineProperty(window,'EduPixel',{value:Object.freeze({host})});
})();
