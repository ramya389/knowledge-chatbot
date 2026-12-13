// Minimal UI. All server text is inserted with textContent (never innerHTML) so it cannot inject markup.
(function () {
  const log = document.getElementById('log');
  const form = document.getElementById('form');
  const input = document.getElementById('msg');
  const send = document.getElementById('send');
  let conversationId = null;

  function bubble(text, cls, meta) {
    const div = document.createElement('div');
    div.className = 'bubble ' + cls;
    div.textContent = text;
    if (meta) {
      const m = document.createElement('div');
      m.className = 'meta';
      m.textContent = meta;
      div.appendChild(m);
    }
    log.appendChild(div);
    log.scrollTop = log.scrollHeight;
  }

  async function refreshUsage() {
    try {
      const u = await (await fetch('/api/usage')).json();
      document.getElementById('usage-text').textContent =
        u.requests + ' requests, ' + u.totalTokens + ' tokens (in ' + u.inputTokens + ' / out ' + u.outputTokens +
        '), est. cost ' + u.estimatedCost + ', blocked ' + u.blockedRequests +
        ' | today: ' + u.today.tokens + ' tokens';
    } catch (e) { /* usage is optional */ }
  }

  form.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    const message = input.value.trim();
    if (!message) return;
    bubble(message, 'user');
    input.value = '';
    send.disabled = true;
    try {
      const res = await fetch('/api/chat', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ conversationId: conversationId, message: message })
      });
      if (res.status === 429) {
        bubble('Too many requests - please wait ' + (res.headers.get('Retry-After') || 'a few') + ' seconds.', 'warn');
      } else {
        const data = await res.json();
        if (!res.ok && res.status !== 402) {
          bubble(data.message || 'Something went wrong.', 'warn');
        } else {
          conversationId = data.conversationId;
          const u = data.usage;
          const meta = data.blocked ? null :
            (data.sources.length ? 'Sources: ' + data.sources.join(', ') + ' | ' : '') +
            'tokens in ' + u.inputTokens + ' / out ' + u.outputTokens + ' | est. cost ' + u.estimatedCost;
          bubble(data.answer, data.blocked ? 'warn' : 'bot', meta);
        }
      }
    } catch (e) {
      bubble('Could not reach the server.', 'warn');
    } finally {
      send.disabled = false;
      input.focus();
      refreshUsage();
    }
  });

  document.getElementById('new').addEventListener('click', () => {
    conversationId = null;
    log.textContent = '';
  });

  document.getElementById('clear').addEventListener('click', async () => {
    if (conversationId) { await fetch('/api/conversations/' + encodeURIComponent(conversationId), { method: 'DELETE' }); }
    conversationId = null;
    log.textContent = '';
    refreshUsage();
  });

  refreshUsage();
})();
