const labels = { attendance: '班课人次提成', classes: '班课课时费', singles: '一对一课时费' }
function cents(value) {
  const match = /^(-?)(\d+)(?:\.(\d{1,2}))?$/.exec(String(value == null ? 0 : value))
  if (!match) throw new Error('明细金额或课时格式异常，请刷新核对')
  const result = Number(match[2]) * 100 + Number((match[3] || '').padEnd(2, '0'))
  if (!Number.isSafeInteger(result)) throw new Error('明细金额超出可核对范围')
  return match[1] ? -result : result
}
function fixed(value) {
  const absolute = Math.abs(value)
  return (value < 0 ? '-' : '') + Math.floor(absolute / 100) + '.' + String(absolute % 100).padStart(2, '0')
}
function count(value) {
  const result = Number(value || 0)
  if (!Number.isSafeInteger(result) || result < 0) throw new Error('签到人次异常，请刷新核对')
  return result
}
function dateText(date) {
  return [date.getFullYear(), String(date.getMonth() + 1).padStart(2, '0'), String(date.getDate()).padStart(2, '0')].join('-')
}
function courseFee(record, keys) { return keys.reduce((sum, key) => sum + cents(record[key + 'Amount']), 0) }

// Derived read-only views of the existing approved attendance and payable lesson rows.
// The backend numbers the whole course before filtering the payroll month.
function buildSalaryComponent(detail, type) {
  if (!labels[type]) throw new Error('未知工资明细类型')
  const record = detail.record || {}, result = { type, title: labels[type] + '明细', month: record.salaryMonth, groups: [], error: '' }
  try {
    const month = String(record.salaryMonth || '')
    if (!/^\d{4}-\d{2}$/.test(month)) throw new Error('工资月份异常，请刷新核对')
    const [year, number] = month.split('-').map(Number)
    if (year < 2000 || year > 2100 || number < 1 || number > 12) throw new Error('工资月份异常，请刷新核对')
    if (detail.lessonDetailsError) throw new Error(detail.lessonDetailsError)
    const source = detail.lessonDetails
    if (!source || !Array.isArray(source.weeks)) throw new Error('逐讲明细未加载，请刷新工资明细')
    const groups = new Map()
    const seen = new Set()
    for (const week of source.weeks) {
      if (!Array.isArray(week.lessons)) throw new Error('逐讲数据不完整，请刷新核对')
      for (const lesson of week.lessons) {
        const single = String(lesson.classMode) === '2'
        if (type === 'singles' ? !single : single) continue
        if (type === 'classes' && lesson.payBasis === 'ATTENDANCE_ONLY') continue
        const attended = count(lesson.attendedCount)
        if (type === 'attendance' && !attended) continue
        const text = String(lesson.classDate || '').slice(0, 10), date = new Date(text + 'T00:00:00')
        if (dateText(date) !== text || !text.startsWith(month + '-')) throw new Error('明细月份与工资月份不一致，请刷新核对')
        const rawNumber = lesson.displayLessonNo || lesson.lessonNo
        const hasNumber = rawNumber != null && String(rawNumber).trim() !== ''
        const lectureNo = hasNumber ? Number(rawNumber) : null
        if (hasNumber && (!Number.isSafeInteger(lectureNo) || lectureNo <= 0)) throw new Error('课程讲次异常，请刷新核对')
        const groupKey = hasNumber ? 'lecture:' + lectureNo : 'date:' + text
        if (!groups.has(groupKey)) groups.set(groupKey, { key: groupKey, lectureNo,
          label: hasNumber ? '第 ' + lectureNo + ' 讲' : (type === 'singles' ? '单次课程（未编号）' : '课次未编号'),
          start: text, end: text, rows: [], count: 0, hoursCents: 0, amountCents: 0 })
        const group = groups.get(groupKey)
        if (text < group.start) group.start = text
        if (text > group.end) group.end = text
        const key = String(lesson.key || [lesson.scheduleId, text, lesson.startTime].join(':'))
        if (!group || seen.has(key)) throw new Error('逐讲明细存在重复或异常日期，请刷新核对')
        seen.add(key)
        const field = type === 'attendance' ? 'attendanceCommission' : 'amount'
        if (lesson[field] == null || type !== 'attendance' && lesson.billingHours == null) throw new Error('逐讲金额或课时缺失，请刷新核对')
        const amount = cents(lesson[field]), hours = type === 'attendance' ? 0 : cents(lesson.billingHours)
        group.rows.push({ ...lesson, lessonNo: lectureNo, amountText: fixed(amount) })
        group.count += attended; group.amountCents += amount; group.hoursCents += hours
      }
    }
    let totalAmount = 0, totalHours = 0, totalCount = 0
    const ordered = [...groups.values()].sort((a, b) => {
      if (a.lectureNo != null && b.lectureNo != null) return a.lectureNo - b.lectureNo
      if (a.lectureNo != null || b.lectureNo != null) return a.lectureNo != null ? -1 : 1
      return a.start.localeCompare(b.start)
    })
    for (const group of ordered) {
      group.rows.sort((a, b) => (a.classDate + (a.startTime || '')).localeCompare(b.classDate + (b.startTime || '')))
      totalAmount += group.amountCents; totalHours += group.hoursCents; totalCount += group.count
      result.groups.push({ ...group, amount: fixed(group.amountCents), hours: fixed(group.hoursCents) })
    }
    const expected = type === 'attendance' ? source.automaticAttendanceCommission : type === 'classes' ? source.classLessonAmount : source.oneToOneLessonAmount
    if (expected != null && cents(expected) !== totalAmount || type === 'attendance' && source.automaticAttendanceCount != null && count(source.automaticAttendanceCount) !== totalCount)
      throw new Error('逐讲合计与自动汇总不一致，请刷新核对')
    const saved = type === 'attendance' ? cents(record.classAttendanceCommission) : type === 'classes'
      ? courseFee(record, ['primaryClass', 'jhClass', 'specialClass']) : courseFee(record, ['primary1on1', 'junior1on1', 'senior1on1'])
    Object.assign(result, { amount: fixed(totalAmount), hours: fixed(totalHours), count: totalCount, savedAmount: fixed(saved),
      savedCount: count(record.classAttendanceCount), unitPrice: fixed(cents(record.classAttendanceUnitPrice)),
      manual: !!(detail.attendance || {}).manual, confirmed: String(record.confirmStatus) === '1',
      differs: saved !== totalAmount || type === 'attendance' && count(record.classAttendanceCount) !== totalCount })
  } catch (error) { result.error = error.message; result.groups = [] }
  return result
}
module.exports = { buildSalaryComponent }
