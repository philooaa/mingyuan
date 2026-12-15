const { compareGrades } = require('./grade-order')
const { seasonOptions, matchesSeason } = require('./course-term-filter')
// Match the established education dictionary order.
const subjects = ['语文','数学','英语','政治','历史','地理','物理','化学','生物']
function compareSubjects(a,b) {
  const rank = name => subjects.includes(name) ? subjects.indexOf(name) : subjects.length
  return rank(a) - rank(b) || a.localeCompare(b,'zh-CN')
}
const labels = { subjectName: '全部学科', gradeName: '全部年级', teacherName: '全部老师' }
const reviewLabels = {year:'全部年份',termName:'全部季度',lessonNo:'全部讲次',gradeName:'全部年级',teacherName:'全部教师'}
const teacherLabels = {year:reviewLabels.year,lessonNo:reviewLabels.lessonNo,gradeName:reviewLabels.gradeName,classMode:'全部课程'}
const classModes = ['班课','一对一']
function filterValue(row, field) {
  if (field === 'classMode') return classModes[String(row.classMode) === '2' ? 1 : 0]
  const value = field === 'lessonNo' ? (row.displayLessonNo || row.lessonNo) : row[field]
  return String(value || '').trim()
}
function state(rows = [], selected = {}, teacher = false, review = false) {
  const fields = teacher ? teacherLabels : review ? reviewLabels : labels
  const filterOptions = {}, filterIndexes = {}
  for (const field of Object.keys(fields)) {
    const values = field === 'classMode' ? classModes : [...new Set(rows.map(row => filterValue(row, field)).filter(Boolean))].sort(field === 'gradeName' ? compareGrades : field === 'subjectName' ? compareSubjects : (a,b) => a.localeCompare(b,'zh-CN',{numeric:true}))
    filterOptions[field] = [fields[field], ...values]
    filterIndexes[field] = Math.max(0, filterOptions[field].indexOf(selected[field]))
  }
  return { filterOptions, filterIndexes }
}
function matches(row, selected = {}, teacher = false, review = false) {
  return (!selected.filterDate || String(row.classDate || '').slice(0,10) === selected.filterDate) && Object.keys(teacher ? teacherLabels : review ? reviewLabels : labels).every(field => !selected[field] || filterValue(row, field) === selected[field])
}
function change(data, event) {
  const field = event.currentTarget.dataset.field
  if (!Object.prototype.hasOwnProperty.call(data.role === 'teacher' ? teacherLabels : data.reviewByLesson ? reviewLabels : labels,field)) return data.attendanceFilters
  const index = Number(event.detail.value), value = data.filterOptions[field][index]
  return value === undefined ? data.attendanceFilters : { ...data.attendanceFilters, [field]: index ? value : '' }
}
const quarters = ['当季', '全部', '春季', '暑假', '秋季', '寒假']

function schoolTerms(year) {
  return [
    { name: '春季', start: `${year}-02-01`, end: `${year}-06-14` },
    { name: '暑假', start: `${year}-06-14`, end: `${year}-09-01` },
    { name: '秋季', start: `${year}-09-01`, end: `${year + 1}-02-01` },
    { name: '寒假', start: `${year}-01-01`, end: `${year}-03-01` }
  ]
}

function termsOn(date) {
  const year = Number(date.slice(0, 4))
  return [...schoolTerms(year), ...schoolTerms(year - 1)].filter(term => term.start <= date && date < term.end)
    .sort((a, b) => quarters.indexOf(a.name) - quarters.indexOf(b.name))
}

function currentTerms(now = new Date()) {
  // The school's calendar uses China time, even when the device is abroad.
  return termsOn(new Date(now.getTime() + 8 * 60 * 60 * 1000).toISOString().slice(0, 10))
}

const oneToOneDate = course => /^一对一(\d{4}-\d{2}-\d{2})$/.exec(course.termName || '')?.[1]
const usesLessonDates = course => String(course.classMode) === '2' || course.periodName === '补课' || oneToOneDate(course) || !course.termName

function matchesCurrentTerm(course, dates, terms) {
  const lessonDates = dates.length ? dates : [oneToOneDate(course)].filter(Boolean)
  return terms.some(term => {
    const inTerm = matchesSeason(course, seasonOptions.indexOf(term.name))
    if (!inTerm && !usesLessonDates(course)) return false
    if (lessonDates.length) return lessonDates.some(date => term.start <= date && date < term.end)
    return inTerm && String(course.year ?? course.courseYear) === term.start.slice(0, 4)
  })
}

function matchesQuarter(course, dates, quarter, terms) {
  if (quarter === '全部') return true
  if (quarter === '当季') return matchesCurrentTerm(course, dates, terms)
  const lessonDates = dates.length ? dates : [oneToOneDate(course)].filter(Boolean)
  if (usesLessonDates(course) && lessonDates.length) {
    return lessonDates.some(date => termsOn(date).some(term => term.name === quarter))
  }
  return matchesSeason(course, seasonOptions.indexOf(quarter))
}

module.exports = {state,matches,change,currentTerms,matchesCurrentTerm,quarters,matchesQuarter}
