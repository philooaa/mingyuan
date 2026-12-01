const { request } = require('../../utils/request')
const { formatDate, parseDate, addDays } = require('../../utils/course-calendar')
const base = '/system/schedule/single'
const optionsUrl = '/miniapp/staff/schedule/options'
const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const actionLabels = {
  SUBMIT: '提交预约', CONFIRM: '确认接课', REJECT: '拒绝预约', REQUEST_CANCEL: '申请取消',
  APPROVE_CANCEL: '同意取消', REJECT_CANCEL: '驳回取消', COMPLETE: '确认课程完成'
}
const draft = () => ({ courseClassName: '', gradeName: '', unitPrice: '', lessonCount: '1', classroomId: null, classroomLabel: '' })
const flag = value => value === true || value === 1 || value === '1'
const same = (a, b) => String(a) === String(b)
const paramsFor = teacher => teacher ? { teacherId: teacher.userId } : {}

Page({
  data: {
    tab: 'slots', teachers: [], grades: [], teacher: null, profile: {},
    date: '', day: '', days: [], slots: [], visibleSlots: [], pendingCount: 0,
    selected: null, draft: draft(), editing: null, courses: [], bookings: [], bookingCourse: null,
    action: null, history: null, loading: false, saving: false, error: '', formError: ''
  },
  onLoad(options = {}) {
    this._token = wx.getStorageSync('token')
    if (/^[1-9]\d*$/.test(options.teacherId || '')) this._teacherId = options.teacherId
    const date = formatDate(new Date())
    this.setData({ date, day: date, tab: this._teacherId ? 'courses' : 'slots' })
  },
  onShow() {
    this._visible = true
    if (!this.current()) {
      this.setData({ error: '请使用管理员账号进入一对一管理。' })
      return
    }
    if (this.data.saving) {
      this._refreshAfterWrite = true
      return
    }
    return this.load()
  },
  onHide() {
    this._visible = false
    this._loadVersion = (this._loadVersion || 0) + 1
    this._searchVersion = (this._searchVersion || 0) + 1
    this.setData({ selected: null, action: null, history: null })
  },
  onPullDownRefresh() {
    return Promise.resolve(this.load()).finally(() => wx.stopPullDownRefresh())
  },
  current() {
    return this._visible && this._token && this._token === wx.getStorageSync('token') &&
      (wx.getStorageSync('roles') || []).includes('admin')
  },
  async load() {
    if (!this.current() || this.data.saving) return
    const version = this._loadVersion = (this._loadVersion || 0) + 1
    const valid = () => this.current() && version === this._loadVersion
    this.setData({ courses: [], bookings: [], loading: true, error: '', selected: null, visibleSlots: [], slots: [], days: [], pendingCount: 0 })
    try {
      if (!this._optionsLoaded) {
        const { data = {} } = await request({ url: optionsUrl })
        if (!valid()) return
        const teachers = (data.teachers || []).map(t => ({ userId: t.userId, label: t.realName || t.nickName || t.userName }))
        const grades = (data.grades || []).map(g => ({ value: g.value || g.dictLabel, label: g.label || g.dictLabel }))
        this.setData({ teachers, grades, teacher: teachers.find(t => same(t.userId, this._teacherId)) || null })
        this._optionsLoaded = true
      }
      const { tab, teacher, date, editing, bookingCourse } = this.data
      const params = paramsFor(teacher)
      if (tab === 'slots' && teacher) {
        const [profile, availability] = await Promise.all([
          request({ url: base + '/profile', data: params }),
          request({ url: base + '/availability', data: { ...params, date, ...(editing ? { excludeId: editing.scheduleId } : {}) } })
        ])
        if (!valid()) return
        const { cells = [], pendingScheduleCount = 0 } = availability.data || {}
        const slots = cells.map((cell, index) => ({
          ...cell, index, canPublish: flag(cell.canPublish),
          classrooms: (cell.classrooms || []).map(room => ({ ...room, label: [room.campusName, room.classroomName].filter(Boolean).join(' · ') }))
        }))
        const days = [...new Set(slots.map(cell => cell.date))].map(value => ({
          value, label: weekdays[parseDate(value).getDay()], short: value.slice(5)
        }))
        this.setData({ profile: profile.data || {}, slots, days, pendingCount: pendingScheduleCount })
        this.showDay(days.some(d => d.value === date) ? date : days[0]?.value)
      } else if (tab === 'courses') {
        const { data = [] } = await request({ url: base + '/courses', data: params })
        if (valid()) this.setData({ courses: data })
      } else if (tab === 'bookings') {
        const data = { ...params, ...(bookingCourse ? { scheduleId: bookingCourse.scheduleId } : {}) }
        const res = await request({ url: base + '/bookings', data })
        if (!valid()) return
        this.setData({ bookings: (res.data || []).map(booking => {
          const pendingCancel = same(booking.cancelRequestStatus, 1)
          const status = flag(booking.lessonCompleted) ? '已完成' : pendingCancel ? '取消待处理' :
            ({ '0': '待确认', '1': '已确认', '2': '已取消', '3': '已拒绝' }[booking.enrollmentStatus] || '待核对')
          let actions = []
          if (!flag(booking.lessonCompleted)) {
            if (flag(booking.canProcess) && pendingCancel) actions = ['APPROVE_CANCEL', 'REJECT_CANCEL']
            else if (flag(booking.canProcess) && same(booking.enrollmentStatus, 0)) actions = ['CONFIRM', 'REJECT']
            else if (flag(booking.canComplete)) actions = ['COMPLETE']
          }
          return { ...booking, status, actions: actions.map(value => ({ value, label: actionLabels[value] })) }
        }) })
      }
    } catch (error) {
      if (valid()) this.setData({ error: error.message || '加载失败，请重试。' })
    } finally {
      if (valid()) this.setData({ loading: false })
    }
  },
  switchTab(e) {
    const { tab } = e.currentTarget.dataset
    if (!this.current() || this.data.saving || tab === this.data.tab) return
    this.setData({ tab, bookingCourse: null, formError: '' })
    return this.load()
  },
  pickTeacher(e) {
    if (!this.current() || this.data.saving) return
    const teacher = this.data.teachers[e.detail.value]
    if (!teacher) return
    this.setData({ teacher, editing: null, bookingCourse: null, draft: draft(), formError: '' })
    return this.load()
  },
  clearTeacher() {
    if (!this.current() || this.data.saving) return
    this.setData({ teacher: null, editing: null, bookingCourse: null, draft: draft(), formError: '' })
    return this.load()
  },
  changeDate(e) {
    if (!this.current() || this.data.saving || !parseDate(e.detail.value)) return
    this.setData({ date: e.detail.value, formError: '' })
    return this.load()
  },
  moveWeek(e) {
    if (!this.current() || this.data.saving) return
    const amount = Number(e.currentTarget.dataset.days)
    const date = formatDate(addDays(parseDate(this.data.day || this.data.date), amount))
    return this.changeDate({ detail: { value: date } })
  },
  showDay(day) {
    this.setData({ day: day || '', visibleSlots: this.data.slots.filter(cell => cell.date === day) })
  },
  pickDay(e) {
    if (this.data.loading || this.data.saving) return
    const { day } = e.currentTarget.dataset
    this.setData({ date: day })
    this.showDay(day)
  },
  pickSlot(e) {
    if (!this.current() || this.data.loading || this.data.saving || this.data.error) return
    const selected = this.data.slots[e.currentTarget.dataset.index]
    if (!selected || !selected.canPublish || selected.index === this.data.selected?.index) return
    this.setData({ selected, draft: { ...this.data.draft, classroomId: null, classroomLabel: '' }, formError: '' },
      () => wx.pageScrollTo({ selector: '#single-course-form', duration: 220 }))
  },
  pickClassroom(e) {
    const classroom = this.data.selected?.classrooms[e.detail.value]
    if (!this.data.saving && classroom) this.setData({ draft: { ...this.data.draft, classroomId: classroom.classroomId, classroomLabel: classroom.label } })
  },
  pickGrade(e) {
    const grade = this.data.grades[e.detail.value]
    if (!this.data.saving && grade) this.setData({ draft: { ...this.data.draft, gradeName: grade.value } })
  },
  inputDraft(e) {
    if (this.data.saving) return
    this.setData({ draft: { ...this.data.draft, [e.currentTarget.dataset.key]: e.detail.value } })
  },
  saveCourse() {
    const { selected, teacher, editing, profile, draft: form } = this.data
    if (!selected || !teacher || !this.current() || this.data.saving || this.data.loading || this.data.error) return
    if (!profile.teacherSubject) return this.setData({ formError: '请先配置教师的授课学科。' })
    if (!form.courseClassName.trim() || !form.gradeName || !form.classroomId) {
      return this.setData({ formError: '请填写课程名称，并选择年级和教室。' })
    }
    const price = String(form.unitPrice).trim()
    if ((!editing || price) && (!/^\d+(\.\d{1,2})?$/.test(price) || Number(price) <= 0)) {
      return this.setData({ formError: '请输入大于 0 的课时单价，最多保留两位小数。' })
    }
    const lessonCount = Number(form.lessonCount)
    const max = editing ? 523 : 52
    if (!Number.isInteger(lessonCount) || lessonCount < 1 || lessonCount > max) return this.setData({ formError: '讲数须为 1 至 ' + max + ' 的整数。' })
    const body = {
      teacherId: teacher.userId, classroomId: form.classroomId, courseClassName: form.courseClassName.trim(),
      gradeName: form.gradeName, unitPrice: price || null, startDate: selected.date, timeSlot: selected.timeSlot, lessonCount
    }
    return this.writeCourse({ url: base + '/courses' + (editing ? '/' + editing.scheduleId : ''), method: editing ? 'PUT' : 'POST', data: body },
      editing ? '已保存调整' : '课程已发布', { tab: 'courses', editing: null, draft: draft() })
  },
  editCourse(e) {
    const course = this.findCourse(e)
    if (!course?.canEdit || this.data.saving) return
    const teacher = this.data.teachers.find(t => same(t.userId, course.teacherId))
    if (!teacher) return this.setData({ formError: '该课程的原教师已不在可选名单中。' })
    this.setData({
      tab: 'slots', teacher, editing: course, date: course.startDate || formatDate(new Date()), formError: '',
      draft: { ...draft(), courseClassName: course.courseClassName, gradeName: course.gradeName, unitPrice: String(course.unitPrice ?? ''), lessonCount: String(course.plannedLessonCount || 1) }
    })
    return this.load()
  },
  cancelEdit() {
    if (this.data.saving) return
    this.setData({ editing: null, draft: draft(), formError: '' })
    return this.load()
  },
  findCourse(e) {
    return this.data.courses.find(course => same(course.scheduleId, e.currentTarget.dataset.id))
  },
  openCourseAction(e) {
    const course = this.findCourse(e)
    const { mode } = e.currentTarget.dataset
    if (!this.current() || this.data.saving || this.data.loading || !course) return
    if (mode === 'append' ? !course.canAppendLessons : !course.registrationDates?.length) return
    this._searchVersion = (this._searchVersion || 0) + 1
    this.setData({ formError: '', action: { mode, course, lessonCount: '1', keyword: '', student: null, dates: [], students: [], settlementMethod: 'C', searching: false } })
  },
  closeCourseAction() {
    if (!this.data.saving) this.setData({ action: null, formError: '' })
  },
  inputAction(e) {
    const action = this.data.action
    if (!action || this.data.saving) return
    this.setData({ action: { ...action, [e.currentTarget.dataset.key]: e.detail.value } })
  },
  inputStudent(e) {
    const action = this.data.action
    if (!action || this.data.saving) return
    this._searchVersion++
    this.setData({ action: { ...action, keyword: e.detail.value, student: null, students: [], searching: false, searched: false } })
  },
  async searchStudents() {
    const action = this.data.action
    if (!this.current() || !action || this.data.saving || action.searching) return
    const keyword = action.keyword.trim()
    if (keyword.length < 2) return this.setData({ formError: '请输入至少两个字或数字。' })
    const version = ++this._searchVersion
    const valid = () => this.current() && this.data.action && version === this._searchVersion
    this.setData({ formError: '', action: { ...action, searching: true } })
    try {
      const { data = [] } = await request({ url: base + '/student-options', data: { keyword } })
      if (valid()) this.setData({ action: { ...this.data.action, students: data, searched: true, searching: false } })
    } catch (error) {
      if (valid()) this.setData({ formError: error.message || '查询失败，请重试。', action: { ...this.data.action, searching: false } })
    }
  },
  pickStudent(e) {
    const action = this.data.action
    const student = action?.students.find(option => same(option.accountId, e.currentTarget.dataset.id))
    if (student && !this.data.saving) this.setData({ action: { ...action, student } })
  },
  pickRegistrationDates(e) {
    const action = this.data.action
    if (!action || this.data.saving) return
    const dates = action.course.registrationDates.filter(date => e.detail.value.includes(date))
    this.setData({ action: { ...action, dates } })
  },
  saveCourseAction() {
    const action = this.data.action
    if (!action || this.data.saving || !this.current()) return
    const { mode, course, student, dates, settlementMethod } = action
    if (mode === 'append') {
      const lessonCount = Number(action.lessonCount)
      if (!Number.isInteger(lessonCount) || lessonCount < 1 || lessonCount > 52) return this.setData({ formError: '请输入 1 至 52 的整数讲数。' })
      return this.writeCourse({ url: base + '/courses/' + course.scheduleId + '/lessons', method: 'POST', data: { expectedEndDate: course.endDate, lessonCount } },
        '课次已追加', { action: null })
    }
    if (!student || !dates.length || dates.length > 52) return this.setData({ formError: '请选择学生档案和 1 至 52 个课次。' })
    return this.writeCourse({ url: base + '/courses/' + course.scheduleId + '/bookings', method: 'POST', data: { accountId: student.accountId, dates, settlementMethod } },
      '已登记，等待确认', { action: null })
  },
  async withdraw(e) {
    const course = this.findCourse(e)
    if (!this.current() || !course?.canWithdraw || this.data.loading || this.data.saving) return
    const { confirm } = await wx.showModal({ title: '撤回课程', content: '撤回「' + course.courseClassName + '」后将停止开放报名，历史记录会保留。' })
    if (confirm && this.data.courses.includes(course)) return this.writeCourse({ url: base + '/courses/' + course.scheduleId + '/withdraw', method: 'POST' }, '课程已撤回')
  },
  viewBookings(e) {
    const bookingCourse = this.findCourse(e)
    if (!bookingCourse || this.data.saving) return
    this.setData({ bookingCourse, tab: 'bookings', formError: '' })
    return this.load()
  },
  clearBookingCourse() {
    if (this.data.saving) return
    this.setData({ bookingCourse: null })
    return this.load()
  },
  async handleBooking(e) {
    const { id, value } = e.currentTarget.dataset
    const booking = this.data.bookings.find(row => same(row.enrollmentId, id))
    if (!this.current() || this.data.saving || this.data.loading || !booking?.actions.some(action => action.value === value)) return
    const needsReason = ['REJECT', 'APPROVE_CANCEL', 'REJECT_CANCEL'].includes(value)
    const result = await wx.showModal({
      title: actionLabels[value], editable: needsReason, placeholderText: '请输入处理原因',
      content: needsReason ? '' : value === 'COMPLETE' ? '确认到课后，课包将按报名记录正式扣次。' : '确认接受本次预约？'
    })
    if (!result.confirm || !this.data.bookings.includes(booking)) return
    const reason = (result.content || '').trim()
    if (needsReason && (!reason || reason.length > 255)) return this.setData({ formError: '请填写 1 至 255 字的处理原因。' })
    const url = base + '/bookings/' + booking.enrollmentId
    return this.writeCourse(value === 'COMPLETE' ? { url: url + '/complete', method: 'POST' } :
      { url: url + '/decision', method: 'POST', data: { action: value, reason } }, '预约已更新')
  },
  async showHistory(e) {
    if (!this.current() || this.data.saving) return
    const id = e.currentTarget.dataset.id
    if (!this.data.bookings.some(row => same(row.enrollmentId, id))) return
    this.setData({ history: { id, loading: true, rows: [] } })
    try {
      const { data = [] } = await request({ url: base + '/bookings/' + id + '/history' })
      if (this.current() && this.data.history?.id === id) this.setData({ history: { id, rows: data.map((row, index) => ({ ...row, index, label: actionLabels[row.action] || row.action })) } })
    } catch (error) {
      if (this.current() && this.data.history?.id === id) this.setData({ history: { id, rows: [], error: error.message || '加载失败。' } })
    }
  },
  closeHistory() {
    this.setData({ history: null })
  },
  async writeCourse(options, title, changes = {}) {
    if (!this.current() || this.data.loading || this.data.saving) return
    this.setData({ saving: true, formError: '' })
    let refresh = false
    try {
      await request(options)
      if (this.current()) {
        this.setData(changes)
        wx.showToast({ title, icon: 'success' })
        refresh = true
      }
    } catch (error) {
      if (this.current()) {
        if (error.uncertain) {
          this.setData({ formError: '操作结果待核对，请刷新列表确认。', action: null })
          refresh = true
        } else this.setData({ formError: error.message || '操作失败，请重试。' })
      }
    } finally {
      if (this._token === wx.getStorageSync('token')) {
        this.setData({ saving: false })
        if (refresh || this._refreshAfterWrite) {
          this._refreshAfterWrite = false
          await this.load()
        }
      }
    }
  }
})
