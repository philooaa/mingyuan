// 展示用小时数，与后端统一按起止时间差四舍五入到两位小数。
export function calculateLessonHours(start, end) {
  const seconds = value => { const m = /^(\d{1,2}):(\d{2})(?::(\d{2}))?$/.exec(String(value || '')); return m && +m[1]<24 && +m[2]<60 && +(m[3]||0)<60 ? +m[1]*3600 + +m[2]*60 + +(m[3]||0) : null }
  const a=seconds(start), b=seconds(end)
  return a!==null && b!==null && b>a ? Math.round((b-a)/36)/100 : null
}
