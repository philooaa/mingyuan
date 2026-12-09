const { request } = require('../../utils/request')
const access = require('../../utils/access')

const entries = [
  { title: '收费管理', description: '核价、收款与账单查询', icon: '收', tone: 'blue', route: '/pages/admin-tuition/admin-tuition', permission: 'system:tuition:list' },
  { title: '退费管理', description: '退费申请、确认与归档', icon: '退', tone: 'orange', route: '/pages/admin-course-refunds/admin-course-refunds', permission: 'system:tuitionRefund:list' }
]

Page({
  data: { loading: false, error: '', entries: [] },
  async onShow() {
    const version = this._version = (this._version || 0) + 1
    const token = this._token = wx.getStorageSync('token')
    this._active = true
    this.setData({ loading: true, error: '', entries: [] })
    if (!token) {
      this.setData({ loading: false })
      wx.reLaunch({ url: '/pages/register/register' })
      return
    }
    const current = () => this._active && version === this._version && wx.getStorageSync('token') === token
    try {
      const info = await request({ url: '/getInfo' })
      if (!current()) return
      getApp().globalData.roles = info.roles || []
      getApp().globalData.permissions = info.permissions || []
      if (!this.authorized()) throw new Error('仅授权管理员或教务可查看财务')
      const available = entries.filter(item => access.can(item.permission))
      this.setData({ entries: available, error: available.length ? '' : '当前账号没有财务管理权限' })
    } catch (error) {
      if (current()) this.setData({ error: error.message || '权限核对失败，请重试', entries: [] })
    } finally {
      if (current()) this.setData({ loading: false })
    }
  },
  authorized() { return access.staff() && ['admin', 'education'].includes(access.selected()) },
  open(e) {
    if (!this._active || this.data.loading || this._token !== wx.getStorageSync('token') || !this.authorized()) return
    const item = this.data.entries.find(entry => entry.route === e.currentTarget.dataset.route)
    if (item && access.can(item.permission)) wx.navigateTo({ url: item.route })
  },
  onHide() { this._active = false; this._version = (this._version || 0) + 1 },
  onUnload() { this.onHide() }
})
