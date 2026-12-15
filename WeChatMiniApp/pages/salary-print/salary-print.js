const { request } = require('../../utils/request')
const access = require('../../utils/access')
const base = '/miniapp/admin/salary-print'
Page({
  data: { month: '', scope: 'teachers', rows: [], selected: [], loading: false, printing: false, error: '', allSelected: false },
  onLoad(options = {}) {
    const date = new Date(), month = date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0')
    this.setData({ scope: options.scope === 'staff' ? 'staff' : 'teachers', month: /^\d{4}-(0[1-9]|1[0-2])$/.test(options.month || '') ? options.month : month })
  },
  allowed() { return access.selected() === 'admin' && access.has('admin') && access.can('system:finance:list') && access.can('system:salaryRecord:list') },
  current(version) { return this._active && version === this._version && this._token === wx.getStorageSync('token') && this.allowed() },
  onShow() { this._active = true; this._token = wx.getStorageSync('token'); return this.load() },
  onHide() { this._active = false; this._version = (this._version || 0) + 1 },
  onUnload() { this.onHide(); this.clearFiles() },
  clearFiles() { const fs=wx.getFileSystemManager();for(const path of this._files||[])fs.unlink({filePath:path,fail(){}});this._files=[] },
  async load() {
    const version = this._version = (this._version || 0) + 1
    this.setData({ loading: true, error: '', rows: [], selected: [], allSelected: false })
    if (!this.allowed() || !this._token) { this.setData({ loading: false, error: '没有查看工资的权限' }); return }
    try {
      const r = await request({ url: base + '/rows', data: { salaryMonth: this.data.month, scope: this.data.scope } })
      if (!this.current(version)) return
      if (!Array.isArray(r.data)) throw new Error('工资数据不完整，请重试')
      this.setData({ rows: r.data.map(row => ({ ...row, id: String(row.id), totalText: Number(row.total).toFixed(2), checked: false })) })
    } catch (e) { if (this.current(version)) this.setData({ error: e.message || '加载失败，请重试' }) }
    finally { if (this.current(version)) this.setData({ loading: false }) }
  },
  monthChange(e) { if (this.data.printing || !/^\d{4}-(0[1-9]|1[0-2])$/.test(e.detail.value)) return; this.setData({ month: e.detail.value }); return this.load() },
  scopeChange(e) { const scope=e.currentTarget.dataset.scope;if(this.data.printing || !['teachers','staff'].includes(scope) || scope===this.data.scope)return;this.setData({scope});return this.load() },
  choose(e) {
    if (this.data.printing || this.data.loading) return
    const selected = e.detail.value.filter(id => this.data.rows.some(row => row.id === id))
    this.setData({ selected, rows: this.data.rows.map(row => ({ ...row, checked: selected.includes(row.id) })), allSelected: !!this.data.rows.length && selected.length === this.data.rows.length })
  },
  selectAll() { if (this.data.printing || this.data.loading) return; this.choose({ detail: { value: this.data.allSelected ? [] : this.data.rows.map(row => row.id) } }) },
  async print() {
    if (this.data.printing || this.data.loading || this.data.error || !this.data.selected.length || !this.current(this._version)) return
    const version = this._version, token = this._token
    const payload = { salaryMonth: this.data.month, scope: this.data.scope, ids: [...this.data.selected] }
    this.clearFiles()
    this.setData({ printing: true })
    try {
      const data = await new Promise((resolve, reject) => wx.request({
        url: getApp().globalData.baseUrl + base + '/file', method: 'POST', responseType: 'arraybuffer', timeout: 120000,
        header: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }, data: payload,
        success: res => { const bytes = new Uint8Array(res.data || []); if (res.statusCode !== 200 || String.fromCharCode(...bytes.slice(0, 5)) !== '%PDF-') reject(new Error('工资单生成失败，请刷新后重试')); else resolve(res.data) },
        fail: () => reject(new Error('工资单下载失败，请重试'))
      }))
      if (!this.current(version)) return
      const path = wx.env.USER_DATA_PATH + '/salary-' + payload.scope + '-' + payload.salaryMonth + '-' + Date.now() + '.pdf'
      const fs = wx.getFileSystemManager()
      await new Promise((resolve, reject) => fs.writeFile({ filePath: path, data, success: resolve, fail: () => reject(new Error('无法保存工资单')) }))
      if(!this.current(version)){fs.unlink({filePath:path,fail(){}});return}
      this._files=[path]
      await new Promise((resolve, reject) => wx.openDocument({ filePath: path, fileType: 'pdf', showMenu: true, success: resolve, fail: () => reject(new Error('无法打开工资单，请重试')) }))
    } catch (e) { if (this.current(version)) wx.showToast({ title: e.message || '打印失败', icon: 'none' }) }
    finally { this.setData({ printing: false }) }
  }
})
