const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
const bigId='9007199254740993',key='student:'+bigId
async function setup({confirm=true,deferred=false,failDelete=false}={}){
 const calls=[],dialogs=[],toasts=[];let token='account-a',role='education',allowed=true,def
 let profiles=[{studentId:bigId,studentName:'无效补录',canDelete:1},{studentId:'2',parentId:'20',parentPhone:'13800138000',studentName:'有手机号',canDelete:1},{studentId:'3',studentName:'已有报名',canDelete:1},{studentId:'4',studentName:'仍在班',canDelete:0}]
 const access={selected:()=>role,has:r=>r===role,can:()=>allowed}
 const request=async o=>{
  calls.push(o)
  if(o.method==='DELETE'){
   if(failDelete){profiles[0].canDelete=0;throw new Error('仍有有效在班名单')}
   profiles=profiles.filter(p=>String(p.studentId)!==bigId);return {data:{deleted:true}}
  }
  if(o.url==='/system/enrollment/list')return {rows:[{enrollmentId:'10',studentId:'3',studentName:'已有报名',scheduleId:'7',enrollmentStatus:'1'}],total:1}
  return {data:o.url.endsWith('student-profiles')?profiles:[]}
 }
 vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../pages/admin-students/admin-students.js'),'utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):id.endsWith('/access')?access:{request},wx:{getStorageSync:()=>token,showToast:o=>toasts.push(o),showModal:o=>{dialogs.push(o);if(!deferred)o.success({confirm})}}})
 const p={...def,data:structuredClone(def.data),setData(v){Object.assign(this.data,v)}};p._visible=true;p.setData({canEditProfiles:p.canEditProfiles()});await p.load()
 return {p,calls,dialogs,toasts,event:{currentTarget:{dataset:{key}}},changeToken:()=>{token='account-b'},setRole:r=>{role=r},revoke:()=>{allowed=false}}
}
test('archive editing only offers unused profiles without parent phones, enrollment or protected references',async()=>{
 const {p}=await setup();assert.equal(p.data.editMode,false);p.toggleEditing();assert.equal(p.data.editMode,true)
 assert.equal(p._all.find(x=>x.key===key).canDeleteProfile,true)
 for(const id of ['2','3','4'])assert.equal(p._all.find(x=>x.key==='student:'+id).canDeleteProfile,false)
 p.toggleEditing();assert.equal(p.data.editMode,false)
})
test('cancelling profile deletion sends no request',async()=>{
 const {p,calls,dialogs,event}=await setup({confirm:false});p.toggleEditing();await p.deleteProfile(event)
 assert.equal(dialogs.length,1);assert.match(dialogs[0].content,/无效补录/);assert.equal(calls.filter(c=>c.method==='DELETE').length,0);assert.equal(p.data.deletingProfile,false)
})
test('confirmed profile deletion keeps long identity intact and refreshes count without deleting orders',async()=>{
 const {p,calls,dialogs,event}=await setup();p.toggleEditing();await p.deleteProfile(event)
 const deletes=calls.filter(c=>c.method==='DELETE');assert.equal(dialogs.length,1);assert.equal(deletes.length,1)
 assert.equal(deletes[0].url,'/miniapp/admin/enrollment/student-profiles/'+bigId);assert.equal(p.data.total,3);assert.equal(p._all.some(x=>x.key===key),false);assert.equal(p.data.editMode,true)
})
test('no editing permission or editing mode means no profile deletion',async()=>{
 const h=await setup();await h.p.deleteProfile(h.event);assert.equal(h.dialogs.length,0)
 h.setRole('teacher');h.p.toggleEditing();assert.equal(h.p.data.editMode,false)
 h.setRole('education');h.p.toggleEditing();h.revoke();await h.p.deleteProfile(h.event);assert.equal(h.dialogs.length,0)
})
test('protected profiles cannot be deleted even by manually invoking the handler',async()=>{
 const {p,calls,dialogs}=await setup();p.toggleEditing()
 for(const id of ['2','3','4','missing'])await p.deleteProfile({currentTarget:{dataset:{key:'student:'+id}}})
 assert.equal(dialogs.length,0);assert.equal(calls.filter(c=>c.method==='DELETE').length,0)
})
test('account changes while confirmation is open discard the deletion',async()=>{
 const h=await setup({deferred:true});h.p.toggleEditing();const pending=h.p.deleteProfile(h.event);h.changeToken();h.dialogs[0].success({confirm:true});await pending
 assert.equal(h.calls.filter(c=>c.method==='DELETE').length,0)
})
test('repeated taps share one confirmation and hiding the page invalidates it',async()=>{
 const h=await setup({deferred:true});h.p.toggleEditing();const pending=h.p.deleteProfile(h.event);await h.p.deleteProfile(h.event);assert.equal(h.dialogs.length,1)
 h.p.onHide();h.dialogs[0].success({confirm:true});await pending;assert.equal(h.calls.filter(c=>c.method==='DELETE').length,0)
})
test('a server refusal preserves the profile and refreshes its deletion eligibility',async()=>{
 const h=await setup({failDelete:true});h.p.toggleEditing();await h.p.deleteProfile(h.event)
 assert.equal(h.p.data.total,4);assert.equal(h.p._all.find(x=>x.key===key).canDeleteProfile,false);assert.ok(h.toasts.some(t=>t.title.includes('在班名单')));assert.equal(h.p.data.deletingProfile,false)
})
