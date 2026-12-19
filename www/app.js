// MonitorPlugin регистрируется нативным кодом (packages/monitor-plugin).
// window.Capacitor.Plugins.MonitorPlugin доступен после загрузки Capacitor core.
const Monitor = () => window.Capacitor?.Plugins?.MonitorPlugin;

const SOURCE_LABEL = { avito: 'Авито', yula: 'Юла', hh: 'HH.ru' };

function uid() {
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
}

function fmtTime(ts) {
  const d = new Date(ts);
  return d.toLocaleString('ru-RU', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
}

async function refreshStatus() {
  const plugin = Monitor();
  if (!plugin) return;
  const { running } = await plugin.isRunning();
  const btn = document.getElementById('toggleBtn');
  const status = document.getElementById('statusLine');
  if (running) {
    btn.textContent = 'Остановить';
    btn.classList.add('running');
    status.textContent = 'мониторинг активен';
    status.className = 'status-on';
  } else {
    btn.textContent = 'Запустить';
    btn.classList.remove('running');
    status.textContent = 'мониторинг выключен';
    status.className = 'status-off';
  }
}

async function toggleMonitoring() {
  const plugin = Monitor();
  if (!plugin) return;
  const { running } = await plugin.isRunning();
  if (running) {
    await plugin.stop();
  } else {
    await plugin.requestNotificationPermission();
    await plugin.start();
  }
  await refreshStatus();
}

async function loadSearches() {
  const plugin = Monitor();
  const list = document.getElementById('searchList');
  if (!plugin) { list.innerHTML = '<li class="empty">Плагин недоступен (запустите как APK, не в браузере)</li>'; return; }

  const { searches } = await plugin.listSearches();
  list.innerHTML = '';
  if (!searches.length) {
    list.innerHTML = '<li class="empty">Пока нет ни одного поиска — добавьте его выше</li>';
    return;
  }
  for (const s of searches) {
    const li = document.createElement('li');
    li.className = 'search-card';
    li.innerHTML = `
      <div class="row1">
        <span class="label">${escapeHtml(s.label)}</span>
        <span class="src-badge ${s.source}">${SOURCE_LABEL[s.source] || s.source}</span>
      </div>
      <div class="meta">проверка каждые ${s.intervalSec} сек</div>
      <div class="url">${escapeHtml(s.url)}</div>
      <button class="removeBtn" data-id="${s.id}">Удалить</button>
    `;
    list.appendChild(li);
  }
  list.querySelectorAll('.removeBtn').forEach(btn => {
    btn.addEventListener('click', async () => {
      await Monitor().removeSearch({ id: btn.dataset.id });
      loadSearches();
    });
  });
}

async function loadResults() {
  const plugin = Monitor();
  const newList = document.getElementById('newList');
  const seenList = document.getElementById('seenList');
  const newCount = document.getElementById('newCount');
  if (!plugin) return;

  const { items } = await plugin.getResults();
  const sorted = [...items].sort((a, b) => b.foundAt - a.foundAt);
  const unseen = sorted.filter(i => !i.seen);
  const seen = sorted.filter(i => i.seen);

  newCount.textContent = unseen.length;
  renderItemList(newList, unseen, true);
  renderItemList(seenList, seen, false);
}

function renderItemList(container, items, markOnOpen) {
  container.innerHTML = '';
  if (!items.length) {
    container.innerHTML = `<li class="empty">${markOnOpen ? 'Новых объявлений пока нет' : 'Здесь появятся просмотренные объявления'}</li>`;
    return;
  }
  for (const it of items) {
    const li = document.createElement('li');
    li.className = 'item-card' + (markOnOpen ? ' unseen' : '');
    li.innerHTML = `
      <span class="title">${escapeHtml(it.title)}</span>
      <span class="price">${escapeHtml(it.price || '')}</span>
      <span class="meta"><span class="src-badge ${it.source}">${SOURCE_LABEL[it.source] || it.source}</span> ${fmtTime(it.foundAt)}</span>
      <a class="openLink" href="${it.url}" target="_blank" rel="noopener" data-id="${it.id}">Открыть объявление →</a>
    `;
    container.appendChild(li);
  }
  if (markOnOpen) {
    container.querySelectorAll('.openLink').forEach(a => {
      a.addEventListener('click', async () => {
        await Monitor().markSeen({ itemId: a.dataset.id });
        setTimeout(loadResults, 400);
      });
    });
  }
}

function escapeHtml(str) {
  return String(str ?? '').replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));
}

function setupTabs() {
  document.querySelectorAll('.tab').forEach(tab => {
    tab.addEventListener('click', () => {
      document.querySelectorAll('.tab').forEach(t => t.classList.remove('active'));
      document.querySelectorAll('.tab-panel').forEach(p => p.classList.remove('active'));
      tab.classList.add('active');
      document.getElementById('tab-' + tab.dataset.tab).classList.add('active');
    });
  });
}

function setupForm() {
  document.getElementById('addForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    const plugin = Monitor();
    if (!plugin) return;
    await plugin.addSearch({
      id: uid(),
      label: document.getElementById('labelInput').value || 'Поиск',
      source: document.getElementById('sourceSelect').value,
      url: document.getElementById('urlInput').value,
      intervalSec: parseInt(document.getElementById('intervalSelect').value, 10)
    });
    e.target.reset();
    loadSearches();
  });
}

function setupMarkAllSeen() {
  document.getElementById('markAllSeenBtn').addEventListener('click', async () => {
    await Monitor().markAllSeen({});
    loadResults();
  });
}

document.addEventListener('DOMContentLoaded', () => {
  setupTabs();
  setupForm();
  setupMarkAllSeen();
  document.getElementById('toggleBtn').addEventListener('click', toggleMonitoring);

  refreshStatus();
  loadSearches();
  loadResults();

  // пока приложение открыто — обновляем список результатов раз в несколько секунд,
  // сам опрос сайтов всё равно идёт в нативном сервисе независимо от этого
  setInterval(loadResults, 8000);
});
