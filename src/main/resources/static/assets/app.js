(() => {
  const $ = (sel) => document.querySelector(sel);
  const view = $('#view');
  const state = {
    token: localStorage.getItem('token'),
    user: JSON.parse(localStorage.getItem('user') || 'null'),
    tab: 'events'
  };

  /* ---------- helpers ---------- */
  const esc = (v) => String(v ?? '').replace(/[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const money = (v) => 'Rs. ' + Number(v).toLocaleString('en-LK', { minimumFractionDigits: 2 });
  const when = (v) => new Date(v).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' });
  const is = (...roles) => roles.includes(state.user?.role);

  let toastTimer;
  function toast(message, bad = false) {
    const el = $('#toast');
    el.textContent = message;
    el.className = 'show' + (bad ? ' bad' : '');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => (el.className = ''), 5000);
  }

  /* ---------- API (same origin, so it works on localhost, LAN IP and ngrok) ---------- */
  async function api(path, { method = 'GET', body, token = state.token } = {}) {
    const headers = { 'Content-Type': 'application/json', 'ngrok-skip-browser-warning': 'true' };
    if (token) headers.Authorization = 'Bearer ' + token;
    const res = await fetch(path, { method, headers, body: body ? JSON.stringify(body) : undefined });
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (e) { /* not JSON */ }
    if (!res.ok) {
      if (res.status === 401 && token === state.token && state.token && !path.startsWith('/api/auth/')) {
        logout('Session expired or token rejected - please log in again.');
      }
      let message = (data && data.message) || ('HTTP ' + res.status);
      if (data?.details?.length) message += ' - ' + data.details.join('; ');
      const err = new Error(message);
      err.status = res.status;
      throw err;
    }
    return data;
  }

  const fail = (err) => toast((err.status ? err.status + ': ' : '') + err.message, true);

  /* ---------- dialog form ---------- */
  let dialogSave;
  function openForm(title, fields, onSave) {
    $('#dialog-title').textContent = title;
    $('#dialog-error').textContent = '';
    $('#dialog-fields').innerHTML = fields.map((f) => {
      const control = f.options
        ? `<select name="${f.name}">${f.options.map((o) => `<option ${o === f.value ? 'selected' : ''}>${o}</option>`).join('')}</select>`
        : `<input name="${f.name}" type="${f.type || 'text'}" value="${esc(f.value)}" ${f.optional ? '' : 'required'} ${f.min !== undefined ? `min="${f.min}"` : ''}>`;
      return `<label>${esc(f.label)}${control}</label>`;
    }).join('');
    dialogSave = onSave;
    $('#dialog').showModal();
  }
  $('#dialog-cancel').onclick = () => $('#dialog').close();
  $('#dialog-form').onsubmit = async (e) => {
    e.preventDefault();
    try {
      await dialogSave(Object.fromEntries(new FormData(e.target)));
      $('#dialog').close();
      toast('Saved');
      render();
    } catch (err) {
      $('#dialog-error').textContent = (err.status ? err.status + ': ' : '') + err.message;
    }
  };

  /* ---------- session ---------- */
  function logout(message) {
    state.token = state.user = null;
    localStorage.removeItem('token');
    localStorage.removeItem('user');
    $('#dialog').close();
    render();
    if (message) toast(message, true);
  }
  $('#logout').onclick = () => logout();

  async function login(username, password) {
    const data = await api('/api/auth/login', { method: 'POST', body: { username, password }, token: null });
    state.token = data.token;
    state.user = { username: data.username, fullName: data.fullName, role: data.role };
    state.tab = 'events';
    localStorage.setItem('token', state.token);
    localStorage.setItem('user', JSON.stringify(state.user));
    render();
  }

  function renderAuth(register = false) {
    view.innerHTML = `
      <form class="card auth">
        <h3>${register ? 'Create account' : 'Log in'}</h3>
        ${register ? '<label>Full name<input name="fullName" required></label>' : ''}
        <label>Username<input name="username" required autocapitalize="none" autocomplete="username"></label>
        <label>Password<input name="password" type="password" required autocomplete="current-password"></label>
        <button type="submit">${register ? 'Register' : 'Log in'}</button>
        <p><button type="button" class="secondary" id="switch">${register ? 'Back to log in' : 'Register as a customer'}</button></p>
        ${register ? '' : `<p class="muted">Demo accounts</p>
        <div class="row">
          <button type="button" class="secondary" data-demo="admin">Admin</button>
          <button type="button" class="secondary" data-demo="organizer">Organizer</button>
          <button type="button" class="secondary" data-demo="customer">Customer</button>
        </div>`}
      </form>`;
    const form = view.querySelector('form');
    $('#switch').onclick = () => renderAuth(!register);
    view.querySelectorAll('[data-demo]').forEach((b) => (b.onclick = () => {
      form.username.value = b.dataset.demo;
      form.password.value = b.dataset.demo + '123';
    }));
    form.onsubmit = async (e) => {
      e.preventDefault();
      const body = Object.fromEntries(new FormData(form));
      try {
        if (register) {
          await api('/api/auth/register', { method: 'POST', body, token: null });
          toast('Account created - please log in');
          renderAuth(false);
        } else {
          await login(body.username, body.password);
        }
      } catch (err) { fail(err); }
    };
  }

  /* ---------- events ---------- */
  async function showEvents(keyword = '') {
    const events = await api('/api/events?keyword=' + encodeURIComponent(keyword));
    view.innerHTML = `
      <form class="row toolbar">
        <input name="keyword" placeholder="Search events..." value="${esc(keyword)}">
        <button class="secondary">Search</button>
        ${is('ADMIN', 'ORGANIZER') ? '<button type="button" id="new">+ New event</button>' : ''}
      </form>
      <div class="grid">${events.map((ev) => {
        const booked = ev.totalSeats - ev.availableSeats;
        const canEdit = is('ADMIN') || (is('ORGANIZER') && ev.organizerUsername === state.user.username);
        return `<article class="card">
          <div class="row between"><h3>${esc(ev.name)}</h3>
            <span class="badge ${ev.availableSeats ? 'ok' : 'bad'}">${ev.availableSeats} available</span></div>
          <p class="muted">📍 ${esc(ev.venue)}</p>
          <p class="muted">🕒 ${when(ev.eventDate)}</p>
          <p class="muted">👤 ${esc(ev.organizerUsername)}</p>
          <p>${esc(ev.description)}</p>
          <meter min="0" max="${ev.totalSeats}" value="${booked}"></meter>
          <div class="row between"><span class="muted">${booked}/${ev.totalSeats} booked</span><strong>${money(ev.ticketPrice)}</strong></div>
          <div class="row">
            ${is('CUSTOMER') ? `<button data-book="${ev.id}">Book</button>` : ''}
            ${canEdit ? `<button class="secondary" data-edit="${ev.id}">Edit</button>` : ''}
            ${is('ADMIN') ? `<button class="danger" data-delete="${ev.id}">Delete</button>` : ''}
          </div>
        </article>`;
      }).join('') || '<p class="muted">No events found.</p>'}</div>`;

    view.querySelector('form').onsubmit = (e) => {
      e.preventDefault();
      showEvents(e.target.keyword.value).catch(fail);
    };

    const eventForm = (ev) => openForm(ev ? 'Edit event' : 'New event', [
      { name: 'name', label: 'Name', value: ev?.name },
      { name: 'description', label: 'Description', value: ev?.description, optional: true },
      { name: 'venue', label: 'Venue', value: ev?.venue },
      { name: 'eventDate', label: 'Date and time', type: 'datetime-local', value: ev?.eventDate?.slice(0, 16) },
      { name: 'totalSeats', label: 'Total seats', type: 'number', min: 1, value: ev?.totalSeats },
      { name: 'ticketPrice', label: 'Ticket price (Rs.)', type: 'number', min: 0, value: ev?.ticketPrice }
    ], (body) => api(ev ? '/api/events/' + ev.id : '/api/events', { method: ev ? 'PUT' : 'POST', body }));

    if ($('#new')) $('#new').onclick = () => eventForm();
    const find = (id) => events.find((ev) => ev.id === id);
    view.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => eventForm(find(b.dataset.edit))));
    view.querySelectorAll('[data-book]').forEach((b) => (b.onclick = () => openForm(
      'Book: ' + find(b.dataset.book).name,
      [{ name: 'seats', label: 'Seats (1-10)', type: 'number', min: 1, value: 1 }],
      (body) => api('/api/reservations', { method: 'POST', body: { eventId: b.dataset.book, seats: Number(body.seats) } })
    )));
    view.querySelectorAll('[data-delete]').forEach((b) => (b.onclick = async () => {
      if (!confirm('Delete this event?')) return;
      try {
        await api('/api/events/' + b.dataset.delete, { method: 'DELETE' });
        toast('Event deleted');
        render();
      } catch (err) { fail(err); }
    }));
  }

  /* ---------- reservations ---------- */
  async function showReservations() {
    const list = await api(is('CUSTOMER') ? '/api/reservations/my' : '/api/reservations');
    view.innerHTML = `<h2>${is('CUSTOMER') ? 'My bookings' : 'Reservations'}</h2>
      <div class="grid">${list.map((r) => `
        <article class="card">
          <div class="row between"><h3>${esc(r.eventName)}</h3>
            <span class="badge ${r.status === 'CONFIRMED' ? 'ok' : 'bad'}">${r.status}</span></div>
          <p class="muted">${esc(r.reservationCode)} · ${esc(r.customerUsername)}</p>
          <p class="muted">${when(r.createdAt)}</p>
          <p>${r.seats} seat(s) · <strong>${money(r.totalAmount)}</strong></p>
          ${r.status === 'CONFIRMED' && is('CUSTOMER', 'ADMIN') ? `<div class="row">
            <button class="secondary" data-change="${r.id}">Change seats</button>
            <button class="danger" data-cancel="${r.id}">Cancel</button></div>` : ''}
        </article>`).join('') || '<p class="muted">No reservations yet.</p>'}</div>`;

    view.querySelectorAll('[data-change]').forEach((b) => (b.onclick = () => openForm(
      'Change seats',
      [{ name: 'seats', label: 'Seats (1-10)', type: 'number', min: 1, value: list.find((r) => r.id === b.dataset.change).seats }],
      (body) => api('/api/reservations/' + b.dataset.change, { method: 'PUT', body: { seats: Number(body.seats) } })
    )));
    view.querySelectorAll('[data-cancel]').forEach((b) => (b.onclick = async () => {
      if (!confirm('Cancel this reservation?')) return;
      try {
        await api('/api/reservations/' + b.dataset.cancel, { method: 'DELETE' });
        toast('Reservation cancelled - seats released');
        render();
      } catch (err) { fail(err); }
    }));
  }

  /* ---------- admin ---------- */
  async function showStatistics() {
    const s = await api('/api/admin/stats');
    view.innerHTML = '<h2>Statistics</h2><div class="grid">' + [
      ['Users', s.totalUsers], ['Events', s.totalEvents], ['Reservations', s.totalReservations],
      ['Tickets sold', s.ticketsSold], ['Revenue', money(s.totalRevenue)]
    ].map(([label, value]) => `<div class="card stat">${label}<strong>${value}</strong></div>`).join('') + '</div>';
  }

  async function showUsers() {
    const users = await api('/api/admin/users');
    view.innerHTML = `
      <div class="row between toolbar"><h2>Users</h2><button id="new">+ New user</button></div>
      <div class="table-wrap"><table>
        <tr><th>Username</th><th>Full name</th><th>Role</th><th>Actions</th></tr>
        ${users.map((u) => `<tr><td>${esc(u.username)}</td><td>${esc(u.fullName)}</td><td>${u.role}</td>
          <td><button class="secondary" data-edit="${u.id}">Edit</button>
              <button class="danger" data-delete="${u.id}">Delete</button></td></tr>`).join('')}
      </table></div>`;

    const roles = ['CUSTOMER', 'ORGANIZER', 'ADMIN'];
    // sent with the admin token, which allows creating ORGANIZER and ADMIN accounts
    $('#new').onclick = () => openForm('New user', [
      { name: 'username', label: 'Username' },
      { name: 'fullName', label: 'Full name' },
      { name: 'password', label: 'Password', type: 'password' },
      { name: 'role', label: 'Role', options: roles }
    ], (body) => api('/api/auth/register', { method: 'POST', body }));

    view.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => {
      const u = users.find((x) => x.id === b.dataset.edit);
      openForm('Edit ' + u.username, [
        { name: 'fullName', label: 'Full name', value: u.fullName },
        { name: 'role', label: 'Role', options: roles, value: u.role },
        { name: 'password', label: 'New password (blank = unchanged)', type: 'password', optional: true }
      ], (body) => api('/api/admin/users/' + u.id, { method: 'PUT', body: { ...body, password: body.password || null } }));
    }));
    view.querySelectorAll('[data-delete]').forEach((b) => (b.onclick = async () => {
      if (!confirm('Delete this user?')) return;
      try {
        await api('/api/admin/users/' + b.dataset.delete, { method: 'DELETE' });
        toast('User deleted');
        render();
      } catch (err) { fail(err); }
    }));
  }

  /* ---------- JWT inspector ---------- */
  const decodePart = (part) => JSON.parse(new TextDecoder().decode(
    Uint8Array.from(atob(part.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0))));
  const encodePart = (obj) => btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify(obj))))
    .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

  function showJwt() {
    const [header, payload, signature] = state.token.split('.');
    const claims = decodePart(payload);
    view.innerHTML = `<div class="card">
      <h3>JWT inspector</h3>
      <p class="muted">Token</p><pre>${esc(state.token)}</pre>
      <p class="muted">Header</p><pre>${esc(JSON.stringify(decodePart(header), null, 2))}</pre>
      <p class="muted">Payload</p><pre>${esc(JSON.stringify(claims, null, 2))}</pre>
      <p class="muted">Expires: ${when(claims.exp * 1000)}</p>
      <button id="tamper">Tamper (change role to ADMIN) and send</button>
      <pre id="result" hidden></pre>
    </div>`;
    $('#tamper').onclick = async () => {
      // same header and signature, different payload, so the signature no longer matches
      const forged = [header, encodePart({ ...claims, role: 'ADMIN', tampered: true }), signature].join('.');
      let outcome;
      try {
        await api('/api/events', { token: forged });
        outcome = 'Accepted (this should not happen)';
      } catch (err) {
        outcome = `Server answered ${err.status}: ${err.message}`;
      }
      $('#result').hidden = false;
      $('#result').textContent = 'Tampered token:\n' + forged + '\n\n' + outcome;
    };
  }

  /* ---------- navigation ---------- */
  const tabs = [
    { id: 'events', label: '🎫 Events', show: () => showEvents() },
    { id: 'reservations', label: '📋 Reservations', show: showReservations },
    { id: 'stats', label: '📊 Statistics', show: showStatistics, roles: ['ADMIN'] },
    { id: 'users', label: '👥 Users', show: showUsers, roles: ['ADMIN'] },
    { id: 'jwt', label: '🔑 JWT', show: showJwt }
  ];

  async function render() {
    const loggedIn = Boolean(state.token && state.user);
    $('#userbox').hidden = $('#tabs').hidden = !loggedIn;
    if (!loggedIn) return renderAuth();
    $('#who').textContent = `${state.user.username} · ${state.user.role}`;
    const allowed = tabs.filter((t) => !t.roles || is(...t.roles));
    const current = allowed.find((t) => t.id === state.tab) || allowed[0];
    $('#tabs').innerHTML = allowed.map((t) =>
      `<button data-tab="${t.id}" class="${t === current ? 'active' : ''}">${t.label}</button>`).join('');
    $('#tabs').querySelectorAll('button').forEach((b) => (b.onclick = () => {
      state.tab = b.dataset.tab;
      render();
    }));
    try { await current.show(); } catch (err) { if (state.token) fail(err); }
  }

  render();
})();
