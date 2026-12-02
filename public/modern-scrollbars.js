/* Application integration; the overlay library knows nothing about EduPixel. */
if (window.OverlayScrollbar && window.ResizeObserver) {
  window.OverlayScrollbar.observe({
    selector: 'html, body.has-desktop-shell, .ui-modal-content, .ui-table-scroll, .ui-toolbar-track, .excel-viewport, .excel-mappings [data-fields], [data-overlay-scroll]',
    label: axis => axis === 'vertical' ? 'پیمایش عمودی' : 'پیمایش افقی'
  });
}
