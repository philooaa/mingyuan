const { request } = require('../../utils/request')
Page({
  data: { oldPassword: '', newPassword: '', confirmPassword: '', saving: false, error: '', needsPasswordChange: false },
  onLoad(options = {}) {
    this._active = true
    const next = options.next ? decodeURIComponent(options.next) : ''
    this._next = ['/pages/index/index', '/pages/homework-share/homework-share'].includes(next) ? next : ''
    request({ url: '/miniapp/account/password' }).then(r => { if (this._active) this.setData({ needsPasswordChange: r.data.needsPasswordChange }) })
      .catch(e => { if (this._active) this.setData({ error: e.message || '读取失败，请稍后重试' }) })
  },
  onUnload() { this._active = false; this.data.oldPassword = this.data.newPassword = this.data.confirmPassword = '' },
  input(e) {
    const key = e.currentTarget.dataset.key
    if (!this.data.saving && ['oldPassword', 'newPassword', 'confirmPassword'].includes(key)) this.setData({ [key]: e.detail.value })
  },
  async save() {
    if (this.data.saving) return
    const { oldPassword, newPassword, confirmPassword } = this.data
    if (!oldPassword) return this.setData({ error: '请填写原小程序密码' })
    if (!/^[0-9]{6,72}$/.test(newPassword)) return this.setData({ error: '新密码须为6位及以上数字，最长72位' })
    if (newPassword !== confirmPassword) return this.setData({ error: '两次输入的新密码不一致' })
    if (newPassword === oldPassword || newPassword === '12341234') return this.setData({ error: '新密码不能与原密码或初始密码相同' })
    this.setData({ saving: true, error: '' })
    try {
      await request({ url: '/miniapp/account/password', method: 'PUT', data: { oldPassword, newPassword } })
      if (!this._active) return
      this.setData({ oldPassword: '', newPassword: '', confirmPassword: '', needsPasswordChange: false })
      wx.showToast({ title: '小程序密码已修改', icon: 'success' })
      if (this._next) wx.reLaunch({ url: this._next })
    } catch (e) { if (this._active) this.setData({ error: e.message || '修改失败，请重试' }) }
    finally { if (this._active) this.setData({ saving: false }) }
  },
  later() { if (!this.data.saving) wx.reLaunch({ url: this._next || '/pages/index/index' }) }
})
