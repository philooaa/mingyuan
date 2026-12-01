const test = require('node:test')
const assert = require('node:assert/strict')
const vm = require('node:vm')
const fs = require('node:fs')
const path = require('node:path')
function load(file, options = {}) {
  let p; const calls = [], routes = [], modals = [], storage = new Map(), app = { globalData: {} }
  const wx = { getStorageSync: k => storage.get(k), setStorageSync: (k,v) => storage.set(k,v), removeStorageSync: k => storage.delete(k),
    reLaunch: o => routes.push(o.url), showToast() {}, login: o => o.success({ code: 'wx-code' }),
    showModal: o => { modals.push(o); o.success({ confirm: !!options.confirm }) } }
  const request = async o => {
    calls.push(o); if (options.request) return options.request(o)
    if (o.url.includes('password-login') || o.url === '/miniapp/login') return { token: 'mini-token' }
    if (o.url === '/getInfo') return { user: { userId: 2 }, roles: ['parent'], permissions: [] }
    return { data: { needsPasswordChange: options.needs !== false, rows: [], total: 0 } }
  }
  vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../pages/',file), 'utf8'), {
    Page: value => p = value, wx, getApp: () => app, console,
    require: id => id.endsWith('/request') ? { request } : id.endsWith('/access') ? { options: roles => roles, staff: () => options.staff !== false } : {}
  })
  p.data = structuredClone(p.data); p.setData = o => Object.assign(p.data,o); p._active = true
  return { p, calls, routes, modals, storage, app }
}
async function login(h) { h.p.setData({ phone:'13800000002', phonePassword:'12341234', privacyAgreed:true }); await h.p.handlePasswordLogin() }
test('手机号密码登录使用独立接口，每次登录均提示，取消后可继续', async () => {
  const h=load('register/register.js'); await login(h); assert.equal(h.calls[0].url,'/miniapp/auth/password-login');assert.equal(h.modals.length,1)
  assert.equal(h.storage.get('token'),'mini-token');assert.equal(h.routes[0],'/pages/index/index')
  await login(h);assert.equal(h.modals.length,2);assert.ok(h.calls.every(o=>o.url!=='/login'))
})
test('本人已改密不再提示，确认修改时保留作业分享返回地址', async () => {
  const h=load('register/register.js',{needs:false});await login(h);assert.equal(h.modals.length,0)
  const shared=load('register/register.js',{confirm:true});shared.p._homeworkShare=true;await login(shared)
  assert.ok(shared.routes[0].startsWith('/pages/account-password/account-password?next='));assert.ok(decodeURIComponent(shared.routes[0]).includes('/pages/homework-share/homework-share'))
})
test('手机号快捷登录同样弹出本人改密提醒',async()=>{
  const h=load('register/register.js');h.p.setData({privacyAgreed:true});await h.p.loginWithWechat('verified-phone-code');assert.equal(h.modals.length,1)
})
test('切换方式清除密码，不同意隐私或输入无效时不提交',async()=>{
  const h=load('register/register.js');h.p.setData({phonePassword:'12341234'});h.p.switchLoginMode({currentTarget:{dataset:{mode:'quick'}}});assert.equal(h.p.data.phonePassword,'')
  await h.p.handlePasswordLogin();assert.equal(h.calls.length,0)
  h.p.setData({privacyAgreed:true,phone:'13800000002',phonePassword:'abc123'});await h.p.handlePasswordLogin();assert.equal(h.calls.length,0)
})
test('密码或身份核验失败时不替换已有账号',async()=>{
  const h=load('register/register.js',{request: async()=>{throw Error('invalid')}});h.storage.set('token','old-token');await login(h)
  assert.equal(h.storage.get('token'),'old-token');assert.equal(h.modals.length,0);assert.equal(h.p.data.phonePassword,'')
})
test('登录期间若切换账号，迟到结果不能覆盖新会话',async()=>{
  let h;h=load('register/register.js',{request:async o=>{if(o.url.endsWith('password-login')){h.storage.set('token','another-token');return {token:'late-token'}};throw Error('unexpected')}})
  await login(h);assert.equal(h.storage.get('token'),'another-token');assert.equal(h.routes.length,0)
})
test('自助改密保留前导零，只调用小程序改密接口',async()=>{
  const h=load('account-password/account-password.js');h.p.setData({oldPassword:'12341234',newPassword:'000012',confirmPassword:'000012'});await h.p.save()
  assert.equal(h.calls[0].url,'/miniapp/account/password');assert.equal(h.calls[0].data.newPassword,'000012');assert.equal(h.p.data.newPassword,'')
})
test('自助改密拒绝短密码、字母、不一致及初始密码',async()=>{
  const h=load('account-password/account-password.js')
  for(const value of ['12345','abcdef','12341234']){h.p.setData({oldPassword:'888888',newPassword:value,confirmPassword:value});await h.p.save()}
  h.p.setData({oldPassword:'888888',newPassword:'123456',confirmPassword:'654321'});await h.p.save();assert.equal(h.calls.length,0)
})
test('教务管理改密仅写小程序接口，防止重复提交',async()=>{
  const h=load('admin-passwords/admin-passwords.js');h.p.setData({editing:{userId:'8'},newPassword:'654321',confirmPassword:'654321'});await h.p.save()
  assert.equal(h.calls[0].url,'/miniapp/admin/password-users/8');assert.deepEqual(JSON.parse(JSON.stringify(h.calls[0].data)),{newPassword:'654321'})
  assert.equal(h.p.data.editing,null);assert.equal(h.p.data.newPassword,'')
})

test('老师和家长不能打开他人密码编辑或提交管理改密',async()=>{
  const h=load('admin-passwords/admin-passwords.js',{staff:false});h.p.setData({users:[{userId:'8'}]})
  h.p.edit({currentTarget:{dataset:{id:'8'}}});assert.equal(h.p.data.editing,null)
  h.p.setData({editing:{userId:'8'},newPassword:'654321',confirmPassword:'654321'});await h.p.save();assert.equal(h.calls.length,0)
})
