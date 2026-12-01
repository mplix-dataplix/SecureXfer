(() => {
    'use strict';

    const meta= (name) => document.querySelector(`meta[name="${name}"]`)?.content ?? '';
    const BASE= meta('app-base') || '/';
    const CSRF={ header: meta('csrf-header'), token: meta('csrf-token') };
    const URL_EXPIRED= `${BASE}login?expired`;
    const URL_LOGOUT= `${BASE}login?logout`;

    const WARN_AT=20;           
    const PING_EVERY=30_000;     
    const RECHECK_EVERY=5_000;  
    const remainingEl=document.getElementById('remaining');
    const chip=document.getElementById('sessionChip');
    const modal=document.getElementById('sessionModal');
    const modalCountdown=document.getElementById('modalCountdown');
    const stayBtn=document.getElementById('stayBtn');
    const leaveBtn=document.getElementById('leaveBtn');
    const logoutForm=document.getElementById('logoutForm');
    const channel='BroadcastChannel' in window ? new BroadcastChannel('my-drive-auth') : null;

    let deadline=null;      
    let lastPing=0;
    let lastVerify=0;
    let ended=false;
    let checking=false;

    const lock= () => document.documentElement.classList.add('locked');
    const unlock= () => document.documentElement.classList.remove('locked');

    async function call(path, method= 'GET') {
        const headers= { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
        if(method!== 'GET') 
            headers[CSRF.header] = CSRF.token;
        const res=await fetch(BASE + path, {
            method, headers, credentials: 'same-origin', cache: 'no-store', redirect: 'manual',
        });
        if(res.status === 401 || res.status === 403 || res.type === 'opaqueredirect') return null;
        if(!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.json();
    }

    function end(url=URL_EXPIRED,notify=true) {
        if(ended)
            return;
        ended=true;
        lock();                                 
        if(notify) 
            channel?.postMessage(url === URL_LOGOUT ? 'logout' : 'end');
        location.replace(url);               
    }

    function sync(data) 
    {
        deadline=Date.now()+data.remainingSeconds *1000;
        render();
    }

    async function verify({ force=false,strict= false } = {}) {
        if(ended) 
            return false;
        if(!force && Date.now() - lastVerify < RECHECK_EVERY) return true;
        try
         {
            const data=await call('api/session/status');
            lastVerify=Date.now();
            if(!data || !data.authenticated || data.remainingSeconds <= 0) { end(); return false; }
            sync(data);
            unlock();
            return true;
        } 
        catch (err) {
            if(strict) 
                {
                     end();
                      return false; 
                }
            return true;                      
        }
    }

    async function keepAlive() {
        lastPing=Date.now();
        try {
            const data=await call('api/session/keepalive', 'POST');
            if(!data) 
                {
                     end();
                      return; 
                    }
            sync(data);
            closeModal();
        } 
        catch (err) 
        { 

         }
    }

    const fmt= (s) => `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;

    function render() {
        if(deadline===null || ended) 
            return;
        const left=Math.max(0, Math.ceil((deadline - Date.now()) / 1000));
        
        
        if(remainingEl) 
            remainingEl.textContent = fmt(left);
        if(chip) 
            chip.classList.toggle('warn', left <= WARN_AT);
        
        if(left>0 && left<=WARN_AT)
             openModal(left); else closeModal();
        if(left === 0 && !checking) {
            checking=true;
            verify({ force: true, strict: true }).finally(() => { checking = false; });
        }
    }

    function openModal(left) {
        if(!modal) return;
        modalCountdown.textContent=fmt(left);
        if(!modal.classList.contains('active')) {
            modal.classList.add('active');
            stayBtn.focus();
        }
    }
    function closeModal() {
         modal?.classList.remove('active'); 
        }

    modal?.addEventListener('keydown', (e) => {   
        if(e.key !== 'Tab') 
            return;
        const [first, last] = [stayBtn, leaveBtn];

        if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
        else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
    });
    stayBtn?.addEventListener('click', keepAlive);
    leaveBtn?.addEventListener('click', () => logoutForm.requestSubmit());
    logoutForm?.addEventListener('submit', () => channel?.postMessage('logout'));

   
    const onActivity = () => {
        if (ended || deadline === null || modal?.classList.contains('active')) return;
        if (Date.now() - lastPing >= PING_EVERY) keepAlive();
    };
    ['pointerdown', 'pointermove', 'keydown', 'scroll', 'touchstart'].forEach((ev) =>
        window.addEventListener(ev, onActivity, { passive: true, capture: true }));

    
    window.addEventListener('pageshow', (e) => {
        if (e.persisted) { 
            lock(); verify({ force: true, strict: true }); 
        }
    });
    document.addEventListener('visibilitychange', () => { 
        if (!document.hidden) verify(); 
    });
    window.addEventListener('focus', () => verify());
    window.addEventListener('online', () => verify({ force: true }));

    if (channel) {
        channel.onmessage = (e) => {
            if (e.data === 'logout') 
                end(URL_LOGOUT, false);
            else if (e.data === 'end') 
                end(URL_EXPIRED, false);
        };
    }

    setInterval(render, 1000);
    verify({ force: true });
})();