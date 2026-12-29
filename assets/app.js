document.querySelector('#year').textContent = new Date().getFullYear();

const heroSlides = Array.from(document.querySelectorAll('#hero-slides img'));
const availableSlides = [];
let slideIndex = 0;

function showHeroSlide(index) {
  if (availableSlides.length === 0) return;
  if (!availableSlides.includes(index)) index = availableSlides[0];
  slideIndex = availableSlides.indexOf(index);
  heroSlides.forEach(image => image.classList.remove('active'));
  const activeImage = heroSlides[index];
  if (activeImage?.isConnected) activeImage.classList.add('active');
  document.querySelector('.hero-art')?.classList.add('has-photo');
}

function registerHeroSlide(index) {
  if (availableSlides.includes(index)) return;
  availableSlides.push(index);
  availableSlides.sort((a, b) => a - b);
  if (availableSlides.length === 1) showHeroSlide(availableSlides[0]);
}

heroSlides.forEach((image, index) => {
  image.addEventListener('load', () => registerHeroSlide(index));
  image.addEventListener('error', () => image.remove());
  if (image.complete && image.naturalWidth > 0) registerHeroSlide(index);
  else if (image.complete) image.remove();
});

window.setInterval(() => {
  if (availableSlides.length > 1) {
    slideIndex = (slideIndex + 1) % availableSlides.length;
    showHeroSlide(availableSlides[slideIndex]);
  }
}, 4500);

function renderPackages(plans) {
  document.querySelector('#plan-grid').innerHTML = plans.map(plan => `
    <article class="plan-card">
      <div class="plan-top"><div class="plan-icon ${plan.id}">${plan.id === 'hours12' ? '◷' : plan.id === 'hours24' ? '☀' : '✳'}</div><span class="duration">${window.portalPackageText('plan_duration', plan.id) || plan.duration}</span></div>
      <h3>${window.portalPackageText('package_duration', plan.id) || plan.name}</h3><p>${window.portalPackageText('plan_description', plan.id) || plan.description}</p>
      <div class="price"><span class="currency">TSh</span> ${Number(plan.price).toLocaleString('sw-TZ')}<span class="period"> ${window.portalText('package_period')}</span></div>
      <button class="choose-button" data-package="${plan.id}">${window.portalText('choose_button')} <span aria-hidden="true">→</span></button>
    </article>`).join('');
  document.querySelectorAll('.choose-button[data-package]').forEach(button => button.addEventListener('click', () => {
      window.location.href = `/checkout?package=${encodeURIComponent(button.dataset.package)}`;
  }));
}

let packageData;
fetch('/api/packages').then(response => response.json()).then(data => {
  packageData = data.packages;
  renderPackages(packageData);
}).catch(() => {
  const packageGrid = document.querySelector('#plan-grid');
  packageGrid.dataset.i18n = 'package_error';
  packageGrid.textContent = window.portalText('package_error');
});
document.addEventListener('portal-language-change', () => {
  if (packageData) renderPackages(packageData);
});
