/* Password show/hide on every page, plus live validation on the login and register forms
   (forms marked data-form="login" or data-form="register"). The server validates again. */
(() => {
    'use strict';

    const USERNAME_RE = /^[A-Za-z0-9._-]{3,30}$/;
    const USERNAME_MSG = 'Use 3-30 letters, numbers, dots, underscores or hyphens.';
    const PW_MIN = 10;
    const PW_MAX_BYTES = 72;    // the most the server's password hashing will accept

    const utf8Length = (s) => new TextEncoder().encode(s).length;

    // Each rule maps to an <li data-rule="..."> in the register form's checklist.
    const RULES = {
        length: (p) => p.length >= PW_MIN,
        lower:  (p) => /[a-z]/.test(p),
        upper:  (p) => /[A-Z]/.test(p),
        digit:  (p) => /[0-9]/.test(p),
        symbol: (p) => /[^A-Za-z0-9]/.test(p),
        name:   (p, user) => user.length < 3 || !p.toLowerCase().includes(user),
    };
    const CHAR_CLASSES = ['lower', 'upper', 'digit', 'symbol'];

    /* ---------------------------------------------- show / hide password */
    document.addEventListener('click', (e) => {
        const btn = e.target.closest('.toggle-password');
        if (!btn) return;
        const input = btn.parentElement.querySelector('input');
        const show = input.type === 'password';
        input.type = show ? 'text' : 'password';
        btn.setAttribute('aria-pressed', String(show));
        btn.setAttribute('aria-label', show ? 'Hide password' : 'Show password');
    });

    /* Pressing a link or button blurs the field first; don't flash an error under it. */
    let lastPress = 0;
    document.addEventListener('pointerdown', (e) => {
        if (e.target.closest('a, button')) lastPress = Date.now();
    }, true);

    document.querySelectorAll('form[data-form]').forEach(initForm);

    function initForm(form) {
        const isRegister = form.dataset.form === 'register';
        const { username, password, confirmPassword } = form.elements;   // confirmPassword only exists on register
        const fields = [username, password, confirmPassword].filter(Boolean);
        const submit = form.querySelector('button[type="submit"]');
        const submitLabel = submit.textContent;
        const caps = form.querySelector('[data-caps]');
        const rulesList = form.querySelector('.rules');
        const meter = form.querySelector('.meter');
        const touched = new Set();

        const typedName = () => username.value.trim().toLowerCase();

        /* ------------------------------------------------ validation */
        const validators = {
            username() {
                const v = username.value.trim();
                if (!v) return 'Enter a username.';
                return USERNAME_RE.test(v) ? '' : USERNAME_MSG;
            },
            password() {
                const p = password.value;
                if (!p) return isRegister ? 'Choose a password.' : 'Enter your password.';
                if (utf8Length(p) > PW_MAX_BYTES) return `Password is too long (maximum ${PW_MAX_BYTES} bytes).`;
                if (!isRegister) return '';
                const ok = Object.values(RULES).every((test) => test(p, typedName()));
                return ok ? '' : 'Password does not meet all the requirements below.';
            },
            confirmPassword() {
                if (!confirmPassword.value) return 'Confirm your password.';
                return confirmPassword.value === password.value ? '' : 'Passwords do not match.';
            },
        };

        /** Run a field's validator and show the result under it. */
        function check(field) {
            const message = validators[field.name]();
            field.setAttribute('aria-invalid', message ? 'true' : 'false');
            const slot = form.querySelector(`[data-error-for="${field.id}"]`);
            if (slot) slot.textContent = message;
            return message;
        }

        /* ------------------------------------------ password strength */
        function updateStrength() {
            if (!rulesList) return;
            const p = password.value;
            let classes = 0;
            rulesList.querySelectorAll('li').forEach((li) => {
                const ok = RULES[li.dataset.rule](p, typedName());
                li.classList.toggle('ok', ok);
                if (ok && CHAR_CLASSES.includes(li.dataset.rule)) classes++;
            });
            const level = !p ? 0 : RULES.length(p) ? Math.max(1, classes) : 1;
            meter.dataset.level = String(level);
        }

        /* ------------------------------------------------- wiring */
        fields.forEach((field) => {
            // The server may have rendered an error already (after a failed submit).
            const slot = form.querySelector(`[data-error-for="${field.id}"]`);
            if (slot?.textContent.trim()) field.setAttribute('aria-invalid', 'true');

            field.addEventListener('blur', () => {
                if (Date.now() - lastPress < 500) return;
                touched.add(field);
                check(field);
            });
            field.addEventListener('input', () => {
                if (field === password || field === username) updateStrength();
                if (touched.has(field) || field.getAttribute('aria-invalid') === 'true') check(field);
                if (field === password && confirmPassword && touched.has(confirmPassword)) check(confirmPassword);
            });
        });

        if (password && caps) {
            const updateCaps = (e) => { caps.hidden = !e.getModifierState?.('CapsLock'); };
            password.addEventListener('keydown', updateCaps);
            password.addEventListener('keyup', updateCaps);
            password.addEventListener('blur', () => { caps.hidden = true; });
        }

        form.addEventListener('submit', (e) => {
            username.value = username.value.trim();
            const invalid = fields.filter((f) => validators[f.name]());
            if (invalid.length) {
                e.preventDefault();
                invalid.forEach(check);
                invalid[0].focus();
                return;
            }
            submit.disabled = true;
            submit.textContent = isRegister ? 'Creating account...' : 'Signing in...';
        });

        // Back button restores the page from cache: undo the "busy" state and clear secrets.
        window.addEventListener('pageshow', (e) => {
            if (!e.persisted) return;
            submit.disabled = false;
            submit.textContent = submitLabel;
            [password, confirmPassword].filter(Boolean).forEach((f) => { f.value = ''; });
            updateStrength();
        });

        updateStrength();
    }
})();
