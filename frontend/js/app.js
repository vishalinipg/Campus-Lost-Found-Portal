(() => {
  'use strict';

  const isLocalAltPort = (window.location.hostname === 'localhost' || window.location.hostname === '127.0.0.1')
    && window.location.port && window.location.port !== '8095';
  const API_BASE = (window.location.protocol === 'file:' || isLocalAltPort)
    ? 'http://localhost:8095'
    : window.location.origin;
  const CAMPUS_CENTER = [12.8226, 80.0438];

  const CATEGORY_META = {
    ELECTRONICS: { label: 'Electronics', icon: 'ELEC' },
    ID_CARDS: { label: 'Student ID Cards', icon: 'ID' },
    DOCUMENTS: { label: 'Documents', icon: 'DOC' },
    KEYS: { label: 'Keys', icon: 'KEY' },
    WALLETS_BAGS: { label: 'Wallets & Bags', icon: 'BAG' },
    ACCESSORIES: { label: 'Accessories', icon: 'ACC' },
    BOOKS_NOTES: { label: 'Books & Notes', icon: 'BOOK' },
    CLOTHING: { label: 'Clothing', icon: 'WEAR' },
    OTHER: { label: 'Other', icon: 'ITEM' }
  };

  const state = {
    token: localStorage.getItem('clf_jwt') || '',
    me: JSON.parse(localStorage.getItem('clf_me') || 'null'),
    zones: [],
    departments: [],
    items: [],
    allItems: [],
    filters: { q: '', category: '', status: '', zone: '', custody: '', urgentOnly: false, sort: 'newest' },
    mapStatusFilter: '',
    authMode: 'login',
    selectedZone: '',
    pickedLat: CAMPUS_CENTER[0],
    pickedLng: CAMPUS_CENTER[1],
    activeClaimItemId: null,
    activeHandoverItemId: null,
    activeChatPartner: null,
    activeChatItemId: null,
    contacts: [],
    contactsLoaded: false,
    adminEmails: new Set(),
    claimPartnerEmails: new Set(),
    primaryAdmin: null,
    stompClient: null,
    reportMap: null,
    reportMarker: null,
    exploreMap: null,
    exploreLayer: null,
    userPinLayer: null,
    notifTimer: null
  };

  const $ = (id) => document.getElementById(id);
  const mediaUrl = (u) => {
    if (!u || typeof u !== 'string') return '';
    const t = u.trim();
    if (t.startsWith('/uploads/')) return `${API_BASE}${t}`;
    if (t.startsWith('https://') || t.startsWith('http://') || t.startsWith('blob:')) return t;
    return '';
  };

  async function withLock(btn, fn) {
    if (!btn || btn.disabled) return;
    btn.disabled = true;
    try {
      await fn();
    } finally {
      btn.disabled = false;
    }
  }
  const esc = (str) => String(str ?? '').replace(/[&<>"']/g, (m) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[m]));

  function timeAgo(iso) {
    if (!iso) return 'Just now';
    const diff = Math.max(0, Date.now() - new Date(iso).getTime());
    const mins = Math.floor(diff / 60000);
    if (mins < 1) return 'Just now';
    if (mins < 60) return `${mins}m ago`;
    const hrs = Math.floor(mins / 60);
    if (hrs < 24) return `${hrs}h ago`;
    return `${Math.floor(hrs / 24)}d ago`;
  }

  function haversineMeters(lat1, lon1, lat2, lon2) {
    const R = 6371000;
    const dLat = (lat2 - lat1) * Math.PI / 180;
    const dLon = (lon2 - lon1) * Math.PI / 180;
    const a = Math.sin(dLat / 2) ** 2 +
      Math.cos(lat1 * Math.PI / 180) * Math.cos(lat2 * Math.PI / 180) * Math.sin(dLon / 2) ** 2;
    return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  }

  function toast(message, type = 'info') {
    const stack = $('toastStack');
    const div = document.createElement('div');
    div.className = `toast ${type}`;
    div.textContent = message;
    stack.appendChild(div);
    if (typeof stack.showPopover === 'function') {
      try {
        if (stack.matches(':popover-open')) stack.hidePopover();
        stack.showPopover();
      } catch {}
    }
    setTimeout(() => {
      div.remove();
      if (!stack.children.length && typeof stack.hidePopover === 'function') {
        try { if (stack.matches(':popover-open')) stack.hidePopover(); } catch {}
      }
    }, 4800);
  }

  async function api(path, opts = {}) {
    const headers = Object.assign({}, opts.headers || {});
    if (!(opts.body instanceof FormData) && !headers['Content-Type']) {
      headers['Content-Type'] = 'application/json';
    }
    if (state.token) {
      headers['Authorization'] = `Bearer ${state.token}`;
    }
    const res = await fetch(`${API_BASE}${path}`, { ...opts, headers });
    const ct = res.headers.get('content-type') || '';
    const data = ct.includes('application/json') ? await res.json() : await res.text();
    if (!res.ok) {
      if (res.status === 401 && state.token && !opts.skipSessionClear) clearSession();
      throw new Error(data?.error || data?.message || `Request failed (${res.status})`);
    }
    return data;
  }

  function saveSession(token, user) {
    state.token = token;
    state.me = user;
    localStorage.setItem('clf_jwt', token);
    localStorage.setItem('clf_me', JSON.stringify(user));
    updateAuthUI();
    connectWebSocket();
    loadNotifications();
    loadConversations();
    loadChatContacts();
    if (state.notifTimer) clearInterval(state.notifTimer);
    state.notifTimer = setInterval(loadNotifications, 30000);
  }

  function isCurrentUserAdmin() {
    return String(state.me?.role || '').toUpperCase() === 'ADMIN';
  }

  function canChatDirectly(email) {
    if (!email) return false;
    if (isCurrentUserAdmin()) return true;
    const lower = String(email).toLowerCase();
    return state.adminEmails.has(lower) || state.claimPartnerEmails.has(lower);
  }

  function resetPasswordFields() {
    document.querySelectorAll('[data-toggle-pw]').forEach((btn) => {
      const target = $(btn.dataset.togglePw);
      if (target) target.type = 'password';
      btn.textContent = 'Show';
      btn.setAttribute('aria-pressed', 'false');
    });
    if ($('currPwd')) {
      $('currPwd').type = 'password';
      $('currPwd').value = '';
      $('currPwd').setAttribute('readonly', 'readonly');
      $('currPwd').removeAttribute('aria-invalid');
      $('currPwd').style.borderColor = '';
    }
    if ($('newPwd')) {
      $('newPwd').value = '';
      $('newPwd').removeAttribute('aria-invalid');
      $('newPwd').style.borderColor = '';
    }
    if ($('pwdSecurityAlert')) {
      $('pwdSecurityAlert').textContent = '';
      $('pwdSecurityAlert').classList.add('hidden');
    }
  }

  function validateStrongPassword(pwd, emailHint) {
    if (!pwd || pwd.length < 8 || pwd.length > 128) {
      return 'Password must be 8-128 characters and include uppercase, lowercase, a number, and a special character.';
    }
    if (/\s/.test(pwd)) {
      return 'Password cannot contain spaces or whitespace.';
    }
    if (!/[A-Z]/.test(pwd) || !/[a-z]/.test(pwd) || !/[0-9]/.test(pwd) || !/[^A-Za-z0-9]/.test(pwd)) {
      return 'Weak password: include at least 1 uppercase letter, 1 lowercase letter, 1 number, and 1 special character.';
    }
    const cleanEmail = String(emailHint || '').trim().toLowerCase();
    const netId = cleanEmail.includes('@') ? cleanEmail.split('@')[0] : cleanEmail;
    if (cleanEmail && (pwd.toLowerCase() === cleanEmail || (netId.length >= 4 && pwd.toLowerCase().includes(netId)))) {
      return 'Password cannot contain your campus email or NetID.';
    }
    return null;
  }

  function clearSession() {
    state.token = '';
    state.me = null;
    state.contacts = [];
    state.contactsLoaded = false;
    state.adminEmails = new Set();
    state.claimPartnerEmails = new Set();
    state.primaryAdmin = null;
    state.activeChatPartner = null;
    localStorage.removeItem('clf_jwt');
    localStorage.removeItem('clf_me');
    resetPasswordFields();
    if ($('loginPassword')) $('loginPassword').value = '';
    if ($('signupPassword')) $('signupPassword').value = '';
    if (state.notifTimer) {
      clearInterval(state.notifTimer);
      state.notifTimer = null;
    }
    if (state.stompClient) {
      try { state.stompClient.disconnect(); } catch {}
      state.stompClient = null;
    }
    updateAuthUI();
  }

  function updateAuthUI() {
    const loggedIn = !!(state.token && state.me);
    const isAdmin = loggedIn && String(state.me.role || '').toUpperCase() === 'ADMIN';

    $('guestActions').classList.toggle('hidden', loggedIn);
    $('userActions').classList.toggle('hidden', !loggedIn);
    document.querySelectorAll('.auth-only').forEach((el) => el.classList.toggle('hidden', !loggedIn));
    document.querySelectorAll('.admin-only').forEach((el) => el.classList.toggle('hidden', !isAdmin));

    if (loggedIn) {
      const display = state.me.name || state.me.netId || state.me.email;
      $('userDisplayName').textContent = display;
      $('userAvatar').textContent = display.trim().charAt(0).toUpperCase();
    }

    if ($('btnTabProfile')) {
      $('btnTabProfile').textContent = isAdmin ? 'Admin Profile' : 'Campus Profile';
    }
    if ($('activityViewTitle')) {
      $('activityViewTitle').textContent = isAdmin ? 'Administrator Activity & Profile' : 'My Activity & Profile';
    }
    if ($('profileIdentityTitle')) {
      $('profileIdentityTitle').textContent = isAdmin ? 'Administrator & Helpdesk Identity' : 'Campus Student Profile';
    }
    if ($('profNameLabel')) {
      $('profNameLabel').textContent = isAdmin ? 'Administrator / Desk Name' : 'Full Name';
    }
    if ($('profEmailLabel')) {
      $('profEmailLabel').textContent = isAdmin ? 'Official Admin Email' : 'Campus Email';
    }
    if ($('profRegNoField')) {
      $('profRegNoField').classList.toggle('hidden', isAdmin);
    }
    if ($('profDeptField')) {
      $('profDeptField').classList.toggle('hidden', isAdmin);
    }
    if ($('profHostelLabel')) {
      $('profHostelLabel').textContent = isAdmin ? 'Primary Office / Helpdesk' : 'Hostel / Block';
    }
    if ($('profHostel')) {
      $('profHostel').placeholder = isAdmin ? 'e.g. Academic Building Helpdesk' : 'e.g. Paari Hostel / Day Scholar';
    }
  }

  // ===== THEME =====
  function initTheme() {
    const saved = localStorage.getItem('campus_theme') || 'light';
    document.documentElement.setAttribute('data-theme', saved);
    $('btnThemeToggle').textContent = saved === 'dark' ? 'Light' : 'Dark';
  }
  $('btnThemeToggle').addEventListener('click', () => {
    const curr = document.documentElement.getAttribute('data-theme');
    const next = curr === 'dark' ? 'light' : 'dark';
    document.documentElement.setAttribute('data-theme', next);
    localStorage.setItem('campus_theme', next);
    $('btnThemeToggle').textContent = next === 'dark' ? 'Light' : 'Dark';
  });

  // ===== DIALOG HELPERS =====
  document.addEventListener('click', (e) => {
    const closeId = e.target.closest('[data-close]')?.getAttribute('data-close');
    if (closeId) $(closeId)?.close();

    const pwBtn = e.target.closest('[data-toggle-pw]');
    if (pwBtn) {
      const target = $(pwBtn.dataset.togglePw);
      if (target) {
        const show = target.type === 'password';
        target.type = show ? 'text' : 'password';
        pwBtn.textContent = show ? 'Hide' : 'Show';
        pwBtn.setAttribute('aria-pressed', String(show));
      }
    }
  });

  // ===== NAVIGATION =====
  const VIEW_HASHES = {
    landing: '#home',
    discover: '#discover',
    map: '#map',
    desks: '#desks',
    activity: '#activity',
    messages: '#messages'
  };

  function resolveViewFromHash() {
    const raw = (window.location.hash || '').replace(/^#/, '').toLowerCase();
    if (!raw) return null;
    if (raw === 'home' || raw === 'landing') return 'landing';
    if (['discover', 'map', 'desks', 'activity', 'messages'].includes(raw)) return raw;
    return null;
  }

  function switchView(name, updateHash = true) {
    if ((name === 'activity' || name === 'messages') && !state.token) {
      name = 'landing';
    }
    const views = {
      landing: $('viewLanding'),
      discover: $('viewDiscover'),
      map: $('viewMap'),
      desks: $('viewDesks'),
      activity: $('viewActivity'),
      messages: $('viewMessages')
    };
    Object.entries(views).forEach(([k, section]) => {
      if (section) section.classList.toggle('hidden', k !== name);
    });
    document.querySelectorAll('.nav-tab[data-nav]').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.nav === name);
    });
    $('btnGridView').classList.toggle('active', name === 'discover');
    $('btnMapSwitch').classList.toggle('active', name === 'map');

     if (updateHash && VIEW_HASHES[name] && window.location.hash !== VIEW_HASHES[name]) {
      window.history.pushState({ view: name }, '', VIEW_HASHES[name]);
    }

    if (name === 'map') initExploreMap();
    if (name === 'desks') loadDesksAndLeaderboard();
    if (name === 'activity' && state.token) loadActivity();
    if (name === 'messages' && state.token) {
      loadConversations();
      loadChatContacts();
    }
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  window.addEventListener('hashchange', () => {
    const v = resolveViewFromHash();
    switchView(v || (state.token ? 'discover' : 'landing'), false);
  });

  document.querySelectorAll('.nav-tab[data-nav]').forEach((btn) => {
    btn.addEventListener('click', () => switchView(btn.dataset.nav));
  });
  $('brandHome').addEventListener('click', () => switchView('landing'));
  $('heroOpenMap').addEventListener('click', () => switchView('map'));
  $('heroOpenDesks').addEventListener('click', () => switchView('desks'));
  $('btnMapSwitch').addEventListener('click', () => switchView('map'));
  $('btnGridView').addEventListener('click', () => switchView('discover'));
  $('lpExploreFeed')?.addEventListener('click', () => switchView('discover'));
  $('lpShowcaseFeedLink')?.addEventListener('click', () => switchView('discover'));
  $('lpViewAllBoard')?.addEventListener('click', () => switchView('discover'));
  $('lpOpenMap')?.addEventListener('click', () => switchView('map'));
  $('lpSearchForm')?.addEventListener('submit', (e) => {
    e.preventDefault();
    const q = $('lpSearchInput')?.value.trim() || '';
    state.filters.q = q;
    if ($('filterQuery')) $('filterQuery').value = q;
    switchView('discover');
    loadItems();
  });
  $('lpFooterDiscover')?.addEventListener('click', () => switchView('discover'));
  $('lpFooterMap')?.addEventListener('click', () => switchView('map'));
  $('lpFooterDesks')?.addEventListener('click', () => switchView('desks'));

  // ===== CAMPUS ZONES & DEPARTMENTS =====
  const POPULAR_ZONE_IDS = [
    'UB', 'TECH_PARK_1', 'TECH_PARK_2', 'CENTRAL_LIBRARY', 'JAVA_GREEN',
    'VENDHAR_SQUARE', 'CRC', 'BEL', 'TP_GANESAN', 'PAARI', 'ADHIYAMAN',
    'NELSON_MANDELA', 'SANNASI', 'KALPANA_CHAWLA', 'KOPPERUNDEVI', 'ARCH_GATE'
  ];

  function buildGroupedZoneOptions(zones, defaultLabel) {
    const groups = new Map();
    zones.forEach((z) => {
      const cat = z.category || 'Other';
      if (!groups.has(cat)) groups.set(cat, []);
      groups.get(cat).push(z);
    });
    let html = `<option value="">${esc(defaultLabel)}</option>`;
    groups.forEach((list, cat) => {
      html += `<optgroup label="${esc(cat)}">` +
        list.map((z) => `<option value="${esc(z.shortName)}">${esc(z.name)}</option>`).join('') +
        `</optgroup>`;
    });
    return html;
  }

  async function loadZones() {
    try {
      const data = await api('/api/campus/zones');
      state.zones = data.zones || [];
      state.departments = data.departments || [];

      const popular = state.zones.filter((z) => POPULAR_ZONE_IDS.includes(z.id));
      $('zoneStrip').innerHTML = `<button class="zone-chip active" data-zone="">All Zones</button>` +
        popular.map((z) => `<button class="zone-chip" data-zone="${esc(z.shortName)}">${esc(z.shortName)}</button>`).join('');

      if ($('lpZoneCount')) $('lpZoneCount').textContent = String(state.zones.length || 57);
      if ($('lpZoneStrip')) {
        $('lpZoneStrip').innerHTML = popular.slice(0, 14).map((z) =>
          `<button type="button" class="lp-zone-chip" data-lp-zone="${esc(z.shortName)}">${esc(z.shortName)}</button>`
        ).join('');
      }
      api('/api/campus/desks').then((desks) => {
        if ($('lpDeskCount') && Array.isArray(desks)) $('lpDeskCount').textContent = String(desks.length);
      }).catch(() => {});

      $('filterZone').innerHTML = buildGroupedZoneOptions(state.zones, 'All Blocks, Hostels & Shops');
      if ($('mapZoneFallback')) {
        $('mapZoneFallback').innerHTML = buildGroupedZoneOptions(state.zones, 'Or choose current block...');
      }
      $('itemZoneSelect').innerHTML = buildGroupedZoneOptions(state.zones, 'Select block, hostel, food court, or gate...');
      $('watchZone').innerHTML = buildGroupedZoneOptions(state.zones, 'Any Campus Zone');

      $('reportZonePicker').innerHTML = popular.slice(0, 12).map((z) =>
        `<button type="button" class="zone-pick-btn" data-zone-id="${esc(z.id)}">${esc(z.shortName)}</button>`
      ).join('');

      const deptOpts = `<option value="">Select Department</option>` +
        state.departments.map((d) => `<option value="${esc(d)}">${esc(d)}</option>`).join('');
      $('signupDept').innerHTML = deptOpts;
      $('profDept').innerHTML = deptOpts;
    } catch (err) {
      console.error('Failed to load zones:', err);
    }
  }

  $('zoneStrip').addEventListener('click', (e) => {
    const chip = e.target.closest('.zone-chip');
    if (!chip) return;
    document.querySelectorAll('.zone-chip').forEach((c) => c.classList.remove('active'));
    chip.classList.add('active');
    state.filters.zone = chip.dataset.zone || '';
    $('filterZone').value = state.filters.zone;
    loadItems();
  });

  $('lpZoneStrip')?.addEventListener('click', (e) => {
    const chip = e.target.closest('[data-lp-zone]');
    if (!chip) return;
    const zone = chip.dataset.lpZone || '';
    state.filters.zone = zone;
    $('filterZone').value = zone;
    document.querySelectorAll('.zone-chip').forEach((c) => {
      c.classList.toggle('active', (c.dataset.zone || '') === zone);
    });
    switchView('discover');
    loadItems();
  });

  $('lpRecentFeed')?.addEventListener('click', (e) => {
    const row = e.target.closest('[data-lp-item-id]');
    if (row) inspectItem(row.dataset.lpItemId);
  });

  $('lpPhotoGrid')?.addEventListener('click', (e) => {
    const card = e.target.closest('[data-lp-item-id]');
    if (card) inspectItem(card.dataset.lpItemId);
  });

  $('filterZone').addEventListener('change', (e) => {
    state.filters.zone = e.target.value;
    document.querySelectorAll('.zone-chip').forEach((c) => {
      c.classList.toggle('active', (c.dataset.zone || '') === state.filters.zone);
    });
    loadItems();
  });

  // ===== STATS & ITEMS FEED =====
  async function loadStats() {
    try {
      const s = await api('/api/items/stats');
      $('statLost').textContent = s.lost ?? 0;
      $('statFound').textContent = s.found ?? 0;
      $('statReunited').textContent = s.reunited ?? 0;
      $('statRate').textContent = `${s.recoveryRate ?? 0}%`;
      if ($('lpStatLost')) $('lpStatLost').textContent = s.lost ?? 0;
      if ($('lpStatFound')) $('lpStatFound').textContent = s.found ?? 0;
      if ($('lpStatReunited')) $('lpStatReunited').textContent = s.reunited ?? 0;
      if ($('lpStatRate')) $('lpStatRate').textContent = `${s.recoveryRate ?? 0}%`;
    } catch {}
  }

  function renderLandingShowcase(items) {
    const box = $('lpRecentFeed');
    const photoGrid = $('lpPhotoGrid');
    const all = items || [];

    if (box) {
      const recent = all.slice(0, 4);
      if (!recent.length) {
        box.innerHTML = `<div class="lp-recent-empty">No reports yet. Be the first to post a sighting.</div>`;
      } else {
        box.innerHTML = recent.map((item) => {
          const cat = CATEGORY_META[item.category] || CATEGORY_META.OTHER;
          const loc = item.campusZone || item.location || 'Main Campus';
          const thumb = item.imageUrl
            ? `<img class="lp-recent-thumb" src="${esc(mediaUrl(item.imageUrl))}" alt="${esc(item.title)}" loading="lazy" />`
            : `<div class="lp-recent-icon">${esc(cat.icon)}</div>`;
          return `
            <button type="button" class="lp-recent-row" data-lp-item-id="${item.id}">
              <div class="lp-recent-main">
                ${thumb}
                <div class="lp-recent-text">
                  <strong>${esc(item.title)}</strong>
                  <span>${esc(loc)} · ${timeAgo(item.createdAt)}</span>
                </div>
              </div>
              <span class="lp-recent-pill ${esc(item.status)}">${esc(item.status)}</span>
            </button>
          `;
        }).join('');
      }
    }

    if (photoGrid) {
      const featured = all.slice(0, 6);
      if (!featured.length) {
        photoGrid.innerHTML = `<div class="lp-recent-empty">No campus reports filed yet.</div>`;
      } else {
        photoGrid.innerHTML = featured.map((item) => {
          const cat = CATEGORY_META[item.category] || CATEGORY_META.OTHER;
          const media = item.imageUrl
            ? `<img src="${esc(mediaUrl(item.imageUrl))}" alt="${esc(item.title)}" loading="lazy" />`
            : `<div class="card-placeholder"><span class="emoji">${esc(cat.icon)}</span><span>${esc(cat.label)}</span></div>`;
          return `
            <button type="button" class="lp-photo-card" data-lp-item-id="${item.id}">
              <div class="lp-photo-media">
                ${media}
                <span class="lp-photo-badge ${esc(item.status)}">${esc(item.status)}</span>
              </div>
              <div class="lp-photo-body">
                <div class="lp-photo-meta">
                  <span>${esc(cat.label)}</span>
                  <span>${timeAgo(item.createdAt)}</span>
                </div>
                <h4 class="lp-photo-title">${esc(item.title)}</h4>
                <div class="lp-photo-loc">${esc(item.campusZone || item.location || 'Main Campus')}</div>
              </div>
            </button>
          `;
        }).join('');
      }
    }
  }

  async function loadItems() {
    const params = new URLSearchParams();
    if (state.filters.q) params.set('q', state.filters.q);
    if (state.filters.category) params.set('category', state.filters.category);
    if (state.filters.status) params.set('status', state.filters.status);
    if (state.filters.zone) params.set('zone', state.filters.zone);
    if (state.filters.custody) params.set('custody', state.filters.custody);
    if (state.filters.urgentOnly) params.set('urgentOnly', 'true');
    if (state.filters.sort) params.set('sort', state.filters.sort);

    try {
      const query = params.toString();
      state.items = await api(`/api/items${query ? '?' + query : ''}`);
      renderItemsGrid(state.items, $('itemsGrid'));
      const isDefaultFeed = !state.filters.q && !state.filters.category && !state.filters.status
        && !state.filters.zone && !state.filters.custody && !state.filters.urgentOnly;
      if (isDefaultFeed) {
        state.allItems = state.items.slice();
        renderLandingShowcase(state.items);
      }
      loadStats();
      if (!$('viewMap').classList.contains('hidden')) {
        renderMapMarkers();
      }
    } catch (err) {
      $('itemsGrid').innerHTML = `<div class="empty-state"><div class="big-icon">!</div><p>${esc(err.message)}</p></div>`;
    }
  }

  function renderItemsGrid(list, container, isMyItems = false) {
    if (!list || list.length === 0) {
      container.innerHTML = `
        <div class="empty-state">
          <div class="big-icon">—</div>
          <h3>No matching items found</h3>
          <p>Try clearing filters or report a new lost/found item on campus.</p>
        </div>`;
      return;
    }

    container.innerHTML = list.map((item) => {
      const cat = CATEGORY_META[item.category] || CATEGORY_META.OTHER;
      const media = item.imageUrl
        ? `<img src="${esc(mediaUrl(item.imageUrl))}" alt="${esc(item.title)}" loading="lazy" />`
        : `<div class="card-placeholder"><span class="emoji">${esc(cat.icon)}</span><span>${esc(cat.label)}</span></div>`;

      const posterName = item.user?.name || item.user?.email || 'Campus Member';
      const netId = item.user?.netId ? `@${item.user.netId}` : '';
      const atDesk = item.custodyStatus === 'DEPOSITED_AT_DESK';

      let footerAction = `<button class="btn sm" data-inspect="${item.id}">View Details</button>`;
      if (isMyItems) {
        footerAction = `
          <div style="display:flex;gap:6px;flex-wrap:wrap;">
            <button class="btn sm" data-edit="${item.id}">Edit</button>
            ${item.status === 'FOUND' || item.status === 'LOST' ? `<button class="btn sm" data-owner-claims="${item.id}">Claims</button>` : ''}
            ${item.status === 'CLAIMED' ? `<button class="btn sm success" data-verify-handover="${item.id}">Verify Code</button>` : ''}
            <button class="btn sm danger" data-del="${item.id}">Delete</button>
          </div>`;
      } else if (state.token && state.me?.email?.toLowerCase() !== item.user?.email?.toLowerCase()) {
        if (item.status === 'FOUND' || item.status === 'LOST') {
          footerAction = `<button class="btn sm primary" data-inspect="${item.id}">${item.status === 'FOUND' ? 'Claim Item' : 'I Found This'}</button>`;
        }
      }

      return `
        <article class="item-card" data-inspect="${item.id}">
          <div class="card-media">
            ${media}
            <span class="status-badge ${esc(item.status)}">${esc(item.status)}</span>
            ${item.urgent ? `<span class="urgent-pill">Urgent</span>` : ''}
            ${item.campusZone ? `<span class="zone-tag">${esc(item.campusZone)}</span>` : ''}
          </div>
          <div class="card-body">
            <div class="card-meta-row">
              <span class="cat-chip">${esc(cat.label)}</span>
              <span>${timeAgo(item.createdAt)}</span>
            </div>
            <h3 class="card-title">${esc(item.title)}</h3>
            <p class="card-desc">${esc(item.description || 'No description provided.')}</p>
            <div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center;">
              <span class="custody-pill ${atDesk ? 'desk' : ''}">
                ${atDesk ? 'At Helpdesk' : item.status === 'RETURNED' ? 'Returned' : 'With Poster'}
              </span>
              ${item.viewCount ? `<span class="custody-pill">${item.viewCount} ${Number(item.viewCount) === 1 ? 'view' : 'views'}</span>` : ''}
            </div>
            <div class="card-location">${esc(item.location || 'Main Campus')}</div>
          </div>
          <div class="card-footer">
            <div class="poster-mini">
              <span>${esc(posterName)} ${esc(netId)}</span>
            </div>
            ${footerAction}
          </div>
        </article>`;
    }).join('');
  }

  // Filter Events
  let searchTimer = null;
  $('filterQuery').addEventListener('input', (e) => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      state.filters.q = e.target.value.trim();
      loadItems();
    }, 220);
  });

  $('filterCategory').addEventListener('change', (e) => {
    state.filters.category = e.target.value;
    loadItems();
  });

  $('filterSort').addEventListener('change', (e) => {
    state.filters.sort = e.target.value;
    loadItems();
  });

  $('btnToggleUrgent').addEventListener('click', () => {
    state.filters.urgentOnly = !state.filters.urgentOnly;
    $('btnToggleUrgent').classList.toggle('primary', state.filters.urgentOnly);
    loadItems();
  });

  $('btnToggleAtDesk').addEventListener('click', () => {
    state.filters.custody = state.filters.custody === 'DEPOSITED_AT_DESK' ? '' : 'DEPOSITED_AT_DESK';
    $('btnToggleAtDesk').classList.toggle('primary', state.filters.custody === 'DEPOSITED_AT_DESK');
    loadItems();
  });

  $('statusPills').addEventListener('click', (e) => {
    const pill = e.target.closest('.status-pill');
    if (!pill) return;
    document.querySelectorAll('.status-pill').forEach((p) => p.classList.remove('active'));
    pill.classList.add('active');
    state.filters.status = pill.dataset.status || '';
    loadItems();
  });

  $('btnResetFilters').addEventListener('click', () => {
    state.filters = { q: '', category: '', status: '', zone: '', custody: '', urgentOnly: false, sort: 'newest' };
    $('filterQuery').value = '';
    $('filterCategory').value = '';
    $('filterZone').value = '';
    $('filterSort').value = 'newest';
    $('btnToggleUrgent').classList.remove('primary');
    $('btnToggleAtDesk').classList.remove('primary');
    document.querySelectorAll('.status-pill').forEach((p, idx) => p.classList.toggle('active', idx === 0));
    document.querySelectorAll('.zone-chip').forEach((c, idx) => c.classList.toggle('active', idx === 0));
    loadItems();
  });

  // ===== AUTH FLOW =====
  function setAuthAlert(message = '', type = 'error') {
    const box = $('authAlert');
    if (!box) return;
    if (!message) {
      box.textContent = '';
      box.className = 'modal-alert hidden';
      return;
    }
    box.textContent = message;
    box.className = `modal-alert ${type === 'info' ? 'info' : ''}`.trim();
  }

  function setAuthMode(mode) {
    state.authMode = mode;
    const isLogin = mode === 'login';
    const isSignup = mode === 'signup';
    const isForgot = mode === 'forgot';
    const isReset = mode === 'reset';

    $('tabLoginMode').classList.toggle('active', isLogin || isForgot || isReset);
    $('tabSignupMode').classList.toggle('active', isSignup);
    $('authLoginForm').classList.toggle('hidden', !isLogin);
    $('authSignupForm').classList.toggle('hidden', !isSignup);
    $('authForgotForm').classList.toggle('hidden', !isForgot);
    $('authResetForm').classList.toggle('hidden', !isReset);

    const titles = {
      login: 'Sign In to Campus Lost & Found',
      signup: 'Create Campus Account',
      forgot: 'Reset Campus Password',
      reset: 'Choose a New Password'
    };
    const btnLabels = {
      login: 'Sign In',
      signup: 'Create Account',
      forgot: 'Send Reset Link',
      reset: 'Update Password'
    };
    $('authModalTitle').textContent = titles[mode] || titles.login;
    $('btnAuthSubmit').textContent = btnLabels[mode] || btnLabels.login;
    setAuthAlert('');
    resetPasswordFields();
  }

  $('btnOpenLogin').addEventListener('click', () => {
    setAuthMode('login');
    $('dlgAuth').showModal();
    setTimeout(() => $('loginEmail')?.focus(), 40);
  });
  $('btnOpenSignup').addEventListener('click', () => {
    setAuthMode('signup');
    $('dlgAuth').showModal();
    setTimeout(() => $('signupName')?.focus(), 40);
  });
  $('tabLoginMode').addEventListener('click', () => setAuthMode('login'));
  $('tabSignupMode').addEventListener('click', () => setAuthMode('signup'));
  $('btnForgotPassword').addEventListener('click', () => {
    $('forgotIdentifier').value = $('loginEmail').value.trim();
    setAuthMode('forgot');
    setTimeout(() => $('forgotIdentifier')?.focus(), 40);
  });
  $('btnBackToLoginFromForgot').addEventListener('click', () => setAuthMode('login'));
  $('btnHaveResetToken').addEventListener('click', () => {
    setAuthMode('reset');
    setTimeout(() => $('resetTokenInput')?.focus(), 40);
  });
  $('btnBackToLoginFromReset').addEventListener('click', () => setAuthMode('login'));

  async function handleAuthSubmit() {
    const submitBtn = $('btnAuthSubmit');
    setAuthAlert('');
    try {
      if (state.authMode === 'login') {
        const email = $('loginEmail').value.trim();
        const password = $('loginPassword').value;
        if (!email || !password) {
          throw new Error('Please enter both your campus email / NetID and password.');
        }
        submitBtn.textContent = 'Signing in...';
        const data = await api('/api/auth/login', {
          method: 'POST',
          body: JSON.stringify({ email, password })
        });
        saveSession(data.token, data.user);
        $('loginPassword').value = '';
        $('dlgAuth').close();
        if (!$('viewLanding').classList.contains('hidden')) switchView('discover');
        toast(`Welcome back, ${data.user.name}!`, 'success');
        loadItems();
      } else if (state.authMode === 'signup') {
        const payload = {
          name: $('signupName').value.trim(),
          registerNumber: $('signupRegNo').value.trim(),
          email: $('signupEmail').value.trim(),
          department: $('signupDept').value,
          hostelOrBlock: $('signupHostel').value.trim(),
          password: $('signupPassword').value
        };
        if (!payload.name || !payload.email) {
          throw new Error('Full name, valid campus email, and a strong password are required.');
        }
        const strongErr = validateStrongPassword(payload.password, payload.email);
        if (strongErr) {
          throw new Error(strongErr);
        }
        submitBtn.textContent = 'Creating account...';
        const data = await api('/api/auth/signup', {
          method: 'POST',
          body: JSON.stringify(payload)
        });
        saveSession(data.token, data.user);
        $('signupPassword').value = '';
        $('dlgAuth').close();
        if (!$('viewLanding').classList.contains('hidden')) switchView('discover');
        toast('Account created! Welcome to Campus Lost & Found.', 'success');
        loadItems();
      } else if (state.authMode === 'forgot') {
        const email = $('forgotIdentifier').value.trim();
        if (!email) {
          throw new Error('Please enter your campus email or NetID.');
        }
        submitBtn.textContent = 'Sending...';
        const res = await api('/api/auth/forgot-password', {
          method: 'POST',
          body: JSON.stringify({ email })
        });
        setAuthAlert(res.message || 'Check your campus inbox for reset instructions.', 'info');
        toast('Password reset request processed.', 'info');
      } else if (state.authMode === 'reset') {
        const token = $('resetTokenInput').value.trim();
        const newPassword = $('resetNewPassword').value;
        const confirmPassword = $('resetConfirmPassword').value;
        if (!token) {
          throw new Error('Valid reset token and a strong new password are required.');
        }
        const strongErr = validateStrongPassword(newPassword);
        if (strongErr) {
          throw new Error(strongErr);
        }
        if (newPassword !== confirmPassword) {
          throw new Error('New passwords do not match.');
        }
        submitBtn.textContent = 'Updating...';
        const res = await api('/api/auth/reset-password', {
          method: 'POST',
          body: JSON.stringify({ token, newPassword })
        });
        $('resetTokenInput').value = '';
        $('resetNewPassword').value = '';
        $('resetConfirmPassword').value = '';
        setAuthMode('login');
        setAuthAlert(res.message || 'Password updated. Sign in with your new password.', 'info');
        toast('Password reset successfully!', 'success');
      }
    } catch (err) {
      setAuthAlert(err.message, 'error');
      toast(err.message, 'error');
    } finally {
      const resetLabels = { login: 'Sign In', signup: 'Create Account', forgot: 'Send Reset Link', reset: 'Update Password' };
      submitBtn.textContent = resetLabels[state.authMode] || 'Sign In';
    }
  }

  $('authForm').addEventListener('submit', (e) => {
    e.preventDefault();
    withLock($('btnAuthSubmit'), handleAuthSubmit);
  });

  $('btnLogout').addEventListener('click', () => {
    clearSession();
    switchView('discover');
    toast('Signed out.', 'info');
    loadItems();
  });

  // ===== REPORT / EDIT ITEM =====
  function openReportModal(defaultStatus = 'LOST', existingItem = null) {
    if (!state.token) {
      setAuthMode('login');
      $('dlgAuth').showModal();
      toast('Please sign in with your campus ID to report an item.', 'info');
      return;
    }

    $('editItemId').value = existingItem ? existingItem.id : '';
    $('itemModalTitle').textContent = existingItem ? 'Edit Reported Item' : 'Report Lost or Found Item';
    $('btnSaveItem').textContent = existingItem ? 'Save Changes' : 'Publish Report';
    $('itemStatus').value = existingItem ? existingItem.status : defaultStatus;
    $('itemCategory').value = existingItem ? existingItem.category : 'ELECTRONICS';
    $('itemTitle').value = existingItem ? existingItem.title : '';
    $('itemDesc').value = existingItem ? (existingItem.description || '') : '';
    $('itemLocation').value = existingItem ? (existingItem.location || '') : '';
    $('itemCustody').value = existingItem?.custodyStatus || 'WITH_FINDER';
    $('itemHandover').value = existingItem ? (existingItem.handoverSpot || '') : '';
    $('itemHint').value = existingItem ? (existingItem.verificationHint || '') : '';
    $('itemBounty').value = existingItem ? (existingItem.bountyNote || '') : '';
    $('itemUrgent').checked = !!existingItem?.urgent;
    $('itemDate').value = existingItem?.incidentDate || new Date().toISOString().slice(0, 10);
    $('itemImageFile').value = '';
    $('itemImagePreview').innerHTML = existingItem?.imageUrl
      ? `<img src="${esc(mediaUrl(existingItem.imageUrl))}" style="max-height:150px;border-radius:10px;margin-top:8px;" />`
      : '';

    state.selectedZone = existingItem?.campusZone || '';
    $('itemZoneSelect').value = state.selectedZone;
    state.pickedLat = existingItem?.latitude || CAMPUS_CENTER[0];
    state.pickedLng = existingItem?.longitude || CAMPUS_CENTER[1];

    document.querySelectorAll('.zone-pick-btn').forEach((btn) => {
      const z = state.zones.find((x) => x.id === btn.dataset.zoneId);
      btn.classList.toggle('active', z && z.shortName === state.selectedZone);
    });

    $('dlgItem').showModal();
    setTimeout(() => initReportMap(state.pickedLat, state.pickedLng), 150);
  }

  $('btnOpenReport').addEventListener('click', () => openReportModal('LOST'));
  $('heroReportLost').addEventListener('click', () => openReportModal('LOST'));
  $('heroReportFound').addEventListener('click', () => openReportModal('FOUND'));
  $('lpReportLost')?.addEventListener('click', () => openReportModal('LOST'));
  $('lpReportFound')?.addEventListener('click', () => openReportModal('FOUND'));
  $('btnActivityAdd').addEventListener('click', () => openReportModal('LOST'));

  function applyZoneSelection(z) {
    if (!z) return;
    document.querySelectorAll('.zone-pick-btn').forEach((b) => {
      b.classList.toggle('active', b.dataset.zoneId === z.id);
    });
    $('itemZoneSelect').value = z.shortName;
    state.selectedZone = z.shortName;
    state.pickedLat = z.lat;
    state.pickedLng = z.lng;
    if (!$('itemLocation').value.trim()) {
      $('itemLocation').value = z.name;
    }
    if ($('itemStatus').value === 'FOUND' && !$('itemHandover').value.trim()) {
      $('itemHandover').value = z.handoverDesk;
    }
    if (state.reportMap && state.reportMarker) {
      state.reportMap.setView([z.lat, z.lng], 17);
      state.reportMarker.setLatLng([z.lat, z.lng]);
    }
  }

  $('reportZonePicker').addEventListener('click', (e) => {
    const btn = e.target.closest('.zone-pick-btn');
    if (!btn) return;
    const z = state.zones.find((x) => x.id === btn.dataset.zoneId);
    applyZoneSelection(z);
  });

  $('itemZoneSelect').addEventListener('change', (e) => {
    const val = e.target.value;
    if (!val) {
      state.selectedZone = '';
      document.querySelectorAll('.zone-pick-btn').forEach((b) => b.classList.remove('active'));
      return;
    }
    const z = state.zones.find((x) => x.shortName === val);
    applyZoneSelection(z);
  });

  function initReportMap(lat, lng) {
    if (typeof L === 'undefined') return;
    if (!state.reportMap) {
      state.reportMap = L.map('reportMapContainer').setView([lat, lng], 16);
      L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
        attribution: '&copy; OpenStreetMap'
      }).addTo(state.reportMap);
      state.reportMarker = L.marker([lat, lng], { draggable: true }).addTo(state.reportMap);

      state.reportMap.on('click', (e) => {
        state.pickedLat = e.latlng.lat;
        state.pickedLng = e.latlng.lng;
        state.reportMarker.setLatLng([state.pickedLat, state.pickedLng]);
      });
      state.reportMarker.on('dragend', () => {
        const pos = state.reportMarker.getLatLng();
        state.pickedLat = pos.lat;
        state.pickedLng = pos.lng;
      });
    } else {
      state.reportMap.invalidateSize();
      state.reportMap.setView([lat, lng], 16);
      state.reportMarker.setLatLng([lat, lng]);
    }
  }

  $('itemImageFile').addEventListener('change', (e) => {
    const file = e.target.files[0];
    $('itemImagePreview').innerHTML = '';
    if (file) {
      const url = URL.createObjectURL(file);
      $('itemImagePreview').innerHTML = `<img src="${url}" style="max-height:150px;border-radius:10px;margin-top:8px;" />`;
    }
  });

  async function uploadImageIfSelected(fileInputId) {
    const file = $(fileInputId).files[0];
    if (!file) return null;
    const fd = new FormData();
    fd.append('file', file);
    const data = await api('/api/upload/image', { method: 'POST', body: fd });
    return data.url;
  }

  $('btnSaveItem').addEventListener('click', () => withLock($('btnSaveItem'), async () => {
    try {
      const uploadedUrl = await uploadImageIfSelected('itemImageFile');
      const editId = $('editItemId').value;
      const payload = {
        title: $('itemTitle').value.trim(),
        description: $('itemDesc').value.trim(),
        category: $('itemCategory').value,
        status: $('itemStatus').value,
        campusZone: state.selectedZone || null,
        location: $('itemLocation').value.trim(),
        custodyStatus: $('itemCustody').value,
        handoverSpot: $('itemHandover').value.trim(),
        verificationHint: $('itemHint').value.trim(),
        bountyNote: $('itemBounty').value.trim(),
        urgent: $('itemUrgent').checked,
        incidentDate: $('itemDate').value || null,
        latitude: state.pickedLat,
        longitude: state.pickedLng
      };
      if (uploadedUrl) payload.imageUrl = uploadedUrl;

      if (!payload.title) {
        toast('Please enter an item title.', 'error');
        return;
      }

      if (editId) {
        await api(`/api/items/${editId}`, { method: 'PUT', body: JSON.stringify(payload) });
        toast('Report updated!', 'success');
      } else {
        await api('/api/items', { method: 'POST', body: JSON.stringify(payload) });
        toast('Report published! Smart-match & watchlist notifications triggered.', 'success');
      }
      $('dlgItem').close();
      loadItems();
      if (!$('viewActivity').classList.contains('hidden')) loadActivity();
    } catch (err) {
      toast(err.message, 'error');
    }
  }));

  // ===== ITEM INSPECTOR, SMART MATCHES & QR FLYER =====
  async function inspectItem(id) {
    try {
      const [item, matches] = await Promise.all([
        api(`/api/items/${id}`),
        api(`/api/items/${id}/matches`).catch(() => [])
      ]);

      const cat = CATEGORY_META[item.category] || CATEGORY_META.OTHER;
      const isOwner = state.token && state.me?.email?.toLowerCase() === item.user?.email?.toLowerCase();
      const isAdmin = state.token && String(state.me?.role || '').toUpperCase() === 'ADMIN';

      $('detailTitle').textContent = item.title;
      $('detailBody').innerHTML = `
        <div class="detail-layout">
          <div>
            <div class="detail-img-box">
              ${item.imageUrl
                ? `<img src="${esc(mediaUrl(item.imageUrl))}" alt="${esc(item.title)}" />`
                : `<div class="card-placeholder"><span class="emoji" style="font-size:1.5rem;font-family:var(--font-mono);font-weight:700;">${esc(cat.icon)}</span><span>No Photo Attached</span></div>`}
            </div>
            ${matches.length ? `
              <div class="match-box">
                <strong style="font-size:0.85rem;">Possible Campus Matches</strong>
                ${matches.map((m) => `
                  <div class="match-row" data-inspect="${m.item.id}">
                    <div>
                      <div style="font-weight:700;font-size:0.84rem;">${esc(m.item.title)}</div>
                      <small style="color:var(--text-muted);">${esc(m.item.status)} · ${esc(m.item.campusZone || m.item.location || 'Main Campus')}</small>
                      ${Array.isArray(m.reasons) && m.reasons.length ? `<div class="reason-chips">${m.reasons.map((r) => `<span class="reason-chip">${esc(r)}</span>`).join('')}</div>` : ''}
                    </div>
                    <span class="cat-chip">${m.percent}%</span>
                  </div>
                `).join('')}
              </div>` : ''}
          </div>
          <div style="display:flex;flex-direction:column;gap:12px;">
            <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center;">
              <span class="status-badge ${esc(item.status)}">${esc(item.status)}</span>
              <span class="cat-chip">${esc(cat.label)}</span>
              ${item.urgent ? `<span class="campus-pill" style="background:var(--lost-soft);color:var(--lost);">Urgent</span>` : ''}
              ${item.campusZone ? `<span class="campus-pill">${esc(item.campusZone)}</span>` : ''}
            </div>
            <p style="margin:0;color:var(--text-secondary);">${esc(item.description || 'No description provided.')}</p>
            <div class="panel-card" style="padding:12px;display:grid;gap:6px;font-size:0.85rem;">
              <div><strong>Exact Location:</strong> ${esc(item.location || 'Main Campus')}</div>
              <div><strong>Custody:</strong> ${item.custodyStatus === 'DEPOSITED_AT_DESK' ? 'Deposited at Security / Helpdesk' : item.custodyStatus === 'RETURNED_TO_OWNER' ? 'Returned to Owner' : 'Held by Poster'}</div>
              ${item.handoverSpot ? `<div><strong>Handover Desk:</strong> ${esc(item.handoverSpot)}</div>` : ''}
              ${item.verificationHint ? `<div><strong>Verification Hint:</strong> ${esc(item.verificationHint)}</div>` : ''}
              ${item.bountyNote ? `<div><strong>Note:</strong> ${esc(item.bountyNote)}</div>` : ''}
              ${item.incidentDate ? `<div><strong>Incident Date:</strong> ${esc(item.incidentDate)}</div>` : ''}
              <div><strong>Posted By:</strong> ${esc(item.user?.name || 'Campus Member')} (${esc(item.user?.netId || item.user?.email || '')})</div>
              <div><strong>Reported:</strong> ${timeAgo(item.createdAt)} · ${item.viewCount || 1} ${Number(item.viewCount || 1) === 1 ? 'view' : 'views'}</div>
            </div>
          </div>
        </div>
      `;

      const footBtns = [
        `<button class="btn sm" data-qr-poster="${item.id}">QR Poster</button>`,
        `<button class="btn sm" data-copy-link="${item.id}">Share</button>`
      ];

      if (state.token) {
        if (isOwner || isAdmin) {
          footBtns.push(`<button class="btn sm" data-edit="${item.id}">Edit</button>`);
          footBtns.push(`<button class="btn sm" data-owner-claims="${item.id}">Claims</button>`);
          if (item.status === 'CLAIMED') {
            footBtns.push(`<button class="btn sm success" data-verify-handover="${item.id}">Verify Handover Code</button>`);
          }
          footBtns.push(`<button class="btn sm danger" data-del="${item.id}">Delete</button>`);
        } else {
          if (item.status === 'FOUND' || item.status === 'LOST') {
            footBtns.push(`<button class="btn primary" data-claim="${item.id}">${item.status === 'FOUND' ? 'Claim This Item' : 'I Found This'}</button>`);
          }
          if (item.user?.email) {
            if (canChatDirectly(item.user.email)) {
              footBtns.push(`<button class="btn" data-chat="${esc(item.user.email)}" data-chat-name="${esc(item.user.name || item.user.email)}" data-item-id="${item.id}">Message Poster</button>`);
            } else if (state.primaryAdmin) {
              footBtns.push(`<button class="btn" data-chat="${esc(state.primaryAdmin.email)}" data-chat-name="${esc(state.primaryAdmin.name || 'Campus Helpdesk Admin')}" data-item-id="${item.id}">Message Campus Admin</button>`);
            }
          }
        }
      } else {
        footBtns.push(`<button class="btn primary" id="detailSignInPrompt">Sign in with Campus ID to Claim or Message</button>`);
      }

      $('detailFoot').innerHTML = footBtns.join('') + `<button class="btn ghost" data-close="dlgDetail">Close</button>`;
      $('dlgDetail').showModal();

      const promptBtn = $('detailSignInPrompt');
      if (promptBtn) {
        promptBtn.onclick = () => {
          $('dlgDetail').close();
          setAuthMode('login');
          $('dlgAuth').showModal();
        };
      }
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  function openQrPoster(item) {
    const shareUrl = `${window.location.origin}${window.location.pathname}?item=${item.id}`;
    $('posterBody').innerHTML = `
      <div class="poster-sheet">
        <div style="font-weight:800;font-size:0.85rem;letter-spacing:0.1em;color:#2563eb;text-transform:uppercase;">
          Campus Lost &amp; Found · ${esc(item.status)} Notice
        </div>
        <h2 style="font-size:1.7rem;">${esc(item.title)}</h2>
        ${item.imageUrl ? `<img src="${esc(mediaUrl(item.imageUrl))}" style="max-height:180px;border-radius:10px;object-fit:contain;" />` : ''}
        <p style="margin:0;max-width:460px;color:#334155;">${esc(item.description || '')}</p>
        <div style="font-weight:700;">${esc(item.campusZone || item.location || 'Main Campus')}</div>
        ${item.handoverSpot ? `<div style="font-size:0.9rem;">Handover Desk: ${esc(item.handoverSpot)}</div>` : ''}
        <div class="poster-qr" id="qrMount"></div>
        <div style="font-size:0.78rem;color:#64748b;">Scan QR code or open: <span class="mono">${esc(shareUrl)}</span></div>
      </div>
    `;
    $('dlgDetail').close();
    $('dlgPoster').showModal();
    if (typeof QRCode !== 'undefined') {
      new QRCode($('qrMount'), { text: shareUrl, width: 140, height: 140 });
    }
  }

  // ===== HANDOVER CODE VERIFICATION =====
  $('btnConfirmHandover').addEventListener('click', async () => {
    const code = $('handoverCodeInput').value.trim();
    if (!code) {
      toast('Enter the claimant handover code.', 'error');
      return;
    }
    try {
      await api(`/api/items/${state.activeHandoverItemId}/verify-handover`, {
        method: 'POST',
        body: JSON.stringify({ code })
      });
      $('dlgHandover').close();
      toast('Handover verified! Item marked as RETURNED.', 'success');
      loadItems();
      if (!$('viewActivity').classList.contains('hidden')) loadActivity();
    } catch (err) {
      toast(err.message, 'error');
    }
  });

  // ===== CLAIMS =====
  function openClaimDialog(item) {
    state.activeClaimItemId = item.id;
    $('claimAnswer').value = '';
    $('claimDescription').value = '';
    $('claimProofFile').value = '';
    $('claimProofPreview').innerHTML = '';
    const banner = $('claimHintBanner');
    if (item.verificationHint) {
      banner.textContent = `Verification prompt from finder: "${item.verificationHint}"`;
      banner.classList.remove('hidden');
    } else {
      banner.classList.add('hidden');
    }
    $('dlgDetail').close();
    $('dlgClaim').showModal();
  }

  $('claimProofFile').addEventListener('change', (e) => {
    const file = e.target.files[0];
    $('claimProofPreview').innerHTML = file
      ? `<img src="${URL.createObjectURL(file)}" style="max-height:130px;border-radius:10px;margin-top:6px;" />`
      : '';
  });

  $('btnSubmitClaim').addEventListener('click', () => withLock($('btnSubmitClaim'), async () => {
    try {
      const description = $('claimDescription').value.trim();
      const verificationAnswer = $('claimAnswer').value.trim();
      if (!description) {
        toast('Please provide proof or explanation for your claim.', 'error');
        return;
      }
      const imageUrl = await uploadImageIfSelected('claimProofFile');
      await api('/api/claims/make', {
        method: 'POST',
        body: JSON.stringify({
          itemId: String(state.activeClaimItemId),
          description,
          verificationAnswer,
          imageUrl
        })
      });
      $('dlgClaim').close();
      loadChatContacts();
      toast('Claim submitted! Direct chat with the poster is now unlocked.', 'success');
    } catch (err) {
      toast(err.message, 'error');
    }
  }));

  async function openOwnerClaims(itemId) {
    try {
      const claims = await api(`/api/claims/item/${itemId}`);
      const list = $('ownerClaimsList');
      if (!claims.length) {
        list.innerHTML = `<div class="empty-state"><div class="big-icon">0</div><p>No claim requests submitted yet.</p></div>`;
      } else {
        list.innerHTML = claims.map((c) => `
          <div class="panel-card" style="display:grid;gap:8px;">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;">
              <div>
                <strong>${esc(c.claimant?.name || 'Campus Member')}</strong>
                <small style="color:var(--text-muted);display:block;">${esc(c.claimant?.email || '')} ${c.claimant?.registerNumber ? '· ' + esc(c.claimant.registerNumber) : ''}</small>
              </div>
              <span class="status-badge ${c.status === 'APPROVED' ? 'FOUND' : c.status === 'REJECTED' ? 'LOST' : 'CLAIMED'}">${esc(c.status)}</span>
            </div>
            ${c.verificationAnswer ? `<div><strong>Verification Answer:</strong> ${esc(c.verificationAnswer)}</div>` : ''}
            <div><strong>Proof Explanation:</strong> ${esc(c.description)}</div>
            ${c.proofImageUrl ? `<img src="${esc(mediaUrl(c.proofImageUrl))}" style="max-height:160px;border-radius:10px;object-fit:contain;" />` : ''}
            ${c.handoverCode ? `<div class="handover-ticket"><span>Handover Code</span><span class="handover-code">${esc(c.handoverCode)}</span></div>` : ''}
            <div style="display:flex;gap:8px;flex-wrap:wrap;justify-content:flex-end;">
              ${c.claimant?.email && (c.status === 'PENDING' || c.status === 'APPROVED' || canChatDirectly(c.claimant.email))
                ? `<button class="btn sm" data-chat="${esc(c.claimant.email)}" data-chat-name="${esc(c.claimant.name || c.claimant.email)}" data-item-id="${itemId}">Chat</button>`
                : (state.primaryAdmin ? `<button class="btn sm" data-chat="${esc(state.primaryAdmin.email)}" data-chat-name="${esc(state.primaryAdmin.name || 'Campus Helpdesk Admin')}" data-item-id="${itemId}">Helpdesk Chat</button>` : '')}
              ${c.status === 'PENDING' ? `
                <button class="btn sm success" data-approve-claim="${c.id}" data-item-id="${itemId}">Approve &amp; Generate Handover Code</button>
                <button class="btn sm danger" data-reject-claim="${c.id}" data-item-id="${itemId}">Reject</button>
              ` : ''}
            </div>
          </div>
        `).join('');
      }
      $('dlgDetail').close();
      $('dlgOwnerClaims').showModal();
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  // ===== GLOBAL ACTION DELEGATION =====
  document.body.addEventListener('click', async (e) => {
    const qrBtn = e.target.closest('[data-qr-poster]');
    if (qrBtn) {
      const item = state.items.find((x) => String(x.id) === String(qrBtn.dataset.qrPoster))
        || await api(`/api/items/${qrBtn.dataset.qrPoster}`);
      openQrPoster(item);
      return;
    }

    const copyBtn = e.target.closest('[data-copy-link]');
    if (copyBtn) {
      const url = `${window.location.origin}${window.location.pathname}?item=${copyBtn.dataset.copyLink}`;
      navigator.clipboard?.writeText(url).then(() => toast('Share link copied to clipboard!', 'success'))
        .catch(() => toast(url, 'info'));
      return;
    }

    const verifyBtn = e.target.closest('[data-verify-handover]');
    if (verifyBtn) {
      e.stopPropagation();
      state.activeHandoverItemId = verifyBtn.dataset.verifyHandover;
      $('handoverCodeInput').value = '';
      $('dlgDetail').close();
      $('dlgHandover').showModal();
      return;
    }

    const withdrawBtn = e.target.closest('[data-withdraw-claim]');
    if (withdrawBtn) {
      if (!confirm('Withdraw this pending claim?')) return;
      try {
        await api(`/api/claims/${withdrawBtn.dataset.withdrawClaim}`, { method: 'DELETE' });
        toast('Claim withdrawn.', 'info');
        loadActivity();
      } catch (err) { toast(err.message, 'error'); }
      return;
    }

    const delWatchBtn = e.target.closest('[data-del-watch]');
    if (delWatchBtn) {
      try {
        await api(`/api/watches/${delWatchBtn.dataset.delWatch}`, { method: 'DELETE' });
        toast('Watchlist alert removed.', 'info');
        loadWatches();
      } catch (err) { toast(err.message, 'error'); }
      return;
    }

    const approveBtn = e.target.closest('[data-approve-claim]');
    if (approveBtn) {
      try {
        const updated = await api(`/api/claims/${approveBtn.dataset.approveClaim}/approve`, { method: 'PUT', body: '{}' });
        toast(`Claim approved! Handover code: ${updated.handoverCode}`, 'success');
        if (!approveBtn.dataset.inline) {
          openOwnerClaims(approveBtn.dataset.itemId);
        }
        loadItems();
        if (!$('viewActivity').classList.contains('hidden')) loadActivity();
      } catch (err) { toast(err.message, 'error'); }
      return;
    }

    const rejectBtn = e.target.closest('[data-reject-claim]');
    if (rejectBtn) {
      try {
        await api(`/api/claims/${rejectBtn.dataset.rejectClaim}/reject`, { method: 'PUT', body: '{}' });
        toast('Claim rejected.', 'info');
        if (!rejectBtn.dataset.inline) {
          openOwnerClaims(rejectBtn.dataset.itemId);
        }
        loadItems();
        if (!$('viewActivity').classList.contains('hidden')) loadActivity();
      } catch (err) { toast(err.message, 'error'); }
      return;
    }

    const chatBtn = e.target.closest('[data-chat]');
    if (chatBtn) {
      const email = chatBtn.dataset.chat;
      const name = chatBtn.dataset.chatName || email;
      const itemId = chatBtn.dataset.itemId || null;
      $('dlgDetail').close();
      $('dlgOwnerClaims').close();
      openChatThread(email, name, itemId);
      return;
    }

    const claimBtn = e.target.closest('[data-claim]');
    if (claimBtn) {
      const item = state.items.find((x) => String(x.id) === String(claimBtn.dataset.claim))
        || await api(`/api/items/${claimBtn.dataset.claim}`);
      openClaimDialog(item);
      return;
    }

    const ownerClaimsBtn = e.target.closest('[data-owner-claims]');
    if (ownerClaimsBtn) {
      e.stopPropagation();
      openOwnerClaims(ownerClaimsBtn.dataset.ownerClaims);
      return;
    }

    const editBtn = e.target.closest('[data-edit]');
    if (editBtn) {
      e.stopPropagation();
      const item = await api(`/api/items/${editBtn.dataset.edit}`);
      $('dlgDetail').close();
      openReportModal(item.status, item);
      return;
    }

    const delBtn = e.target.closest('[data-del]');
    if (delBtn) {
      e.stopPropagation();
      if (!confirm('Delete this report permanently?')) return;
      try {
        await api(`/api/items/${delBtn.dataset.del}`, { method: 'DELETE' });
        toast('Item deleted.', 'success');
        $('dlgDetail').close();
        loadItems();
        if (!$('viewActivity').classList.contains('hidden')) loadActivity();
      } catch (err) { toast(err.message, 'error'); }
      return;
    }

    const inspectEl = e.target.closest('[data-inspect]');
    if (inspectEl) {
      inspectItem(inspectEl.dataset.inspect);
    }
  });

  // ===== EXPLORE CAMPUS MAP + NEAR ME =====
  async function ensureMapItemsLoaded(force = false) {
    if (!force && state.allItems && state.allItems.length) return state.allItems;
    try {
      const fresh = await api('/api/items');
      state.allItems = fresh || [];
    } catch {
      state.allItems = (state.allItems && state.allItems.length) ? state.allItems : (state.items || []);
    }
    return state.allItems;
  }

  function initExploreMap() {
    if (typeof L === 'undefined') return;
    if (!state.exploreMap) {
      state.exploreMap = L.map('campusExploreMap').setView(CAMPUS_CENTER, 16);
      L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
        attribution: '&copy; OpenStreetMap contributors'
      }).addTo(state.exploreMap);
      state.exploreLayer = L.layerGroup().addTo(state.exploreMap);
      state.userPinLayer = L.layerGroup().addTo(state.exploreMap);
    }
    ensureMapItemsLoaded(true).then(() => {
      setTimeout(() => {
        state.exploreMap?.invalidateSize();
        renderMapMarkers(true);
      }, 120);
    });
  }

  function renderMapMarkers(fitVisible = false) {
    if (!state.exploreLayer || !state.exploreMap) return;
    state.exploreLayer.clearLayers();

    const colors = { LOST: '#ef4444', FOUND: '#10b981', CLAIMED: '#f59e0b', RETURNED: '#6366f1' };
    const source = (state.allItems && state.allItems.length) ? state.allItems : state.items;
    const coordsSeen = new Map();
    const bounds = [];

    source
      .filter((i) => !state.mapStatusFilter || i.status === state.mapStatusFilter)
      .forEach((item) => {
        let lat = Number(item.latitude || CAMPUS_CENTER[0]);
        let lng = Number(item.longitude || CAMPUS_CENTER[1]);
        const coordKey = `${lat.toFixed(5)},${lng.toFixed(5)}`;
        const count = coordsSeen.get(coordKey) || 0;
        coordsSeen.set(coordKey, count + 1);
        if (count > 0) {
          const angle = (count * 2.1);
          lat += Math.sin(angle) * 0.00009;
          lng += Math.cos(angle) * 0.00009;
        }
        bounds.push([lat, lng]);

        const color = colors[item.status] || '#2563eb';
        const glyph = item.status === 'LOST' ? '!' : item.status === 'FOUND' ? '✓' : '★';
        const icon = L.divIcon({
          className: 'clf-pin-wrap',
          iconSize: [28, 28],
          iconAnchor: [14, 14],
          html: `<div class="clf-map-dot ${item.urgent ? 'urgent' : ''}" style="background:${color};" title="${esc(item.title)}">${glyph}</div>`
        });

        const marker = L.marker([lat, lng], { icon }).addTo(state.exploreLayer);
        marker.bindPopup(`
          <div style="min-width:200px;font-family:Inter,sans-serif;">
            <strong style="font-size:0.95rem;">${esc(item.title)}</strong><br/>
            <span style="font-size:0.75rem;font-weight:700;color:${color};">${esc(item.status)}</span>
            <div style="font-size:0.8rem;margin:4px 0;">${esc(item.location || item.campusZone || 'Main Campus')}</div>
            <button type="button" data-inspect="${Number(item.id)}" style="margin-top:6px;padding:5px 10px;border:none;border-radius:7px;background:#2563eb;color:#fff;font-weight:600;cursor:pointer;">Inspect Item</button>
          </div>
        `);
      });

    if (fitVisible && bounds.length > 0) {
      state.exploreMap.fitBounds(bounds, { padding: [45, 45], maxZoom: 16 });
    }
  }

  async function focusMapPointAndNearestDesk(latitude, longitude, label = 'Your Current Location') {
    await ensureMapItemsLoaded();
    renderMapMarkers(false);
    let best = null;
    let bestDist = Infinity;
    if (state.zones.length) {
      state.zones.forEach((z) => {
        const d = haversineMeters(latitude, longitude, z.lat, z.lng);
        if (d < bestDist) { bestDist = d; best = z; }
      });
    }
    if (state.exploreMap && state.userPinLayer) {
      state.userPinLayer.clearLayers();
      const meMarker = L.marker([latitude, longitude]).addTo(state.userPinLayer).bindPopup(esc(label));
      const focusPts = [[latitude, longitude]];
      if (best) {
        focusPts.push([best.lat, best.lng]);
        const deskIcon = L.divIcon({
          className: 'clf-pin-wrap',
          iconAnchor: [45, 14],
          html: `<div class="clf-desk-pin">DESK: ${esc(best.shortName || best.handoverDesk)}</div>`
        });
        L.marker([best.lat, best.lng], { icon: deskIcon }).addTo(state.userPinLayer)
          .bindPopup(`<strong>${esc(best.handoverDesk)}</strong>${bestDist > 5 ? `<br/>~${Math.round(bestDist)}m away` : ''}`);
        if (bestDist > 5) {
          L.polyline([[latitude, longitude], [best.lat, best.lng]], {
            color: '#2563eb', weight: 2.5, dashArray: '6,6', opacity: 0.75
          }).addTo(state.userPinLayer);
        }
      }
      (state.allItems || []).slice(0, 8).forEach((it) => {
        if (it.latitude && it.longitude) focusPts.push([Number(it.latitude), Number(it.longitude)]);
      });
      state.exploreMap.fitBounds(focusPts, { padding: [55, 55], maxZoom: 16 });
      meMarker.openPopup();
    }
    if (best) {
      $('nearestDeskLabel').textContent = bestDist > 5
        ? `Nearest Desk: ${best.handoverDesk} (~${Math.round(bestDist)}m)`
        : `Assigned Desk (${best.shortName}): ${best.handoverDesk}`;
    }
  }

  $('mapZoneFallback')?.addEventListener('change', (e) => {
    const val = e.target.value;
    if (!val) return;
    const z = state.zones.find((x) => x.shortName === val);
    if (z) focusMapPointAndNearestDesk(z.lat, z.lng, `${z.name} (Selected Block)`);
  });

  $('btnLocateMe').addEventListener('click', () => {
    const handleFallbackNotice = (msg) => {
      toast(msg, 'error');
      $('nearestDeskLabel').textContent = 'Location blocked — pick your current block from the dropdown.';
      $('mapZoneFallback')?.focus();
    };
    if (!navigator.geolocation) {
      handleFallbackNotice('Geolocation is not supported by your browser.');
      return;
    }
    navigator.geolocation.getCurrentPosition((pos) => {
      focusMapPointAndNearestDesk(pos.coords.latitude, pos.coords.longitude, 'Your Current Location');
    }, () => handleFallbackNotice('Unable to access location permission. Select your campus block manually.'));
  });

  $('mapStatusFilter').addEventListener('click', (e) => {
    const btn = e.target.closest('[data-map-status]');
    if (!btn) return;
    $('mapStatusFilter').querySelectorAll('button').forEach((b) => b.classList.remove('primary'));
    btn.classList.add('primary');
    state.mapStatusFilter = btn.dataset.mapStatus;
    renderMapMarkers(true);
  });

  // ===== HANDOVER DESKS & LEADERBOARD =====
  async function loadDesksAndLeaderboard() {
    try {
      const [desks, leaders] = await Promise.all([
        api('/api/campus/desks'),
        api('/api/items/leaderboard')
      ]);

      $('desksGrid').innerHTML = desks.map((d) => `
        <div class="desk-card">
          <div style="display:flex;justify-content:space-between;align-items:start;gap:10px;">
            <div style="min-width:0;">
              <strong>${esc(d.deskName)}</strong>
              <div style="font-size:0.78rem;color:var(--text-muted);">${esc(d.zoneCategory)}</div>
            </div>
            <span class="custody-pill ${d.depositedCount ? 'desk' : ''}">${d.depositedCount} held</span>
          </div>
          <div style="font-size:0.78rem;color:var(--text-secondary);">Covers: ${d.zones.map(esc).join(', ')}</div>
          ${d.items.length ? `
            <div style="display:grid;gap:6px;margin-top:4px;">
              ${d.items.map((it) => `
                <div class="match-row" style="margin-top:0;" data-inspect="${it.id}">
                  <span style="font-size:0.82rem;font-weight:600;">${esc(it.title)}</span>
                  <span class="cat-chip">Inspect</span>
                </div>
              `).join('')}
            </div>` : ''}
        </div>
      `).join('');

      $('leaderboardList').innerHTML = leaders.length ? leaders.map((l, idx) => {
        const meta = [l.department ? esc(l.department) : '', l.netId ? `@${esc(l.netId)}` : ''].filter(Boolean).join(' · ');
        const pts = Number(l.points) || 0;
        return `
        <div class="leaderboard-row">
          <div style="display:flex;align-items:center;gap:10px;min-width:0;">
            <div class="rank-badge">${idx + 1}</div>
            <div style="min-width:0;">
              <strong style="font-size:0.88rem;">${esc(l.name)}</strong>
              <div style="font-size:0.76rem;color:var(--text-muted);">${meta || 'Campus Member'}</div>
            </div>
          </div>
          <div style="text-align:right;flex-shrink:0;">
            <div style="font-weight:800;color:var(--campus-blue);">${pts} ${pts === 1 ? 'pt' : 'pts'}</div>
            <small style="color:var(--text-muted);">${l.reunitedCount} reunited</small>
          </div>
        </div>`;
      }).join('') : `<div style="color:var(--text-muted);font-size:0.86rem;">No helper activity recorded yet.</div>`;
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  // ===== ACTIVITY, WATCHLIST & PROFILE =====
  document.querySelectorAll('[data-act-tab]').forEach((btn) => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('[data-act-tab]').forEach((b) => b.classList.remove('primary'));
      btn.classList.add('primary');
      const tab = btn.dataset.actTab;
      $('tabMyItems').classList.toggle('hidden', tab !== 'myItems');
      $('tabMyClaims').classList.toggle('hidden', tab !== 'myClaims');
      $('tabMyWatches').classList.toggle('hidden', tab !== 'myWatches');
      $('tabMyProfile').classList.toggle('hidden', tab !== 'myProfile');
      if (tab === 'myWatches') loadWatches();
    });
  });

  $('btnOpenProfile').addEventListener('click', () => {
    switchView('activity');
    document.querySelector('[data-act-tab="myProfile"]')?.click();
  });

  async function loadWatches() {
    try {
      const watches = await api('/api/watches');
      const grid = $('watchesGrid');
      if (!watches.length) {
        grid.innerHTML = `<div class="empty-state"><div class="big-icon">0</div><h3>No watchlist alerts yet</h3><p>Add keywords above to get notified automatically when matching found items arrive.</p></div>`;
        return;
      }
      grid.innerHTML = watches.map((w) => `
        <div class="panel-card" style="display:grid;gap:8px;">
          <div style="display:flex;justify-content:space-between;align-items:center;">
            <strong>"${esc(w.keyword)}"</strong>
            <span class="status-badge FOUND">${esc(w.targetStatus || 'FOUND')}</span>
          </div>
          <div style="font-size:0.82rem;color:var(--text-secondary);">
            Category: ${esc(w.category || 'Any')} · Zone: ${esc(w.campusZone || 'Any')}
          </div>
          <div style="display:flex;justify-content:flex-end;">
            <button class="btn sm danger" data-del-watch="${w.id}">Remove</button>
          </div>
        </div>
      `).join('');
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  $('btnAddWatch').addEventListener('click', async () => {
    const keyword = $('watchKeyword').value.trim();
    if (keyword.length < 2) {
      toast('Enter a watch keyword (at least 2 characters).', 'error');
      return;
    }
    try {
      await api('/api/watches', {
        method: 'POST',
        body: JSON.stringify({
          keyword,
          category: $('watchCategory').value,
          campusZone: $('watchZone').value,
          targetStatus: 'FOUND'
        })
      });
      $('watchKeyword').value = '';
      toast('Watchlist alert active!', 'success');
      loadWatches();
    } catch (err) {
      toast(err.message, 'error');
    }
  });

  function renderClaimActivityCard(c, mode = 'submitted') {
    const isAdmin = isCurrentUserAdmin();
    const targetEmail = mode === 'submitted' ? c.item?.user?.email : c.claimant?.email;
    const targetName = mode === 'submitted' ? (c.item?.user?.name || targetEmail) : (c.claimant?.name || targetEmail);
    const isActiveClaim = c.status === 'PENDING' || c.status === 'APPROVED';
    const allowDirect = canChatDirectly(targetEmail) || (isActiveClaim && targetEmail);
    const chatEmail = allowDirect ? targetEmail : state.primaryAdmin?.email;
    const chatName = allowDirect ? targetName : (state.primaryAdmin?.name || 'Campus Helpdesk Admin');
    const chatLabel = allowDirect ? 'Chat' : 'Ask Admin';
    const subMeta = mode === 'submitted'
      ? `Poster: ${esc(c.item?.user?.name || 'Campus Member')}`
      : `Claimant: ${esc(c.claimant?.name || 'Campus Member')} (${esc(c.claimant?.netId || c.claimant?.email || '')})`;

    return `
      <article class="item-card" style="cursor:default;">
        <div class="card-body">
          <div class="card-meta-row">
            <span class="status-badge ${c.status === 'APPROVED' ? 'FOUND' : c.status === 'REJECTED' ? 'LOST' : 'CLAIMED'}">${esc(c.status)}</span>
            <span>${timeAgo(c.createdAt)}</span>
          </div>
          <h3 class="card-title">${esc(c.item?.title || 'Item')}</h3>
          <div style="font-size:0.78rem;color:var(--text-muted);">${subMeta}</div>
          <p class="card-desc">${esc(c.description)}</p>
          ${c.verificationAnswer ? `<div style="font-size:0.8rem;color:var(--text-secondary);"><strong>Verification:</strong> ${esc(c.verificationAnswer)}</div>` : ''}
          ${c.handoverCode ? `
            <div class="handover-ticket">
              <div>
                <div style="font-size:0.72rem;font-weight:700;">HANDOVER CODE</div>
                <div style="font-size:0.75rem;color:var(--text-secondary);">${esc(c.item?.handoverSpot || 'Verify with finder / Helpdesk')}</div>
              </div>
              <span class="handover-code">${esc(c.handoverCode)}</span>
            </div>` : ''}
        </div>
        <div class="card-footer">
          <button class="btn sm" data-inspect="${c.item?.id}">View Item</button>
          <div style="display:flex;gap:6px;flex-wrap:wrap;">
            ${mode === 'submitted' && c.status === 'PENDING' ? `<button class="btn sm danger" data-withdraw-claim="${c.id}">Withdraw</button>` : ''}
            ${(mode === 'received' || mode === 'admin') && c.status === 'PENDING' ? `
              <button class="btn sm success" data-approve-claim="${c.id}" data-item-id="${c.item?.id}" data-inline="1">Approve</button>
              <button class="btn sm danger" data-reject-claim="${c.id}" data-item-id="${c.item?.id}" data-inline="1">Reject</button>
            ` : ''}
            ${(mode === 'received' || isAdmin) && c.status === 'APPROVED' && c.item?.status === 'CLAIMED' ? `
              <button class="btn sm success" data-verify-handover="${c.item?.id}">Verify Code</button>
            ` : ''}
            ${chatEmail ? `<button class="btn sm primary" data-chat="${esc(chatEmail)}" data-chat-name="${esc(chatName)}" data-item-id="${c.item?.id}">${chatLabel}</button>` : ''}
          </div>
        </div>
      </article>`;
  }

  async function loadActivity() {
    try {
      const [myItems, myClaims, receivedClaims, me] = await Promise.all([
        api('/api/items/mine'),
        api('/api/claims/mine'),
        api('/api/claims/received').catch(() => []),
        api('/api/auth/me')
      ]);

      state.me = me;
      localStorage.setItem('clf_me', JSON.stringify(me));
      updateAuthUI();

      renderItemsGrid(myItems, $('tabMyItems'), true);

      const isAdmin = isCurrentUserAdmin();
      const adminClaims = isAdmin ? await api('/api/admin/claims').catch(() => []) : [];

      const sections = [];
      sections.push(`
        <div style="display:grid;gap:12px;">
          <div style="display:flex;justify-content:space-between;align-items:baseline;flex-wrap:wrap;gap:8px;">
            <h3 style="margin:0;">Claims You Submitted &amp; Handover Codes (${myClaims.length})</h3>
            <small style="color:var(--text-muted);">Claims and approved CLF-XXXX pickup codes for items you requested.</small>
          </div>
          ${myClaims.length
            ? `<div class="items-grid">${myClaims.map((c) => renderClaimActivityCard(c, 'submitted')).join('')}</div>`
            : `<div class="empty-state" style="padding:28px 20px;"><p style="margin:0;">No outgoing claims submitted by this account yet.</p></div>`}
        </div>
      `);

      sections.push(`
        <div style="display:grid;gap:12px;">
          <div style="display:flex;justify-content:space-between;align-items:baseline;flex-wrap:wrap;gap:8px;">
            <h3 style="margin:0;">Incoming Claims on Your Reports (${receivedClaims.length})</h3>
            <small style="color:var(--text-muted);">Approve ownership proof to generate a handover code or verify pickup.</small>
          </div>
          ${receivedClaims.length
            ? `<div class="items-grid">${receivedClaims.map((c) => renderClaimActivityCard(c, 'received')).join('')}</div>`
            : `<div class="empty-state" style="padding:28px 20px;"><p style="margin:0;">No claims received on your posted items yet.</p></div>`}
        </div>
      `);

      if (isAdmin) {
        sections.push(`
          <div style="display:grid;gap:12px;">
            <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px;">
              <div>
                <h3 style="margin:0;">Campus-Wide Claims &amp; Active Handover Codes (${adminClaims.length})</h3>
                <small style="color:var(--text-muted);">Oversight across all campus claim requests and issued pickup codes.</small>
              </div>
              <a href="admin.html" class="btn sm">Manage in Admin Console →</a>
            </div>
            ${adminClaims.length
              ? `<div class="items-grid">${adminClaims.map((c) => renderClaimActivityCard(c, 'admin')).join('')}</div>`
              : `<div class="empty-state" style="padding:28px 20px;"><p style="margin:0;">No campus claims recorded yet.</p></div>`}
          </div>
        `);
      }

      $('tabMyClaims').innerHTML = sections.join('');

      $('profName').value = me.name || '';
      $('profEmail').value = me.email || '';
      $('profRegNo').value = me.registerNumber || '';
      $('profDept').value = me.department || '';
      $('profHostel').value = me.hostelOrBlock || '';
      $('profPhone').value = me.phone || '';
      resetPasswordFields();
      setTimeout(() => {
        if ($('currPwd') && document.activeElement !== $('currPwd')) $('currPwd').value = '';
      }, 60);
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  $('btnSaveProfile').addEventListener('click', async () => {
    const isAdmin = String(state.me?.role || '').toUpperCase() === 'ADMIN';
    try {
      const res = await api('/api/auth/profile', {
        method: 'PUT',
        body: JSON.stringify({
          name: $('profName').value.trim(),
          registerNumber: isAdmin ? (state.me?.registerNumber || '') : $('profRegNo').value.trim(),
          department: isAdmin ? (state.me?.department || 'Campus Security & Student Affairs') : $('profDept').value,
          hostelOrBlock: $('profHostel').value.trim(),
          phone: $('profPhone').value.trim()
        })
      });
      state.me = res.user;
      localStorage.setItem('clf_me', JSON.stringify(res.user));
      updateAuthUI();
      toast('Campus profile saved!', 'success');
    } catch (err) {
      toast(err.message, 'error');
    }
  });

  function unlockCurrPwdInput() {
    const el = $('currPwd');
    if (el && el.hasAttribute('readonly')) {
      el.removeAttribute('readonly');
    }
  }
  function markPwdFieldError(fieldId) {
    const el = $(fieldId);
    if (!el) return;
    el.setAttribute('aria-invalid', 'true');
    el.style.borderColor = '#dc2626';
    el.focus();
  }

  function clearPwdFieldError(fieldId) {
    const el = $(fieldId);
    if (!el) return;
    el.removeAttribute('aria-invalid');
    el.style.borderColor = '';
  }

  $('currPwd')?.addEventListener('focus', unlockCurrPwdInput);
  $('currPwd')?.addEventListener('pointerdown', unlockCurrPwdInput);
  $('currPwd')?.addEventListener('keydown', unlockCurrPwdInput);
  $('currPwd')?.addEventListener('input', () => clearPwdFieldError('currPwd'));
  $('newPwd')?.addEventListener('input', () => clearPwdFieldError('newPwd'));

  function setPwdSecurityAlert(msg, kind = 'error') {
    const box = $('pwdSecurityAlert');
    if (!box) return;
    if (!msg) {
      box.textContent = '';
      box.classList.add('hidden');
      return;
    }
    box.textContent = msg;
    box.classList.remove('hidden');
    if (kind === 'success') {
      box.style.background = 'rgba(22, 163, 74, 0.12)';
      box.style.color = '#15803d';
      box.style.border = '1px solid rgba(22, 163, 74, 0.25)';
    } else {
      box.style.background = 'rgba(220, 38, 38, 0.1)';
      box.style.color = '#dc2626';
      box.style.border = '1px solid rgba(220, 38, 38, 0.25)';
    }
  }

  $('passwordChangeForm')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    setPwdSecurityAlert('');
    clearPwdFieldError('currPwd');
    clearPwdFieldError('newPwd');
    const currentPassword = $('currPwd').value;
    const newPassword = $('newPwd').value;

    if (!currentPassword) {
      const msg = 'Please enter your current password.';
      markPwdFieldError('currPwd');
      setPwdSecurityAlert(msg, 'error');
      toast(msg, 'error');
      return;
    }
    if (!newPassword) {
      const msg = 'Please enter a new strong password.';
      markPwdFieldError('newPwd');
      setPwdSecurityAlert(msg, 'error');
      toast(msg, 'error');
      return;
    }

    try {
      const res = await api('/api/auth/change-password', {
        method: 'POST',
        skipSessionClear: true,
        body: JSON.stringify({ currentPassword, newPassword })
      });
      resetPasswordFields();
      setPwdSecurityAlert(res.message || 'Password updated successfully!', 'success');
      toast('Password updated successfully!', 'success');
    } catch (err) {
      if (String(err.message || '').toLowerCase().includes('current password')) {
        markPwdFieldError('currPwd');
      } else {
        markPwdFieldError('newPwd');
      }
      setPwdSecurityAlert(err.message, 'error');
      toast(err.message, 'error');
    }
  });

  // ===== REAL-TIME CHAT & INBOX =====
  function sanitizeTopic(email) {
    return String(email || '').toLowerCase().replace(/[^a-z0-9._-]/g, '_');
  }

  function connectWebSocket() {
    if (!state.token || !state.me?.email || typeof SockJS === 'undefined' || typeof Stomp === 'undefined') return;
    if (state.stompClient && state.stompClient.connected) return;

    const socket = new SockJS(`${API_BASE}/ws-chat`);
    const client = Stomp.over(socket);
    client.debug = null;
    client.connect({ Authorization: `Bearer ${state.token}` }, () => {
      $('wsStatusPill').textContent = 'Live';
      const topic = `/topic/chat.${sanitizeTopic(state.me.email)}`;
      client.subscribe(topic, (frame) => {
        const msg = JSON.parse(frame.body);
        const myEmail = state.me.email.toLowerCase();
        const partner = msg.senderEmail.toLowerCase() === myEmail ? msg.receiverEmail.toLowerCase() : msg.senderEmail.toLowerCase();
        if (state.activeChatPartner && state.activeChatPartner.toLowerCase() === partner) {
          appendChatBubble(msg);
        }
        loadConversations();
      });
    }, () => {
      $('wsStatusPill').textContent = 'REST Sync';
    });
    state.stompClient = client;
  }

  async function loadChatContacts() {
    if (!state.token) return;
    try {
      const contacts = await api('/api/messages/contacts');
      state.contacts = Array.isArray(contacts) ? contacts : [];
      state.contactsLoaded = true;
      state.adminEmails = new Set(
        state.contacts.filter((c) => String(c.role || '').toUpperCase() === 'ADMIN').map((c) => c.email.toLowerCase())
      );
      state.claimPartnerEmails = new Set(
        state.contacts.filter((c) => String(c.relation || '').toUpperCase() === 'CLAIM').map((c) => c.email.toLowerCase())
      );
      state.primaryAdmin = state.contacts.find((c) => String(c.role || '').toUpperCase() === 'ADMIN') || null;
      if ($('chatNewPartner')) {
        const placeholder = isCurrentUserAdmin() ? '+ New message to any user...' : '+ Message Claim Partner or Admin...';
        $('chatNewPartner').innerHTML = `<option value="">${placeholder}</option>` +
          state.contacts.map((c) => {
            const handle = c.netId ? ` (@${c.netId})` : '';
            const roleTag = String(c.role || '').toUpperCase() === 'ADMIN'
              ? ' [Admin]'
              : (String(c.relation || '').toUpperCase() === 'CLAIM' ? ' [Claim Request]' : '');
            return `<option value="${esc(c.email)}" data-name="${esc(c.name)}">${esc(c.name)}${esc(handle)}${roleTag}</option>`;
          }).join('');
      }
    } catch {}
  }

  $('chatNewPartner')?.addEventListener('change', (e) => {
    const sel = e.target;
    const email = sel.value;
    if (!email) return;
    const opt = sel.options[sel.selectedIndex];
    const name = opt?.dataset?.name || email;
    sel.value = '';
    openChatThread(email, name);
    $('chatComposeInput')?.focus();
  });

  async function loadConversations() {
    if (!state.token) return;
    try {
      const threads = await api('/api/messages/conversations');
      const totalUnread = threads.reduce((acc, t) => acc + (t.unread || 0), 0);
      const badge = $('navMsgBadge');
      badge.textContent = totalUnread > 0 ? `(${totalUnread})` : '';
      badge.classList.toggle('hidden', totalUnread === 0);

      const list = $('threadList');
      if (!threads.length) {
        list.innerHTML = `<div style="padding:20px;color:var(--text-muted);font-size:0.85rem;">No conversations yet.</div>`;
        return;
      }

      list.innerHTML = threads.map((t) => `
        <button class="thread-item ${state.activeChatPartner === t.partnerEmail ? 'active' : ''}" data-open-thread="${esc(t.partnerEmail)}" data-partner-name="${esc(t.partnerName)}">
          <div class="thread-top">
            <span>${esc(t.partnerName)}</span>
            ${t.unread ? `<span class="cat-chip">${t.unread}</span>` : ''}
          </div>
          <div class="thread-preview">${esc(t.lastMessage)}</div>
        </button>
      `).join('');
    } catch {}
  }

  $('threadList').addEventListener('click', (e) => {
    const btn = e.target.closest('[data-open-thread]');
    if (!btn) return;
    openChatThread(btn.dataset.openThread, btn.dataset.partnerName);
  });

  document.querySelectorAll('[data-quick-msg]').forEach((chip) => {
    chip.addEventListener('click', () => {
      $('chatComposeInput').value = chip.dataset.quickMsg;
      $('chatComposeInput').focus();
    });
  });

  async function openChatThread(partnerEmail, partnerName, itemId = null) {
    if (!state.token) {
      setAuthMode('login');
      $('dlgAuth').showModal();
      return;
    }
    if (!state.contactsLoaded || !canChatDirectly(partnerEmail)) {
      await loadChatContacts();
    }
    if (!canChatDirectly(partnerEmail)) {
      toast('Peer messaging requires an active Claim Request (PENDING/APPROVED) or an Admin contact.', 'info');
      return;
    }
    state.activeChatPartner = partnerEmail.toLowerCase();
    state.activeChatItemId = itemId;
    switchView('messages');
    $('chatPartnerName').textContent = partnerName || partnerEmail;
    $('chatPartnerEmail').textContent = partnerEmail;

    try {
      const msgs = await api(`/api/messages/history?partner=${encodeURIComponent(partnerEmail)}`);
      const box = $('chatMessages');
      if (!msgs.length) {
        box.innerHTML = `<div style="margin:auto;color:var(--text-muted);">Start the conversation to coordinate handover on campus.</div>`;
      } else {
        box.innerHTML = '';
        msgs.forEach(appendChatBubble);
      }
      loadConversations();
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  function appendChatBubble(m) {
    const box = $('chatMessages');
    if (box.querySelector('div[style*="margin:auto"]')) box.innerHTML = '';
    if (m.id && box.querySelector(`[data-msg-id="${m.id}"]`)) return;
    const isMe = m.senderEmail?.toLowerCase() === state.me?.email?.toLowerCase();
    const div = document.createElement('div');
    div.className = `bubble ${isMe ? 'me' : 'them'}`;
    if (m.id) div.setAttribute('data-msg-id', String(m.id));
    div.innerHTML = `<div>${esc(m.content)}</div><div class="time">${m.sentAt ? new Date(m.sentAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : ''}</div>`;
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
  }

  async function sendChat() {
    const input = $('chatComposeInput');
    const content = input.value.trim();
    if (!state.activeChatPartner) {
      toast('Select a recipient under Conversations first (use "+ New message to...") before clicking Send.', 'info');
      $('chatNewPartner')?.focus();
      return;
    }
    if (!content) {
      toast('Please type a message before sending.', 'info');
      input.focus();
      return;
    }
    try {
      const saved = await api('/api/messages/send', {
        method: 'POST',
        body: JSON.stringify({
          receiverEmail: state.activeChatPartner,
          content,
          itemId: state.activeChatItemId
        })
      });
      input.value = '';
      appendChatBubble(saved || { senderEmail: state.me.email, content, sentAt: new Date().toISOString() });
      loadConversations();
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  $('btnSendChat').addEventListener('click', sendChat);
  $('chatComposeInput').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') sendChat();
  });

  // ===== NOTIFICATIONS =====
  async function loadNotifications() {
    if (!state.token) return;
    try {
      const data = await api('/api/notifications');
      const count = data.unreadCount || 0;
      const badge = $('notifBadge');
      badge.textContent = count > 9 ? '9+' : String(count);
      badge.classList.toggle('hidden', count === 0);

      const list = $('notifList');
      const items = data.items || [];
      if (!items.length) {
        list.innerHTML = `<div class="empty-state"><div class="big-icon">—</div><p>You're all caught up!</p></div>`;
      } else {
        list.innerHTML = items.map((n) => `
          <div class="panel-card" style="padding:12px 14px;border-left:4px solid ${n.isRead ? 'var(--border)' : 'var(--campus-blue)'};cursor:pointer;" data-notif-id="${n.id}" data-notif-item="${n.relatedItemId || ''}">
            <div style="display:flex;justify-content:space-between;font-size:0.84rem;">
              <strong>${esc(n.title)}</strong>
              <small style="color:var(--text-muted);">${timeAgo(n.createdAt)}</small>
            </div>
            <div style="font-size:0.84rem;color:var(--text-secondary);margin-top:4px;">${esc(n.message)}</div>
          </div>
        `).join('');
      }
    } catch {}
  }

  $('btnNotifications').addEventListener('click', () => {
    loadNotifications();
    $('dlgNotifications').showModal();
  });

  $('btnMarkAllRead').addEventListener('click', async () => {
    await api('/api/notifications/read-all', { method: 'PUT' });
    loadNotifications();
  });

  $('notifList').addEventListener('click', async (e) => {
    const card = e.target.closest('[data-notif-id]');
    if (!card) return;
    await api(`/api/notifications/${card.dataset.notifId}/read`, { method: 'PUT' });
    loadNotifications();
    if (card.dataset.notifItem) {
      $('dlgNotifications').close();
      inspectItem(card.dataset.notifItem);
    }
  });

  // ===== BOOTSTRAP =====
  initTheme();
  updateAuthUI();
  loadZones();
  loadItems();
  if (state.token) {
    api('/api/auth/me').then((me) => {
      if (me && me.email) {
        state.me = me;
        localStorage.setItem('clf_me', JSON.stringify(me));
        updateAuthUI();
      }
    }).catch(() => {});
    connectWebSocket();
    loadNotifications();
    loadConversations();
    loadChatContacts();
    state.notifTimer = setInterval(loadNotifications, 30000);
  }
  const urlParams = new URLSearchParams(window.location.search);
  const deepItemId = urlParams.get('item');
  const resetTokenParam = urlParams.get('resetToken');
  const requestedView = urlParams.get('view');
  const hashView = resolveViewFromHash();
  if (resetTokenParam) {
    window.history.replaceState({}, document.title, window.location.pathname);
    switchView(state.token ? 'discover' : 'landing', false);
    setAuthMode('reset');
    $('resetTokenInput').value = resetTokenParam;
    $('dlgAuth').showModal();
    setTimeout(() => $('resetNewPassword')?.focus(), 50);
  } else if (deepItemId) {
    switchView('discover', false);
    setTimeout(() => inspectItem(deepItemId), 250);
  } else if (requestedView && ['landing', 'discover', 'map', 'desks'].includes(requestedView)) {
    switchView(requestedView, false);
  } else if (hashView) {
    switchView(hashView, false);
  } else if (state.token) {
    switchView('discover', false);
  } else {
    switchView('landing', false);
  }
})();
