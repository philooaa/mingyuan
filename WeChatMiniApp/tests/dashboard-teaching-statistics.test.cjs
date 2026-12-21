const test=require('node:test'),assert=require('node:assert/strict'),fs=require('fs'),vm=require('vm');
const path='WeChatMiniApp/pages/admin-dashboard/admin-dashboard';
const options={years:[{value:2026,label:'2026年'}],terms:[{value:'秋季',label:'秋季'}],stages:[{value:'junior',label:'初中'}],subjects:[{value:'数学',label:'数学'}],lessons:[{value:3,label:'第3讲'}],teachers:[{value:'9007199254740993',label:'王老师'}]};
const courses=[{scheduleId:'9007199254740994',courseClassName:'同名课程',registeredCount:3,consumedCount:3.5,consumedActualCount:3},{scheduleId:'9007199254740995',courseClassName:'同名课程',registeredCount:2,consumedCount:1,consumedActualCount:1}];
const students=[{studentKey:'studentId:9007199254740993',studentName:'同名学生',registeredCount:1,consumedCount:3.5,consumedActualCount:3},{studentKey:'studentId:9007199254740994',studentName:'同名学生',registeredCount:1,consumedCount:0,consumedActualCount:0}];
const response=o=>o.url.endsWith('/options')?{data:options}:o.url.endsWith('/courses')?{data:{rows:courses,total:2,registeredCount:5,consumedCount:4.5,hasMore:false}}:o.url.endsWith('/course-students')?{data:{rows:students,total:2,registeredCount:2,consumedCount:3.5,hasMore:false}}:{data:{rows:[{recordKey:'lecture:1',lessonNo:1,consumptionStatus:'已消课',personCount:1}],total:1,personCount:1,consumedActualCount:1,hasMore:false}};
const chinaYear=()=>new Date(Date.now()+8*60*60*1000).toISOString().slice(0,4)
function setup(handler=response,clock=Date){let page,token='admin-token',role='admin';const calls=[];const request=async arg=>{calls.push(arg);return handler(arg)};
 vm.runInNewContext(fs.readFileSync(path+'.js','utf8'),{Date:clock,Page:p=>page=p,wx:{getStorageSync:()=>token,showToast(){}},require:id=>id.includes('request')?{request}:id.includes('course-calendar')?require('../utils/course-calendar'):{selected:()=>role,has:()=>true,can:()=>true}});
 page.data=structuredClone(page.data);page.setData=data=>Object.assign(page.data,data);page._statsVisible=true;page.data.section='statistics';return{page,calls,setToken:value=>token=value,setRole:value=>role=value};}
const change=(key,index=1)=>({currentTarget:{dataset:{key}},detail:{value:String(index)}}),tap=index=>({currentTarget:{dataset:{index}}});
test('home only exposes the statistics menu; entering it loads six filters and course summaries',async()=>{
 const{page,calls}=setup();page.data.section='home';page.load=()=>{};page.loadFinance=()=>{};page.onShow();assert.equal(calls.length,0);
 await page.openSection({currentTarget:{dataset:{section:'statistics'}}});assert.equal(page.data.section,'statistics');assert.equal(page.data.statsFields.length,6);assert.equal(page.data.statsFilter.courseYear,chinaYear());assert.equal(page.data.statsCourses.length,2);assert.equal(page.data.statsReport.registeredCount,5);
});
test('all six filters persist through course, distinct students and individual lecture drilldowns',async()=>{
 const{page,calls}=setup();await page.initStatistics();for(const key of ['termName','stage','subjectName','weekStart','teacherId'])await page.statisticsChange(change(key));
 const scope={courseYear:chinaYear(),termName:'秋季',stage:'junior',subjectName:'数学',weekStart:page.data.statsFields.find(f=>f.key==='weekStart').options[1].value,teacherId:'9007199254740993'};
 await page.openStatsCourse(tap(0));assert.equal(page.data.section,'course-students');assert.equal(page.data.statsRows.length,2);
 await page.openStatsStudent(tap(0));const popup=calls.at(-1);assert.equal(popup.url,'/miniapp/admin/teaching-dashboard/statistics/course-student-lessons');assert.equal(popup.data.studentKey,students[0].studentKey);assert.equal(popup.data.scheduleId,courses[0].scheduleId);
 for(const c of calls.filter(c=>c.url.endsWith('/course-students')||c.url.endsWith('/course-student-lessons'))){const{scheduleId,studentKey,page:pn,pageSize,...actual}=c.data;assert.deepEqual(JSON.parse(JSON.stringify(actual)),scope);assert.equal(pn,1);assert.equal(pageSize,30)}
 page.goBack();assert.equal(page.data.statsStudentOpen,false);assert.equal(page.data.section,'course-students');page.goBack();assert.equal(page.data.section,'statistics');assert.equal(page.data.statsFilter.teacherId,scope.teacherId);assert.equal(page.data.statsCourses.length,2);
 await page.resetStatistics();assert.equal(page.data.statsFilter.teacherId,'');assert.equal(page.data.statsFilter.courseYear,scope.courseYear);
});
test('weeks start on Monday and switching to all years clears and disables quarter and week',async()=>{
 const {page,calls}=setup();await page.initStatistics();
 const yearIndex=page.data.statsFields.find(field=>field.key==='courseYear').options.findIndex(option=>option.value==='2026');
 await page.statisticsChange(change('courseYear',yearIndex));
 const weeks=page.data.statsFields.find(field=>field.key==='weekStart').options;
 assert.equal(weeks[1].value,'2025-12-29');
 assert.match(weeks[1].label,/第1周.*12-29 至 01-04/);
 const weekIndex=weeks.findIndex(option=>option.value==='2026-12-21');
 await page.statisticsChange(change('weekStart',weekIndex));
 await page.statisticsChange(change('termName'));
 assert.equal(calls.at(-1).data.weekStart,'2026-12-21');
 assert.equal(calls.at(-1).data.termName,'秋季');
 await page.statisticsChange(change('courseYear',0));
 assert.equal(page.data.statsFilter.weekStart,'');
 assert.equal(page.data.statsFilter.termName,'');
 assert.ok(page.data.statsFields.filter(field=>['weekStart','termName'].includes(field.key)).every(field=>field.disabled));
 const count=calls.length;
 await page.statisticsChange(change('termName'));
 await page.statisticsChange(change('weekStart'));
 assert.equal(calls.length,count);
 assert.deepEqual(JSON.parse(JSON.stringify(calls.at(-1).data)),{page:1,pageSize:30});
});
test('the picker opens on the current Shanghai week and reset restores it',async()=>{
 class Clock extends Date { static now(){return Date.parse('2026-12-20T16:01:00Z')} }
 const {page,calls}=setup(response,Clock);await page.initStatistics();
 const field=page.data.statsFields.find(item=>item.key==='weekStart');
 assert.equal(field.options[field.index].value,'2026-12-21');
 assert.equal(calls.at(-1).data.weekStart,'2026-12-21');
 await page.statisticsChange(change('weekStart',1));
 await page.initStatistics();
 assert.equal(calls.at(-1).data.weekStart,'2025-12-29');
 await page.resetStatistics();
 assert.equal(calls.at(-1).data.weekStart,'2026-12-21');
 await page.statisticsChange(change('courseYear',0));
 await page.statisticsChange(change('courseYear',1));
 assert.equal(calls.at(-1).data.weekStart,'2026-12-21');
});
test('paging preserves complete totals at all three levels and never changes student identity by name',async()=>{
 const{page}=setup(o=>{if(o.url.endsWith('/options'))return{data:options};if(o.url.endsWith('/courses'))return{data:{rows:[courses[o.data.page-1]],total:2,registeredCount:5,consumedCount:4.5,hasMore:o.data.page===1}};if(o.url.endsWith('/course-students'))return{data:{rows:[students[o.data.page-1]],total:2,registeredCount:2,consumedCount:3.5,hasMore:o.data.page===1}};return{data:{rows:[{recordKey:'lecture:'+o.data.page}],total:40,personCount:3.5,consumedActualCount:3,hasMore:o.data.page===1}}});
 await page.initStatistics();await page.moreStatsCourses();assert.equal(page.data.statsCourses.length,2);assert.equal(page.data.statsReport.consumedCount,4.5);
 await page.openStatsCourse(tap(0));await page.moreStatistics();assert.equal(page.data.statsRows.length,2);assert.equal(page.data.statsRows[0].studentName,page.data.statsRows[1].studentName);assert.notEqual(page.data.statsRows[0].studentKey,page.data.statsRows[1].studentKey);
 await page.openStatsStudent(tap(0));await page.moreStatsStudent();assert.equal(page.data.statsStudentRows.length,2);assert.equal(page.data.statsStudentTotal,40);assert.equal(page.data.statsStudent.consumedCount,3.5);assert.equal(page.data.statsStudentHasMore,false);
});
test('late course and student replies cannot overwrite a new filter or course',async()=>{
 let oldCourse,oldStudents;
 const{page}=setup(o=>o.url.endsWith('/options')?{data:options}:o.url.endsWith('/courses')?(o.data.stage?response(o):new Promise(resolve=>oldCourse=resolve)):o.url.endsWith('/course-students')?(o.data.scheduleId===courses[0].scheduleId?new Promise(resolve=>oldStudents=resolve):response(o)):response(o));
 const initial=page.initStatistics();await new Promise(resolve=>setImmediate(resolve));page.setData({statsOptionsLoading:false});await page.statisticsChange(change('stage'));oldCourse({data:{rows:[],total:0,registeredCount:0,consumedCount:0}});await initial;assert.equal(page.data.statsCourses.length,2);
 const first=page.openStatsCourse(tap(0));page.goBack();await page.openStatsCourse(tap(1));oldStudents({data:{rows:[{studentKey:'stale'}],total:1}});await first;assert.equal(page.data.statsCourse.scheduleId,courses[1].scheduleId);assert.equal(page.data.statsRows[0].studentKey,students[0].studentKey);
});
test('late lecture replies cannot mix students or survive a new filter, closing or account switch',async()=>{
 const pending=[];const{page,setToken}=setup(o=>o.url.endsWith('/course-student-lessons')?new Promise(resolve=>pending.push(resolve)):response(o));await page.initStatistics();await page.openStatsCourse(tap(0));
 const first=page.openStatsStudent(tap(0)),second=page.openStatsStudent(tap(1));pending[1]({data:{rows:[{recordKey:'second'}],total:1,personCount:0,consumedActualCount:0}});await second;pending[0]({data:{rows:[{recordKey:'first'}],total:1}});await first;assert.equal(page.data.statsStudentRows[0].recordKey,'second');
 const third=page.openStatsStudent(tap(0));await page.statisticsChange(change('stage'));pending[2]({data:{rows:[{recordKey:'old-filter'}],total:1}});await third;assert.equal(page.data.section,'statistics');assert.equal(page.data.statsStudentOpen,false);
 await page.openStatsCourse(tap(0));const switched=page.openStatsStudent(tap(0));setToken('another-account');pending[3]({data:{rows:[{recordKey:'private'}],total:1}});await switched;assert.equal(page.data.statsStudentRows.length,0);page.onHide();assert.equal(page.data.statsCourse,null);assert.equal(page.data.statsStudent,null);
});
test('failed pages are retryable and failed first totals remain unknown',async()=>{
 let failCourses=true,failPopup=true;const{page,calls}=setup(o=>o.url.endsWith('/courses')&&failCourses?Promise.reject(new Error('课程失败')):o.url.endsWith('/course-student-lessons')&&failPopup?Promise.reject(new Error('每讲失败')):response(o));
 await page.initStatistics();assert.equal(page.data.statsReport,null);assert.match(page.data.statsError,/课程失败/);failCourses=false;await page.retryStatistics();assert.equal(page.data.statsReport.registeredCount,5);
 await page.openStatsCourse(tap(0));await page.openStatsStudent(tap(0));assert.match(page.data.statsStudentError,/每讲失败/);failPopup=false;await page.retryStatsStudent();assert.equal(calls.at(-1).data.page,1);assert.equal(page.data.statsStudentRows[0].recordKey,'lecture:1');
});
test('template places totals and filters inside statistics, then courses, student overview and each lecture',()=>{
 const xml=fs.readFileSync(path+'.wxml','utf8');assert.match(xml,/data-section="statistics"/);assert.match(xml,/bindtap="openStatsCourse"/);assert.match(xml,/bindtap="openStatsStudent"/);assert.match(xml,/每讲消课详情/);assert.match(xml,/wx:key="studentKey"/);assert.match(xml,/consumptionStatus/);assert.doesNotMatch(xml,/registered-stats|consumed-stats|bindtap="openStatistics"/);
 const home=xml.slice(xml.indexOf('<block wx:if="{{section === \'home\'}}">'),xml.indexOf('<block wx:if="{{section === \'course-students\'}}">'));assert.doesNotMatch(home,/statistics-totals|statistics-filter|mode="date"/);
});
