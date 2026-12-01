const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path')
const root=path.resolve(__dirname,'..')
test('quarter and payment apply to the same course; unregistered profiles are included',async()=>{
  let def
  const rows=[
    {studentId:1,parentId:1,studentName:'甲',enrollmentStatus:'1',courseYear:2026,termName:'秋季',billingStatus:'OPEN',billingPayStatus:'1'},
    {studentId:1,parentId:1,studentName:'甲',enrollmentStatus:'1',courseYear:2026,termName:'秋季',billingStatus:'OPEN',billingPayStatus:'0'},
    {studentId:2,parentId:2,studentName:'乙',enrollmentStatus:'1',courseYear:2026,termName:'春季',billingStatus:'OPEN',billingPayStatus:'1'},
    {studentId:2,parentId:2,studentName:'乙',enrollmentStatus:'1',courseYear:2026,termName:'秋季',billingStatus:'PENDING_PRICE',billingPayStatus:'0'}]
  const request=async o=>o.url==='/system/enrollment/list'?{rows,total:rows.length}:o.url.endsWith('student-profiles')?{data:[{studentId:1,parentId:1,studentName:'甲'},{studentId:2,parentId:2,studentName:'乙'},{studentId:3,parentId:3,studentName:'丙'}]}:o.url.endsWith('filter-options')?{data:[{courseYear:2026,termName:'秋季'},{courseYear:2026,termName:'春季'}]}:{data:[]}
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/admin-students/admin-students.js'),'utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):{request},wx:{showToast(){}}})
  const p={...def,data:structuredClone(def.data),setData(v){Object.assign(this.data,v)}};await p.load()
  const select=(quarter,status)=>{p.data.quarterIndex=p.data.quarterOptions.findIndex(o=>o.value===quarter);p.data.filterStatus=status;p.applyFilter(true);return Array.from(p.data.list,x=>x.studentName)}
  assert.deepEqual(select('2026|秋季','已支付'),['甲'])
  assert.deepEqual(select('2026|秋季','未支付'),['甲'])
  assert.deepEqual(select('2026|秋季','待核价'),['乙'])
  assert.deepEqual(select('2026|秋季','未报名'),['丙'])
  assert.deepEqual(select('2026|春季','未报名').sort(),['甲','丙'].sort())
  assert.deepEqual(select('','未报名'),['丙'])
})
test('account tools are reached through student archive and remain administrator-only',()=>{
  let def, selected='admin', allowed=true;const urls=[]
  const access={selected:()=>selected,has:()=>allowed,can:()=>allowed}
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/admin-students/admin-students.js'),'utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):id.endsWith('/access')?access:{request(){}},wx:{navigateTo:o=>urls.push(o.url),showToast(){}}})
  const p={...def,data:structuredClone(def.data),setData(v){Object.assign(this.data,v)}}
  p.openAccounts();p.data.detail={parentId:'42'};p.openStudentAccount()
  assert.deepEqual(urls,['/pages/admin-transactions/admin-transactions','/pages/admin-transactions/admin-transactions?parentId=42'])
  selected='education';p.openAccounts();p.openStudentAccount();assert.equal(urls.length,2)
  selected='admin';allowed=false;p.openAccounts();assert.equal(urls.length,2)
})

test('one student appears once despite duplicate profiles, repeated pages and multiple orders; names never merge different children',async()=>{
 let def
 const rows=[
  {enrollmentId:'101',studentId:'1',parentId:'10',studentName:'左家诚',scheduleId:'7',orderEnrollmentId:'100',orderEnrollmentCode:'ORDER100',billingStatus:'OPEN',payStatus:'未支付',enrollmentStatus:'1'},
  {enrollmentId:'102',studentId:'1',parentId:'10',studentName:'左家诚',scheduleId:'8',orderEnrollmentId:'100',orderEnrollmentCode:'ORDER100',billingStatus:'OPEN',payStatus:'未支付',enrollmentStatus:'1'},
  {enrollmentId:'103',studentId:'1',parentId:'10',studentName:'左家诚',scheduleId:'7',billingStatus:'OPEN',payStatus:'已支付',enrollmentStatus:'1'},
  {enrollmentId:'101',studentId:'1',parentId:'10',studentName:'左家诚',scheduleId:'7',orderEnrollmentId:'100',billingStatus:'OPEN',payStatus:'未支付',enrollmentStatus:'1'}]
 const profiles=[{studentId:'1',parentId:'10',studentName:'左家诚'},{studentId:'1',parentId:'10',studentName:'左家诚'},{studentId:'2',parentId:'10',studentName:'左家成'},{studentId:'3',parentId:'11',studentName:'左家诚'}]
 const request=async o=>o.url==='/system/enrollment/list'?{rows,total:rows.length}:o.url.endsWith('student-profiles')?{data:profiles}:{data:[]}
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/admin-students/admin-students.js'),'utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):{request},wx:{showToast(){}}})
 const p={...def,data:structuredClone(def.data),setData(v){Object.assign(this.data,v)}};await p.load();assert.equal(p.data.total,3)
 const child=p._all.find(s=>s.key==='student:1');assert.equal(child.courses.length,3);assert.equal(child.orders.length,2);assert.equal(child.orders[0].courses.length,2);assert.equal(child.courseCount,2);assert.equal(child.activeCount,2)
 p.openDetail({currentTarget:{dataset:{key:'student:1'}}});assert.equal(p.data.detail.orderCount,2);assert.equal(child.orders[0].orderCode,'ORDER100')
})

test('confirmed child account resolves legacy order identity without grouping unrelated same-name students',async()=>{
 let def;const rows=[{enrollmentId:'1',studentId:null,lessonAccountId:'88',parentId:'10',studentName:'甲',enrollmentStatus:'1'},{enrollmentId:'2',studentId:'5',parentId:'11',studentName:'甲',enrollmentStatus:'1'}]
 const request=async o=>o.url==='/system/enrollment/list'?{rows,total:2}:o.url.endsWith('student-profiles')?{data:[{studentId:'3',parentId:'10',studentName:'甲',accountIds:'88'},{studentId:'5',parentId:'11',studentName:'甲'}]}:{data:[]}
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/admin-students/admin-students.js'),'utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):{request},wx:{showToast(){}}});const p={...def,data:structuredClone(def.data),setData(v){Object.assign(this.data,v)}};await p.load();assert.equal(p.data.total,2);assert.equal(p._all.find(s=>s.key==='student:3').courses.length,1)
})

test('deleting an unpaid grouped order confirms once, calls root order and refreshes archive',async()=>{
 let def;const calls=[],dialogs=[];const access={selected:()=> 'education',has:()=>true,can:()=>true}
 const request=async o=>{calls.push(o);return o.method==='DELETE'?{data:{deleted:true}}:o.url==='/system/enrollment/list'?{rows:[],total:0}:{data:[]}}
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/admin-students/admin-students.js'),'utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):id.endsWith('/access')?access:{request},wx:{getStorageSync:()=> 'token',showToast(){},showModal:o=>{dialogs.push(o);o.success({confirm:true})}}});const p={...def,data:structuredClone(def.data),setData(v){Object.assign(this.data,v)}};p.data.detail={key:'student:1',orders:[{orderId:'9007199254740993',canDelete:true}]};await p.deleteOrder({currentTarget:{dataset:{id:'9007199254740993'}}});assert.equal(dialogs.length,1);assert.equal(calls[0].method,'DELETE');assert.equal(calls[0].url,'/miniapp/admin/enrollment/9007199254740993/unpaid');assert.equal(p.data.detail,null);assert.ok(calls.some(c=>c.url==='/system/enrollment/list'))
})
