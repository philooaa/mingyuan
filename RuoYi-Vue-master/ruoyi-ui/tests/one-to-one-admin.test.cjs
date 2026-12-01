const test = require('node:test'), assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const Vue = require('vue'), compiler = require('vue-template-compiler')
Vue.config.silent = true
const filename = path.resolve(__dirname, '../src/views/system/schedule/OneToOneManager.vue')
const cell = { date: '2028-10-23', timeSlot: '8:00-10:00', startTime: '08:00', endTime: '10:00', canPublish: true, classrooms: [{ classroomId: '4', classroomName: '一教室', campusName: '校区' }] }
test('schedule creation opens the selected course flow under the existing one-to-one permission', () => {
  const sfc = compiler.parseComponent(fs.readFileSync(path.resolve(__dirname, '../src/views/system/schedule/index.vue'), 'utf8'))
  assert.deepEqual(compiler.compile(sfc.template.content).errors, [])
  assert.match(sfc.template.content, /<el-dropdown-item command="class">班课<\/el-dropdown-item>/)
  assert.match(sfc.template.content, /<el-dropdown-item command="single">一对一<\/el-dropdown-item>/)
  const context = { definition: null, ScheduleRulePicker: {}, OneToOneManager: {}, CourseLessonCountEditor: {} }
  vm.runInNewContext(sfc.script.content.replace(/^import .*$/gm, '').replace('export default', 'definition ='), context)
  const { handleAdd, openSingle } = context.definition.methods
  const calls = []
  const p = {
    dims: { isAdmin: true }, form: { classMode: '1' }, reset: () => calls.push('class'),
    $modal: { msgError: () => calls.push('denied') },
    $refs: { oneToOne: { open: (_, tab) => calls.push(tab) } },
    openSingle
  }
  handleAdd.call(p, 'single')
  assert.deepEqual(calls, ['slots'])
  handleAdd.call(p, 'class')
  assert.equal(p.open, true)
  p.dims.isAdmin = false
  handleAdd.call(p, 'single')
  assert.deepEqual(calls, ['slots', 'class', 'denied'])
})

function page(api = {}) {
  assert.ok(fs.existsSync(filename), '缺少现有页面共用的管理员一对一窗口')
  const sfc = compiler.parseComponent(fs.readFileSync(filename, 'utf8'))
  const context = { definition: null, getToken: () => 'token', ...api }
  const hours=fs.readFileSync(path.resolve(__dirname,'../src/utils/courseLessonHours.js'),'utf8').replace(/^export /gm,'');vm.runInNewContext(hours,context)
  vm.runInNewContext(sfc.script.content.replace(/^import[\s\S]*?from\s+['"][^'"]+['"];?[ \t]*$/gm, '').replace('export default', 'definition ='), context)
  const def = context.definition, render = compiler.compileToFunctions(sfc.template.content)
  assert.equal(compiler.compile(sfc.template.content).errors.length, 0)
  const p = new Vue({ ...def, components: {}, propsData: { dims: { teachers: [], grades: [] } }, render: render.render, staticRenderFns: render.staticRenderFns })
  p.$message = { warning() {}, success() {}, error() {} }; p.$confirm = async () => {}; p.$prompt = async () => ({ value: '已与家长沟通' })
  p.visible = true; p.teacherId = 10; p.date = '2028-10-23'; p.cells = [cell]; p.profile = { teacherSubject: '数学', teacherLevel: 'senior' }; p.form.unitPrice = 100
  return p
}
test('only server-allowed actions are offered; string zero is not true', () => {
  const p = page()
  assert.deepEqual(Array.from(p.actions({ enrollmentStatus: '0', canProcess: 1 })), ['CONFIRM', 'REJECT'])
  assert.deepEqual(Array.from(p.actions({ enrollmentStatus: '1', cancelRequestStatus: '1', canProcess: '1' })), ['APPROVE_CANCEL', 'REJECT_CANCEL'])
  assert.deepEqual(Array.from(p.actions({ enrollmentStatus: '0', canProcess: '0', canComplete: '0' })), [])
  assert.deepEqual(Array.from(p.actions({ enrollmentStatus: '1', canComplete: 1 })), ['COMPLETE'])
})
test('publish uses the selected real slot and classroom, not arbitrary client teacher properties', async () => {
  let sent
  const p = page({ publishSingle: async body => { sent = body } })
  p.refresh = async () => {}; p.pickCell(cell); p.form.gradeName = '五年级'; p.form.courseClassName = '数学提升'; p.form.classroomId = '4'
  await p.save()
  assert.deepEqual(JSON.parse(JSON.stringify(sent)), { teacherId: 10, classroomId: '4', timeSlot: '8:00-10:00', startDate: '2028-10-23', gradeName: '五年级', courseClassName: '数学提升', unitPrice: 100, lessonHours: 2, lessonHoursManual: false })
})
test('unavailable slot or room cannot be submitted even if old draft fields remain', async () => {
  let writes = 0
  const p = page({ publishSingle: async () => { writes++ } }); p.refresh = async () => {}
  p.pickCell(cell); Object.assign(p.form, { gradeName: '五年级', courseClassName: '数学', classroomId: '999' })
  await p.save(); assert.equal(writes, 0)
  p.form.classroomId = '4'; p.cells = [{ ...cell, canPublish: false }]
  await p.save(); assert.equal(writes, 0)
})
test('multiple lectures use the same published course and registration selects free dates', async () => {
  const requests = []
  const p = page({
    publishSingle: async data => requests.push(['publish', data]),
    appendSingleLessons: async (id, data) => requests.push([id, data]),
    registerSingleStudent: async (id, data) => requests.push([id, data])
  })
  p.refresh = async () => {}
  p.today = () => '2028-10-22'
  p.pickCell(cell)
  Object.assign(p.form, { gradeName: '五年级', courseClassName: '数学提升', classroomId: '4', lessonCount: 2 })
  await p.save()
  assert.equal(requests[0][1].lessonCount, 2)
  const row = { scheduleId: '15', endDate: '2028-10-30', dates: ['2028-10-23', '2028-10-30'], registrationDates: ['2028-10-30'] }
  p.openCourseAction(row, 'append')
  p.courseAction.lessonCount = 3
  await p.saveCourseAction()
  assert.deepEqual(JSON.parse(JSON.stringify(requests[1])), ['15', { expectedEndDate: '2028-10-30', lessonCount: 3 }])
  p.openCourseAction(row, 'register')
  assert.deepEqual(Array.from(p.courseAction.availableDates), ['2028-10-30'])
  Object.assign(p.courseAction, { accountId: '900', dates: ['2028-10-30'] })
  await p.saveCourseAction()
  assert.deepEqual(JSON.parse(JSON.stringify(requests[2])), ['15', { accountId: '900', dates: ['2028-10-30'], settlementMethod: 'C' }])
})
test('teacher change clears the previous edit and selectable slot before loading', async () => {
  const p = page(); p.refresh = async () => {}
  p.editing = { scheduleId: 7 }; p.pickCell(cell); p.changeTeacher()
  assert.equal(p.editing, null); assert.equal(p.selectedCell, null); assert.equal(p.form.classroomId, null)
})
test('late teacher availability cannot overwrite the newer teacher selection', async () => {
  let resolveOld
  const p = page({ singleCourses: async () => ({ data: [] }), singleBookings: async () => ({ data: [] }), singleProfile: async teacher => ({ data: { teacherSubject: teacher === 10 ? '数学' : '英语' } }), singleAvailability: teacher => teacher === 10 ? new Promise(resolve => { resolveOld = resolve }) : Promise.resolve({ data: { cells: [{ ...cell, date: '2028-10-24' }] } }) })
  const old = p.refresh(); p.teacherId = 11; await p.refresh(); resolveOld({ data: { cells: [cell] } }); await old
  assert.equal(p.profile.teacherSubject, '英语'); assert.equal(p.cells[0].date, '2028-10-24'); assert.equal(p.loading, false)
})
test('decisions keep actual enrollment and reason and completion uses a separate endpoint', async () => {
  const calls = [], p = page({ decideSingle: async (id, body) => calls.push([id, body]), completeSingle: async id => calls.push([id, 'complete']) })
  p.refresh = async () => {}; const row = { enrollmentId: '8', enrollmentStatus: '0', canProcess: 1 }; p.bookings = [row]
  await p.act(row, 'REJECT')
  assert.deepEqual(JSON.parse(JSON.stringify(calls[0])), ['8', { action: 'REJECT', reason: '已与家长沟通' }])
  const done = { enrollmentId: '9', enrollmentStatus: '1', canComplete: 1 }; p.bookings = [done]; await p.act(done, 'COMPLETE')
  assert.deepEqual(calls[1], ['9', 'complete'])
})
test('an account switch while confirming cannot send a decision as the next account', async () => {
  let token = 'first', resolvePrompt, writes = 0
  const p = page({ getToken: () => token, decideSingle: async () => { writes++ } })
  p.refresh = async () => {}; p.$prompt = () => new Promise(resolve => { resolvePrompt = resolve })
  const pending = p.act({ enrollmentId: '8', enrollmentStatus: '0', canProcess: 1 }, 'REJECT')
  token = 'second'; resolvePrompt({ value: '确认取消' }); await pending
  assert.equal(writes, 0); assert.equal(p.visible, false)
})

test('one-to-one lesson hours are auto-filled, can be overridden, submitted and reset',async()=>{
 let sent;const p=page({publishSingle:async body=>{sent=body}});p.refresh=async()=>{};p.pickCell(cell);assert.equal(p.form.lessonHours,2);p.form.lessonHours=1.5;p.form.lessonHoursManual=true;
 p.pickCell({...cell,date:'2028-10-24'});assert.equal(p.form.lessonHours,1.5);p.pickCell(cell);Object.assign(p.form,{gradeName:'五年级',courseClassName:'数学',classroomId:'4'});await p.save();assert.equal(sent.lessonHours,1.5);assert.equal(sent.lessonHoursManual,true);p.resetSingleHours();assert.equal(p.form.lessonHours,2);assert.equal(p.form.lessonHoursManual,false)
})
