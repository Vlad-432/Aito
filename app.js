// MonitorPlugin регистрируется нативным кодом (packages/monitor-plugin).
const Monitor = () => window.Capacitor?.Plugins?.MonitorPlugin;

const SOURCE_LABEL = { avito: 'Авито', yula: 'Юла', hh: 'HH.ru' };

const STAR_OUTLINE = `<svg width="20" height="20" viewBox="0 0 24 24" fill="none"><path d="M12 2.5l2.9 6.6 7.1.6-5.4 4.7 1.7 7-6.3-3.9-6.3 3.9 1.7-7-5.4-4.7 7.1-.6L12 2.5z" stroke="#8e8e93" stroke-width="1.6" stroke-linejoin="round"/></svg>`;
const STAR_FILLED = `<svg width="20" height="20" viewBox="0 0 24 24" fill="#ffd60a"><path d="M12 2.5l2.9 6.6 7.1.6-5.4 4.7 1.7 7-6.3-3.9-6.3 3.9 1.7-7-5.4-4.7 7.1-.6L12 2.5z"/></svg>`;
const CHEVRON = `<svg width="16" height="16" viewBox="0 0 24 24" fill="none"><path d="M9 6l6 6-6 6" stroke="#0a84ff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>`;

function uid() {
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
}

function fmtFoundAt(ts) {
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
  // избранное — всегда наверх, дальше по свежести обнаружения
  const sortFn = (a, b) => (b.favorite === true) - (a.favorite === true) || b.foundAt - a.foundAt;
  const sorted = [...items].sort(sortFn);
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
    li.className = 'item-card' + (it.favorite ? ' is-favorite' : '');
    const dateLine = it.publishedAt
      ? `опубликовано: ${escapeHtml(it.publishedAt)}`
      : `найдено: ${fmtFoundAt(it.foundAt)}`;
    const thumb = it.image
      ? `<img class="thumb" src="${it.image}" alt="">`
      : `<div class="thumb placeholder">📦</div>`;

    li.innerHTML = `
      ${thumb}
      <div class="body">
        <span class="title">${escapeHtml(it.title)}</span>
        <span class="price">${escapeHtml(it.price || '')}</span>
        <span class="meta"><span class="src-badge ${it.source}">${SOURCE_LABEL[it.source] || it.source}</span> ${dateLine}</span>
        <div class="openRow">
          <a class="openLink" href="${it.url}" target="_blank" rel="noopener" data-id="${it.id}">Открыть ${CHEVRON}</a>
        </div>
      </div>
      <button class="favBtn" data-id="${it.id}" data-fav="${it.favorite ? '1' : '0'}">${it.favorite ? STAR_FILLED : STAR_OUTLINE}</button>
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
  container.querySelectorAll('.favBtn').forEach(btn => {
    btn.addEventListener('click', async () => {
      const newValue = btn.dataset.fav !== '1';
      await Monitor().setFavorite({ itemId: btn.dataset.id, value: newValue });
      loadResults();
    });
  });
}

function escapeHtml(str) {
  return String(str ?? '').replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));
}

function setupTabs() {
  document.querySelectorAll('.seg').forEach(tab => {
    tab.addEventListener('click', () => {
      document.querySelectorAll('.seg').forEach(t => t.classList.remove('active'));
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

  setInterval(loadResults, 8000);
});
