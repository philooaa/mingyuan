const customCalendar = require('../../utils/course-calendar')
const { request } = require('../../utils/request')
const devSession = require('../../utils/dev-session')
const courseState = require('../../utils/teacher-course-state')
const childContext = require('../../utils/child-context')
const access = require('../../utils/access')

// 日循环模式的一轮天数与上课天数，与后端 ScheduleCalendar 及 utils/course-calendar.js 保持一致
const DAILY_CYCLES = { DAILY: [1, 1], DAILY_5_1: [6, 5], DAILY_6_1: [7, 6], DAILY_5_2: [7, 5], DAILY_4_1: [5, 4] }

const roleProfiles = {
  parent: {
    name: '家长',
    tag: '学生家长',
    eyebrow: '家长端',
    title: '课程报名、课表与上课记录',
    stats: [
      { label: '可用额度', value: '—', suffix: '' },
      { label: '已报课程', value: '—', suffix: '门' }
    ],
    actions: [
      { title: '课程报名', icon: '报', tone: 'blue', route: '/pages/enrollment/enrollment' },
      { title: '我的课程', icon: '课', tone: 'orange', route: '/pages/timetable/timetable' },
      { title: '出勤记录', icon: '勤', tone: 'cyan', route: '/pages/attendance/attendance' },
      { title: '资料商城', icon: '资', tone: 'indigo', route: '/pages/material/material' },
      { title: '我的资料', icon: '料', tone: 'green', route: '/pages/material-orders/material-orders' },
      { title: '我的作业', icon: '作', tone: 'violet', route: '/pages/homework/homework' },
      { title: '我的优惠券', icon: '券', tone: 'indigo', route: '/pages/my-coupons/my-coupons' },
      { title: '邀请好友', icon: '邀', tone: 'violet', route: '/pages/parent-referral/parent-referral' }
    ],
    agendaTitle: '我的课程',
    schedule: []
  },
  teacher: {
    name: '教师',
    tag: '教师工作台',
    eyebrow: '教师端',
    title: '上课、点名与班级管理',
    stats: [
      { key: 'teacherClasses', label: '负责班级', value: '—', suffix: '班', linkText: '查看学员', route: '/pages/teacher-students/teacher-students?classOnly=1' },
      { key: 'teacherMyCourses', label: '我的课程', value: '—', suffix: '门', linkText: '查看课程', route: '/pages/teacher-single-transactions/teacher-single-transactions?tab=courses' },
      { key: 'teacherHomework', label: '我的作业', value: '—', suffix: '项', linkText: '查看作业', route: '/pages/teacher-homework/teacher-homework' },
      { key: 'teacherSinglePending', label: '一对一事务', value: '—', suffix: '项', linkText: '去处理', route: '/pages/teacher-single-transactions/teacher-single-transactions?tab=bookings' }
    ],
    actions: [
      { key:'teacherStudentLeave', title:'学生请假', icon:'假', tone:'orange', route:'/pages/attendance-leave-report/attendance-leave-report' },
      { key:'teacherAttendance', title: '教师点名', icon: '签', tone: 'blue', route: '/pages/attendance-todos/attendance-todos' },
      { key: 'teacherCourses', title: '我的课程', icon: '课', tone: 'orange', route: '/pages/teacher-single-transactions/teacher-single-transactions' },
      { key: 'teacherLeave', title: '请假审核', icon: '假', tone: 'violet', route: '/pages/teacher-leave/teacher-leave' },
      { title: '班级学员', icon: '班', tone: 'green', route: '/pages/teacher-students/teacher-students' },
      { title: 'WiFi打卡', icon: '卡', tone: 'red', route: '/pages/teacher-wifi-checkin/teacher-wifi-checkin' },
      { title: '我的资料', icon: '料', tone: 'green', route: '/pages/material-upload/material-upload' },
      { title: '作业管理', icon: '作', tone: 'violet', route: '/pages/teacher-homework/teacher-homework' }
    ],
    agendaTitle: '我的班级',
    schedule: []
  },
  admin: {
    name: '管理员',
    tag: '校区运营管理',
    eyebrow: '管理员端',
    title: '招生、排课、教室与运营管理',
    stats: [
      { key: 'completedCount', label: '本讲消课人次', value: '—', suffix: '人次' },
      { key: 'income', label: '本周收入', value: '—', suffix: '元' },
      { key: 'refund', label: '本周退费', value: '—', suffix: '元' }
    ],
    actions: [
      { key:'studentSignReview', title:'消课管理', icon:'勤', tone:'cyan', route:'/pages/sign-review/sign-review' },
      { title: '打卡复核', icon: '核', tone: 'blue', route: '/pages/admin-checkin-review/admin-checkin-review' },
      { title: '课程报名', icon: '招', tone: 'blue', route: '/pages/admin-enrollment/admin-enrollment' },
      { title: '排课管理', icon: '排', tone: 'orange', route: '/pages/admin-schedule/admin-schedule' },
      { title: '教室管理', icon: '室', tone: 'cyan', route: '/pages/admin-classrooms/admin-classrooms' },
      { title: '教室分配', icon: '分', tone: 'cyan', route: '/pages/admin-room-assign/admin-room-assign' },
      { title: '学生档案', icon: '档', tone: 'green', route: '/pages/admin-students/admin-students' },
      { title: '教学数据看板', icon: '数', tone: 'blue', route: '/pages/admin-dashboard/admin-dashboard' },
      { key:'referral', title: '优惠券管理', icon: '券', tone: 'violet', route: '/pages/admin-referral/admin-referral' },
      { title: '教师管理', icon: '师', tone: 'indigo', route: '/pages/admin-teachers/admin-teachers' },
      { key:'tuitionFinance', title: '收费财务', icon: '财', tone: 'gold', route: '/pages/admin-tuition/admin-tuition' },
      { title: '退费管理', icon: '退', tone: 'orange', route: '/pages/admin-tuition-refunds/admin-tuition-refunds' },
      { title: '薪资核算', icon: '薪', tone: 'red' },
      { title: '运营分析', icon: '析', tone: 'violet' },
      { title: '资料商城', icon: '资', tone: 'indigo', route: '/pages/material/material' },
      { title: '资料管理', icon: '料', tone: 'green', route: '/pages/material-upload/material-upload' },
      { title: 'WiFi配置', icon: '网', tone: 'red', route: '/pages/admin-wifi-config/admin-wifi-config' }
    ],
    agendaTitle: '管理待办',
    schedule: [
      { time: '09:20', name: '五年级数学提高班', room: '教师时间冲突', teacher: '徐老师', status: '需处理' },
      { time: '14:00', name: '新初一暑期班', room: '待分配教室', teacher: '教务组', status: '待排课' }
    ]
  }
}

// 工作台只展示后端实际授予的身份。
roleProfiles.education = {
  name: '教务', tag: '全校区教务管理', eyebrow: '教务端', title: '课程出勤、收费与退费初审',
  stats: [], actions: roleProfiles.admin.actions.filter(a => ['课程报名', '排课管理', '教室管理', '教室分配', '学生档案', '收费财务', '退费管理', '消课管理'].includes(a.title)), agendaTitle: '教务工作说明', schedule: []
}

roleProfiles.education.actions.push({title:'补录学员',icon:'班',tone:'green',route:'/pages/attendance-roster/attendance-roster'})
roleProfiles.admin.actions.push({title:'补录学员',icon:'班',tone:'green',route:'/pages/attendance-roster/attendance-roster'})
roleProfiles.admin.actions.push({title:'小程序密码管理',icon:'密',tone:'blue',route:'/pages/admin-passwords/admin-passwords'})
roleProfiles.education.actions.push({title:'小程序密码管理',icon:'密',tone:'blue',route:'/pages/admin-passwords/admin-passwords'})

function normalizeRole(roleKey) {
  return roleProfiles[roleKey] ? roleKey : 'parent'
}

// 日期解析（兼容 SQL DATE/时间戳/字符串多种格式）
function parseDate(val) {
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
}
function fmtDate(d) {
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}
function weekdayShort(d) {
  const names = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return names[d.getDay()]
}

// 按排课信息计算下一次上课日期（与 timetable 页面算法一致）
function computeNextDate(item) {
  if(item.classPattern === 'CUSTOM_DATES' && !item.classDate) {
    const dates=customCalendar.expandCourse(item).dates
    if(!dates.length)return null
    const future=dates.map(customCalendar.parseDate).find(d=>{const clock=String(item.startTime||'').split(':');d.setHours(Number(clock[0])||0,Number(clock[1])||0,0,0);return d>new Date()})
    return future ? {date:fmtDate(future),weekday:weekdayShort(future)} : {date:'已结课',weekday:''}
  }
  if(item.classDate){const d=parseDate(item.classDate);if(!d)return null;const clock=String(item.startTime||'').split(':');d.setHours(Number(clock[0])||0,Number(clock[1])||0,0,0);return d>new Date()?{date:fmtDate(d),weekday:weekdayShort(d)}:{date:'已结课',weekday:''}}
  const start = parseDate(item.startDate)
  const end = parseDate(item.endDate)
  if (!start || !end) return null
  if (start.getTime() > end.getTime()) return null

  let pattern = item.classPattern
  if (!pattern) {
    pattern = ['周一','周二','周三','周四','周五','周六','周日'].includes(item.periodName) ? 'WEEKLY' : 'DAILY_5_1'
  }
  let dates = []
  if (pattern === 'WEEKLY') {
    const targetDay = item.periodName === '周日' ? 0 : 6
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
      const d = parseDate(a.originalDate)
      if (d) adjByOrig[fmtDate(d)] = a
    }
  })
  let result = []
  dates.forEach((d) => {
    const key = fmtDate(d)
    const a = adjByOrig[key]
    if (a) {
      if (a.adjustedDate) {
        const ad = parseDate(a.adjustedDate)
        if (ad) result.push(ad)
      }
    } else {
      result.push(d)
    }
  })

  const seen = {}
  result = result.filter((d) => {
    const k = fmtDate(d)
    if (seen[k]) return false
    seen[k] = true
    return true
  }).sort((a, b) => a - b)

  if (!result.length) return null
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  const future = result.find(d=>{const clock=String(item.startTime||'').split(':');const start=new Date(d);start.setHours(Number(clock[0])||0,Number(clock[1])||0,0,0);return start>new Date()})
  if (future) return { date: fmtDate(future), weekday: weekdayShort(future) } // 只显示 MM-DD
  return { date: '已结课', weekday: '' }
}

function buildRoleState(roleKey, visibleRoles) {
  const normalizedRole = normalizeRole(roleKey)
  const profile = roleProfiles[normalizedRole]
  const roles = visibleRoles || []
  return {
    currentRole: normalizedRole,
    currentRoleName: profile.name,
    tag: profile.tag,
    eyebrow: profile.eyebrow,
    title: profile.title,
    stats: profile.stats,
    quickActions: profile.actions,
    attendanceReviewCount: 0,
    agendaTitle: profile.agendaTitle,
    schedule: profile.schedule,
    roles: roles.map((role) => ({
      ...role,
      className: role.key === normalizedRole ? 'active' : ''
    }))
  }
}

function getRoleFromStorage(roles = wx.getStorageSync('roles') || []) { return access.selected(roles) }

Page({
  data: {
    logoUrl: '/images/logo.png',
    roleLocked: true,
    developmentLoginEnabled: false,
    roleSwitching: false,
    teacherDataMessage: '',
    coursePendingCount: null,
    coursePendingError: '',
    parentChildren: [], currentChild: null, childLoading:false, childError:'', showChildPicker:false, parentScheduleError:'',
    roles: [],
    ...buildRoleState('parent', []),
    quickActions: [], stats: [], schedule: []
  },

  onLoad() {
    this._unloaded = false
    this._visible = false
    this.detectDevelopment()
  },
  openPassword() { wx.navigateTo({ url: '/pages/account-password/account-password' }) },

  // 探测本机后端的开发会话，用于显示「切换预览身份」入口。真机 baseUrl 是线上地址，不会触发。
  async detectDevelopment() {
    if (!access.developmentBuild()) return
    const base = getApp().globalData.baseUrl || ''
    if (!/^http:\/\/(127\.0\.0\.1|localhost|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(base)) return
    try {
      const res = await request({ url: '/miniapp/dev/session', timeout: 5000 })
      if (!this._unloaded && res.data && res.data.version) this.setData({ developmentLoginEnabled: true })
    } catch (_) { /* 非本地后端时不提供预览切换。 */ }
  },

  switchPreviewIdentity() {
    if (!this.data.developmentLoginEnabled || this.data.roleSwitching) return
    wx.showModal({
      title: '切换预览身份',
      content: '将退出当前登录，回到登录页重新选择身份。',
      confirmText: '继续',
      success: res => {
        if (!res.confirm) return
        ;['token', 'roles', 'userInfo', 'devSessionVersion'].forEach(k => wx.removeStorageSync(k))
        Object.assign(getApp().globalData, { token: '', roles: [], permissions: [], userInfo: null })
        wx.reLaunch({ url: '/pages/register/register?pickRole=1' })
      }
    })
  },

  onShow() {
    this._visible = true
    if (wx.getStorageSync('token') && typeof wx.hideHomeButton === 'function') {
      wx.hideHomeButton({ fail() {} })
    }
    this.applyLoginRole()
  },

  onPullDownRefresh() { return this.applyLoginRole().finally(()=>wx.stopPullDownRefresh()) },

  onHide() {
    this._visible = false
    this.stopCoursePendingRefresh()
    this.stopAccountRefresh()
  },

  onUnload() {
    this._unloaded = true
    this._visible = false
    this.stopCoursePendingRefresh()
    this.stopAccountRefresh()
    this._teacherLoadVersion = (this._teacherLoadVersion || 0) + 1
    this._roleLoadVersion = (this._roleLoadVersion || 0) + 1
  },

  async applyLoginRole() {
    this.stopCoursePendingRefresh()
    this.stopAccountRefresh()
    this.setCoursePending(null)
    this.setData({ attendanceReviewCount: 0 })
    const loadVersion = this._roleLoadVersion = (this._roleLoadVersion || 0) + 1
    const token = wx.getStorageSync('token')
    if (!token) {
      wx.reLaunch({ url: '/pages/register/register' })
      return
    }

    if (wx.getStorageSync('devSessionVersion')) {
      try {
        const checked = await devSession.checkBackendSession()
        if (this._unloaded || loadVersion !== this._roleLoadVersion) return
        if (checked.restarted || wx.getStorageSync('token') !== token) {
          if (!wx.getStorageSync('token')) wx.reLaunch({ url: '/pages/register/register' })
          return
        }
      } catch (error) {
        if (!this._unloaded && loadVersion === this._roleLoadVersion) {
          wx.showToast({ title: error.message || '后端暂时无法连接', icon: 'none' })
        }
        return
      }
    }
    // Only getInfo grants the finance entry; cached roles and role tabs cannot do so.
    this.setData({ quickActions: [], stats: [], schedule: [], roles: [] })
    let info
    try {
      info = await request({ url: '/getInfo' })
      if (this._unloaded || loadVersion !== this._roleLoadVersion || wx.getStorageSync('token') !== token) return
      getApp().globalData.roles = info.roles || []
      getApp().globalData.permissions = info.permissions || []
      if (info.user) getApp().globalData.userInfo = info.user
    } catch (error) {
      if (!this._unloaded && loadVersion === this._roleLoadVersion) wx.showToast({ title: error.message || '身份核对失败，请重新登录', icon: 'none' })
      return
    }
    wx.setStorageSync('roles', info.roles || [])
    if (info.user) wx.setStorageSync('userInfo', info.user)
    const workspaces = access.options(info.roles || [])
    if (!workspaces.length) {
      this.setData({ roles: [], quickActions: [], stats: [], schedule: [], roleLocked: true, currentRole: '', currentRoleName: '', title: '此账号尚未分配小程序角色', tag: '请联系管理员授权' })
      return
    }
    const role = getRoleFromStorage(info.roles || [])
    const financeAllowed = access.staff() && access.can('system:tuition:list')
    this._teacherLoadVersion = (this._teacherLoadVersion || 0) + 1
    this.setData({ teacherDataMessage: '',currentChild:null,parentChildren:[],childLoading:false,childError:'',showChildPicker:false,parentScheduleError:'', roleLocked: workspaces.length < 2, developmentLoginEnabled: this.data.developmentLoginEnabled, ...buildRoleState(role, workspaces) })

    const actions = this.data.quickActions.filter(a => a.route !== '/pages/admin-tuition/admin-tuition')
    if (financeAllowed && ['admin', 'education'].includes(role)) actions.push({ key:'tuitionFinance', title: '收费财务', icon: '财', tone: 'gold', route: '/pages/admin-tuition/admin-tuition' })
    this.setData({ quickActions: access.actions(actions, role) })
    this.loadSignReviewPending()
    if(role==='admin') {
      this.loadFinancePending();this.loadReferralPending();this.loadAdminHomeStats()
      this._accountTimer=setInterval(()=>{this.loadFinancePending();this.loadReferralPending();this.loadAdminHomeStats()},30000)
    }
    if(this._visible && ['education','admin','business_admin'].includes(role)){
      this._signReviewTimer=setInterval(()=>this.loadSignReviewPending(),30000)
    }

    if (role === 'parent') {
      await this.loadParentTag()
    } else if (role === 'teacher') {
      const user = wx.getStorageSync('userInfo') || {}
      this.setData({ tag: user.nickName || user.userName || '教师工作台' })
      this.loadTeacherData()
      this.loadLeavePending()
      this._coursePendingOwnerToken = token
      this.loadCoursePending()
      this.startCoursePendingRefresh()
    }
  },

  async loadLeavePending() {
    if(this._leavePendingLoading || this._unloaded || !this._visible || this.data.currentRole!=='teacher' || getRoleFromStorage()!=='teacher')return
    const token=wx.getStorageSync('token'),version=this._roleLoadVersion
    const requestVersion=this._leavePendingVersion=(this._leavePendingVersion || 0)+1
    this._leavePendingLoading=true
    try {
      const r=await request({url:'/miniapp/teacher/leave',data:{state:'PENDING'},timeout:15000})
      if(this._unloaded || !this._visible || requestVersion!==this._leavePendingVersion || version!==this._roleLoadVersion || this.data.currentRole!=='teacher' || getRoleFromStorage()!=='teacher' || wx.getStorageSync('token')!==token)return
      this.setData({quickActions:this.data.quickActions.map(a=>a.key==='teacherLeave'?{...a,badgeText:courseState.badgeText(Number((r.data || {}).pendingCount))}:a)})
    } catch(e) { /* 审核页提供失败提示及重试，首页不把加载失败当作0。 */ }
    finally {if(requestVersion===this._leavePendingVersion)this._leavePendingLoading=false}
  },

  async loadSignReviewPending() {
    const role=this.data.currentRole
    if(this._signReviewLoading||this._unloaded||!this._visible||!['admin','education','business_admin','teacher'].includes(role)||getRoleFromStorage()!==role)return
    const token=wx.getStorageSync('token'),roleVersion=this._roleLoadVersion,version=this._signReviewVersion=(this._signReviewVersion||0)+1
    this._signReviewLoading=true
    try {
      const url=role==='teacher'?'/miniapp/attendance/todos':'/miniapp/attendance/pending-review-count'
      const r=await request({url,data:{role},timeout:15000})
      if(this._unloaded||!this._visible||version!==this._signReviewVersion||roleVersion!==this._roleLoadVersion||this.data.currentRole!==role||getRoleFromStorage()!==role||wx.getStorageSync('token')!==token)return
      const data=r.data||{}
      const count=role==='teacher'?(data.items||[]).filter(item=>item.stage==='UNSUBMITTED'&&!item.upcoming).length:Number(data.count||0)
      const actionKey = role === 'teacher' ? 'teacherAttendance' : 'studentSignReview'
      const canOpenReview = role !== 'teacher' && this.data.quickActions.some(action => action.key === actionKey)
      this.setData({
        attendanceReviewCount: canOpenReview ? count : 0,
        quickActions: this.data.quickActions.map(action =>
          action.key === actionKey ? { ...action, badgeText: courseState.badgeText(count) } : action)
      })
    }catch(e){}finally{if(version===this._signReviewVersion)this._signReviewLoading=false}
  },

  async loadReferralPending() {
    if(this._referralPendingLoading || this._unloaded || !this._visible || this.data.currentRole!=='admin' || getRoleFromStorage()!=='admin')return
    const token=wx.getStorageSync('token'),version=this._roleLoadVersion,requestVersion=this._referralPendingVersion=(this._referralPendingVersion||0)+1
    this._referralPendingLoading=true
    try {
      const r=await request({url:'/system/referral/counts',timeout:15000})
      if(this._unloaded || !this._visible || requestVersion!==this._referralPendingVersion || version!==this._roleLoadVersion || this.data.currentRole!=='admin' || getRoleFromStorage()!=='admin' || wx.getStorageSync('token')!==token)return
      this.setData({quickActions:this.data.quickActions.map(a=>a.key==='referral'?{...a,badgeText:courseState.badgeText(Number(r.data.pending)+Number(r.data.anomalies))}:a)})
    }catch(e){}finally{if(requestVersion===this._referralPendingVersion)this._referralPendingLoading=false}
  },

  setCoursePending(count, error = '') {
    if (this._unloaded) return
    this.setData({coursePendingCount:count,coursePendingError:error,
      stats:this.data.stats.map(stat=>stat.key==='teacherSinglePending' ? {...stat,value:count == null ? '—' : String(count)} : stat),
      quickActions:this.data.quickActions.map(action=>action.key==='teacherCourses' ? {...action,badgeText:courseState.badgeText(count)} : action)})
  },
  startCoursePendingRefresh() {
    if (!this._visible || this._unloaded || this.data.currentRole !== 'teacher') return
    clearInterval(this._coursePendingTimer)
    this._coursePendingTimer = setInterval(()=>{this.loadCoursePending();this.loadLeavePending();this.loadTeacherData();this.loadSignReviewPending()},30000)
  },
  stopCoursePendingRefresh() {
    clearInterval(this._coursePendingTimer)
    this._coursePendingTimer = null
    this._coursePendingVersion = (this._coursePendingVersion || 0) + 1
    this._coursePendingLoading = false
    this._coursePendingOwnerToken = null
    this._leavePendingVersion = (this._leavePendingVersion || 0) + 1
    this._leavePendingLoading = false
    this._signReviewVersion=(this._signReviewVersion||0)+1
    this._signReviewLoading=false
    this._referralPendingVersion = (this._referralPendingVersion || 0) + 1
    this._referralPendingLoading = false
  },
  async loadCoursePending() {
    const token = wx.getStorageSync('token')
    if (this._coursePendingLoading || !this._visible || this._unloaded || this.data.currentRole !== 'teacher' ||
      getRoleFromStorage() !== 'teacher' || !token || token !== this._coursePendingOwnerToken) return
    const version = this._coursePendingVersion = (this._coursePendingVersion || 0) + 1
    const current = () => !this._unloaded && this._visible && version===this._coursePendingVersion &&
      this.data.currentRole==='teacher' && getRoleFromStorage()==='teacher' && wx.getStorageSync('token')===token
    this._coursePendingLoading = true
    try {
      const result = await request({url:'/miniapp/teacher/course/single/transactions',timeout:15000})
      if (!Array.isArray(result.data)) throw new Error('未返回一对一事务列表')
      if (current()) this.setCoursePending(courseState.pendingCount(result.data))
    } catch (error) {
      if (current()) this.setCoursePending(null,'课程待处理数量暂时无法加载，请重试。')
    } finally { if (version===this._coursePendingVersion) this._coursePendingLoading=false }
  },

  async loadTeacherData() {
    const token = wx.getStorageSync('token')
    if (!token || this._unloaded || !this._visible || this.data.currentRole !== 'teacher' || getRoleFromStorage() !== 'teacher') return
    const version = this._teacherLoadVersion = (this._teacherLoadVersion || 0) + 1
    const [courseResult, homeworkResult] = await Promise.allSettled([
      request({ url: '/miniapp/teacher/course/schedules', data: { summary: true }, timeout: 15000 }),
      request({ url: '/miniapp/teacher/homework/list', timeout: 15000 })
    ])
    if (this._unloaded || !this._visible || version !== this._teacherLoadVersion ||
        this.data.currentRole !== 'teacher' || getRoleFromStorage() !== 'teacher' || wx.getStorageSync('token') !== token) return
    const rows = result => result.status === 'fulfilled' && Array.isArray(result.value.data) ? result.value.data : null
    const courses = rows(courseResult), homework = rows(homeworkResult)
    const classes = courses?.filter(row => courseState.isGroupCourse(row) && String(row.status || '0') === '0')
    const visibleHomework = homework?.filter(row => String(row.status) !== '2')
    const statValues = {
      teacherClasses: classes ? String(classes.length) : '—',
      teacherMyCourses: courses ? String(courses.length) : '—',
      teacherHomework: visibleHomework ? String(visibleHomework.length) : '—',
      teacherSinglePending: this.data.coursePendingCount == null ? '—' : String(this.data.coursePendingCount)
    }
    this.setData({
      stats: roleProfiles.teacher.stats.map(stat => ({ ...stat, value: statValues[stat.key] })),
      schedule: (classes || []).slice(0, 3).map(item => ({
        time: item.timeSlot || '—',
        name: item.courseClassName || '未命名班级',
        room: item.lessonLocation || item.classroomName || '',
        teacher: item.teacherName || ''
      })),
      teacherDataMessage: !courses || !homework ? '部分看板数据加载失败，请下拉刷新' : classes.length ? '' : '暂无正常班课'
    })
  },

  async loadParentSchedule() {
    const token = wx.getStorageSync('token'),ticket=childContext.snapshot(),version=this._parentScheduleVersion=(this._parentScheduleVersion||0)+1
    this.setData({schedule:[],parentScheduleError:''});if(!ticket.id)return
    try {
      const res = await request({ url: '/miniapp/parent/timetable',data:{accountId:ticket.id} })
      if (this._unloaded || !this._visible || version!==this._parentScheduleVersion || !childContext.current(ticket) || this.data.currentRole !== 'parent' || wx.getStorageSync('token') !== token) return
      const list = res.data || []
      // 取前 3 条，取最近 3 次课，按下次上课日期排序
      const decorated = list.map((item) => {
        const next = computeNextDate(item)
        const start = item.startTime ? String(item.startTime).slice(0, 5) : ''
        const end = item.endTime ? String(item.endTime).slice(0, 5) : ''
        return {
          time: (start && end) ? `${start}-${end}` : (item.timeSlot || '—'),
          date: next ? next.date : '',
          weekday: next ? next.weekday : '',
          dateReady: !!next,
          name: item.courseClassName || '未命名课程',
          room: item.classroomName || '',
          teacher: item.teacherName || '',
          status: (item.payStatus === '未支付') ? '待支付' : '待上课'
        }
      })
      decorated.sort((a, b) => {
        if (!a.date) return 1
        if (!b.date) return -1
        if (a.date === '已结课') return 1
        if (b.date === '已结课') return -1
        return a.date.localeCompare(b.date)
      })
      const schedule = decorated.filter(r=>r.dateReady&&r.date!=='已结课').slice(0, 3)
      this.setData({ schedule, parentScheduleError:decorated.some(r=>!r.dateReady)?'部分课程尚未配置日期，可在我的课程查看':'' })
    } catch (error) {
      if(!this._unloaded&&this._visible&&version===this._parentScheduleVersion&&childContext.current(ticket))this.setData({schedule:[],parentScheduleError:'课程暂时加载失败，请重试'})
    }
  },

  openChildren() { if(this.data.currentRole==='parent' && getRoleFromStorage()==='parent') wx.navigateTo({url:'/pages/parent-children/parent-children'}) },
  stopAccountRefresh() {clearInterval(this._signReviewTimer);this._signReviewTimer=null;this._signReviewVersion=(this._signReviewVersion||0)+1;this._signReviewLoading=false;clearInterval(this._accountTimer);this._accountTimer=null;this._adminStatsVersion=(this._adminStatsVersion||0)+1;this._adminStatsBusy=false;this._accountVersion=(this._accountVersion || 0)+1;this._accountBusy=false;this._financeVersion=(this._financeVersion||0)+1;this._financeBusy=false;if(!this._unloaded)this.setData({accountPendingError:'',financePendingError:'',quickActions:this.data.quickActions.map(a=>['personalAccount','tuitionFinance'].includes(a.key)?{...a,badgeText:''}:a)})},
  async loadAdminHomeStats() {
    const token=wx.getStorageSync('token')
    if(this._adminStatsBusy || !this._visible || this._unloaded || this.data.currentRole!=='admin' || getRoleFromStorage()!=='admin' || !token)return
    const version=this._adminStatsVersion=(this._adminStatsVersion||0)+1
    const current=()=>!this._unloaded && this._visible && version===this._adminStatsVersion && this.data.currentRole==='admin' && getRoleFromStorage()==='admin' && wx.getStorageSync('token')===token
    this._adminStatsBusy=true
    const update=(values)=>{if(current())this.setData({stats:this.data.stats.map(item=>Object.prototype.hasOwnProperty.call(values,item.key)?{...item,value:values[item.key]}:item)})}
    const display=value=>value === null || value === undefined ? '—' : String(value)
    const attendance=request({url:'/miniapp/admin/home-stats/attendance',timeout:15000}).then(r=>update({completedCount:display(r.data.completedCount)})).catch(()=>update({completedCount:'—'}))
    const finance=access.can('system:tuition:list') ? request({url:'/miniapp/admin/home-stats/finance',timeout:15000}).then(r=>update({income:display(r.data.income),refund:display(r.data.refund)})).catch(()=>update({income:'—',refund:'—'})) : Promise.resolve()
    try { await Promise.all([attendance,finance]) } finally {if(version===this._adminStatsVersion)this._adminStatsBusy=false}
  },
  async loadFinancePending() {
    const role=this.data.currentRole,token=wx.getStorageSync('token')
    if(role!=='admin' || getRoleFromStorage()!==role || !access.can('system:tuition:confirm') || !this.data.quickActions.some(a=>a.key==='tuitionFinance') || this._financeBusy || !this._visible || this._unloaded || !token)return
    const v=this._financeVersion=(this._financeVersion||0)+1
    const current=()=>!this._unloaded && this._visible && v===this._financeVersion && this.data.currentRole===role && getRoleFromStorage()===role && wx.getStorageSync('token')===token
    this._financeBusy=true
    try {
      const r=await request({url:'/system/tuition/pending-count',timeout:15000})
      if(current())this.setData({financePendingError:'',quickActions:this.data.quickActions.map(a=>a.key==='tuitionFinance'?{...a,badgeText:courseState.badgeText(Number(r.data))}:a)})
    } catch(e) {
      if(current())this.setData({financePendingError:'待确认收款数量暂时无法加载',quickActions:this.data.quickActions.map(a=>a.key==='tuitionFinance'?{...a,badgeText:''}:a)})
    } finally {if(v===this._financeVersion)this._financeBusy=false}
  },
  async loadAccountPending() {
    if(this.data.currentRole==='admin')return this.loadFinancePending()
    if(!this.data.quickActions.some(a=>a.key==='personalAccount'))return
    const role=this.data.currentRole,token=wx.getStorageSync('token');if(this._accountBusy || !this._visible || this._unloaded || !['parent','admin'].includes(role) || getRoleFromStorage()!==role || !token)return
    const v=this._accountVersion=(this._accountVersion || 0)+1,current=()=>!this._unloaded && this._visible && v===this._accountVersion && this.data.currentRole===role && getRoleFromStorage()===role && wx.getStorageSync('token')===token
    this._accountBusy=true
    try{const r=await request({url:role==='admin'?'/system/eduTransaction/pending-count':'/miniapp/parent/account/pending-count',data:role==='parent'?{actionable:true}:{},timeout:15000});if(current())this.setData({accountPendingError:'',quickActions:this.data.quickActions.map(a=>a.key==='personalAccount'?{...a,badgeText:courseState.badgeText(Number(r.data))}:a)})}
    catch(e){if(current())this.setData({accountPendingError:'账户待处理数量暂时无法加载',quickActions:this.data.quickActions.map(a=>a.key==='personalAccount'?{...a,badgeText:''}:a)})}
    finally{if(v===this._accountVersion)this._accountBusy=false}
  },
  async loadParentTag() {
    const token=wx.getStorageSync('token'),roleVersion=this._roleLoadVersion,version=this._parentChildrenVersion=(this._parentChildrenVersion||0)+1
    this.setData({childLoading:true,childError:'',schedule:[],stats:roleProfiles.parent.stats})
    try {
      const r=await request({url:'/miniapp/parent/account'})
      if(this._unloaded||!this._visible||version!==this._parentChildrenVersion||roleVersion!==this._roleLoadVersion||this.data.currentRole!=='parent'||wx.getStorageSync('token')!==token)return
      const children=((r.data||{}).children||[]).map(c=>({...c,accountId:String(c.accountId)}))
      const selected=childContext.reconcile(children)
      this.setData({parentChildren:children,tag:'管理孩子信息'})
      this.displayChild(selected);await this.loadParentSchedule()
    } catch(e) {
      if(!this._unloaded&&this._visible&&version===this._parentChildrenVersion&&this.data.currentRole==='parent'&&wx.getStorageSync('token')===token)this.setData({currentChild:null,parentChildren:[],schedule:[],childError:'孩子资料加载失败，请重试',stats:roleProfiles.parent.stats})
    } finally {if(version===this._parentChildrenVersion&&!this._unloaded)this.setData({childLoading:false})}
  },
  displayChild(child) {
    const stats=child?[{label:'可用额度',value:String(Number(child.remainingCredits)-Number(child.reservedCredits)),suffix:''},{label:'已报课程',value:String(child.courseCount||0),suffix:'门'}]:roleProfiles.parent.stats
    this.setData({currentChild:child,stats,schedule:[],showChildPicker:false,parentScheduleError:''})
    this._parentScheduleVersion=(this._parentScheduleVersion||0)+1
  },
  toggleChildPicker(){if(this.data.currentRole==='parent'&&!this.data.roleSwitching&&!this.data.childLoading){if(this.data.childError){this.loadParentTag();return}this.setData({showChildPicker:!this.data.showChildPicker})}},
  chooseChild(e){
    if(this.data.currentRole!=='parent'||this.data.roleSwitching||this.data.childLoading)return
    const child=this.data.parentChildren.find(c=>c.accountId===String(e.currentTarget.dataset.id));if(!child)return
    childContext.select(child);this.displayChild(child);this.loadParentSchedule()
  },
  addChild(){if(this.data.currentRole==='parent'&&!this.data.roleSwitching&&!this.data.childLoading){this.setData({showChildPicker:false});wx.navigateTo({url:'/pages/parent-account/parent-account?create=1&returnHome=1'})}},

  async openRoleMenu() {
    if (this._unloaded || this._visible === false || this.data.roleSwitching || this._roleMenuOpen || this.data.roles.length < 2) return
    const roles = this.data.roles.slice()
    const token = wx.getStorageSync('token')
    const version = this._roleLoadVersion
    this._roleMenuOpen = true
    try {
      const choice = await new Promise(resolve => wx.showActionSheet({
        itemList: roles.map(role => role.name + (role.key === this.data.currentRole ? '（当前）' : '')),
        success: resolve,
        fail: () => resolve(null)
      }))
      if (!choice || this._unloaded || this._visible === false || !token || token !== wx.getStorageSync('token') || version !== this._roleLoadVersion) return
      const role = roles[choice.tapIndex]
      if (role && role.key !== this.data.currentRole) await this.switchRole({ currentTarget: { dataset: { role: role.key } } })
    } finally { this._roleMenuOpen = false }
  },

  async switchRole(e) {
    if (this._unloaded || this.data.roleSwitching) return
    const role = e.currentTarget.dataset.role
    if (!access.options().some(item => item.key === role)) {
      wx.showToast({ title: '当前账号未获此身份授权', icon: 'none' }); return
    }
    this.setData({ roleSwitching: true, quickActions: [], stats: [], schedule: [] })
    try {
      await this.applyLoginRole()
      if (!this._unloaded && this.data.roles.some(item => item.key === role) && access.select(role)) await this.applyLoginRole()
    } finally { if (!this._unloaded) this.setData({ roleSwitching: false }) }
  },
  logout() {
    this.stopCoursePendingRefresh(); this.stopAccountRefresh()
    ;['token', 'roles', 'userInfo', 'devSessionVersion'].forEach(k => wx.removeStorageSync(k))
    Object.assign(getApp().globalData, { token: '', roles: [], permissions: [], userInfo: null })
    wx.reLaunch({ url: '/pages/register/register?manualLogin=1' })
  },

  switchTeacher() {
    if (!this._unloaded && this.data.developmentLoginEnabled) wx.navigateTo({ url: '/pages/register/register?selectTeacher=1' })
  },

  switchParent() {
    if(!this._unloaded && this.data.developmentLoginEnabled && !this.data.roleSwitching && this.data.currentRole==='parent')wx.navigateTo({url:'/pages/register/register?selectParent=1'})
  },

  getWxLoginCode() {
    return new Promise((resolve) => {
      wx.login({
        success(res) {
          resolve(res.code || 'mock')
        },
        fail() {
          resolve('mock')
        }
      })
    })
  },

  handleStat(e) {
    if (this._unloaded || this.data.roleSwitching || this.data.currentRole !== 'teacher' || getRoleFromStorage() !== 'teacher') return
    const stat = this.data.stats.find(item => item.key === e.currentTarget.dataset.key)
    if (stat && stat.route) wx.navigateTo({ url: stat.route })
  },

  openAttendanceReview() {
    const role = this.data.currentRole
    if (this._unloaded || this.data.roleSwitching || role !== getRoleFromStorage() ||
        !['education', 'admin', 'business_admin'].includes(role) || !this.data.attendanceReviewCount) return
    wx.navigateTo({ url: '/pages/attendance-todos/attendance-todos' })
  },

  handleAction(e) {
    const route = e.currentTarget.dataset.route
    const title = e.currentTarget.dataset.title
    const disabled = e.currentTarget.dataset.disabled
    if (this._unloaded || this.data.roleSwitching || !access.actions(this.data.quickActions, this.data.currentRole).some(a => a.route === route && a.title === title)) return
    if (disabled) {
      wx.showToast({
        title: `${title}已暂时关闭`,
        icon: 'none'
      })
      return
    }
    if (route) {
      if(this.data.currentRole==='parent'&&['课程报名','我的课程','出勤记录','我的作业','我的缴费','我的收据','退费记录'].includes(title)){if(this.data.childLoading||this.data.childError){wx.showToast({title:'请先加载孩子资料',icon:'none'});return}if(!this.data.currentChild){this.addChild();return}wx.navigateTo({url:childContext.url(route)})}else wx.navigateTo({ url: route })
      return
    }

    wx.showToast({
      title: `${title}暂未开放`,
      icon: 'none'
    })
  }
})
