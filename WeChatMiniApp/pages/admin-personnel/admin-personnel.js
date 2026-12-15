const { request } = require('../../utils/request')
const access = require('../../utils/access')
const entries = [
  { title: '教师管理', icon: '师', tone: 'blue', route: '/pages/admin-teachers/admin-teachers' },
  { title: '综合岗管理', icon: '综', tone: 'orange', route: '/pages/admin-staff/admin-staff' }
]
Page({
  data: { loading: false, error: '', entries: [] },
  authorized() { return access.selected() === 'admin' && access.has('admin') && access.can('system:salaryConfig:list') },
  async onShow() {
    const version = this._version = (this._version || 0) + 1
    const token = this._token = wx.getStorageSync('token')
    this._active = true
    this.setData({ loading: true, error: '', entries: [] })
    if (!token) { this.setData({ loading: false }); wx.reLaunch({ url: '/pages/register/register' }); return }
    const current = () => this._active && version === this._version && wx.getStorageSync('token') === token
    try {
      const info = await request({ url: '/getInfo' })
      if (!current()) return
      getApp().globalData.roles = info.roles || []
      getApp().globalData.permissions = info.permissions || []
      if (!this.authorized()) throw new Error('没有人员管理权限')
      this.setData({ entries })
    } catch (error) { if (current()) this.setData({ error: error.message || '加载失败，请重试' }) }
    finally { if (current()) this.setData({ loading: false }) }
  },
  open(e) {
    if (!this._active || this.data.loading || this._token !== wx.getStorageSync('token') || !this.authorized()) return
    const item = this.data.entries.find(entry => entry.route === e.currentTarget.dataset.route)
    if (item) wx.navigateTo({ url: item.route })
  },
  onHide() { this._active = false; this._version = (this._version || 0) + 1 },
  onUnload() { this.onHide() }
})
