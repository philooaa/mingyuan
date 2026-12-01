const { request } = require('../../utils/request')
Page({
  data: { oldPassword: '', newPassword: '', confirmPassword: '', saving: false, error: '', needsPasswordChange: false, passwordSet: false, canSetPassword: false, loading: true, redirecting: false },
  onLoad(options = {}) {
    this._active = true
    const next = options.next ? decodeURIComponent(options.next) : ''
    this._next = ['/pages/index/index', '/pages/homework-share/homework-share'].includes(next) ? next : ''
    const token = wx.getStorageSync('token')
    if (!token) return this.redirectToLogin()
    return request({ url: '/miniapp/account/password' }).then(r => {
      if (!this._active || wx.getStorageSync('token') !== token) return
      if (!r.data.canSetPassword) return this.redirectToLogin()
      this.setData({ needsPasswordChange: !!r.data.needsPasswordChange, passwordSet: !!r.data.passwordSet, canSetPassword: true, loading: false })
    }).catch(e => { if (this._active) this.setData({ loading: false, canSetPassword: false, error: e.message || '读取失败，请稍后重试' }) })
  },
  onUnload() { this._active = false; this.data.oldPassword = this.data.newPassword = this.data.confirmPassword = '' },
  input(e) {
    const key = e.currentTarget.dataset.key
    if (!this.data.saving && ['oldPassword', 'newPassword', 'confirmPassword'].includes(key)) this.setData({ [key]: e.detail.value })
  },
  async save() {
    if (this.data.saving || this.data.loading) return
    if (!this.data.canSetPassword) return this.setData({ error: '请先通过手机号快捷登录，再设置密码' })
    const { oldPassword, newPassword, confirmPassword } = this.data
    if (this.data.passwordSet && !oldPassword) return this.setData({ error: '请填写原小程序密码' })
    if (!/^[0-9]{6,72}$/.test(newPassword)) return this.setData({ error: '新密码须为6位及以上数字，最长72位' })
    if (newPassword !== confirmPassword) return this.setData({ error: '两次输入的新密码不一致' })
    if (this.data.passwordSet && newPassword === oldPassword) return this.setData({ error: '新密码不能与原密码相同' })
    this.setData({ saving: true, error: '' })
    try {
      await request({ url: '/miniapp/account/password', method: 'PUT', data: { oldPassword, newPassword } })
      if (!this._active) return
      this.setData({ oldPassword: '', newPassword: '', confirmPassword: '', needsPasswordChange: false, passwordSet: true, canSetPassword: true, loading: false })
      wx.showToast({ title: '小程序密码已保存', icon: 'success' })
      if (this._next) wx.reLaunch({ url: this._next })
    } catch (e) { if (this._active) this.setData({ error: e.message || '修改失败，请重试' }) }
    finally { if (this._active) this.setData({ saving: false }) }
  },
  redirectToLogin() {
    if (this.data.redirecting) return
    this.setData({ redirecting: true, loading: false })
    wx.reLaunch({ url: '/pages/register/register?manualLogin=1&setupPassword=1' + (this._next === '/pages/homework-share/homework-share' ? '&next=homework' : '') })
  },
  later() { if (!this.data.saving) wx.reLaunch({ url: this._next || '/pages/index/index' }) }
})
