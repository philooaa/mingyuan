const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const vm = require('node:vm')
const path = require('node:path')
const base = '/system/schedule/single'
const course = { scheduleId: 42, teacherId: 7, courseClassName: '数学一对一', status: '0', startDate: '2030-04-01', endDate: '2030-04-08', canAppendLessons: true, registrationDates: ['2030-04-08'] }
const cell = { date: '2030-04-01', timeSlot: '8:00-10:00', canPublish: true, classrooms: [{ classroomId: 34, classroomName: '101' }] }
const event = (data = {}, value) => ({ currentTarget: { dataset: data }, detail: { value } })
function setup(roles = ['admin']) {
  let page
  const requests = []
  const storage = { roles, token: 'test' }
  const request = async opts => {
    requests.push(opts)
    if (opts.method) return { data: 1 }
    return { data: {
      '/miniapp/staff/schedule/options': { teachers: [{ userId: 7, nickName: '老师甲' }], grades: [{ value: '初一', label: '初一' }] },
      [base + '/courses']: [course],
      [base + '/profile']: { teacherSubject: '数学' },
      [base + '/availability']: { cells: [cell], days: [cell.date] },
      [base + '/student-options']: [{ accountId: 8, studentName: '学员甲' }]
    }[opts.url] }
  }
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '../pages/admin-single-schedule/admin-single-schedule.js'), 'utf8'), {
    Page: def => { page = { ...def, data: structuredClone(def.data), setData: changes => Object.assign(page.data, changes) } },
    require: name => name.endsWith('/request') ? { request } : require(path.resolve(__dirname, '../pages/admin-single-schedule', name)),
    wx: { getStorageSync: key => storage[key], showToast() {}, stopPullDownRefresh() {} }
  })
  page.onLoad({})
  return { page, requests, storage }
}
test('admin selects a free classroom and submits multiple weekly lessons to the shared endpoint', async () => {
  const { page, requests } = setup()
  await page.onShow()
  await page.pickTeacher(event({}, 0))
  page.pickSlot(event({ index: 0 }))
  page.pickClassroom(event({}, 0))
  page.pickGrade(event({}, 0))
  page.inputDraft(event({ key: 'courseClassName' }, '数学一对一'))
  page.inputDraft(event({ key: 'unitPrice' }, '150.50'))
  page.inputDraft(event({ key: 'lessonCount' }, '3'))
  await page.saveCourse()
  const saved = requests.find(r => r.method === 'POST')
  assert.equal(saved.url, base + '/courses')
  assert.equal(saved.data.lessonCount, 3)
  assert.equal(saved.data.classroomId, 34)
  assert.equal(saved.data.startDate, cell.date)
  assert.equal(page.data.tab, 'courses')
})
test('append and registration send the loaded end date and only selectable dates', async () => {
  const { page, requests } = setup()
  await page.onShow()
  await page.switchTab(event({ tab: 'courses' }))
  page.openCourseAction(event({ id: 42, mode: 'append' }))
  await page.saveCourseAction()
  const append = requests.find(r => r.url.endsWith('/lessons'))
  assert.equal(append.data.expectedEndDate, course.endDate)
  assert.equal(append.data.lessonCount, 1)
  page.openCourseAction(event({ id: 42, mode: 'register' }))
  page.inputStudent(event({}, '学员'))
  await page.searchStudents()
  page.pickStudent(event({ id: 8 }))
  page.pickRegistrationDates(event({}, ['ignored', '2030-04-08']))
  await page.saveCourseAction()
  const registration = requests.find(r => r.method === 'POST' && r.url.endsWith('/bookings'))
  assert.deepEqual(Array.from(registration.data.dates), ['2030-04-08'])
  assert.equal(registration.data.accountId, 8)
})
test('teacher cannot open or query administrator one-to-one management', async () => {
  const { page, requests } = setup(['teacher'])
  await page.onShow()
  assert.equal(requests.length, 0)
})
