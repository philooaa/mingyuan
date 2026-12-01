// 仅用于课表展示，不修改课程真实时间、时段字典或排课规则。
export const OTHER_TIME = '其他时间'
export const MISSING_TIME = '未指定时段'
export const START_BUCKETS = [
  { value: '8:00', min: 480, max: 510, hint: '8:00至8:30开课' },
  { value: '10:15', min: 615, max: 630, hint: '10:15至10:30开课' },
  { value: '13:15', min: 795, max: 810, hint: '13:15至13:30开课' },
  { value: '15:30', min: 900, max: 930, hint: '15:00至15:30开课' },
  { value: '17:30', min: 1050, max: 1050, hint: '17:30开课' },
  { value: '18:30', min: 1110, max: 1439, hint: '18:30及以后开课' }
]
export function timeMinute(value) {
  const match = /^(\d{1,2}):(\d{2})(?::(\d{2}))?$/.exec(String(value || '').trim())
  if (!match || +match[1] > 23 || +match[2] > 59 || +(match[3] || 0) > 59) return null
  return +match[1] * 60 + +match[2]
}
function slotTimes(value) {
  const match = /(\d{1,2}:\d{2}(?::\d{2})?)\s*[-–—~～至]\s*(\d{1,2}:\d{2}(?::\d{2})?)/.exec(String(value || ''))
  return match ? [match[1], match[2]] : []
}
export function startMinute(course) {
  return course.startTime ? timeMinute(course.startTime) : timeMinute(slotTimes(course.timeSlot)[0])
}
export function startBucket(course) {
  const minute = startMinute(course)
  if (minute === null) return MISSING_TIME
  return (START_BUCKETS.find(b => minute >= b.min && minute <= b.max) || {}).value || OTHER_TIME
}
export function scheduleTime(course) {
  const parts = slotTimes(course.timeSlot), start = course.startTime || parts[0], end = course.endTime || parts[1]
  const format = value => String(value).split(':').slice(0, 2).map(part => part.padStart(2, '0')).join(':')
  return start && end ? format(start) + '–' + format(end) : course.timeSlot || '时间待补'
}
export function allSchedules(cellMap) { return Object.values(cellMap || {}).flat() }
export function bucketMap(cellMap) {
  const result = {}
  allSchedules(cellMap).forEach(course => {
    const room = course.classroomId === null || course.classroomId === undefined || course.classroomId === '' ? '-' : String(course.classroomId)
    const key = room + '@' + startBucket(course)
    ;(result[key] || (result[key] = [])).push(course)
  })
  Object.values(result).forEach(list => list.sort((a, b) => (startMinute(a) ?? 1440) - (startMinute(b) ?? 1440)))
  return result
}
export function bucketColumns(cellMap) {
  const used = new Set(allSchedules(cellMap).map(startBucket))
  return START_BUCKETS.map(b => ({ ...b, label: b.value })).concat(
    used.has(OTHER_TIME) ? [{ value: OTHER_TIME, label: OTHER_TIME, hint: '未落入固定档位的课程' }] : [],
    used.has(MISSING_TIME) ? [{ value: MISSING_TIME, label: MISSING_TIME, hint: '请补充实际起止时间' }] : [])
}
// 新增仍使用机构原有的完整时段，不把展示档位当作实际时段写回。
export function presetTimeSlot(bucket, options) {
  const choices = (options || []).map(o => o.value).filter(value => startBucket({ timeSlot: value }) === bucket)
  return choices.find(value => startMinute({ timeSlot: value }) === timeMinute(bucket)) || choices[0] || ''
}
export function overlappingCourses(courses) {
  const result = new Set(), byRoom = new Map()
  courses.forEach(c => { if (c.classroomId !== null && c.classroomId !== undefined && c.classroomId !== '') {
    const room = String(c.classroomId); if (!byRoom.has(room)) byRoom.set(room, []); byRoom.get(room).push(c)
  } })
  byRoom.forEach(list => list.forEach((a, i) => list.slice(i + 1).forEach(b => {
    const sa = startMinute(a), sb = startMinute(b)
    const ea = a.endTime ? timeMinute(a.endTime) : timeMinute(slotTimes(a.timeSlot)[1])
    const eb = b.endTime ? timeMinute(b.endTime) : timeMinute(slotTimes(b.timeSlot)[1])
    // 开始/结束恰好相接不算重叠；日期范围明确不相交也不标冲突。
    if (a.startDate && a.endDate && b.startDate && b.endDate && (a.endDate < b.startDate || b.endDate < a.startDate)) return
    if ([sa, sb, ea, eb].some(x => x === null) || ea <= sa || eb <= sb) return
    if (sa < eb && sb < ea) { result.add(a); result.add(b) }
  })))
  return Array.from(result)
}

// 数字按实际大小比较：7楼在21楼前，教室2在教室10前；不改写名称或课表编码。
export function sortClassrooms(rooms) {
  const compare = new Intl.Collator('zh-CN', { numeric: true }).compare
  const name = r => String(r.classroomName || r.sheetCode || '').trim()
  return rooms.slice().sort((a, b) => compare(name(a), name(b)) || compare(String(a.sheetCode || ''), String(b.sheetCode || '')) || compare(String(a.classroomId || ''), String(b.classroomId || '')))
}
