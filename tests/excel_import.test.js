'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const mapping=require('../public/excel-import.js');
const XLSX=require('../public/vendor/sheetjs-0.20.3.min.js');
test('range addresses and reversed selections',()=>{
  assert.deepEqual(mapping.range('AM62:B8'),{c0:1,c1:38,r0:7,r1:61});
  assert.equal(mapping.address(mapping.range('AM62:B8')),'B8:AM62');
  assert.throws(()=>mapping.range('B8'));
});
test('mapping maintains original row alignment, blanks and leading zeros',()=>{
  const cells={'7:1':'0012','7:2':'احمد','7:3':'هرات','7:4':'شهر','9:1':'0004','9:2':'محمد'};
  const map={id:{c0:1,c1:1},name:{c0:2,c1:2},address:{c0:3,c1:4}};
  assert.deepEqual(mapping.extract(['id','name','address','optional'],map,cells,7,9),[
    ['0012','احمد','هرات، شهر',''],['0004','محمد','','']
  ]);
  assert.throws(()=>mapping.extract(['id'],map,cells,0,1000));
});
test('vendored reader supports XLSM and preserves formatted codes',()=>{
  const book=XLSX.utils.book_new();
  const sheet=XLSX.utils.aoa_to_sheet([[12,'نام'],[34,'علی']]);
  sheet.A1.z='0000';
  XLSX.utils.book_append_sheet(book,sheet,'Students');
  const bytes=XLSX.write(book,{type:'buffer',bookType:'xlsm'});
  const read=XLSX.read(bytes,{cellFormula:false,bookVBA:false});
  assert.equal(XLSX.version,'0.20.3');
  assert.equal(read.Sheets.Students.A1.w,'0012');
  assert.equal(read.Sheets.Students.B2.v,'علی');
});
test('worker reads only the selected sheet, ignores error cells and exposes merges',()=>{
  const fs=require('node:fs'), vm=require('node:vm');
  const messages=[];
  const context={XLSX,importScripts(){},self:{postMessage(value){messages.push(value);}}};
  vm.runInNewContext(fs.readFileSync(require.resolve('../public/excel-import-worker.js'),'utf8'),context);
  const book=XLSX.utils.book_new();
  const sheet=XLSX.utils.aoa_to_sheet([['Title'],[42,'Name'],[12,'Other']]);
  sheet.A2.z='0000';sheet.C2={t:'e',v:7};sheet['!ref']='A1:C3';
  sheet['!merges']=[XLSX.utils.decode_range('A1:B1')];
  XLSX.utils.book_append_sheet(book,sheet,'Students');
  XLSX.utils.book_append_sheet(book,XLSX.utils.aoa_to_sheet([['Reference']]),'Codes');
  XLSX.utils.book_set_sheet_visibility(book,'Codes',1);
  context.self.onmessage({data:{type:'open',buffer:XLSX.write(book,{type:'buffer',bookType:'xlsm'})}});
  assert.equal(messages[0].type,'opened');
  assert.equal(messages[0].sheets[1].hidden,true);
  context.self.onmessage({data:{type:'sheet',name:'Students'}});
  assert.equal(messages[1].type,'sheet');
  assert.equal(messages[1].cells['1:0'],'0042');
  assert.equal(messages[1].cells['1:2'],undefined);
  assert.equal(messages[1].merges.length,1);
});
test('column coordinates and selection remain inverse in LTR and RTL at any scroll offset',()=>{
  for(const rtl of [false,true]) for(const scroll of [0,37,245]) for(const cellWidth of [54,108,216]) {
    const width=800,gutter=42;
    for(let col=0;col<12;col++){
      const x=mapping.columnX(col,width,cellWidth,gutter,scroll,rtl);
      assert.equal(mapping.columnAt(x+cellWidth/2,width,cellWidth,gutter,scroll,rtl),col);
    }
  }
  assert.equal(mapping.columnX(0,800,108,42,0,true),650);
  assert.equal(mapping.columnX(1,800,108,42,0,true),542);
  assert.equal(mapping.columnX(0,800,108,42,0,false),42);
});
test('bulk fields preserve official statistics order and the full unique field contract',()=>{
  const fs=require('node:fs'), vm=require('node:vm');
  const source=fs.readFileSync(require.resolve('../public/workspace.js'),'utf8');
  const keys=vm.runInNewContext(source.match(/const studentBulkKeys = (\[[\s\S]*?\]);/)[1]);
  const expected=['first_name','last_name','father_name','grandfather_name','first_name_en','last_name_en','father_name_en','grandfather_name_en',
    'father_occupation','birth_date','asas_number','admission_year','admission_grade','admission_section','permanent_residence','current_residence',
    'electronic_tazkira_number','paper_tazkira_number','paper_tazkira_volume','paper_tazkira_page','paper_tazkira_record',
    'brother_name','paternal_uncle_name','paternal_cousin_name','maternal_uncle_name','maternal_cousin_name','relative_phone',
    'blood_group','disability_type','orphan_type','mother_tongue','father_tongue','father_tazkira_number','father_education_level',
    'guardian_name','guardian_phone','admission_type','admission_date','admission_letter_number','admission_authority'];
  assert.deepEqual(Array.from(keys),expected);
  assert.equal(new Set(keys).size,40);
  assert.match(source,/fail\(inputs\.find\(input=>input\.name==='asas_number'\)/);
});
