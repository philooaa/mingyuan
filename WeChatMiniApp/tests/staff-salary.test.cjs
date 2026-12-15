const test = require('node:test'), assert = require('node:assert/strict')
const fs = require('node:fs'), vm = require('node:vm')
const salary = require('../utils/staff-salary')
function setup({ payroll = false, roles = ['admin'], permissions = ['*:*:*'], send } = {}) {
  const app = { globalData: { roles, permissions, userInfo: { userId: '1' } } }
  const store = new Map([['token', 'first'], ['miniappWorkspace:1', roles[0]]])
  const calls = [], notices = [], navigation = []
  const wx = { getStorageSync: k => store.get(k), setNavigationBarTitle() {}, showToast: o => notices.push(o.title),
    reLaunch: o => navigation.push(o.url), navigateTo: o => navigation.push(o.url), stopPullDownRefresh() {} }
  const access = { selected: () => app.globalData.roles.includes('admin') ? 'admin' : app.globalData.roles[0],
    has: role => app.globalData.roles.includes(role), can: p => app.globalData.permissions.some(v => v === '*:*:*' || v === p) }
  let def
  vm.runInNewContext(fs.readFileSync('WeChatMiniApp/pages/admin-staff/admin-staff.js', 'utf8'), {
    Page: p => { def = p }, getApp: () => app, wx,
    require: id => id.includes('staff-salary') ? salary : id.includes('access') ? access : { request: async o => {
      calls.push(structuredClone(o))
      if (o.url === '/getInfo') return { roles: app.globalData.roles, permissions: app.globalData.permissions }
      return send ? send(o) : { data: [row] }
    } }
  })
  const p = { ...def, data: structuredClone(def.data), setData(v) { Object.assign(this.data, v) } }
  p.onLoad({ mode: payroll ? 'salary' : '' })
  return { p, calls, notices, app, store, navigation }
}
const row = { userId: '9007199254740997', employeeName: '教务', status: '0', baseSalary: '3000.10', configVersion: 4,
  commissionAmount: '123.45', totalAmount: '3123.55', salaryMonth: '2026-12', version: 2 }
const click = { currentTarget: { dataset: { id: row.userId } } }
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }

test('staff monthly commission uses exact money and preserves the base snapshot and long ID', async () => {
  const { p, calls } = setup({ payroll: true })
  await p.onShow(); p.openEdit(click); p.onInput({ detail: { value: '0.20' } })
  assert.equal(p.data.edit.total, '3000.30'); await p.save()
  const saved = calls.find(c => c.method === 'PUT')
  assert.match(saved.url, /\/months\/9007199254740997\?salaryMonth=/)
  assert.deepEqual(saved.data, { commissionAmount: '0.20', expectedVersion: 2, configVersion: 4 })
  assert.equal('baseSalary' in saved.data, false); assert.equal(p.data.edit, null)
})
test('staff management only writes the base standard and never writes teacher or monthly wages', async () => {
  const { p, calls } = setup()
  await p.onShow(); p.openEdit(click); p.onInput({ detail: { value: '4567.89' } }); await p.save()
  const saved = calls.find(c => c.method === 'PUT')
  assert.equal(saved.url, '/miniapp/admin/staff-salary/config/' + row.userId)
  assert.deepEqual(saved.data, { baseSalary: '4567.89', expectedVersion: 4 })
  assert.equal(calls.some(c => c.url.includes('/salaryConfig') || c.url.includes('/salary-detail')), false)
})
test('amount validation rejects negative, excess precision and overflow without saving', async () => {
  const { p, calls } = setup({ payroll: true }); await p.onShow(); p.openEdit(click)
  for (const value of ['-1', '', '1.001', '1e3', '99999999.99']) { p.onInput({ detail: { value } }); await p.save(); assert.ok(p.data.edit.error) }
  assert.equal(calls.some(c => c.method === 'PUT'), false)
  assert.equal(salary.total('0.10', '0.20'), '0.30')
})
test('teachers and education accounts cannot list staff wages, and read-only admins cannot save', async () => {
  for (const role of ['teacher', 'education', 'parent']) {
    const { p, calls } = setup({ payroll: true, roles: [role] }); await p.onShow()
    assert.ok(p.data.error); assert.equal(calls.length, 1)
  }
  const { p, calls } = setup({ payroll: true, permissions: ['system:finance:list', 'system:salaryRecord:list'] })
  await p.onShow(); p.openEdit(click); assert.equal(p.data.edit.editable, false); await p.save()
  assert.equal(calls.some(c => c.method === 'PUT'), false)
})
test('unsaved months require add permission and send null expected version', async () => {
  const h = setup({ payroll: true, send: () => ({ data: [{ ...row, version: null }] }) })
  await h.p.onShow(); h.p.openEdit(click); await h.p.save()
  assert.equal(h.calls.find(c => c.method === 'PUT').data.expectedVersion, null)
  const read = setup({ payroll: true, permissions: ['system:finance:list', 'system:salaryRecord:list', 'system:salaryRecord:edit'], send: () => ({ data: [{ ...row, version: null }] }) })
  await read.p.onShow(); read.p.openEdit(click); await read.p.save()
  assert.equal(read.calls.some(c => c.method === 'PUT'), false)
})
test('month switches and logout discard late data and block stale saves', async () => {
  const wait = deferred()
  const h = setup({ payroll: true, send: o => o.data.salaryMonth === '2026-11' ? wait.promise : { data: [row] } })
  h.p.data.month = '2026-11'; const loading = h.p.onShow()
  await new Promise(resolve => setImmediate(resolve))
  await h.p.monthChange({ detail: { value: '2026-12' } })
  wait.resolve({ data: [{ ...row, employeeName: '过期数据' }] }); await loading
  assert.equal(h.p.data.list[0].employeeName, '教务')
  h.p.openEdit(click); h.store.set('token', 'different-login'); await h.p.save()
  assert.equal(h.calls.some(c => c.method === 'PUT'), false)
})
test('double taps submit once and uncertain saves reload before another edit', async () => {
  const wait = deferred(); let writes = 0
  const h = setup({ payroll: true, send: o => { if (o.method === 'PUT') { writes++; return wait.promise } return { data: [row] } } })
  await h.p.onShow(); h.p.openEdit(click); const saving = h.p.save(); await h.p.save(); h.p.closeEdit()
  assert.equal(writes, 1); assert.ok(h.p.data.edit)
  wait.resolve({ data: row }); await saving; assert.equal(h.p.data.edit, null)
})
