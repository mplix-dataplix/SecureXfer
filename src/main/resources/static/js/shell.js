(() => {
    'use strict';

    const $ = (id) => document.getElementById(id);

    /* ------------------------------------------------ dashboard cards */
    // Every <section data-widget data-src="..."> loads its own HTML, so a slow or failing card never breaks the page.
    // data-refresh="30" reloads it every 30 seconds. Those background requests carry X-Background, so they do not
    // count as activity (IdleTimeoutFilter) and a dashboard left open still signs the person out on time.
    async function loadWidget(card) {
        if (card.getAttribute('aria-busy') === 'true' && card.dataset.loaded) return;     // already on its way
        const body = card.querySelector('.widget-body');
        card.setAttribute('aria-busy', 'true');
        card.dataset.loaded = '1';
        try {
            const res = await fetch(card.dataset.src, { headers: { 'X-Background': '1' }, credentials: 'same-origin', cache: 'no-store' });
            if (res.redirected) { location.assign(res.url); return; }   // signed out meanwhile: go where the server sent us (sign-in)
            if (!res.ok) throw new Error(String(res.status));
            const html = await res.text();
            const picked = [...body.querySelectorAll('input:checked')].map((input) => input.id);
            const values = [...body.querySelectorAll('.gauge-value')].map((arc) => arc.dataset.value);
            const angles = [...body.querySelectorAll('.needle')].map((needle) => needle.dataset.angle);
            body.innerHTML = html;
            body.querySelectorAll('.gauge-value').forEach((arc, i) => {
                if (values[i]) arc.animate([{ strokeDasharray: `${values[i]} 100` },
                    { strokeDasharray: `${arc.dataset.value} 100` }], 900);
            });
            body.querySelectorAll('.needle').forEach((needle, i) => {       // move on from the last reading, not from 0
                if (angles[i]) needle.animate([{ transform: `rotate(${angles[i]}deg)` },
                    { transform: `rotate(${needle.dataset.angle}deg)` }], 900);
            });
            picked.forEach((id) => { if ($(id)) $(id).checked = true; });   // a refresh keeps the chosen view
        } catch {
            body.innerHTML = '<p class="widget-state is-error" role="alert">This card could not be loaded. ' +
                '<button type="button" class="widget-retry" data-reload>Try again</button></p>';
        } finally {
            card.removeAttribute('aria-busy');
        }
    }

    function loadWidgets() {
        document.querySelectorAll('[data-widget]').forEach((card) => {
            loadWidget(card);
            const every = Number(card.dataset.refresh) * 1000;
            if (every > 0) {
                const timer = setInterval(() => {
                    if (!card.isConnected) clearInterval(timer);
                    else if (!document.hidden && card.getAttribute('aria-busy') !== 'true') loadWidget(card);
                }, every);
            }
        });
    }

    document.addEventListener('click', (e) => {
        const card = e.target.closest('[data-reload]')?.closest('[data-widget]');
        if (card && card.getAttribute('aria-busy') !== 'true') loadWidget(card);
    });
    loadWidgets();

    document.addEventListener('change', (e) => {
        if (e.target.matches('select[data-autosubmit]')) {
            e.target.form.submit();
        } else if (e.target.matches('input[type="file"][data-autoupload]')) {
            // Upload File menu: choosing files or a folder starts the upload straight away.
            const input = e.target;
            const form = input.form;
            input.blur();                                   // lets the menu close
            if (input.files.length && form) form.requestSubmit();
        }
    });

    /* ------------------------------------------------ 5. top-bar search */
    document.addEventListener('input', (e) => {
        if (!e.target.matches('input[data-page-filter]')) return;
        const q = e.target.value.trim().toLowerCase();
        document.querySelectorAll('main.content .data-table tbody tr, main.content .list-table tbody tr, main.content .hub-card').forEach((el) => {
            if (el.querySelector('.table-empty')) return;
            el.hidden = q !== '' && !el.textContent.toLowerCase().includes(q);
        });
        bulkBoxes().forEach((box) => { if (isHidden(box)) box.checked = false; });   // never delete what you can't see
        updateBulk();
    });
    document.addEventListener('keydown', (e) => {
        if ((e.metaKey || e.ctrlKey) && !e.altKey && e.key.toLowerCase() === 'k') {
            const box = document.querySelector('input[data-page-filter]');
            if (box) { e.preventDefault(); box.focus(); box.select(); }
        }
    });

    /* ------------------------------------------------ multiple delete */
    const bulkBoxes = () => Array.from(document.querySelectorAll('.bulk-check:not(:disabled)'));
    const isHidden = (box) => box.closest('tr, .hub-card').hidden;

    function updateBulk() {
        const all = $('bulkAll');
        if (!all) return;
        const shown = bulkBoxes().filter((box) => !isHidden(box));
        const count = shown.filter((box) => box.checked).length;
        all.checked = count > 0 && count === shown.length;
        all.indeterminate = count > 0 && count < shown.length;
        $('bulkButton').disabled = count === 0;
        const share = $('bulkShare');
        if (share) share.disabled = count === 0;
        $('bulkCount').textContent = count;
        $('bulkSelected').textContent = count;
    }

    document.addEventListener('change', (e) => {
        if (e.target.id === 'bulkAll') {
            bulkBoxes().forEach((box) => { box.checked = e.target.checked && !isHidden(box); });
        }
        if (e.target.id === 'bulkAll' || e.target.matches('.bulk-check')) updateBulk();
    });

    document.addEventListener('click', (e) => {
        if (!e.target.closest('[data-bulk-clear]')) return;
        bulkBoxes().forEach((box) => { box.checked = false; });
        updateBulk();
    });

        /* ------------------------------------------------ delete dialogs */
    // Trash button opens its <dialog>; Cancel or a click on the backdrop closes it. Esc works natively.
    document.addEventListener('click', (e) => {
        const open = e.target.closest('[data-dialog-open]');
        if (open) {
            document.getElementById(open.dataset.dialogOpen)?.showModal();
        } else if (e.target.closest('[data-dialog-close]')) {
            e.target.closest('dialog')?.close();
        } else if (e.target instanceof HTMLDialogElement) {
            e.target.close();                     // click on the dimmed backdrop
        }
    });
    const panel = $('uploadPanel');
    if (!panel) return;            // login, register and error pages have no upload panel

    /* ----------------------------------------------------------- 2. uploads */
    const csrfMeta = (name) => document.querySelector(`meta[name="${name}"]`)?.content ?? '';
    const CSRF = { header: csrfMeta('csrf-header'), token: csrfMeta('csrf-token') };
    const ui = {
        title: $('uploadTitle'), file: $('uploadFile'), bar: $('uploadBar'),
        info: $('uploadInfo'), errors: $('uploadErrors'), close: $('uploadClose'),
    };

    const queue = [];       // files waiting to upload
    let batch = null;       // totals for the panel
    let current = null;     // upload in flight: { xhr, item, loaded }
    let running = false;
    let hideTimer = 0;
    let navId = 0;          // lets a newer page load win over an older one
    let lastRefresh = 0;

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
    const uuid = () => crypto.randomUUID
        ? crypto.randomUUID()
        : '10000000-1000-4000-8000-100000000000'.replace(/[018]/g, (c) =>
            (c ^ (crypto.getRandomValues(new Uint8Array(1))[0] & (15 >> (c / 4)))).toString(16));
    const setCloseLabel = (text) => {
        ui.close.title = text;
        ui.close.setAttribute('aria-label', text);
    };

    function newBatch() {
        ui.errors.replaceChildren();
        return { startedAt: Date.now(), total: 0, done: 0, count: 0, index: 0, cancelled: false, finished: false };
    }

    async function enqueue(form) {
    const input = form.querySelector('input[type="file"]');
    const files = Array.from(input.files);
    if (!files.length) return;
    const parentKey = form.querySelector('input[name="parentKey"]')?.value ?? '';
    const isFolder = input.hasAttribute('webkitdirectory');
    const atTop = !parentKey || /^(in|out|auto)\/?$/.test(parentKey);
    const folderId = isFolder && atTop ? uuid() : '';
    const items = files.map((file) => ({
        file, url: form.dataset.uploadUrl, parentKey, folderId, overwrite: false,
        name: isFolder ? (file.webkitRelativePath || file.name) : file.name,
    }));
    form.reset();

    const clashes = await findConflicts(form.dataset.uploadUrl, parentKey, items);
    let toQueue = items;
    if (clashes.size) {
        const ok = await confirmOverwrite([...clashes]);
        toQueue = [];
        for (const it of items) {
            if (!clashes.has(it.name)) toQueue.push(it);
            else if (ok) { it.overwrite = true; toQueue.push(it); }
        }
    }
    if (!toQueue.length) return;

    if (!batch || batch.finished) batch = newBatch();
    for (const it of toQueue) {
        queue.push(it);
        batch.total += it.file.size;
        batch.count++;
    }
    if (!running) run();
}

/** Names that already exist in the target folder (empty set if the check fails: the server still refuses clashes). */
async function findConflicts(uploadUrl, parentKey, items) {
    try {
        const res = await fetch(uploadUrl.replace(/\/upload$/, '/upload-check'), {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', 'Accept': 'application/json',
                       'X-Requested-With': 'XMLHttpRequest', [CSRF.header]: CSRF.token },
            body: JSON.stringify({ parentKey, names: items.map((i) => i.name) }),
        });
        if (!res.ok) return new Set();
        return new Set((await res.json()).conflicts || []);
    } catch {
        return new Set();
    }
}

    /** Resolves true when the person chooses Overwrite; Cancel, Esc or a click outside resolves false. */
    function confirmOverwrite(names) {
        const dlg = $('overwriteDialog');
        if (!dlg) {
            return Promise.resolve(window.confirm('File already exists, on proceeding file contents will be overwritten.'));
        }
        $('overwriteName').textContent = names.length === 1 ? names[0] : `${names.length} files`;
        $('overwriteMore').hidden = names.length === 1;
        const list = $('overwriteList');
        list.replaceChildren(...names.slice(0, 4).map((n) => Object.assign(document.createElement('li'), { textContent: n })));
        if (names.length > 4) {
            list.append(Object.assign(document.createElement('li'), { textContent: `and ${names.length - 4} more` }));
        }
        return new Promise((resolve) => {
            dlg.returnValue = '';
            dlg.addEventListener('close', () => resolve(dlg.returnValue === 'overwrite'), { once: true });
            dlg.showModal();
        });
    }

    /** Upload one file. Resolves with {} on success, or { error, fatal?, cancelled? }. */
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
            data.append('file', item.file, item.name);   
            data.append('overwrite', item.overwrite ? 'true' : 'false');
            render();
            xhr.send(data);
        });
    }

    async function run() {
        running = true;
        clearTimeout(hideTimer);
        panel.hidden = false;
        setCloseLabel('Cancel upload');
        // A light request every minute keeps the idle timer fresh during very long uploads.
        const driveUrl = queue[0].url.replace(/\/upload$/, '');
        const heartbeat = setInterval(() => fetch(driveUrl, { method: 'HEAD', cache: 'no-store' }).catch(() => {}), 60000);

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
            refreshDriveList();
        }
        clearInterval(heartbeat);
        running = false;
        finish();
    }

    function render() {
        const done = batch.done + (current ? current.loaded : 0);
        const pct = batch.total ? Math.min(99, Math.floor(done * 100 / batch.total)) : 0;
        ui.bar.value = pct;
        ui.title.textContent = batch.count > 1 ? `Uploading file ${batch.index} of ${batch.count}` : 'Uploading';
        if (current) {
            const size = current.item.file.size;
            ui.file.textContent = `${current.item.name} (${size ? Math.floor(current.loaded * 100 / size) : 100}%)`;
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
        setCloseLabel('Close');
        refreshDriveList(true);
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

    /* ------------------------------- 3. stay on the page while uploading */

    /** Fetch a page and swap in its content and menu, so the upload keeps running. */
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
        const side = doc.querySelector('header.topbar');
        const nav = doc.querySelector('aside.sidebar');
        if (!res.ok || !main || !side) {          // login page, error page...: do a normal navigation
            location.assign(init?.method === 'POST' && !res.redirected ? location.href : res.url);
            return;
        }
        document.querySelector('main.content').replaceWith(main);
        loadWidgets();
        document.querySelector('header.topbar').replaceWith(side);
        const oldNav = document.querySelector('aside.sidebar');
        if (nav && oldNav) oldNav.replaceWith(nav);
        document.title = doc.title;
        const toggle = $('nav-toggle');
        if (toggle) toggle.checked = false;
        if (push && res.url !== location.href) history.pushState(null, '', res.url);
        if (push) window.scrollTo(0, 0);       // a background refresh keeps your place
    }

    /** Re-list the drive as files arrive, unless the person is in the middle of choosing files. */
    function refreshDriveList(force) {
        if (!/\/drive\/?$/.test(location.pathname) || (!force && Date.now() - lastRefresh < 10000)) return;
        const choosing = Array.from(document.querySelectorAll('form[data-upload] input[type="file"]'))
            .some((input) => input.files.length);
        if (choosing || document.activeElement?.closest('.filter-bar')) return;   // don't wipe typing
        if (document.querySelector('.bulk-check:checked, dialog[open]')) return;                // or a selection
        const search = document.querySelector('input[data-page-filter]');
        if (search && (search.value || document.activeElement === search)) return;   // keep the filtered view steady
        lastRefresh = Date.now();
        show(location.href, undefined, false);
    }

    // While uploading, ordinary links load in place instead of leaving the page.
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
            const by = e.submitter;
            const action = by?.formAction || form.action;
            const data = new URLSearchParams(new FormData(form));
            if ((by?.formMethod || form.method).toLowerCase() === 'get') show(action + (action.includes('?') ? '&' : '?') + data, undefined, true);
            else show(action, { method: 'POST', body: data }, true);
        }
    });

    window.addEventListener('popstate', () => {
        if (running) show(location.href, undefined, false); else location.reload();
    });
})();
/* ------------------------------------------------ dashboard layout editing: drag, resize, hide, all animated */
(() => {
    'use strict';

    const GLIDE = { duration: 220, easing: 'cubic-bezier(.2, .8, .2, 1)' };
    const clamp = (n, low, high) => Math.max(low, Math.min(high, n));
    const field = (slot, name) => slot.querySelector(`[data-field="${name}"]`);
    const slots = () => [...document.querySelectorAll('.bento.editing .slot')];

    // Run a layout change, then let every card slide from where it was to where it is now.
    function glide(change, skip) {
        const before = new Map(slots().map((s) => [s, s.getBoundingClientRect()]));
        change();
        if (matchMedia('(prefers-reduced-motion: reduce)').matches) return;
        before.forEach((was, slot) => {
            const now = slot.getBoundingClientRect();
            const dx = was.left - now.left;
            const dy = was.top - now.top;
            if (slot !== skip && now.width && (dx || dy)) {
                slot.animate([{ transform: `translate(${dx}px, ${dy}px)` }, { transform: 'none' }], GLIDE);
            }
        });
    }

    function setSize(slot, name, prefix, value) {
        if (field(slot, name).value === String(value)) return;
        glide(() => {
            [...slot.classList].filter((c) => c.startsWith(prefix)).forEach((c) => slot.classList.remove(c));
            slot.classList.add(prefix + value);
            field(slot, name).value = value;
        });
    }

    // Follow the pointer until it is released.
    function track(move, done) {
        const stop = () => {
            removeEventListener('pointermove', move);
            removeEventListener('pointerup', stop);
            removeEventListener('pointercancel', stop);
            done();
        };
        addEventListener('pointermove', move);
        addEventListener('pointerup', stop);
        addEventListener('pointercancel', stop);
    }

    function resize(slot, axis) {
        const grid = slot.parentElement;
        const gap = parseFloat(getComputedStyle(grid).columnGap) || 0;
        const rem = parseFloat(getComputedStyle(document.documentElement).fontSize);
        const tag = slot.querySelector('.size-tag');
        slot.classList.add('is-resizing');
        const show = () => { tag.textContent = `${field(slot, 'width').value} of 12`; };
        show();
        track((e) => {
            const box = slot.getBoundingClientRect();
            if (axis.includes('x')) {
                const column = (grid.clientWidth + gap) / 12;
                setSize(slot, 'width', 'span-', clamp(Math.round((e.clientX - box.left + gap) / column), 3, 12));
            }
            if (axis.includes('y')) {          // steps of 2rem, from .tall-1 (14rem) to .tall-14 (40rem)
                const wanted = (e.clientY - box.top) / rem;
                setSize(slot, 'height', 'tall-', wanted < 13 ? 0 : clamp(Math.round((wanted - 12) / 2), 1, 14));
            }
            show();
        }, () => slot.classList.remove('is-resizing'));
    }

    function drag(slot, start) {
        const grid = slot.parentElement;
        const box = slot.getBoundingClientRect();
        const grabX = start.clientX - box.left;
        const grabY = start.clientY - box.top;
        let settled = 0;
        slot.classList.add('is-dragging');
        track((e) => {
            if (e.clientY < 70) scrollBy(0, -14);
            else if (e.clientY > innerHeight - 70) scrollBy(0, 14);
            const over = document.elementFromPoint(e.clientX, e.clientY)?.closest('.slot');
            if (over && over !== slot && over.parentElement === grid && performance.now() > settled) {
                const forward = slot.compareDocumentPosition(over) & Node.DOCUMENT_POSITION_FOLLOWING;
                glide(() => grid.insertBefore(slot, forward ? over.nextSibling : over), slot);
                settled = performance.now() + GLIDE.duration;      // wait for the slide before swapping again
            }
            const home = grid.getBoundingClientRect();             // the card itself stays under the pointer
            slot.style.transform = `translate(${e.clientX - grabX - home.left - slot.offsetLeft}px, `
                + `${e.clientY - grabY - home.top - slot.offsetTop}px) scale(1.02)`;
        }, () => {
            const from = slot.style.transform || 'none';
            slot.style.transform = '';
            slot.classList.remove('is-dragging');
            slot.animate([{ transform: from }, { transform: 'none' }], GLIDE);
        });
    }

    document.addEventListener('pointerdown', (e) => {
        const slot = e.target.closest('.bento.editing .slot');
        if (!slot || e.button !== 0 || e.target.closest('[data-hide]')) return;
        e.preventDefault();
        const grip = e.target.closest('[data-grip]');
        if (grip) resize(slot, grip.dataset.grip);
        else drag(slot, e);
    });

    function setShown(slot, shown) {
        field(slot, 'show').disabled = !shown;
        document.querySelector(`[data-restore="${slot.dataset.name}"]`).classList.toggle('is-gone', shown);
        glide(() => slot.classList.toggle('is-off', !shown));
    }

    document.addEventListener('click', (e) => {
        const close = e.target.closest('.editing [data-hide]');
        if (close) {
            const slot = close.closest('.slot');
            slot.animate([{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'scale(.9)' }], { duration: 160 })
                .onfinish = () => setShown(slot, false);
        }
        const chip = e.target.closest('[data-restore]');
        if (chip) {
            const slot = document.querySelector(`.bento.editing .slot[data-name="${chip.dataset.restore}"]`);
            setShown(slot, true);
            slot.animate([{ opacity: 0, transform: 'scale(.9)' }, { opacity: 1, transform: 'none' }], GLIDE);
            slot.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
        }
    });

    // the order on screen is the order that gets saved
    document.addEventListener('submit', (e) => {
        if (e.target.id !== 'layout-form') return;
        document.querySelectorAll('.bento .slot').forEach((slot, i) => { field(slot, 'position').value = (i + 1) * 10; });
    });
})();
// Live server clock (Date and time page)
document.querySelectorAll('[data-clock]').forEach(function (el) {
    var ahead = Number(el.dataset.epoch) - Date.now();
    var format = new Intl.DateTimeFormat('en-GB', { timeZone: el.dataset.zone, dateStyle: 'full', timeStyle: 'medium' });
    function tick() { el.textContent = format.format(new Date(Date.now() + ahead)); }
    tick();
    setInterval(tick, 1000);
});