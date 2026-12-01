const loginForm = document.getElementById('loginForm');
const passwordForm = document.getElementById('passwordForm');
const heading = document.getElementById('heading');
const schoolName = document.getElementById('school-name');
const toast = document.getElementById('error-toast');
const toastMessage = document.getElementById('toast-message');
let passwordRequired;
let toastTimer;

async function request(endpoint, data) {
  const options = data === undefined ? {} : {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data)
  };
  let response;
  try {
    response = await fetch('/api/auth/' + endpoint, options);
  } catch {
    throw new Error('ارتباط با سرور برقرار نشد. دوباره تلاش کنید.');
  }
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = new Error(response.status >= 500 ? 'خطای سرور. دوباره تلاش کنید.' :
      result.error || 'درخواست انجام نشد. دوباره تلاش کنید.');
    error.status = response.status;
    throw error;
  }
  return result;
}

function hideToast() {
  clearTimeout(toastTimer);
  toast.hidden = true;
  toastMessage.textContent = '';
}

function showToast(message) {
  clearTimeout(toastTimer);
  toast.hidden = false;
  toastMessage.textContent = message;
  toastTimer = setTimeout(hideToast, 6000);
}

function setInvalid(input, invalid) {
  input.setAttribute('aria-invalid', String(invalid));
  input.closest('.field').classList.toggle('has-error', invalid);
}

function fieldError(input) {
  const label = input.labels[0].textContent;
  if (input.required && !input.value.trim()) return label + ' را وارد کنید.';
  if (input.minLength > 0 && input.value.length < input.minLength) {
    return 'گذرواژه تازه باید دست‌کم ۱۲ نویسه باشد.';
  }
  if (input.maxLength > 0 && input.value.length > input.maxLength) {
    return 'گذرواژه نباید بیشتر از ۲۵۶ نویسه باشد.';
  }
  return '';
}

function validate(form) {
  const invalid = [];
  for (const input of form.querySelectorAll('input:not(:disabled)')) {
    const message = fieldError(input);
    setInvalid(input, Boolean(message));
    if (message) invalid.push({ input, message });
  }
  if (!invalid.length) return true;
  invalid[0].input.focus();
  showToast(form === loginForm && invalid.length === 2 && !loginForm.elements.username.value.trim() && !loginForm.elements.password.value.trim()
    ? 'نام کاربری و گذرواژه را وارد کنید.'
    : invalid[0].message);
  return false;
}

document.querySelectorAll('form input').forEach(input => {
  input.addEventListener('input', () => {
    if (input.getAttribute('aria-invalid') !== 'true' || fieldError(input)) return;
    setInvalid(input, false);
    if (!input.form.querySelector('[aria-invalid="true"]')) hideToast();
    else if (!toast.hidden) {
      const remaining = input.form.querySelector('[aria-invalid="true"]');
      const message = fieldError(remaining);
      if (message) toastMessage.textContent = message;
    }
  });
});

document.querySelectorAll('[data-password-toggle]').forEach(toggle => {
  const password = document.getElementById(toggle.getAttribute('aria-controls'));
  toggle.addEventListener('click', () => {
    const visible = password.type === 'password';
    password.type = visible ? 'text' : 'password';
    toggle.setAttribute('aria-pressed', String(visible));
    toggle.setAttribute('aria-label', visible ? 'پنهان کردن گذرواژه' : 'نمایش گذرواژه');
    toggle.querySelector('.eye').toggleAttribute('hidden', visible);
    toggle.querySelector('.eye-off').toggleAttribute('hidden', !visible);
  });
});

document.getElementById('toast-close').addEventListener('click', hideToast);

function showPasswordForm() {
  loginForm.hidden = true;
  passwordForm.hidden = false;
  heading.textContent = 'تغییر گذرواژه';
  const current = passwordForm.elements.current_password;
  document.getElementById('firstLoginHint').hidden = !passwordRequired;
  document.getElementById('currentPasswordField').hidden = passwordRequired;
  current.disabled = passwordRequired;
  current.required = !passwordRequired;
  (passwordRequired ? passwordForm.elements.password : current).focus();
}

function enter(profile) {
  passwordRequired = profile.must_change_password;
  if (profile.must_change_password || location.search === '?password') showPasswordForm();
  else location.replace('/');
}

function submit(form, action) {
  form.addEventListener('submit', async event => {
    event.preventDefault();
    const button = form.querySelector('button[type=submit]');
    if (button.disabled || !validate(form)) return;
    hideToast();
    button.disabled = true;
    try {
      await action(Object.fromEntries(new FormData(form)));
      form.reset();
    } catch (error) {
      if (form === loginForm && error.status === 401) {
        setInvalid(loginForm.elements.username, true);
        setInvalid(loginForm.elements.password, true);
      } else if (form === passwordForm && error.status === 403 && !passwordRequired) {
        setInvalid(passwordForm.elements.current_password, true);
      }
      showToast(error.message);
    } finally {
      button.disabled = false;
    }
  });
}

submit(loginForm, async data => enter(await request('login', data)));
submit(passwordForm, async data => {
  await request('password', data);
  location.replace('/');
});

document.getElementById('cancelChange').addEventListener('click', async () => {
  if (!passwordRequired) {
    location.replace('/');
    return;
  }
  try {
    await request('logout', {});
    location.replace('/login.html');
  } catch (error) {
    showToast(error.message);
  }
});

request('school-name').then(settings => {
  if (typeof settings.school_name === 'string') schoolName.textContent = settings.school_name;
}).catch(() => {});
request('session').then(enter).catch(() => {});
