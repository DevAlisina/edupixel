'use strict';
let excelImportCleanup = null;
function closeExcelImport() {
  if (excelImportCleanup) excelImportCleanup();
  excelImportCleanup = null;
}

const ExcelMapping = (() => {
  const colName = c => {
    let label = '';
    for (c++; c > 0; c = Math.floor((c-1)/26)) label = String.fromCharCode(65+(c-1)%26)+label;
    return label;
  };
  const colIndex = label => [...label.toUpperCase()].reduce((n,ch)=>n*26+ch.charCodeAt(0)-64,0)-1;
  function range(text) {
    const match = /^([A-Z]+)(\d+):([A-Z]+)(\d+)$/i.exec(text.trim());
    if (!match) throw new Error('محدوده را مانند B8:B62 وارد کنید.');
    const [a,b] = [colIndex(match[1]),colIndex(match[3])];
    const [r,s] = [Number(match[2])-1,Number(match[4])-1];
    return {c0:Math.min(a,b),c1:Math.max(a,b),r0:Math.min(r,s),r1:Math.max(r,s)};
  }
  const address = r => colName(r.c0)+(r.r0+1)+':'+colName(r.c1)+(r.r1+1);
  function extract(keys, mappings, cells, start, end) {
    if (!Number.isInteger(start) || !Number.isInteger(end) || start<0 || end<start || end-start>=1000)
      throw new Error('محدوده باید بین ۱ تا ۱۰۰۰ ردیف باشد.');
    const rows = [];
    for (let r=start;r<=end;r++) {
      const values = keys.map(key => {
        const mapped = mappings[key];
        if (!mapped) return '';
        const parts = [];
        for (let c=mapped.c0;c<=mapped.c1;c++) {
          const value = String(cells[r+':'+c] ?? '').replace(/[\r\n\t]+/g,' ').trim();
          if (value) parts.push(value);
        }
        return parts.join('، ');
      });
      if (values.some(Boolean)) rows.push(values);
    }
    return rows;
  }
  const columnX = (column, width, cellWidth, gutter, scroll, rtl) =>
    rtl ? width-gutter-(column+1)*cellWidth+scroll : gutter+column*cellWidth-scroll;
  const columnAt = (x, width, cellWidth, gutter, scroll, rtl) =>
    Math.floor(((rtl?width-x:x)-gutter+scroll)/cellWidth);
  return {colName,range,address,extract,columnX,columnAt};
})();
if (typeof module !== 'undefined') module.exports = ExcelMapping;

function renderExcelImport(area) {
  document.getElementById('pageTitle').textContent = 'ورود اطلاعات از اکسل';
  document.getElementById('addBtn').style.display = 'none';
  const fields = studentBulkKeys.map(key => SECTIONS.find(s=>s.key==='students').fields.find(f=>f.name===key));
  area.innerHTML = `<section class="excel-import">
    <header class="excel-tools">
      <a class="excel-button" href="#students/bulk">بازگشت</a>
      <strong>ورود مستقیم اکسل</strong>
      <label class="excel-button excel-file">انتخاب فایل <input type="file" accept=".xlsx,.xlsm,.xls,.xlsb" aria-label="انتخاب فایل اکسل"></label>
      <select data-sheet aria-label="صفحه اکسل" disabled></select>
      <span data-filename></span>
      <span class="excel-spacer"></span>
      <button type="button" data-apply class="excel-primary" disabled>اعمال به جدول</button>
    </header>
    <div class="excel-tools">
      <button type="button" data-mode="pan" aria-pressed="true">پیمایش</button>
      <button type="button" data-mode="select" aria-pressed="false">انتخاب محدوده</button>
      <button type="button" data-zoom="-1" aria-label="کوچک‌نمایی">−</button>
      <button type="button" data-zoom="0" aria-label="بازنشانی زوم">۱۰۰٪</button>
      <button type="button" data-zoom="1" aria-label="بزرگ‌نمایی">+</button>
      <label>شروع <input data-start type="number" min="1" value="1"></label>
      <label>پایان <input data-end type="number" min="1" value="1"></label>
      <button type="button" data-rtl aria-pressed="false" aria-label="نمایش جدول از راست به چپ">RTL</button>
      <button type="button" data-toggle aria-expanded="true">فیلدها</button>
    </div>
    <div class="excel-body">
      <aside class="excel-mappings" aria-label="نگاشت فیلدها">
        <div class="excel-range-tools">
          <p data-active-field></p>
          <div class="excel-range"><input data-range dir="ltr" placeholder="B8:B62" aria-label="محدوده سلول‌ها"><button type="button" data-set>تأیید</button><button type="button" data-clear>پاک</button></div>
        </div>
        <div data-fields aria-label="فیلدهای دانش‌آموز"></div>
      </aside>
      <div class="excel-viewport" tabindex="0" aria-label="پیش‌نمایش فقط خواندنی اکسل">
        <div class="excel-space"></div><canvas aria-hidden="true"></canvas>
      </div>
    </div>
    <div class="excel-status" role="status" aria-live="polite" aria-atomic="true"></div>
  </section>`;
  const root = area.querySelector('.excel-import');
  const find = selector => root.querySelector(selector);
  const viewport=find('.excel-viewport'), canvas=find('canvas'), spacer=find('.excel-space'), ctx=canvas.getContext('2d');
  const status=find('[role=status]'), start=find('[data-start]'), end=find('[data-end]'), rangeInput=find('[data-range]'), sheets=find('[data-sheet]');
  let worker, sheet, mappings={}, active=fields[0].name, mode='pan', scale=1, selection=null, frame=0, closed=false, rtl=false, toastTimer;
  const touches=new Map();
  let drag=null, pinch=null;
  function message(value, kind='info', persistent=false) {
    clearTimeout(toastTimer);
    status.textContent=value;
    status.dataset.kind=kind;
    status.classList.add('visible');
    if(!persistent) toastTimer=setTimeout(()=>status.classList.remove('visible'),kind==='error'?6500:3500);
  }
  const horizontalScroll = () => Math.max(0,rtl?-viewport.scrollLeft:viewport.scrollLeft);
  const scrollHorizontally = value => {viewport.scrollLeft=(rtl?-1:1)*Math.max(0,value);};
  const getRows = () => ({r0:Number(start.value)-1,r1:Number(end.value)-1});
  const size = () => ({w:108*scale,h:24*scale,head:28,left:42});
  const selectedRange = () => mappings[active] ? {...mappings[active],...getRows()} : null;
  const fieldList=find('[data-fields]');
  for(const field of fields){
    const button=document.createElement('button');
    button.type='button';button.dataset.field=field.name;
    const label=document.createElement('span');label.textContent=field.label+(field.required?' *':'');
    const value=document.createElement('b');value.dir='ltr';
    button.append(label,value);fieldList.append(button);
  }
  function updateFields() {
    const rows=getRows();
    for(const button of fieldList.children){
      const name=button.dataset.field;
      button.setAttribute('aria-pressed',String(active===name));
      button.querySelector('b').textContent=mappings[name]?ExcelMapping.address({...mappings[name],...rows}):'—';
    }
    find('[data-active-field]').textContent=fields.find(field=>field.name===active).label;
    rangeInput.value=selectedRange()?ExcelMapping.address(selectedRange()):'';
    find('[data-apply]').disabled=!sheet || fields.some(f=>f.required&&!mappings[f.name]);
    schedule();
  }
  function chooseMode(value) {
    mode=value;
    root.querySelectorAll('[data-mode]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.mode===mode)));
    viewport.dataset.mode=mode;
  }
  function resize() {
    const {w,h,head,left}=size();
    spacer.style.width=(left+(sheet?.cols||1)*w)+'px';
    spacer.style.height=(head+(sheet?.rows||1)*h)+'px';
    schedule();
  }
  function schedule() { if(!frame&&!closed) frame=requestAnimationFrame(draw); }
  function draw() {
    frame=0;
    const width=viewport.clientWidth,height=viewport.clientHeight,dpr=window.devicePixelRatio||1;
    if (!width||!height) return;
    canvas.style.width=width+'px'; canvas.style.height=height+'px';
    canvas.style.transform=`translate(${viewport.scrollLeft}px,${viewport.scrollTop}px)`;
    canvas.width=Math.ceil(width*dpr); canvas.height=Math.ceil(height*dpr);
    ctx.setTransform(dpr,0,0,dpr,0,0);
    ctx.fillStyle='#fff';ctx.fillRect(0,0,width,height);
    if(!sheet) return;
    const {w,h,head,left}=size(), sx=horizontalScroll(),sy=viewport.scrollTop;
    const gutterX=rtl?width-left:0, gridX=rtl?0:left;
    const cellX=c=>ExcelMapping.columnX(c,width,w,left,sx,rtl);
    const c0=Math.max(0,Math.floor(sx/w)),c1=Math.min(sheet.cols-1,Math.ceil((sx+width-left)/w));
    const r0=Math.max(0,Math.floor(sy/h)),r1=Math.min(sheet.rows-1,Math.ceil((sy+height-head)/h));
    const chosen=selection||selectedRange();
    ctx.font=`${Math.max(7,11*scale)}px Vazir, sans-serif`;ctx.textBaseline='middle';
    ctx.save(); ctx.beginPath();ctx.rect(gridX,head,Math.max(0,width-left),Math.max(0,height-head));ctx.clip();
    for(let r=r0;r<=r1;r++) for(let c=c0;c<=c1;c++) {
      const x=cellX(c),y=head+r*h-sy;
      if(chosen&&r>=chosen.r0&&r<=chosen.r1&&c>=chosen.c0&&c<=chosen.c1){
        ctx.fillStyle='#d8eae4';ctx.fillRect(x,y,w,h);
      }
      ctx.strokeStyle='#d6dfd9';ctx.strokeRect(x+.5,y+.5,w,h);
      const value=sheet.cells[r+':'+c];
      if(value){
        ctx.save();ctx.beginPath();ctx.rect(x+3,y,w-6,h);ctx.clip();
        ctx.fillStyle='#24352f';ctx.direction=/[\u0600-\u06ff]/.test(value)?'rtl':'ltr';
        ctx.textAlign=ctx.direction==='rtl'?'right':'left';
        ctx.fillText(value,ctx.direction==='rtl'?x+w-4:x+4,y+h/2);ctx.restore();
      }
    }
    for (const merge of sheet.merges || []) {
      if (merge.e.r<r0 || merge.s.r>r1 || merge.e.c<c0 || merge.s.c>c1) continue;
      const x=cellX(rtl?merge.e.c:merge.s.c),y=head+merge.s.r*h-sy;
      const mw=(merge.e.c-merge.s.c+1)*w,mh=(merge.e.r-merge.s.r+1)*h;
      ctx.fillStyle=chosen && chosen.r0<=merge.e.r && chosen.r1>=merge.s.r && chosen.c0<=merge.e.c && chosen.c1>=merge.s.c?'#d8eae4':'#fff';
      ctx.fillRect(x,y,mw,mh);ctx.strokeStyle='#d6dfd9';ctx.strokeRect(x+.5,y+.5,mw,mh);
      const value=sheet.cells[merge.s.r+':'+merge.s.c];
      if(value){ctx.save();ctx.beginPath();ctx.rect(x+3,y,mw-6,mh);ctx.clip();ctx.fillStyle='#24352f';ctx.direction=/[\u0600-\u06ff]/.test(value)?'rtl':'ltr';ctx.textAlign='center';ctx.fillText(value,x+mw/2,y+mh/2);ctx.restore();}
    }
    ctx.restore();
    ctx.fillStyle='#edf2ef';ctx.fillRect(0,0,width,head);ctx.fillRect(gutterX,0,left,height);
    ctx.direction='ltr';ctx.textAlign='center';ctx.fillStyle='#33443c';ctx.strokeStyle='#c5d0c9';
    for(let c=c0;c<=c1;c++){const x=cellX(c);ctx.strokeRect(x+.5,0,w,head);ctx.fillText(ExcelMapping.colName(c),x+w/2,head/2);}
    for(let r=r0;r<=r1;r++){const y=head+r*h-sy;ctx.strokeRect(gutterX,y+.5,left,h);ctx.fillText(String(r+1),gutterX+left/2,y+h/2);}
    ctx.fillStyle='#e0e8e3';ctx.fillRect(gutterX,0,left,head);
  }
  function setScale(value,x=viewport.clientWidth/2,y=viewport.clientHeight/2) {
    const before=size(), oldX=horizontalScroll(),oldY=viewport.scrollTop;
    const anchor=rtl?viewport.clientWidth-x:x;
    scale=Math.max(.35,Math.min(3,value));resize();
    scrollHorizontally((oldX+anchor-before.left)*scale/(before.w/108)-anchor+before.left);
    viewport.scrollTop=(oldY+y-before.head)*scale/(before.h/24)-y+before.head;
    find('[data-zoom="0"]').textContent=Math.round(scale*100)+'٪';
  }
  function point(event) {
    const rect=viewport.getBoundingClientRect(),{w,h,left,head}=size();
    const x=event.clientX-rect.left-viewport.clientLeft,y=event.clientY-rect.top-viewport.clientTop;
    return {x,y,c:Math.max(0,Math.min(sheet.cols-1,ExcelMapping.columnAt(x,viewport.clientWidth,w,left,horizontalScroll(),rtl))),r:Math.max(0,Math.min(sheet.rows-1,Math.floor((y+viewport.scrollTop-head)/h))),header:y<head};
  }
  function selectRange(value) {
    if(!sheet) throw new Error('ابتدا فایل را انتخاب کنید.');
    if(![value.r0,value.r1,value.c0,value.c1].every(Number.isSafeInteger)||value.r0<0||value.r1>=sheet.rows||value.c0<0||value.c1>=sheet.cols||value.r1-value.r0>=1000)
      throw new Error('محدوده نامعتبر است یا بیش از ۱۰۰۰ ردیف دارد.');
    if(value.c0!==value.c1&&!['current_residence','permanent_residence'].includes(active))
      throw new Error('برای این فیلد فقط یک ستون انتخاب کنید.');
    if(Object.keys(mappings).length && (value.r0!==getRows().r0||value.r1!==getRows().r1))
      throw new Error('ردیف شروع و پایان باید برای همه فیلدها یکسان باشد.');
    start.value=value.r0+1;end.value=value.r1+1;
    mappings[active]={c0:value.c0,c1:value.c1};
    selection=null;updateFields();message('محدوده '+fields.find(field=>field.name===active).label+' ثبت شد.','success');
  }
  function attempt(fn) {try{fn();}catch(error){message(error.message,'error');selection=null;schedule();}}
  function loadSheet(name) {
    sheet=null;mappings={};selection=null;start.value=end.value=1;
    updateFields();resize();message('در حال خواندن صفحه…','info',true);
    worker.postMessage({type:'sheet',name});
  }
  find('input[type=file]').addEventListener('change',async event=>{
    const file=event.target.files[0];if(!file)return;
    if(file.size>32*1024*1024){message('حداکثر حجم فایل ۳۲ مگابایت است.','error');return;}
    if(worker) worker.terminate();sheet=null; mappings={};selection=null;sheets.disabled=true;updateFields();resize();
    find('[data-filename]').textContent=file.name;message('در حال خواندن فایل…','info',true);
    let current;
    try { current=new Worker('/excel-import-worker.js'); } catch (error) { message('خواندن فایل اکسل در این مرورگر ممکن نشد.','error'); return; }
    worker=current;
    current.onerror=()=>message('خواندن فایل اکسل ممکن نشد.','error');
    current.onmessage=({data})=>{
      if(closed||worker!==current)return;
      if(data.type==='error'){message(data.message,'error');return;}
      if(data.type==='opened'){
        sheets.replaceChildren(...data.sheets.map(s=>new Option(s.name+(s.hidden?' (مخفی)':''),s.name)));
        sheets.disabled=false;
        sheets.value=(data.sheets.find(s=>!s.hidden)||data.sheets[0])?.name||'';
        if(sheets.value)loadSheet(sheets.value);
      }else if(data.type==='sheet'&&data.name===sheets.value){
        sheet=data;viewport.scrollLeft=viewport.scrollTop=0;
        end.value=Math.min(sheet.rows,1000);updateFields();resize();
        message('محدوده ردیف‌ها و ستون هر فیلد را تعیین کنید.');
      }
    };
    try{const buffer=await file.arrayBuffer();if(!closed&&worker===current)current.postMessage({type:'open',buffer},[buffer]);}catch(error){message(error.message,'error');}
  });
  sheets.addEventListener('change',()=>loadSheet(sheets.value));
  find('[data-fields]').addEventListener('click',event=>{
    const button=event.target.closest('[data-field]');if(!button)return;
    active=button.dataset.field;selection=null;chooseMode('select');updateFields();
  });
  find('[data-set]').addEventListener('click',()=>attempt(()=>selectRange(ExcelMapping.range(rangeInput.value))));
  root.addEventListener('keydown',event=>{
    if(event.key==='Enter'&&!event.isComposing&&(event.target===rangeInput||event.target===viewport)){
      event.preventDefault();find('[data-set]').click();
    }
  });
  find('[data-clear]').addEventListener('click',()=>{delete mappings[active];selection=null;updateFields();});
  [start,end].forEach(input=>input.addEventListener('change',()=>{selection=null;updateFields();}));
  root.querySelectorAll('[data-mode]').forEach(b=>b.addEventListener('click',()=>chooseMode(b.dataset.mode)));
  root.querySelectorAll('[data-zoom]').forEach(b=>b.addEventListener('click',()=>setScale(+b.dataset.zoom?scale*Math.pow(1.2,+b.dataset.zoom):1)));
  find('[data-rtl]').addEventListener('click',event=>{
    const offset=horizontalScroll();
    rtl=!rtl;viewport.dir=rtl?'rtl':'ltr';
    event.currentTarget.setAttribute('aria-pressed',String(rtl));
    scrollHorizontally(offset);schedule();
  });
  find('[data-toggle]').addEventListener('click',event=>{
    const panel=find('.excel-mappings');panel.hidden=!panel.hidden;event.target.setAttribute('aria-expanded',String(!panel.hidden));schedule();
  });
  viewport.addEventListener('scroll',schedule,{passive:true});
  viewport.addEventListener('wheel',event=>{
    if(event.ctrlKey){
      event.preventDefault();const rect=viewport.getBoundingClientRect();
      setScale(scale*Math.exp(-event.deltaY*.002),event.clientX-rect.left-viewport.clientLeft,event.clientY-rect.top-viewport.clientTop);
    } else if(event.shiftKey){
      event.preventDefault();
      const delta=event.deltaY||event.deltaX;
      const unit=event.deltaMode===1?16:event.deltaMode===2?viewport.clientWidth:1;
      scrollHorizontally(horizontalScroll()+delta*unit);
    }
  },{passive:false});
  canvas.addEventListener('pointerdown',event=>{
    if(!sheet||event.button!==0)return;
    viewport.focus({preventScroll:true});
    canvas.setPointerCapture(event.pointerId);touches.set(event.pointerId,point(event));
    if(touches.size===2){const [a,b]=[...touches.values()];pinch={distance:Math.hypot(a.x-b.x,a.y-b.y),scale};drag=null;selection=null;return;}
    const p=point(event);drag={p,id:event.pointerId,sx:horizontalScroll(),sy:viewport.scrollTop};
    if(mode==='select'){selection={r0:p.header?getRows().r0:p.r,r1:p.header?getRows().r1:p.r,c0:p.c,c1:p.c};schedule();}
  });
  canvas.addEventListener('pointermove',event=>{
    if(!touches.has(event.pointerId)||!sheet)return;
    const p=point(event);touches.set(event.pointerId,p);
    if(pinch&&touches.size===2){const [a,b]=[...touches.values()];if(pinch.distance>0)setScale(pinch.scale*Math.hypot(a.x-b.x,a.y-b.y)/pinch.distance,(a.x+b.x)/2,(a.y+b.y)/2);return;}
    if(!drag||drag.id!==event.pointerId)return;
    if(mode==='pan'){scrollHorizontally(drag.sx+(rtl?p.x-drag.p.x:drag.p.x-p.x));viewport.scrollTop=drag.sy+drag.p.y-p.y;}
    else{selection={c0:Math.min(p.c,drag.p.c),c1:Math.max(p.c,drag.p.c),r0:drag.p.header?getRows().r0:Math.min(p.r,drag.p.r),r1:drag.p.header?getRows().r1:Math.max(p.r,drag.p.r)};rangeInput.value=ExcelMapping.address(selection);schedule();}
  });
  function release(event){
    touches.delete(event.pointerId);
    if(pinch){if(!touches.size)pinch=null;drag=null;return;}
    if(drag?.id===event.pointerId&&mode==='select'&&selection){
      if(event.type==='pointerup'){viewport.focus({preventScroll:true});rangeInput.value=ExcelMapping.address(selection);message('با Enter یا دکمه تأیید، محدوده را ثبت کنید.');}
      else selection=null;
      schedule();
    }
    drag=null;
  }
  canvas.addEventListener('pointerup',release);canvas.addEventListener('pointercancel',release);
  find('[data-apply]').addEventListener('click',()=>attempt(()=>{
    if(selection)throw new Error('ابتدا محدوده انتخاب‌شده را تأیید یا پاک کنید.');
    if(!sheet||fields.some(f=>f.required&&!mappings[f.name]))throw new Error('فیلدهای الزامی را تعیین کنید.');
    const {r0,r1}=getRows();
    if(r1>=sheet.rows)throw new Error('ردیف پایان خارج از صفحه است.');
    const rows=ExcelMapping.extract(studentBulkKeys,mappings,sheet.cells,r0,r1);
    if(!rows.length)throw new Error('هیچ اطلاعاتی در محدوده انتخاب‌شده یافت نشد.');
    if(studentBulkDraft?.rows.some(r=>r.some(v=>v.trim()))&&!confirm('اطلاعات پیشین جدول با داده‌های اکسل جایگزین شوند؟'))return;
    studentBulkDraft={rows,classId:studentBulkDraft?.classId||'',imported:true};
    location.hash='#students/bulk';
  }));
  const observer=new ResizeObserver(schedule);observer.observe(viewport);
  excelImportCleanup=()=>{closed=true;worker?.terminate();observer.disconnect();clearTimeout(toastTimer);if(frame)cancelAnimationFrame(frame);};
  chooseMode('pan');updateFields();resize();
  message('فایل اکسل را انتخاب کنید. اطلاعات تا ذخیره نهایی ثبت نمی‌شود.');
}
