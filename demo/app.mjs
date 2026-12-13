import { receiver, winner, coordinate } from './simulation.mjs';

const $ = (id) => document.getElementById(id);
const names = { phone: 'Телефон', usb: 'USB-приёмник', combined: 'Совмещённый' };
const constellations = [['GPS', 'gps'], ['GLONASS', 'glo'], ['BeiDou', 'bds'], ['Galileo', 'gal'], ['QZSS', 'qzss'], ['Other', 'other']];
let mode = 'phone';
let format = 'd';
let seconds = 0;
let sent = 0;
let timer;
let lastDate = new Date();
let nextId = 2;
let recipients = [{ id: 1, name: 'OpenCPN', host: '192.168.1.100', port: 10110, protocol: 'UDP', enabled: true }];
let modalOpener;

for (const [name, color] of constellations) {
  const row = document.createElement('div');
  row.className = 'satellite';
  row.style.setProperty('--sat', `var(--${color})`);
  row.innerHTML = `<span class="used">0</span><span class="sat-name">${name}</span><div class="bar" aria-hidden="true"><div class="fill"></div></div><span class="visible">0</span>`;
  $('satellites').append(row);
}
function render() {
  const running = $('simulation').checked;
  const phone = receiver('phone', seconds, running && $('phone-signal').checked, lastDate);
  const usb = receiver('usb', seconds, running && $('usb-signal').checked, lastDate);
  const active = mode === 'combined' ? winner(phone, usb) : mode === 'usb' ? usb : phone;
  const fixed = running && active.quality > 0;
  $('simulation-state').textContent = running ? 'Включена · 1 Гц' : 'Выключена';
  $('phone-signal').disabled = $('usb-signal').disabled = !running;
  for (const fix of [phone, usb]) {
    $(`${fix.source}-quality`).textContent = fix.quality ? `${fix.used} спутн. · HDOP ${fix.hdop.toFixed(1)}` : 'Нет сигнала';
  }
  $('source-caption').textContent = running ? `${names[active.source]} · виртуальный источник` : `${names[mode]} · симуляция выключена`;
  $('fix-light').classList.toggle('active', fixed);
  $('fix-label').textContent = fixed ? `3D FIX · ${active.used} спутн.` : 'Нет сигнала';
  $('fix-detail').textContent = !running ? 'Включите симуляцию' : fixed ? `HDOP ${active.hdop.toFixed(1)} · ${active.speed.toFixed(2)} уз · ${active.course.toFixed(1)}°` : 'Включите сигнал выбранного источника';
  $('latitude').textContent = fixed ? coordinate(active.lat, format) : '—';
  $('longitude').textContent = fixed ? coordinate(active.lon, format, false) : '—';
  document.querySelector('.coordinates').classList.toggle('compact', format !== 'd');
  document.querySelectorAll('.satellite').forEach((row, i) => {
    const satellite = active.satellites[i];
    row.querySelector('.used').textContent = satellite.used;
    row.querySelector('.visible').textContent = satellite.visible;
    row.querySelector('.fill').style.width = `${satellite.visible / 16 * 100}%`;
    row.setAttribute('aria-label', `${constellations[i][0]}: используется ${satellite.used}, видно ${satellite.visible}`);
  });
  $('nmea').textContent = running ? active.sentences.join('\n\n') : 'Включите симуляцию, чтобы увидеть сообщения.';
  $('active-source').textContent = running && mode === 'combined' && !fixed ? 'Нет сигнала' : names[active.source];
  $('sent-count').textContent = sent.toLocaleString('ru-RU');
  $('clock').textContent = running ? lastDate.toLocaleTimeString('ru-RU', { timeZone: 'Europe/Moscow' }) : '—';
  $('receiver-count').textContent = recipients.filter((r) => r.enabled).length;
  return active;
}
function tick() {
  seconds += 1;
  lastDate = new Date();
  const active = render();
  // Invalid fixes still produce NMEA with V/quality 0, as a real receiver does.
  sent += active.sentences.length * recipients.filter((r) => r.enabled).length;
  $('sent-count').textContent = sent.toLocaleString('ru-RU');
}
$('simulation').addEventListener('change', () => {
  clearInterval(timer);
  lastDate = new Date();
  if ($('simulation').checked) timer = setInterval(tick, 1000);
  render();
  $('status').textContent = $('simulation').checked ? 'Симуляция запущена.' : 'Симуляция остановлена.';
});
for (const id of ['phone-signal', 'usb-signal']) $(id).addEventListener('change', render);
function select(group, value) {
  document.querySelectorAll(`[data-${group}]`).forEach((button) => button.setAttribute('aria-pressed', String(button.dataset[group] === value)));
}
document.querySelectorAll('[data-source]').forEach((button) => button.addEventListener('click', () => {
  mode = button.dataset.source;
  select('source', mode);
  render();
}));
document.querySelectorAll('[data-format]').forEach((button) => button.addEventListener('click', () => {
  format = button.dataset.format;
  select('format', format);
  render();
}));
$('theme').addEventListener('click', () => {
  const light = document.documentElement.dataset.theme !== 'light';
  document.documentElement.dataset.theme = light ? 'light' : 'dark';
  $('theme').textContent = light ? 'Тёмная тема' : 'Светлая тема';
  $('theme').setAttribute('aria-label', light ? 'Включить тёмную тему' : 'Включить светлую тему');
});
function openModal(title, html) {
  modalOpener = document.activeElement;
  $('modal-title').textContent = title;
  $('modal-content').innerHTML = html;
  $('modal').showModal();
  $('close-modal').focus();
}
$('close-modal').addEventListener('click', () => $('modal').close());
$('modal').addEventListener('close', () => modalOpener?.focus());
$('nmea-help').addEventListener('click', () => openModal('Сообщения NMEA', '<p class="dialog-copy"><strong>RMC</strong> — время UTC, достоверность (A — есть решение, V — нет), координаты WGS-84, скорость в узлах, курс и дата.</p><p class="dialog-copy"><strong>GGA</strong> — время UTC, координаты, качество решения, число используемых спутников, HDOP и высота.</p><p class="dialog-copy">Число после * — контрольная сумма XOR. В этой демоверсии оба виртуальных источника формируют RMC и GGA каждую секунду. Оригинальное приложение передаёт все предложения приёмника.</p>'));
$('settings').addEventListener('click', () => {
  openModal('Настройки демоверсии', '<p class="dialog-copy">Система координат: WGS-84. Формат меняется кнопками D / DM / DMS на главном экране. Тема меняется в шапке страницы.</p><p class="dialog-copy">Частота виртуальных приёмников — 1 Гц. Скорость USB-порта, разрешения Android и преобразование в СК-42 доступны в Android-приложении.</p><button class="primary-button" id="reset-demo">Сбросить демоверсию</button>');
  $('reset-demo').addEventListener('click', () => {
    clearInterval(timer);
    $('simulation').checked = false;
    $('phone-signal').checked = $('usb-signal').checked = true;
    mode = 'phone'; format = 'd'; seconds = 0; sent = 0; nextId = 2;
    recipients = [{ id: 1, name: 'OpenCPN', host: '192.168.1.100', port: 10110, protocol: 'UDP', enabled: true }];
    select('source', mode); select('format', format); render();
    $('modal').close(); $('status').textContent = 'Демоверсия сброшена.';
  });
});
function renderRecipients() {
  const list = $('recipient-list');
  list.replaceChildren();
  if (!recipients.length) {
    const empty = document.createElement('p'); empty.className = 'dialog-copy';
    empty.textContent = 'Получателей пока нет. Добавьте первый ниже.'; list.append(empty);
  }
  for (const recipient of recipients) {
    const row = document.createElement('div'); row.className = 'receiver';
    const title = document.createElement('strong'); title.textContent = recipient.name;
    const address = document.createElement('p'); address.className = 'dialog-copy';
    address.textContent = `${recipient.protocol} · ${recipient.host}:${recipient.port}`;
    const actions = document.createElement('div'); actions.className = 'receiver-actions';
    const toggle = document.createElement('button'); toggle.textContent = recipient.enabled ? 'Включён' : 'Выключен';
    toggle.setAttribute('aria-label', `Получатель ${recipient.name}`); toggle.setAttribute('aria-pressed', String(recipient.enabled));
    toggle.addEventListener('click', () => {
      recipient.enabled = !recipient.enabled; toggle.textContent = recipient.enabled ? 'Включён' : 'Выключен';
      toggle.setAttribute('aria-pressed', String(recipient.enabled)); render();
    });
    const remove = document.createElement('button'); remove.textContent = 'Удалить'; remove.setAttribute('aria-label', `Удалить ${recipient.name}`);
    remove.addEventListener('click', () => {
      recipients = recipients.filter((r) => r.id !== recipient.id); renderRecipients(); render(); $('recipient-name').focus();
    });
    actions.append(toggle, remove); row.append(title, address, actions); list.append(row);
  }
}
$('receivers').addEventListener('click', () => {
  openModal('Получатели', `<p class="dialog-copy">Демонстрационные подключения. Счётчик показывает число сообщений для включённых получателей; реальной передачи по сети нет.</p><div id="recipient-list"></div><form id="recipient-form" novalidate>
    <label class="field" for="recipient-name">Название<input id="recipient-name" maxlength="40" placeholder="Картплоттер" required aria-describedby="form-error"></label>
    <label class="field" for="recipient-host">IPv4-адрес<input id="recipient-host" value="192.168.1.101" inputmode="decimal" required aria-describedby="form-error"></label>
    <label class="field" for="recipient-port">Порт<input id="recipient-port" type="number" min="1" max="65535" value="10110" required aria-describedby="form-error"></label>
    <label class="field" for="recipient-protocol">Протокол<select id="recipient-protocol"><option>UDP</option><option>TCP</option></select></label>
    <p id="form-error" class="error" role="alert"></p><button class="primary-button" type="submit">Добавить получателя</button></form>`);
  renderRecipients();
  $('recipient-form').addEventListener('submit', (event) => {
    event.preventDefault();
    for (const id of ['recipient-name', 'recipient-host', 'recipient-port']) $(id).removeAttribute('aria-invalid');
    const name = $('recipient-name').value.trim();
    const host = $('recipient-host').value.trim();
    const port = Number($('recipient-port').value);
    const invalid = !name ? ['recipient-name', 'Укажите название получателя.'] : !/^(\d{1,3}\.){3}\d{1,3}$/.test(host) || host.split('.').some((part) => Number(part) > 255) ? ['recipient-host', 'Введите IPv4-адрес, например 192.168.1.100.'] : !Number.isInteger(port) || port < 1 || port > 65535 ? ['recipient-port', 'Порт должен быть целым числом от 1 до 65535.'] : null;
    if (invalid) {
      $('form-error').textContent = invalid[1]; $(invalid[0]).setAttribute('aria-invalid', 'true'); $(invalid[0]).focus(); return;
    }
    recipients.push({ id: nextId++, name, host, port, protocol: $('recipient-protocol').value, enabled: true });
    $('form-error').textContent = ''; $('recipient-name').value = ''; renderRecipients(); render();
    $('status').textContent = `Получатель «${name}» добавлен.`; $('recipient-name').focus();
  });
});
render();
