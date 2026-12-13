'use strict';
const days=['شنبه','یکشنبه','دوشنبه','سه‌شنبه','چهارشنبه','پنجشنبه'];
const number=n=>Number(n).toLocaleString('fa-AF');
const pages=document.getElementById('timetablePages'),button=document.getElementById('printButton'),status=document.getElementById('overflowStatus');
const preview=createPrintPreview(pages);
const pdf=bindPdfExport(button,()=>{});
const node=(tag,text)=>{const n=document.createElement(tag);if(text!=null)n.textContent=text;return n;};
function page(title,subtitle){
  const p=node('main');p.className='paper';p.append(node('h1',title),node('h2',subtitle));pages.append(p);return p;
}
function heading(row,text,scope='col'){const h=node('th',text);h.scope=scope;row.append(h);return h;}
function cell(row,primary,secondary){const c=row.insertCell();c.append(node('span',primary||'—'),node('small',secondary||''));}
function weekly(title,periods,entries,staff){
  const max=Math.max(...periods);
  // Split unusually wide timetables into readable groups of periods.
  for(let start=0;start<max;start+=8){
    const end=Math.min(start+8,max),p=page(title,'زنگ‌های '+number(start+1)+' تا '+number(end)),t=node('table');t.className='class-table';
    const head=t.createTHead().insertRow();heading(head,'روز');for(let i=start;i<end;i++)heading(head,'زنگ '+number(i+1));
    const body=t.createTBody();
    days.forEach((day,d)=>{const row=body.insertRow();heading(row,day,'row');
      for(let i=start;i<end;i++){
        const e=entries.find(e=>e.day===d&&e.period===i);
        cell(row,staff?e?.class_name:e?.subject_name,staff?e?.subject_name:e?.teacher_name);
      }
    });p.append(t);
  }
}
function staffTables(data){
  // One day per sheet group, with repeated headers for large faculties.
  for(let d=0;d<6;d++)for(let start=0;start<data.staff_periods[d];start+=8){
    const end=Math.min(start+8,data.staff_periods[d]);
    for(let first=0;first<data.teachers.length;first+=12){
      const p=page('برنامه زمانی اساتید',days[d]+' — زنگ‌های '+number(start+1)+' تا '+number(end)),t=node('table');t.className='staff-table';
      const head=t.createTHead().insertRow();heading(head,'استاد');for(let i=start;i<end;i++)heading(head,'زنگ '+number(i+1));
      const body=t.createTBody();for(const teacher of data.teachers.slice(first,first+12)){
        const row=body.insertRow();heading(row,teacher.full_name,'row');
        for(let i=start;i<end;i++){const e=data.entries.find(e=>e.teacher_id===teacher.id&&e.day===d&&e.absolute_period===i);cell(row,e?.class_name,e?.subject_name);}
      }p.append(t);
    }
  }
}
async function load(){
  const q=new URLSearchParams(location.search),year=q.get('year'),mode=q.get('mode');
  if(!/^\d+$/.test(year||'')||!['class','staff','personal'].includes(mode))throw Error('پارامتر برنامه معتبر نیست.');
  const r=await fetch('/api/timetables/'+year+'/'+(mode==='personal'?'personal':'report'));
  if(!r.ok)throw Error('دریافت برنامه ناموفق بود.');
  const data=await r.json();
  if(data.status!=='published')throw Error('برنامه تأییدشده و معتبر در دسترس نیست.');
  if(mode==='personal')weekly('برنامه زمانی شخصی',data.periods,data.entries,true);
  else if(mode==='staff')staffTables(data);
  else{
    const c=data.classes.find(c=>String(c.id)===q.get('class_id'));
    if(!c)throw Error('صنف یافت نشد.');
    weekly('برنامه زمانی '+c.name,data.periods,data.entries.filter(e=>e.class_id===c.id),false);
  }
  const school=await fetch('/api/school-settings').then(r=>r.ok?r.json():{});
  for(const p of pages.children)p.prepend(node('h2',school.school_name||''));
  const overflow=await preview.finish(p=>p.scrollHeight>p.clientHeight+1||p.scrollWidth>p.clientWidth+1);
  status.textContent=overflow?'محتوا از اندازه برگه فراتر رفته است.':'برنامه آماده چاپ است.';
  button.disabled=overflow;pdf.sync();
}
button.addEventListener('click',()=>{if(preview.ready&&!button.disabled)window.print();});
load().catch(e=>{preview.fail(e);status.textContent=e.message;});
