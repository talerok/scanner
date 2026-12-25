const documents = [
  ['Договор аренды', 'Сегодня', 5, 'contract'],
  ['Счёт № 184', 'Сегодня', 3, 'invoice'],
  ['План этажа', 'Вчера', 1, 'drawing'],
  ['Договор на услуги', '22 декабря', 2, 'letter'],
  ['Договор поставки', '17 декабря', 4, 'invoice'],
  ['Договор подряда', '2 ноября', 6, 'letter'],
];
const icon = id => `<svg class="icon" aria-hidden="true"><use href="#${id}"/></svg>`;
const paper = id => `<svg class="paper" aria-hidden="true"><use href="#${id}"/></svg>`;
const action = (id, label, name) =>
  `<button class="round ${name}" data-do="${name}" aria-label="${label}">${icon(id)}</button>`;
const field = `<div class="search">
  ${action('back','Закрыть поиск','back')}
  <input aria-label="Поиск по названию" placeholder="Поиск по названию" autocomplete="off" spellcheck="false">
  ${action('close','Очистить запрос','clear')}
</div>`;
const status = '<div class="status">10:24<i></i><svg><use href="#status"/></svg></div>';
const brand = `<div class="brand">${icon('scan')}Scanner</div>`;
const tools = `<div class="tools"><span>${icon('photo')}</span><span class="primary">${icon('scan')}Сканировать</span></div>`;
const legend = '<div class="legend"><strong></strong><span></span></div>';
const keys = `<div class="keyboard" aria-hidden="true"></div>`;

function cards(text, list) {
  const query = text.toLowerCase().trim();
  return documents.map(([title, date, pages, type], index) => {
    const pos = title.toLowerCase().indexOf(query);
    if (pos < 0) return '';
    const end = pos + query.length;
    const name = query ? title.slice(0, pos) + '<mark>' + title.slice(pos, end) + '</mark>' + title.slice(end) : title;
    return `<button class="${list ? 'item' : 'card'}" data-document="${index}">
      <span class="thumb">${paper(type)}</span>
      <span class="info"><span class="name">${name}</span><small>${date} · ${pages} стр.</small></span>
      ${list ? icon('arrow') : ''}</button>`;
  }).join('') || `<div class="empty">${icon('search')}<b>Ничего не найдено</b>
    <small>Попробуйте часть названия</small><button data-do="clear">Очистить запрос</button></div>`;
}

function library(inline, active) {
  const bar = active ? field : `<button class="search" data-do="open">${icon('search')}Поиск по названию</button>`;
  return `<div class="library">
    <div class="top">${brand}${inline ? '' : action('search','Поиск','open')}</div>
    <div class="title"><strong>Документы</strong>${icon('list')}</div>
    ${inline ? bar : ''}
    <div class="grid">${cards('',false)}</div>${active ? keys : tools}
  </div>`;
}

function mount(phone) {
  const mode = phone.dataset.mode;
  const inline = mode === 'inline';
  const sheet = mode === 'sheet';
  let input, keyboard, shift = false, numeric = false;
  function paintKeys() {
    const rows = numeric ? ['1234567890','-/:;()№&@','.,?!+_='] : ['йцукенгшщзхъ','фывапролджэ','ячсмитьбю'];
    const key = (text,value,style='aux') => `<button tabindex="-1" class="${style}" data-key="${value}">${text}</button>`;
    keyboard.innerHTML = rows.map((row,i) => `<div>
      ${i === 2 ? key(icon('up'),'shift') : ''}
      ${[...row].map(c => key(shift ? c.toUpperCase() : c,shift ? c.toUpperCase() : c,'')).join('')}
      ${i === 2 ? key(icon('erase'),'erase') : ''}</div>`).join('') +
      `<div>${key(numeric ? 'АБВ' : '?123','numbers')}${key(', ', ',','')}${key('Русский',' ','space')}${key('.','.','')}${key(icon('search'),'go','go')}</div>`;
  }
  function update() {
    const parent = input.closest('.results,.sheet,.library');
    const text = input.value;
    const matches = parent.querySelector('.rows,.grid');
    matches.innerHTML = cards(text,!inline);
    matches.scrollTop = 0;
    parent.querySelector('.search .clear').hidden = !text;
    if (!inline) {
      parent.querySelector('.legend strong').textContent = text.trim() ? 'Результаты' : 'Недавние документы';
      parent.querySelector('.legend span').innerHTML = sheet ?
        '<button data-do="back">Закрыть</button>' : text.trim() ? 'Найдено ' + matches.querySelectorAll('.item').length : '';
    }
  }
  function render(active, text='', focus=false) {
    phone.innerHTML = status + (!active || inline ? library(inline,active) :
      sheet ? library(false,false) + `<button class="cover" aria-label="Закрыть поиск" data-do="back"></button>
        <div class="sheet">${legend}<div class="rows"></div>${field}${keys}</div>` :
        `<div class="results">${field}${legend}<div class="rows"></div>${keys}</div>`);
    input = phone.querySelector('input');
    if (!input) return;
    if (sheet) {
      phone.querySelector('.library').inert = true;
      phone.querySelector('.sheet .back').outerHTML = icon('search');
    }
    keyboard = phone.querySelector('.keyboard');
    input.value = text;
    input.oninput = update;
    input.onfocus = () => { keyboard.hidden = false };
    input.onkeydown = e => {
      if (e.key === 'Escape') render(false);
      if (e.key === 'Enter') { keyboard.hidden = true; input.blur() }
    };
    paintKeys();
    update();
    if (focus) input.focus({preventScroll:true});
  }
  phone.onpointerdown = e => {
    if (e.target.closest('[data-key]')) e.preventDefault();
  };
  phone.onclick = e => {
    const button = e.target.closest('button');
    if (!button) return;
    const {do:cmd,key,document:id} = button.dataset;
    if (cmd === 'open') return render(true,'',true);
    if (cmd === 'back') return render(false);
    if (cmd === 'clear') { input.value = ''; input.focus(); update(); return }
    if (cmd === 'return') {
      phone.querySelector('.viewer').remove();
      if (input) input.focus({preventScroll:true});
      return;
    }
    if (id !== undefined) {
      const [title,,,type] = documents[id];
      phone.insertAdjacentHTML('beforeend',`<div class="viewer">
        <div class="viewer-head">${action('back','Вернуться','return')}<b>${title}</b></div>
        ${paper(type)}<small>Первая страница · Макет</small></div>`);
      return;
    }
    if (!key) return;
    if (key === 'go') { keyboard.hidden = true; input.blur(); return }
    if (key === 'numbers') { numeric = !numeric; paintKeys(); return }
    if (key === 'shift') { shift = !shift; paintKeys(); return }
    input.focus({preventScroll:true});
    const {selectionStart:start,selectionEnd:end} = input;
    if (key === 'erase') input.setRangeText('', start === end ? Math.max(start-1,0) : start, end, 'end');
    else input.setRangeText(key,start,end,'end');
    if (shift) { shift = false; paintKeys() }
    update();
  };
  render(!inline,mode === 'full' ? 'Договор' : '');
}

function reset() { document.querySelectorAll('.phone').forEach(mount) }
document.querySelector('#reset').onclick = reset;
reset();
