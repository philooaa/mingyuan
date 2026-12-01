const { request } = require('../../utils/request')
const access = require('../../utils/access')
Page({
  data: { keyword: '', users: [], total: 0, pageNum: 1, loading: false, error: '', editing: null, newPassword: '', confirmPassword: '', saving: false, formError: '' },
  onLoad() { this._active = true; if (!access.staff()) { wx.showToast({ title: '仅教务或管理员可操作', icon: 'none' }); return }; this.load(false) },
  onUnload() { this._active = false; this.data.newPassword = this.data.confirmPassword = '' },
  onReachBottom() { if (this.data.users.length < this.data.total) this.load(true) },
  input(e) { const key = e.currentTarget.dataset.key; if (!this.data.saving && ['keyword', 'newPassword', 'confirmPassword'].includes(key)) this.setData({ [key]: e.detail.value }) },
  search() { this.load(false) },
  async load(append) {
    if (!access.staff() || (append && this.data.loading)) return
    const generation = this._generation = (this._generation || 0) + 1, pageNum = append ? this.data.pageNum + 1 : 1
    this.setData({ loading: true, error: '' })
    try {
      const r = await request({ url: '/miniapp/admin/password-users', data: { keyword: this.data.keyword.trim(), pageNum, pageSize: 20 } })
      if (!this._active || generation !== this._generation) return
      this.setData({ users: (append ? this.data.users : []).concat(r.data.rows || []), total: r.data.total || 0, pageNum })
    } catch (e) { if (this._active && generation === this._generation) this.setData({ error: e.message || '加载失败' }) }
    finally { if (this._active && generation === this._generation) this.setData({ loading: false }) }
  },
  edit(e) { if(!access.staff()||!this._active||this.data.saving)return;const user = this.data.users.find(u => String(u.userId) === String(e.currentTarget.dataset.id)); if (user) this.setData({ editing: user, newPassword: '', confirmPassword: '', formError: '' }) },
  close() { if (!this.data.saving) this.setData({ editing: null, newPassword: '', confirmPassword: '', formError: '' }) },
  noop() {},
  async save() {
    if (!access.staff() || !this._active || this.data.saving || !this.data.editing) return
    const { newPassword, confirmPassword, editing } = this.data
    if (!/^[0-9]{6,72}$/.test(newPassword)) return this.setData({ formError: '密码须为6位及以上数字，最长72位' })
    if (newPassword !== confirmPassword) return this.setData({ formError: '两次输入的密码不一致' })
    this.setData({ saving: true, formError: '' })
    try {
      await request({ url: '/miniapp/admin/password-users/' + editing.userId, method: 'PUT', data: { newPassword } })
      if (!this._active) return
      this.setData({ editing: null, newPassword: '', confirmPassword: '' }); wx.showToast({ title: '小程序密码已修改', icon: 'success' })
    } catch (e) { if (this._active) this.setData({ formError: e.message || '修改失败' }) }
    finally { if (this._active) this.setData({ saving: false }) }
  }
})
