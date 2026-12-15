const { badgeText } = require('./teacher-course-state')
function badges(data) {
  const count = key => {
    const value = data && data[key]
    if (value === undefined || value === null || !Number.isSafeInteger(Number(value)) || Number(value) < 0) throw new Error('财务待办数量不完整')
    return Number(value)
  }
  const tuition = count('tuition'), refund = count('refund'), total = count('total')
  if (total !== tuition + refund) throw new Error('财务待办数量不一致')
  return { tuition: badgeText(tuition), refund: badgeText(refund), total: badgeText(total) }
}
module.exports = { badges }
