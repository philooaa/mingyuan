const customCalendar = require('../../utils/course-calendar')
const childContext = require('../../utils/child-context')
const { request } = require('../../utils/request')
const paymentProgress = require('../../utils/course-payment-progress')

// 日循环模式的一轮天数与上课天数，与后端 ScheduleCalendar 及 utils/course-calendar.js 保持一致
const DAILY_CYCLES = { DAILY: [1, 1], DAILY_5_1: [6, 5], DAILY_6_1: [7, 6], DAILY_5_2: [7, 5], DAILY_4_1: [5, 4] }

// 报名缴费三个阶段，与右上角状态标签一一对应；unpaid 仅用于一对一单次课
const PAY_STAGE_TEXT = { pendingPrice: '待核价', pendingPay: '待缴费', paid: '已支付', closed: '已关闭', unpaid: '未支付' }

// 金额展示：教务核价后才有值，核价前保持空白
function amountText(value) {
  if (value === null || value === undefined || value === '') return ''
  const number = Number(value)
  return Number.isFinite(number) ? `¥${number.toFixed(2)}` : ''
}

// 核价后家长要能直接看到原价、优惠和实际应缴；购物车里的课程标注为整单金额
function buildAmountView(item, stage, single) {
  const payable = amountText(item.billPayableAmount)
  const show = !single && !!payable && (stage === 'pendingPay' || stage === 'paid')
  if (!show) return { show: false }
  const original = amountText(item.billOriginalAmount)
  const discountValue = Number(item.billDiscountAmount)
  const isOrder = String(item.billIsOrder) === '1'
  return {
    show: true,
    isOrder,
    originalText: original,
    discountText: discountValue > 0 ? `-${amountText(discountValue)}` : '无',
    hasDiscount: discountValue > 0,
    payableText: payable,
    payableLabel: isOrder ? '整单应缴' : '实际应缴'
  }
}

Page(childContext.page({
  data: {
    advisorWechat: 'myedu666888',
    advisorQrImage: '/images/course-advisor-wechat.png',
    accountId:'',
    loading: false,
    loadError: '',
    loadSucceeded: false,
    teacherMode: false,
    cancelingId: '',
    timetable: [],
    groupedTimetable: [],
    timetableCount: 0,
    showEmpty: false
  },

  onLoad(options={}) {
    this.accountId=options.accountId?String(options.accountId):'';this.setData({accountId:this.accountId})
    this._unloaded = false
    if (this.redirectTeacher()) return
    this.loadTimetable()
  },

  onShow() {
    if (this.redirectTeacher()) return
    this.selectComponent?.('#parentMakeup')?.refresh()
    if (this._hasShown || this._scheduleDirty || this._loadedToken !== wx.getStorageSync('token')) {
      this._scheduleDirty = false
      this.setData({ timetable: [], groupedTimetable: [], timetableCount: 0 })
      this.loadTimetable()
    }
    this._hasShown = true
  },

  redirectTeacher() {
    const roles = wx.getStorageSync('roles') || []
    const teacherMode = roles.includes('teacher') && !roles.includes('admin')
    this.setData({teacherMode})
    if (!teacherMode) return false
    this._loadVersion = (this._loadVersion || 0) + 1
    this.setData({timetable:[],groupedTimetable:[],timetableCount:0,loadSucceeded:false,loading:false})
    if (!this._redirecting) {
      this._redirecting = true
      wx.redirectTo({url:'/pages/teacher-single-transactions/teacher-single-transactions',
        fail:()=>{if (!this._unloaded) this._redirecting=false}})
    }
    return true
  },

  copyAdvisorWechat() {
    if (this._unloaded || this.data.teacherMode) return
    wx.setClipboardData({ data: this.data.advisorWechat,
      success: () => wx.showToast({ title: '微信号已复制', icon: 'success' }),
      fail: () => wx.showToast({ title: '复制失败，请长按微信号复制', icon: 'none' }) })
  },

  previewAdvisorQr() {
    if (this._unloaded || this.data.teacherMode) return
    wx.previewImage({ current: this.data.advisorQrImage, urls: [this.data.advisorQrImage] })
  },

  onUnload() { this._unloaded = true; this._loadVersion = (this._loadVersion || 0) + 1 },

  onPullDownRefresh() {
    this.selectComponent?.('#parentMakeup')?.refresh()
    this.loadTimetable().finally(() => wx.stopPullDownRefresh())
  },

  retryLoad() {
    if (!this.data.loading) return this.loadTimetable()
  },

  async loadTimetable() {
    if (this.redirectTeacher()) return
    const version = this._loadVersion = (this._loadVersion || 0) + 1
    const token = wx.getStorageSync('token')
    const current = () => !this._unloaded && version === this._loadVersion && wx.getStorageSync('token') === token
    this._loadedToken = token
    this.setData({ loading: true, loadError: '', loadSucceeded: false, timetable: [], groupedTimetable: [],
      timetableCount: 0, showEmpty: false })
    try {
      const res = await request({ url: '/miniapp/parent/timetable', ...(this.accountId?{data:{accountId:this.accountId}}:{}), timeout: 15000 })
      if (!current()) return
      const timetable = this.decorateTimetable(res.data || [])
      this.setData({
        loadSucceeded: true,
        timetable,
        groupedTimetable: this.groupByPeriod(timetable),
        timetableCount: timetable.length,
        showEmpty: timetable.length === 0
      })
    } catch (error) {
      if (current()) {
        let message = '课表暂时无法加载，请稍后重试。'
        if (error.network) message = '网络连接失败，请检查网络后重试。'
        if (Number(error.code) === 403) message = '暂时没有查看课表的权限，请联系管理员。'
        this.setData({ loadError: message, loadSucceeded: false, showEmpty: false })
      }
    } finally {
      if (current()) this.setData({ loading: false })
    }
  },

  decorateTimetable(list) {
    return list.map((item) => {
      const hasDates = item.startDate || item.endDate
      const next = this.computeNextClass(item)
      const single = !!item.classDate
      const adjustment = next && (item.adjustments || []).find(row => row.startTime && this.parseDate(row.adjustedDate)
        && this.fmtDate(this.parseDate(row.adjustedDate)) === next.date)
      // 一对一单次课按课包结算，不参与核价三阶段
      const stage = single ? (this.isPaid(item.payStatus) ? 'paid' : 'unpaid') : this.payStageOf(item)
      // 一车一单：购物车订单里还有几门在学的课程，取消任意一门会连带取消整单
      const cartOrderItemCount = single ? 0 : (Number(item.orderItemCount) || 0)
      return {
        ...item,
        cancelRequestPending: single && String(item.cancelRequestStatus) === '1',
        viewKey: String(item.enrollmentId || item.scheduleId),
        timeText: this.buildTimeText(adjustment || item),
        placeText: item.lessonLocation || item.classroomName || '',
        subjectTag: this.joinText([item.gradeName, item.subjectName]),
        payStage: stage,
        payText: PAY_STAGE_TEXT[stage] || '待缴费',
        // 待核价可以取消；待缴费、已支付都不再提供取消入口。一对一单次课仍走老师的取消申请流程。
        canCancel: single ? true : stage === 'pendingPrice',
        cartOrderItemCount,
        cartOrderMulti: cartOrderItemCount > 1,
        tuitionView: paymentProgress.describe(item.tuitionProgress),
        amountView: buildAmountView(item, stage, single),
        nextClassDate: next ? next.date : '',
        nextClassWeekday: next ? next.weekday : '',
        nextClassEnded: hasDates && !next,   // 有日期才可能"已结课"，否则是"待配置"
        nextClassConfigured: hasDates
      }
    })
  },

  // 三个阶段：待核价（价格未确认）/ 待缴费（已核价未收款）/ 已支付
  payStageOf(item) {
    if (this.isPaid(item.payStatus) || this.isPaid(item.orderPayStatus)) return 'paid'
    // 购物车订单里的课程本身不单独成账单，以所属订单的核价状态为准
    const billing = String(item.orderBillingStatus || item.billingStatus || '')
    if (!billing || billing === 'PENDING_PRICE' || billing === 'HISTORY_PENDING') return 'pendingPrice'
    if (billing === 'CLOSED') return 'closed'
    return 'pendingPay'
  },

  isPaid(status) {
    const value = String(status == null ? '' : status)
    return value === '已支付' || value === '1'
  },

  // 计算下一次课的具体日期与周几
  computeNextClass(item) {
    const dates = this.buildDateList(item)
    if (!dates.length) return null
    const today = new Date()
    today.setHours(0, 0, 0, 0)
    const future = dates.find((d) => d >= today)
    if (future) return { date: this.fmtDate(future), weekday: this.weekdayText(future) }
    return null
  },

  // 把后端各种格式的 DATE 值统一解析为 Date
  parseDate(val) {
    if (!val) return null
    if (val instanceof Date) return val
    if (typeof val === 'number') {
      const d = new Date(val)
      if (!isNaN(d.getTime())) return d
    }
    const s = String(val)
    if (s.indexOf('T') >= 0 || s.indexOf(' ') >= 0) {
      const d = new Date(s)
      if (!isNaN(d.getTime())) return d
    }
    const m = s.match(/^(\d{4})[-\/.](\d{1,2})[-\/.](\d{1,2})/)
    if (m) {
      const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]))
      if (!isNaN(d.getTime())) return d
    }
    return null
  },

  // 按上课模式 + 调课表生成全部上课日期
  buildDateList(item) {
    if(item.classPattern === 'CUSTOM_DATES' && !item.classDate) return customCalendar.expandCourse(item).dates.map(customCalendar.parseDate)
    if (item.classDate) { const date = this.parseDate(item.classDate); return date ? [date] : [] }
    const start = this.parseDate(item.startDate)
    const end = this.parseDate(item.endDate)
    if (!start || !end) return []
    if (start.getTime() > end.getTime()) return []

    let pattern = item.classPattern
    if (!pattern) {
      if (['周一','周二','周三','周四','周五','周六','周日'].includes(item.periodName)) {
        pattern = 'WEEKLY'
      } else {
        pattern = 'DAILY_5_1'
      }
    }
    let dates = []

    if (pattern === 'WEEKLY') {
      const targetDay = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'].indexOf(item.periodName)
      if (targetDay < 0) return []
      let cur = new Date(start)
      while (cur <= end && cur.getDay() !== targetDay) {
        cur.setDate(cur.getDate() + 1)
      }
      while (cur <= end) {
        dates.push(new Date(cur.getFullYear(), cur.getMonth(), cur.getDate()))
        cur.setDate(cur.getDate() + 7)
      }
    } else if (pattern !== 'WEEKLY' && DAILY_CYCLES[pattern]) {
      // 日循环按 ScheduleCalendar 统一口径：连上无假期(1/1)、上5休1(5/6)、上6休1(6/7)、上5休2(5/7)、上4休1(4/5)
      const cycle = DAILY_CYCLES[pattern][0]
      const study = DAILY_CYCLES[pattern][1]
      let cur = new Date(start.getFullYear(), start.getMonth(), start.getDate())
      let cnt = 0
      const stop = new Date(end.getFullYear(), end.getMonth(), end.getDate())
      while (cur <= stop) {
        if (cnt % cycle < study) dates.push(new Date(cur.getFullYear(), cur.getMonth(), cur.getDate()))
        cur.setDate(cur.getDate() + 1)
        cnt++
      }
    }

    // 应用调课表
    const adj = item.adjustments || []
    const adjByOrig = {}
    adj.forEach((a) => {
      if (a.originalDate) {
        const d = this.parseDate(a.originalDate)
        if (d) adjByOrig[this.fmtDate(d)] = a
      }
    })
    let result = []
    dates.forEach((d) => {
      const key = this.fmtDate(d)
      const a = adjByOrig[key]
      if (a) {
        if (a.adjustedDate) {
          const ad = this.parseDate(a.adjustedDate)
          if (ad) result.push(ad)
        }
        // adjustedDate 为空 = 停课，跳过
      } else {
        result.push(d)
      }
    })

    // 去重 + 排序
    const seen = {}
    return result.filter((d) => {
      const k = this.fmtDate(d)
      if (seen[k]) return false
      seen[k] = true
      return true
    }).sort((a, b) => a - b)
  },

  fmtDate(d) {
    const y = d.getFullYear()
    const m = String(d.getMonth() + 1).padStart(2, '0')
    const day = String(d.getDate()).padStart(2, '0')
    return `${y}-${m}-${day}`
  },

  weekdayText(d) {
    const names = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
    return names[d.getDay()]
  },

  buildTimeText(item) {
    const start = item.startTime ? String(item.startTime).slice(0, 5) : ''
    const end = item.endTime ? String(item.endTime).slice(0, 5) : ''
    if (start && end) return `${start}-${end}`
    return item.timeSlot || ''
  },

  joinText(parts) {
    return parts.filter(Boolean).join(' · ')
  },

  groupByPeriod(list) {
    const groups = []
    list.forEach((item) => {
      const year = item.courseYear ? String(item.courseYear).replace(/年$/, '') + '年' : ''
      const key = this.joinText([year, item.termName || '课程', item.periodName])
      let group = groups.find((entry) => entry.key === key)
      if (!group) {
        group = { key, items: [] }
        groups.push(group)
      }
      group.items.push(item)
    })
    return groups
  },

  goEnrollment() {
    if (this.data.teacherMode) return
    wx.navigateTo({ url: '/pages/enrollment/enrollment'+(this.accountId?'?accountId='+encodeURIComponent(this.accountId):'') })
  },

  async handleCancel(e) {
    if (this.data.teacherMode || this.data.loading || !this.data.loadSucceeded || this.data.loadError || this._cancelBusy) return
    const { enrollmentId } = e.currentTarget.dataset || {}
    const record = this.data.timetable.find(item => String(item.enrollmentId) === String(enrollmentId))
    if (!enrollmentId || !record) {
      wx.showToast({ title: '报名信息异常', icon: 'none' })
      return
    }
    const single = !!record.classDate
    const stage = single ? (this.isPaid(record.payStatus) ? 'paid' : 'unpaid') : this.payStageOf(record)
    if (!single && stage !== 'pendingPrice') {
      wx.showToast({ title: stage === 'paid' ? '已支付，退费请联系教务' : '已核价，取消请联系教务', icon: 'none' })
      return
    }
    if (single && String(record.cancelRequestStatus) === '1') {
      wx.showToast({ title: '取消申请待老师处理', icon: 'none' })
      return
    }
    const token = this._loadedToken
    const current = () => !!token && !this._unloaded && token === wx.getStorageSync('token') && !this.data.teacherMode
    if (!current()) return
    this._cancelBusy = true
    this.setData({ cancelingId: String(enrollmentId) })
    let showingLoading = false
    // 一车一单：同一购物车订单里有多门课程时，取消任意一门都会连带取消整单，先向家长说清楚
    const cartItemCount = single ? 0 : (Number(record.orderItemCount) || 0)
    const cartMulti = cartItemCount > 1
    try {
      const confirmed = await new Promise((resolve) => {
        wx.showModal({
          title: single ? '确认申请取消本次课？' : cartMulti ? '整单课程将一起取消' : '确认取消报名？',
          content: cartMulti
            ? `「${record.courseClassName || '该课程'}」属于同一个购物车订单。取消后，购物车内其他 ${cartItemCount - 1} 门课程也会同步取消，是否确定取消课程？`
            : `确定要${single ? '申请取消' : '取消'}「${record.studentName || '学生'}」的「${record.courseClassName || '该课程'}」吗？\n${single ? '老师同意后才会取消；待处理期间保留报名、名额及课包暂占。' : '取消后将立即从课表中移除。'}`,
          confirmText: single ? '提交申请' : cartMulti ? '是' : '确认取消',
          cancelText: single ? '再想想' : cartMulti ? '否' : '再想想',
          confirmColor: '#c84444',
          success(res) { resolve(res.confirm) },
          fail() { resolve(false) }
        })
      })
      if (!confirmed || !current()) return
      wx.showLoading({ title: single ? '提交中...' : '取消中...', mask: true })
      showingLoading = true
      await request(single ? {
        url: `/miniapp/parent/enrollment/${enrollmentId}/cancel-request`, method: 'POST',
        data: { reason: '家长在我的课程确认申请取消本次课' }
      } : { url: `/miniapp/parent/enrollment/${enrollmentId}`, method: 'DELETE' })
      if (!current()) return
      wx.hideLoading(); showingLoading = false
      getCurrentPages().forEach(page => { if (page !== this) page._scheduleDirty = true })
      wx.showToast({ title: single ? '已提交取消申请' : '已取消报名', icon: 'success' })
      await this.loadTimetable()
    } catch (error) {
      if (current()) wx.showToast({ title: error.message || (single ? '申请失败，请重试' : '取消失败'), icon: 'none' })
    } finally {
      if (showingLoading) wx.hideLoading()
      this._cancelBusy = false
      if (!this._unloaded) this.setData({ cancelingId: '' })
    }
  }
}, {route:'/pages/timetable/timetable',detail:false}))
