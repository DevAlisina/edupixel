import { digest, parseRequest, parseManifest, plan, version, requestProtocol } from "./protocol.js";
import { ZipStore } from "./zip.js";
const $ = id => document.getElementById(id);
const input = $("request"), button = $("download"), result = $("result"), progress = $("progress"), status = $("status");
let selection = null, generation = 0;
function report(message, error=false) { status.textContent=message; status.dataset.error=String(error); }
function size(bytes) { return bytes===0 ? "0 MB" : (bytes/1048576).toLocaleString("en",{maximumFractionDigits:2})+" MB"; }
async function fetchBytes(path, limit) {
  const response=await fetch(path,{cache:"no-cache"});
  if(!response.ok) throw new Error("Release files unavailable. Try again later.");
  const blob=await response.blob();
  if(blob.size>limit) throw new Error("Release file exceeds size limit.");
  return blob.arrayBuffer();
}
input.addEventListener("change",async()=>{
  const current=++generation;
  selection=null; result.hidden=true; button.disabled=true; report("");
  const file=input.files[0]; if(!file) return;
  try {
    if(file.size>16384) throw new Error("Update request is too large.");
    const request=parseRequest(await file.text());
    report("Checking for updates…");
    const arch=request.architecture;
    const protocol=requestProtocol(request);
    const prefix=protocol===3? "feed/v3/":"feed/";
    const [manifest,signature,trust]=await Promise.all([
      fetchBytes(prefix+"manifest-"+arch+".txt",4194304),
      fetchBytes(prefix+"manifest-"+arch+".sig",64),
      fetchBytes("feed/trust.der",256)
    ]);
    const target=await parseManifest(manifest,signature,trust,arch,protocol);
    if(current!==generation) return;
    const modules=plan(request,target), needed=modules.filter(m=>m.required);
    $("installed").textContent=version(request.sequence); $("available").textContent=version(target.sequence);
    $("architecture").textContent=arch;
    $("size").textContent=size(needed.reduce((sum,m)=>sum+m.size,0));
    $("modules").replaceChildren(...modules.map(m=>{
      const li=document.createElement("li"), name=document.createElement("span"), state=document.createElement("span");
      name.textContent=m.name; state.textContent=m.required?size(m.size):"Unchanged"; li.dataset.reuse=String(!m.required);
      li.append(name,state);return li;
    }));
    result.hidden=false;
    if(BigInt(target.sequence)<=BigInt(request.sequence)){
      report(BigInt(target.sequence)===BigInt(request.sequence)?"EduPixel is up to date.":"No newer release is available.");return;
    }
    selection={arch,target,manifest,signature,needed};button.disabled=false;report("");
  } catch(error) { if(current===generation) report(error.message,true); }
});
button.addEventListener("click",async()=>{
  if(!selection) return;
  const {arch,target,manifest,signature,needed}=selection;
  const total=needed.reduce((sum,m)=>sum+m.size,0);
  let completed=0; input.disabled=true;button.disabled=true;progress.hidden=false;progress.max=Math.max(total,1);progress.value=0;
  try{
    const zip=new ZipStore();
    await zip.add("manifest.txt",new Blob([manifest])); await zip.add("manifest.sig",new Blob([signature]));
    for(const m of needed){
      report("Downloading "+m.name+"…");
      const bytes=await fetchBytes("feed/"+m.hash+".zip",m.size);
      if(bytes.byteLength!==m.size || await digest(bytes)!==m.hash) throw new Error("Invalid module: "+m.name);
      await zip.add(m.hash+".zip",new Blob([bytes]));completed+=m.size;progress.value=completed;
    }
    const url=URL.createObjectURL(zip.finish());const a=document.createElement("a");
    a.href=url;a.download="EduPixel-"+version(target.sequence)+"-"+arch+".epupdate";a.click();
    setTimeout(()=>URL.revokeObjectURL(url),60000);report("Update package ready. Install it in EduPixel.");
  }catch(error){report(error.message,true);}
  finally{input.disabled=false;button.disabled=false;progress.hidden=true;}
});
