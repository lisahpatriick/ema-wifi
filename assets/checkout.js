const checkoutContent = document.querySelector('#checkout-content');
const checkoutError = document.querySelector('#checkout-error');
const paymentForm = document.querySelector('#payment-form');
const paymentButton = document.querySelector('#submit-payment');
const paymentMessage = document.querySelector('#payment-message');
const mobilePayment = document.querySelector('#mobile-payment');
const cashPayment = document.querySelector('#cash-payment');
const packageId = new URLSearchParams(window.location.search).get('package');
let selectedPlan = null;

document.querySelector('#checkout-year').textContent = new Date().getFullYear();

async function readJson(response) {
  const contentType = response.headers.get('content-type') || '';
  if (!contentType.includes('application/json')) {
    await response.text();
    throw new Error(window.portalText('checkout_load_error'));
  }
  const data = await response.json();
  if (!response.ok) throw new Error(data.error || window.portalText('checkout_load_error'));
  return data;
}

function setCashContactLinks() {
  if (!selectedPlan) return;
  const name = window.portalPackageText('package_duration', selectedPlan.id) || selectedPlan.name;
  const amount = `TSh ${Number(selectedPlan.price).toLocaleString('sw-TZ')}`;
  const contactMessage = `${window.portalText('cash_contact_message')} ${name} — ${amount}.`;
  document.querySelector('#cash-whatsapp').href =
    `https://wa.me/255627253963?text=${encodeURIComponent(contactMessage)}`;
  document.querySelector('#cash-sms').href =
    `sms:+255627253963?body=${encodeURIComponent(contactMessage)}`;
}

function renderSelectedPackage() {
  if (!selectedPlan) return;
  document.querySelector('#checkout-package').textContent =
    window.portalPackageText('package_duration', selectedPlan.id) || selectedPlan.name;
  document.querySelector('#checkout-duration').textContent =
    window.portalPackageText('plan_duration', selectedPlan.id) || selectedPlan.duration;
  document.querySelector('#checkout-price').textContent =
    `TSh ${Number(selectedPlan.price).toLocaleString('sw-TZ')}`;
  setCashContactLinks();
}

document.querySelectorAll('.payment-method').forEach(button => {
  button.addEventListener('click', () => {
    const isCash = button.dataset.method === 'cash';
    document.querySelectorAll('.payment-method').forEach(method => {
      const active = method === button;
      method.classList.toggle('active', active);
      method.setAttribute('aria-pressed', String(active));
    });
    mobilePayment.hidden = isCash;
    cashPayment.hidden = !isCash;
    paymentMessage.textContent = '';
    paymentMessage.classList.remove('error');
  });
});

paymentForm.addEventListener('submit', async event => {
  event.preventDefault();
  paymentMessage.textContent = '';
  paymentMessage.classList.remove('error');
  const phoneInput = document.querySelector('#payment-phone');
  const phone = phoneInput.value.replace(/\D/g, '');
  const referenceInput = document.querySelector('#payment-reference');
  const transactionReference = referenceInput.value.trim().replace(/\s/g, '');

  if (!/^[6789]\d{8}$/.test(phone)) {
    phoneInput.setCustomValidity(window.portalText('phone_invalid'));
    phoneInput.reportValidity();
    phoneInput.addEventListener('input', () => phoneInput.setCustomValidity(''), {once: true});
    return;
  }
  if (transactionReference && !/^[A-Za-z0-9]{6,32}$/.test(transactionReference)) {
    referenceInput.setCustomValidity(window.portalText('reference_invalid'));
    referenceInput.reportValidity();
    referenceInput.addEventListener('input', () => referenceInput.setCustomValidity(''), {once: true});
    return;
  }

  paymentButton.disabled = true;
  paymentMessage.textContent = window.portalText('request_submitting');
  try {
    const response = await fetch('/api/checkout', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({
        packageId: selectedPlan.id,
        phone: `255${phone}`,
        transactionReference
      })
    });
    const result = await readJson(response);
    paymentMessage.textContent =
      `${window.portalText('request_received')} ${result.payment_id}`;
    paymentButton.textContent = window.portalText('request_sent');
  } catch (error) {
    paymentMessage.textContent = error.message || window.portalText('contact_error');
    paymentMessage.classList.add('error');
    paymentButton.disabled = false;
  }
});

document.addEventListener('portal-language-change', renderSelectedPackage);

async function loadSelectedPackage() {
  if (!packageId) {
    checkoutError.textContent = window.portalText('checkout_invalid_package');
    checkoutError.classList.add('error');
    return;
  }
  try {
    const response = await fetch('/api/packages');
    const data = await readJson(response);
    selectedPlan = data.packages.find(plan => plan.id === packageId) || null;
    if (!selectedPlan) {
      checkoutError.textContent = window.portalText('checkout_invalid_package');
      checkoutError.classList.add('error');
      return;
    }
    renderSelectedPackage();
    checkoutError.textContent = '';
    checkoutContent.hidden = false;
  } catch (error) {
    checkoutError.textContent = error.message || window.portalText('checkout_load_error');
    checkoutError.classList.add('error');
  }
}

loadSelectedPackage();
