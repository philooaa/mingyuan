const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const pageDir = path.join(__dirname, '../pages/admin-teachers')
function setup(configId, send) {
  let definition
  const requests = []
  const wx = { showLoading() {}, hideLoading() {}, showToast() {} }
  vm.runInNewContext(fs.readFileSync(path.join(pageDir, 'admin-teachers.js'), 'utf8'), {
    Page: value => { definition = value }, wx,
    require: () => ({ request: async value => { requests.push(value); return send ? send(value) : { data: {} } } })
  })
  const p = { ...definition, data: structuredClone(definition.data), load: async () => {} }
  p.data.editVisible = true
  p.data.editForm = { configId, teacherId: 7, teacherName: '测试教师', baseSalary: '', ratePrimaryClass: '', rateJhClass: '', ratePrimary1on1: '', rateJunior1on1: '', rateSenior1on1: '', classHoursPerSession: '', remark: '' }
  p.setData = changes => {
    for (const [key, value] of Object.entries(changes)) {
      const parts = key.split('.'); let object = p.data
      for (const part of parts.slice(0, -1)) object = object[part]
      object[parts[parts.length - 1]] = value
    }
  }
  function type(field, value) {
    const markup = fs.readFileSync(path.join(pageDir, 'admin-teachers.wxml'), 'utf8')
    const input = [...markup.matchAll(/<input\b[^>]*>/g)].find(m => m[0].includes(`data-field="${field}"`))
    assert.ok(input, `input missing: ${field}`)
    assert.match(input[0], /bindinput="onEditInput"/)
    p.onEditInput({ currentTarget: { dataset: { field } }, detail: { value } })
  }
  return { p, requests, type }
}
for (const configId of [null, 12]) {
  test(`salary ${configId ? 'edit' : 'create'} submits rates without legacy lesson hours`, async () => {
    const { p, requests, type } = setup(configId)
    for (const field of ['baseSalary','ratePrimaryClass','rateJhClass','rateSpecialClass','ratePrimary1on1','rateJunior1on1','rateSenior1on1']) type(field, '100.50')
    p.data.editForm.classHoursPerSession = '1.5'
    type('remark', '按小时计薪');type('classAttendanceUnitPrice','2.35')
    await p.saveEdit()
    assert.equal(requests.length, 1)
    assert.equal(requests[0].method, configId ? 'PUT' : 'POST')
    assert.equal(Object.hasOwn(requests[0].data, 'classHoursPerSession'), false)
    assert.equal(requests[0].data.ratePrimaryClass, 100.5)
    assert.equal(requests[0].data.rateSpecialClass, 100.5)
    assert.equal(requests[0].data.rateSenior1on1, 100.5)
    assert.equal(requests[0].data.remark, '按小时计薪')
    assert.equal(requests[0].data.classAttendanceUnitPrice,2.35)
    assert.equal(p.data.editVisible, false)
  })
}


test('teacher management retains unit price without monthly count editing or attendance requests',async()=>{
 const {p,requests,type}=setup(12)
 type('baseSalary','100');type('classAttendanceUnitPrice','');await p.saveEdit()
 assert.equal(requests[0].data.classAttendanceUnitPrice,0)
 const markup=fs.readFileSync(path.join(pageDir,'admin-teachers.wxml'),'utf8')
 assert.doesNotMatch(markup, /每节课时数|classHoursPerSession/)
 assert.doesNotMatch(markup,/bindtap="(?:saveAttendance|resetAttendance)"|bindinput="attendanceInputChange"/)
 assert.equal(typeof p.saveAttendance,'undefined')
 assert.match(markup,/教学数据看板/)
})

test('invalid unit prices cannot be saved and failed config reads never open a blank editor',async()=>{
  const {p,requests,type}=setup(12);type('baseSalary','100')
  for(const price of ['-1','1.234','100000000']){type('classAttendanceUnitPrice',price);await p.saveEdit()}
  assert.equal(requests.length,0)
  const failed=setup(12,()=>Promise.reject(new Error('load failed')))
  failed.p.data.editVisible=false;failed.p._all=[{teacherId:7,configId:12}]
  await failed.p.openEdit({currentTarget:{dataset:{id:7}}})
  assert.equal(failed.p.data.editVisible,false)
})
