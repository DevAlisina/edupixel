'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const source=fs.readFileSync(require.resolve('../public/modern.js'),'utf8');
let direction='rtl', scale=1, rowSize=52;
const context={getComputedStyle:()=>({direction,getPropertyValue:key=>({'--ui-scale':scale,'--grid-row-size':rowSize,'--grid-extra-column-size':164}[key])}),modernReady:true,canEditTable:()=>true,document:{createElement:tag=>({tag,style:{},children:[],append(child){this.children.push(child)}})}};
const EditableTable=vm.runInNewContext(source.slice(source.indexOf('    class EditableTable {'),source.indexOf('    function assignTableIds'))+'\nEditableTable',context);
function grid({rtl=true,width=800,height=350,header=44,rows=[52,68],columns=[78,164,164]}={}){
  direction=rtl?'rtl':'ltr';
  const table=Object.create(EditableTable.prototype);
  const total=columns.reduce((a,b)=>a+b,0);
  const start=rtl?width-total:0;
  let x=rtl?width:0,y=header;
  table.gridSurface={getBoundingClientRect:()=>({left:0,top:0,width,height})};
  table.container={};
  table.columnGroup={children:columns.map(w=>{const left=rtl?x-w:x;x+=rtl?-w:w;return {getBoundingClientRect:()=>({left,right:left+w,width:w})}})};
  const rowBounds=[header,...rows.map(h=>y+=h)];
  const headers=columns.map(w=>({getBoundingClientRect:()=>({width:w})}));
  table.table={tHead:{rows:[{cells:headers}]},getBoundingClientRect:()=>({left:start,right:start+total,bottom:y,width:total}),rows:rowBounds.map(bottom=>({getBoundingClientRect:()=>({bottom})}))};
  table.gridPath={setAttribute:(name,value)=>table.path=value};
  return table;
}
test('RTL extensions follow actual header, unequal row heights and column boundaries',()=>{
  const t=grid();t.paintGridLines();
  for(const line of ['M394 43.5H0','M394 95.5H0','M394 163.5H0','M722.5 164V350','M558.5 164V350','M230.5 0V350','M0 215.5H800'])assert.ok(t.path.includes(line),line);
});
test('LTR extensions are mirrored and continue the measured column edges',()=>{
  const t=grid({rtl:false});t.paintGridLines();
  for(const line of ['M406 43.5H800','M406 95.5H800','M406 163.5H800','M77.5 164V350','M241.5 164V350','M569.5 0V350','M0 215.5H800'])assert.ok(t.path.includes(line),line);
});
test('identity grid uses its taller blank-row cadence after the real header',()=>{
  scale=.85;rowSize=112;
  try{
    const t=grid({header:45,rows:[]});t.paintGridLines();
    assert.ok(t.path.includes('M394 44.5H0'));
    assert.ok(t.path.includes('M0 139.7H800'));
  }finally{scale=1;rowSize=52}
});
test('scrollable wide table still extends its real columns into blank rows',()=>{
  const t=grid({width:406});t.paintGridLines();
  assert.ok(t.path.includes('M328.5 164V350'));
  assert.ok(t.path.includes('M0 215.5H406'));
  assert.ok(!t.path.includes('H0'));
});
test('blank-cell click uses the real column rectangle and does not append in extra columns',()=>{
  const t=grid();
  t.addRow=opts=>t.appended=opts.columnIndex;
  t.onBlankGridClick({target:t.gridSurface,clientX:600,clientY:200});assert.equal(t.appended,1);
  t.appended=null;t.onBlankGridClick({target:t.gridSurface,clientX:200,clientY:200});assert.equal(t.appended,null);
  t.fixedRows=true;t.onBlankGridClick({target:t.gridSurface,clientX:600,clientY:200});assert.equal(t.appended,null);
});

test('empty table uses real header widths even when col geometry is missing',()=>{
  const t=grid({rows:[]});
  t.columnGroup.children.forEach(col=>{col.getBoundingClientRect=()=>({left:0,right:0,width:0});});
  t.paintGridLines();
  for(const line of ['M722.5 44V350','M558.5 44V350','M394.5 44V350','M0 95.5H800'])assert.ok(t.path.includes(line),line);
  t.addRow=opts=>t.appended=opts.columnIndex;
  t.onBlankGridClick({target:t.gridSurface,clientX:600,clientY:100});
  assert.equal(t.appended,1);
});
test('sticky header displacement does not move blank grid boundaries',()=>{
  const t=grid({rtl:false,rows:[]});
  t.table.tHead.rows[0].cells[0].getBoundingClientRect=()=>({left:250,right:328,width:78});
  t.paintGridLines();
  assert.ok(t.path.includes('M77.5 44V350'));
  assert.ok(t.path.includes('M241.5 44V350'));
});
test('directional display content does not change table cell direction',()=>{
  const t=Object.create(EditableTable.prototype);
  t.draft=null;
  t.body={id:'classTableBody'};
  const cell=t.makeCell({key:'grade',dir:'ltr'}, {grade:7}, 0);
  assert.equal(cell.dir,undefined);
  assert.equal(cell.children[0].dir,'ltr');
  assert.equal(cell.children[0].textContent,7);
  assert.equal(cell.style.textAlign,'left');
});

function keyboardGrid({fixedRows=false}={}) {
  const t=Object.create(EditableTable.prototype);
  const body={};
  const rows=Array.from({length:2},()=>({parentElement:body,cells:[]}));
  rows[0].nextElementSibling=rows[1];
  for(const row of rows) {
    row.cells=Array.from({length:3},(_,i)=>{
      const cell={parentElement:row,cellIndex:i};
      const control={disabled:i===0,tabIndex:0,getClientRects:()=>[{}],closest:()=>cell,matches:()=>true,focus(){t.focused=this},scrollIntoView(){}};
      cell.querySelectorAll=()=>[control];cell.control=control;return cell;
    });
    row.cells[0].nextElementSibling=row.cells[1];row.cells[1].nextElementSibling=row.cells[2];
  }
  Object.assign(t,{body,draft:[{},{}],fixedRows,editScope:null,addRow(opts){this.appended=opts;}});
  return {t,rows,key(row,col,key,extra={}) {
    const event={key,target:rows[row].cells[col].control,preventDefault(){this.defaultPrevented=true},...extra};
    t.onGridKey(event);return event;
  }};
}
test('Enter focuses the same column on the next row',()=>{
  const g=keyboardGrid();const e=g.key(0,1,'Enter');
  assert.equal(g.t.focused,g.rows[1].cells[1].control);assert.equal(e.defaultPrevented,true);
});
test('Tab preserves native traversal until the last editable cell',()=>{
  const g=keyboardGrid();
  assert.equal(g.key(0,1,'Tab').defaultPrevented,undefined);
  assert.equal(g.key(0,2,'Tab').defaultPrevented,undefined);
  assert.equal(g.key(1,2,'Tab',{shiftKey:true}).defaultPrevented,undefined);
  assert.equal(g.key(1,2,'Tab').defaultPrevented,true);
  assert.equal(g.t.appended.implicit,true);assert.equal(g.t.appended.columnIndex,undefined);
});
test('Enter appends to the same column only for growable tables',()=>{
  const g=keyboardGrid();g.key(1,1,'Enter');assert.equal(g.t.appended.columnIndex,1);
  const fixed=keyboardGrid({fixedRows:true});fixed.key(1,1,'Enter');assert.equal(fixed.t.appended,undefined);
  assert.equal(fixed.key(1,2,'Tab').defaultPrevented,undefined);
});
test('Enter respects widget activation, IME composition and handled events',()=>{
  const g=keyboardGrid();
  assert.equal(g.key(0,1,'Enter',{isComposing:true}).defaultPrevented,undefined);
  assert.equal(g.key(0,1,'Enter',{defaultPrevented:true}).defaultPrevented,true);
  g.rows[0].cells[1].control.matches=()=>false;
  assert.equal(g.key(0,1,'Enter').defaultPrevented,undefined);
  assert.equal(g.t.focused,undefined);
});

test('option providers and indexed label lookups are shared within a render',()=>{
  const table=Object.create(EditableTable.prototype);
  table.optionCache=new Map();
  let calls=0;
  const column={options:()=>{calls++;return [{value:1,label:'One'},{value:2,label:'Two'}]}};
  assert.equal(table.optionLabel(column,'1'),'One');
  assert.equal(table.optionLabel(column,2),'Two');
  assert.equal(table.optionLabel(column,3),undefined);
  assert.equal(calls,1);
  table.optionCache.clear();
  assert.equal(table.optionLabel(column,1),'One');
  assert.equal(calls,2);
});

test('entering and leaving selection reuses rendered rows',()=>{
  const table=Object.create(EditableTable.prototype);
  table.rows=[{id:1}];table.renderedRows=table.rows;table.draft=null;
  const attributes=new Map();
  const element={setAttribute:(k,v)=>attributes.set(k,v),removeAttribute:k=>attributes.delete(k)};
  table.selectionRows=new Map([['1',{id:1,element}]]);
  table.container={classList:{toggle(){}}};
  table.updateSelectionCount=()=>{};table.updateLayout=()=>{};
  table.render=()=>assert.fail('selection must not rebuild rows');
  assert.equal(table.beginSelection(()=>{}),true);
  assert.equal(attributes.get('aria-selected'),'false');
  table.toggleSelection(1);
  assert.equal(attributes.get('aria-selected'),'true');
  table.endSelection();
  assert.equal(attributes.has('aria-selected'),false);
});

test('unchanged SVG geometry does not write a second path',()=>{
  const table=grid();let writes=0;
  table.gridPath.setAttribute=()=>writes++;
  table.paintGridLines();table.paintGridLines();
  assert.equal(writes,1);
});

test('student index is rebuilt only when the source array changes',()=>{
  const start=source.indexOf('    let indexedStudentRows');
  const end=source.indexOf('    const assignedSubjects',start);
  const students={rows:[{id:1,first_name:'A',father_name:'B'}]};
  const api=vm.runInNewContext(source.slice(start,end)+'\n({studentIndex,studentOptions,studentName})',{studentTable:students});
  assert.equal(api.studentName(1),'A - B');
  assert.equal(api.studentOptions(),api.studentOptions());
  const first=api.studentIndex();
  students.rows=[{id:1,first_name:'C'}];
  assert.notEqual(api.studentIndex(),first);
  assert.equal(api.studentOptions()[1].label,'C');
});

test('typing in a cell does not query layout or scan controls',()=>{
  const table=Object.create(EditableTable.prototype);
  const event={key:'a',get target(){assert.fail('ordinary typing should not inspect the grid');}};
  table.onGridKey(event);
});

test('grade save prepares all requests once and retains original period after awaiting',async()=>{
  const data=fs.readFileSync(require.resolve('../public/modern-data.js'),'utf8');
  const start=data.indexOf('async function persistTable(');
  const end=data.indexOf('\nasync function',start+1);
  const marksTable={},term={value:'TERM_1'},requests=[];
  let subjectCalls=0;
  const ctx={marksTable,attendanceTable:{},term,classKey:()=>7,canEditTable:()=>true,
    currentEnrollments:()=>[{id:1},{id:2}],assignedSubjects:()=>{subjectCalls++;return [{id:3}];},
    assignmentRows:[{id:4,class_id:7,subject_id:3}],markStore:new Map(),annualExceptions:new Map(),
    numberOrNull:v=>v==null||v===''?null:Number(v),periodKey:(id,period)=>id+':'+period,
    modernApi:async(path,method,body)=>{requests.push(body);term.value='TERM_2';}};
  const persist=vm.runInNewContext(data.slice(start,end)+'\npersistTable',ctx);
  await persist(marksTable,[{id:3,student_1:'10',student_2:'20'}]);
  assert.equal(subjectCalls,1);
  assert.equal(JSON.stringify(requests),JSON.stringify([
    {enrollment_id:1,term:'TERM_1',scores:{4:10}},
    {enrollment_id:2,term:'TERM_1',scores:{4:20}}
  ]));
});

test('membership modals expose distinct field sets and only readmission has the manual note',()=>{
  const node=tag=>({tag,children:[],value:'',classList:{remove(){},toggle(){}},setAttribute(){},addEventListener(){},
    append(...children){this.children.push(...children);},replaceChildren(){this.children=[];}});
  const start=source.indexOf('    class StudentActionForm {');
  const end=source.indexOf('    const studentActionForm',start);
  const student={id:1,withdrawal:{date:'1405/01/01',letter:'6',authority:'School'}};
  const Form=vm.runInNewContext(source.slice(start,end)+'\nStudentActionForm',{
    studentTable:{rows:[student]},profileId:1,document:{createElement:node}
  });
  const form=Object.create(Form.prototype);
  form.title=node('h2');form.content=node('div');form.modal={show(){}};
  form.open('withdraw');
  assert.equal(form.title.textContent,'منفک');
  assert.equal(form.fields.map(f=>f.spec.key).join(','),'date,letter,authority');
  assert.ok(!form.content.children.some(n=>n.className==='ui-form-note'));
  assert.equal(form.fields[0].input.value,'1405/01/01');
  form.open('change-asas');
  assert.equal(form.title.textContent,'تغییر اساس');
  assert.equal(form.fields.map(f=>f.spec.key).join(','),'asas_number,admission_date,admission_letter_number,admission_authority,admission_grade,admission_section,admission_year');
  assert.equal(form.content.children[8].className,'ui-form-note');
  assert.equal(form.fields[6].input.value,'');
});

test('membership requests send admission fields only to readmission',async()=>{
  const data=fs.readFileSync(require.resolve('../public/modern-data.js'),'utf8');
  const start=data.indexOf('async function persistMembership('),end=data.indexOf('async function saveAssignment(',start);
  const calls=[];
  const persist=vm.runInNewContext(data.slice(start,end)+'\npersistMembership',{
    modernApi:async(path,method,body)=>calls.push({path,body}),isoDate:v=>v||null,
    valueOrNull:v=>v||null,numberOrNull:v=>v?Number(v):null
  });
  const student={id:2,membership_id:3},values={date:'1405/01/01',letter:'4',authority:'school',asas_number:'10',admission_grade:'8',admission_section:'B',admission_year:'1405'};
  await persist(student,'withdraw',values);
  await persist(student,'change-asas',values);
  assert.equal(calls[0].path,'/api/students/2/dismiss');
  assert.ok(!Object.keys(calls[0].body).some(k=>k.startsWith('admission_')));
  assert.equal(calls[1].path,'/api/students/2/readmit');
  assert.equal(calls[1].body.admission_grade,'8');
  assert.equal(calls[1].body.admission_section,'B');
  assert.equal(calls[1].body.admission_year,1405);
});

test('record actions mount into existing toolbar components without creating a pager',()=>{
  const data=fs.readFileSync(require.resolve('../public/modern-data.js'),'utf8');
  const start=data.indexOf('function recordActions('),end=data.indexOf('async function initializeModern(',start);
  const actions=[];
  const studentTable={rows:[{id:1}]};
  let edits=0,selections=0;
  const teacherTable={rows:[{id:2}],beginEdit(){edits++;},beginSelection(){selections++;}};
  const recordToolbars=[
    {table:studentTable,resource:'students',toolbar:{setActions(a){actions.push(a);}},leadingActions:[{label:'ورود اطلاعات از طریق اکسل'}]},
    {table:teacherTable,resource:'teachers',toolbar:{setActions(a){actions.push(a);}}}
  ];
  const mount=vm.runInNewContext(data.slice(start,end)+'\nmountRecordActions',{modernAccount:{is_admin:true},studentTable,recordToolbars});
  mount();
  assert.equal(actions[0].map(a=>a.label).join(','),'ورود اطلاعات از طریق اکسل,ویرایش,حذف');
  assert.equal(actions[1].map(a=>a.label).join(','),'ویرایش,حذف');
  actions[1][0].run();actions[1][1].run();
  assert.equal(edits,1);assert.equal(selections,1);
});

test('student profile groups cover every identity and admission field exactly once',()=>{
  const fields=source.match(/    const identityFields = .*?;\n/)[0];
  const layout=source.slice(source.indexOf('    const studentProfileIdentityGroups'),source.indexOf('    function createStudentDetailTable'));
  const {identityFields,studentProfileIdentityGroups,studentProfileAdmissionGroups,studentProfilePairs}=vm.runInNewContext(fields+layout+'\n({identityFields,studentProfileIdentityGroups,studentProfileAdmissionGroups,studentProfilePairs})');
  const actual=[...studentProfileIdentityGroups.flat(2),...studentProfileAdmissionGroups.flat()];
  assert.deepEqual(actual.sort(),Array.from(identityFields.slice(5),([key])=>key).sort());
  assert.deepEqual(Array.from(studentProfileIdentityGroups,group=>group.length),[10,8,8]);
  assert.equal(studentProfileIdentityGroups[0][0],'asas_number');
  assert.equal(studentProfileIdentityGroups[2][3],'guardian_phone');
  assert.equal(studentProfileAdmissionGroups.flat().join(','),'admission_year,admission_grade,admission_section,admission_type,admission_date,admission_letter_number,admission_authority');
  const documentFields=studentProfileIdentityGroups[1][2];
  const [label,value]=studentProfilePairs({paper_tazkira_volume:0,paper_tazkira_record:'123'},[documentFields])[0];
  assert.equal(label,'جلد، صفحه، شماره ثبت');
  assert.equal(value,'جلد: 0 · صفحه: — · شماره ثبت: 123');
});

test('student profile renders all groups and history, clearing stale records when missing',()=>{
  function element(tag){
    return {tag,children:[],textContent:'',append(...nodes){this.children.push(...nodes)},
      replaceChildren(...nodes){this.children=nodes;this.textContent=''},
      createTBody(){const node=element('tbody');this.append(node);return node},
      createTHead(){const node=element('thead');this.append(node);return node},
      insertRow(){const node=element('tr');this.append(node);return node},
      insertCell(){const node=element('td');this.append(node);return node}};
  }
  const ids=Object.fromEntries(['studentProfileIdentity','studentProfileDetails','studentProfileAdmission','membershipHistory'].map(id=>[id,element('div')]));
  const student={id:7,first_name:'علی',father_name:'پدر',asas_number:100,admission_year:1405,membershipNumber:2,membershipHistory:[{membershipNumber:1,asas_number:99,withdrawal:{date:'1404/01/01'}}]};
  const scope={document:{createElement:element},byId:id=>ids[id],photoView:()=>element('photo'),
    studentTable:{rows:[student]},profileId:7,solarDateKey:()=>null,normalizeSolarDate:v=>v,
    enrollmentStore:new Map([[4,[{studentId:7,membershipNumber:2}]]]),classTable:{rows:[{id:4,yearId:1,name:'صنف نهم',grade:9,group:'A'}]},academicYearTable:{rows:[{id:1,name:'1405'}]}};
  const fields=source.match(/    const identityFields = .*?;\n/)[0];
  const layout=source.slice(source.indexOf('    const studentProfileIdentityGroups'),source.indexOf('    class ToolbarComponent'));
  const history=source.slice(source.indexOf('    function membershipSnapshot'),source.indexOf('    function openExistingPreview'));
  const render=vm.runInNewContext(fields+layout+history+'\nrenderStudentProfile',scope);
  render();
  assert.equal(ids.studentProfileIdentity.children[0].tag,'photo');
  assert.equal(ids.studentProfileIdentity.children[1].children[0].textContent,'علی');
  assert.equal(ids.studentProfileDetails.children.length,3);
  assert.equal(ids.studentProfileAdmission.children.length,3);
  assert.equal(ids.membershipHistory.children.length,2);
  for(const record of ids.membershipHistory.children){
    assert.equal(record.children[1].className,'ui-student-profile-grid');
    assert.deepEqual(record.children[1].children.map(group=>group.children[0].textContent),['شمولیت','انفکاک','ثبت‌نام‌ها']);
  }
  const registrationCell=ids.membershipHistory.children[1].children[1].children[2].children[1].children[0].children[1].children[0].children[0];
  assert.equal(registrationCell.textContent,'صنف نهم');
  scope.profileId=8;render();
  assert.equal(ids.studentProfileIdentity.textContent,'دانش‌آموز یافت نشد.');
  for(const id of ['studentProfileDetails','studentProfileAdmission','membershipHistory'])assert.equal(ids[id].children.length,0);
});

test('registration status choices respect the period and preserve calculated decisions',()=>{
  const node=tag=>({tag,children:[],events:{},classList:{add(){}},setAttribute(){},
    append(...items){this.children.push(...items);},replaceChildren(...items){this.children=items;},
    addEventListener(type,cb){this.events[type]=cb;}});
  const render=vm.runInNewContext(
    source.slice(source.indexOf('    function statusCell('),source.indexOf('    const enrollmentColumns'))+'\nstatusCell',
    {document:{createElement:node},Option:class {constructor(label,value){this.label=label;this.value=value;}},
      SelectComponent:class {constructor(field){this.button=node('button');}},
      byId:()=>null,periodName:period=>period,resultStatus:(row,period)=>row[period==='TERM_1'?'term1_status':'term2_status']||'pending'}
  );
  const row={id:1,term1_status:'SUCCESSFUL',term2_status:'PROMOTED'};
  const table={rows:[{...row}],body:{id:'enrollmentBody'},editors:[],controls:[],columns:[{key:'term1_status'},{key:'term2_status'}],render(){}};
  const select=(period,editing=true)=>{
    const cell=node('td');render(cell,row,period,editing,0,table);
    return cell.children[0]?.children[1];
  };
  let first=select('TERM_1');
  assert.deepEqual(first.children.map(option=>option.value),['SUCCESSFUL','REGISTERED','ABSENT','TRANSFERRED_OUT']);
  assert.deepEqual(select('TERM_2').children.map(option=>option.value),['PROMOTED','','REGISTERED','TRANSFERRED_OUT']);
  first.value='TRANSFERRED_OUT';first.events.change();
  assert.equal(row.term1_status,'TRANSFERRED_OUT');
  assert.equal(row.term2_status,'PROMOTED');
  first=select('TERM_1');first.value='REGISTERED';first.events.change();
  assert.equal(row.term2_status,null);
  assert.equal(select('TERM_2'),undefined);
  assert.equal(select('TERM_1',false),undefined);
});

test('registration updates send both manual status codes to the backend',async()=>{
  const data=fs.readFileSync(require.resolve('../public/modern-data.js'),'utf8');
  const start=data.indexOf('async function persistTable(');
  const end=data.indexOf('\nasync function',start+1);
  const old={id:1,membership_id:3,term1_status:'REGISTERED',term2_status:null};
  const enrollmentTable={rows:[old]},requests=[];
  const ctx={enrollmentTable,enrollmentProfileTable:{},studentTable:{},teacherTable:{},
    academicYearTable:{},classTable:{},subjectTable:{},marksTable:{},attendanceTable:{},
    term:{value:'TERM_1'},classKey:()=>7,canEditTable:()=>true,
    modernApi:async(path,method,body)=>{requests.push({path,method,body});return {id:1,membership_id:3};}};
  const persist=vm.runInNewContext(data.slice(start,end)+'\npersistTable',ctx);
  await persist(enrollmentTable,[{...old,term1_status:'ABSENT',term2_status:'TRANSFERRED_OUT'}]);
  assert.equal(requests[0].path,'/api/enrollments/1');
  assert.equal(requests[0].method,'PATCH');
  assert.equal(requests[0].body.term1_status,'ABSENT');
  assert.equal(requests[0].body.term2_status,'TRANSFERRED_OUT');
});
