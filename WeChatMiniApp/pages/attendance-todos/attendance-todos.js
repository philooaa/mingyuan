const { request, todoRoute } = require('../../utils/attendance-workflow')
const access = require('../../utils/access')
const filters = require('../../utils/attendance-filters')
const submittedLabels = { FINAL: '已确认', PENDING_FINAL: '已签到', PENDING_FIRST: '已签到' }
const bookingLabels = { NO_BOOKING: '待登记学员', BOOKING_PENDING: '待确认报名' }

function teacherLesson(item) {
  const submittedLabel = submittedLabels[item.stage]
  return {
    ...item,
    shortClassDate: (item.classDate || '').slice(5),
    attendanceLabel: submittedLabel || bookingLabels[item.stage] || '待签到',
    bookingRequired: !!bookingLabels[item.stage],
    attendanceTone: item.stage === 'FINAL' ? 'lesson-confirmed' : submittedLabel ? 'lesson-signed' : 'lesson-pending'
  }
}
Page({
  data: { ...filters.state(), reviewByLesson:true, courseId:'', matchedCourses:[], quarters:filters.quarters, quarter:'当季', attendanceFilters: {}, filterDate: '', items: [], count: 0, totalCount: 0, overdueCount: 0,pendingSignCount:0,signedCount:0,confirmedCount:0, error: '', loading: false, role: '' },
  onShow() { this._active = true; return this.load() },
  onHide() { this._active = false },
  onUnload() { this._active = false },
  onPullDownRefresh() { return this.load().finally(() => wx.stopPullDownRefresh()) },
  async load() {
    const token = wx.getStorageSync('token'), role = access.selected(), version = this._version = (this._version || 0) + 1
    if (this.data.role !== role) this.setData({ attendanceFilters: {}, filterDate: '', courseId:'', quarter:'当季' })
    this._items = []
    this.setData({ loading: true, items: [], count: 0, totalCount: 0, overdueCount: 0, error: '', role })
    try {
      const r = await request({ url: '/miniapp/attendance/todos', data: role === 'teacher' ? {role,allLessons:true} : {role} })
      if (this._active && token === wx.getStorageSync('token') && version === this._version && role === access.selected()) {
        this._items = ((r.data || {}).items || []).map(item => ({ ...item, rowKey: `${item.scheduleId}:${item.classDate}` }))
        this._courses = (r.data || {}).courses || []
        this.applyFilters()
      }
    } catch (e) { if (this._active && version === this._version) this.setData({ error: e.message }) }
    finally { if (version === this._version) this.setData({ loading: false }) }
  },
  applyFilters() {
    const all = this._items || [], teacher = this.data.role === 'teacher'
    const selected=this.data.attendanceFilters
    const courses = this._courses || []
    const terms = filters.currentTerms()
    const filterState = filters.state(teacher ? courses : all, selected, teacher, true)
    const inQuarter = (row, dates) => filters.matchesQuarter(row, dates, this.data.quarter, terms)
    let matchedCourses = []
    if (teacher) {
      const datesByCourse = new Map()
      if (this.data.quarter !== '全部') for (const item of all) {
        if (!item.classDate) continue
        const key = String(item.scheduleId)
        if (!datesByCourse.has(key)) datesByCourse.set(key, [])
        datesByCourse.get(key).push(item.classDate.slice(0, 10))
      }
      matchedCourses = courses.filter(course => filters.matches(course, selected, true) &&
        inQuarter(course, datesByCourse.get(String(course.scheduleId)) || []))
    }
    const courseId=this.data.courseId
    const items=teacher
      ? all.filter(item => courseId && String(item.scheduleId) === courseId)
        .sort((a,b) => String(a.classDate || '').localeCompare(String(b.classDate || '')) || (a.displayLessonNo || a.lessonNo) - (b.displayLessonNo || b.lessonNo))
        .map(teacherLesson)
      : all.filter(item => filters.matches(item, selected, false, true) && inQuarter(item, item.classDate ? [item.classDate.slice(0, 10)] : []))
    this.setData({...filterState, currentQuarterLabel:terms.map(term => term.name).join(' / '),
      matchedCourses,items,count:items.length,totalCount:teacher?items.length:all.length,
      overdueCount:items.filter(item=>item.overdue).length,
      pendingSignCount:teacher?items.filter(item=>item.attendanceLabel==='待签到').length:0,
      signedCount:teacher?items.filter(item=>item.attendanceLabel==='已签到').length:0,
      confirmedCount:teacher?items.filter(item=>item.attendanceLabel==='已确认').length:0})
  },
  chooseCourse(e) {
    const course=this.data.matchedCourses[Number(e.currentTarget.dataset.index)]
    if(!course)return
    this.setData({courseId:String(course.scheduleId),courseTitle:course.courseName,activeCourse:course,courseTime:course.timeSlot||''})
    this.applyFilters()
  },
  backToCourses() {
    this.setData({courseId:''})
    this.applyFilters()
  },
  onQuarterFilter(e) {
    const quarter = e.currentTarget.dataset.quarter
    if (!filters.quarters.includes(quarter) || quarter === this.data.quarter) return
    this.setData({ quarter, ...(quarter === '当季' ? { attendanceFilters: { ...this.data.attendanceFilters, year: '' } } : {}) })
    this.applyFilters()
  },
  onAttendanceFilter(e) {
    const selected = filters.change(this.data, e)
    const historicalYear = e.currentTarget.dataset.field === 'year' && selected.year && this.data.quarter === '当季'
    this.setData({ attendanceFilters: selected, ...(historicalYear ? { quarter: '全部' } : {}) })
    this.applyFilters()
  },
  onDateFilter(e) { this.setData({ filterDate: e.detail.value }); this.applyFilters() },
  resetAttendanceFilters() { this.setData({ attendanceFilters: {}, filterDate: '',courseId:'',quarter:'当季' }); this.applyFilters() },
  open(e) {
    const item = this.data.items[e.currentTarget.dataset.index]
    if (item && !item.bookingRequired && this._active && this.data.role === access.selected()) wx.navigateTo({ url: todoRoute(item, this.data.role) })
  }
})
