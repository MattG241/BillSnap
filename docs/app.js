// BillSnap — PWA bill tracker.
// Storage: localStorage. OCR: Tesseract.js (loaded via <script>, exposed as `Tesseract`).
// No accounts, no servers.

const STORAGE_KEY = 'billsnap:bills';
const SETTINGS_KEY = 'billsnap:settings';
const NOTIFIED_KEY = 'billsnap:notified';
const DEFAULT_CATEGORIES = ['Utilities', 'Rent', 'Internet', 'Phone', 'Insurance', 'Subscriptions', 'Credit card', 'Other'];
const DEFAULT_REMINDER_DAYS = [7, 3, 1, 0];
const ALL_REMINDER_DAYS = [14, 7, 3, 1, 0];

// Inline SVG icons — single source of truth for rendered strings.
const ICONS = {
  receipt: `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M4 2h16a1 1 0 0 1 1 1v18l-4-2-3 2-3-2-3 2-4-2V3a1 1 0 0 1 1-1z"/><line x1="8" y1="8" x2="16" y2="8"/><line x1="8" y1="12" x2="16" y2="12"/><line x1="8" y1="16" x2="12" y2="16"/></svg>`,
  check: `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`,
  clock: `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>`,
  trash: `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>`,
  repeat: `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="17 1 21 5 17 9"/><path d="M3 11V9a4 4 0 0 1 4-4h14"/><polyline points="7 23 3 19 7 15"/><path d="M21 13v2a4 4 0 0 1-4 4H3"/></svg>`,
};

// ----------------------- storage -----------------------
const load = (key, fallback) => {
  try { return JSON.parse(localStorage.getItem(key)) ?? fallback; }
  catch { return fallback; }
};
const save = (key, value) => localStorage.setItem(key, JSON.stringify(value));

let bills = load(STORAGE_KEY, []);
let settings = load(SETTINGS_KEY, { reminderTime: '09:00', currency: 'AUD' });
if (!settings.currency) settings.currency = 'AUD';
let notified = load(NOTIFIED_KEY, {});

const persistBills = () => save(STORAGE_KEY, bills);
const persistSettings = () => save(SETTINGS_KEY, settings);
const persistNotified = () => save(NOTIFIED_KEY, notified);

// ----------------------- utilities -----------------------
const uuid = () => (crypto.randomUUID?.() ?? Math.random().toString(36).slice(2) + Date.now());

const todayISO = () => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
const isoToDate = (iso) => {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(y, m - 1, d);
};
const daysBetween = (aISO, bISO) => {
  const a = isoToDate(aISO).getTime();
  const b = isoToDate(bISO).getTime();
  return Math.round((b - a) / 86400000);
};
const addDays = (iso, n) => {
  const d = isoToDate(iso);
  d.setDate(d.getDate() + n);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
const advanceDate = (iso, recurrence) => {
  const d = isoToDate(iso);
  switch (recurrence) {
    case 'weekly': d.setDate(d.getDate() + 7); break;
    case 'fortnightly': d.setDate(d.getDate() + 14); break;
    case 'monthly': d.setMonth(d.getMonth() + 1); break;
    case 'quarterly': d.setMonth(d.getMonth() + 3); break;
    case 'yearly': d.setFullYear(d.getFullYear() + 1); break;
    default: return iso;
  }
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
const fmtCurrency = (cents) => {
  const code = settings.currency || 'AUD';
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency: code })
      .format((cents ?? 0) / 100);
  } catch {
    return `$${((cents ?? 0) / 100).toFixed(2)}`;
  }
};
const fmtDateShort = (iso) => {
  const d = isoToDate(iso);
  return d.toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' });
};

// ----------------------- OCR parsing -----------------------
const AMOUNT_KEYWORDS = [
  'total amount due', 'amount due', 'balance due', 'total due',
  'pay this amount', 'total amount', 'amount owed', 'please pay',
  'new charges', 'total',
];
const DUE_KEYWORDS = ['due date', 'payment due', 'due on', 'due by', 'pay by', 'due'];

// Amount: require comma or decimal (so bare "1234" doesn't match) — unless "$" prefix.
const AMOUNT_RE = /\$?\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)\.([0-9]{2})/;
const AMOUNT_DOLLAR_RE = /\$\s*([0-9]{1,3}(?:,[0-9]{3})*|[0-9]+)/;

const MONTH_NAMES = ['jan','feb','mar','apr','may','jun','jul','aug','sep','sept','oct','nov','dec'];
const MONTH_MAP = { jan:1, feb:2, mar:3, apr:4, may:5, jun:6, jul:7, aug:8, sep:9, sept:9, oct:10, nov:11, dec:12 };

// Supports: 12/31/2026, 31/12/2026, 2026-12-31, Dec 31 2026, 31 Dec 2026, Dec 31, etc.
const DATE_RE = new RegExp(
  `(\\b\\d{1,2}[\\/.-]\\d{1,2}[\\/.-]\\d{2,4}\\b)|` +
  `(\\b\\d{4}[\\/.-]\\d{1,2}[\\/.-]\\d{1,2}\\b)|` +
  `(\\b(?:${MONTH_NAMES.join('|')})[a-z]*\\.?\\s+\\d{1,2}(?:,?\\s+\\d{2,4})?\\b)|` +
  `(\\b\\d{1,2}\\s+(?:${MONTH_NAMES.join('|')})[a-z]*\\.?(?:\\s+\\d{2,4})?\\b)`,
  'gi'
);

function parseAmount(line) {
  const m = line.match(AMOUNT_RE);
  if (m) {
    const whole = m[1].replace(/,/g, '');
    const frac = m[2];
    return Number.parseInt(whole, 10) * 100 + Number.parseInt(frac, 10);
  }
  const m2 = line.match(AMOUNT_DOLLAR_RE);
  if (m2) {
    return Number.parseInt(m2[1].replace(/,/g, ''), 10) * 100;
  }
  return null;
}

function parseDateToken(token) {
  const t = token.trim().replace(/[.,]$/, '');

  // Month-name format: e.g. "Dec 31 2026" or "31 Dec 2026" or "Dec 31"
  const monthWordStart = t.match(/^([A-Za-z]+)\.?\s+(\d{1,2})(?:\s*,?\s*(\d{2,4}))?$/);
  if (monthWordStart) {
    const monthName = monthWordStart[1].toLowerCase().slice(0, 4).replace(/\.$/, '');
    const key = MONTH_MAP[monthName] ? monthName : monthName.slice(0, 3);
    const month = MONTH_MAP[key];
    if (month) {
      const day = Number.parseInt(monthWordStart[2], 10);
      const year = monthWordStart[3] ? normalizeYear(Number.parseInt(monthWordStart[3], 10)) : new Date().getFullYear();
      return formatISO(year, month, day);
    }
  }
  const monthWordEnd = t.match(/^(\d{1,2})\s+([A-Za-z]+)\.?(?:\s+(\d{2,4}))?$/);
  if (monthWordEnd) {
    const monthName = monthWordEnd[2].toLowerCase().slice(0, 4).replace(/\.$/, '');
    const key = MONTH_MAP[monthName] ? monthName : monthName.slice(0, 3);
    const month = MONTH_MAP[key];
    if (month) {
      const day = Number.parseInt(monthWordEnd[1], 10);
      const year = monthWordEnd[3] ? normalizeYear(Number.parseInt(monthWordEnd[3], 10)) : new Date().getFullYear();
      return formatISO(year, month, day);
    }
  }
  // 2026-12-31 or 2026/12/31
  const iso = t.match(/^(\d{4})[\/.-](\d{1,2})[\/.-](\d{1,2})$/);
  if (iso) return formatISO(+iso[1], +iso[2], +iso[3]);

  // Ambiguous d/m/y vs m/d/y: prefer locale heuristic (d/m/y for non-US formats)
  const slash = t.match(/^(\d{1,2})[\/.-](\d{1,2})[\/.-](\d{2,4})$/);
  if (slash) {
    const a = +slash[1], b = +slash[2], y = normalizeYear(+slash[3]);
    // If one number > 12, it must be the day.
    if (a > 12) return formatISO(y, b, a);
    if (b > 12) return formatISO(y, a, b);
    // Both <= 12: guess by locale. In non-US Englishes, d/m/y.
    const locale = Intl.DateTimeFormat().resolvedOptions().locale || 'en-US';
    const dayFirst = !/US$/.test(locale);
    return dayFirst ? formatISO(y, b, a) : formatISO(y, a, b);
  }
  return null;
}

function normalizeYear(y) {
  if (y >= 0 && y < 100) return 2000 + y;
  return y;
}
function formatISO(y, m, d) {
  if (!isFinite(y) || !isFinite(m) || !isFinite(d)) return null;
  if (m < 1 || m > 12 || d < 1 || d > 31) return null;
  return `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
}

function parseBillText(rawText) {
  const lines = rawText.split(/\n/).map(s => s.trim()).filter(Boolean);
  const lower = lines.map(l => l.toLowerCase());

  // amount: lines with keywords first, then fallback to largest
  let amountCents = null;
  outer: for (let i = 0; i < lines.length; i++) {
    for (const kw of AMOUNT_KEYWORDS) {
      if (lower[i].includes(kw)) {
        amountCents = parseAmount(lines[i]) ?? (i + 1 < lines.length ? parseAmount(lines[i + 1]) : null);
        if (amountCents !== null) break outer;
      }
    }
  }
  if (amountCents === null) {
    const all = lines.map(parseAmount).filter(n => n !== null);
    if (all.length) amountCents = Math.max(...all);
  }

  // due date
  let dueDate = null;
  outer2: for (let i = 0; i < lines.length; i++) {
    for (const kw of DUE_KEYWORDS) {
      if (lower[i].includes(kw)) {
        for (const line of [lines[i], lines[i + 1]].filter(Boolean)) {
          const matches = [...line.matchAll(DATE_RE)].map(m => parseDateToken(m[0])).filter(Boolean);
          if (matches.length) {
            dueDate = matches[0];
            break outer2;
          }
        }
      }
    }
  }
  if (!dueDate) {
    const today = todayISO();
    const horizon = addDays(today, -3);
    const all = lines.flatMap(l => [...l.matchAll(DATE_RE)].map(m => parseDateToken(m[0])).filter(Boolean));
    const future = all.filter(d => d >= horizon).sort();
    if (future.length) dueDate = future[0];
  }

  const title = lines.find(l => l.length >= 3 && l.length <= 40 && /[A-Za-z]/.test(l)) || null;
  return { amountCents, dueDate, title };
}

// ----------------------- OCR runner -----------------------
async function runOCR(file, onProgress) {
  const imageUrl = URL.createObjectURL(file);
  try {
    const { data } = await Tesseract.recognize(imageUrl, 'eng', {
      logger: (m) => {
        if (m.status === 'recognizing text' && onProgress) {
          onProgress(Math.round((m.progress ?? 0) * 100));
        }
      },
    });
    return data.text;
  } finally {
    URL.revokeObjectURL(imageUrl);
  }
}

async function fileToDataURL(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = reject;
    reader.readAsDataURL(file);
  });
}

// Shrink a data URL image to a max dimension to keep localStorage light.
async function shrinkDataUrl(dataUrl, maxDim = 1200, quality = 0.8) {
  return new Promise((resolve) => {
    const img = new Image();
    img.onload = () => {
      const scale = Math.min(1, maxDim / Math.max(img.width, img.height));
      const w = Math.round(img.width * scale);
      const h = Math.round(img.height * scale);
      const canvas = document.createElement('canvas');
      canvas.width = w;
      canvas.height = h;
      canvas.getContext('2d').drawImage(img, 0, 0, w, h);
      resolve(canvas.toDataURL('image/jpeg', quality));
    };
    img.onerror = () => resolve(dataUrl);
    img.src = dataUrl;
  });
}

// ----------------------- rendering -----------------------
const el = (sel) => document.querySelector(sel);
const els = (sel) => document.querySelectorAll(sel);

function render() {
  const summaryEl = el('#summary');
  const toolbarEl = el('#toolbar');
  const emptyEl = el('#empty-state');
  const listEl = el('#bill-list');

  if (!bills.length) {
    summaryEl.classList.add('hidden');
    toolbarEl.classList.add('hidden');
    emptyEl.classList.remove('hidden');
    listEl.innerHTML = '';
    return;
  }

  emptyEl.classList.add('hidden');
  summaryEl.classList.remove('hidden');
  toolbarEl.classList.remove('hidden');

  renderSummary(summaryEl);
  renderCategoryFilter();
  renderList(listEl);
}

function renderSummary(summaryEl) {
  const today = todayISO();
  const currentMonth = today.slice(0, 7);
  const inMonth = bills.filter(b => b.dueDate.slice(0, 7) === currentMonth);
  const due = inMonth.filter(b => !b.isPaid).reduce((s, b) => s + b.amountCents, 0);
  const paid = inMonth.filter(b => b.isPaid).reduce((s, b) => s + b.amountCents, 0);
  const overdue = bills.filter(b => !b.isPaid && b.dueDate < today).reduce((s, b) => s + b.amountCents, 0);
  const monthLabel = new Date().toLocaleDateString(undefined, { month: 'long', year: 'numeric' });

  summaryEl.innerHTML = `
    <div class="summary-label">${monthLabel}</div>
    <div class="summary-amount">${fmtCurrency(due)}</div>
    <div class="summary-sub">due this month</div>
    <div class="pills">
      <span class="pill pill-success"><span class="pill-dot"></span>Paid ${fmtCurrency(paid)}</span>
      ${overdue > 0 ? `<span class="pill pill-danger"><span class="pill-dot"></span>Overdue ${fmtCurrency(overdue)}</span>` : ''}
    </div>
  `;
}

let searchQuery = '';
let selectedCategory = null;

function renderCategoryFilter() {
  const container = el('#category-filter');
  const categories = [...new Set(bills.map(b => b.category).filter(Boolean))];
  if (!categories.length) { container.innerHTML = ''; return; }

  container.innerHTML = `
    <button class="chip ${selectedCategory === null ? 'selected' : ''}" data-cat="">All</button>
    ${categories.map(c => `<button class="chip ${selectedCategory === c ? 'selected' : ''}" data-cat="${escapeAttr(c)}">${escapeHtml(c)}</button>`).join('')}
  `;
  container.querySelectorAll('.chip').forEach(chip => {
    chip.onclick = () => {
      const v = chip.dataset.cat;
      selectedCategory = (v === '' || v === selectedCategory) ? null : v;
      render();
    };
  });
}

function renderList(listEl) {
  const today = todayISO();
  const q = searchQuery.trim().toLowerCase();

  const filtered = bills.filter(b => {
    const matchQ = !q || b.title.toLowerCase().includes(q) || (b.notes || '').toLowerCase().includes(q);
    const matchC = !selectedCategory || b.category === selectedCategory;
    return matchQ && matchC;
  });

  const unpaid = filtered.filter(b => !b.isPaid);
  const paid = filtered.filter(b => b.isPaid);
  const overdue = unpaid.filter(b => b.dueDate < today);
  const soon = unpaid.filter(b => b.dueDate >= today && daysBetween(today, b.dueDate) <= 7);
  const later = unpaid.filter(b => daysBetween(today, b.dueDate) > 7);

  const groups = [
    ['Overdue', overdue],
    ['Due soon', soon],
    ['Later', later],
    ['Paid', paid],
  ].filter(([_, group]) => group.length);

  listEl.innerHTML = groups.map(([label, group]) => `
    <div class="section-header">${label}</div>
    ${group.sort((a, b) => a.dueDate.localeCompare(b.dueDate)).map(renderBillRow).join('')}
  `).join('');

  listEl.querySelectorAll('[data-bill-id]').forEach(row => {
    const id = row.dataset.billId;
    row.addEventListener('click', (e) => {
      if (e.target.closest('.bill-actions')) return;
      openEdit(id);
    });
    const payBtn = row.querySelector('.bill-pay');
    const snoozeBtn = row.querySelector('.bill-snooze');
    const delBtn = row.querySelector('.bill-del');
    if (payBtn) payBtn.onclick = (e) => { e.stopPropagation(); markPaid(id); };
    if (snoozeBtn) snoozeBtn.onclick = (e) => { e.stopPropagation(); snooze(id, 1); };
    if (delBtn) delBtn.onclick = (e) => { e.stopPropagation(); deleteBill(id); };
  });
}

function renderBillRow(b) {
  const today = todayISO();
  const days = daysBetween(today, b.dueDate);
  const status = b.isPaid ? 'paid' : days < 0 ? 'overdue' : days <= 1 ? 'urgent' : days <= 7 ? 'soon' : 'later';

  const meta = b.isPaid
    ? 'Paid'
    : days < 0
      ? `Overdue by ${-days} day${days === -1 ? '' : 's'} · ${fmtDateShort(b.dueDate)}`
      : days === 0
        ? `Due today · ${fmtDateShort(b.dueDate)}`
        : days === 1
          ? `Due tomorrow · ${fmtDateShort(b.dueDate)}`
          : `In ${days} days · ${fmtDateShort(b.dueDate)}`;

  const metaFull = b.category ? `${meta} · ${escapeHtml(b.category)}` : escapeHtml(meta);
  const recurring = b.recurrence && b.recurrence !== 'none';

  return `
    <div class="bill" data-bill-id="${b.id}" data-status="${status}">
      <div class="bill-main">
        <div class="bill-title-row">
          <div class="bill-title">${escapeHtml(b.title)}</div>
          ${recurring ? `<span class="bill-recur" title="Repeats">${ICONS.repeat}</span>` : ''}
        </div>
        <div class="bill-meta">${metaFull}</div>
      </div>
      <div class="bill-side">
        <div class="bill-amount">${fmtCurrency(b.amountCents)}</div>
        <div class="bill-actions">
          ${b.isPaid ? '' : `<button class="icon-btn pay-btn bill-pay" title="Mark paid" aria-label="Mark paid">${ICONS.check}</button>`}
          ${b.isPaid ? '' : `<button class="icon-btn bill-snooze" title="Snooze 1 day" aria-label="Snooze">${ICONS.clock}</button>`}
          <button class="icon-btn del-btn bill-del" title="Delete" aria-label="Delete">${ICONS.trash}</button>
        </div>
      </div>
    </div>
  `;
}

function escapeHtml(s) {
  return String(s ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');
}
function escapeAttr(s) { return escapeHtml(s); }

// ----------------------- actions -----------------------
function upsertBill(bill) {
  const i = bills.findIndex(b => b.id === bill.id);
  if (i >= 0) bills[i] = bill;
  else bills.push(bill);
  persistBills();
  render();
}
function markPaid(id) {
  const i = bills.findIndex(b => b.id === id);
  if (i < 0) return;
  const prev = { ...bills[i] };
  bills[i].isPaid = true;
  if (bills[i].recurrence && bills[i].recurrence !== 'none') {
    const nextDue = advanceDate(bills[i].dueDate, bills[i].recurrence);
    bills.push({
      ...bills[i],
      id: uuid(),
      dueDate: nextDue,
      isPaid: false,
      imageDataUrl: null,
      createdAt: Date.now(),
    });
  }
  persistBills();
  render();
  showToast(`Marked paid: ${bills[i].title}`, 'Undo', () => {
    bills[i] = prev;
    // Remove the new recurrence copy if it was just added.
    if (prev.recurrence && prev.recurrence !== 'none') bills.pop();
    persistBills();
    render();
  });
}
function snooze(id, days) {
  const b = bills.find(b => b.id === id);
  if (!b) return;
  b.dueDate = addDays(b.dueDate, days);
  persistBills();
  render();
}
function deleteBill(id) {
  const b = bills.find(b => b.id === id);
  if (!b) return;
  const prev = b;
  bills = bills.filter(x => x.id !== id);
  persistBills();
  render();
  showToast(`Deleted: ${prev.title}`, 'Undo', () => {
    bills.push(prev);
    persistBills();
    render();
  });
}

// ----------------------- edit dialog -----------------------
let currentEditId = null;
let draft = null; // { imageDataUrl, parsed, rawText }

function openEdit(billId) {
  currentEditId = billId;
  const bill = billId ? bills.find(b => b.id === billId) : null;

  el('#edit-title').textContent = bill ? 'Edit bill' : 'New bill';
  el('#edit-delete').classList.toggle('hidden', !bill);
  el('#ocr-progress').classList.add('hidden');

  const img = el('#edit-image');
  const rawPanel = el('#raw-text-details');

  if (bill) {
    el('#field-title').value = bill.title;
    el('#field-amount').value = (bill.amountCents / 100).toFixed(2);
    el('#field-due').value = bill.dueDate;
    el('#field-category').value = bill.category || '';
    el('#field-recurrence').value = bill.recurrence || 'none';
    el('#field-notes').value = bill.notes || '';
    setReminderChips(bill.reminderDays || DEFAULT_REMINDER_DAYS);
    if (bill.imageDataUrl) { img.src = bill.imageDataUrl; img.classList.remove('hidden'); }
    else img.classList.add('hidden');
    rawPanel.classList.add('hidden');
  } else {
    // Clear or apply draft from scan
    el('#field-title').value = draft?.parsed?.title || '';
    el('#field-amount').value = draft?.parsed?.amountCents ? (draft.parsed.amountCents / 100).toFixed(2) : '';
    el('#field-due').value = draft?.parsed?.dueDate || '';
    el('#field-category').value = '';
    el('#field-recurrence').value = 'none';
    el('#field-notes').value = '';
    setReminderChips(DEFAULT_REMINDER_DAYS);
    if (draft?.imageDataUrl) { img.src = draft.imageDataUrl; img.classList.remove('hidden'); }
    else img.classList.add('hidden');
    if (draft?.rawText) {
      el('#raw-text').textContent = draft.rawText;
      rawPanel.classList.remove('hidden');
    } else {
      rawPanel.classList.add('hidden');
    }
  }

  refreshCategoryOptions();
  showDialog('#edit-dialog');
}

function setReminderChips(days) {
  const container = el('#field-reminders');
  container.innerHTML = ALL_REMINDER_DAYS.map(d => {
    const label = d === 0 ? 'On day' : d === 1 ? '1 day' : `${d} days`;
    const selected = days.includes(d);
    return `<button type="button" class="chip ${selected ? 'selected' : ''}" data-day="${d}">${label}</button>`;
  }).join('');
  container.querySelectorAll('.chip').forEach(chip => {
    chip.onclick = () => chip.classList.toggle('selected');
  });
}

function getReminderDaysFromChips() {
  return [...el('#field-reminders').querySelectorAll('.chip.selected')]
    .map(c => +c.dataset.day)
    .sort((a, b) => b - a);
}

function refreshCategoryOptions() {
  const select = el('#field-category');
  const current = select.value;
  const existing = [...new Set(bills.map(b => b.category).filter(Boolean))];
  const all = [...new Set([...DEFAULT_CATEGORIES, ...existing])];
  select.innerHTML = '<option value="">None</option>' +
    all.map(c => `<option value="${escapeAttr(c)}">${escapeHtml(c)}</option>`).join('');
  select.value = current;
}

function saveEdit() {
  const amount = parseFloat(el('#field-amount').value);
  const title = el('#field-title').value.trim();
  const dueDate = el('#field-due').value;
  if (!title || !isFinite(amount) || !dueDate) {
    showToast('Please fill in title, amount, and due date');
    return;
  }
  const base = currentEditId ? bills.find(b => b.id === currentEditId) : null;
  const bill = {
    id: currentEditId || uuid(),
    title,
    amountCents: Math.round(amount * 100),
    dueDate,
    imageDataUrl: base?.imageDataUrl ?? draft?.imageDataUrl ?? null,
    notes: el('#field-notes').value.trim(),
    category: el('#field-category').value || null,
    recurrence: el('#field-recurrence').value,
    reminderDays: getReminderDaysFromChips(),
    isPaid: base?.isPaid ?? false,
    createdAt: base?.createdAt ?? Date.now(),
  };
  upsertBill(bill);
  draft = null;
  currentEditId = null;
  hideDialog('#edit-dialog');
}

// ----------------------- scan flow -----------------------
async function handleScanFile(file) {
  hideDialog('#add-sheet');
  // Show dialog with progress first
  draft = null;
  currentEditId = null;
  openEdit(null);
  const progress = el('#ocr-progress');
  const progressBar = el('#ocr-progress-bar');
  progress.classList.remove('hidden');

  try {
    const rawDataUrl = await fileToDataURL(file);
    const imageDataUrl = await shrinkDataUrl(rawDataUrl);
    el('#edit-image').src = imageDataUrl;
    el('#edit-image').classList.remove('hidden');

    const rawText = await runOCR(file, (p) => {
      progressBar.value = p;
    });
    const parsed = parseBillText(rawText);

    draft = { imageDataUrl, parsed, rawText };
    // Apply fields
    if (parsed.title) el('#field-title').value = parsed.title;
    if (parsed.amountCents) el('#field-amount').value = (parsed.amountCents / 100).toFixed(2);
    if (parsed.dueDate) el('#field-due').value = parsed.dueDate;
    el('#raw-text').textContent = rawText;
    el('#raw-text-details').classList.remove('hidden');
  } catch (e) {
    console.error(e);
    showToast('Could not read image');
  } finally {
    progress.classList.add('hidden');
  }
}

// ----------------------- notifications -----------------------
function updateNotifStatus() {
  const status = el('#notif-status');
  if (!('Notification' in window)) {
    status.textContent = 'Not supported in this browser.';
    return;
  }
  const perm = Notification.permission;
  status.textContent = {
    granted: '✓ Reminders enabled. BillSnap will notify you when you open it (and, on Android, in the background if you install it to home screen).',
    denied: '✗ Notifications blocked. Enable them in your browser settings.',
    default: 'Not yet enabled.',
  }[perm] || '';
}

async function requestNotificationPermission() {
  if (!('Notification' in window)) return false;
  if (Notification.permission === 'granted') return true;
  if (Notification.permission === 'denied') return false;
  const result = await Notification.requestPermission();
  updateNotifStatus();
  updatePermissionCard();
  return result === 'granted';
}

function updatePermissionCard() {
  const card = el('#permission-card');
  if (!('Notification' in window) || Notification.permission !== 'default') {
    card.classList.add('hidden');
  } else {
    card.classList.remove('hidden');
  }
}

function notifyIfDue() {
  if (!('Notification' in window) || Notification.permission !== 'granted') return;
  const today = todayISO();
  let shown = 0;
  for (const b of bills) {
    if (b.isPaid) continue;
    const days = daysBetween(today, b.dueDate);
    const thresholds = b.reminderDays ?? DEFAULT_REMINDER_DAYS;
    const overdue = days < 0;
    if (!overdue && !thresholds.includes(days)) continue;

    const key = `${b.id}:${overdue ? 'overdue' : days}`;
    if (notified[key] === today) continue;

    const title = overdue
      ? `Overdue: ${b.title}`
      : days === 0 ? `Due today: ${b.title}`
      : days === 1 ? `Due tomorrow: ${b.title}`
      : `Due in ${days} days: ${b.title}`;
    const body = `${fmtCurrency(b.amountCents)} — due ${fmtDateShort(b.dueDate)}`;

    try {
      navigator.serviceWorker?.ready.then(reg => {
        reg.showNotification(title, {
          body,
          icon: 'icon.svg',
          badge: 'icon.svg',
          tag: `bill-${b.id}`,
          data: { billId: b.id },
        });
      }).catch(() => new Notification(title, { body }));
      notified[key] = today;
      shown++;
    } catch (_) {
      // noop
    }
  }
  if (shown) persistNotified();
}

// ----------------------- CSV export -----------------------
function exportCsv() {
  const esc = (s) => {
    const str = String(s ?? '');
    if (/[",\n]/.test(str)) return `"${str.replaceAll('"', '""')}"`;
    return str;
  };
  const rows = [
    'title,amount,due_date,category,recurrence,is_paid,reminder_days,notes',
    ...bills.map(b => [
      esc(b.title),
      (b.amountCents / 100).toFixed(2),
      b.dueDate,
      esc(b.category || ''),
      b.recurrence || 'none',
      b.isPaid ? 'yes' : 'no',
      esc((b.reminderDays || []).join('|')),
      esc(b.notes || ''),
    ].join(',')),
  ];
  const blob = new Blob([rows.join('\n')], { type: 'text/csv' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `billsnap_${todayISO()}.csv`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

// ----------------------- dialogs / toast -----------------------
function showDialog(sel) {
  const d = el(sel);
  d.classList.remove('hidden');
  d.setAttribute('aria-hidden', 'false');
}
function hideDialog(sel) {
  const d = el(sel);
  d.classList.add('hidden');
  d.setAttribute('aria-hidden', 'true');
}

let toastTimer = null;
function showToast(msg, actionLabel, onAction) {
  const t = el('#toast');
  t.innerHTML = '';
  const span = document.createElement('span');
  span.textContent = msg;
  t.appendChild(span);
  if (actionLabel) {
    const btn = document.createElement('button');
    btn.textContent = actionLabel;
    btn.onclick = () => { hideToast(); onAction?.(); };
    t.appendChild(btn);
  }
  t.classList.remove('hidden');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(hideToast, 4000);
}
function hideToast() {
  el('#toast').classList.add('hidden');
}

// ----------------------- PWA install -----------------------
let deferredInstall = null;
window.addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault();
  deferredInstall = e;
  el('#install-pwa').classList.remove('hidden');
});

// ----------------------- wire up -----------------------
function init() {
  refreshCategoryOptions();
  render();
  updateNotifStatus();
  updatePermissionCard();
  notifyIfDue();

  // Register SW
  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('sw.js').then(async (reg) => {
      // Try to register periodic sync (Chrome Android PWA only)
      if ('periodicSync' in reg) {
        try {
          const perm = await navigator.permissions.query({ name: 'periodic-background-sync' });
          if (perm.state === 'granted') {
            await reg.periodicSync.register('bill-check', { minInterval: 12 * 60 * 60 * 1000 });
          }
        } catch (_) {}
      }
    }).catch(console.warn);
  }

  // Top bar
  el('#settings-btn').onclick = () => showDialog('#settings-dialog');
  el('#export-btn').onclick = exportCsv;
  el('#export-btn-2').onclick = exportCsv;
  el('#enable-notifications').onclick = async () => {
    await requestNotificationPermission();
    notifyIfDue();
  };

  // FAB
  el('#add-btn').onclick = () => showDialog('#add-sheet');

  // Add sheet
  els('[data-dismiss]').forEach(e => {
    e.addEventListener('click', () => {
      const dialog = e.closest('.dialog, .sheet');
      if (dialog) {
        dialog.classList.add('hidden');
        dialog.setAttribute('aria-hidden', 'true');
      }
    });
  });
  el('#scan-input').addEventListener('change', (e) => {
    const file = e.target.files?.[0];
    if (file) handleScanFile(file);
    e.target.value = '';
  });
  el('#manual-option').onclick = () => {
    hideDialog('#add-sheet');
    draft = null;
    currentEditId = null;
    openEdit(null);
  };

  // Edit dialog
  el('#edit-back').onclick = () => {
    draft = null;
    currentEditId = null;
    hideDialog('#edit-dialog');
  };
  el('#edit-delete').onclick = () => {
    if (currentEditId) {
      deleteBill(currentEditId);
      draft = null;
      currentEditId = null;
      hideDialog('#edit-dialog');
    }
  };
  el('#edit-save').onclick = saveEdit;

  // Search
  el('#search').addEventListener('input', (e) => {
    searchQuery = e.target.value;
    renderList(el('#bill-list'));
  });

  // Settings
  el('#setting-time').value = settings.reminderTime;
  el('#setting-time').addEventListener('change', (e) => {
    settings.reminderTime = e.target.value;
    persistSettings();
    showToast('Reminder time saved');
  });
  el('#setting-currency').value = settings.currency || 'AUD';
  el('#setting-currency').addEventListener('change', (e) => {
    settings.currency = e.target.value;
    persistSettings();
    render();
    showToast(`Currency set to ${settings.currency}`);
  });
  el('#test-notification').onclick = async () => {
    const ok = await requestNotificationPermission();
    if (!ok) { showToast('Notifications not allowed'); return; }
    const reg = await navigator.serviceWorker?.ready.catch(() => null);
    const title = 'BillSnap test reminder';
    const body = 'This is what a bill reminder will look like.';
    if (reg) reg.showNotification(title, { body, icon: 'icon.svg' });
    else new Notification(title, { body });
  };
  el('#install-pwa').onclick = async () => {
    if (deferredInstall) {
      deferredInstall.prompt();
      deferredInstall = null;
      el('#install-pwa').classList.add('hidden');
    }
  };
  el('#clear-data').onclick = () => {
    if (confirm('Erase all bills? This cannot be undone.')) {
      bills = [];
      notified = {};
      persistBills();
      persistNotified();
      render();
      hideDialog('#settings-dialog');
      showToast('All bills erased');
    }
  };

  // Re-check when tab becomes visible
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') {
      notifyIfDue();
      render();
    }
  });
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', init);
} else {
  init();
}
