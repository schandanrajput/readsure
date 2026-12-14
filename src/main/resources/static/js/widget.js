(function () {
    // Highlight the menu entry for the current page.
    var here = location.pathname + location.search;
    var best = null;
    document.querySelectorAll('.rs-nav .nav-link').forEach(function (a) {
        var href = a.getAttribute('href').split(';')[0];
        var match = href === '/' ? location.pathname === '/' : (here === href || (href.indexOf('?') < 0 && location.pathname.indexOf(href) === 0));
        if (match && (!best || href.length > best.getAttribute('href').length)) best = a;
    });
    if (best) best.classList.add('active');

    var toggle = document.getElementById('rs-chat-toggle');
    var panel = document.getElementById('rs-chat');
    var log = document.getElementById('rs-chat-log');
    var form = document.getElementById('rs-chat-form');
    var input = document.getElementById('rs-chat-input');
    if (!toggle || !panel) return;

    toggle.addEventListener('click', function () {
        panel.hidden = !panel.hidden;
        if (!panel.hidden) input.focus();
    });

    function closePanel() { panel.hidden = true; toggle.focus(); }
    document.getElementById('rs-chat-close').addEventListener('click', closePanel);
    document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && !panel.hidden) closePanel(); });

    function add(cls, text) {
        var div = document.createElement('div');
        div.className = 'rs-msg ' + cls;
        div.textContent = text;       // text only: model output is never inserted as HTML
        div.style.whiteSpace = 'pre-line';
        log.appendChild(div);
        log.scrollTop = log.scrollHeight;
        return div;
    }

    form.addEventListener('submit', function (e) {
        e.preventDefault();
        var q = input.value.trim();
        if (!q) return;
        input.value = '';
        add('rs-user', q);
        var pending = add('rs-bot', 'Thinking…');
        fetch('/api/ask', {
            method: 'POST',
            headers: {'Content-Type': 'application/json'},
            body: JSON.stringify({question: q}),
            credentials: 'same-origin'
        }).then(function (r) { return r.json(); }).then(function (data) {
            pending.textContent = data.answer || data.error || 'No answer.';
            if (data.sources && data.sources.length) {
                var src = document.createElement('div');
                src.className = 'rs-src';
                src.textContent = 'Sources: ' + data.sources.map(function (s) { return s.label; })
                    .filter(function (v, i, a) { return a.indexOf(v) === i; }).join(', ');
                pending.appendChild(src);
            }
        }).catch(function () {
            pending.textContent = 'Something went wrong. Please try again.';
        });
    });
})();
