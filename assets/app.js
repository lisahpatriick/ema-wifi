const checkout = document.querySelector('#checkout');
const toast = document.querySelector('#toast');
let selected = null;
document.querySelector('#year').textContent = new Date().getFullYear();
fetch('/api/packages').then(response => response.json()).then(data => {
  document.querySelector('#plan-grid').innerHTML = data.packages.map(plan => `
    <article class="plan-card ${plan.popular ? 'featured' : ''}">
      ${plan.popular ? '<div class="popular-tag">INAPENDWA</div>' : ''}
      <div class="plan-top"><div class="plan-icon ${plan.id}">${plan.id === 'hours12' ? '◷' : plan.id === 'hours24' ? '☀' : '✳'}</div><span class="duration">${plan.duration}</span></div>
      <h3>${plan.name}</h3><p>${plan.description}</p>
      <div class="price"><span class="currency">TSh</span> ${Number(plan.price).toLocaleString('sw-TZ')}<span class="period"> / kifurushi</span></div>
      <button class="choose-button ${plan.popular ? 'primary' : ''}" data-package="${plan.id}">Chagua kifurushi <span aria-hidden="true">→</span></button>
    </article>`).join('');
  document.querySelectorAll('.choose-button[data-package]').forEach(button => button.addEventListener('click', () => {
    selected = data.packages.find(plan => plan.id === button.dataset.package);
    document.querySelector('#selected-name').textContent = selected.name;
    document.querySelector('#selected-duration').textContent = selected.duration;
    document.querySelector('#selected-price').textContent = `TSh ${Number(selected.price).toLocaleString('sw-TZ')}`;
    checkout.showModal();
  }));
}).catch(() => { document.querySelector('#plan-grid').innerHTML = '<p>Imeshindikana kupakia vifurushi. Jaribu tena baada ya kuwasha Java server.</p>'; });
document.querySelector('.close').addEventListener('click', () => checkout.close());
checkout.addEventListener('click', event => { if (event.target === checkout) checkout.close(); });
document.querySelector('#pay-button').addEventListener('click', () => {
  const phone = document.querySelector('#phone').value.replace(/\D/g, '');
  if (!/^[6789]\d{8}$/.test(phone)) {
    document.querySelector('#phone').focus();
    document.querySelector('#phone').setCustomValidity('Weka namba sahihi ya Tanzania, mfano 712345678.');
    document.querySelector('#phone').reportValidity();
    document.querySelector('#phone').addEventListener('input', e => e.target.setCustomValidity(''), { once: true });
    return;
  }
  const button = document.querySelector('#pay-button');
  button.disabled = true;
  fetch('/api/checkout', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({packageId: selected.id, provider: document.querySelector('#provider').value, phone: `255${phone}`})})
    .then(async response => ({response, data: await response.json()}))
    .then(({data}) => { toast.textContent = data.error || 'Ombi limepokelewa.'; toast.classList.add('show'); window.setTimeout(() => toast.classList.remove('show'), 5000); })
    .catch(() => { toast.textContent = 'Imeshindikana kuwasiliana na server. Jaribu tena.'; toast.classList.add('show'); window.setTimeout(() => toast.classList.remove('show'), 5000); })
    .finally(() => { button.disabled = false; });
});
