'use strict';
async function mountUiTemplatePicker(container) {
  if (!container || container.querySelector('[data-ui-template-picker]')) return;
  const section = document.createElement('section');
  section.dataset.uiTemplatePicker = '';
  section.className = 'card section-card ui-settings-section';
  const title = document.createElement('h2');
  title.textContent = 'قالب رابط کاربری';
  const form = document.createElement('form');
  const label = document.createElement('label');
  label.textContent = 'رابط کاربری پیش‌فرض';
  const select = document.createElement('select');
  select.className = 'select ui-template-select';
  select.disabled = true;
  label.append(select);
  const button = document.createElement('button');
  button.type = 'submit';
  button.className = 'btn btn-primary ui-button ui-button--primary';
  button.textContent = 'ذخیره قالب';
  button.disabled = true;
  const status = document.createElement('p');
  status.setAttribute('role', 'status');
  form.append(label, button, status);
  section.append(title, form);
  container.append(section);
  const request = async options => {
    const response = await fetch('/api/ui-settings', options);
    const result = await response.json();
    if (!response.ok) throw new Error(result.error || 'دریافت تنظیمات ناموفق بود.');
    return result;
  };
  try {
    const settings = await request();
    for (const option of settings.templates) select.add(new Option(option.name, option.id));
    select.value = settings.template;
    select.disabled = false;
    status.textContent = 'این تنظیم برای همه دستگاه‌های متصل به سرور اعمال می‌شود.';
    select.addEventListener('change', () => { button.disabled = select.value === settings.template; });
    form.addEventListener('submit', async event => {
      event.preventDefault();
      if (button.disabled) return;
      button.disabled = select.disabled = true;
      try {
        await request({method:'PUT', headers:{'Content-Type':'application/json'}, body:JSON.stringify({template:select.value})});
        location.replace('/');
      } catch (error) {
        status.textContent = error.message;
        select.disabled = false;
        button.disabled = select.value === settings.template;
      }
    });
  } catch (error) { status.textContent = error.message; }
}
