'use strict';

class MatrixTable {
  static render({label,columns,groups,rows,renderCell}) {
    const container=document.createElement('div');
    container.className='ui-matrix-scroll';
    container.tabIndex=0;
    const table=document.createElement('table');
    table.className='ui-table ui-matrix';
    table.setAttribute('aria-label',label);
    const head=table.createTHead(),top=head.insertRow();
    const header=(row,text,scope,span=1,rowSpan=1,column=false)=>{
      const th=document.createElement('th');
      th.textContent=text;th.scope=scope;th.colSpan=span;th.rowSpan=rowSpan;
      if(column)th.dataset.matrixColumn='';
      row.append(th);return th;
    };
    header(top,label,'col',1,groups?2:1);
    if(groups){
      for(const group of groups)header(top,group.label,'colgroup',group.count,1,true);
      const second=head.insertRow();
      for(const col of columns)header(second,col.label,'col',1,1,true);
    }else for(const col of columns)header(top,col.label,'col',1,1,true);
    const body=table.createTBody();
    for(const row of rows){
      const tr=body.insertRow();
      header(tr,row.label,'row');
      for(const col of columns){
        const td=tr.insertCell();td.dataset.matrixColumn='';
        const content=renderCell(row,col);
        if(content instanceof Node)td.append(content);else td.textContent=content??'';
      }
    }
    container.append(table);return container;
  }
}
