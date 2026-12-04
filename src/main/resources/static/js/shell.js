(() => {
    'use strict';

    /* ------------------------------------------------ confirm dialogs (any page) */
    document.addEventListener('click', (e) => {
        const opener = e.target.closest('[data-dialog-open]');
        if (opener) {
            document.getElementById(opener.dataset.dialogOpen)?.showModal();
            return;
        }
        const closer = e.target.closest('[data-dialog-close]');
        if (closer) {
            closer.closest('dialog')?.close();
            return;
        }
        // A click on the dimmed backdrop lands on the <dialog> element itself.
        if (e.target instanceof HTMLDialogElement && e.target.open) e.target.close();
    });

    /* ------------------------------------------------ text size (Normal / Large / Largest) */
    const SIZES = ['100%', '112.5%', '125%'];
    const applySize = (i) => {
        document.documentElement.style.fontSize = SIZES[i];
        document.querySelectorAll('[data-text-size]').forEach((b) =>
            b.setAttribute('aria-pressed', String(Number(b.dataset.textSize) === i)));
    };
    let savedSize = 0;
    try { savedSize = Math.min(2, Math.max(0, Number(localStorage.getItem('textSize')) || 0)); } catch { /* storage blocked */ }
    applySize(savedSize);
    document.addEventListener('click', (e) => {
        const b = e.target.closest('[data-text-size]');
        if (!b) return;
        const i = Number(b.dataset.textSize);
        applySize(i);
        try { localStorage.setItem('textSize', String(i)); } catch { /* storage blocked */ }
    });

    const panel = document.getElementById('uploadPanel');
    if (!panel) return;

    const $ = (id) => document.getElementById(id);
    const meta = (name) => document.querySelector(`meta[name="${name}"]`)?.content ?? '';
    const CSRF = { header: meta('csrf-header'), token: meta('csrf-token') };
    const ui = {
        title: $('uploadTitle'), file: $('uploadFile'), bar: $('uploadBar'),
        info: $('uploadInfo'), errors: $('uploadErrors'), close: $('uploadClose'),
    };

    const queue = [];       // files waiting to upload
    let batch = null;       // totals for the panel
    let current = null;     // upload in flight: { xhr, item, loaded }
    let running = false;
    let hideTimer = 0;
    let navId = 0;
    let lastRefresh = 0;

    /* ---------------------------------------------------------------- helpers */
    const fmtBytes = (n) => {
        if (n < 1024) return `${n} B`;
        const units = ['KB', 'MB', 'GB', 'TB'];
        let i = -1;
        do { n /= 1024; i++; } while (n >= 1024 && i < units.length - 1);
        return `${n.toFixed(1)} ${units[i]}`;
    };
    const fmtTime = (s) => {
        if (s < 5) return 'a few seconds';
        if (s < 60) return `${Math.round(s)} sec`;
        if (s < 3600) return `${Math.ceil(s / 60)} min`;
        return `${Math.floor(s / 3600)} h ${Math.ceil((s % 3600) / 60)} min`;
    };
    const uuid = () => '10000000-1000-4000-8000-100000000000'.replace(/[018]/g, (c) =>
        (c ^ (crypto.getRandomValues(new Uint8Array(1))[0] & (15 >> (c / 4)))).toString(16));

    /* ----------------------------------------------------------------- upload */
    function newBatch() {
        ui.errors.replaceChildren();
        return { startedAt: Date.now(), total: 0, done: 0, count: 0, index: 0, cancelled: false, finished: false };
    }

    function enqueue(form) {
        const input = form.querySelector('input[type="file"]');
        const files = Array.from(input.files);
        if (!files.length) return;
        const parentKey = form.querySelector('input[name="parentKey"]')?.value ?? '';
        const folder = input.hasAttribute('webkitdirectory');
        const folderId = folder && !parentKey ? uuid() : '';
        if (!batch || batch.finished) batch = newBatch();
        for (const file of files) {
            queue.push({
                file, url: form.dataset.uploadUrl, parentKey, folderId,
                name: folder ? (file.webkitRelativePath || file.name) : file.name,
            });
            batch.total += file.size;
            batch.count++;
        }
        form.reset();
        if (!running) run();
    }

    function send(item) {
        return new Promise((resolve) => {
            const xhr = new XMLHttpRequest();
            current = { xhr, item, loaded: 0 };
            xhr.open('POST', item.url);
            xhr.setRequestHeader(CSRF.header, CSRF.token);
            xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
            xhr.setRequestHeader('Accept', 'application/json');
            xhr.upload.onprogress = (e) => {
                if (e.lengthComputable) { current.loaded = Math.min(e.loaded, item.file.size); render(); }
            };
            xhr.onload = () => {
                if (xhr.responseURL && new URL(xhr.responseURL).pathname.endsWith('/login')) {
                    return resolve({ error: 'Your session expired. Please sign in again.', fatal: true });
                }
                try {
                    const data = JSON.parse(xhr.responseText);
                    if (xhr.status === 200 && data.status === 'ok') return resolve({});
                    return resolve({ error: data.error || 'Upload failed.' });
                } catch {
                    return resolve({ error: 'Upload failed.' });
                }
            };
            xhr.onerror = () => resolve({ error: 'Network error.' });
            xhr.onabort = () => resolve({ cancelled: true });

            const data = new FormData();
            data.append('parentKey', item.parentKey);
            data.append('newFolderId', item.folderId);
            data.append('file', item.file, item.name);   // the name carries the folder path
            render();
            xhr.send(data);
        });
    }

    async function run() {
        running = true;
        clearTimeout(hideTimer);
        panel.hidden = false;
        ui.close.title = ui.close.ariaLabel = 'Cancel upload';
        // A light request every minute keeps the idle timer fresh during very long uploads.
        const driveUrl = queue[0].url.replace(/\/upload$/, '');
        const beat = setInterval(() => fetch(driveUrl, { method: 'HEAD', cache: 'no-store' }).catch(() => {}), 60000);

        while (queue.length) {
            const item = queue.shift();
            batch.index++;
            const result = await send(item);
            current = null;
            if (result.cancelled) break;
            if (result.error) {
                const li = document.createElement('li');
                li.textContent = `${item.name}: ${result.error}`;
                ui.errors.append(li);
                if (result.fatal) queue.length = 0;
            } else {
                batch.done += item.file.size;
            }
            refresh();
        }
        clearInterval(beat);
        running = false;
        finish();
    }

    function render() {
        const done = batch.done + (current ? current.loaded : 0);
        const pct = batch.total ? Math.min(99, Math.floor(done * 100 / batch.total)) : 0;
        ui.bar.value = pct;
        ui.title.textContent = batch.count > 1 ? `Uploading file ${batch.index} of ${batch.count}` : 'Uploading';
        if (current) {
            const filePct = current.item.file.size ? Math.floor(current.loaded * 100 / current.item.file.size) : 100;
            ui.file.textContent = `${current.item.name} (${filePct}%)`;
        }
        let info = `${pct}% - ${fmtBytes(done)} of ${fmtBytes(batch.total)}`;
        const seconds = (Date.now() - batch.startedAt) / 1000;
        if (seconds > 2 && done > 0) info += ` - about ${fmtTime((batch.total - done) / (done / seconds))} left`;
        if (current && current.loaded >= current.item.file.size) info += ' - saving...';
        ui.info.textContent = info;
    }

    function finish() {
        const failed = ui.errors.children.length;
        batch.finished = true;
        ui.title.textContent = batch.cancelled ? 'Upload cancelled'
            : failed ? 'Upload finished with errors' : 'Upload complete';
        if (!batch.cancelled && !failed) ui.bar.value = 100;
        ui.file.textContent = '';
        ui.info.textContent = `${fmtBytes(batch.done)} uploaded in ${fmtTime((Date.now() - batch.startedAt) / 1000)}`;
        ui.close.title = ui.close.ariaLabel = 'Close';
        refresh();
        if (!failed) hideTimer = setTimeout(() => { panel.hidden = true; }, 6000);
    }

    ui.close.addEventListener('click', () => {
        if (running) {
            batch.cancelled = true;
            queue.length = 0;
            current?.xhr.abort();
        } else {
            panel.hidden = true;
        }
    });

    window.addEventListener('beforeunload', (e) => {
        if (running) { e.preventDefault(); e.returnValue = ''; }
    });

    /* ------------------------------------------- stay on the page while uploading */
    async function show(url, init, push) {
        const id = ++navId;
        let res;
        try {
            res = await fetch(url, init);
        } catch {
            return;
        }
        if (id !== navId) return;
        const doc = new DOMParser().parseFromString(await res.text(), 'text/html');
        const main = doc.querySelector('main.content');
        const side = doc.querySelector('nav.sidebar');
        if (!res.ok || !main || !side) {          // login page, error page...: do a normal navigation
            location.assign(init?.method === 'POST' && !res.redirected ? location.href : res.url);
            return;
        }
        document.querySelector('main.content').replaceWith(main);
        document.querySelector('nav.sidebar').replaceWith(side);
        document.title = doc.title;
        const toggle = $('nav-toggle');
        if (toggle) toggle.checked = false;
        if (push && res.url !== location.href) history.pushState(null, '', res.url);
        window.scrollTo(0, 0);
    }

    /** Re-list the drive after files arrive, unless the person is in the middle of choosing files. */
    function refresh() {
        if (!/\/drive\/?$/.test(location.pathname) || Date.now() - lastRefresh < 3000) return;
        const choosing = Array.from(document.querySelectorAll('form[data-upload] input[type="file"]'))
            .some((input) => input.files.length);
        if (choosing) return;
        lastRefresh = Date.now();
        show(location.href, undefined, false);
    }

    document.addEventListener('click', (e) => {
        if (!running || e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
        const a = e.target.closest('a[href]');
        if (!a || a.target || a.hasAttribute('download') || a.hasAttribute('data-hard')) return;
        const url = new URL(a.href, location.href);
        if (url.origin !== location.origin) return;
        e.preventDefault();
        show(url.href, undefined, true);
    });

    document.addEventListener('submit', (e) => {
        const form = e.target;
        if (form.matches('form[data-upload]')) {
            e.preventDefault();
            enqueue(form);
        } else if (running && form.matches('form[data-soft]')) {
            e.preventDefault();
            show(form.action, { method: 'POST', body: new URLSearchParams(new FormData(form)) }, true);
        }
    });

    window.addEventListener('popstate', () => {
        if (running) show(location.href, undefined, false); else location.reload();
    });
})();