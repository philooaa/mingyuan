const test = require('node:test'), assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const compiler = require('vue-template-compiler')
const source = fs.readFileSync(path.resolve(__dirname, '../src/views/system/enrollment/index.vue'), 'utf8')
function definition(api = {}) {
  const sfc = compiler.parseComponent(source)
  assert.deepEqual(compiler.compile(sfc.template.content).errors, [])
  const context = { definition: null, OneToOneManager: {}, AttendanceRoster: {}, ...api }
  vm.runInNewContext(sfc.script.content.replace(/^import .*$/gm, '').replace('export default', 'definition ='), context)
  return context.definition
}
test('existing linked enrollment name is editable while new enrollment still selects a child', () => {
  const tag = source.match(/<el-input[^>]*v-model="form.studentName"[^>]*>/)[0]
  const expression = tag.match(/:disabled="([^"]+)"/)[1]
  assert.equal(vm.runInNewContext(expression, { form: { enrollmentId: '11', lessonAccountId: '101' }, childChoice: '101' }), false)
  assert.equal(vm.runInNewContext(expression, { form: { enrollmentId: null, lessonAccountId: '101' }, childChoice: '101' }), true)
  assert.equal(vm.runInNewContext(expression, { form: { enrollmentId: null, lessonAccountId: null }, childChoice: 'new' }), false)
  assert.match(source, /修改姓名会同步该孩子资料及其全部报名记录/)
})
test('editing retains original name to detect stale forms and sends no finance edits', async () => {
  const def = definition({ getEnrollment: async () => ({ data: { enrollmentId: '11', lessonAccountId: '101', studentName: '原姓名', payableAmount: 880 } }) })
  const page = { ...def.methods, reset() {}, ids: [] }
  page.handleUpdate({ enrollmentId: '11' }); await new Promise(resolve => setImmediate(resolve))
  page.form.studentName = '新姓名'
  const body = page.enrollmentBody()
  assert.equal(body.studentName, '新姓名'); assert.equal(body.params.originalStudentName, '原姓名')
  assert.equal(body.payableAmount, undefined); assert.equal(body.studentId, undefined)
})
test('new registrations do not send an existing-child rename precondition', () => {
  const def = definition()
  const body = def.methods.enrollmentBody.call({ form: { enrollmentId: null, studentName: '新孩子' } })
  assert.equal(body.params, undefined)
})
