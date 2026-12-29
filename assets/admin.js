const authSection = document.querySelector('#auth-section');
const registerForm = document.querySelector('#register-form');
const loginForm = document.querySelector('#login-form');
const passwordInput = document.querySelector('#admin-password');
const loginMessage = document.querySelector('#login-message');
const registerMessage = document.querySelector('#register-message');
const dashboard = document.querySelector('#dashboard');
const logoutButton = document.querySelector('#logout');
const refreshButton = document.querySelector('#refresh');
const ownerBadge = document.querySelector('#owner-badge');
const message = document.querySelector('#message');
const adminsNav = document.querySelector('#admins-nav');
const addAdminForm = document.querySelector('#add-admin-form');
const adminsMessage = document.querySelector('#admins-message');
let adminToken = '';
let currentAdminRole = '';

async function readResponse(response) {
  if (!(response.headers.get('content-type') || '').includes('application/json')) {
    const body = await response.text();
    if (response.status === 404) throw new Error(window.portalText('server_outdated'));
    throw new Error(body || window.portalText('request_failed'));
  }
  const data = await response.json();
  if (!response.ok) throw new Error(data.error || window.portalText('request_failed'));
  return data;
}

async function request(path, options = {}) {
  const response = await fetch(path, {
    ...options,
    headers: {...options.headers, Authorization: `Bearer ${adminToken}`}
  });
  return readResponse(response);
}

async function checkRegistration() {
  try {
    const response = await fetch('/api/admin/setup');
    const setup = await readResponse(response);
    registerForm.hidden = setup.registered;
    loginForm.hidden = !setup.registered;
    if (setup.registered) {
      document.querySelector('#auth-title').textContent = window.portalText('login_title');
      document.querySelector('#auth-description').textContent = `${window.portalText('owner_prefix')} ${setup.ownerName}. ${window.portalText('login_description_suffix')}`;
    } else {
      document.querySelector('#auth-title').textContent = window.portalText('register_title');
      document.querySelector('#auth-description').textContent = window.portalText('register_description');
    }
  } catch (error) {
    document.querySelector('#auth-title').textContent = window.portalText('dashboard_unavailable');
    document.querySelector('#auth-description').textContent = error.message;
    registerForm.hidden = true;
    loginForm.hidden = true;
  }
}

function statusLabel(status) {
  if (status === 'PENDING') return window.portalText('pending_status');
  if (status === 'CONFIRMED') return window.portalText('confirmed_status');
  return window.portalText('rejected_status');
}

function emptyRow(body, columns, text) {
  const row = document.createElement('tr');
  const cell = document.createElement('td');
  cell.colSpan = columns;
  cell.className = 'empty-cell';
  cell.textContent = text;
  row.append(cell);
  body.replaceChildren(row);
}

function makeCell(text, className = '') {
  const cell = document.createElement('td');
  cell.textContent = text;
  if (className) cell.className = className;
  return cell;
}

function renderPaymentRows(body, payments) {
  if (payments.length === 0) {
    emptyRow(body, 7, window.portalText('no_payments'));
    return;
  }
  body.replaceChildren();
  payments.slice().reverse().forEach(payment => {
    const packageId = {'Masaa 12': 'hours12', 'Masaa 24': 'hours24', 'Mwezi 1': 'monthly'}[payment.packageName];
    const packageName = window.portalPackageText('package_duration', packageId) || payment.packageName;
    const duration = window.portalPackageText('plan_duration', packageId) || payment.duration;
    const row = document.createElement('tr');
    row.append(
      makeCell(new Date(payment.createdAt).toLocaleString(window.portalLanguage() === 'en' ? 'en-TZ' : 'sw-TZ')),
      makeCell(`${packageName} (${duration})`),
      makeCell(`TSh ${Number(payment.amount).toLocaleString('sw-TZ')}`),
      makeCell(`+${payment.phone}`),
      makeCell(payment.transactionReference || window.portalText('not_provided')),
      makeCell(statusLabel(payment.status), `status status-${payment.status.toLowerCase()}`)
    );
    const actions = makeCell('');
    actions.className = 'actions';
    if (payment.status === 'PENDING') {
      [['confirm', window.portalText('confirm'), ''], ['reject', window.portalText('reject'), 'reject']].forEach(([action, label, className]) => {
        const button = document.createElement('button');
        button.type = 'button';
        button.textContent = label;
        button.className = className;
        button.addEventListener('click', () => updatePayment(payment.id, action));
        actions.append(button);
      });
    } else {
      actions.textContent = '—';
    }
    row.append(actions);
    body.append(row);
  });
}

function renderCustomers(customers) {
  const body = document.querySelector('#customers');
  if (customers.length === 0) {
    emptyRow(body, 6, window.portalText('no_customers'));
    return;
  }
  body.replaceChildren();
  customers.slice().reverse().forEach(customer => {
    const row = document.createElement('tr');
    row.append(
      makeCell(customer.phone),
      makeCell(window.portalText('customer_role_value')),
      makeCell(String(customer.payments)),
      makeCell(String(customer.confirmedPayments)),
      makeCell(String(customer.pendingPayments)),
      makeCell(new Date(customer.lastSeen).toLocaleString(window.portalLanguage() === 'en' ? 'en-TZ' : 'sw-TZ'))
    );
    body.append(row);
  });
}

function renderAdmins(admins) {
  const body = document.querySelector('#admins');
  if (admins.length === 0) {
    emptyRow(body, 2, window.portalText('no_admins'));
    return;
  }
  body.replaceChildren();
  admins.forEach(admin => {
    const row = document.createElement('tr');
    row.append(
      makeCell(admin.name),
      makeCell(window.portalText(admin.role === 'OWNER' ? 'owner_role' : 'admin_role'))
    );
    body.append(row);
  });
}

function renderPackages(packages) {
  const body = document.querySelector('#packages');
  body.replaceChildren();
  packages.forEach(plan => {
    const row = document.createElement('tr');
    row.append(
      makeCell(window.portalPackageText('package_duration', plan.id) || plan.name),
      makeCell(window.portalPackageText('plan_duration', plan.id) || plan.duration),
      makeCell(`TSh ${Number(plan.price).toLocaleString('sw-TZ')}`),
      makeCell(window.portalPackageText('plan_description', plan.id) || plan.description)
    );
    body.append(row);
  });
}

function showDashboard(data) {
  authSection.hidden = true;
  dashboard.hidden = false;
  logoutButton.hidden = false;
  ownerBadge.hidden = false;
  const accountRole = data.role === 'OWNER' ? window.portalText('owner_role') : window.portalText('admin_role');
  currentAdminRole = data.role;
  adminsNav.hidden = data.role !== 'OWNER';
  ownerBadge.textContent = `${data.ownerName || accountRole} · ${accountRole}`;
  document.querySelector('#sidebar-current-role').textContent = accountRole;
  document.querySelector('#welcome-owner').textContent = `${window.portalText('welcome_owner_prefix')} ${data.ownerName || window.portalText('owner_role')}. ${window.portalText('welcome_owner_suffix')}`;
  document.querySelector('#stat-customers').textContent = data.customers.toLocaleString('sw-TZ');
  document.querySelector('#stat-pending').textContent = data.pendingPayments.toLocaleString('sw-TZ');
  document.querySelector('#stat-confirmed').textContent = data.confirmedPayments.toLocaleString('sw-TZ');
  document.querySelector('#stat-revenue').textContent = `TSh ${data.confirmedRevenue.toLocaleString('sw-TZ')}`;
  document.querySelector('#sms-status').textContent = window.portalText(data.smsConfigured ? 'connected' : 'not_connected');
  document.querySelector('#router-status').textContent = window.portalText(data.routerConfigured ? 'connected' : 'not_connected');
  document.querySelector('#gateway-status').textContent = window.portalText(data.paymentGatewayConfigured ? 'connected' : 'not_connected');
  const notices = [];
  if (!data.paymentGatewayConfigured) notices.push(window.portalText('gateway_warning'));
  if (!data.routerConfigured) notices.push(window.portalText('router_warning'));
  document.querySelector('#service-notice').textContent = notices.join(' ');
  document.querySelector('#service-notice').hidden = notices.length === 0;
}

async function loadDashboard() {
  const [summary, paymentData, customerData, packageData] = await Promise.all([
    request('/api/admin/dashboard'),
    request('/api/admin/payments'),
    request('/api/admin/customers'),
    fetch('/api/packages').then(readResponse)
  ]);
  const adminData = summary.role === 'OWNER' ? await request('/api/admin/users') : null;
  showDashboard(summary);
  const payments = paymentData.payments;
  renderPaymentRows(document.querySelector('#payments'), payments);
  renderPaymentRows(document.querySelector('#recent-payments'), payments.slice(-5));
  renderCustomers(customerData.customers);
  renderPackages(packageData.packages);
  if (adminData) renderAdmins(adminData.admins);
}

async function login(password) {
  const response = await fetch('/api/admin/login', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({password})
  });
  const session = await readResponse(response);
  adminToken = session.token;
  try {
    await loadDashboard();
  } catch (error) {
    adminToken = '';
    throw error;
  }
}

async function updatePayment(id, action) {
  const confirmText = action === 'confirm'
    ? window.portalText('confirm_payment_prompt')
    : window.portalText('reject_payment_prompt');
  if (!window.confirm(confirmText)) return;
  message.textContent = '';
  try {
    await request(`/api/admin/payments/${id}/${action}`, {method: 'POST'});
    await loadDashboard();
  } catch (error) {
    message.textContent = error.message;
  }
}

registerForm.addEventListener('submit', async event => {
  event.preventDefault();
  registerMessage.textContent = '';
  const ownerName = document.querySelector('#owner-name').value.trim();
  const password = document.querySelector('#register-password').value;
  let registered = false;
  try {
    const response = await fetch('/api/admin/register', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({ownerName, password})
    });
    await readResponse(response);
    registered = true;
    await login(password);
  } catch (error) {
    registerMessage.textContent = error.message;
    if (registered) checkRegistration();
  }
});

loginForm.addEventListener('submit', async event => {
  event.preventDefault();
  loginMessage.textContent = '';
  try {
    await login(passwordInput.value);
  } catch (error) {
    loginMessage.textContent = error.message;
  }
});

addAdminForm.addEventListener('submit', async event => {
  event.preventDefault();
  adminsMessage.textContent = '';
  delete adminsMessage.dataset.i18n;
  const name = document.querySelector('#new-admin-name').value.trim();
  const password = document.querySelector('#new-admin-password').value;
  try {
    await request('/api/admin/users', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({name, password})
    });
    addAdminForm.reset();
    adminsMessage.dataset.i18n = 'admin_created';
    adminsMessage.textContent = window.portalText('admin_created');
    await loadDashboard();
  } catch (error) {
    adminsMessage.textContent = error.message;
  }
});

document.querySelectorAll('.nav-item').forEach(button => {
  button.addEventListener('click', () => {
    document.querySelectorAll('.nav-item').forEach(item => item.classList.toggle('active', item === button));
    document.querySelectorAll('.view-panel').forEach(panel => {
      panel.hidden = panel.dataset.panel !== button.dataset.view;
    });
    document.querySelector('#view-title').textContent = button.textContent;
  });
});

document.querySelectorAll('[data-go]').forEach(button => {
  button.addEventListener('click', () => {
    document.querySelector(`.nav-item[data-view="${button.dataset.go}"]`).click();
  });
});

refreshButton.addEventListener('click', async () => {
  message.textContent = '';
  try {
    await loadDashboard();
  } catch (error) {
    message.textContent = error.message;
  }
});

logoutButton.addEventListener('click', async () => {
  const token = adminToken;
  try {
    if (token) {
      await fetch('/api/admin/logout', {method: 'POST', headers: {Authorization: `Bearer ${token}`}});
    }
  } catch (error) {
    loginMessage.textContent = error.message;
  }
  adminToken = '';
  passwordInput.value = '';
  dashboard.hidden = true;
  authSection.hidden = false;
  logoutButton.hidden = true;
  ownerBadge.hidden = true;
  adminsNav.hidden = true;
  checkRegistration();
});

document.addEventListener('portal-language-change', () => {
  const activeNavigation = document.querySelector('.nav-item.active');
  if (activeNavigation) document.querySelector('#view-title').textContent = activeNavigation.textContent;
  if (currentAdminRole) {
    document.querySelector('#sidebar-current-role').textContent = window.portalText(
      currentAdminRole === 'OWNER' ? 'owner_role' : 'admin_role'
    );
  }
  if (dashboard.hidden) {
    checkRegistration();
  } else if (adminToken) {
    loadDashboard().catch(error => {
      message.textContent = error.message;
    });
  }
});

checkRegistration();
