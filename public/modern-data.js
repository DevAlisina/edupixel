'use strict';

let modernReady=false, modernAccount=null, academicToken=0, academicLoadedKey=null;
let assignmentRows=[], renderedModernHash=null;
const readinessLabels=new Map();
const admissionCodes={NEW_ADMISSION:'جدیدالشمول',PLACEMENT:'سویه',IMMIGRANT:'مهاجر',READMISSION:'شمولیت مجدد',TRANSFER_IN:'نقل مکان'};
const statuses={REGISTERED:'ثبت‌نام شده',SUCCESSFUL:'موفق',NEEDS_MORE_EFFORT:'تلاش بیشتر',EXCUSED:'معذرتی',ABSENT:'غایب',DEPRIVED:'محروم',PROMOTED:'ارتقا صنف',CONDITIONAL:'مشروط',REPEAT_CLASS:'تکرار صنف',TRANSFERRED_OUT:'سه پارچه'};
const classFields={name:'name',grade:'grade_level',group:'section_group',shift:'shift',yearId:'academic_year_id',term1Days:'term1_instructional_days',annualDays:'term2_instructional_days',term1Deprivation:'term1_deprivation_days',annualDeprivation:'deprivation_days',teacherId:'homeroom_teacher_id',committee1:'committee_member_1',committee2:'committee_member_2',committee3:'committee_member_3',academicDirector:'academic_director',headTeacher:'head_teacher'};
const classNumberKeys=new Set(['yearId','term1Days','annualDays','term1Deprivation','annualDeprivation','teacherId']);
const str=value=>value==null?'':String(value);
const valueOrNull=value=>str(value).trim()||null;
const numberOrNull=value=>value===''||value==null?null:Number(String(value).replace(/[۰-۹٠-٩]/g,d=>String(d.charCodeAt(0)&15)));
const safeArray=value=>Array.isArray(value)?value:[];

async function modernApi(path,method='GET',body) {
  const options={method,credentials:'same-origin'};
  if(body!==undefined){options.headers={'Content-Type':'application/json'};options.body=JSON.stringify(body);}
  const response=await fetch(path,options);
  const result=await response.json().catch(()=>({}));
  if(response.status===401){location.replace('/login.html');throw new Error('ابتدا وارد شوید.');}
  if(!response.ok)throw new Error(result.error||result.message||'درخواست انجام نشد ('+response.status+').');
  return result;
}

async function persistAvatar(resource,id,choice){
  const path='/api/'+resource+'/'+id+'/avatar';
  if(choice.file){
    const response=await fetch(path,{method:'PUT',body:choice.file,credentials:'same-origin'});
    if(response.status===401){location.replace('/login.html');throw new Error('ابتدا وارد شوید.');}
    if(!response.ok){const error=await response.json().catch(()=>({}));throw new Error(error.error||'ذخیره عکس نمایه ناموفق بود.');}
  }else if(choice.ref?.startsWith('preset:')){
    await modernApi(path,'PUT',{avatar_ref:choice.ref});
  }else if(!choice.ref){
    await modernApi(path,'DELETE');
  }
}

function refreshAccountAvatar(){
  const choice={url:modernAccount.avatar_url};
  renderAvatar(byId('profileButton'),choice);
  renderAvatar(byId('profileAvatar'),choice);
}

function solarDisplay(iso){
  if(!iso)return '';
  const date=new Date(String(iso).slice(0,10)+'T12:00:00Z');
  if(Number.isNaN(date.getTime()))return str(iso);
  const parts=Object.fromEntries(solarCalendar.formatToParts(date).map(p=>[p.type,p.value]));
  return parts.year+'/'+parts.month.padStart(2,'0')+'/'+parts.day.padStart(2,'0');
}

function isoDate(value){
  if(!value)return null;
  const converted=solarDatePicker.parseNumeric(String(value));
  if(!converted)throw new Error('تاریخ شمسی معتبر وارد کنید.');
  return converted;
}

function mapMembership(m){
  return {...m,membershipNumber:m.id,admission_type:admissionCodes[m.admission_type]||m.admission_type||'',admission_date:solarDisplay(m.admission_date),
    withdrawal:m.is_dismissed?{date:solarDisplay(m.dismissed_at),letter:m.dismissal_letter_number,authority:m.dismissal_authority}:null};
}

function mapStudent(row){
  const memberships=safeArray(row.memberships).map(mapMembership);
  const current=memberships.find(m=>m.id===row.membership_id)||memberships[0]||{};
  return {...row,...current,id:row.id,photo:row.photo_path||'',photo_path:row.photo_path||'',birth_date:solarDisplay(row.birth_date),membershipNumber:row.membership_id,
    membershipHistory:memberships.filter(m=>m.id!==row.membership_id).reverse()};
}

function mapClass(row){
  return {...row,...Object.fromEntries(Object.entries(classFields).map(([key,field])=>[key,row[field]??''])),grade:Number(row.grade_level)};
}

function mapEnrollments(rows){
  enrollmentStore.clear();attendanceStore.clear();annualExceptions.clear();
  for(const row of rows){
    const mapped={...row,studentId:String(row.student_id),membershipNumber:row.membership_id};
    if(!enrollmentStore.has(row.class_id))enrollmentStore.set(row.class_id,[]);
    enrollmentStore.get(row.class_id).push(mapped);
    annualExceptions.set(row.id,!!row.annual_exception);
    for(const [period,prefix] of [['TERM_1','term1'],['TERM_2','term2']]){
      const values=Object.fromEntries(attendanceKeys.map((key,i)=>[key,(row[prefix+'_'+key]>0||(row[prefix+'_attendance_mask']&(1<<i)))?row[prefix+'_'+key]:'']));
      attendanceStore.set(periodKey(row.id,period),{...values,exception:!!row[prefix+'_attendance_exception']});
    }
  }
}

function resultStatus(row,period){
  const value=row[period==='TERM_1'?'term1_status':'term2_status'];
  if(value==='PROMOTED'&&String(selectedClass()?.grade)==='12')return 'فارغ';
  return statuses[value]||value||'تعیین نشده';
}

async function reloadModernData(){
  const admin=modernAccount.is_admin;
  const [classes,years,students,enrollments,assignments,school,users,teachers,subjects]=await Promise.all([
    modernApi('/api/classes'),modernApi('/api/academic-years'),modernApi('/api/students'),modernApi('/api/enrollments'),modernApi('/api/class-subjects'),modernApi('/api/school-settings'),
    admin?modernApi('/api/users'):[],admin?modernApi('/api/teachers'):[],admin?modernApi('/api/subjects'):[]
  ]);
  classTable.rows=safeArray(classes).map(mapClass);
  academicYearTable.rows=safeArray(years).map(y=>({...y,startDate:solarDisplay(y.start_date),endDate:solarDisplay(y.end_date)}));
  studentTable.rows=safeArray(students).map(mapStudent);
  managedUsers.splice(0,managedUsers.length,...safeArray(users).map(u=>({...u,status:u.is_active?'فعال':'غیرفعال',created:solarDisplay(u.created_at),updated:solarDisplay(u.updated_at)})));
  const usersById=new Map(managedUsers.map(u=>[u.id,u]));
  teacherTable.rows=safeArray(teachers).map(t=>({...t,fullName:t.full_name,username:t.username||usersById.get(t.user_id)?.username||''}));
  assignmentRows=safeArray(assignments);
  if(!admin){
    const teachersById=new Map();
    for(const cls of classes)if(cls.homeroom_teacher_id)teachersById.set(cls.homeroom_teacher_id,{id:cls.homeroom_teacher_id,fullName:cls.homeroom_teacher_name});
    for(const a of assignments)if(a.teacher_id)teachersById.set(a.teacher_id,{id:a.teacher_id,fullName:a.teacher_name});
    teacherTable.rows=[...teachersById.values()];
  }
  subjectTable.rows=admin?safeArray(subjects):[...new Map(assignmentRows.map(a=>[a.subject_id,{id:a.subject_id,name:a.subject_name}])).values()];
  classSubjectAssignments.records.clear();classSubjectAssignments.orders.clear();
  for(const a of assignmentRows){
    if(!classSubjectAssignments.records.has(a.class_id)){classSubjectAssignments.records.set(a.class_id,new Map());classSubjectAssignments.orders.set(a.class_id,new Map());}
    classSubjectAssignments.records.get(a.class_id).set(a.subject_id,str(a.teacher_id));
    classSubjectAssignments.orders.get(a.class_id).set(a.subject_id,a.sort_order??0);
  }
  mapEnrollments(safeArray(enrollments));
  byId('schoolName').textContent=school.school_name;
  const wasDirty=schoolDraft.dirty;
  schoolDraft.saved={schoolFullName:school.school_name||'',schoolProvince:school.province||'',schoolDistrict:school.education_office||'',schoolPrincipal:school.principal||''};
  if(!wasDirty||!modernReady)schoolDraft.reset();
  syncWorkspaceChoices();
  academicLoadedKey=null;
  if(modernReady){
    modernAccount=await modernApi('/api/auth/session');
    refreshAccountAvatar();
    await modernHost.sync();
    await refreshAcademicData(false);
  }
}

async function refreshAfterTableSave(table){
  // These mutations affect academic records, not application settings or account data.
  const academic = [attendanceTable, marksTable, enrollmentTable, enrollmentProfileTable].includes(table);
  if (!academic && table !== studentTable) return reloadModernData();
  academicLoadedKey = null;
  ++academicToken;
  const [enrollments, students] = await Promise.all([
    modernApi('/api/enrollments'), table === studentTable ? modernApi('/api/students') : null
  ]);
  mapEnrollments(safeArray(enrollments));
  if (students !== null) studentTable.rows = safeArray(students).map(mapStudent);
  if (classKey()) await refreshAcademicData(false);
}

function canWriteSubject(classId,subjectId){
  if(!modernAccount)return false;
  return modernAccount.is_admin||classTable.rows.some(c=>c.id===classId&&c.homeroom_teacher_id===modernAccount.teacher_id)||assignmentRows.some(a=>a.class_id===classId&&a.subject_id===subjectId&&a.teacher_id===modernAccount.teacher_id);
}

function allowedPage(destination){
  return !!modernAccount&&(modernAccount.is_admin||['dashboard','help','students','classes','class-records','student-records','student-profile','enrollments','enrollment-profile','attendance','grades','extended','password'].includes(destination));
}

function canEditPage(page){
  return !!modernAccount&&(modernAccount.is_admin||page===pages.attendance||page===pages.grades);
}

function canEditTable(table){
  if(!modernAccount)return false;
  if(table===marksTable&&academicLoadedKey!==classKey()+':'+term.value){toast('ابتدا اطلاعات نمرات را دریافت کنید.');return false;}
  return modernAccount.is_admin||table===attendanceTable||table===marksTable;
}

function configureRole(){
  const admin=modernAccount.is_admin;
  byId('profileName').textContent=admin?'مدیر سامانه':teacherTable.rows.find(t=>t.id===modernAccount.teacher_id)?.fullName||modernAccount.username;
  byId('profileUsername').textContent=modernAccount.username;
  refreshAccountAvatar();
  if(admin)return;
  const hide=['school-settings','teachers','academic-years','subjects','class-subjects','users','settings','report/grade12-summary','students/new','enrollments/new','teachers/new','academic-years/new','classes/new','subjects/new','class-subjects/new'];
  for(const id of hide)document.querySelectorAll('[data-target="'+id+'"]').forEach(el=>el.hidden=true);
  for(const id of ['teacherEmptyAdd','academicYearEmptyAdd','subjectEmptyAdd','classEmptyAdd','studentEmptyAdd','enrollmentEmptyAdd'])byId(id)?.setAttribute('hidden','');
  profileToolbar.setActions([{label:'سوانح',run:()=>openStudentRecordPreview(profileId)}]);
  enrollmentProfileToolbar.setActions([{label:'کارنامه',run:()=>openExistingPreview('/transcript/?enrollment_id='+enrollmentProfileId)}]);
}

async function refreshAcademicData(draw=true){
  const id=classKey(), period=term.value, token=++academicToken;
  if(!id){markStore.clear();readinessLabels.clear();academicLoadedKey=null;return;}
  try{
    const [grades,report]=await Promise.all([modernApi('/api/grades?class_id='+id),modernApi('/api/classes/'+id+'/reports?term='+period)]);
    if(token!==academicToken)return;
    markStore.clear();readinessLabels.clear();
    for(const row of safeArray(grades)){
      const key=periodKey(row.enrollment_id,row.term);
      const scores=markStore.get(key)||{};scores[row.subject_id]=row.score;markStore.set(key,scores);
    }
    for(const row of safeArray(report.enrollments)){
      const prefix=period==='TERM_1'?'term1':'term2';
      const result=row.report||{}, summary=result.summary||{};
      let label='آماده نیست';
      if(period==='TERM_2'&&row.term1_status==='DEPRIVED')label='محروم چهار و نیم ماهه';
      else if(period==='TERM_2'&&row.term1_status==='REGISTERED')label='نتیجه چهار و نیم ماهه قطعی نشده';
      else if(['ABSENT','TRANSFERRED_OUT'].includes(row[prefix+'_status']))label='وضعیت اداری';
      else if(result.term_1_needs_review||(period==='TERM_2'&&result.term_2_needs_review))label='نیازمند بررسی مجدد';
      else if(summary.result_code)label='قطعی';
      else if(summary.subject_count>0&&safeArray(result.subjects).every(s=>(s.term1_score!=null||(period==='TERM_2'&&row.annual_exception))&&(period==='TERM_1'||s.term2_score!=null))&&
        (period==='TERM_1'?['term1']:['term1','term2']).every(p=>report.classroom[p+'_instructional_days']!=null&&report.classroom[p==='term1'?'term1_deprivation_days':'deprivation_days']!=null&&attendanceKeys.every((k,i)=>row[p+'_'+k]>0||(row[p+'_attendance_mask']&(1<<i)))&&(row[p+'_attendance_exception']||attendanceKeys.reduce((n,k)=>n+row[p+'_'+k],0)===report.classroom[p+'_instructional_days'])))label='آمادهٔ قطعی‌سازی';
      readinessLabels.set(row.id,label);
    }
    academicLoadedKey=id+':'+period;
    if(draw){
      const route=readRoute();
      if(route==='grades')updateMarksTable();
      else if(route==='enrollments'||route==='enrollment-profile'){
        const table=route==='enrollments'?enrollmentTable:enrollmentProfileTable;
        const column=table.columns.findIndex(c=>c.key==='readiness');
        if(!table.editing&&column>=0)for(const {id,element} of table.selectionRows.values()){
          const cell=element.cells[column], label=readinessLabels.get(id)||'در حال بررسی';
          if(cell&&cell.textContent!==label)cell.textContent=label;
        }
      }
    }
  }catch(error){toast(error.message);}
}

async function showModernRoute(moveFocus=false){
  renderedModernHash=location.hash;
  const destination=readRoute();
  renderPage(destination,moveFocus);
  if(['enrollments','enrollment-profile','attendance','grades'].includes(destination))await refreshAcademicData();
}

function studentPayload(row){
  const payload={};
  for(const [key] of identityFields){
    if(key==='photo')continue;
    const value=row[key];
    payload[key]=['birth_date','admission_date'].includes(key)?isoDate(value):key==='admission_year'?numberOrNull(value):key==='admission_type'?(Object.keys(admissionCodes).find(code=>admissionCodes[code]===value)||valueOrNull(value)):valueOrNull(value);
  }
  payload.guardian_name=null;
  return payload;
}

async function persistTable(table,rows){
  if(!canEditTable(table))throw new Error('دسترسی مجاز نیست یا اطلاعات هنوز دریافت نشده است.');
  const period=term.value, classId=classKey();
  if(table===attendanceTable){
    const old=new Map(table.rows.map(r=>[r.id,r]));
    for(const row of rows){
      const before=old.get(row.id);
      if(before&&[...attendanceKeys,'exception'].every(k=>str(before[k])===str(row[k])))continue;
      await modernApi('/api/enrollments/'+row.id+'/attendance','PATCH',{term:period,exception:!!row.exception,...Object.fromEntries(attendanceKeys.map(k=>[k,numberOrNull(row[k])]))});
    }
    return;
  }
  if(table===marksTable){
    const annual=period==='TERM_2', subjects=assignedSubjects(), records=currentEnrollments();
    const byId=new Map(rows.map(row=>[row.id,row]));
    const assignments=new Map(assignmentRows.filter(a=>a.class_id===classId).map(a=>[a.subject_id,a]));
    const requests=[];
    for(const record of records){
      const scores={},oldScores=markStore.get(periodKey(record.id,period))||{};
      const row=annual?byId.get(record.id):null;
      if(annual&&!row)continue;
      const exception=annual?!!row.exception:false,changedException=annual&&exception!==!!annualExceptions.get(record.id);
      for(const subject of subjects){
        const assignment=assignments.get(subject.id);
        if(!assignment)continue;
        const raw=annual?row['subject_'+subject.id]:byId.get(subject.id)?.['student_'+record.id];
        const next=numberOrNull(raw);
        if(next!==numberOrNull(oldScores[subject.id])||changedException)scores[assignment.id]=next;
      }
      if(!Object.keys(scores).length)continue;
      requests.push({enrollment_id:record.id,term:period,scores,...(annual?{annual_exception:exception}:{})});
    }
    for(const request of requests)await modernApi('/api/grades/batch','POST',request);
    return;
  }
  const config=table===teacherTable?['teachers',r=>({full_name:r.fullName,user_id:managedUsers.find(u=>u.username===r.username)?.id??null})]:
    table===academicYearTable?['academic-years',r=>({name:r.name,start_date:isoDate(r.startDate),end_date:isoDate(r.endDate)})]:
    table===classTable?['classes',r=>Object.fromEntries(Object.entries(classFields).map(([key,field])=>[field,key==='grade'?String(integerValue(r[key])):classNumberKeys.has(key)?numberOrNull(r[key]):str(r[key])]))]:
    table===subjectTable?['subjects',r=>({name:r.name})]:
    table===studentTable?['students',studentPayload]:
    table===enrollmentTable||table===enrollmentProfileTable?['enrollments',r=>({membership_id:r.membership_id??studentIndex().get(String(r.studentId))?.membership_id,class_id:classId,term1_remarks:r.term1_remarks||'',term2_remarks:r.term2_remarks||''})]:null;
  if(!config)throw new Error('جدول قابل ذخیره نیست.');
  const [resource,payload]=config,old=new Map(table.rows.map(r=>[r.id,r]));
  if(table===studentTable&&rows.length>1&&rows.every(r=>r.id==null&&!r.photoFile)){
    await modernApi('/api/students/bulk','POST',{students:rows.map(payload),class_id:null});return;
  }
  for(const [index,row] of rows.entries()){
    const previous=old.get(row.id),body=payload(row);
    if(resource==='enrollments'&&previous)body.membership_id=previous.membership_id;
    const previousBody=previous?payload(previous):null;
    const dirty=!previousBody||Object.entries(body).some(([k,v])=>v!==previousBody[k]);
    let saved;
    if(dirty){
      saved=await modernApi('/api/'+resource+(row.id!=null?'/'+row.id:''),row.id!=null?'PATCH':'POST',body);
      if(saved?.id!=null){
        row.id=saved.id;
        if(table.draft?.[index])table.draft[index].id=saved.id;
      }
      if(resource==='enrollments'&&saved?.membership_id){
        row.membership_id=saved.membership_id;
        if(table.draft?.[index])table.draft[index].membership_id=saved.membership_id;
      }
    }
    if(resource==='teachers'&&row.avatarDraft){
      const id=saved?.id??row.id;
      await persistAvatar('teachers',id,row.avatarDraft);
      if(table.draft?.[index]){
        table.draft[index].avatar_ref=row.avatarDraft.ref;
        table.draft[index].avatarDraft=null;
      }
    }
    if(resource==='students'&&row.photoFile){
      const id=saved?.id??row.id;
      const response=await fetch('/api/students/'+id+'/photo',{method:'PUT',body:row.photoFile});
      if(!response.ok){const error=await response.json().catch(()=>({}));throw new Error(error.error||'ذخیره عکس ناموفق بود.');}
      URL.revokeObjectURL(row.photo);
      if(table.draft?.[index]){table.draft[index].photoFile=null;table.draft[index].photo='/api/students/'+id+'/photo';}
    }
  }
}

async function persistMembership(student,action,values){
  if(action==='withdraw'){
    await modernApi('/api/students/'+student.id+'/dismiss','POST',{membership_id:student.membership_id,dismissed_at:isoDate(values.date),dismissal_letter_number:valueOrNull(values.letter),dismissal_authority:valueOrNull(values.authority),admission_grade:valueOrNull(values.admission_grade),admission_section:valueOrNull(values.admission_section),admission_year:numberOrNull(values.admission_year)});
  }else{
    await modernApi('/api/students/'+student.id+'/readmit','POST',{membership_id:student.membership_id,asas_number:values.asas_number,admission_date:isoDate(values.admission_date),admission_letter_number:valueOrNull(values.admission_letter_number),admission_authority:valueOrNull(values.admission_authority)});
  }
}

async function saveAssignment(classId,subjectId,changes){
  if(!modernAccount.is_admin)throw new Error('دسترسی مجاز نیست.');
  const old=assignmentRows.find(a=>a.class_id===classId&&a.subject_id===subjectId);
  if(!changes){if(old){await modernApi('/api/class-subjects/'+old.id,'DELETE');assignmentRows=assignmentRows.filter(a=>a.id!==old.id);}return;}
  const saved=await modernApi('/api/class-subjects'+(old?'/'+old.id:''),old?'PATCH':'POST',{class_id:classId,subject_id:subjectId,...changes});
  if(old)Object.assign(old,saved);else assignmentRows.push(saved);
  academicLoadedKey=null;
}

async function openWorkbookWorker(file){
  const worker=new Worker('/excel-import-worker.js');
  let pending=null;
  function request(message,transfer=[]){return new Promise((resolve,reject)=>{
    if(pending){pending.reject(new Error('عملیات اکسل جایگزین شد.'));}pending={resolve,reject};
    worker.postMessage(message,transfer);
  });}
  worker.onmessage=({data})=>{const item=pending;pending=null;if(!item)return;if(data.type==='error')item.reject(new Error(data.message));else item.resolve(data);};
  worker.onerror=()=>{pending?.reject(new Error('خواندن فایل اکسل ممکن نشد.'));pending=null;};
  try{
    const buffer=await file.arrayBuffer();const opened=await request({type:'open',buffer},[buffer]);
    return {sheets:opened.sheets,sheet:name=>request({type:'sheet',name}),close(){pending?.reject(new Error('صفحه بسته شد.'));pending=null;worker.terminate();}};
  }catch(error){worker.terminate();throw error;}
}

function renderStudentPager(table){
  if(!table.container?.parentElement)return;
  let pager=byId('studentPager');
  if(!pager){pager=document.createElement('div');pager.id='studentPager';pager.className='ui-student-pager';table.container.after(pager);}
  pager.hidden=table.editing||table.pageCount<=1;
  if(pager.hidden)return;
  const pages=table.pageCount;
  const previous=document.createElement('button'),next=document.createElement('button'),label=document.createElement('span');
  previous.type=next.type='button';previous.textContent='قبلی';next.textContent='بعدی';label.textContent=(table.pageIndex+1)+' / '+pages;
  previous.disabled=table.pageIndex===0;next.disabled=table.pageIndex===pages-1;
  previous.onclick=()=>{table.pageIndex--;table.render();};next.onclick=()=>{table.pageIndex++;table.render();};pager.replaceChildren(previous,label,next);
}

async function logoutModern(){try{await modernApi('/api/auth/logout','POST',{});await modernHost.disconnect();location.replace('/login.html');}catch(error){toast(error.message);}}

function mountRecordActions(){
  if(!modernAccount.is_admin)return;
  for(const [table,resource] of [[teacherTable,'teachers'],[academicYearTable,'academic-years'],[classTable,'classes'],[subjectTable,'subjects'],[studentTable,'students']]){
    const controls=document.createElement('div');controls.className='ui-student-pager';
    const edit=document.createElement('button'),remove=document.createElement('button');
    edit.type=remove.type='button';edit.textContent='ویرایش';remove.textContent='حذف';
    edit.onclick=()=>{if(table===studentTable){toast('برای ویرایش، نمایه دانش‌آموز را باز کنید.');return;}if(table.rows.length)table.beginEdit();};
    remove.onclick=()=>{if(!table.rows.length)return;table.beginSelection(async ids=>{
      if(!ids.length)return toast('حداقل یک ردیف انتخاب کنید.');
      if(!confirm('اطلاعات '+ids.length.toLocaleString('fa-AF')+' ردیف انتخاب‌شده و سوابق وابسته حذف شوند؟'))return;
      try{for(const id of ids)await modernApi('/api/'+resource+'/'+id,'DELETE');table.endSelection();await reloadModernData();table.render();toast('اطلاعات حذف شدند.');}
      catch(error){toast(error.message);await reloadModernData();table.endSelection();}
    });};
    controls.append(edit,remove);table.container.before(controls);
  }
}

async function initializeModern(){
  try{
    modernAccount=await modernApi('/api/auth/session');
    if(modernAccount.must_change_password){location.replace('/login.html?password');return;}
    await reloadModernData();
    if(modernAccount.is_admin){
      const settings=await modernApi('/api/technical-settings');
      window.edupixelNetworkRuntime=settings.mdns_runtime;
      networkDraft.saved={all:settings.all_interfaces,mdns:!!settings.mdns_name,domain:settings.mdns_name?settings.mdns_name+'.local':'edupixel.local'};
      networkDraft.reset();
      mountUiTemplatePicker(byId('settings-page'));
    }
    configureRole();
    let stored={};
    try{stored=JSON.parse(sessionStorage.getItem('edupixel.modern.workspace')||'{}');}catch{}
    workspaceYear.native.value=stored.year||'';workspaceYear.sync();syncWorkspaceChoices();
    classroom.native.value=stored.classId||'';classroom.sync();term.native.value=stored.term==='TERM_2'?'TERM_2':'TERM_1';term.sync();updateExtendedWorkspace();
    for(const select of [workspaceYear,classroom,term])select.native.addEventListener('change',()=>{
      try{sessionStorage.setItem('edupixel.modern.workspace',JSON.stringify({year:workspaceYear.value,classId:classroom.value,term:term.value}));}catch{}
      academicLoadedKey=null;refreshAcademicData(false);
    });
    modernReady=true;document.body.classList.remove('modern-loading');byId('startupStatus').hidden=true;
    mountRecordActions();
    await showModernRoute();
    await modernAppearance.restore();
    await modernHost.connect();
  }catch(error){
    const status=byId('startupStatus');status.replaceChildren(document.createTextNode(error.message+' '));
    const link=document.createElement('a');link.href='/classic.html';link.textContent='باز کردن رابط کلاسیک';status.append(link);
    status.hidden=false;document.body.classList.add('modern-loading');
  }
}

initializeModern();
