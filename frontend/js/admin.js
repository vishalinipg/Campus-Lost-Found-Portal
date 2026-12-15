(() => {
  'use strict';

  const isLocalAltPort = (window.location.hostname === 'localhost' || window.location.hostname === '127.0.0.1')
    && window.location.port && window.location.port !== '8095';
  const API_BASE = (window.location.protocol === 'file:' || isLocalAltPort)
    ? 'http://localhost:8095'
    : window.location.origin;
  const token = localStorage.getItem('clf_jwt') || '';
  const $ = (id) => document.getElementById(id);
  const mediaUrl = (u) => {
    if (!u || typeof u !== 'string') return '';
    const t = u.trim();
    if (t.startsWith('/uploads/')) return `${API_BASE}${t}`;
    if (t.startsWith('https://') || t.startsWith('http://')) return t;
    return '';
  };
  const esc = (str) => String(str ?? '').replace(/[&<>"']/g, (m) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[m]));

  let statusChart = null;
  let zoneChart = null;
  let cachedItems = [];

  function toast(msg, type = 'info') {
    const stack = $('toastStack');
    const div = document.createElement('div');
    div.className = `toast ${type}`;
    div.textContent = msg;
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
    }, 4400);
  }

  async function api(path, opts = {}) {
    const headers = Object.assign({ 'Content-Type': 'application/json' }, opts.headers || {});
    if (token) headers['Authorization'] = `Bearer ${token}`;
    const res = await fetch(`${API_BASE}${path}`, { ...opts, headers });
    const ct = res.headers.get('content-type') || '';
    const data = ct.includes('application/json') ? await res.json() : await res.text();
    if (!res.ok) throw new Error(data?.error || data?.message || `HTTP ${res.status}`);
    return data;
  }

  function initTheme() {
    const saved = localStorage.getItem('campus_theme') || 'light';
    document.documentElement.setAttribute('data-theme', saved);
    $('btnThemeToggle').textContent = saved === 'dark' ? 'Light' : 'Dark';
  }

  $('btnThemeToggle').addEventListener('click', () => {
    const next = document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
    document.documentElement.setAttribute('data-theme', next);
    localStorage.setItem('campus_theme', next);
    $('btnThemeToggle').textContent = next === 'dark' ? 'Light' : 'Dark';
  });

  $('btnLogout').addEventListener('click', () => {
    localStorage.removeItem('clf_jwt');
    localStorage.removeItem('clf_me');
    window.location.href = '/index.html';
  });

  async function verifyAdmin() {
    if (!token) {
      window.location.href = 'index.html';
      return false;
    }
    try {
      const me = await api('/api/auth/me');
      if (String(me.role || '').toUpperCase() !== 'ADMIN') {
        alert('Admin access required.');
        window.location.href = 'index.html';
        return false;
      }
      $('adminWho').textContent = `${me.name} (${me.email})`;
      return true;
    } catch {
      window.location.href = 'index.html';
      return false;
    }
  }

  document.querySelectorAll('.rail-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.rail-btn').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      const target = btn.dataset.sec;
      document.querySelectorAll('.admin-sec').forEach((s) => s.classList.add('hidden'));
      $(target).classList.remove('hidden');

      if (target === 'secOverview') loadAnalytics();
      if (target === 'secClaims') loadClaims();
      if (target === 'secItems') loadItems();
      if (target === 'secUsers') loadUsers();
      if (target === 'secAudit') loadAudit();
    });
  });

  async function loadAnalytics() {
    try {
      const data = await api('/api/admin/analytics');
      const s = data.stats || {};
      $('kpiUsers').textContent = data.totalUsers ?? 0;
      $('kpiAdmins').textContent = `${data.adminCount ?? 0} Campus Admins`;
      $('kpiLost').textContent = s.lost ?? 0;
      $('kpiFound').textContent = s.found ?? 0;
      $('kpiPending').textContent = data.pendingClaims ?? 0;
      $('kpiRate').textContent = `${s.recoveryRate ?? 0}%`;
      $('kpiReunited').textContent = `${s.reunited ?? 0} of ${s.total ?? 0} resolved`;

      const badge = $('pendingBadge');
      badge.textContent = data.pendingClaims ?? 0;
      badge.classList.toggle('hidden', !(data.pendingClaims > 0));

      renderCharts(s, data.byZone || {});
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  function renderCharts(stats, byZone) {
    if (typeof Chart === 'undefined') return;
    const statusCtx = $('statusChart').getContext('2d');
    const statusVals = [stats.lost || 0, stats.found || 0, stats.claimed || 0, stats.returned || 0];

    if (statusChart) statusChart.destroy();
    statusChart = new Chart(statusCtx, {
      type: 'doughnut',
      data: {
        labels: ['Lost', 'Found', 'Claimed', 'Returned'],
        datasets: [{
          data: statusVals,
          backgroundColor: ['#ef4444', '#10b981', '#f59e0b', '#6366f1'],
          borderWidth: 0
        }]
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        cutout: '64%',
        plugins: { legend: { position: 'bottom' } }
      }
    });

    const zoneLabels = Object.keys(byZone);
    const zoneVals = Object.values(byZone);
    const zoneCtx = $('zoneChart').getContext('2d');
    if (zoneChart) zoneChart.destroy();
    zoneChart = new Chart(zoneCtx, {
      type: 'bar',
      data: {
        labels: zoneLabels.length ? zoneLabels : ['No reports'],
        datasets: [{
          label: 'Reports',
          data: zoneVals.length ? zoneVals : [0],
          backgroundColor: '#2563eb',
          borderRadius: 8
        }]
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        plugins: { legend: { display: false } },
        scales: { y: { beginAtZero: true, ticks: { precision: 0 } } }
      }
    });
  }

  async function loadClaims() {
    try {
      const claims = await api('/api/admin/claims');
      const grid = $('adminClaimsGrid');
      if (!claims.length) {
        grid.innerHTML = `<div class="empty-state"><div class="big-icon">0</div><h3>No claims submitted yet</h3></div>`;
        return;
      }
      grid.innerHTML = claims.map((c) => `
        <div class="panel-card" style="display:grid;gap:10px;">
          <div style="display:flex;justify-content:space-between;align-items:center;">
            <strong>${esc(c.item?.title || '(Deleted Item)')}</strong>
            <span class="status-badge ${c.status === 'APPROVED' ? 'FOUND' : c.status === 'REJECTED' ? 'LOST' : 'CLAIMED'}">${esc(c.status)}</span>
          </div>
          ${(c.proofImageUrl || c.item?.imageUrl) ? `
            <img src="${esc(mediaUrl(c.proofImageUrl || c.item?.imageUrl))}" style="width:100%;height:170px;object-fit:cover;border-radius:10px;cursor:zoom-in;" data-zoom="${esc(mediaUrl(c.proofImageUrl || c.item?.imageUrl))}" />
          ` : ''}
          <div style="font-size:0.85rem;">
            <div><strong>Claimant:</strong> ${esc(c.claimant?.name || 'User')} (${esc(c.claimant?.email || '')})</div>
            ${c.verificationAnswer ? `<div><strong>Verification Answer:</strong> ${esc(c.verificationAnswer)}</div>` : ''}
            <div><strong>Explanation:</strong> ${esc(c.description)}</div>
            ${c.handoverCode ? `<div class="handover-ticket"><span>Handover Code</span><span class="handover-code">${esc(c.handoverCode)}</span></div>` : ''}
          </div>
          <div style="display:flex;gap:8px;justify-content:flex-end;flex-wrap:wrap;">
            ${c.status === 'PENDING' ? `
              <button class="btn sm success" data-approve="${c.id}">Approve</button>
              <button class="btn sm danger" data-reject="${c.id}">Reject</button>
            ` : ''}
            <button class="btn sm" data-del-claim="${c.id}">Delete</button>
          </div>
        </div>
      `).join('');
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  async function loadItems() {
    try {
      cachedItems = await api('/api/admin/items');
      renderItemsTable();
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  function renderItemsTable() {
    const q = ($('adminItemSearch').value || '').trim().toLowerCase();
    const rows = cachedItems.filter((i) => !q
      || (i.title || '').toLowerCase().includes(q)
      || (i.campusZone || '').toLowerCase().includes(q)
      || (i.user?.email || '').toLowerCase().includes(q));

    $('adminItemsBody').innerHTML = rows.map((i) => `
      <tr>
        <td class="mono">#${i.id}</td>
        <td><strong>${esc(i.title)}</strong><br><small style="color:var(--text-muted);">${esc(i.category)}</small></td>
        <td>${esc(i.campusZone || 'Main Campus')}<br><small style="color:var(--text-muted);">${esc(i.location || '')}</small></td>
        <td>${esc(i.user?.name || '')}<br><small style="color:var(--text-muted);">${esc(i.user?.email || '')}</small></td>
        <td>
          <select data-item-status="${i.id}" style="padding:6px 8px;font-size:0.8rem;width:auto;">
            ${['LOST', 'FOUND', 'CLAIMED', 'RETURNED'].map((st) => `<option value="${st}" ${i.status === st ? 'selected' : ''}>${st}</option>`).join('')}
          </select>
        </td>
        <td><button class="btn sm danger" data-del-item="${i.id}">Delete</button></td>
      </tr>
    `).join('');
  }

  $('adminItemSearch').addEventListener('input', renderItemsTable);

  async function loadUsers() {
    try {
      const users = await api('/api/admin/users');
      $('adminUsersBody').innerHTML = users.map((u) => {
        const regDisplay = u.registerNumber ? esc(u.registerNumber) : (u.role === 'ADMIN' ? 'Staff Admin' : '—');
        return `
        <tr>
          <td><strong>${esc(u.name || 'Unnamed')}</strong></td>
          <td>${esc(u.email)}<br><small class="mono" style="color:var(--text-muted);">@${esc(u.netId || '')}</small></td>
          <td>${regDisplay}<br><small style="color:var(--text-muted);">${esc(u.department || '')}</small></td>
          <td><span class="campus-pill">${esc(u.role)}</span></td>
          <td><span class="status-badge ${u.active ? 'FOUND' : 'LOST'}">${u.active ? 'ACTIVE' : 'DISABLED'}</span></td>
          <td style="display:flex;gap:6px;flex-wrap:wrap;">
            <button class="btn sm" data-toggle-role="${u.id}" data-next-role="${u.role === 'ADMIN' ? 'USER' : 'ADMIN'}">
              ${u.role === 'ADMIN' ? 'Set USER' : 'Make ADMIN'}
            </button>
            <button class="btn sm danger" data-toggle-active="${u.id}">
              ${u.active ? 'Disable' : 'Enable'}
            </button>
          </td>
        </tr>`;
      }).join('');
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  async function loadAudit() {
    try {
      const logs = await api('/api/admin/audit-logs');
      $('adminAuditBody').innerHTML = logs.map((l) => `
        <tr>
          <td style="white-space:nowrap;">${esc(new Date(l.createdAt).toLocaleString())}</td>
          <td>${esc(l.actorEmail)}</td>
          <td><span class="cat-chip">${esc(l.action)}</span></td>
          <td>${esc(l.details)}</td>
        </tr>
      `).join('');
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  document.body.addEventListener('change', async (e) => {
    const sel = e.target.closest('[data-item-status]');
    if (!sel) return;
    try {
      await api(`/api/admin/items/${sel.dataset.itemStatus}/status`, {
        method: 'PUT',
        body: JSON.stringify({ status: sel.value })
      });
      toast('Item status updated.', 'success');
      loadAnalytics();
    } catch (err) { toast(err.message, 'error'); }
  });

  document.body.addEventListener('click', async (e) => {
    const zoom = e.target.closest('[data-zoom]');
    if (zoom) {
      const safeSrc = mediaUrl(zoom.dataset.zoom);
      if (!safeSrc) return;
      const ov = document.createElement('div');
      ov.className = 'lightbox';
      ov.innerHTML = `<img src="${esc(safeSrc)}" />`;
      ov.addEventListener('click', () => ov.remove());
      document.body.appendChild(ov);
      return;
    }
    const app = e.target.closest('[data-approve]');
    if (app && !app.disabled) {
      app.disabled = true;
      try {
        await api(`/api/admin/claims/${app.dataset.approve}/approve`, { method: 'PUT' });
        toast('Claim approved & handover code generated!', 'success');
        loadClaims();
        loadAnalytics();
      } catch (err) {
        app.disabled = false;
        toast(err.message, 'error');
      }
      return;
    }
    const rej = e.target.closest('[data-reject]');
    if (rej && !rej.disabled) {
      rej.disabled = true;
      try {
        await api(`/api/admin/claims/${rej.dataset.reject}/reject`, { method: 'PUT', body: '{}' });
        toast('Claim rejected.', 'info');
        loadClaims();
        loadAnalytics();
      } catch (err) {
        rej.disabled = false;
        toast(err.message, 'error');
      }
      return;
    }
    const delC = e.target.closest('[data-del-claim]');
    if (delC) {
      if (!confirm('Delete claim permanently?')) return;
      await api(`/api/admin/claims/${delC.dataset.delClaim}`, { method: 'DELETE' });
      toast('Claim deleted.', 'success');
      loadClaims();
      loadAnalytics();
      return;
    }
    const delI = e.target.closest('[data-del-item]');
    if (delI) {
      if (!confirm('Delete item permanently?')) return;
      await api(`/api/admin/items/${delI.dataset.delItem}`, { method: 'DELETE' });
      toast('Item deleted.', 'success');
      loadItems();
      loadAnalytics();
      return;
    }
    const roleBtn = e.target.closest('[data-toggle-role]');
    if (roleBtn) {
      try {
        await api(`/api/admin/users/${roleBtn.dataset.toggleRole}/role`, {
          method: 'PUT',
          body: JSON.stringify({ role: roleBtn.dataset.nextRole })
        });
        toast('User role updated.', 'success');
        loadUsers();
      } catch (err) { toast(err.message, 'error'); }
      return;
    }
    const actBtn = e.target.closest('[data-toggle-active]');
    if (actBtn) {
      try {
        await api(`/api/admin/users/${actBtn.dataset.toggleActive}/toggle-active`, { method: 'PUT' });
        toast('User status toggled.', 'success');
        loadUsers();
      } catch (err) { toast(err.message, 'error'); }
    }
  });

  $('btnRefreshAll').addEventListener('click', loadAnalytics);

  async function downloadCsv(path, filename) {
    try {
      const res = await fetch(`${API_BASE}${path}`, { headers: { Authorization: `Bearer ${token}` } });
      if (!res.ok) throw new Error(`Export failed (${res.status})`);
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      toast(`Downloaded ${filename}`, 'success');
    } catch (err) {
      toast(err.message, 'error');
    }
  }

  $('btnExportItems').addEventListener('click', () => downloadCsv('/api/admin/export/items.csv', 'campus-items-report.csv'));
  $('btnExportClaims').addEventListener('click', () => downloadCsv('/api/admin/export/claims.csv', 'campus-claims-report.csv'));
  $('btnOpenBroadcast').addEventListener('click', () => $('dlgBroadcast').showModal());
  $('btnCloseBroadcast')?.addEventListener('click', () => $('dlgBroadcast').close());
  $('btnCancelBroadcast')?.addEventListener('click', () => $('dlgBroadcast').close());
  $('btnSendBroadcast').addEventListener('click', async () => {
    try {
      const res = await api('/api/admin/broadcast', {
        method: 'POST',
        body: JSON.stringify({
          title: $('bcTitle').value.trim() || 'Campus Helpdesk Alert',
          message: $('bcMessage').value.trim()
        })
      });
      $('dlgBroadcast').close();
      $('bcTitle').value = '';
      $('bcMessage').value = '';
      toast(res.message, 'success');
    } catch (err) {
      toast(err.message, 'error');
    }
  });

  (async () => {
    initTheme();
    const ok = await verifyAdmin();
    if (ok) loadAnalytics();
  })();
})();
