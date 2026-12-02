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
