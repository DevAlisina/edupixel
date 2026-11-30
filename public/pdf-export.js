'use strict';

function bindPdfExport(printButton, beforeExport) {
  const button = document.getElementById('exportPdf');
  const status = document.getElementById('pdfExportStatus');
  const nativePdf = window.EduPixel?.pdf;
  let busy = false;

  function sync() {
    if (button) button.disabled = printButton.disabled || busy;
  }

  if (!button || typeof nativePdf?.export !== 'function') return { sync() {} };
  button.hidden = false;
  sync();

  button.addEventListener('click', async () => {
    if (printButton.disabled || busy) return;
    busy = true;
    sync();
    button.setAttribute('aria-busy', 'true');
    status.textContent = '';
    try {
      await document.fonts.ready;
      await Promise.all([...document.querySelectorAll('.report-page img[src], .a5-page img[src]')]
        .map(image => image.decode().catch(() => {})));
      if (printButton.disabled) return;
      beforeExport();
      const result = await nativePdf.export({
        pageSize: button.dataset.pageSize,
        orientation: button.dataset.orientation,
        suggestedFileName: button.dataset.fileName
      });
      if (result.status === 'saved') status.textContent = 'فایل PDF ذخیره شد.';
      else if (result.status !== 'cancelled') throw new Error('Unexpected PDF export result');
    } catch (error) {
      status.textContent = error?.message === 'PDF_EXTENSION_REQUIRED'
        ? 'نام فایل باید با پسوند PDF باشد.'
        : error?.message === 'PDF_EXPORT_BUSY'
          ? 'عملیات ذخیرهٔ دیگری در حال اجراست.'
          : 'ذخیرهٔ فایل PDF ناموفق بود.';
    } finally {
      busy = false;
      button.removeAttribute('aria-busy');
      sync();
    }
  });
  return { sync };
}
