const test = require('node:test'), assert = require('node:assert/strict')
const filters = require('../utils/attendance-filters')
const rows = [
 {scheduleId:'1',classDate:'2026-11-06',subjectName:'语文',gradeName:'一年级',teacherName:'王老师',reviewStatus:'0'},
 {scheduleId:'2',classDate:'2026-11-06',subjectName:'数学',gradeName:'一年级',teacherName:'李老师',reviewStatus:'1'},
 {scheduleId:'3',classDate:'2026-11-07',subjectName:'数学',gradeName:'二年级',teacherName:'王老师',reviewStatus:'0'}
]
test('attendance category choices deduplicate values and include all',()=>{
 const state=filters.state(rows)
 assert.deepEqual(state.filterOptions.subjectName,['全部学科','语文','数学'])
 assert.deepEqual(state.filterOptions.teacherName,['全部老师','李老师','王老师'])
})
test('attendance filters combine exact date subject grade and teacher without changing records',()=>{
 const selected={filterDate:'2026-11-06',subjectName:'数学',gradeName:'一年级',teacherName:'李老师'}
 assert.deepEqual(rows.filter(r=>filters.matches(r,selected)).map(r=>r.scheduleId),['2'])
 assert.equal(rows.filter(r=>filters.matches(r,{...selected,teacherName:'王老师'})).length,0)
 assert.equal(rows.filter(r=>filters.matches(r,{})).length,3)
 assert.equal(rows[1].reviewStatus,'1')
})

test('todo filters show matching counts and keep navigation on the filtered lesson',async()=>{
 const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');let definition;const navigations=[]
 const wx={getStorageSync:()=> 'session',navigateTo:o=>navigations.push(o.url)}
 vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../pages/attendance-todos/attendance-todos.js'),'utf8'),{Page:p=>definition=p,wx,require:id=>id.endsWith('/attendance-filters')?{...filters,currentTerms:()=>filters.currentTerms(new Date('2026-11-06T00:00:00Z'))}:id.endsWith('/access')?{selected:()=> 'education'}:{request:async()=>({data:{items:rows.map((row,i)=>({...row,lessonNo:i+1}))}}),todoRoute:item=>item.scheduleId}})
 const p={...definition,data:structuredClone(definition.data),setData(v){Object.assign(this.data,v)}};await p.onShow();assert.equal(p.data.count,3)
 p.onAttendanceFilter({currentTarget:{dataset:{field:'lessonNo'}},detail:{value:p.data.filterOptions.lessonNo.indexOf('3')}})
 assert.equal(p.data.count,1);p.open({currentTarget:{dataset:{index:0}}});assert.deepEqual(navigations,['3'])
 p.resetAttendanceFilters();assert.equal(p.data.count,3);assert.equal(p.data.filterDate,'')
})

test('attendance subject and grade choices follow the established teaching order',()=>{
 const subjects=['生物','历史','数学','物理','语文','地理','英语','化学','政治','其他学科']
 const grades=['高三','初二','六年级','一年级','高一','初一','三年级','二年级','五年级','初三','四年级','高二','未分年级','幼小衔接']
 const options=filters.state([...subjects.map(subjectName=>({subjectName})),...grades.map(gradeName=>({gradeName}))]).filterOptions
 assert.deepEqual(options.subjectName,['全部学科','语文','数学','英语','政治','历史','地理','物理','化学','生物','其他学科'])
 assert.deepEqual(options.gradeName,['全部年级','幼小衔接','一年级','二年级','三年级','四年级','五年级','六年级','初一','初二','初三','高一','高二','高三','未分年级'])
})


test('lecture filter uses active display numbers without changing stored identity',()=>{
 const rows=[{lessonNo:4,displayLessonNo:3},{lessonNo:19,displayLessonNo:17}]
 assert.deepEqual(filters.state(rows,{},false,true).filterOptions.lessonNo,['全部讲次','3','17'])
 assert.equal(filters.matches(rows[0],{lessonNo:'3'},false,true),true)
 assert.equal(filters.matches(rows[0],{lessonNo:'4'},false,true),false)
 assert.equal(rows[0].lessonNo,4)
})

test('current attendance terms follow the China time boundary and retain January and February overlaps', () => {
  const names = value => filters.currentTerms(new Date(value)).map(term => term.name)
  assert.deepEqual(names('2026-06-13T15:59:59Z'), ['春季'])
  assert.deepEqual(names('2026-06-13T16:00:00Z'), ['暑假'])
  assert.deepEqual(names('2026-08-31T16:00:00Z'), ['秋季'])
  assert.deepEqual(names('2027-01-10T00:00:00Z'), ['秋季', '寒假'])
  assert.deepEqual(names('2027-02-10T00:00:00Z'), ['春季', '寒假'])
  assert.deepEqual(names('2027-03-01T00:00:00Z'), ['春季'])
})

test('current attendance includes cross-year classes and date-based makeup and one-to-one lessons', () => {
  const terms = filters.currentTerms(new Date('2027-01-15T00:00:00Z'))
  assert.equal(filters.matchesCurrentTerm({ termName: '秋季', year: 2026 }, ['2027-01-10'], terms), true)
  assert.equal(filters.matchesCurrentTerm({ termName: '寒假', year: 2026 }, ['2027-01-25'], terms), true)
  assert.equal(filters.matchesCurrentTerm({ termName: '寒假', year: 2026 }, ['2026-01-25'], terms), false)
  assert.equal(filters.matchesCurrentTerm({ termName: '一对一2027-01-10', classMode: '2' }, ['2027-01-10'], terms), true)
  assert.equal(filters.matchesCurrentTerm({ termName: '暑假', periodName: '补课' }, ['2027-01-21'], terms), true)
  assert.equal(filters.matchesCurrentTerm({ termName: '春季', year: 2027 }, ['2027-02-25'], terms), false)
})
