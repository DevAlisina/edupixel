// Standard ZIP (STORE) writer. Already-compressed modules remain byte-for-byte unchanged.
// ZIP32 is sufficient for the Pages artifact limit; no ZIP64 or encryption.
const table = Uint32Array.from({length:256}, (_, n) => {
  for (let k=0;k<8;k++) n = n & 1 ? 0xedb88320 ^ (n >>> 1) : n >>> 1;
  return n >>> 0;
});
async function crc32(blob) {
  let crc=0xffffffff;
  for(let offset=0;offset<blob.size;offset+=1024*1024) {
    const bytes=new Uint8Array(await blob.slice(offset,offset+1024*1024).arrayBuffer());
    for(const b of bytes) crc=table[(crc^b)&255]^(crc>>>8);
  }
  return (crc^0xffffffff)>>>0;
}
export class ZipStore {
  #parts=[]; #directory=[]; #offset=0;
  async add(name, blob) {
    if (!/^(manifest\.(txt|sig)|[a-f0-9]{64}\.zip)$/.test(name)) throw new Error("Invalid ZIP entry.");
    const filename=new TextEncoder().encode(name);
    const size=blob.size;
    if (size>=0xffffffff || this.#offset+size+1024>=0xffffffff) throw new Error("Package too large.");
    const crc=await crc32(blob);
    const local=new Uint8Array(30+filename.length), l=new DataView(local.buffer);
    l.setUint32(0,0x04034b50,true); l.setUint16(4,20,true); l.setUint16(12,33,true);
    l.setUint32(14,crc,true); l.setUint32(18,size,true); l.setUint32(22,size,true);
    l.setUint16(26,filename.length,true); local.set(filename,30);
    const central=new Uint8Array(46+filename.length), c=new DataView(central.buffer);
    c.setUint32(0,0x02014b50,true); c.setUint16(4,20,true); c.setUint16(6,20,true); c.setUint16(14,33,true);
    c.setUint32(16,crc,true); c.setUint32(20,size,true); c.setUint32(24,size,true);
    c.setUint16(28,filename.length,true); c.setUint32(42,this.#offset,true); central.set(filename,46);
    this.#parts.push(local,blob); this.#directory.push(central); this.#offset+=local.length+size;
  }
  finish() {
    const directorySize=this.#directory.reduce((sum,item)=>sum+item.length,0);
    const tail=new Uint8Array(22), t=new DataView(tail.buffer);
    t.setUint32(0,0x06054b50,true); t.setUint16(8,this.#directory.length,true); t.setUint16(10,this.#directory.length,true);
    t.setUint32(12,directorySize,true); t.setUint32(16,this.#offset,true);
    // A generic binary MIME type preserves the custom .epupdate download extension.
    return new Blob([...this.#parts,...this.#directory,tail],{type:"application/octet-stream"});
  }
}
