// Run with Node.js from the LatinIME project root. Exercises the actual browser JS,
// with a mocked editor/HTTP transport; it cannot replace testing Android BACK.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const server = fs.readFileSync(path.join(__dirname, '../../java/src/com/android/inputmethod/latin/qr/QrboardHttpServer.java'), 'utf8');
const page = server.slice(server.indexOf('private static String phonePage('));
const html = [...page.matchAll(/"(?:\\.|[^"\\])*"/g)].map(m => JSON.parse(m[0])).join('');
const script = html.split('<script>')[1].split('</script>')[0];
let active = true;
let remote = {text:'ABC', cursor:3, selectionStart:3, selectionEnd:3, actionLabel:'Ввести'};
const calls = [];
const elements = {};
for (const name of ['text','status','enter','clear']) {
  elements[name] = {value:'', selectionStart:0, selectionEnd:0, disabled:false, textContent:'',
    classList:{toggle:(key, enabled) => {if (name === 'status') elements.status.offline = enabled;}},
    setSelectionRange(a,b){this.selectionStart=a;this.selectionEnd=b;}, addEventListener(){}};
}
const context = vm.createContext({document:{getElementById:name=>elements[name],addEventListener(){}},
  window:{addEventListener(){}}, setInterval(){}, setTimeout, Date, console,
  fetch: async (url, opts={}) => {
    const op=opts.body ? JSON.parse(opts.body).op : 'state'; calls.push(op);
    if (!active) return {ok:false,status:409,json:async()=>({ok:false})};
    return {ok:true,status:200,json:async()=>op==='state'?remote:{ok:true}};
  }});
(async()=>{
  vm.runInContext(script,context);
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(elements.status.textContent,'Подключено');
  assert.equal(elements.text.value,'ABC');
  active=false;
  for(let i=0;i<8;i++) await vm.runInContext('tick()',context);
  assert.equal(elements.status.textContent,'Отключено');
  assert.equal(elements.status.offline,true);
  assert.equal(elements.enter.disabled,true);
  assert.ok(calls.every(c=>c==='state'),'Passive reconnect must never send focus or edit commands');
  active=true; remote={text:'NEW',cursor:3,selectionStart:3,selectionEnd:3,actionLabel:'Поиск'};
  await vm.runInContext('tick()',context);
  assert.equal(elements.text.value,'NEW');
  assert.equal(elements.status.textContent,'Подключено');
  assert.equal(elements.enter.disabled,false);
  assert.ok(calls.every(c=>c==='state'));
  console.log('PASS: passive QR reconnect, hidden status, no focus requests, next visible editor');
})().catch(err=>{console.error(err);process.exitCode=1;});
