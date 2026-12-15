const test = require('node:test')
const assert = require('node:assert/strict')
const { buildSalaryComponent } = require('../utils/salary-components')

function fixture() {
  const row = (key, date, single, count, amount, hours, basis = 'PLANNED') => ({ key, courseName: key, scheduleId: key,
    classDate: date, lessonNo: { A:12,B:12,special:13,future:14,history:13,one:2,two:3 }[key], classMode: single ? '2' : '1', payBasis: single ? 'APPROVED_ATTENDANCE' : basis,
    attendedCount: count, amount, billingHours: hours, attendanceCommission: single ? '0.00' : (count * 1.25).toFixed(2), startTime: '08:00', endTime: '10:00', rate: '100.00' })
  return { record: { salaryMonth: '2026-11', classAttendanceCount: 12, classAttendanceUnitPrice: '1.25', classAttendanceCommission: '15.00',
    primaryClassAmount: '480.00', specialClassAmount: '50.00', primary1on1Amount: '450.00', confirmStatus: '0' },
    attendance: { manual: true }, lessonDetails: { automaticAttendanceCount: 10, automaticAttendanceCommission: '12.50',
      classLessonAmount: '530.00', oneToOneLessonAmount: '450.00', weeks: [{ lessons: [
        row('A', '2026-11-01', false, 2, '100.00', '1.00'), row('B', '2026-11-02', false, 3, '300.00', '2.00'),
        row('special', '2026-11-08', false, 1, '50.00', '1.00'), row('future', '2026-11-18', false, 0, '80.00', '1.00'),
        row('history', '2026-11-09', false, 4, '0.00', '0.00', 'ATTENDANCE_ONLY'),
        row('one', '2026-11-03', true, 1, '150.00', '1.50'), row('two', '2026-11-10', true, 2, '300.00', '3.00')
      ] }] } }
}

test('attendance groups approved arrivals by actual lecture numbers and keeps the manual month value separate', () => {
  const input = fixture(), original = structuredClone(input), result = buildSalaryComponent(input, 'attendance')
  assert.equal(result.error, ''); assert.equal(result.groups.length, 2)
  assert.deepEqual(result.groups.map(g => g.lectureNo), [12,13])
  assert.deepEqual(result.groups.map(g => g.count), [5,5])
  assert.equal(result.count, 10); assert.equal(result.amount, '12.50'); assert.equal(result.savedAmount, '15.00')
  assert.equal(result.savedCount, 12); assert.equal(result.differs, true)
  assert.equal(result.groups.flatMap(w => w.rows).length, 4); assert.deepEqual(input, original)
})

test('group and one-to-one fees have independent lecture totals, hours and course rows', () => {
  const group = buildSalaryComponent(fixture(), 'classes'), single = buildSalaryComponent(fixture(), 'singles')
  assert.equal(group.error, ''); assert.equal(group.amount, '530.00'); assert.equal(group.hours, '5.00'); assert.equal(group.differs, false)
  assert.deepEqual(group.groups.map(g => g.amount), ['400.00', '50.00', '80.00'])
  assert.equal(group.groups.flatMap(w => w.rows).length, 4)
  assert.equal(single.error, ''); assert.equal(single.amount, '450.00'); assert.equal(single.hours, '4.50')
  assert.deepEqual(single.groups.map(g => g.amount), ['150.00', '300.00'])
  assert.equal(single.groups.flatMap(w => w.rows).length, 2)
})

test('empty months never invent lecture groups and money still reconciles to exact cents', () => {
  const empty = { record: { salaryMonth: '2028-02' }, lessonDetails: { weeks: [] } }
  const result = buildSalaryComponent(empty, 'classes')
  assert.equal(result.error, ''); assert.deepEqual(result.groups, [])
  assert.equal(result.amount, '0.00')
  const input = fixture(); input.lessonDetails.weeks[0].lessons = input.lessonDetails.weeks[0].lessons.slice(0, 2)
  input.lessonDetails.weeks[0].lessons[0].amount = '0.10'; input.lessonDetails.weeks[0].lessons[1].amount = '0.20'
  input.lessonDetails.classLessonAmount = '0.30'
  assert.equal(buildSalaryComponent(input, 'classes').amount, '0.30')
})

test('missing or inconsistent rows are errors instead of a misleading zero or duplicate total', () => {
  assert.match(buildSalaryComponent({ record: { salaryMonth: '2026-11' } }, 'attendance').error, /未加载/)
  const duplicate = fixture(); duplicate.lessonDetails.weeks[0].lessons.push(duplicate.lessonDetails.weeks[0].lessons[0])
  assert.match(buildSalaryComponent(duplicate, 'classes').error, /重复/)
  const wrongMonth = fixture(); wrongMonth.lessonDetails.weeks[0].lessons[0].classDate = '2026-12-01'
  assert.match(buildSalaryComponent(wrongMonth, 'attendance').error, /月份/)
  const wrongCount = fixture(); wrongCount.lessonDetails.automaticAttendanceCount = 999
  assert.match(buildSalaryComponent(wrongCount, 'attendance').error, /不一致/)
})

test('December course lecture 12 appears under lecture 12 and same-week lecture 13 stays separate', () => {
  const lesson=(key,date,no,amount)=>({key,courseName:key,scheduleId:key,classDate:date,lessonNo:no,classMode:'1',
    payBasis:'PLANNED',attendedCount:0,billingHours:'1.00',amount,startTime:'08:00',endTime:'09:00'});
  const input={record:{salaryMonth:'2026-12',primaryClassAmount:'600.00'},lessonDetails:{classLessonAmount:'600.00',weeks:[{lessons:[
    lesson('KET','2026-12-05',12,'100.00'),lesson('other','2026-12-06',13,'200.00'),lesson('another','2026-12-12',12,'300.00')
  ]}]}};
  const result=buildSalaryComponent(input,'classes');assert.equal(result.error,'');
  assert.deepEqual(result.groups.map(g=>g.label),['第 12 讲','第 13 讲']);
  assert.equal(result.groups[0].start,'2026-12-05');assert.equal(result.groups[0].end,'2026-12-12');
  assert.equal(result.groups[0].amount,'400.00');assert.equal(result.amount,'600.00');
  assert.ok(result.groups.every(g=>g.rows.every(row=>row.lessonNo===g.lectureNo)));
});

test('historical or single sessions without a lecture number use dates without fabricating a lecture index', () => {
  const input=fixture();for(const row of input.lessonDetails.weeks[0].lessons)delete row.lessonNo;
  const result=buildSalaryComponent(input,'singles');assert.equal(result.error,'');assert.equal(result.groups.length,2);
  assert.ok(result.groups.every(g=>g.lectureNo===null&&!/^第/.test(g.label)));
  assert.equal(result.groups[0].start,'2026-11-03');assert.equal(result.groups[1].start,'2026-11-10');
});

test('salary groups and course labels use the consumption list number even when the display number skips stopped lessons', () => {
  const input=fixture();for(const row of input.lessonDetails.weeks[0].lessons)row.displayLessonNo=row.lessonNo-2;
  const result=buildSalaryComponent(input,'classes');assert.equal(result.error,'');
  assert.deepEqual(result.groups.map(g=>g.lectureNo),[10,11,12]);
  assert.ok(result.groups.every(g=>g.rows.every(row=>row.lessonNo===g.lectureNo)));
  assert.equal(result.amount,'530.00');assert.equal(result.hours,'5.00');
});
