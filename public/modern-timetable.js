'use strict';

const timetableDays=['شنبه','یکشنبه','دوشنبه','سه‌شنبه','چهارشنبه','پنجشنبه'];
const timetableNumber=n=>Number(n).toLocaleString('fa-AF');
const timetableModal=new ModalComponent(byId('timetableEditModal'));
let timetableState=null,timetableLoadToken=0,timetableValidationToken=0,timetableTimer=null,timetableSelects=[],timetableEditSelects=[];
const timetableElement=(tag,text,cls)=>{
  const el=document.createElement(tag);
  if(text!=null)el.textContent=text;if(cls)el.className=cls;return el;
};
function timetableButton(text,action,primary=false){
  const b=timetableElement('button',text,'ui-button ui-button--'+(primary?'primary':'secondary'));
  b.type='button';b.addEventListener('click',action);return b;
}
function timetableField(label,type,value,change,min,max){
  const f=timetableElement('div',null,'ui-field'),l=timetableElement('label',label);
  const input=document.createElement('input');input.type=type;input.value=value;
  if(min!=null)input.min=min;if(max!=null)input.max=max;
  if(type==='number')input.step=1;
  l.append(input);f.append(l);
  input.addEventListener('change',()=>{
    if(!input.validity.valid||(type==='number'&&input.value==='')){input.value=value;return;}
    change(type==='number'?Number(input.value):input.value);
  });return f;
}
function timetableSelect(label,options,value,change,edit=false){
  const f=timetableElement('div',null,'ui-field ui-select-field');
  const l=timetableElement('label',label),select=document.createElement('select');
  select.id='tt-select-'+(++timetableSelect.counter);l.htmlFor=select.id;
  for(const opt of options){const o=timetableElement('option',opt.label);o.value=opt.value;select.append(o);}
  select.value=String(value??'');select.addEventListener('change',()=>change(select.value));
  f.append(l,select,timetableElement('span',null,'ui-select-arrow'));
  (edit?timetableEditSelects:timetableSelects).push(new SelectComponent(f));
  return f;
}
timetableSelect.counter=0;
function timetableDestroy(list){for(const editor of list)editor.destroy();list.length=0;}
function timetableCheckbox(label,checked,change){
  const l=timetableElement('label',null),input=document.createElement('input');
  input.type='checkbox';input.checked=checked;input.setAttribute('aria-label',label);
  input.addEventListener('change',()=>change(input.checked));l.append(input,timetableElement('span',label));return l;
}
function ttClasses(s=timetableState){return classTable.rows.filter(c=>Number(c.yearId)===s.year);}
function ttGrades(s=timetableState){return [...new Set(ttClasses(s).map(c=>String(c.grade)))].sort((a,b)=>Number(a)-Number(b));}
function ttTeacher(id){return teacherTable.rows.find(t=>t.id===id);}
function ttSubject(id){return subjectTable.rows.find(t=>t.id===id);}
function ttClass(id){return classTable.rows.find(t=>t.id===id);}
function ttName(id){return ttTeacher(id)?.fullName??'—';}
function ttShortName(id){return timetableState.draft.teachers.find(t=>t.teacher_id===id)?.display_name||ttName(id);}
function ttOffset(c,s=timetableState){return s.draft.shifts.find(x=>x.shift===String(c?.shift??''))?.offset??0;}
function ttPolicy(id){return timetableState.draft.teachers.find(x=>x.teacher_id===id);}
function ttEnsurePolicy(id){
  let p=ttPolicy(id);
  if(!p){p={teacher_id:id,daily:64,weekly:384,classes:[],unavailable:[],display_name:''};timetableState.draft.teachers.push(p);}
  return p;
}
function ttCourse(a,b){return a.class_id===b.class_id&&a.subject_id===b.subject_id;}
function ttAt(classId,day,period,draft=timetableState.draft){return draft.entries.find(e=>e.class_id===classId&&e.day===day&&e.period===period);}
function ttNeed(classId,subjectId){return timetableState.draft.curriculum.find(r=>r.grade===String(ttClass(classId)?.grade)&&r.subject_id===subjectId)?.hours??0;}
function ttQualified(classId,subjectId,teacherId){
  const s=timetableState,p=ttPolicy(teacherId),c=ttClass(classId);
  return s.draft.qualifications.some(q=>q.teacher_id===teacherId&&q.subject_id===subjectId&&q.grade===String(c?.grade))
    &&(!(p?.restrict_classes||p?.classes?.length)||p.classes.includes(classId))
    &&!s.draft.assignments.some(a=>a.class_id===classId&&a.subject_id===subjectId&&a.teacher_id!==teacherId);
}
function ttApi(s,action='',method='GET',body){return modernApi('/api/timetables/'+s.year+(action?'/'+action:''),method,body);}
function ttClone(x){return JSON.parse(JSON.stringify(x));}
function ttChanged(render=false){
  const s=timetableState;if(!s)return;
  s.dirty=true;s.version++;s.validation=null;
  if(render)renderTimetable();
  scheduleTimetableValidation();
}
function scheduleTimetableValidation(){
  clearTimeout(timetableTimer);
  const s=timetableState;if(!s||!s.draft)return;
  const token=++timetableValidationToken,version=s.version;
  updateTimetableStatus();
  timetableTimer=setTimeout(async()=>{
    try {
      const result=await ttApi(s,'validate','POST',{draft:s.draft});
      if(s!==timetableState||token!==timetableValidationToken||version!==s.version)return;
      s.validation=result;s.error='';if('published_stale' in result)s.publishedStale=result.published_stale;
    }catch(e){if(s!==timetableState||token!==timetableValidationToken)return;s.error=e.message;}
    updateTimetableStatus();
  },180);
}
async function openTimetable(){
  if(timetableState){if(timetableState.personal||(!timetableState.dirty&&!timetableState.busy)){await loadTimetable(timetableState.year);return;}renderTimetable();scheduleTimetableValidation();return;}
  const year=Number(workspaceYear.value||academicYearTable.rows[0]?.id);
  if(!year){byId('timetableContent').textContent='ابتدا سال تحصیلی را ایجاد کنید.';return;}
  await loadTimetable(year);
}
async function loadTimetable(year){
  const token=++timetableLoadToken;
  timetableDestroy(timetableSelects);
  byId('timetableContent').textContent='در حال بارگذاری…';
  try{
    if(!modernAccount.is_admin){
      const data=await ttApi({year},'personal');
      if(token!==timetableLoadToken)return;
      timetableState={year,personal:true,data};
      renderPersonalTimetable();return;
    }
    const r=await ttApi({year});
    if(token!==timetableLoadToken)return;
    timetableState={year,revision:r.revision,draft:r.draft,published:r.published,publishedStale:r.published_stale,view:'settings',classId:null,teacherId:null,
      version:0,dirty:!!r.removed_references,busy:false,validation:null,error:'',notice:r.removed_references?'ارجاع‌های حذف‌شده از پیش‌نویس پاک شده‌اند: '+timetableNumber(r.removed_references):''};
    renderTimetable();scheduleTimetableValidation();
  }catch(e){if(token===timetableLoadToken)byId('timetableContent').textContent=e.message;}
}
function ttSection(root,title){const s=timetableElement('section');s.append(timetableElement('h2',title));root.append(s);return s;}
function ttNumberCell(label,value,change,max=96){
  const input=document.createElement('input');input.className='ui-table-input';input.type='number';input.min=0;input.max=max;input.step=1;
  input.value=value;input.setAttribute('aria-label',label);
  input.addEventListener('change',()=>{if(input.validity.valid&&input.value!=='')change(Number(input.value));else input.value=value;});
  return input;
}
function renderTimetable(){
  const s=timetableState,root=byId('timetableContent');if(!s)return;
  timetableDestroy(timetableSelects);root.replaceChildren();
  const years=academicYearTable.rows.map(y=>({value:y.id,label:y.name}));
  root.append(timetableSelect('سال تحصیلی',years,s.year,value=>{
    if(s.busy)return;
    if(s.dirty&&!confirm('تغییرات ذخیره نشده‌اند. سال تحصیلی تغییر کند؟')){renderTimetable();return;}
    loadTimetable(Number(value));
  }));
  const summary=timetableElement('p',null,'ui-timetable-status');summary.id='timetableSummary';root.append(summary);
  const navigation=timetableElement('div',null,'ui-list ui-list--actions');
  for(const [key,title,iconName] of [['settings','تنظیمات و نصاب درسی','settings'],['teachers','صلاحیت و ظرفیت اساتید','teacher'],['classes','برنامه صنف‌ها','school'],['staff','برنامه اساتید','calendar'],...(s.published?[['published','برنامه تأییدشده','calendar']]:[])]){
    navigation.append(List.createAction({label:title,symbol:iconName,checked:s.view===key,onClick:()=>{s.view=key;renderTimetable();}}));
  }
  root.append(navigation);
  const workspace=timetableElement('section');root.append(workspace);
  if(s.view==='published')renderPublishedTimetable(workspace);
  else if(s.view==='settings')renderTimetableSettings(workspace);
  else if(s.view==='teachers')renderTimetableTeachers(workspace);
  else renderTimetableGrid(workspace,s.view==='staff');
  const status=timetableElement('p',null,'ui-timetable-status');status.id='timetableStatus';status.setAttribute('aria-live','polite');root.append(status);
  const buttons=timetableElement('div',null,'ui-timetable-actions');
  const save=timetableButton('ذخیره پیش‌نویس',()=>saveTimetable(false));save.id='timetableSave';
  const generate=timetableButton('تولید برنامه',generateTimetable,true);generate.id='timetableGenerate';
  const cancel=timetableButton('لغو محاسبه',async()=>{try{await ttApi(s,'cancel','POST',{});}catch(e){toast(e.message);}});cancel.id='timetableCancel';
  const publish=timetableButton('تأیید و اعمال برنامه',()=>saveTimetable(true),true);publish.id='timetablePublish';
  buttons.append(save,generate,cancel,publish);root.append(buttons);
  if(s.view==='published')buttons.hidden=true;
  updateIcons();updateTimetableStatus();
}
function renderTimetableSettings(root){
  const s=timetableState,d=s.draft,classes=ttClasses(),grades=ttGrades();
  const time=ttSection(root,'زنگ‌های روزانه');
  const fields=timetableElement('div',null,'ui-timetable-settings');
  d.periods.forEach((p,i)=>fields.append(timetableField(timetableDays[i],'number',p,n=>{d.periods[i]=n;ttChanged(true);},0,16)));
  time.append(fields);
  const preference=ttSection(root,'ترجیحات نرم حل‌گر');
  const preferences=d.preferences??={gaps:3,spread:5,balance:2,seconds:10};
  const weights=timetableElement('div',null,'ui-timetable-settings');
  for(const [key,label,max,min] of [['gaps','کاهش فاصله زنگ‌های استاد',10,0],['spread','توزیع مضمون در هفته',10,0],['balance','تعادل بار تدریس',10,0],['seconds','زمان محاسبه (ثانیه)',30,1]])
    weights.append(timetableField(label,'number',preferences[key],v=>{preferences[key]=v;ttChanged();},min,max));
  preference.append(weights,timetableElement('p','وزن صفر به معنای نادیده گرفتن ترجیح است؛ محدودیت‌های سخت همواره الزامی هستند.'));
  const shifts=[...new Set(classes.map(c=>String(c.shift??'')))];
  if(shifts.length>1){
    const shiftSection=ttSection(root,'نوبت‌های آموزشی');
    shiftSection.append(timetableElement('p','آغاز هر نوبت را بر حسب تعداد زنگ از ابتدای روز تعیین کنید. نوبت‌های دارای زمان مشترک نمی‌توانند از یک استاد همزمان استفاده کنند.'));
    for(const shift of shifts)shiftSection.append(timetableField(shift||'بدون نوبت','number',d.shifts.find(x=>x.shift===shift)?.offset??0,n=>{
      d.shifts=d.shifts.filter(x=>x.shift!==shift);d.shifts.push({shift,offset:n});ttChanged();
    },0,48));
  }
  const curriculum=ttSection(root,'نصاب هفتگی پایه‌ها');
  curriculum.append(MatrixTable.render({label:'مضمون',columns:grades.map(g=>({key:g,label:g})),rows:subjectTable.rows.map(x=>({key:x.id,label:x.name})),
    renderCell:(row,col)=>ttNumberCell(row.label+'، پایه '+col.label,d.curriculum.find(x=>x.grade===col.key&&x.subject_id===row.key)?.hours??0,h=>{
      d.curriculum=d.curriculum.filter(x=>x.grade!==col.key||x.subject_id!==row.key);
      if(h)d.curriculum.push({grade:col.key,subject_id:row.key,hours:h});ttChanged();
    })}));
}
function renderTimetableTeachers(root){
  const s=timetableState,d=s.draft,grades=ttGrades(),classes=ttClasses();
  if(!teacherTable.rows.length){root.textContent='ابتدا اساتید را ایجاد کنید.';return;}
  if(!ttTeacher(s.teacherId))s.teacherId=teacherTable.rows[0].id;
  const id=s.teacherId;
  root.append(timetableSelect('استاد',teacherTable.rows.map(t=>({value:t.id,label:t.fullName})),id,v=>{s.teacherId=Number(v);renderTimetable();}));
  const p=ttPolicy(id)??{daily:64,weekly:384,classes:[],unavailable:[],display_name:''};
  const policy=ttSection(root,'ظرفیت و مشخصات نمایشی');
  const fields=timetableElement('div',null,'ui-timetable-settings');
  fields.append(timetableField('حداکثر زنگ روزانه','number',p.daily,n=>{ttEnsurePolicy(id).daily=n;ttChanged();},0,64),
    timetableField('حداکثر زنگ هفتگی','number',p.weekly,n=>{ttEnsurePolicy(id).weekly=n;ttChanged();},0,384),
    timetableField('نام خانوادگی نمایشی','text',p.display_name??'',n=>{ttEnsurePolicy(id).display_name=n;ttChanged();}));
  policy.append(fields);
  const q=ttSection(root,'صلاحیت تدریس');
  q.append(timetableElement('p','مضامین مجاز را برای هر پایه تعیین کنید. خانه خالی به معنای عدم صلاحیت است.'));
  q.append(MatrixTable.render({label:'مضمون',columns:[{key:'*',label:'همه پایه‌ها'},...grades.map(g=>({key:g,label:g}))],rows:subjectTable.rows.map(x=>({key:x.id,label:x.name})),
    renderCell:(row,col)=>{
      const selected=g=>d.qualifications.some(x=>x.teacher_id===id&&x.subject_id===row.key&&x.grade===g);
      const input=document.createElement('input');input.type='checkbox';
      input.checked=col.key==='*'?grades.length>0&&grades.every(selected):selected(col.key);
      input.setAttribute('aria-label',row.label+'، '+col.label);
      input.addEventListener('change',()=>{
        const target=col.key==='*'?grades:[col.key];
        d.qualifications=d.qualifications.filter(x=>x.teacher_id!==id||x.subject_id!==row.key||!target.includes(x.grade));
        if(input.checked)for(const grade of target)d.qualifications.push({teacher_id:id,subject_id:row.key,grade});
        ttChanged(true);
      });return input;
    }}));
  const restrictions=ttSection(root,'صنف‌های مجاز');
  restrictions.append(timetableCheckbox('محدود به صنف‌های انتخاب‌شده',!!(p.restrict_classes||p.classes.length),checked=>{
    const policy=ttEnsurePolicy(id);policy.restrict_classes=checked;if(!checked)policy.classes=[];ttChanged(true);
  }));
  restrictions.append(timetableElement('p','با فعال کردن محدودیت، تنها صنف‌های انتخاب‌شده مجاز هستند.'));
  const list=timetableElement('div',null,'ui-list ui-list--actions');
  for(const c of classes)list.append(List.createAction({label:c.name,symbol:'school',checked:p.classes.includes(c.id),onClick:()=>{
    const target=ttEnsurePolicy(id);target.restrict_classes=true;target.classes=target.classes.includes(c.id)?target.classes.filter(v=>v!==c.id):[...target.classes,c.id];ttChanged(true);
  }}));restrictions.append(list);
  const availability=ttSection(root,'زمان عدم حضور استاد');
  const max=Math.max(...d.periods.map(n=>n+Math.max(0,...classes.map(c=>ttOffset(c)))));
  availability.append(MatrixTable.render({label:'روز',columns:Array.from({length:max},(_,key)=>({key,label:timetableNumber(key+1)})),rows:timetableDays.map((label,key)=>({key,label})),
    renderCell:(row,col)=>{
      const input=document.createElement('input');input.type='checkbox';
      const code=row.key*64+col.key;input.checked=p.unavailable.includes(code);input.setAttribute('aria-label',row.label+'، زنگ '+col.label);
      input.addEventListener('change',()=>{const policy=ttEnsurePolicy(id);policy.unavailable=policy.unavailable.filter(x=>x!==code);if(input.checked)policy.unavailable.push(code);ttChanged();});
      return input;
    }}));
}
function ttCell(entry,primary,secondary,action){
  const b=timetableElement('button',null,'ui-matrix-cell');b.type='button';b.disabled=timetableState.busy;
  if(entry){b.append(timetableElement('span',primary),timetableElement('small',secondary));b.setAttribute('aria-pressed',String(!!entry.locked));if(entry.locked||entry.time_locked)b.append(timetableElement('small',entry.locked?'قفل کامل':'قفل زمان'));}
  else b.textContent='—';
  b.addEventListener('click',()=>action(b));return b;
}
function renderTimetableGrid(root,staff){
  const s=timetableState,d=s.draft,classes=ttClasses();
  if(!classes.length){root.textContent='برای این سال تحصیلی صنفی ایجاد نشده است.';return;}
  if(!staff){
    if(!classes.some(c=>c.id===s.classId))s.classId=classes[0].id;
    root.append(timetableSelect('صنف',classes.map(c=>({value:c.id,label:c.name})),s.classId,v=>{s.classId=Number(v);renderTimetable();}));
    root.append(MatrixTable.render({label:'روز',columns:Array.from({length:Math.max(...d.periods)},(_,key)=>({key,label:'زنگ '+timetableNumber(key+1)})),
      rows:timetableDays.map((label,key)=>({key,label})),renderCell:(row,col)=>{
        if(col.key>=d.periods[row.key])return '—';
        const e=ttAt(s.classId,row.key,col.key);
        return ttCell(e,ttSubject(e?.subject_id)?.name,ttShortName(e?.teacher_id),trigger=>editTimetableCell(s.classId,row.key,col.key,trigger));
      }}));
  }else{
    const groups=[],columns=[];
    const offset=Math.max(0,...classes.map(c=>ttOffset(c)));
    d.periods.forEach((n,day)=>{
      if(!n)return;
      groups.push({label:timetableDays[day],count:n+offset});
      for(let period=0;period<n+offset;period++)columns.push({day,period,label:timetableNumber(period+1)});
    });
    root.append(MatrixTable.render({label:'استاد',groups,columns,rows:teacherTable.rows.map(t=>({key:t.id,label:t.fullName})),renderCell:(row,col)=>{
      const e=d.entries.find(x=>x.teacher_id===row.key&&x.day===col.day&&x.period+ttOffset(ttClass(x.class_id))===col.period);
      return ttCell(e,ttClass(e?.class_id)?.name,ttSubject(e?.subject_id)?.name,trigger=>{
        if(e)editTimetableCell(e.class_id,e.day,e.period,trigger);
        else editTimetableCell(null,col.day,col.period,trigger,row.key);
      });
    }}));
  }
}
function editTimetableCell(classId,day,period,trigger,fixedTeacher=null){
  const s=timetableState;if(s.busy)return;
  const content=byId('timetableEditContent'),apply=byId('timetableEditApply'),cancel=byId('timetableEditCancel');
  const original=classId!=null?ttAt(classId,day,period):null;
  let selectedClass=classId,subject=original?.subject_id??null,teacher=original?.teacher_id??fixedTeacher,
    locked=!!original?.locked,timeLocked=!!original?.time_locked,assignmentLocked=!!(original&&s.draft.assignments.some(a=>ttCourse(a,original))),
    targetDay=day,targetPeriod=period,remove=false,proposed=null,sequence=0;
  let status;
  const localPeriod=()=>fixedTeacher!=null?period-ttOffset(ttClass(selectedClass)):targetPeriod;
  const candidates=()=>ttClasses().filter(c=>fixedTeacher==null||period-ttOffset(c)>=0&&period-ttOffset(c)<s.draft.periods[day]);
  function candidate(){
    const draft=ttClone(s.draft);
    if(original){
      const current=draft.entries.find(e=>e.class_id===original.class_id&&e.day===original.day&&e.period===original.period);
      if(current?.locked&&locked&&(remove||targetDay!==day||targetPeriod!==period||subject!==original.subject_id||teacher!==original.teacher_id))
        throw Error('ابتدا قفل زنگ را باز کنید.');
      if(current?.time_locked&&timeLocked&&(remove||targetDay!==day||targetPeriod!==period||subject!==original.subject_id))throw Error('ابتدا قفل زمان را باز کنید.');
      draft.entries=draft.entries.filter(e=>!(e.class_id===original.class_id&&e.day===original.day&&e.period===original.period));
    }
    if(remove)return draft;
    if(selectedClass==null||subject==null||teacher==null)throw Error('صنف، مضمون و استاد را تعیین کنید.');
    const e={class_id:selectedClass,subject_id:subject,teacher_id:teacher,day:targetDay,period:localPeriod(),locked,time_locked:timeLocked};
    const existing=draft.entries.find(x=>x.class_id===e.class_id&&x.day===e.day&&x.period===e.period);
    if(existing){
      if(!original||existing.locked||existing.time_locked)throw Error('زنگ مقصد اشغال یا قفل شده است.');
      existing.day=original.day;existing.period=original.period;
    }
    for(const row of draft.entries.filter(x=>ttCourse(x,e))){
      if(row.locked&&row.teacher_id!==teacher)throw Error('یکی از زنگ‌های این مضمون قفل است.');
      row.teacher_id=teacher;
    }
    draft.assignments=draft.assignments.filter(x=>!ttCourse(x,e));
    if(assignmentLocked)draft.assignments.push({class_id:e.class_id,subject_id:e.subject_id,teacher_id:e.teacher_id});
    draft.entries.push(e);return draft;
  }
  async function validate(){
    const token=++sequence;apply.disabled=true;proposed=null;
    try{
      const draft=candidate();
      status.textContent='در حال اعتبارسنجی…';
      const result=await ttApi(s,'validate','POST',{draft});
      if(token!==sequence)return;
      const baseline=s.validation??await ttApi(s,'validate','POST',{draft:s.draft});
      if(token!==sequence)return;
      const old=[...baseline.errors];
      const newErrors=result.errors.filter(e=>{const index=old.indexOf(e);if(index<0)return true;old.splice(index,1);return false;});
      status.textContent=newErrors.length?newErrors.join('\n'):'تغییر قابل اعمال است. زنگ‌های باقی‌مانده: '+timetableNumber(result.missing.reduce((n,x)=>n+x.hours,0));
      if(!newErrors.length){proposed=draft;apply.disabled=false;}
    }catch(e){if(token===sequence)status.textContent=e.message;}
  }
  function render(){
    timetableDestroy(timetableEditSelects);content.replaceChildren();
    if(fixedTeacher!=null){
      content.append(timetableSelect('صنف',[{value:'',label:'انتخاب صنف'},...candidates().map(c=>({value:c.id,label:c.name}))],selectedClass??'',v=>{selectedClass=v?Number(v):null;subject=null;render();},true));
    }else content.append(timetableElement('p',ttClass(selectedClass)?.name+' — '+timetableDays[day]+'، زنگ '+timetableNumber(period+1)));
    const subjects=subjectTable.rows.filter(x=>ttNeed(selectedClass,x.id)>0);
    content.append(timetableSelect('مضمون',[{value:'',label:'انتخاب مضمون'},...subjects.map(x=>({value:x.id,label:x.name}))],subject??'',v=>{subject=v?Number(v):null;if(fixedTeacher==null&&!ttQualified(selectedClass,subject,teacher))teacher=null;render();},true));
    const teachers=teacherTable.rows.filter(t=>ttQualified(selectedClass,subject,t.id)&&(fixedTeacher==null||t.id===fixedTeacher));
    content.append(timetableSelect('استاد',[{value:'',label:'انتخاب استاد'},...teachers.map(t=>({value:t.id,label:t.fullName}))],teacher??'',v=>{teacher=v?Number(v):null;validate();},true));
    if(original&&fixedTeacher==null){
      content.append(timetableSelect('روز مقصد',timetableDays.map((label,value)=>({label,value})),targetDay,v=>{targetDay=Number(v);targetPeriod=0;render();},true),
        timetableSelect('زنگ مقصد',Array.from({length:s.draft.periods[targetDay]},(_,value)=>({value,label:'زنگ '+timetableNumber(value+1)})),targetPeriod,v=>{targetPeriod=Number(v);validate();},true));
    }
    content.append(timetableCheckbox('قفل کامل زنگ',locked,v=>{locked=v;validate();}),
      timetableCheckbox('قفل زمان مستقل از استاد',timeLocked,v=>{timeLocked=v;validate();}),
      timetableCheckbox('قفل تخصیص استاد به مضمون صنف',assignmentLocked,v=>{assignmentLocked=v;validate();}));
    if(original)content.append(timetableCheckbox('حذف زنگ',remove,v=>{remove=v;validate();}));
    status=timetableElement('p',null,'ui-timetable-status');status.setAttribute('aria-live','polite');content.append(status);
    validate();
  }
  apply.onclick=()=>{if(!proposed||s!==timetableState)return;s.draft=proposed;timetableModal.close();ttChanged(true);};
  cancel.onclick=()=>timetableModal.close();render();timetableModal.show(trigger);
}
function updateTimetableStatus(){
  const s=timetableState,summary=byId('timetableSummary'),status=byId('timetableStatus');
  if(!s||!summary||!status)return;
  const v=s.validation,classes=ttClasses();
  const theoretical=s.draft.periods.map(n=>n*teacherTable.rows.length);
  summary.textContent='اساتید: '+timetableNumber(teacherTable.rows.length)+' | صنف‌ها: '+timetableNumber(classes.length)+' | ظرفیت نظری روزانه (یک نوبت): '+theoretical.map(timetableNumber).join('، ')+
    (v?'\nظرفیت مؤثر روزانه: '+v.daily_capacity.map(timetableNumber).join('، ')+' | ظرفیت مؤثر هفتگی: '+timetableNumber(v.capacity)+' | نیاز هفتگی: '+timetableNumber(v.demand)+' | زنگ‌های تنظیم‌شده: '+timetableNumber(v.scheduled):'');
  const messages=[s.notice,s.error,s.published?(s.publishedStale?'برنامه تأییدشده با اطلاعات عملیاتی فعلی ناسازگار است؛ دوباره تنظیم و تأیید کنید.':'یک نسخه تأییدشده برای این سال وجود دارد.'):''];
  if(v){messages.push(...v.errors);if(v.missing.length)messages.push('زنگ‌های باقی‌مانده: '+timetableNumber(v.missing.reduce((n,x)=>n+x.hours,0)));if(v.capacity<v.demand)messages.push('ظرفیت هفتگی اساتید از نیاز درسی کمتر است.');if(v.removable_connections)messages.push('اتصال‌های خارج از نصاب و بدون نمره که هنگام تأیید حذف می‌شوند: '+timetableNumber(v.removable_connections));if(v.valid)messages.push('تمام محدودیت‌های سخت رعایت شده‌اند.');}
  else if(!s.error)messages.push('در حال بررسی محدودیت‌ها…');
  status.textContent=messages.filter(Boolean).join('\n');
  byId('timetableChanges')?.remove();
  if(v?.changes?.length||v?.slot_changes?.length){
    const changes=document.createElement('details');changes.id='timetableChanges';
    changes.append(timetableElement('summary','تغییرات اتصال‌های تدریس ('+timetableNumber((v.changes??[]).length)+')'));
    changes.append(MatrixTable.render({label:'صنف — مضمون',columns:[{key:'before',label:'استاد فعلی'},{key:'after',label:'استاد پیشنهادی'}],
      rows:v.changes.map(x=>({...x,label:x.course})),renderCell:(row,col)=>row[col.key]}));
    if(v.slot_changes?.length){
      changes.append(timetableElement('h2','تغییر زنگ‌ها نسبت به نسخه تأییدشده'));
      changes.append(MatrixTable.render({label:'صنف — زمان',columns:[{key:'before',label:'قبلی'},{key:'after',label:'پیشنهادی'}],
        rows:v.slot_changes.map(x=>({...x,label:x.class+' — '+timetableDays[x.day]+'، '+timetableNumber(x.period+1)})),renderCell:(row,col)=>row[col.key]}));
    }
    status.after(changes);
  }
  byId('timetablePublish').disabled=s.busy||!v?.valid;
  byId('timetableSave').disabled=s.busy;
  byId('timetableGenerate').disabled=s.busy;
  byId('timetableCancel').hidden=!s.busy||!!s.saving;
}
async function saveTimetable(publish){
  const s=timetableState;if(s.busy)return;
  if(publish&&!s.validation?.valid)return;
  if(publish&&!confirm('برنامه زمانی و تخصیص اساتید برای این سال تحصیلی اعمال شود؟'+(s.validation.removable_connections?' '+timetableNumber(s.validation.removable_connections)+' اتصال خارج از نصاب و بدون نمره حذف می‌شود.':'')))return;
  const version=s.version;
  s.busy=true;s.saving=true;updateTimetableStatus();
  try{
    const r=await ttApi(s,publish?'publish':'','POST',{draft:s.draft,revision:s.revision});
    if(s!==timetableState)return;
    s.revision=r.revision;s.published=r.published;s.publishedStale=r.published_stale;if(version===s.version)s.dirty=false;
    s.notice=publish?'برنامه زمانی تأیید و اعمال شد.':'پیش‌نویس ذخیره شد.';
    if(publish)await reloadModernData();
    updateTimetableStatus();
  }catch(e){toast(e.message);scheduleTimetableValidation();}
  finally{if(s===timetableState){s.busy=false;s.saving=false;updateTimetableStatus();}}
}
async function generateTimetable(){
  const s=timetableState;if(s.busy)return;
  const version=s.version;s.busy=true;s.notice='در حال تولید برنامه…';renderTimetable();
  try{
    await ttApi(s,'generate','POST',{draft:s.draft});
    let result;
    do{await new Promise(resolve=>setTimeout(resolve,350));result=await ttApi(s,'status');}while(result.status==='running');
    if(s!==timetableState)return;
    s.notice=result.message??(result.errors??[]).join('\n');
    if(result.status==='complete'&&version===s.version){
      s.draft.entries=result.entries;s.view='classes';s.notice='برنامه زمانی تولید شد. امتیاز هزینه: '+timetableNumber(result.score??0);ttChanged();
    }else if(result.status==='complete')s.notice='تنظیمات هنگام محاسبه تغییر کرده است؛ دوباره تولید کنید.';
    else if(result.status==='incomplete'&&version===s.version&&result.entries?.length&&confirm('برنامه کامل یافت نشد. پیش‌نویس جزئی جایگزین شود؟')){s.draft.entries=result.entries;s.view='classes';ttChanged();}
    else if(result.status==='cancelled')s.notice='محاسبه لغو شد.';
    else if(result.status==='invalid'&&!s.notice)s.notice='محدودیت‌ها ناسازگار هستند.';
  }catch(e){s.notice=e.message;}
  finally{if(s===timetableState){s.busy=false;renderTimetable();scheduleTimetableValidation();}}
}

function renderPersonalTimetable(){
  const s=timetableState,root=byId('timetableContent');timetableDestroy(timetableSelects);root.replaceChildren();
  root.append(timetableSelect('سال تحصیلی',academicYearTable.rows.map(y=>({value:y.id,label:y.name})),s.year,v=>loadTimetable(Number(v))));
  if(s.data.status!=='published'){root.append(timetableElement('p',s.data.status==='stale'?'برنامه نیازمند بازبینی مدیریت است.':'برنامه تأییدشده موجود نیست.'));return;}
  const d=s.data;
  root.append(MatrixTable.render({label:'روز',columns:Array.from({length:Math.max(...d.periods)},(_,key)=>({key,label:'زنگ '+timetableNumber(key+1)})),rows:timetableDays.map((label,key)=>({label,key})),renderCell:(row,col)=>{
    const e=d.entries.find(x=>x.day===row.key&&x.period===col.key);
    return ttReadCell(e?.class_name,e?.subject_name);
  }}));
  root.append(timetableButton('چاپ برنامه شخصی',()=>openExistingPreview('/timetable-print.html?year='+s.year+'&mode=personal')));
}
function ttReadCell(primary,secondary){
  const block=timetableElement('div',null,'ui-matrix-cell');
  block.append(timetableElement('span',primary??'—'),timetableElement('small',secondary??''));return block;
}
function renderPublishedTimetable(root){
  const s=timetableState,d=s.published;
  if(!d)return;
  if(s.publishedStale){root.append(timetableElement('p','نسخه تأییدشده با اطلاعات فعلی سازگار نیست. برای انتشار دوباره، پیش‌نویس را تنظیم کنید.'));return;}
  const classes=ttClasses();
  if(!classes.some(c=>c.id===s.classId))s.classId=classes[0]?.id;
  const mode=s.publishedMode??'class';
  root.append(timetableSelect('نمای برنامه',[{value:'class',label:'صنف'},{value:'staff',label:'اساتید'}],mode,v=>{s.publishedMode=v;renderTimetable();}));
  if(mode==='class'){
    root.append(timetableSelect('صنف',classes.map(c=>({value:c.id,label:c.name})),s.classId,v=>{s.classId=Number(v);renderTimetable();}));
    root.append(MatrixTable.render({label:'روز',columns:Array.from({length:Math.max(...d.periods)},(_,key)=>({key,label:'زنگ '+timetableNumber(key+1)})),rows:timetableDays.map((label,key)=>({label,key})),renderCell:(row,col)=>{
      const e=d.entries.find(x=>x.class_id===s.classId&&x.day===row.key&&x.period===col.key);
      return ttReadCell(ttSubject(e?.subject_id)?.name,d.teachers.find(t=>t.teacher_id===e?.teacher_id)?.display_name|| (e?ttName(e.teacher_id):''));
    }}));
  }else{
    const offset=c=>d.shifts.find(x=>x.shift===String(c?.shift??''))?.offset??0;
    const max=Math.max(0,...classes.map(offset)),groups=[],columns=[];
    d.periods.forEach((n,day)=>{if(n){groups.push({label:timetableDays[day],count:n+max});for(let period=0;period<n+max;period++)columns.push({day,period,label:timetableNumber(period+1)});}});
    root.append(MatrixTable.render({label:'استاد',groups,columns,rows:teacherTable.rows.map(t=>({key:t.id,label:t.fullName})),renderCell:(row,col)=>{
      const e=d.entries.find(x=>x.teacher_id===row.key&&x.day===col.day&&x.period+offset(ttClass(x.class_id))===col.period);
      return ttReadCell(ttClass(e?.class_id)?.name,ttSubject(e?.subject_id)?.name);
    }}));
  }
  root.append(timetableButton('چاپ برنامه',()=>openExistingPreview('/timetable-print.html?year='+s.year+'&mode='+mode+(mode==='class'?'&class_id='+s.classId:''))));
}
