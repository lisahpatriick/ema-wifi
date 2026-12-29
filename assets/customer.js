const lookupForm = document.querySelector('#service-lookup-form');
const lookupButton = lookupForm.querySelector('button[type="submit"]');
const serviceMessage = document.querySelector('#service-message');
const serviceResult = document.querySelector('#service-result');
let lastService = null;

document.querySelector('#service-year').textContent = new Date().getFullYear();

function renderService(service) {
  lastService = service;
  const packageId = {'Masaa 12': 'hours12', 'Masaa 24': 'hours24', 'Mwezi 1': 'monthly'}[service.packageName];
  document.querySelector('#service-package').textContent =
    window.portalPackageText('package_duration', packageId) || service.packageName;
  document.querySelector('#service-duration').textContent =
    window.portalPackageText('plan_duration', packageId) || service.duration;
  document.querySelector('#service-date').textContent = new Date(service.createdAt)
    .toLocaleString(window.portalLanguage() === 'en' ? 'en-TZ' : 'sw-TZ');
  document.querySelector('#service-amount').textContent = `TSh ${Number(service.amount).toLocaleString('sw-TZ')}`;

  const statusKeys = {
    PENDING: 'service_status_pending',
    CONFIRMED: 'service_status_confirmed',
    REJECTED: 'service_status_rejected'
  };
  const noteKeys = {
    PENDING: 'service_note_pending',
    CONFIRMED: 'service_note_confirmed',
    REJECTED: 'service_note_rejected'
  };
  const status = document.querySelector('#service-status');
  status.className = `service-status status-${service.status.toLowerCase()}`;
  status.textContent = window.portalText(statusKeys[service.status] || 'service_lookup_error');
  document.querySelector('#service-note').textContent =
    window.portalText(noteKeys[service.status] || 'service_lookup_error');

  const paymentProgress = document.querySelector('#payment-progress');
  paymentProgress.classList.remove('is-complete', 'is-pending', 'is-rejected');
  if (service.status === 'CONFIRMED') paymentProgress.classList.add('is-complete');
  else if (service.status === 'REJECTED') paymentProgress.classList.add('is-rejected');
  else paymentProgress.classList.add('is-pending');
  serviceResult.hidden = false;
}

async function lookupService(phone, transactionReference) {
  const response = await fetch('/api/customer/service', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({phone: `255${phone}`, transactionReference})
  });
  let data;
  try {
    data = await response.json();
  } catch (error) {
    throw new Error(window.portalText('service_lookup_error'));
  }
  if (!response.ok) {
    throw new Error(window.portalText(data.code) || window.portalText('service_lookup_error'));
  }
  return data.service;
}

lookupForm.addEventListener('submit', async event => {
  event.preventDefault();
  const phone = document.querySelector('#service-phone').value.replace(/\D/g, '');
  const referenceInput = document.querySelector('#service-reference');
  const transactionReference = referenceInput.value.trim().replace(/\s/g, '');
  serviceMessage.textContent = '';
  serviceResult.hidden = true;

  if (!/^[6789]\d{8}$/.test(phone)
    || transactionReference && !/^[A-Za-z0-9]{6,32}$/.test(transactionReference)) {
    serviceMessage.textContent = window.portalText('service_invalid');
    return;
  }

  lookupButton.disabled = true;
  serviceMessage.textContent = window.portalText('service_searching');
  try {
    const service = await lookupService(phone, transactionReference);
    renderService(service);
    serviceMessage.textContent = '';
  } catch (error) {
    serviceMessage.textContent = error.message;
  } finally {
    lookupButton.disabled = false;
  }
});

document.addEventListener('portal-language-change', () => {
  if (lastService) renderService(lastService);
});
