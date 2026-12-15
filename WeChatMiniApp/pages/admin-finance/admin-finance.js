const { request } = require('../../utils/request')
const access = require('../../utils/access')
const { badges } = require('../../utils/finance-pending')

const entries = [
  { title: '收费管理', pendingKey:'tuition', description: '核价、收款与账单查询', icon: '收', tone: 'blue', route: '/pages/admin-tuition/admin-tuition', permission: 'system:tuition:list' },
  { title: '退费管理', pendingKey:'refund', description: '退费申请、确认与归档', icon: '退', tone: 'orange', route: '/pages/admin-course-refunds/admin-course-refunds', permission: 'system:tuitionRefund:list' }
]

Page({
  data: { loading: false, error: '', pendingError:'', entries: [] },
  async onShow() {
    this.stopPending()
    const version = this._version = (this._version || 0) + 1
    const token = this._token = wx.getStorageSync('token')
    this._active = true
    this.setData({ loading: true, error: '', pendingError:'', entries: [] })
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
      this.setData({ loading:false, entries: available, error: available.length ? '' : '当前账号没有财务管理权限' })
      this._role=access.selected()
      if(available.length) {
        await this.loadPending()
        if(current() && this._role===access.selected())this._pendingTimer=setInterval(()=>this.loadPending(),30000)
      }
    } catch (error) {
      if (current()) this.setData({ error: error.message || '权限核对失败，请重试', entries: [] })
    } finally {
      if (current()) this.setData({ loading: false })
    }
  },
  authorized() { return access.staff() && ['admin', 'education'].includes(access.selected()) },
  async loadPending() {
    if(!this._active || this._pendingBusy || this._token!==wx.getStorageSync('token') || this._role!==access.selected() || !this.authorized())return
    const version=this._pendingVersion=(this._pendingVersion||0)+1,role=this._role,token=this._token
    const current=()=>this._active && version===this._pendingVersion && role===access.selected() && token===wx.getStorageSync('token') && this.authorized()
    this._pendingBusy=true
    try {
      const r=await request({url:'/miniapp/finance/pending-count',data:{role},timeout:15000})
      if(!current())return
      const counts=badges(r.data)
      this.setData({pendingError:'',entries:this.data.entries.map(item=>({...item,badgeText:counts[item.pendingKey]}))})
    } catch(e) {
      if(current())this.setData({pendingError:'财务待办数量暂时无法加载',entries:this.data.entries.map(item=>({...item,badgeText:''}))})
    } finally {if(version===this._pendingVersion)this._pendingBusy=false}
  },
  stopPending(){clearInterval(this._pendingTimer);this._pendingTimer=null;this._pendingVersion=(this._pendingVersion||0)+1;this._pendingBusy=false},
  onPullDownRefresh(){return this.onShow().finally(()=>wx.stopPullDownRefresh())},
  open(e) {
    if (!this._active || this.data.loading || this._token !== wx.getStorageSync('token') || !this.authorized()) return
    const item = this.data.entries.find(entry => entry.route === e.currentTarget.dataset.route)
    if (item && access.can(item.permission)) wx.navigateTo({ url: item.route })
  },
  onHide() { this.stopPending();this._active = false; this._version = (this._version || 0) + 1 },
  onUnload() { this.onHide() }
})
