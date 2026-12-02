'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');

const webSource=fs.readFileSync(require.resolve('../public/modern-host.js'),'utf8');
const shellSource=fs.readFileSync(require.resolve('../windows/desktop/shell/shell.js'),'utf8');
const png='data:image/png;base64,AAAA';
const nextPng='data:image/png;base64,BBBB';

function web({avatarUrl='/api/auth/avatar',mime='image/jpeg',ok=true,output=png,decodeError=false}={}) {
  const requests=[],snapshots=[],revoked=[],draws=[];
  const options={mime,ok,output,decodeError};
  const connection={version:1,async update(s){snapshots.push(s);return {profile:true};},async disconnect(){}};
  const context={
    window:{EduPixel:{host:{version:1,async connect(){return connection;}}}},
    modernReady:true,modernAccount:{username:'test',avatar_url:avatarUrl},readRoute:()=> 'dashboard',
    modernAppearance:{resolved:()=> 'light'},allowedPage:()=>true,byId:()=>({textContent:'Test'}),
    AbortController,setTimeout,clearTimeout,
    fetch:async(url,init)=>{requests.push({url,init});return {ok:options.ok,blob:async()=>({type:options.mime,size:100})};},
    URL:{createObjectURL:()=> 'blob:test',revokeObjectURL:url=>revoked.push(url)},
    Image:class {naturalWidth=512;naturalHeight=256;async decode(){if(options.decodeError)throw Error('bad image');}},
    document:{body:{classList:{toggle(){}}},createElement:()=>({
      getContext:()=>({drawImage(...args){draws.push(args.slice(1));}}),
      toDataURL:()=> options.output
    })}
  };
  const start=webSource.indexOf('const modernHost =');
  const host=vm.runInNewContext(webSource.slice(start)+'\nmodernHost',context);
  return {host,context,options,requests,snapshots,revoked,draws};
}

test('authenticated avatar is rasterized once per account snapshot and reused across navigation',async()=>{
  const w=web();
  await w.host.connect();
  await w.host.sync('teachers');
  assert.equal(w.requests.length,1);
  assert.equal(w.requests[0].url,'/api/auth/avatar');
  assert.equal(w.requests[0].init.credentials,'same-origin');
  assert.equal(w.requests[0].init.cache,'no-store');
  assert.equal(w.snapshots[0].profile.avatarData,png);
  assert.equal(w.snapshots[1].profile.avatarData,png);
  assert.equal('avatarUrl' in w.snapshots[0].profile,false);
  assert.deepEqual(w.draws[0],[128,0,256,256,0,0,64,64]);
  assert.deepEqual(w.revoked,['blob:test']);
  w.context.modernAccount={username:'test',avatar_url:'/api/auth/avatar'};
  w.options.mime='image/svg+xml';w.options.output=nextPng;
  await w.host.sync();
  assert.equal(w.requests.length,2);
  assert.equal(w.snapshots.at(-1).profile.avatarData,nextPng);
  w.context.modernAccount={username:'test',avatar_url:null};
  await w.host.sync();
  assert.equal(w.requests.length,2);
  assert.equal(w.snapshots.at(-1).profile.avatarData,null);
});

test('missing, failed, unexpected or oversized avatar falls back without disconnecting the host',async()=>{
  for(const config of [{avatarUrl:null},{avatarUrl:'https://example.invalid/photo'},{ok:false},
    {mime:'text/html'},{decodeError:true},{output:'data:image/png;base64,'+'A'.repeat(32769)}]){
    const w=web(config);
    await w.host.connect();
    assert.equal(w.snapshots.length,1);
    assert.equal(w.snapshots[0].profile.avatarData,null);
    if(config.avatarUrl!==undefined)assert.equal(w.requests.length,0);
    await w.host.sync();
    assert.equal(w.snapshots.length,2);
  }
});

test('an older account image cannot overwrite an updated account',async()=>{
  const w=web({avatarUrl:null});
  await w.host.connect();
  let resolve;
  w.context.fetch=()=>new Promise(r=>{resolve=r;});
  w.context.modernAccount={username:'old',avatar_url:'/api/auth/avatar'};
  const pending=w.host.sync();
  w.context.modernAccount={username:'new',avatar_url:null};
  await w.host.sync();
  resolve({ok:true,blob:async()=>({type:'image/jpeg',size:100})});
  await pending;
  assert.equal(w.snapshots.length,2);
  assert.equal(w.snapshots.at(-1).profile.username,'new');
  assert.equal(w.snapshots.at(-1).profile.avatarData,null);
});

test('shell accepts only bounded PNG data and does not rebuild an unchanged avatar',()=>{
  let replacements=0,fallbacks=0,image=null;
  const avatar={
    set innerHTML(value){fallbacks++;image=null;},
    replaceChildren(img){replacements++;image=img;},
    contains(img){return img===image;}
  };
  const document={createElement:()=>({addEventListener(type,handler){this.onError=handler;}})};
  const start=shellSource.indexOf('    let renderedAvatar =');
  const end=shellSource.indexOf('    function update(next)',start);
  const render=vm.runInNewContext(shellSource.slice(start,end)+'\nrenderProfileAvatar',{byId:()=>avatar,document,icons:{person:'person'}});
  render({avatarData:png});
  assert.equal(image.src,png);
  render({avatarData:png});
  assert.equal(replacements,1);
  render({avatarData:nextPng});
  assert.equal(replacements,2);
  image.onError();
  assert.equal(fallbacks,1);
  render({avatarData:png});
  render({avatarData:'https://example.invalid/photo'});
  assert.equal(fallbacks,2);
  render({avatarData:'data:image/svg+xml;base64,AAAA'});
  render({avatarData:'data:image/png;base64,'+'A'.repeat(32769)});
  assert.equal(replacements,3);
  assert.equal(fallbacks,2);
  render({avatarData:png});
  render(undefined);
  assert.equal(fallbacks,3);
});
