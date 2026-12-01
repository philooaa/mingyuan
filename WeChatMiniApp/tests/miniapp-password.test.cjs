const test = require('node:test')
const assert = require('node:assert/strict')
const vm = require('node:vm')
const fs = require('node:fs')
const path = require('node:path')
function load(file, options = {}) {
  let p; const calls = [], routes = [], modals = [], storage = options.session ? options.session.storage : new Map(), app = options.session ? options.session.app : { globalData: {} }
  const wx = { getStorageSync: k => storage.get(k), setStorageSync: (k,v) => storage.set(k,v), removeStorageSync: k => storage.delete(k),
    reLaunch: o => routes.push(o.url), showToast() {}, login: o => o.success({ code: 'wx-code' }),
    showModal: o => { modals.push(o); o.success({ confirm: !!options.confirm }) } }
  const request = async o => {
    calls.push(o); if (options.request) return options.request(o)
    if (o.url.includes('password-login') || o.url === '/miniapp/login') return { token: 'mini-token' }
    if (o.url === '/getInfo') return { user: { userId: 2 }, roles: ['parent'], permissions: [] }
    return { data: { passwordSet: options.passwordSet !== false, canSetPassword: options.canSet !== false, needsPasswordChange: options.needs !== false, rows: [], total: 0 } }
  }
  vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../pages/',file), 'utf8'), {
    Page: value => p = value, wx, getApp: () => app, console, clearInterval() {}, setInterval: () => 1,
    require: id => id.endsWith('/request') ? { request } : id.endsWith('/access') ? { options: roles => roles, staff: () => options.staff !== false, developmentBuild: () => false, developmentTool: () => false, select() {} } : {}
  })
  if (file.startsWith('account-password/') && !options.session && !options.noToken) storage.set('token', 'account-token')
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
  const h=load('account-password/account-password.js');h.p.onLoad();await new Promise(resolve=>setImmediate(resolve));h.calls.length=0;h.p.setData({oldPassword:'12341234',newPassword:'000012',confirmPassword:'000012'});await h.p.save()
  assert.equal(h.calls[0].url,'/miniapp/account/password');assert.equal(h.calls[0].data.newPassword,'000012');assert.equal(h.p.data.newPassword,'')
})
test('自助改密拒绝短密码、字母、不一致及原密码',async()=>{
  const h=load('account-password/account-password.js');h.p.onLoad();await new Promise(resolve=>setImmediate(resolve));h.calls.length=0
  for(const value of ['12345','abcdef','888888']){h.p.setData({oldPassword:'888888',newPassword:value,confirmPassword:value});await h.p.save()}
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

test('首次设置隐藏原密码并可用手机号会话保存，下次不再提醒',async()=>{
 const h=load('account-password/account-password.js',{passwordSet:false});h.p.onLoad();await new Promise(resolve=>setImmediate(resolve));
 assert.equal(h.p.data.passwordSet,false);assert.equal(h.p.data.canSetPassword,true);
 h.p.setData({newPassword:'000012',confirmPassword:'000012'});await h.p.save();
 assert.equal(h.calls.at(-1).method,'PUT');assert.equal(h.calls.at(-1).data.oldPassword,'');assert.equal(h.p.data.passwordSet,true);
 assert.equal(h.p.data.needsPasswordChange,false);
});
test('未完成手机号登录的会话在进入密码页面前返回登录',async()=>{
 const h=load('account-password/account-password.js',{passwordSet:false,canSet:false});h.p.onLoad();await new Promise(resolve=>setImmediate(resolve));
 h.p.setData({newPassword:'000012',confirmPassword:'000012'});await h.p.save();assert.equal(h.calls.filter(o=>o.method==='PUT').length,0);
 assert.equal(h.routes[0],'/pages/register/register?manualLogin=1&setupPassword=1');assert.equal(h.p.data.redirecting,true);
});
test('未设置密码的手机号登录提醒可跳过，再次登录仍提醒',async()=>{
 const h=load('register/register.js',{passwordSet:false});await login(h);await login(h);
 assert.equal(h.modals.length,2);assert.equal(h.modals[0].title,'请设置小程序密码');assert.equal(h.routes[0],'/pages/index/index');
});
test('状态加载或读取失败时不能提交密码',async()=>{
 const h=load('account-password/account-password.js',{request:async()=>{throw Error('offline')}});
 h.p.setData({newPassword:'000012',confirmPassword:'000012'});await h.p.save();assert.equal(h.calls.length,0);
 h.p.onLoad();await new Promise(resolve=>setImmediate(resolve));await h.p.save();assert.equal(h.calls.length,1);assert.equal(h.p.data.canSetPassword,false);
});
test('密码页面不再展示系统统一初始密码',()=>{
 const wxml=fs.readFileSync(path.join(__dirname,'../pages/account-password/account-password.wxml'),'utf8');
 assert.ok(!wxml.includes('12341234'));assert.match(wxml,/wx:if="{{passwordSet}}"/);
});

test('已有登录状态从密码页重新验证手机号，不会自动回首页或进入预览账号',async()=>{
 const h=load('register/register.js');h.storage.set('token','old-token');let autoLogins=0;
 h.p.isLocalPreviewEnvironment=()=>true;h.p.handleLocalPreview=async()=>{autoLogins++};
 await h.p.onLoad({manualLogin:'1',setupPassword:'1'});await new Promise(resolve=>setImmediate(resolve));
 assert.equal(h.routes.length,0);assert.equal(autoLogins,0);assert.equal(h.p.data.autoPreview,false);assert.equal(h.p.data.phoneVerificationRequired,true);
 assert.equal(h.storage.get('token'),'old-token');
});
test('未主动重新验证时保留已有登录跳转行为',async()=>{
 const h=load('register/register.js');h.storage.set('token','old-token');await h.p.onLoad();assert.equal(h.routes[0],'/pages/index/index');
});
test('旧的未验证预览会话仍能进入验证流程，避免停留在禁用的表单',async()=>{
 const h=load('register/register.js',{passwordSet:false,canSet:false,confirm:true});h.p.isLocalPreviewEnvironment=()=>true;h.p.setData({localPreviewEnabled:true});
 await h.p.handleLocalPreview();await h.p.handleLocalPreview();assert.equal(h.modals.length,2);
 assert.equal(h.modals[0].title,'请设置小程序密码');assert.ok(h.routes.every(url=>url==='/pages/register/register?manualLogin=1&setupPassword=1'));
});
test('手机号重新验证后可设置密码，再次用该密码登录不再提醒',async()=>{
 const session={storage:new Map([['token','old-token']]),app:{globalData:{}}};let configured=false;let password='';
 const api=async o=>{
  if(o.url==='/miniapp/auth/config')return {data:{phoneLoginEnabled:true,developmentCodeMode:true}};
  if(o.url==='/miniapp/dev/session')return {data:{version:'local'}};
  if(o.url==='/miniapp/auth/code')return {data:{developmentCode:'456789',resendAfter:60}};
  if(o.url==='/miniapp/auth/login'){assert.equal(o.data.code,'456789');return {token:'phone-verified-token'}};
  if(o.url==='/getInfo')return {user:{userId:2},roles:['parent']};
  if(o.url==='/miniapp/auth/password-login'){assert.equal(o.data.password,password);assert.equal(configured,true);return {token:'password-token'}};
  if(o.url==='/miniapp/account/password'){
   const token=o.header ? o.header.Authorization.slice(7) : session.storage.get('token');
   if(o.method==='PUT'){assert.equal(token,'phone-verified-token');assert.equal(o.data.oldPassword,'');configured=true;password=o.data.newPassword;return {code:200}};
   return {data:{passwordSet:configured,needsPasswordChange:!configured,canSetPassword:configured || token==='phone-verified-token'}};
  }
  throw Error('Unexpected request '+o.url);
 };
 const initial=load('account-password/account-password.js',{session,request:api});initial.p.onLoad();await new Promise(resolve=>setImmediate(resolve));assert.equal(initial.p.data.redirecting,true);
 const url=initial.routes[0];assert.ok(url.includes('manualLogin=1&setupPassword=1'));
 const register=load('register/register.js',{session,request:api,confirm:true});register.p.isLocalPreviewEnvironment=()=>true;
 await register.p.onLoad({manualLogin:'1',setupPassword:'1'});await new Promise(resolve=>setImmediate(resolve));assert.equal(register.routes.length,0);
 register.p.setData({privacyAgreed:true,phone:'13800000002'});await register.p.sendCode();assert.equal(register.p.data.developmentCode,'456789');
 register.p.setData({verificationCode:'456789'});await register.p.handlePhoneCodeLogin();assert.equal(register.modals[0].title,'请设置小程序密码');assert.ok(register.routes[0].startsWith('/pages/account-password/account-password?next='));
 const setup=load('account-password/account-password.js',{session,request:api});setup.p.onLoad();await new Promise(resolve=>setImmediate(resolve));assert.equal(setup.p.data.canSetPassword,true);
 setup.p.setData({newPassword:'000012',confirmPassword:'000012'});await setup.p.save();assert.equal(configured,true);
 const nextLogin=load('register/register.js',{session,request:api});nextLogin.p.setData({privacyAgreed:true,phone:'13800000002',phonePassword:'000012'});await nextLogin.p.handlePasswordLogin();assert.equal(nextLogin.modals.length,0);assert.equal(nextLogin.routes[0],'/pages/index/index');
});
test('重新验证手机号后继续返回原作业分享',async()=>{
 const h=load('account-password/account-password.js',{noToken:true});h.p.onLoad({next:encodeURIComponent('/pages/homework-share/homework-share')});assert.ok(h.routes[0].endsWith('&next=homework'));
});

test('未验证手机号的登录提醒直接进入验证页，不进入禁用的密码表单',async()=>{
 const h=load('register/register.js',{passwordSet:false,canSet:false,confirm:true});await login(h);
 assert.match(h.modals[0].content,/先验证本人手机号/);
 assert.equal(h.routes[0],'/pages/register/register?manualLogin=1&setupPassword=1');
 const shared=load('register/register.js',{passwordSet:false,canSet:false,confirm:true});shared.p._homeworkShare=true;await login(shared);
 assert.equal(shared.routes[0],'/pages/register/register?manualLogin=1&setupPassword=1&next=homework');
});
test('手机号已验证后提醒进入可操作的设置页面',async()=>{
 const h=load('register/register.js',{passwordSet:false,canSet:true,confirm:true});await login(h);
 assert.ok(h.routes[0].startsWith('/pages/account-password/account-password?next='));
});
test('验证前隐藏密码表单，验证后输入框可以输入',async()=>{
 const wxml=fs.readFileSync(path.join(__dirname,'../pages/account-password/account-password.wxml'),'utf8');
 assert.match(wxml,/<block wx:if="{{!loading && canSetPassword}}">/);
 const h=load('account-password/account-password.js',{passwordSet:false,canSet:true});h.p.onLoad();await new Promise(resolve=>setImmediate(resolve));
 for(const field of ['newPassword','confirmPassword']){
  const tag=wxml.match(new RegExp('<input[^>]*data-key="'+field+'"[^>]*>'))[0];
  const disabled=tag.match(/disabled="{{([^}]+)}}"/)[1];
  assert.equal(vm.runInNewContext(disabled,h.p.data),false);
  h.p.input({currentTarget:{dataset:{key:field}},detail:{value:'000012'}});assert.equal(h.p.data[field],'000012');
 }
 await h.p.save();assert.equal(h.p.data.passwordSet,true);
});

test('正常手机号登录后密码页只显示设置表单，不再提供重复登录按钮',async()=>{
 const h=load('account-password/account-password.js',{passwordSet:false,canSet:true});await h.p.onLoad();
 assert.equal(h.p.data.redirecting,false);assert.equal(h.routes.length,0);assert.equal(h.p.data.canSetPassword,true);
 const wxml=fs.readFileSync(path.join(__dirname,'../pages/account-password/account-password.wxml'),'utf8');
 assert.ok(!wxml.includes('手机号快捷登录'));assert.ok(!wxml.includes('bindtap="loginByPhone"'));
 h.p.input({currentTarget:{dataset:{key:'newPassword'}},detail:{value:'000012'}});h.p.input({currentTarget:{dataset:{key:'confirmPassword'}},detail:{value:'000012'}});
 await h.p.save();assert.equal(h.p.data.passwordSet,true);
});
test('未登录不能看到密码设置表单，也不发送账户请求',async()=>{
 const h=load('account-password/account-password.js',{noToken:true});await h.p.onLoad();
 assert.equal(h.p.data.redirecting,true);assert.equal(h.calls.length,0);assert.ok(h.routes[0].startsWith('/pages/register/register?manualLogin=1'));
});

test('本地模拟登录视为已验证，提醒后直接进入设置密码，无需验证码',async()=>{
 const h=load('register/register.js',{passwordSet:false,canSet:true,confirm:true});h.p.isLocalPreviewEnvironment=()=>true;h.p.setData({localPreviewEnabled:true});
 await h.p.handleLocalPreview();assert.equal(h.modals[0].title,'请设置小程序密码');
 assert.ok(h.routes[0].startsWith('/pages/account-password/account-password?next='));
 assert.equal(h.calls.some(o=>o.url==='/miniapp/auth/code'||o.url==='/miniapp/auth/login'),false);
});
