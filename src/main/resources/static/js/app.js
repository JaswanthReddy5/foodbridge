'use strict';

const $ = (sel) => document.querySelector(sel);
const state = { status: 'AVAILABLE', area: '', q: '', listings: [], claimId: null };

const CATEGORY_LABEL = { VEG: '🥗 Veg', NON_VEG: '🍗 Non-veg', BAKERY: '🥐 Bakery', FRUITS: '🍎 Fruits', DRY: '🌾 Dry rations' };
const STATUS_LABEL = { AVAILABLE: 'Available', CLAIMED: 'Claimed', PICKED_UP: 'Rescued', EXPIRED: 'Expired' };
const TYPE_LABEL = { RESTAURANT: 'Restaurant', HOSTEL: 'Hostel', EVENT: 'Event', HOUSEHOLD: 'Household', BAKERY: 'Bakery' };

// ---------- API helpers ----------
async function api(path, options = {}) {
  const res = await fetch(path, {
    headers: { 'Content-Type': 'application/json' },
    ...options,
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(body.error || `Request failed (${res.status})`);
  return body;
}

function escapeHtml(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

function toast(msg, isError = false) {
  const t = $('#toast');
  t.textContent = msg;
  t.classList.toggle('error', isError);
  t.classList.add('show');
  clearTimeout(toast._t);
  toast._t = setTimeout(() => t.classList.remove('show'), 3200);
}

function timeAgo(iso) {
  const mins = Math.round((Date.now() - new Date(iso)) / 60000);
  if (mins < 1) return 'just now';
  if (mins < 60) return `${mins} min ago`;
  const h = Math.round(mins / 60);
  return h < 24 ? `${h} h ago` : `${Math.round(h / 24)} d ago`;
}

function countdown(iso) {
  const ms = new Date(iso) - Date.now();
  if (ms <= 0) return { text: 'expired', urgent: true };
  const h = Math.floor(ms / 3600000);
  const m = Math.floor((ms % 3600000) / 60000);
  const s = Math.floor((ms % 60000) / 1000);
  return { text: h > 0 ? `${h}h ${m}m left` : `${m}m ${String(s).padStart(2, '0')}s left`, urgent: ms < 3600000 };
}

// ---------- Listings ----------
async function loadListings() {
  const params = new URLSearchParams();
  if (state.status) params.set('status', state.status);
  if (state.area) params.set('area', state.area);
  if (state.q) params.set('q', state.q);
  try {
    state.listings = await api(`/api/listings?${params}`);
    renderListings();
  } catch (e) {
    toast(e.message, true);
  }
}

function cardHtml(l) {
  const cd = l.status === 'AVAILABLE' ? countdown(l.expiresAt) : null;
  let foot;
  if (l.status === 'AVAILABLE') {
    foot = `<span class="timer ${cd.urgent ? 'urgent' : ''}" data-expires="${l.expiresAt}">${cd.text}</span>
            <button class="btn primary small" data-claim="${l.id}">Claim</button>`;
  } else if (l.status === 'CLAIMED') {
    foot = `<span class="meta">by <b>${escapeHtml(l.ngoName)}</b> · ${timeAgo(l.claimedAt)}</span>
            <button class="btn ghost small" data-pickup="${l.id}">Mark picked up</button>`;
  } else if (l.status === 'PICKED_UP') {
    foot = `<span class="meta">✅ rescued by <b>${escapeHtml(l.ngoName)}</b> · ${timeAgo(l.pickedUpAt)}</span>`;
  } else {
    foot = `<span class="meta">⌛ expired before anyone could claim it</span>`;
  }
  return `
    <article class="card ${cd && cd.urgent ? 'urgent' : ''}">
      <div class="card-top">
        <span class="cat">${CATEGORY_LABEL[l.category] || l.category}</span>
        <span class="badge ${l.status}">${STATUS_LABEL[l.status] || l.status}</span>
      </div>
      <h3>${escapeHtml(l.title)}</h3>
      <div class="meals">${l.meals} <small>meals</small></div>
      <div class="meta">🏪 ${escapeHtml(l.donorName)} · ${TYPE_LABEL[l.donorType] || l.donorType}</div>
      <div class="meta">📍 ${escapeHtml(l.area)} · posted ${timeAgo(l.createdAt)}</div>
      <div class="foot">${foot}</div>
    </article>`;
}

function renderListings() {
  $('#listings').innerHTML = state.listings.map(cardHtml).join('');
  $('#empty').hidden = state.listings.length > 0;
}

// Tick the countdowns every second without refetching.
setInterval(() => {
  document.querySelectorAll('.timer[data-expires]').forEach((el) => {
    const cd = countdown(el.dataset.expires);
    el.textContent = cd.text;
    el.classList.toggle('urgent', cd.urgent);
  });
}, 1000);

// ---------- Stats ----------
function animateNumber(el, to) {
  const from = Number(el.dataset.value || 0);
  el.dataset.value = to;
  const start = performance.now();
  const dur = 700;
  const step = (now) => {
    const p = Math.min(1, (now - start) / dur);
    const eased = 1 - Math.pow(1 - p, 3);
    el.textContent = Math.round(from + (to - from) * eased).toLocaleString('en-IN');
    if (p < 1) requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
}

async function loadStats() {
  try {
    const s = await api('/api/stats');
    document.querySelectorAll('#stats [data-key]').forEach((el) => animateNumber(el, s.totals[el.dataset.key] || 0));

    $('#leaderboard').innerHTML = s.leaderboard.length
      ? s.leaderboard.map((r) => `
          <li><span class="who">${escapeHtml(r.donorName)}<small>${TYPE_LABEL[r.donorType] || r.donorType} · ${r.listings} donation${r.listings > 1 ? 's' : ''}</small></span>
              <span class="num">${r.mealsDonated.toLocaleString('en-IN')} meals</span></li>`).join('')
      : '<li class="muted">No donations yet. Be the first!</li>';

    const max = Math.max(1, ...s.categories.map((c) => c.meals));
    $('#categories').innerHTML = s.categories.map((c) => `
      <div class="bar"><span>${CATEGORY_LABEL[c.category] || c.category}</span>
        <div class="track"><div class="fill" style="width:${(c.meals / max) * 100}%"></div></div>
        <span class="val">${c.meals}</span></div>`).join('') || '<p class="muted">No data yet.</p>';

    $('#areas').innerHTML = s.areas.map((a) => `
      <tr><td>${escapeHtml(a.area)}</td><td>${a.available}</td><td>${a.rescued}</td></tr>`).join('');

    // Keep the area filter and the donate form's suggestions in sync with real data.
    const areaSel = $('#area');
    const current = areaSel.value;
    areaSel.innerHTML = '<option value="">All areas</option>' +
      s.areas.map((a) => `<option ${a.area === current ? 'selected' : ''}>${escapeHtml(a.area)}</option>`).join('');
    $('#areaList').innerHTML = s.areas.map((a) => `<option value="${escapeHtml(a.area)}">`).join('');
  } catch (e) {
    toast(e.message, true);
  }
}

function refreshAll() {
  return Promise.all([loadListings(), loadStats()]);
}

// ---------- Filters ----------
document.querySelectorAll('.chip').forEach((chip) => {
  chip.addEventListener('click', () => {
    document.querySelectorAll('.chip').forEach((c) => c.classList.remove('active'));
    chip.classList.add('active');
    state.status = chip.dataset.status;
    loadListings();
  });
});
$('#area').addEventListener('change', (e) => { state.area = e.target.value; loadListings(); });
let searchTimer;
$('#q').addEventListener('input', (e) => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => { state.q = e.target.value; loadListings(); }, 250);
});
$('#filters').addEventListener('submit', (e) => e.preventDefault());

// ---------- Claim / pickup ----------
$('#listings').addEventListener('click', async (e) => {
  const claimBtn = e.target.closest('[data-claim]');
  const pickupBtn = e.target.closest('[data-pickup]');
  if (claimBtn) {
    const l = state.listings.find((x) => x.id === Number(claimBtn.dataset.claim));
    state.claimId = l.id;
    $('#claimWhat').textContent = `${l.meals} meals · ${l.title} · ${l.donorName}, ${l.area}`;
    $('#claimError').textContent = '';
    $('#claimDialog').showModal();
    $('#claimForm').ngoName.focus();
  }
  if (pickupBtn) {
    pickupBtn.disabled = true;
    try {
      await api(`/api/listings/${pickupBtn.dataset.pickup}/pickup`, { method: 'POST' });
      toast('🎉 Pickup confirmed. Meals rescued!');
      refreshAll();
    } catch (err) {
      toast(err.message, true);
      pickupBtn.disabled = false;
    }
  }
});

$('#claimForm').addEventListener('submit', async (e) => {
  if (e.submitter && e.submitter.value === 'cancel') return; // let the dialog close
  e.preventDefault();
  const form = e.target;
  if (!form.reportValidity()) return;
  const btn = $('#claimSubmit');
  btn.disabled = true;
  try {
    await api(`/api/listings/${state.claimId}/claim`, {
      method: 'POST',
      body: JSON.stringify({ ngoName: form.ngoName.value, phone: form.phone.value }),
    });
    $('#claimDialog').close();
    form.reset();
    toast('✅ Claimed! Please pick it up before the timer runs out.');
    refreshAll();
  } catch (err) {
    $('#claimError').textContent = err.message;
    refreshAll();
  } finally {
    btn.disabled = false;
  }
});

// ---------- Donate ----------
$('#donateForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  const form = e.target;
  $('#donateError').textContent = '';
  if (!form.reportValidity()) return;
  const data = Object.fromEntries(new FormData(form));
  data.meals = Number(data.meals);
  data.hoursValid = Number(data.hoursValid);
  const btn = form.querySelector('button[type=submit]');
  btn.disabled = true;
  try {
    const created = await api('/api/listings', { method: 'POST', body: JSON.stringify(data) });
    form.title.value = '';
    toast(`🍱 Posted! ${created.meals} meals are now visible to NGOs.`);
    // Show the new listing in the live feed.
    state.status = 'AVAILABLE';
    document.querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c.dataset.status === 'AVAILABLE'));
    await refreshAll();
    $('#feed').scrollIntoView();
  } catch (err) {
    $('#donateError').textContent = err.message;
  } finally {
    btn.disabled = false;
  }
});

// ---------- Boot ----------
refreshAll();
setInterval(() => { if (!document.hidden) refreshAll(); }, 15000);
