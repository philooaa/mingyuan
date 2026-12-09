const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
const { courseDisplay } = require('../src/utils/course-display.js')
const source=fs.readFileSync(path.join(__dirname,'../src/views/system/signReview/index.vue'),'utf8')
const course={scheduleId:'10',courseClassName:'化学',teacherName:'刘老师全名'},child={studentKey:'S:1',studentName:'同名学生',parentPhone:'12345678901',linked:true,stats:{attended:1},cells:[{recorded:true,text:'到课',status:'1',review:'0'}]}
const grid={course,dates:['2030-10-12'],rows:[child,{...child,studentKey:'S:2'}],stats:{attended:2},occurrenceCount:1}
function harness(overrides={}){
 const storage={token:'session'},calls=[];const api={listReview:()=>Promise.resolve({data:[]}),getDetail:()=>Promise.resolve({data:{details:[],review:{}}}),confirmReview:()=>Promise.resolve({}),attendanceCourses:()=>Promise.resolve({data:[course]}),attendanceOverview:()=>Promise.resolve({data:grid}),attendanceStudent:p=>{calls.push(p);return Promise.resolve({data:{stats:{attended:2},rows:[],total:0}})},...overrides}
 const module={exports:{}};vm.runInNewContext(source.match(/<script>([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm,'').replace('export default','module.exports ='),{module,LeaveReport:{},...api,getToken:()=>storage.token,console});const def=module.exports,p={$courseDisplay:courseDisplay,...def.data(),...def.methods,_alive:true,_token:'session'};for(const [k,get] of Object.entries(def.computed))Object.defineProperty(p,k,{get:()=>get.call(p)});return {p,storage,calls}
}
test('web attendance starts with overview, retains stable same-name rows and full teacher name',async()=>{
 const {p}=harness();assert.equal(p.mode,'overview');await p.loadCourses();assert.equal(p.courseId,'10');assert.equal(p.visibleStudents.length,2);assert.equal(p.visibleStudents[0].studentKey,'S:1');assert.equal(p.visibleStudents[1].studentKey,'S:2');assert.match(p.courseLabel(course),/刘老师全名/);p.studentKeyword='6789';assert.equal(p.visibleStudents.length,2)
})
test('web course changes reject stale grid responses',async()=>{
 const pending=[];const {p}=harness({attendanceOverview:()=>new Promise(resolve=>pending.push(resolve))});p.courseId='10';const first=p.loadOverview();p.courseId='20';const second=p.loadOverview();pending[1]({data:{...grid,course:{...course,scheduleId:'20'}}});await second;pending[0]({data:grid});await first;assert.equal(p.overview.course.scheduleId,'20')
})
test('web student summary keeps current identity and changes scope with explicit server parameters',async()=>{
 const {p,calls}=harness();p.courseId='10';p.dateRange=['2030-10-01','2030-10-31'];p.selectedStudent=child;p.studentDialog=true;await p.loadStudent();assert.equal(calls[0].studentKey,'S:1');assert.equal(calls[0].allCourses,false);assert.equal(calls[0].from,'2030-10-01');p.studentScope='all';await p.loadStudent();assert.equal(calls[1].allCourses,true)
})
test('web student summary cannot repopulate after its dialog closes or identity changes',async()=>{
 let finish;const {p,storage}=harness({attendanceStudent:()=>new Promise(resolve=>finish=resolve)});p.courseId='10';p.selectedStudent=child;p.studentDialog=true;const work=p.loadStudent();p.closeStudent();storage.token='other';finish({data:{stats:{attended:9},rows:[{studentName:'旧孩子'}],total:1}});await work;assert.equal(p.selectedStudent,null);assert.equal(p.studentRows.length,0);assert.equal(p.studentDialog,false)
})
test('web overview keeps frozen student column and unrecorded cells never open review dialogs',async()=>{
 const {p}=harness();p.overview=grid;p.openCell({cells:[{recorded:false}]},0);assert.equal(p.opened,false);assert.match(source,/label="学生 \/ 统计" fixed="left"/);assert.match(source,/— 表示未记录/);assert.match(source,/出勤复核/)
})
test('web navigation renames only the attendance view while preserving route and permissions',()=>{
 const text=fs.readFileSync(path.join(__dirname,'../src/store/modules/permission.js'),'utf8');const fn=text.slice(text.indexOf('function filterAsyncRouter('),text.indexOf('function filterChildren('));const module={exports:{}};vm.runInNewContext(fn+'\nmodule.exports=filterAsyncRouter',{module,Layout:'layout',ParentView:'parent',InnerLink:'link',loadView:v=>'loaded:'+v});const routes=module.exports([{path:'signReview',name:'SignReview',component:'system/signReview/index',meta:{title:'签到复核',icon:'check'},permissions:['system:signReview:list']},{path:'wifi',component:'system/wifi/index',meta:{title:'教师打卡复核'}}]);assert.equal(routes[0].meta.title,'学生出勤');assert.equal(routes[0].meta.icon,'check');assert.equal(routes[0].path,'signReview');assert.equal(routes[0].permissions[0],'system:signReview:list');assert.equal(routes[1].meta.title,'教师打卡复核')
})
test('web retains separate pending classification and expected count for each planned lecture',async()=>{
 const data={...grid,stats:{expectedCount:2,attended:1},pendingStats:{expectedCount:3,attended:2,trial:1,unmarked:4},plannedExpectedCount:9,lessons:[{lessonNo:1,classDate:'2030-10-12',expectedCount:9}]};const {p}=harness({attendanceOverview:async()=>({data}),attendanceStudent:async()=>({data:{stats:{expectedCount:2,attended:1},pendingStats:{expectedCount:3,attended:2},rows:[],total:0}})});p.courseId='10';await p.loadOverview();assert.equal(p.overview.stats.attended,1);assert.equal(p.overview.pendingStats.attended,2);assert.match(p.lessonLabel('2030-10-12'),/应到 9人/);p.selectedStudent=child;p.studentDialog=true;await p.loadStudent();assert.equal(p.studentStats.attended,1);assert.equal(p.studentPendingStats.attended,2);assert.match(source,/计划应到/);assert.match(source,/尚未点名/)
})
test('web overview and review open the same occurrence heading', async () => {
 const header = { courseClassName: '当前班', lessonNo: 7, timeSlot: '14:00-16:00', teacherName: '当前教师' }
 const calls = []
 const { p } = harness({
   listReview: async () => ({ data: [{ ...course, classDate: grid.dates[0], teacherName: '历史教师', courseTeacherName: '当前教师' }] }),
   getDetail: async (scheduleId, date) => {
     calls.push([scheduleId, date])
     return { data: { lessonHeader: header, details: [{ courseClassName: '历史班名' }], review: {} } }
   }
 })
 p.overview = grid
 p.openCell(child, 0)
 await new Promise(resolve => setImmediate(resolve))
 assert.equal(p.lessonHeader, header)
 await p.load()
 p.reviewFilters.teacherName = '当前教师'
 assert.equal(p.displayList.length, 1)
 await p.open(p.displayList[0])
 assert.equal(p.lessonHeader, header)
 assert.deepEqual(calls, [['10', grid.dates[0]], ['10', grid.dates[0]]])
})
