(() => {
    'use strict';

    const USERNAME_RE= /^[A-Za-z0-9._-]{3,30}$/;
    const USERNAME_MSG= 'Use 3-30 letters, numbers, dots, underscores or hyphens.';
    const EMAIL_RE= /^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}$/;
    const EMAIL_MAX=254;
    const PW_MIN=10;
    const PW_MAX_BYTES=72;
    const utf8Length = (s) => new TextEncoder().encode(s).length;
    let lastLinkPress = 0;
    document.addEventListener('pointerdown', (e) => {
        if (e.target.closest('a, button')) lastLinkPress = Date.now();
    }, true);

    const RULES = {
        length: (p) => p.length >= PW_MIN,
        lower: (p) => /[a-z]/.test(p),
        upper: (p) => /[A-Z]/.test(p),
        digit: (p) => /[0-9]/.test(p),
        symbol: (p) => /[^A-Za-z0-9]/.test(p),
        name: (p, u) => u.length < 3 || !p.toLowerCase().includes(u),
    };

    document.querySelectorAll('.toggle-password').forEach((btn) => {
        btn.addEventListener('click', () => {
            const input = btn.parentElement.querySelector('input');
            const show = input.type === 'password';
            input.type = show ? 'text' : 'password';
            btn.setAttribute('aria-pressed', String(show));
            btn.setAttribute('aria-label', show ? 'Hide password' : 'Show password');
        });
    });

    document.querySelectorAll('form[data-form]').forEach(initForm);

    function initForm(form) {
        const isRegister=form.dataset.form === 'register';
        const { username, password, confirmPassword } = form.elements;
        const submit=form.querySelector('button[type="submit"]');
        const submitLabel=submit.textContent;
        const caps=form.querySelector('[data-caps]');
        const rulesList=form.querySelector('.rules');
        const meter=form.querySelector('.meter');
        const touched=new Set();

        const slot=(field) => form.querySelector(`[data-error-for="${field.id}"]`);
        const normName=() => username.value.trim().toLowerCase();

        function show(field, message) {
            field.setAttribute('aria-invalid', message ? 'true' : 'false');
            const s=slot(field);
            if (s) 
                s.textContent=message;
            return message;
        }

        const validators= {
            username() {
                const v=username.value.trim();
                return !v ? 'Enter a username.' : USERNAME_RE.test(v) ? '' : USERNAME_MSG;
            },
            email() {
                const v=email.value.trim();
                if(!v)
                     return 'Enter your email address.';
                return v.length <= EMAIL_MAX && EMAIL_RE.test(v) ? '' : 'Enter a valid email address.';
            },
            password() {
                const p=password.value;
                if(!p) 
                    return isRegister ? 'Choose a password.' : 'Enter your password.';
                if(utf8Length(p)> PW_MAX_BYTES) 
                    return `Password is too long (maximum ${PW_MAX_BYTES} bytes).`;
                if(!isRegister) 
                    return '';
                return Object.entries(RULES).every(([, test]) => test(p, normName()))
                    ? '' : 'Password does not meet all the requirements below.';
            },
            confirmPassword() {
                if(!confirmPassword.value) 
                    return 'Confirm your password.';
                return confirmPassword.value === password.value ? '' : 'Passwords do not match.';
            },
        };

        const fields=[username,password,confirmPassword].filter(Boolean);
        const check=(field) => show(field,validators[field.name]());

        function updateStrength() {
            if(!rulesList) 
                return;
            const p=password.value;
            let classes=0;
            rulesList.querySelectorAll('li').forEach((li) => {
                const ok=RULES[li.dataset.rule](p, normName());
                li.classList.toggle('ok', ok);
                if (['lower', 'upper', 'digit', 'symbol'].includes(li.dataset.rule) && ok) classes++;
            });
            meter.dataset.level= String(p ? (RULES.length(p) ? Math.max(1, classes) : 1) : 0);
        }

        fields.forEach((field) => {
            if (slot(field)?.textContent.trim()) 
                field.setAttribute('aria-invalid', 'true'); 
            field.addEventListener('blur', () => {
            if (Date.now() - lastLinkPress < 500) return;
                touched.add(field); check(field);
            });
            field.addEventListener('input', () => {
                if(field===password) updateStrength();
                if(field===username && isRegister) updateStrength();
                if(touched.has(field) || field.getAttribute('aria-invalid') === 'true') check(field);
                if(field===password && confirmPassword && touched.has(confirmPassword)) check(confirmPassword);
            });
        });

        if(password && caps) {
            const update= (e) => { 
                caps.hidden = !(e.getModifierState && e.getModifierState('CapsLock')); };
            password.addEventListener('keydown', update);
            password.addEventListener('keyup', update);
            password.addEventListener('blur', () => { caps.hidden = true; });
        }

        form.addEventListener('submit', (e) => {
            username.value=username.value.trim();
            const bad=fields.filter((f) => validators[f.name]());
            if(bad.length) 
                {
                e.preventDefault();
                bad.forEach(check);
                bad[0].focus();
                return;
            }
            submit.disabled=true;             
            submit.textContent=isRegister ? 'Creating account...' : 'Signing in...';
        });

       
        window.addEventListener('pageshow',(e) => {
            if(!e.persisted) 
                return;
            submit.disabled=false;
            submit.textContent=submitLabel;
            [password,confirmPassword].filter(Boolean).forEach((p) => { p.value = ''; });
            updateStrength();
        });

        updateStrength();
    }
})();