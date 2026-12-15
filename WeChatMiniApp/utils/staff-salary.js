function cents(value) {
  const text = String(value == null ? '' : value).trim()
  if (!/^\d+(\.\d{1,2})?$/.test(text)) throw new Error('请输入非负金额，最多两位小数')
  const [whole, fraction = ''] = text.split('.')
  const number = Number(whole) * 100 + Number(fraction.padEnd(2, '0'))
  if (!Number.isSafeInteger(number) || number > 9999999999) throw new Error('金额不能超过99999999.99元')
  return number
}
function money(number) { return Math.floor(number / 100) + '.' + String(number % 100).padStart(2, '0') }
function total(base, commission) {
  const number = cents(base) + cents(commission)
  if (number > 9999999999) throw new Error('工资总额超出金额范围')
  return money(number)
}
module.exports = { cents, money, total }
