var weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

function clean(value) {
  var text = value == null ? '' : ('' + value).trim()
  if (['—', '-', '未配置', '待配置', '待识别', '未识别', '待补充'].indexOf(text) >= 0) return ''
  return text
}

function weekdayForDate(value) {
  var parts = clean(value).slice(0, 10).split('-')
  if (parts.length !== 3) return ''
  var year = +parts[0], month = +parts[1], day = +parts[2]
  if (!(year > 0 && month >= 1 && month <= 12 && day >= 1)) return ''
  var leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0)
  var lengths = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
  if (day > lengths[month - 1]) return ''
  // Gregorian civil weekday, independent of the device's time zone.
  var monthOffsets = [0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4]
  if (month < 3) year--
  return weekdays[(year + Math.floor(year / 4) - Math.floor(year / 100) + Math.floor(year / 400) + monthOffsets[month - 1] + day) % 7]
}

function courseDisplay(course, date) {
  if (!course) return ''
  var year = clean(course.courseYear) || clean(course.year)
  var period = clean(course.periodName)
  if (period === '周天' || period === '周7') period = '周日'
  var isWeekday = weekdays.indexOf(period) >= 0
  var weekday = weekdayForDate(date === false ? null : (date || course.classDate)) || (isWeekday ? period : '')
  if (!weekday && (course.classPattern === 'WEEKLY' || (course.startDate && course.startDate === course.endDate))) {
    weekday = weekdayForDate(course.startDate)
  }
  if (!weekday && period) {
    var startWeekday = weekdayForDate(course.startDate)
    if (startWeekday) weekday = startWeekday + '开课'
  }
  var values = [year && (year.slice(-1) === '年' ? year : year + '年'), clean(course.termName), weekday, isWeekday ? '' : period]
  var shown = []
  for (var i = 0; i < values.length; i++) if (values[i]) shown.push(values[i])
  return shown.join(' · ')
}

module.exports = { courseDisplay }
