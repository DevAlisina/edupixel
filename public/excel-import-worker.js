'use strict';
importScripts('/vendor/sheetjs-0.20.3.min.js');
let workbook;
self.onmessage = ({data}) => {
  try {
    if (data.type === 'open') {
      workbook = XLSX.read(data.buffer, {cellHTML:false, cellFormula:false, bookVBA:false, cellDates:false, nodim:true});
      self.postMessage({type:'opened', sheets:workbook.SheetNames.map((name,index) => ({
        name, hidden:!!workbook.Workbook?.Sheets?.[index]?.Hidden
      }))});
    } else if (data.type === 'sheet') {
      const sheet = workbook.Sheets[data.name];
      if (!sheet) throw new Error('صفحه اکسل یافت نشد.');
      const bounds = XLSX.utils.decode_range(sheet['!ref'] || 'A1');
      if (bounds.e.r >= 100000 || bounds.e.c >= 16384)
        throw new Error('محدوده این صفحه بیش از ظرفیت پیش‌نمایش است.');
      const cells = {};
      let count = 0;
      for (const key of Object.keys(sheet)) {
        if (key.startsWith('!')) continue;
        const cell = sheet[key];
        if (cell.t === 'e' || cell.v == null) continue;
        if (++count > 300000) throw new Error('تعداد خانه‌های پر این صفحه بیش از ظرفیت پیش‌نمایش است.');
        const address = XLSX.utils.decode_cell(key);
        cells[address.r + ':' + address.c] = String(cell.w ?? cell.v);
      }
      self.postMessage({type:'sheet', name:data.name, rows:bounds.e.r+1, cols:bounds.e.c+1, cells, merges:sheet['!merges'] || []});
    }
  } catch (error) {
    self.postMessage({type:'error', message:error.message || 'خواندن فایل اکسل ممکن نشد.'});
  }
};
