const { test } = require('node:test')
const assert = require('node:assert/strict')
const mini = require('../utils/course-display.wxs')
const { courseDisplay } = require('../../RuoYi-Vue-master/ruoyi-ui/src/utils/course-display.js')

test('course labels match on both clients and keep course year distinct from a holiday date', () => {
  const cases = [
    [{ courseYear: 2026, termName: '秋季', periodName: '周六' }, '', '2026年 · 秋季 · 周六'],
    [{ courseYear: 2026, termName: '寒假', periodName: '二期', startDate: '2027-01-27', classPattern: 'DAILY' }, '', '2026年 · 寒假 · 周三开课 · 二期'],
    [{ courseYear: 2026, termName: '寒假', periodName: '二期' }, '2027-01-31', '2026年 · 寒假 · 周日 · 二期'],
    [{ courseYear: 2026, termName: '寒假', periodName: '二期', classDate: '2027-01-31' }, false, '2026年 · 寒假 · 二期'],
    [{ year: '2026年', termName: '秋季', periodName: '周六' }, '2026-12-06', '2026年 · 秋季 · 周日'],
    [{ termName: '寒假', periodName: '一期', classPattern: 'WEEKLY', startDate: '2027-01-27' }, '', '寒假 · 周三 · 一期'],
    [{ year: '未配置', termName: '—', periodName: '待识别' }, '', ''],
    [{ courseYear: 2026, periodName: '二期' }, '2027-02-31', '2026年 · 二期']
  ]
  for (const [course, date, expected] of cases) {
    assert.equal(mini.label(course, date), expected)
    assert.equal(courseDisplay(course, date), expected)
  }
})
