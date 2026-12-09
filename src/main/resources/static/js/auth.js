/* Password show/hide on every page, plus the strength checklist and Caps Lock hint on the login and
   register forms (forms marked data-form). Required fields use the browser's own validation;
   the server still validates everything again. */
(() => {
    'use strict';

    document.addEventListener('click', (e) => {
        const btn = e.target.closest('.toggle-password');
        if (!btn) return;
        const input = btn.parentElement.querySelector('input');
        const show = input.type === 'password';
        input.type = show ? 'text' : 'password';
        btn.setAttribute('aria-pressed', String(show));
        btn.setAttribute('aria-label', show ? 'Hide password' : 'Show password');
    });

    const RULES = {
        length: (p) => p.length >= 10,
        lower:  (p) => /[a-z]/.test(p),
        upper:  (p) => /[A-Z]/.test(p),
        digit:  (p) => /[0-9]/.test(p),
        symbol: (p) => /[^A-Za-z0-9]/.test(p),
        name:   (p, user) => user.length < 3 || !p.toLowerCase().includes(user),
    };
    const CHAR_CLASSES = ['lower', 'upper', 'digit', 'symbol'];
    const MAX_BYTES = 72;   // the most the server's password hashing accepts

    document.querySelectorAll('form[data-form]').forEach((form) => {
        const { username, password, confirmPassword } = form.elements;

        const caps = form.querySelector('[data-caps]');
        if (caps) {
            const check = (e) => { caps.hidden = !e.getModifierState?.('CapsLock'); };
            password.addEventListener('keydown', check);
            password.addEventListener('keyup', check);
            password.addEventListener('blur', () => { caps.hidden = true; });
        }

        const list = form.querySelector('.rules');
        if (!list) return;                       // login: nothing more to do
        const meter = form.querySelector('.meter');

        const update = () => {
            const p = password.value;
            const user = username.value.trim().toLowerCase();
            let classes = 0, allOk = true;
            list.querySelectorAll('li').forEach((li) => {
                const ok = RULES[li.dataset.rule](p, user);
                li.classList.toggle('ok', ok);
                allOk &&= ok;
                if (ok && CHAR_CLASSES.includes(li.dataset.rule)) classes++;
            });
            meter.dataset.level = String(!p ? 0 : RULES.length(p) ? Math.max(1, classes) : 1);

            const tooLong = new TextEncoder().encode(p).length > MAX_BYTES;
            password.setCustomValidity(tooLong ? `Password is too long (maximum ${MAX_BYTES} bytes).`
                : allOk ? '' : 'Password does not meet all the requirements below.');
            confirmPassword.setCustomValidity(confirmPassword.value === p ? '' : 'Passwords do not match.');
        };

        [username, password, confirmPassword].forEach((f) => f.addEventListener('input', update));
        window.addEventListener('pageshow', (e) => {      // Back button: clear secrets
            if (e.persisted) { password.value = confirmPassword.value = ''; }
            update();
        });
        update();
    });
})();
