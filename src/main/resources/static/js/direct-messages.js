const directThread = document.querySelector('[data-direct-thread]');
if (directThread) {
  const list = document.getElementById('direct-message-list');
  const status = document.getElementById('direct-message-status');
  const token = document.querySelector('meta[name="_csrf"]');
  const csrfHeader = document.querySelector('meta[name="_csrf_header"]');
  let cursor = Number(directThread.dataset.afterId || 0);
  let timer = null;
  const pollingEnabled = directThread.dataset.pollEnabled === 'true';
  list.scrollTop = list.scrollHeight;

  function csrfHeaders() {
    return token && csrfHeader ? { [csrfHeader.content]: token.content } : {};
  }

  function addMessage(message) {
    if (!Number.isSafeInteger(message.id) || list.querySelector(`[data-message-id="${message.id}"]`)) return;
    const article = document.createElement('article');
    article.className = `direct-message ${message.mine ? 'mine' : 'theirs'}`;
    article.dataset.messageId = String(message.id);
    const meta = document.createElement('div');
    meta.className = 'direct-message-meta';
    const sender = document.createElement('strong');
    sender.textContent = message.senderName;
    const time = document.createElement('time');
    time.className = 'muted';
    time.dateTime = message.createdAt;
    time.textContent = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(message.createdAt));
    meta.append(sender, time);
    const body = document.createElement('p');
    body.className = 'prewrap direct-message-body';
    body.textContent = message.body;
    article.append(meta, body);
    list.append(article);
    list.scrollTop = list.scrollHeight;
  }

  async function markRead() {
    if (cursor <= 0) return;
    const response = await fetch(`${directThread.dataset.readUrl}?throughId=${cursor}`, {
      method: 'POST', credentials: 'same-origin', headers: { ...csrfHeaders(), Accept: 'application/json' }
    });
    if (!response.ok) throw new Error('Chưa cập nhật được trạng thái đã đọc.');
  }

  async function poll() {
    if (!pollingEnabled || document.hidden) return;
    try {
      const response = await fetch(`${directThread.dataset.pollUrl}?afterId=${cursor}`, {
        credentials: 'same-origin', headers: { Accept: 'application/json' }, cache: 'no-store'
      });
      if (!response.ok) throw new Error('Kết nối tạm thời gián đoạn. Đang thử lại.');
      const result = await response.json();
      for (const message of result.messages || []) {
        addMessage(message);
        cursor = Math.max(cursor, Number(message.id) || 0);
      }
      cursor = Math.max(cursor, Number(result.latestId) || 0);
      if (cursor > 0) await markRead();
      status.textContent = '';
    } catch (error) {
      status.textContent = error.message || 'Không thể kết nối. Hệ thống sẽ tự thử lại.';
    } finally {
      if (pollingEnabled && !document.hidden) timer = window.setTimeout(poll, 8000);
    }
  }

  function resume() {
    if (!pollingEnabled || document.hidden) return;
    window.clearTimeout(timer);
    poll();
  }

  if (cursor > 0) markRead().catch(error => { status.textContent = error.message; });
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) window.clearTimeout(timer);
    else resume();
  });
  if (pollingEnabled) timer = window.setTimeout(poll, 8000);
}
