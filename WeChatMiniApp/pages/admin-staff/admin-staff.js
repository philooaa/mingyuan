const { request } = require('../../utils/request')
const access = require('../../utils/access')
const { cents, money, total } = require('../../utils/staff-salary')
const base = '/miniapp/admin/staff-salary'
Page({
  data: { payroll: false, month: '', keyword: '', loading: false, error: '', list: [], edit: null, saving: false, canEdit: false },
  onLoad(query = {}) {
    const date = new Date()
    const month = date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0')
    this.setData({ payroll: query.mode === 'salary', month })
    wx.setNavigationBarTitle({ title: query.mode === 'salary' ? '综合岗工资' : '综合岗管理' })
  },
  openSalaryPrint() { if(this.data.payroll && this.allowed())wx.navigateTo({url:'/pages/salary-print/salary-print?scope=staff&month='+encodeURIComponent(this.data.month)}) },
  allowed() {
    return access.selected() === 'admin' && access.has('admin') && (this.data.payroll
      ? access.can('system:finance:list') && access.can('system:salaryRecord:list') : access.can('system:salaryConfig:list'))
  },
  editable(row) {
    return this.allowed() && (this.data.payroll
      ? access.can('system:salaryRecord:edit') && (row.version != null || access.can('system:salaryRecord:add'))
      : String(row.status) === '0' && access.can('system:salaryConfig:edit') && (row.configVersion != null || access.can('system:salaryConfig:add')))
  },
  current(version) { return this._active && version === this._version && this._token === wx.getStorageSync('token') },
  async onShow() {
    this._active = true
    this._token = wx.getStorageSync('token')
    const version = this._version = (this._version || 0) + 1
    this.setData({ edit: null, list: [], loading: true, error: '' })
    if (!this._token) { this.setData({ loading: false }); wx.reLaunch({ url: '/pages/register/register' }); return }
    try {
      const info = await request({ url: '/getInfo' })
      if (!this.current(version)) return
      getApp().globalData.roles = info.roles || []
      getApp().globalData.permissions = info.permissions || []
      if (!this.allowed()) throw new Error('没有查看权限')
      await this.load()
    } catch (error) { if (this.current(version)) this.setData({ error: error.message || '加载失败', loading: false }) }
  },
  async load() {
    const version = this._version, sequence = this._sequence = (this._sequence || 0) + 1
    if (!this.current(version) || !this.allowed()) return
    this.setData({ loading: true, error: '', list: [] })
    try {
      const r = await request({ url: base + (this.data.payroll ? '/months' : '/people'), data: this.data.payroll ? { salaryMonth: this.data.month } : {} })
      if (!this.current(version) || sequence !== this._sequence) return
      if (!Array.isArray(r.data)) throw new Error('人员数据不完整，请刷新')
      this._all = r.data.map(row => ({ ...row, userId: String(row.userId),
        baseText: row.baseSalary == null ? '未设置' : money(cents(row.baseSalary)),
        commissionText: money(cents(row.commissionAmount || 0)), totalText: money(cents(row.totalAmount || 0)),
        saved: row.version != null, editable: this.editable(row) }))
      this.filter()
    } catch (error) { if (this.current(version) && sequence === this._sequence) this.setData({ error: error.message || '加载失败', list: [] }) }
    finally { if (this.current(version) && sequence === this._sequence) this.setData({ loading: false }) }
  },
  onPullDownRefresh() { return this.load().finally(() => wx.stopPullDownRefresh()) },
  onKeyword(e) { this.setData({ keyword: e.detail.value }); this.filter() },
  filter() {
    const key = this.data.keyword.trim()
    this.setData({ list: (this._all || []).filter(row => !key || [row.employeeName, row.userName, row.phonenumber].some(v => String(v || '').includes(key))) })
  },
  monthChange(e) {
    if (this._saving || !/^\d{4}-(0[1-9]|1[0-2])$/.test(e.detail.value)) return
    this.setData({ month: e.detail.value, edit: null }); return this.load()
  },
  openEdit(e) {
    if (this._saving || this.data.loading || this.data.error || !this.current(this._version) || !this.allowed()) return
    const row = (this._all || []).find(item => item.userId === String(e.currentTarget.dataset.id))
    if (!row) return
    this.setData({ edit: { ...row, input: this.data.payroll ? row.commissionText : row.baseSalary == null ? '' : row.baseText,
      month: this.data.month, total: row.totalText, error: '', editable: this.editable(row) } })
  },
  closeEdit() { if (!this._saving) this.setData({ edit: null }) },
  onInput(e) {
    if (!this.data.edit || this._saving) return
    const edit = { ...this.data.edit, input: e.detail.value, error: '' }
    try { edit.total = this.data.payroll ? total(edit.baseSalary, edit.input) : money(cents(edit.input)) }
    catch (_) { edit.total = '—' }
    this.setData({ edit })
  },
  async save() {
    const edit = this.data.edit, version = this._version
    if (!edit || this._saving || !this.current(version) || !this.editable(edit)) return
    let value
    try { value = money(cents(edit.input)); if (this.data.payroll) total(edit.baseSalary, value) }
    catch (error) { this.setData({ edit: { ...edit, error: error.message } }); return }
    this._saving = true; this.setData({ saving: true })
    const payroll = this.data.payroll
    try {
      await request({ url: base + (payroll ? '/months/' : '/config/') + edit.userId + (payroll ? '?salaryMonth=' + encodeURIComponent(edit.month) : ''), method: 'PUT',
        data: payroll ? { commissionAmount: value, expectedVersion: edit.version == null ? null : edit.version, configVersion: edit.configVersion == null ? null : edit.configVersion }
          : { baseSalary: value, expectedVersion: edit.configVersion == null ? null : edit.configVersion } })
      if (!this.current(version)) return
      this.setData({ edit: null }); wx.showToast({ title: '已保存', icon: 'success' }); await this.load()
    } catch (error) {
      if (this.current(version)) { this.setData({ edit: null }); await this.load(); wx.showToast({ title: error.message || '保存结果需刷新核对', icon: 'none' }) }
    } finally { this._saving = false; this.setData({ saving: false }) }
  },
  onHide() { this._active = false; this._version = (this._version || 0) + 1; this.setData({ edit: null }) },
  onUnload() { this.onHide() },
  noop() {}
})
