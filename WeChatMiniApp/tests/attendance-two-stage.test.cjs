const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path')
const root=path.resolve(__dirname,'..')
function harness({stage='PENDING_FIRST',initial=true,final=false,correct=false,lessonCorrection=false,uploadImage=async()=>'/profile/p.png'}={}){
 let page;const calls=[];const wx={getStorageSync:()=> 'token',showToast(){},showModal:o=>o.success({confirm:true})}
 const sheet={timeSlot:'10:00-12:00',canReturnLesson:lessonCorrection,submissionVersion:'snapshot-7',canInitialReview:initial,canFinalReview:final,canCorrect:correct,review:{reviewStage:stage,reviewStatus:stage==='RETURNED'?'2':'0',reviewVersion:7},stats:{totalCount:2,actualCount:1},details:[{signInId:'1',studentName:'同名',sourceType:'1',signStatus:'1'}]}
 const api={canReviewStage:stage=>stage==='initial'?initial:final,base:'/miniapp/education/sign',authorize:async()=>true,images:()=>[],confirm:async()=>true,request:async o=>{calls.push(o)
  if(o.url.endsWith('/lesson-correction/roster'))return {data:{editableRoster:true,students:[{key:'S:22',studentName:'原学员'}]}}
  if(o.url.endsWith('/lesson-correction'))return {data:{classDate:o.data.newDate}}
  return {data:sheet}
 }}
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/sign-review-detail/sign-review-detail.js'),'utf8'),{Page:p=>page=p,require:id=>id.endsWith('/sign-review')?api:id.endsWith('/public-file-url')?value=>'http://localhost'+value:{uploadImage},wx,console})
 const p={...page,data:structuredClone(page.data),setData(v){for(const [key,value] of Object.entries(v)){
   const [parent,child]=key.split('.')
   if(child)this.data[parent][child]=value
   else this.data[parent]=value
  }}};p.onLoad({scheduleId:'123',classDate:'2026-11-06'});return {p,calls,wx}
}
test('initial requires uploaded images and posts both inspected versions',async()=>{const {p,calls}=harness();await p.onShow();await p.confirmReview();assert.match(p.data.error,/监控/);assert.equal(calls.filter(x=>x.method==='POST').length,0);p.data.pendingImages=['/profile/p.png'];await p.confirmReview();const post=calls.find(x=>x.method==='POST');assert.equal(post.data.action,'APPROVE');assert.equal(post.data.reviewVersion,7);assert.equal(post.data.submissionVersion,'snapshot-7');assert.equal(post.data.images[0],'/profile/p.png')})
test('final reviewer submits approval without replacing initial images',async()=>{const {p,calls}=harness({stage:'PENDING_FINAL',initial:false,final:true});await p.onShow();assert.equal(p.data.canInitialReview,false);assert.equal(p.data.canFinalReview,true);await p.confirmReview();assert.equal(calls.find(x=>x.method==='POST').data.images.length,0)})
test('server permission fails closed; return uses same version guarded endpoint',async()=>{const a=harness({initial:false});await a.p.onShow();await a.p.confirmReview();assert.equal(a.calls.filter(x=>x.method==='POST').length,0);const b=harness();await b.p.onShow();b.p.data.reason='重新核对';await b.p.rejectReview();const post=b.calls.find(x=>x.method==='POST');assert.equal(post.url,'/miniapp/education/sign/review');assert.equal(post.data.action,'RETURN');assert.equal(post.data.reviewVersion,7)})
test('education returns a locked lesson with versioned roster and time changes', async () => {
  const {p,calls}=harness({ stage:'FINAL', lessonCorrection:true })
  await p.onShow()
  await p.openLessonEdit()
  p.data.lessonEdit.newDate='2026-11-07'
  p.data.lessonEdit.startTime='13:15'
  p.data.lessonEdit.endTime='15:15'
  p.data.lessonEdit.reason='更正实际出勤和时间'
  p.data.lessonEdit.added=[{studentId:'9007199254740999'}]
  p.toggleLessonStudent({currentTarget:{dataset:{key:'S:22'}}})
  await p.saveLessonEdit()
  const body=calls.find(call=>call.method==='POST').data
  assert.equal(body.classDate,'2026-11-06')
  assert.equal(body.newDate,'2026-11-07')
  assert.equal(body.submissionVersion,'snapshot-7')
  assert.equal(body.startTime,'13:15')
  assert.equal(body.removeKeys.join(','),'S:22')
  assert.equal(body.addStudentIds.join(','),'9007199254740999')
  assert.equal(p.data.classDate,'2026-11-07')
})
test('the administrator sees only final approval for a corrected lesson', async () => {
  const {p,calls}=harness({stage:'PENDING_FINAL',initial:false,final:true,lessonCorrection:true})
  await p.onShow()
  assert.equal(p.data.canReturnLesson,false)
  await p.openLessonEdit()
  assert.equal(calls.some(call=>call.url.endsWith('/lesson-correction/roster')),false)
  await p.confirmReview()
  assert.equal(calls.find(call=>call.method==='POST').data.action,'APPROVE')
})
test('roster range validation and todos preserve linked identity and role',()=>{const module={exports:{}};vm.runInNewContext(fs.readFileSync(path.join(root,'utils/attendance-workflow.js'),'utf8'),{module,require:()=>({request(){}})});const u=module.exports,form={scheduleId:'9',studentId:'101',startLesson:3,endLesson:8,source:'OFFLINE',paymentStatus:'UNPAID',reason:'插班'};assert.equal(u.range(form).studentId,'101');assert.throws(()=>u.range({...form,endLesson:2}),/起止/);assert.throws(()=>u.range({...form,source:'ENROLLED'}),/报名编号/);assert.match(u.todoRoute({scheduleId:'9',classDate:'2026-11-06'},'teacher'),/sign-in-edit/);assert.match(u.todoRoute({scheduleId:'9',classDate:'2026-11-06'},'education'),/sign-review-detail/)})
test('roster editor selects same-name children by stable ID and removes from a future lecture',async()=>{
 let page;const calls=[];const wx={getStorageSync:()=> 'token',showToast(){},showModal:o=>o.success({confirm:true,content:'5'})}
 const base='/miniapp/staff/attendance',request=async o=>{calls.push(o);if(o.url.endsWith('/students'))return {data:[{studentId:'101',studentName:'同名'},{studentId:'202',studentName:'同名'}]};return {data:[]}}
 const module={exports:{}};vm.runInNewContext(fs.readFileSync(path.join(root,'utils/attendance-workflow.js'),'utf8'),{module,require:()=>({request})})
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-roster/attendance-roster.js'),'utf8'),{Page:p=>page=p,require:()=>module.exports,wx})
 const p={...page,data:structuredClone(page.data),setData(v){Object.assign(this.data,v)}};p._active=true;p._token='token';p.data.lessons=[{lessonNo:3,membershipNo:4},{lessonNo:5,membershipNo:6},{lessonNo:8,membershipNo:9}];p.data.form={scheduleId:'9',studentId:'',enrollmentId:'',startLesson:3,endLesson:8,source:'OFFLINE',paymentStatus:'UNPAID',reason:'季度插班'}
 await p.search();p.pickStudent({detail:{value:1}});await p.add();const added=calls.find(o=>o.method==='POST');assert.equal(added.data.studentId,'202');assert.equal(added.data.paymentStatus,'UNPAID');p.data.rows=[{membershipId:'55',studentId:'202'}];p.remove({currentTarget:{dataset:{index:0}}});await new Promise(r=>setImmediate(r));const removed=calls.find(o=>o.method==='PUT');assert.equal(removed.url,base+'/roster/55');assert.equal(removed.data.effectiveLesson,6);assert.equal(added.data.startLesson,4);assert.equal(added.data.endLesson,9)
})
test('todos load current workspace and navigate the exact occurrence',async()=>{
 let page,role='education';const navigations=[],calls=[];const wx={getStorageSync:()=> 'token',navigateTo:o=>navigations.push(o.url)}
 const module={exports:{}};vm.runInNewContext(fs.readFileSync(path.join(root,'utils/attendance-workflow.js'),'utf8'),{module,require:()=>({request:async o=>{calls.push(o);return {data:{count:1,courses:[{scheduleId:'99',courseName:'班级',year:2026,termName:'秋季',periodName:'周日',timeSlot:'08:00–10:00'}],items:[{scheduleId:'99',lessonId:'12',lessonNo:14,classDate:'2026-11-06',overdue:true},{scheduleId:'99',lessonId:'10',lessonNo:2,classDate:'2026-11-08',stage:'PENDING_FIRST',overdue:true}]}}}})})
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-todos/attendance-todos.js'),'utf8'),{Page:p=>page=p,require:id=>id.endsWith('/attendance-filters')?{...require('../utils/attendance-filters'), currentTerms:()=>[{ name:'秋季', start:'2026-09-01', end:'2027-01-31' }]}:id.endsWith('/access')?{selected:()=>role}:module.exports,wx})
 const p={...page,data:structuredClone(page.data),setData(v){Object.assign(this.data,v)}};await p.onShow();assert.equal(calls[0].data.role,'education');p.open({currentTarget:{dataset:{index:0}}});assert.match(navigations[0],/sign-review-detail.*scheduleId=99&classDate=2026-11-06/);role='teacher';p.open({currentTarget:{dataset:{index:0}}});assert.equal(navigations.length,1);await p.onShow();assert.equal(p.data.items.length,0);assert.equal(p.data.matchedCourses.length,1);p.chooseCourse({currentTarget:{dataset:{index:0}}});
 assert.equal(p.data.activeCourse.periodName,'周日');assert.equal(p.data.courseTime,'08:00–10:00');assert.equal(p.data.courseTitle,'班级')
 assert.deepEqual(Array.from(p.data.items, item => [item.lessonNo, item.shortClassDate, item.attendanceLabel]), [[14,'11-06','待签到'],[2,'11-08','已签到']])
 p.open({currentTarget:{dataset:{index:0}}})
 assert.match(navigations[1],/sign-in-edit.*classDate=2026-11-06.*lessonId=12/)
})

test('monitor screenshot picker resumes without refreshing away uploads or leaving button busy',async()=>{
 let finish;const h=harness({uploadImage:()=>new Promise(resolve=>finish=resolve)});await h.p.onShow()
 let picker;h.wx.chooseMedia=o=>{picker=o;h.p.onHide()}
 h.p.chooseImages();await h.p.onShow()
 const uploading=picker.success({tempFiles:[{tempFilePath:'/tmp/screenshot.png'}]})
 finish('/profile/monitor.png');await uploading
 assert.equal(h.p.data.uploading,false)
 assert.deepEqual(Array.from(h.p.data.pendingImages),['/profile/monitor.png'])
 assert.equal(h.calls.filter(o=>o.url.endsWith('/detail')).length,1)
})
test('monitor selection failure clears busy state and can be retried',async()=>{
 const h=harness();await h.p.onShow();let picker;h.wx.chooseMedia=o=>picker=o
 h.p.chooseImages();picker.fail({errMsg:'chooseMedia:fail permission denied'})
 assert.equal(h.p.data.uploading,false);assert.match(h.p.data.error,/相册|图片|选择/)
 h.p.chooseImages();picker.fail({errMsg:'chooseMedia:fail cancel'});assert.equal(h.p.data.uploading,false)
})

test('successful screenshots survive later upload failure and preview round trip',async()=>{
 let attempt=0;const h=harness({uploadImage:async()=>{if(attempt++)throw new Error('网络断开');return '/profile/first.png'}});await h.p.onShow()
 let picker;h.wx.chooseMedia=o=>picker=o;h.p.chooseImages()
 await picker.success({tempFiles:[{tempFilePath:'a.png'},{tempFilePath:'b.png'}]})
 assert.equal(h.p.data.uploading,false);assert.equal(h.p.data.pendingImages.length,1);assert.match(h.p.data.error,/网络/)
 h.wx.previewImage=()=>h.p.onHide();h.p.previewImage({currentTarget:{dataset:{urls:h.p.data.pendingImageUrls,current:h.p.data.pendingImageUrls[0]}}});await h.p.onShow()
 assert.equal(h.p.data.pendingImages.length,1)
})
test('leaving detail permanently discards late upload responses',async()=>{
 let finish;const h=harness({uploadImage:()=>new Promise(resolve=>finish=resolve)});await h.p.onShow();let picker;h.wx.chooseMedia=o=>picker=o;h.p.chooseImages()
 const uploading=picker.success({tempFiles:[{tempFilePath:'a.png'}]});h.p.onUnload();finish('/profile/late.png');await uploading;assert.equal(h.p.data.pendingImages.length,0)
})
test('upload uses bounded timeout and reports network failure',async()=>{
 const module={exports:{}};let upload;const wx={getStorageSync:()=> 'token',uploadFile:o=>upload=o}
 vm.runInNewContext(fs.readFileSync(path.join(root,'utils/attendance-workflow.js'),'utf8'),{module,require:()=>({}),wx,getApp:()=>({globalData:{baseUrl:'http://localhost:8080'}})})
 const pending=module.exports.uploadImage('/tmp/a.png');assert.equal(upload.timeout,30000);upload.fail({errMsg:'uploadFile:fail timeout'});await assert.rejects(pending,/超时/)
})

test('teacher lesson status follows submission and final review, independent of class time',()=>{
 let page;vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-todos/attendance-todos.js'),'utf8'),{Page:p=>page=p,require:id=>id.endsWith('/attendance-filters')?require('../utils/attendance-filters'):id.endsWith('/access')?{selected:()=> 'teacher'}:{request:async()=>({data:{}})},wx:{getStorageSync:()=> 'token'}})
 const p={...page,data:{...structuredClone(page.data),role:'teacher',courseId:'99'},setData(v){Object.assign(this.data,v)}}
 const stages=['UNSUBMITTED','RETURNED','PENDING_FIRST','PENDING_FINAL','FINAL',undefined];p._items=stages.map((stage,i)=>({scheduleId:'99',lessonNo:i+1,stage,classDate:'2026-11-24',upcoming:i%2===0,overdue:i%2===1}));p.applyFilters()
 assert.deepEqual(Array.from(p.data.items,x=>x.attendanceLabel),['待签到','待签到','已签到','已签到','已确认','待签到'])
 assert.equal(p.data.pendingSignCount,3);assert.equal(p.data.signedCount,2);assert.equal(p.data.confirmedCount,1)
 assert.equal(p.data.items[2].attendanceTone,'lesson-signed');assert.equal(p.data.items[4].attendanceTone,'lesson-confirmed')
})

test('parent binding keeps lookup errors in the dialog and lets the first matching record be selected',async()=>{
 let page,lookup=0;const calls=[]
 const wx={getStorageSync:()=> 'token',showToast(){}}
 const request=async o=>{
  calls.push(o)
  if(o.url.endsWith('/binding-candidates')){
   if(o.url.includes('/103/'))return {data:[]}
   if(++lookup===1)throw new Error('查询失败')
   return {data:[{studentId:202,studentName:'同名学员',contactPhone:'13800000000'}]}
  }
  return {data:[]}
 }
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-roster/attendance-roster.js'),'utf8'),{Page:p=>page=p,require:()=>({request,base:'/miniapp/staff/attendance'}),wx})
 const p={...page,data:structuredClone(page.data),_active:true,_token:'token',setData(v){Object.assign(this.data,v)}}
 p.data.showPending=true;p.data.filteredPending=[{studentId:101,studentName:'同名学员',courses:[]}]
 await p.bindParent({currentTarget:{dataset:{index:0}}})
 assert.equal(p.data.bindingStudent.studentId,101)
 assert.equal(p.data.bindingLoaded,false)
 assert.equal(p.data.bindingError,'查询失败')
 await p.confirmBinding();assert.equal(calls.filter(o=>o.method==='PUT').length,0)
 await p.loadBindingCandidates();assert.equal(p.data.bindingLoaded,true)
 await p.confirmBinding();assert.equal(calls.filter(o=>o.method==='PUT').length,0)
 p.chooseBinding({currentTarget:{dataset:{index:0}}})
 await p.confirmBinding()
 assert.match(calls.find(o=>o.method==='PUT').url,/students\/101\/existing\/202$/)
 assert.equal(p.data.bindingStudent,null)
 p.data.filteredPending=[{studentId:103,studentName:'新学员',courses:[]}]
 await p.bindParent({currentTarget:{dataset:{index:0}}})
 assert.equal(p.data.bindingCandidates.length,0)
 p.inputBindingPhone({detail:{value:'10000000000'}})
 await p.confirmBinding()
 assert.match(p.data.bindingError,/已注册的11位手机号/)
 p.inputBindingPhone({detail:{value:'13800000001'}})
 await p.confirmBinding()
 assert.equal(calls.find(o=>o.url.endsWith('/103/parent')).data.phone,'13800000001')
})

test('parent binding lookup settles while the roster page is temporarily hidden',async()=>{
 let page,finish
 const wx={getStorageSync:()=> 'token'}
 const request=o=>o.url.endsWith('/binding-candidates')?new Promise(resolve=>finish=resolve):Promise.resolve({data:[]})
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-roster/attendance-roster.js'),'utf8'),{Page:p=>page=p,require:()=>({request,base:'/miniapp/staff/attendance',compareGrades:()=>0}),wx})
 const p={...page,data:structuredClone(page.data),_active:true,_token:'token',setData(v){Object.assign(this.data,v)}}
 p.data.rows=[{studentId:101,studentName:'同名学员'}]
 const lookup=p.bindParent({currentTarget:{dataset:{index:0}}})
 p.onHide()
 finish({data:[{studentId:202,studentName:'同名学员'}]})
 await lookup
 assert.equal(p.data.busy,false)
 assert.equal(p.data.bindingLoaded,true)
 p.onShow()
 p.chooseBinding({currentTarget:{dataset:{index:0}}})
 assert.equal(p.data.bindingIndex,0)
})

test('staff removes a temporary trial from the selected lecture rather than using enrollment removal',async()=>{
 let page,confirm
 const calls=[]
 const wx={getStorageSync:()=> 'token',showModal:o=>{confirm=o.success}}
 const request=async o=>{calls.push(o);return {data:[]}}
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-roster/attendance-roster.js'),'utf8'),{Page:p=>page=p,require:()=>({request,base:'/miniapp/staff/attendance'}),wx})
 const p={...page,data:structuredClone(page.data),_active:true,_token:'token',setData(v){Object.assign(this.data,v)}}
 p.data.form.scheduleId='9'
 p.data.lessons=[{lessonId:'52',classDate:'2026-12-07'}]
 p.data.rows=[{guestId:'19',source:'TRIAL',studentName:'试听甲'}]
 p.removeTrialGuest({currentTarget:{dataset:{index:0}}})
 confirm({confirm:true})
 await new Promise(resolve=>setImmediate(resolve))
 const deleted=calls.find(o=>o.method==='DELETE')
 assert.equal(deleted.url,'/miniapp/staff/attendance/roster/trial-guests/19?scheduleId=9&lessonId=52')
 assert.equal(p.data.rows.length,0)
})

test('teacher opens the booked one-to-one date and sees why other slots cannot be signed', async () => {
  let definition
  const routes = []
  const course = { scheduleId: '70', classMode: '2', courseName: '一对一', year: 2026, termName: '秋季', timeSlot: '08:00–10:00' }
  const request = async () => ({ data: {
    courses: [{ ...course, scheduleId: '71', classMode: '1', courseName: '班课' }, course, { ...course, scheduleId: '72', year: 2027 }],
    items: [{ ...course, classDate: '2026-11-06', stage: 'UNSUBMITTED' },
      { ...course, classDate: '2026-11-07', stage: 'BOOKING_PENDING' },
      { ...course, classDate: '2026-11-08', stage: 'NO_BOOKING' }]
  } })
  const module = { exports: {} }
  vm.runInNewContext(fs.readFileSync(path.join(root,'utils/attendance-workflow.js'),'utf8'),
    { module, require: () => ({ request }) })
  const workflow = module.exports
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-todos/attendance-todos.js'),'utf8'), {
    Page: value => { definition = value },
    require: id => id.endsWith('/attendance-filters') ? { ...require('../utils/attendance-filters'), currentTerms: () => [{ name: '秋季', start: '2026-09-01', end: '2027-01-31' }] }
      : id.endsWith('/access') ? { selected: () => 'teacher' } : workflow,
    wx: { getStorageSync: () => 'token', navigateTo: ({ url }) => routes.push(url) }
  })
  const page = { ...definition, data: structuredClone(definition.data), setData(value) { Object.assign(this.data,value) } }
  await page.onShow()
  const pick = (field, index) => page.onAttendanceFilter({ currentTarget: { dataset: { field } }, detail: { value: index } })
  assert.deepEqual(Array.from(page.data.filterOptions.classMode), ['全部课程','班课','一对一'])
  assert.deepEqual(Array.from(page.data.matchedCourses, row => row.scheduleId), ['71','70'])
  pick('classMode', 1)
  assert.deepEqual(Array.from(page.data.matchedCourses, row => row.scheduleId), ['71'])
  pick('classMode', 2)
  pick('year', 1)
  assert.deepEqual(Array.from(page.data.matchedCourses, row => row.scheduleId), ['70'])
  page.resetAttendanceFilters()
  assert.equal(page.data.matchedCourses.length, 2)
  page.onQuarterFilter({ currentTarget: { dataset: { quarter: '全部' } } })
  assert.equal(page.data.matchedCourses.length, 3)
  pick('classMode', 2)
  page.chooseCourse({ currentTarget: { dataset: { index: 0 } } })
  assert.deepEqual(Array.from(page.data.items, item => item.attendanceLabel), ['待签到','待确认报名','待登记学员'])
  for (const index of [1,2,0]) page.open({ currentTarget: { dataset: { index } } })
  assert.deepEqual(routes, ['/pages/sign-in-edit/sign-in-edit?scheduleId=70&classDate=2026-11-06'])
})


test('teacher cards show consecutive active lecture numbers while navigation retains occurrence identity',()=>{
 let page;const urls=[]
 const wx={getStorageSync:()=> 'token',navigateTo:o=>urls.push(o.url)}
 const module={exports:{}};vm.runInNewContext(fs.readFileSync(path.join(root,'utils/attendance-workflow.js'),'utf8'),{module,require:()=>({})})
 const workflow=module.exports
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-todos/attendance-todos.js'),'utf8'),{Page:p=>page=p,require:id=>id.endsWith('/attendance-filters')?require('../utils/attendance-filters'):id.endsWith('/access')?{selected:()=> 'teacher'}:workflow,wx})
 const p={...page,data:{...structuredClone(page.data),role:'teacher',courseId:'99'},_active:true,setData(v){Object.assign(this.data,v)}}
 p._items=Array.from({length:19},(_,i)=>({scheduleId:'99',lessonId:String(i+100),lessonNo:i+1,classDate:'2026-09-'+String(i+1).padStart(2,'0')})).filter(l=>![3,7].includes(l.lessonNo)).map((l,i)=>({...l,displayLessonNo:i+1}))
 p.applyFilters()
 assert.equal(p.data.totalCount,17);assert.equal(p.data.items.at(-1).displayLessonNo,17)
 assert.equal(p.data.items.at(-1).lessonNo,19)
 p.open({currentTarget:{dataset:{index:2}}})
 assert.match(urls[0],/lessonId=103/)
 const wxml=fs.readFileSync(path.join(root,'pages/attendance-todos/attendance-todos.wxml'),'utf8')
 assert.match(wxml,/item.displayLessonNo/)
})

test('returning to the selected lesson replaces the roster after a transfer', async () => {
 let page
 const request=async ({url,data}) => {
  assert.equal(url,'/miniapp/staff/attendance/roster')
  assert.equal(data.scheduleId,'9')
  assert.equal(data.lessonId,'52')
  return {data:[{studentId:'102'}]}
 }
 const wx={getStorageSync:()=> 'token'}
 vm.runInNewContext(fs.readFileSync(path.join(root,'pages/attendance-roster/attendance-roster.js'),'utf8'),{
  Page:value=>page=value,require:()=>({request,base:'/miniapp/staff/attendance'}),wx
 })
 const p={...page,data:structuredClone(page.data),_token:'token',setData(values){Object.assign(this.data,values)}}
 p.data.form.scheduleId='9'
 p.data.lessons=[{lessonId:'52',classDate:'2026-12-07'}]
 p.data.rows=[{studentId:'101'},{studentId:'102'}]
 await p.onShow()
 assert.deepEqual(p.data.rows,[{studentId:'102'}])
})
