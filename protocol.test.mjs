import test from "node:test";
import assert from "node:assert/strict";
import { MODULES, digest, parseRequest, parseManifest, plan } from "./protocol.js";
import { ZipStore } from "./zip.js";
const encoder = new TextEncoder();
test("signed manifest, skipped releases and corrupt modules", async () => {
  const key = await crypto.subtle.generateKey("Ed25519", true, ["sign", "verify"]);
  const trust = await crypto.subtle.exportKey("spki", key.publicKey);
  const hash = "a".repeat(64);
  const inventory = MODULES.map(name => name+"\t"+hash+"\t1\t"+name+"/file\n");
  const bytes = encoder.encode("EDUPIXEL-MODULAR-2\nx64\n22\n"+MODULES.map(name=>name+" "+hash+" 1\n").join("")+inventory.join(""));
  const signature = await crypto.subtle.sign("Ed25519",key.privateKey,bytes);
  const target = await parseManifest(bytes,signature,trust,"x64");
  const request = parseRequest(JSON.stringify({schema:"edupixel.offline-request.v1",architecture:"x64",sequence:"2",
    modules:Object.fromEntries(await Promise.all(MODULES.map(async (name,i)=>[name,name==="backend"?null:await digest(encoder.encode(inventory[i]))]))) }));
  assert.deepEqual(plan(request,target).filter(m=>m.required).map(m=>m.name),["backend"]);
  await assert.rejects(parseManifest(bytes,new Uint8Array(64),trust,"x64"),/signature/);
  assert.throws(()=>parseRequest("{}"),/Invalid/);
});
test("ZIP uses standard STORE entry and central directory",async()=>{
  const zip=new ZipStore();
  await zip.add("manifest.txt",new Blob(["test"]));
  const bundle=zip.finish();
  assert.equal(bundle.type,"application/octet-stream");
  const bytes=new Uint8Array(await bundle.arrayBuffer());
  const view=new DataView(bytes.buffer);
  assert.equal(view.getUint32(0,true),0x04034b50);
  assert.equal(view.getUint32(14,true),0xd87f7e0c);
  assert.equal(view.getUint16(8,true),0);
  assert.equal(view.getUint32(bytes.length-22,true),0x06054b50);
});
