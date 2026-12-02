/* Application integration; the overlay library knows nothing about EduPixel. */
if (window.OverlayScrollbar && window.ResizeObserver) {
  window.OverlayScrollbar.observe({
    selector: 'html, body.has-desktop-shell, .ui-modal-content, .ui-table-scroll, .ui-toolbar-track, .excel-viewport, .excel-mappings [data-fields], [data-overlay-scroll]',
    // These grid states change paint, not scroll geometry or selector membership.
    ignoreMutation: record => record.type === 'attributes' &&
      ((['aria-selected','aria-invalid','aria-checked','tabindex'].includes(record.attributeName) &&
        record.target.closest('.ui-data-grid')) ||
       (record.attributeName === 'd' && record.target.closest('.ui-grid-lines'))),
    label: axis => axis === 'vertical' ? 'پیمایش عمودی' : 'پیمایش افقی'
  });
}
