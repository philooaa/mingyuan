const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const root = path.resolve(__dirname, '..')
function harness(name, roles = ['parent'], permissions = ['*:*:*'], custom) {
  const state = { roles, permissions }, store = new Map([['token', 'original-token'], ['roles', roles], ['userInfo', { userId: '41' }]])
  const app = { globalData: { roles, permissions, userInfo: { userId: '41' }, baseUrl: 'http://localhost' } }
  const calls = [], navigations = [], notices = [], cache = new Map()
  const wx = {
    getStorageSync: k => store.get(k), setStorageSync: (k, v) => store.set(k, v), removeStorageSync: k => store.delete(k),
    getDeviceInfo: () => ({ platform: 'devtools' }), showToast: o => notices.push(o.title),
    navigateTo: o => navigations.push(o.url), reLaunch: o => navigations.push(o.url), stopPullDownRefresh() {}
  }
  const request = async o => {
    calls.push(structuredClone(o))
    if (custom) { const result = custom(o); if (result !== undefined) return result }
    if (o.url === '/getInfo') return { code: 200, roles: state.roles, permissions: state.permissions, user: { userId: '41', userName: 'test-account' } }
    return { code: 200, data: {} }
  }
  let definition
  function load(file) {
    if (file === path.join(root, 'utils', 'request.js')) return { request }
    if (cache.has(file)) return cache.get(file)
    const module = { exports: {} }
    vm.runInNewContext(fs.readFileSync(file, 'utf8'), {
      module, Page: value => { definition = value }, getApp: () => app, wx, console,
      require: id => load(path.resolve(path.dirname(file), id + '.js')),
      getCurrentPages: () => [], setInterval: () => 1, clearInterval() {}, setTimeout, clearTimeout
    }, { filename: file })
    cache.set(file, module.exports); return module.exports
  }
  load(path.join(root, 'pages', name, name + '.js'))
  const p = { ...definition, data: structuredClone(definition.data), setData(v) { Object.assign(this.data, v) } }
  return { p, wx, app, state, store, calls, navigations, notices }
}
const click = role => ({ currentTarget: { dataset: { role } } })

test('personnel entry groups teachers and education staff and checks salary permissions', async () => {
  const home = harness('index', ['admin'])
  home.p.onLoad(); await home.p.applyLoginRole()
  assert.ok(home.p.data.quickActions.some(a => a.title === '人员管理' && a.route === '/pages/admin-personnel/admin-personnel'))
  assert.equal(home.p.data.quickActions.some(a => a.title === '教师管理'), false); home.p.onUnload()
  const menu = harness('admin-personnel', ['admin']); await menu.p.onShow()
  assert.deepEqual(Array.from(menu.p.data.entries, e => e.title), ['教师管理', '综合岗管理'])
  menu.p.open({ currentTarget: { dataset: { route: '/pages/admin-staff/admin-staff' } } })
  assert.equal(menu.navigations[0], '/pages/admin-staff/admin-staff')
  for (const role of ['parent', 'teacher', 'education']) {
    const denied = harness('admin-personnel', [role]); await denied.p.onShow()
    assert.ok(denied.p.data.error); assert.equal(denied.p.data.entries.length, 0)
  }
})

test('administrator and education finance menu opens collection and course refunds separately', async () => {
  for (const role of ['admin', 'education', 'business_admin']) {
    const home = harness('index', [role])
    home.p.onLoad(); await home.p.applyLoginRole()
    const finance = home.p.data.quickActions.filter(a => a.key === 'tuitionFinance')
    assert.equal(finance.length, 1)
    assert.equal(finance[0].title, '财务')
    assert.equal(finance[0].route, '/pages/admin-finance/admin-finance')
    assert.equal(home.p.data.quickActions.some(a => ['收费财务', '退费管理'].includes(a.title)), false)
    home.p.onUnload()
    const menu = harness('admin-finance', [role])
    await menu.p.onShow()
    assert.deepEqual(Array.from(menu.p.data.entries, e => e.title), ['收费管理', '退费管理'])
    for (const entry of menu.p.data.entries) menu.p.open({ currentTarget: { dataset: { route: entry.route } } })
    assert.deepEqual(menu.navigations, ['/pages/admin-tuition/admin-tuition', '/pages/admin-course-refunds/admin-course-refunds'])
  }
})

test('finance menu respects collection-only and refund-only permissions and blocks stale taps', async () => {
  for (const [permission, title] of [['system:tuition:list', '收费管理'], ['system:tuitionRefund:list', '退费管理']]) {
    const home = harness('index', ['education'], [permission])
    home.p.onLoad(); await home.p.applyLoginRole()
    assert.ok(home.p.data.quickActions.some(a => a.route === '/pages/admin-finance/admin-finance'))
    home.p.onUnload()
    const menu = harness('admin-finance', ['education'], [permission])
    await menu.p.onShow()
    assert.deepEqual(Array.from(menu.p.data.entries, e => e.title), [title])
    menu.p.open({ currentTarget: { dataset: { route: '/pages/admin-passwords/admin-passwords' } } })
    assert.equal(menu.navigations.length, 0)
    const entry = menu.p.data.entries[0]
    menu.app.globalData.permissions = []
    menu.p.open({ currentTarget: { dataset: { route: entry.route } } })
    assert.equal(menu.navigations.length, 0)
    menu.state.permissions = []
    await menu.p.onShow()
    assert.equal(menu.p.data.entries.length, 0)
  }
})

test('finance menu rejects parent and teacher workspaces and ignores expired login responses', async () => {
  for (const role of ['parent', 'teacher']) {
    const menu = harness('admin-finance', [role])
    await menu.p.onShow()
    assert.equal(menu.p.data.entries.length, 0)
    assert.ok(menu.p.data.error)
  }
  let finish
  const menu = harness('admin-finance', ['admin'], ['*:*:*'], o => {
    if (o.url === '/getInfo') return new Promise(resolve => { finish = resolve })
  })
  const pending = menu.p.onShow()
  menu.store.set('token', 'another-login')
  finish({ roles: ['admin'], permissions: ['*:*:*'] })
  await pending
  assert.equal(menu.p.data.entries.length, 0)
  menu.p.open({ currentTarget: { dataset: { route: '/pages/admin-tuition/admin-tuition' } } })
  assert.equal(menu.navigations.length, 0)
})

test('administrator home displays independent real attendance and weekly finance results', async () => {
  const h = harness('index', ['admin'], ['system:tuition:list'], o => {
    if (o.url.endsWith('/home-stats/attendance')) return { data: { completedCount: 2 } }
    if (o.url.endsWith('/home-stats/finance')) return { data: { income: '100.00', refund: '25.50' } }
  })
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole(); await Promise.resolve(); await Promise.resolve()
  assert.deepEqual(Array.from(h.p.data.stats, s => [s.label, s.value]), [['本讲消课人次','2'], ['本周收入','100.00'], ['本周退费','25.50']])
  h.p.onUnload()
})
test('home financial figures require permission and failed attendance does not look like zero', async () => {
  const h = harness('index', ['admin'], [], o => {
    if (o.url.endsWith('/home-stats/attendance')) return Promise.reject(new Error('offline'))
  })
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole(); await Promise.resolve(); await Promise.resolve()
  assert.deepEqual(Array.from(h.p.data.stats, s => s.value), ['—','—','—'])
  assert.equal(h.calls.some(o => o.url.endsWith('/home-stats/finance')), false)
  h.p.onUnload()
})

test('teacher home hides statistics and retains the class preview and feature links', async () => {
  const h = harness('index', ['teacher'], [], o => {
    if (o.url === '/miniapp/teacher/course/schedules') return { data: [
      { scheduleId: '1', classMode: '1', status: '0', courseClassName: '正常班课' },
      { scheduleId: '2', classMode: '1', status: '1', courseClassName: '停用班课' },
      { scheduleId: '3', classMode: '2', status: '0', courseClassName: '一对一' }
    ] }
    if (o.url === '/miniapp/teacher/course/single/transactions') return { data: [
      { enrollmentId: '10', enrollmentStatus: '0', canProcess: true },
      { enrollmentId: '11', enrollmentStatus: '2', canProcess: true, cancelRequestStatus: '1' }
    ] }
  })
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(h.p.data.stats.length, 0)
  assert.deepEqual(Array.from(h.p.data.schedule, row => row.name), ['正常班课'])
  const actions = h.p.data.quickActions
  assert.equal(actions.find(action => action.key === 'teacherCourses').badgeText, '1')
  assert.ok(actions.some(action => action.route === '/pages/teacher-students/teacher-students'))
  assert.ok(actions.some(action => action.route === '/pages/teacher-homework/teacher-homework'))
  assert.equal(h.calls.some(call => call.url.endsWith('/teacher/homework/list')), false)
  assert.equal(h.calls.find(call => call.url.endsWith('/course/schedules')).data.summary, true)
  assert.equal(h.calls.some(call => call.url.endsWith('/sign/list')), false)
  h.p.onUnload()
})

test('teacher home reports a failed class preview without showing statistics', async () => {
  const h = harness('index', ['teacher'], [], o => {
    if (o.url.endsWith('/course/schedules')) return { data: {} }
    if (o.url.endsWith('/single/transactions')) return { data: null }
  })
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(h.p.data.stats.length, 0)
  assert.equal(h.p.data.schedule.length, 0)
  assert.match(h.p.data.teacherDataMessage, /班级列表加载失败/)
  h.p.onUnload()
})

test('top-right role menu switches only assigned workspaces and remembers the choice', async () => {
  const h = harness('index', ['admin', 'education', 'teacher'])
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
  h.wx.showActionSheet = options => {
    assert.deepEqual(Array.from(options.itemList), ['管理员（当前）', '教务', '教师'])
    options.success({ tapIndex: 1 })
  }
  await h.p.openRoleMenu()
  assert.equal(h.p.data.currentRole, 'education')
  assert.equal(h.store.get('miniappWorkspace:41'), 'education')
  assert.equal(h.store.get('token'), 'original-token')
  assert.ok(h.p.data.quickActions.some(a => a.route === '/pages/admin-finance/admin-finance'))
  assert.equal(h.p.data.quickActions.some(a => a.route === '/pages/admin-transactions/admin-transactions'), false)
  await h.p.applyLoginRole(); assert.equal(h.p.data.currentRole, 'education')
  h.p.onUnload()
})
test('role menu is inert for a single role and ignores a choice from an expired session', async () => {
  const single = harness('index', ['education'])
  single.p.onLoad(); await single.p.applyLoginRole()
  single.wx.showActionSheet = () => assert.fail('single role must not open a menu')
  await single.p.openRoleMenu(); single.p.onUnload()
  const h = harness('index', ['admin', 'teacher'])
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
  let sheet
  h.wx.showActionSheet = options => { sheet = options }
  const pending = h.p.openRoleMenu()
  h.store.set('token', 'another-session')
  sheet.success({ tapIndex: 1 }); await pending
  assert.equal(h.p.data.currentRole, 'admin')
  assert.equal(h.store.has('miniappWorkspace:41'), false)
  h.p.onUnload()
})
test('role menu handles cancellation and rechecks roles revoked by the server', async () => {
  const h = harness('index', ['admin', 'teacher'])
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
  h.wx.showActionSheet = options => options.fail({ errMsg: 'showActionSheet:fail cancel' })
  await h.p.openRoleMenu(); assert.equal(h.p.data.currentRole, 'admin')
  h.wx.showActionSheet = options => { h.state.roles = ['admin']; options.success({ tapIndex: 1 }) }
  await h.p.openRoleMenu(); assert.equal(h.p.data.currentRole, 'admin')
  assert.deepEqual(Array.from(h.p.data.roles, r => r.key), ['admin'])
  h.p.onUnload()
})

test('student attendance badge rejects late responses after switching workspace with the same token', async () => {
  const finishes = []; let delayed = false
  const h = harness('index', ['admin', 'parent'], ['*:*:*'], o => {
    if (o.url === '/miniapp/attendance/pending-review-count') return delayed
      ? new Promise(resolve => { finishes.push(resolve) })
      : { data: {count:2,overdueCount:0,items:[]} }
  })
  h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole(); await Promise.resolve()
  assert.equal(h.p.data.quickActions.find(a => a.key === 'studentSignReview').badgeText, '2')
  delayed = true; const pending = h.p.loadSignReviewPending(); assert.equal(finishes.length, 1)
  await h.p.switchRole(click('parent')); finishes.forEach(finish => finish({ data: [{ scheduleId: '9', classDate: '2030-10-15', reviewStatus: '0' }] })); await pending
  assert.equal(h.store.get('token'), 'original-token')
  assert.equal(h.p.data.currentRole, 'parent')
  assert.equal(h.p.data.quickActions.some(a => a.key === 'studentSignReview'), false)
  h.p.onUnload()
})
test('each assigned role sees only its own workspace; education confirms tuition without coupon management', async () => {
  for (const role of ['parent', 'teacher', 'education', 'admin']) {
    const h = harness('index', [role]); h.p.onLoad(); await h.p.applyLoginRole()
    assert.deepEqual(Array.from(h.p.data.roles, r => r.key), [role]); assert.equal(h.p.data.currentRole, role)
    const routes = h.p.data.quickActions.map(a => a.route)
    if (['admin', 'education'].includes(role)) assert.equal(routes.includes('/pages/admin-course-price/admin-course-price'), false)
    if (role === 'education') {
      assert.ok(routes.includes('/pages/admin-finance/admin-finance'))
      assert.equal(routes.includes('/pages/admin-referral/admin-referral'), false)
      assert.equal(routes.includes('/pages/admin-transactions/admin-transactions'), false)
    }
    if (role === 'teacher') assert.ok(routes.includes('/pages/teacher-students/teacher-students'))
    assert.equal(routes.includes('/pages/admin-course-refunds/admin-course-refunds'), false)
    assert.equal(routes.includes('/pages/sign-review/sign-review'), ['admin', 'education'].includes(role))
    assert.equal(h.calls.some(o => o.url === '/miniapp/login'), false)
    h.p.onUnload()
  }
})
test('multi-role switching keeps the token, refuses an unassigned role and clears revoked workspaces', async () => {
  const h = harness('index', ['admin', 'education']); h.p.onLoad(); await h.p.applyLoginRole()
  await h.p.switchRole(click('education')); assert.equal(h.p.data.currentRole, 'education')
  assert.equal(h.store.get('token'), 'original-token'); assert.equal(h.calls.some(o => o.method === 'POST'), false)
  await h.p.switchRole(click('teacher')); assert.equal(h.p.data.currentRole, 'education')
  h.state.roles = ['parent']; await h.p.applyLoginRole()
  assert.equal(h.p.data.currentRole, 'parent'); assert.equal(h.p.data.roles.length, 1)
  assert.equal(h.p.data.quickActions.some(a => a.route.startsWith('/pages/admin-')), false)
  h.p.onUnload()
})
test('staff menu permissions are respected and a missing role never falls back to parent', async () => {
  const h = harness('index', ['education'], []); h.p.onLoad(); await h.p.applyLoginRole()
  // Attendance review is role-authorized, like the existing miniapp check-in review; finance still requires menu permissions.
  assert.deepEqual(Array.from(h.p.data.quickActions, a => a.route), ['/pages/sign-review/sign-review', '/pages/admin-schedule/admin-schedule', '/pages/admin-room-assign/admin-room-assign', '/pages/attendance-roster/attendance-roster', '/pages/admin-passwords/admin-passwords'])
  h.state.roles = []; await h.p.applyLoginRole()
  assert.equal(h.p.data.currentRole, ''); assert.equal(h.p.data.roles.length, 0)
  assert.equal(h.calls.some(o => o.url.startsWith('/miniapp/parent')), false)
  h.p.onUnload()
})
test('independent miniapp password login accepts an assigned education account and never stores a password', async () => {
  const h = harness('register', ['education'], ['system:tuition:list'], o => o.url === '/miniapp/auth/password-login' ? { token: 'account-token' } : undefined)
  h.p._unloaded = false; h.p.setData({ phone: '13900000044', phonePassword: '12341234', privacyAgreed: true })
  await h.p.handleAccountLogin()
  const login = h.calls.find(o => o.url === '/miniapp/auth/password-login')
  assert.deepEqual(login.data, { phone: '13900000044', password: '12341234' })
  assert.equal(h.store.get('token'), 'account-token'); assert.equal(h.p.data.phonePassword, '')
  assert.equal(JSON.stringify(Array.from(h.store)).includes('12341234'), false)
  assert.equal(h.calls.some(o => o.url === '/login'), false)
  assert.ok(h.navigations.includes('/pages/index/index'))
})
test('real-device login never probes or displays the simulated identity selector', async () => {
  const h = harness('register'); h.wx.getDeviceInfo = () => ({ platform: 'ios' })
  await h.p.loadLoginConfig('admin', {})
  assert.equal(h.p.data.developmentLoginEnabled, false)
  await h.p.loginWithWechat('mock', 'admin')
  assert.equal(h.calls.length, 0)
})
test('account without an assigned workspace cannot replace the current session', async () => {
  const h = harness('register', [], [], o => o.url === '/miniapp/auth/password-login' ? { token: 'unassigned' } : undefined)
  h.p._unloaded = false; h.p.setData({ phone: '13900000044', phonePassword: '12341234', privacyAgreed: true })
  await h.p.handleAccountLogin()
  assert.equal(h.store.get('token'), 'original-token'); assert.match(h.p.data.loginError, /角色/)
})
test('unified phone login never submits a chosen role and activates all server-assigned roles', async () => {
  const h = harness('register', ['teacher', 'education'], ['system:tuition:list'], o => {
    if (o.url === '/miniapp/auth/login') return { token: 'phone-token' }
  })
  h.p._unloaded = false; h.p.setData({ phoneLoginEnabled: true, phone: '13900000044', verificationCode: '123456', devRole: 'admin' })
  await h.p.handlePhoneCodeLogin()
  const login = h.calls.find(o => o.url === '/miniapp/auth/login')
  assert.deepEqual(login.data, { phone: '13900000044', code: '123456' })
  assert.equal(h.store.get('token'), 'phone-token')
  assert.deepEqual(Array.from(h.app.globalData.roles), ['teacher', 'education'])
  assert.equal(h.p.data.verificationCode, '')
  assert.equal(JSON.stringify(Array.from(h.store)).includes('123456'), false)
})
test('code cooldown blocks duplicate sends and switching phone clears the prior challenge display', async () => {
  const h = harness('register', ['parent'], [], o => o.url === '/miniapp/auth/code' ? { data: { resendAfter: 60, developmentCode: '678901' } } : undefined)
  h.p._unloaded = false; h.p.setData({ phoneLoginEnabled: true, developmentCodeMode: true, phone: '13900000044' })
  await h.p.sendCode(); await h.p.sendCode()
  assert.equal(h.calls.filter(o => o.url === '/miniapp/auth/code').length, 1)
  assert.equal(h.p.data.developmentCode, '678901')
  h.p.phoneInput({ detail: { value: '13800000010' } })
  assert.equal(h.p.data.developmentCode, ''); assert.equal(h.p.data.verificationCode, ''); assert.equal(h.p.data.cooldown, 0)
})
test('code rejection and an abandoned login never replace an active session', async () => {
  let complete
  const h = harness('register', ['parent'], [], o => o.url === '/miniapp/auth/login' ? new Promise(resolve => { complete = resolve }) : undefined)
  h.p._unloaded = false; h.p.setData({ phoneLoginEnabled: true, phone: '13900000044', verificationCode: '123456' })
  const work = h.p.handlePhoneCodeLogin(); h.store.set('token', 'another-session'); complete({ token: 'late-token' }); await work
  assert.equal(h.store.get('token'), 'another-session')
  assert.equal(h.calls.some(o => o.url === '/getInfo'), false)
})


test('phone login keeps the assigned-role action sheet and hides preview on real devices', async () => {
  const registerMarkup = fs.readFileSync(path.join(root, 'pages/register/register.wxml'), 'utf8')
  const homeMarkup = fs.readFileSync(path.join(root, 'pages/index/index.wxml'), 'utf8')
  assert.match(registerMarkup, /open-type="getPhoneNumber"/)
  assert.doesNotMatch(registerMarkup, /本地测试|选择测试账号|chooseDevRole|handleDevLogin/)
  assert.match(homeMarkup, /bindtap="openRoleMenu"/)
  assert.doesNotMatch(homeMarkup, /workspace-tabs|switchTestAccount|切换测试账号/)
  const h = harness('register', [], [], o => o.url === '/miniapp/dev/session' ? { data: { version: 'local' } } : undefined)
  h.wx.getDeviceInfo = () => ({ platform: 'ios' })
  h.store.delete('token'); h.p.onLoad()
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(h.p.data.developmentLoginEnabled, false)
  assert.equal(h.calls.some(o => o.url === '/miniapp/dev/session'), false)
  h.p.onUnload()
})


test('loopback preview automatically enters the existing account without a tap or WeChat authorization', async () => {
  const assigned = ['parent', 'teacher', 'education', 'admin']
  const h = harness('register', assigned, ['*:*:*'], o => {
    if (o.url === '/miniapp/dev/session') return { data: { version: 'local' } }
    if (o.url === '/miniapp/login') return { token: 'preview-token' }
  })
  h.wx.login = () => assert.fail('preview must not call WeChat login')
  await h.p.handleLocalPreview(); assert.equal(h.calls.length, 0)
  await h.p.loadLocalPreview(); assert.equal(h.p.data.localPreviewEnabled, true)
  assert.equal(h.store.get('token'), 'preview-token')
  assert.deepEqual(Array.from(h.store.get('roles')), assigned)
  assert.ok(h.navigations.includes('/pages/index/index'))
})
test('preview is unavailable on phones, remote backends, and backends without explicit development confirmation', async () => {
  for (const kind of ['phone', 'remote', 'disabled']) {
    const h = harness('register')
    if (kind === 'phone') h.wx.getDeviceInfo = () => ({ platform: 'ios' })
    if (kind === 'remote') h.app.globalData.baseUrl = 'https://test-admin.mingyuantostars.online/prod-api'
    await h.p.loadLocalPreview()
    assert.equal(h.p.data.localPreviewEnabled, false)
    await h.p.handleLocalPreview()
    assert.equal(h.calls.some(o => o.method === 'POST'), false)
    assert.equal(h.store.get('token'), 'original-token')
  }
})

test('published phone login ignores stored debugging overrides and cannot open backend settings', async () => {
  const h = harness('register')
  h.wx.getDeviceInfo = () => ({ platform: 'ios' })
  h.wx.getAccountInfoSync = () => ({ miniProgram: { envVersion: 'trial' } })
  h.app.globalData.baseUrl = 'https://test-admin.mingyuantostars.online/prod-api'
  h.store.set('backendOverride', 'http://127.0.0.1:8080')
  h.p.applyBackendOverride()
  assert.equal(h.app.globalData.baseUrl, 'https://test-admin.mingyuantostars.online/prod-api')
  assert.equal(h.p.isLocalPreviewEnvironment(), false)
  h.wx.showModal = () => assert.fail('published login must not expose backend settings')
  await h.p.openBackendSetting()
  await h.p.resolveBackend()
  assert.equal(h.calls.length, 0)
})


test('parent hides account and payment shortcuts, rejects stale taps and retains child creation and administrator transactions', async () => {
  const h = harness('index', ['parent']); h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
  const hidden = [{ title: '我的账户', route: '/pages/parent-account/parent-account' }, { title: '我的缴费', route: '/pages/tuition-list/tuition-list' }, { title: '退费记录', route: '/pages/tuition-refund/tuition-refund' }, { title: '我的收据', route: '/pages/tuition-receipt/tuition-receipt' }]
  for (const item of hidden) {
    assert.equal(h.p.data.quickActions.some(a => a.route === item.route), false)
    h.p.handleAction({ currentTarget: { dataset: item } })
  }
  assert.equal(h.navigations.length, 0)
  await h.p.loadAccountPending()
  assert.equal(h.calls.some(o => o.url === '/miniapp/parent/account/pending-count'), false)
  h.p.addChild(); assert.equal(h.navigations.at(-1), '/pages/parent-account/parent-account?create=1&returnHome=1')
  h.state.roles = ['admin']; await h.p.applyLoginRole()
  assert.ok(h.p.data.quickActions.some(a => a.route === '/pages/admin-students/admin-students'))
  assert.equal(h.p.data.quickActions.some(a => a.route === '/pages/admin-transactions/admin-transactions'), false)
  assert.ok(h.p.data.quickActions.some(a => a.route === '/pages/admin-finance/admin-finance'))
  h.p.onUnload()
})

test('every logged-in workspace hides native home without exposing guest browsing or clearing identity', () => {
  for (const role of ['parent', 'teacher', 'education', 'admin']) {
    const h = harness('index', [role])
    let hidden = 0, roleLoads = 0
    h.wx.hideHomeButton = () => { hidden++ }
    h.p.applyLoginRole = () => { roleLoads++ }
    h.p.onShow(); h.p.onShow()
    assert.equal(hidden, 2); assert.equal(roleLoads, 2)
    assert.equal(typeof h.p.browseCourses, 'undefined')
    assert.equal(h.navigations.length, 0)
    assert.equal(h.store.get('token'), 'original-token')
    assert.deepEqual(h.store.get('roles'), [role])
  }
  const markup = fs.readFileSync(path.join(root, 'pages/index/index.wxml'), 'utf8')
  assert.ok(!markup.includes('browseCourses')); assert.ok(!markup.includes('>浏览课程</button>'))
})

test('finance homepage badges count the current workspace and clear completed tasks', async () => {
  let count=4
  const h=harness('index',['admin','education'],['*:*:*'],o=>o.url==='/miniapp/finance/pending-count'?{data:{tuition:count,refund:0,total:count}}:undefined)
  h.p.onLoad();h.p._visible=true;await h.p.applyLoginRole();await Promise.resolve()
  assert.equal(h.p.data.quickActions.some(a=>a.key==='personalAccount'),false)
  assert.equal(h.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'4')
  assert.equal(h.calls.some(o=>o.url==='/system/eduTransaction/pending-count'),false)
  count=0;await h.p.loadFinancePending()
  assert.equal(h.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'')
  count=120;await h.p.loadFinancePending()
  assert.equal(h.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'99+')
  await h.p.switchRole(click('education'))
  assert.equal(h.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'99+')
  h.p.onUnload()
})
test('collection confirmation badge ignores a response after leaving the administrator workspace', async () => {
  const finishes=[];let delayed=false
  const h=harness('index',['admin','education'],['*:*:*'],o=>o.url==='/miniapp/finance/pending-count'?(delayed&&o.data.role==='admin'?new Promise(resolve=>{finishes.push(resolve)}):{data:{tuition:1,refund:0,total:1}}):undefined)
  h.p.onLoad();h.p._visible=true;await h.p.applyLoginRole();await Promise.resolve()
  delayed=true;const pending=h.p.loadFinancePending()
  await h.p.switchRole(click('education'));finishes.forEach(finish=>finish({data:{tuition:8,refund:0,total:8}}));await pending
  assert.equal(h.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'1')
  h.p.onUnload()
})

test('finance total and both submenu badges use the same role-specific counts and refresh after work completes',async()=>{
  for(const role of ['education','admin','business_admin']) {
    let counts={tuition:3,refund:2,total:5}
    const custom=o=>o.url==='/miniapp/finance/pending-count'?{data:counts}:undefined
    const home=harness('index',[role],['*:*:*'],custom);home.p.onLoad();home.p._visible=true;await home.p.applyLoginRole();await Promise.resolve()
    assert.equal(home.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'5')
    const menu=harness('admin-finance',[role],['*:*:*'],custom);await menu.p.onShow()
    assert.deepEqual(Array.from(menu.p.data.entries,item=>item.badgeText),['3','2'])
    assert.equal(menu.calls.find(o=>o.url==='/miniapp/finance/pending-count').data.role,role==='education'?'education':'admin')
    counts={tuition:0,refund:0,total:0};await menu.p.loadPending();await home.p.loadFinancePending()
    assert.deepEqual(Array.from(menu.p.data.entries,item=>item.badgeText),['','']);assert.equal(home.p.data.quickActions.find(a=>a.key==='tuitionFinance').badgeText,'')
    menu.p.onUnload();home.p.onUnload()
  }
})
test('finance submenu ignores late counts after leaving and provides retry on failures without blocking entry',async()=>{
  let finish,delay=false,fail=false
  const h=harness('admin-finance',['education'],['*:*:*'],o=>{
    if(o.url==='/miniapp/finance/pending-count')return fail?Promise.reject(new Error('offline')):delay?new Promise(resolve=>finish=resolve):{data:{tuition:120,refund:1,total:121}}
  });await h.p.onShow();assert.equal(h.p.data.entries[0].badgeText,'99+')
  fail=true;await h.p.loadPending();assert.ok(h.p.data.pendingError);assert.equal(h.p.data.entries.length,2)
  fail=false;delay=true;const pending=h.p.loadPending();h.p.onHide();finish({data:{tuition:8,refund:0,total:8}});await pending
  assert.equal(h.p.data.entries[0].badgeText,'');h.p.onUnload()
})

for (const assigned of [['admin', 'business_admin', 'education'], ['business_admin', 'education']]) {
  test(`business administrator uses one complete administrator workspace: ${assigned}`, async () => {
    const h = harness('index', assigned)
    h.p.onLoad(); h.p._visible = true; await h.p.applyLoginRole()
    assert.deepEqual(Array.from(h.p.data.roles, r => r.key), ['admin', 'education'])
    assert.equal(h.p.data.currentRole, 'admin')
    assert.ok(h.p.data.quickActions.some(a => a.route === '/pages/admin-finance/admin-finance'))
    h.p.onUnload()
  })
}

test('teacher roll call stays available without fetching an attendance badge', async () => {
  let badgeRequests=0
  const h=harness('index',['teacher'],['*:*:*'],request=>{
    if(request.url==='/miniapp/attendance/todos'||request.url==='/miniapp/attendance/pending-review-count')badgeRequests++
  })
  h.p.onLoad()
  h.p._visible=true
  await h.p.applyLoginRole()
  await h.p.loadSignReviewPending()
  const action=h.p.data.quickActions.find(item=>item.key==='teacherAttendance')
  assert.equal(action.route,'/pages/attendance-todos/attendance-todos')
  assert.equal(action.badgeText,undefined)
  assert.equal(badgeRequests,0)
  h.p.onUnload()
})

test('attendance reminder moves from education to business admin and disappears after final approval', async () => {
  let stage = 'PENDING_FIRST'
  const h = harness('index', ['education', 'business_admin'], ['*:*:*'], request => {
    if (request.url === '/miniapp/attendance/pending-review-count') {
      const expected = request.data.role === 'education' ? 'PENDING_FIRST' : 'PENDING_FINAL'
      return { data: { count: Number(stage === expected) } }
    }
  })
  h.p.onLoad()
  h.p._visible = true
  await h.p.applyLoginRole()
  await h.p.switchRole(click('education'))
  assert.equal(h.p.data.attendanceReviewCount, 1)
  h.p.openAttendanceReview()
  assert.match(h.navigations.at(-1), /attendance-todos/)
  stage = 'PENDING_FINAL'
  await h.p.loadSignReviewPending()
  assert.equal(h.p.data.attendanceReviewCount, 0)
  await h.p.switchRole(click('admin'))
  assert.equal(h.p.data.attendanceReviewCount, 1)
  h.p.openAttendanceReview()
  assert.match(h.navigations.at(-1), /attendance-todos/)
  stage = 'FINAL'
  await h.p.loadSignReviewPending()
  assert.equal(h.p.data.attendanceReviewCount, 0)
  h.p.onUnload()
})
