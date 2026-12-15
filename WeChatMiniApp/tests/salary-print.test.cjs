const { test }=require('node:test')
const assert=require('node:assert/strict')
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path')
function setup(request) {
  let page,token='token',allowed=true;const calls=[],files=[],opens=[]
  const access={selected:()=>allowed?'admin':'teacher',has:()=>allowed,can:()=>allowed}
  const wx={getStorageSync:()=>token,env:{USER_DATA_PATH:'/private'},request:o=>{calls.push(o);o.success({statusCode:200,data:new TextEncoder().encode('%PDF-test').buffer})},getFileSystemManager:()=>({writeFile:o=>{files.push(o.filePath);o.success()},unlink:o=>files.splice(files.indexOf(o.filePath),1)}),openDocument:o=>{opens.push(o);o.success()},showToast(){}}
  vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../pages/salary-print/salary-print.js'),'utf8'),{Page:p=>page=p,require:s=>s.endsWith('/access')?access:{request},getApp:()=>({globalData:{baseUrl:'http://local'}}),wx,Uint8Array})
  const p={...page,data:structuredClone(page.data),setData(v){Object.assign(this.data,v)}};p.onLoad({scope:'teachers',month:'2026-11'})
  return {p,calls,files,opens,role:()=>{allowed=false},token:()=>{token='other'}}
}
test('monthly selection prints only selected stable IDs and preserves the file while preview is open',async()=>{
  const requests=[],f=setup(async o=>{requests.push(o);return{data:[{id:'9007199254740993',name:'同名',total:'100.01'},{id:'2',name:'同名',total:'2'}]}})
  await f.p.onShow();f.p.choose({detail:{value:['9007199254740993']}});await f.p.print()
  assert.deepEqual(JSON.parse(JSON.stringify(f.calls[0].data)),{salaryMonth:'2026-11',scope:'teachers',ids:['9007199254740993']});assert.equal(f.calls[0].header.Authorization,'Bearer token')
  assert.equal(f.opens.length,1);assert.equal(f.opens[0].showMenu,true);assert.equal(f.files.length,1)
  await f.p.monthChange({detail:{value:'2026-12'}});assert.equal(f.p.data.selected.length,0);assert.equal(requests.at(-1).data.salaryMonth,'2026-12')
  f.p.onUnload();assert.equal(f.files.length,0)
})
test('late month responses and identity changes cannot expose or print stale salary data',async()=>{
  let resolve;const f=setup(()=>new Promise(r=>resolve=r));const wait=f.p.onShow();f.token();resolve({data:[{id:'1',name:'hidden',total:'1'}]});await wait
  assert.equal(f.p.data.rows.length,0);await f.p.print();assert.equal(f.calls.length,0)
})
test('all selection clears on month change and non-administrators cannot request wages',async()=>{
  let count=0;const f=setup(async()=>{count++;return{data:[{id:'1',total:'0'}]}});f.role();await f.p.onShow();assert.equal(count,0);assert.match(f.p.data.error,/权限/)
})
test('switching months discards the previous response and sends the newly selected month',async()=>{
  const pending=[];const f=setup(o=>new Promise(resolve=>pending.push({o,resolve})))
  const first=f.p.onShow(),second=f.p.monthChange({detail:{value:'2026-12'}})
  pending[1].resolve({data:[{id:'2',name:'十二月',total:'200'}]});await second
  pending[0].resolve({data:[{id:'1',name:'十一月',total:'100'}]});await first
  assert.equal(f.p.data.rows[0].name,'十二月');f.p.selectAll();await f.p.print();assert.equal(f.calls[0].data.salaryMonth,'2026-12');assert.deepEqual(Array.from(f.calls[0].data.ids),['2'])
})
test('switching payroll type clears selection and keeps the same employee separate by payroll type',async()=>{
  const f=setup(async o=>({data:[{id:'1',name:'兼任人员',total:o.data.scope==='staff'?'550':'3700'}]}))
  await f.p.onShow();f.p.selectAll();await f.p.scopeChange({currentTarget:{dataset:{scope:'staff'}}})
  assert.equal(f.p.data.selected.length,0);assert.equal(f.p.data.rows[0].totalText,'550.00');f.p.selectAll();await f.p.print()
  assert.equal(f.calls[0].data.scope,'staff');assert.deepEqual(Array.from(f.calls[0].data.ids),['1']);assert.match(f.opens[0].filePath,/salary-staff-/)
  await f.p.scopeChange({currentTarget:{dataset:{scope:'teachers'}}});assert.equal(f.p.data.rows[0].totalText,'3700.00');assert.equal(f.p.data.selected.length,0)
})
