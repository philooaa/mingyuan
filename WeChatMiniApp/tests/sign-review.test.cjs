const test = require('node:test'), assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const root = path.resolve(__dirname, '..')
const sheet = { teacherName: '任课教师', timeSlot: '10:00-12:00', submittedBy: 'teacher-test', submittedTime: '2026-10-19 12:00', submissionVersion: 'sheet-v1', stats: { totalCount: 5, actualCount: 3, attended: 1, recorded: 1, leave: 1, audited: 1, transferred: 1 }, canInitialReview:true, canFinalReview:false, canCorrect:false, review: { reviewStage:'PENDING_FIRST', reviewStatus: '0', reviewVersion:0, confirmedCount: 0 }, details: [1, 2, 3, 4, 5].map(n => ({ signInId: String(n), studentName: '学员' + n, signStatus: String(n), sourceType: '1', teacherName: '任课教师', courseClassName: '测试班' })) }
function harness(name, roles = ['education'], custom) {
  let definition, currentSheet = structuredClone(sheet)
  const store = new Map([['token', 'a']]), app = { globalData: { roles, userInfo: { userId: '41' }, permissions: [], baseUrl: 'http://localhost' } }
  const calls = [], notices = [], cache = new Map()
  const wx = { getStorageSync: k => store.get(k), showToast: o => notices.push(o.title), showModal: o => o.success({ confirm: true }), stopPullDownRefresh() {}, reLaunch() {}, navigateTo() {} }
  const request = async o => {
    calls.push(structuredClone(o)); if (custom) { const value = custom(o); if (value !== undefined) return value }
    if (o.url === '/getInfo') return { roles: app.globalData.roles, permissions: [] }
    if (o.url.endsWith('/list')) return { data: [{ scheduleId: '9007199254740999', classDate: '2026-10-19', reviewStatus: '0', teacherName: '任课教师', totalCount: 5, actualCount: 3 }] }
    if (o.method === 'POST') { currentSheet.review = { reviewStatus: '1', reviewStage:'FINAL', canInitialReview:false, review1AdminName: '教务甲', review1Time: '2026-10-19 12:05' }; return { reviewStatus: '1', requiredConfirmations: 1 } }
    return { data: {...currentSheet,canInitialReview:currentSheet.review.reviewStatus === '0' && currentSheet.review.reviewStage !== 'PENDING_FINAL',canCorrect:currentSheet.review.reviewStatus === '2'} }
  }
  function load(file) {
    if (file === path.join(root, 'utils', 'request.js')) return { request }
    if (cache.has(file)) return cache.get(file)
    const module = { exports: {} }
    vm.runInNewContext(fs.readFileSync(file, 'utf8'), { module, Page: p => { definition = p }, require: id => load(path.resolve(path.dirname(file), id + '.js')), getApp: () => app, wx, console }, { filename: file })
    cache.set(file, module.exports); return module.exports
  }
  load(path.join(root, 'pages', name, name + '.js'))
  const p = { ...definition, data: structuredClone(definition.data), setData(v) { Object.assign(this.data, v) } }
  return { p, app, calls, notices, store, wx, setSheet: value => { currentSheet = value } }
}
async function open(h) { h.p.onLoad?.({ scheduleId: '9007199254740999', classDate: '2026-10-19' }); await h.p.onShow?.(); if(h.p.data.canInitialReview)h.p.setData({pendingImages:['/profile/monitor.jpg']}); await new Promise(r => setImmediate(r)) }
test('education can see pending roll-call sheets through the shared education endpoint', async () => {
  const h = harness('sign-review'); await h.p.onShow()
  assert.ok(h.calls.some(o => o.url === '/miniapp/education/sign/list')); assert.equal(h.p.data.list[0].reviewText, '待教务初审')
})
test('review list displays the course teacher when a submitted snapshot has a different teacher', async () => {
  const h = harness('sign-review', ['education'], o => o.url.endsWith('/list') ? { data: [
    { scheduleId: '10', classDate: '2026-10-19', teacherName: '历史教师', courseTeacherName: '当前教师' }
  ] } : undefined)
  await h.p.onShow()
  assert.equal(h.p.data.list[0].teacherName, '当前教师')
})
test('review detail retains teacher, server statistics and large schedule identity', async () => {
  const h = harness('sign-review-detail'); await open(h)
  assert.equal(h.p.data.scheduleId, '9007199254740999'); assert.equal(h.p.data.teacherName, '任课教师')
  assert.equal(h.p.data.stats.actualCount, 3); assert.equal(h.p.data.stats.leave, 1); assert.equal(h.p.data.submissionVersion, 'sheet-v1')
  assert.equal(h.p.data.canReview, true)
})
test('review detail shows the selected lesson header even without attendance rows', async () => {
  const h = harness('sign-review-detail')
  h.setSheet({ ...sheet, details: [], lessonHeader: {
    courseClassName: '当前班', lessonNo: 7, timeSlot: '14:00-16:00',
    teacherName: '当前教师', roomName: '当前教室', courseYear: 2026, termName: '秋季'
  } })
  await open(h)
  assert.equal(h.p.data.course, '当前班')
  assert.equal(h.p.data.lessonNo, 7)
  assert.equal(h.p.data.timeSlot, '14:00-16:00')
  assert.equal(h.p.data.teacherName, '当前教师')
  assert.equal(h.p.data.classDate, '2026-10-19')
})
test('exception sheets show the reason, explicit absence and allow only staff correction', async () => {
  const h = harness('sign-review-detail')
  const d = structuredClone(sheet); d.review = { reviewStatus: '2', reviewReason: '学生到课记录有误' }
  d.details[0].signStatus = '6'; d.details[0].reviewHistory = '[{"action":"REJECT","reason":"学生到课记录有误"}]'
  h.setSheet(d); await open(h)
  assert.equal(h.p.data.rows[0].statusText, '未到课')
  assert.equal(h.p.data.review.reviewReason, '学生到课记录有误')
  assert.equal(h.p.data.canCorrect, true); assert.equal(h.p.data.canReview, false)
})
test('reject requires a reason and sends the inspected version without approving', async () => {
  const h = harness('sign-review-detail', ['education'], o => o.url.endsWith('/reject') ? { code: 200 } : undefined)
  await open(h); await h.p.rejectReview(); assert.equal(h.calls.some(o => o.method === 'POST'), false)
  h.p.setData({ reason: '漏记未到课' }); await h.p.rejectReview()
  const post = h.calls.find(o => o.method === 'POST')
  assert.equal(post.url, '/miniapp/education/sign/review'); assert.equal(post.data.reason, '漏记未到课'); assert.equal(post.data.submissionVersion, 'sheet-v1')
})
test('different students keep independent draft states and reasons until one batch save', async () => {
  const h = harness('sign-review-detail', ['education'], o => o.url.endsWith('/correct') ? { code: 200 } : undefined)
  const d = structuredClone(sheet); d.review.reviewStatus = '2'; h.setSheet(d); await open(h)
  h.p.chooseCorrection({ currentTarget: { dataset: { id: '1' } }, detail: { value: 2 } })
  h.p.onCorrectionReason({ currentTarget: { dataset: { id: '1' } }, detail: { value: '家长已请假' } })
  h.p.chooseCorrection({ currentTarget: { dataset: { id: '2' } }, detail: { value: 3 } })
  h.p.onCorrectionReason({ currentTarget: { dataset: { id: '2' } }, detail: { value: '核实未到课' } })
  assert.equal(h.p.data.pendingCount, 2)
  assert.equal(h.p.data.rows[0].pendingStatus, '3'); assert.equal(h.p.data.rows[0].correctionReason, '家长已请假')
  assert.equal(h.p.data.rows[1].pendingStatus, '6'); assert.equal(h.p.data.rows[1].correctionReason, '核实未到课')
  await h.p.correctAttendance()
  const posts = h.calls.filter(o => o.method === 'POST'); assert.equal(posts.length, 1)
  assert.deepEqual(posts[0].data.corrections, [{ signInId: '1', signStatus: '3', reason: '家长已请假' }, { signInId: '2', signStatus: '6', reason: '核实未到课' }])
})
test('returned sheets cannot approve and unsaved drafts still block submission', async () => {
  const h = harness('sign-review-detail'), d = structuredClone(sheet); d.review.reviewStatus = '2'
  d.details[0].reviewHistory = '[{"action":"CORRECT","beforeStatus":"1","afterStatus":"6"}]'
  h.setSheet(d); await open(h); assert.equal(h.p.data.canReview, false)
  h.p.chooseCorrection({ currentTarget: { dataset: { id: '2' } }, detail: { value: 3 } })
  await h.p.confirmReview(); assert.equal(h.calls.some(o => o.method === 'POST'), false)
  assert.equal(h.p.data.canReview, false)
  h.p.chooseCorrection({ currentTarget: { dataset: { id: '2' } }, detail: { value: 1 } })
  assert.equal(h.p.data.pendingCount, 0); assert.equal(h.p.data.canReview, false)
})
test('missing reasons stop the batch locally and a definite rejection preserves every draft', async () => {
  const h = harness('sign-review-detail', ['education'], o => { if (o.url.endsWith('/correct')) { const error = new Error('出勤版本已变化'); error.uncertain = false; throw error } })
  const d = structuredClone(sheet); d.review.reviewStatus = '2'; h.setSheet(d); await open(h)
  for (const id of ['1', '2']) h.p.chooseCorrection({ currentTarget: { dataset: { id } }, detail: { value: 3 } })
  h.p.onCorrectionReason({ currentTarget: { dataset: { id: '1' } }, detail: { value: '核实未到课' } })
  await h.p.correctAttendance(); assert.equal(h.calls.some(o => o.method === 'POST'), false)
  h.p.onCorrectionReason({ currentTarget: { dataset: { id: '2' } }, detail: { value: '学生未到场' } })
  await h.p.correctAttendance()
  assert.equal(h.p.data.pendingCount, 2); assert.equal(h.p.data.rows[0].correctionReason, '核实未到课'); assert.equal(h.p.data.rows[1].correctionReason, '学生未到场')
  assert.equal(h.p.data.canReview, false); assert.match(h.p.data.error, /版本已变化/)
})
test('staff correction carries stable student identity and reason, then refreshes the sheet', async () => {
  const h = harness('sign-review-detail', ['admin'], o => o.url.endsWith('/correct') ? { code: 200 } : undefined)
  const d = structuredClone(sheet); d.review.reviewStatus = '2'; h.setSheet(d); await open(h)
  h.p.chooseCorrection({ currentTarget: { dataset: { id: '1' } }, detail: { value: 3 } })
  h.p.onCorrectionReason({ currentTarget: { dataset: { id: '1' } }, detail: { value: '已核实未到课' } }); await h.p.correctAttendance()
  const post = h.calls.find(o => o.method === 'POST')
  assert.equal(post.url, '/miniapp/education/sign/correct'); assert.equal(post.data.corrections[0].signInId, '1'); assert.equal(post.data.corrections[0].signStatus, '6')
  assert.equal(post.data.corrections[0].reason, '已核实未到课'); assert.ok(h.calls.filter(o => o.url.endsWith('/detail')).length >= 2)
})
test('a corrected exception can be confirmed while a switched login cannot post corrections', async () => {
  const h = harness('sign-review-detail'); const d = structuredClone(sheet); d.review.reviewStatus = '2'
  d.details[0].reviewHistory = '[{"action":"REJECT"},{"action":"CORRECT","beforeStatus":"1","afterStatus":"6"}]'
  h.setSheet(d); await open(h); assert.equal(h.p.data.canReview, false)
  h.p.chooseCorrection({ currentTarget: { dataset: { id: '1' } }, detail: { value: 3 } }); h.p.onCorrectionReason({ currentTarget: { dataset: { id: '1' } }, detail: { value: '核实' } })
  let modal; h.wx.showModal = o => { modal = o }; const work = h.p.correctAttendance(); await new Promise(r => setImmediate(r))
  h.store.set('token', 'changed'); modal.success({ confirm: true }); await work
  assert.equal(h.calls.some(o => o.method === 'POST'), false)
})
test('one confirmation submits only the inspected sheet version and becomes read-only', async () => {
  const h = harness('sign-review-detail'); await open(h); await h.p.confirmReview(); await h.p.confirmReview()
  const posts = h.calls.filter(o => o.method === 'POST'); assert.equal(posts.length, 1)
  assert.deepEqual(posts[0].data, { scheduleId: '9007199254740999', classDate: '2026-10-19', submissionVersion: 'sheet-v1', reviewVersion:0, action:'APPROVE', images: ['/profile/monitor.jpg'] })
  assert.equal(h.p.data.review.reviewStatus, '1'); assert.equal(h.p.data.canReview, false)
})
test('teacher or parent cannot read or confirm education sheets by manually opening the route', async () => {
  for (const role of ['teacher', 'parent']) {
    const h = harness('sign-review-detail', [role]); await open(h); await h.p.confirmReview()
    assert.equal(h.calls.some(o => o.url.includes('/sign/')), false); assert.equal(h.p.data.rows.length, 0)
  }
})
test('leaving or switching login during the confirmation dialog never posts stale approval', async () => {
  for (const change of [h => h.p.onHide(), h => h.store.set('token', 'b')]) {
    const h = harness('sign-review-detail'); await open(h); let modal; h.wx.showModal = o => { modal = o }
    const work = h.p.confirmReview(); await new Promise(r => setImmediate(r)); assert.ok(modal)
    change(h); modal.success({ confirm: true }); await work; assert.equal(h.calls.some(o => o.method === 'POST'), false)
  }
})
test('list date changes reject stale responses and failures offer retry without an empty result', async () => {
  const pending = [], h = harness('sign-review', ['education'], o => o.url.endsWith('/list') ? new Promise(resolve => pending.push(resolve)) : undefined)
  h.p._active = true; h.p._visit = 1; h.p._token = 'a'
  const first = h.p.loadList(); await new Promise(r => setImmediate(r))
  h.p.setData({ filterDate: '2026-10-18' }); const second = h.p.loadList(); await new Promise(r => setImmediate(r))
  pending[1]({ data: [{ scheduleId: '2', classDate: '2026-10-18', reviewStatus: '2' }] }); await second
  pending[0]({ data: [{ scheduleId: '1', classDate: '2026-10-19', reviewStatus: '0' }] }); await first
  assert.equal(h.p.data.list[0].scheduleId, '2'); assert.match(h.p.data.list[0].reviewText, /已退回/)
  const failed = harness('sign-review', ['education'], o => { if (o.url.endsWith('/list')) throw Error('连接失败') })
  await failed.p.onShow(); assert.equal(failed.p.data.error, '连接失败'); assert.equal(failed.p.data.showEmpty, false)
})
test('teacher returned sheets keep the exact occurrence and permit resubmission', async () => {
  const h = harness('sign-in-edit', ['teacher']), d = structuredClone(sheet)
  d.review = { reviewStatus: '2', reviewReason: '出勤有误', reviewVersion: 7 }; h.setSheet(d)
  h.p.onLoad({ scheduleId: '9007199254740999', classDate: '2026-10-18' }); await new Promise(r => setImmediate(r))
  assert.equal(h.p.data.locked, false); assert.equal(h.p.data.scheduleId, '9007199254740999'); assert.equal(h.p.data.classDate, '2026-10-18')
  const source = fs.readFileSync(path.join(root, 'pages/sign-in-edit/sign-in-edit.js'), 'utf8')
  assert.match(source, /reviewVersion: this.data.review\?\.reviewVersion \|\| 0/)
})
test('parent attendance keeps attendance facts separate from the staff review status', () => {
  const { p } = harness('attendance', ['parent'])
  const row = p.decorateDetails([{ attendanceStatus: '1', reviewStatus: '2' }])[0]
  assert.equal(row.statusText, '已上课'); assert.equal(row.reviewText, '审核异常，教务核查中')
})

test('education workspace of a multi-role account cannot confirm final review',async()=>{
 const h=harness('sign-review-detail',['admin','business_admin','education']);h.store.set('miniappWorkspace:41','education')
 const d=structuredClone(sheet);d.canInitialReview=false;d.canFinalReview=true;d.review={reviewStage:'PENDING_FINAL',reviewStatus:'0',canFinalReview:true};h.setSheet(d);await open(h)
 assert.equal(h.p.data.canFinalReview,false);assert.equal(h.p.data.canReview,false);await h.p.confirmReview();assert.equal(h.calls.some(o=>o.method==='POST'),false)
 h.store.set('miniappWorkspace:41','admin');await h.p.onShow();assert.equal(h.p.data.canFinalReview,true)
})
test('review UI hides generated account names and non-correction audit entries',async()=>{
 const h=harness('sign-review-detail');const d=structuredClone(sheet);d.teacherName='mp_17870732258_8e6b7670';d.submittedBy=d.teacherName;d.review.review1AdminName=d.teacherName;d.review.review1Time='2026-11-06T23:43:04.139487';d.details[0].reviewHistory=JSON.stringify([{action:'SUBMIT',actorName:d.teacherName},{action:'INITIAL_APPROVE',actorName:d.teacherName},{action:'CORRECT',beforeStatus:'1',afterStatus:'3',reason:'家长请假',time:'2026-11-06T23:43:04.139487'}]);h.setSheet(d);await open(h)
 assert.equal(h.p.data.teacherName,'');assert.equal(h.p.data.review.review1AdminName,'');assert.equal(h.p.data.review.review1Time,'2026-11-06 23:43');assert.equal(h.p.data.rows[0].history.length,1);assert.equal(h.p.data.rows[0].history[0].text,'到课 → 请假')
})

test('switching away from admin during final confirmation never posts approval',async()=>{
 const h=harness('sign-review-detail',['admin','education']);h.store.set('miniappWorkspace:41','admin')
 const d=structuredClone(sheet);d.canInitialReview=false;d.canFinalReview=true;d.review={reviewStage:'PENDING_FINAL',reviewStatus:'0',canFinalReview:true};h.setSheet(d);await open(h)
 let modal;h.wx.showModal=o=>modal=o;const confirming=h.p.confirmReview();await new Promise(r=>setImmediate(r));h.store.set('miniappWorkspace:41','education');modal.success({confirm:true});await confirming
 assert.equal(h.calls.some(o=>o.method==='POST'),false)
})

test('return reason opens only on request and cancellation never submits',async()=>{
 const h=harness('sign-review-detail');await open(h);let dialog;h.wx.showModal=o=>dialog=o
 h.p.openReturnDialog();assert.equal(dialog.editable,true);dialog.success({confirm:false,content:''});dialog.complete();assert.equal(h.calls.some(o=>o.method==='POST'),false)
 h.p.openReturnDialog();h.store.set('token','other');dialog.success({confirm:true,content:'需重新核对'});assert.equal(h.calls.some(o=>o.method==='POST'),false)
})
test('return dialog retains required reason validation',async()=>{
 const h=harness('sign-review-detail');await open(h);h.wx.showModal=o=>o.success({confirm:true,content:'   '});h.p.openReturnDialog();await new Promise(r=>setImmediate(r));assert.equal(h.calls.some(o=>o.method==='POST'),false);assert.match(h.p.data.error,/原因/)
})

test('review category filters compose with status and reset without changing source sheets',async()=>{
 const rows=[{scheduleId:'1',classDate:'2026-11-06',subjectName:'数学',gradeName:'一年级',teacherName:'王老师',reviewStatus:'0'},{scheduleId:'2',classDate:'2026-11-06',subjectName:'语文',gradeName:'一年级',teacherName:'李老师',reviewStatus:'1'}]
 const h=harness('sign-review',['education'],o=>o.url.endsWith('/list')?{data:rows}:undefined);h.p.data.mode='review';await h.p.onShow()
 h.p.onAttendanceFilter({currentTarget:{dataset:{field:'subjectName'}},detail:{value:h.p.data.filterOptions.subjectName.indexOf('语文')}})
 assert.equal(h.p.data.list.length,0);h.p.changeFilter({currentTarget:{dataset:{index:2}}});assert.equal(h.p.data.list[0].scheduleId,'2')
 await h.p.resetAttendanceFilters();assert.equal(h.p.data.list.length,2);assert.equal(rows[0].reviewStatus,'0')
})
