const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
const root=path.resolve(__dirname,'..'),base='/system/course-refunds'
function harness(role='education',custom){
 const roles=[role],app={globalData:{roles,permissions:['*:*:*'],userInfo:{userId:role==='admin'?'4':'5'},baseUrl:'http://localhost'}},store=new Map([['token','token'],['roles',roles]]),calls=[],routes=[],cache=new Map();let definition
 let detail={courseRefundId:'9007199254740993',enrollmentId:'9007199254740994',studentName:'孩子',courseName:'数学',amount:'150.00',refundStatus:'WAIT_ADMIN',version:0,evidenceCount:0}
 const wx={getStorageSync:k=>store.get(k),setStorageSync:(k,v)=>store.set(k,v),removeStorageSync:k=>store.delete(k),navigateTo:o=>routes.push(o.url),showModal:o=>o.success({confirm:true}),showToast(){},stopPullDownRefresh(){}}
 const request=async o=>{calls.push(structuredClone(o));if(custom){const r=custom(o);if(r!==undefined)return r}if(o.url==='/getInfo')return {roles:app.globalData.roles,permissions:app.globalData.permissions};if(o.method==='POST'){if(o.url.endsWith('/confirm'))detail={...detail,refundStatus:o.data.approved?'WAIT_ARCHIVE':'REJECTED',version:1};if(o.url.endsWith('/archive'))detail={...detail,refundStatus:'SUCCESS',version:2,evidenceCount:o.data.evidenceKeys.length};return {data:detail}}return o.url===base?{rows:[detail],total:1}:{data:detail}}
 function load(file){if(file===path.join(root,'utils/request.js'))return {request};if(cache.has(file))return cache.get(file);const module={exports:{}};vm.runInNewContext(fs.readFileSync(file,'utf8'),{module,Page:p=>definition=p,getApp:()=>app,wx,console,require:id=>load(path.resolve(path.dirname(file),id+'.js'))});cache.set(file,module.exports);return module.exports}
 load(path.join(root,'pages/admin-course-refunds/admin-course-refunds.js'));const p={...definition,data:structuredClone(definition.data),setData(v){Object.assign(this.data,v)}};p.onLoad({id:detail.courseRefundId})
 return {p,app,store,calls,routes,wx,setDetail:r=>{detail={...detail,...r}}}
}
test('education prepares and archives; administrator confirms; neither stage can be skipped',async()=>{
 const edu=harness();await edu.p.onShow();assert.equal(edu.p.data.allowed.create,true);assert.equal(edu.p.data.allowed.archive,true);assert.equal(edu.p.data.allowed.confirm,false)
 await edu.p.confirm({currentTarget:{dataset:{approved:'yes'}}});assert.equal(edu.calls.some(o=>o.method==='POST'),false)
 await edu.p.archive();assert.equal(edu.calls.some(o=>o.method==='POST'),false)
 const admin=harness('admin');await admin.p.onShow();assert.equal(admin.p.data.allowed.confirm,true);assert.equal(admin.p.data.allowed.archive,false)
 await admin.p.confirm({currentTarget:{dataset:{approved:'yes'}}});const post=admin.calls.find(o=>o.method==='POST');assert.equal(post.url,base+'/9007199254740993/confirm');assert.deepEqual(post.data,{approved:true,remark:'',version:0});assert.equal(admin.p.data.detail.refundStatus,'WAIT_ARCHIVE');assert.equal(admin.calls.some(o=>o.url.endsWith('/archive')),false)
})
test('archive requires actual proof and sends no replacement amount or different course ID',async()=>{
 const h=harness();h.setDetail({refundStatus:'WAIT_ARCHIVE',version:1});await h.p.onShow();await h.p.archive();assert.equal(h.calls.some(o=>o.method==='POST'),false)
 h.p.setData({evidence:[{key:'evidence/proof.png',name:'退款.png'}],remark:'已实际退款'});await h.p.archive();const post=h.calls.find(o=>o.method==='POST');assert.deepEqual(post.data,{version:1,evidenceKeys:['evidence/proof.png'],remark:'已实际退款'});assert.equal(h.p.data.detail.refundStatus,'SUCCESS');assert.equal(h.p.data.evidence.length,0)
})
test('create targets the selected paid enrollment and uncertain responses retain the original intent',async()=>{
 const h=harness('education',o=>o.method==='POST'&&o.url===base?{data:{}}:undefined);await h.p.onShow();h.p.openCreate();h.p.setData({courses:Array.from({length:20},(_,i)=>({enrollmentId:String(9000+i),studentName:'同名孩子',courseName:'数学',refundableAmount:'800.00'}))});h.p.data.courses[0].enrollmentId='9007199254740994';h.p.selectCourse({currentTarget:{dataset:{index:0}}});assert.equal(h.p.data.formStep,'amount');assert.equal(h.p.data.courses.length,20);h.p.setData({amount:'150',reason:'扣除已上课费用'});h.p.reselectCourse();assert.equal(h.p.data.formStep,'course');h.p.selectCourse({currentTarget:{dataset:{index:0}}});assert.equal(h.p.data.amount,'150');assert.equal(h.p.data.reason,'扣除已上课费用');await h.p.create();const post=h.calls.find(o=>o.method==='POST');assert.equal(post.data.enrollmentId,'9007199254740994');assert.equal(post.data.amount,'150.00');assert.match(h.p.data.error,/结果尚未确定/);assert.equal(h.routes.length,0)
 h.p.setData({amount:'200'});await h.p.create();assert.equal(h.calls.filter(o=>o.method==='POST').length,1);assert.equal(h.p.data.amount,'150.00');assert.match(h.p.data.error,/恢复原金额/)
})
test('file picker round trip preserves uploaded proofs and changing accounts clears them',async()=>{
 const h=harness();h.setDetail({refundStatus:'WAIT_ARCHIVE',version:1});await h.p.onShow();h.p.setData({evidence:[{key:'proof',name:'退款记录'}]});h.p._choosing=true;h.p.onHide();await h.p.onShow();assert.equal(h.p.data.evidence.length,1)
 h.store.set('token','other');h.p.onHide();await h.p.onShow();assert.equal(h.p.data.evidence.length,0);assert.equal(h.p.data.uploading,false)
})
test('refund evidence supports album, camera and chat file selection',async()=>{
 for(const index of [0,1,2]){
  const h=harness();h.setDetail({refundStatus:'WAIT_ARCHIVE',version:1});await h.p.onShow()
  h.p.setData({evidence:[{key:'existing',name:'原凭证'}]})
  let picker,uploaded
  h.wx.showActionSheet=options=>{assert.equal(options.itemList.length,3);options.success({tapIndex:index})}
  h.wx.chooseMedia=options=>{assert.notEqual(index,2);picker=options}
  h.wx.chooseMessageFile=options=>{assert.equal(index,2);picker=options}
  h.wx.uploadFile=options=>{
   uploaded=options
   options.success({statusCode:200,data:JSON.stringify({code:200,data:{evidenceKey:'new-proof'}})})
  }
  h.p.chooseEvidence()
  assert.equal(picker.count,index===1?1:5)
  if(index!==2){
   assert.equal(picker.sourceType[0],index===0?'album':'camera')
   assert.equal(picker.mediaType[0],'image')
  }else assert.ok(picker.extension.includes('pdf'))
  h.p.onHide()
  await picker.success({tempFiles:[index===2?{path:'/tmp/refund.pdf',name:'退款.pdf',size:500}:{tempFilePath:'/tmp/photo.jpg',size:500}]})
  await h.p.onShow()
  assert.equal(uploaded.filePath,index===2?'/tmp/refund.pdf':'/tmp/photo.jpg')
  assert.equal(uploaded.url,'http://localhost'+base+'/9007199254740993/evidence')
  assert.equal(h.p.data.evidence[1].key,'new-proof')
  assert.equal(h.p.data.uploading,false)
 }
})
test('picker cancellation, oversized photos and late selections after switching accounts do not upload',async()=>{
 const h=harness();h.setDetail({refundStatus:'WAIT_ARCHIVE',version:1});await h.p.onShow()
 let picker,uploads=0
 h.wx.showActionSheet=options=>options.success({tapIndex:0})
 h.wx.chooseMedia=options=>{picker=options}
 h.wx.uploadFile=()=>{uploads++}
 h.p.chooseEvidence();picker.fail({errMsg:'chooseMedia:fail cancel'})
 assert.equal(h.p.data.error,'')
 h.p.chooseEvidence();await picker.success({tempFiles:[{tempFilePath:'/tmp/photo.jpg',size:10*1024*1024+1}]})
 assert.match(h.p.data.error,/10MB/)
 h.p.chooseEvidence();h.p.onHide();h.store.set('token','other');await h.p.onShow()
 await picker.success({tempFiles:[{tempFilePath:'/tmp/photo.jpg',size:800}]})
 assert.equal(h.p.data.evidence.length,0)
 assert.equal(uploads,0)
})
test('a late response from a previous session cannot restore refund actions',async()=>{
 let finish;const h=harness('education',o=>o.url===base+'/9007199254740993'?new Promise(r=>finish=r):undefined);const loading=h.p.onShow();await new Promise(r=>setImmediate(r));h.store.set('token','changed');finish({data:{courseRefundId:'9007199254740993',refundStatus:'WAIT_ARCHIVE',amount:'100.00'}});await loading;assert.equal(h.p.data.detail,null)
})
