const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm')
const source=fs.readFileSync('WeChatMiniApp/pages/admin-dashboard/admin-dashboard.js','utf8')
const deferred=()=>{let resolve,reject;const promise=new Promise((a,b)=>{resolve=a;reject=b});return {promise,resolve,reject}}
function detail(overrides={}){return {missing:false,record:{teacherId:'17',teacherName:'测试教师',salaryMonth:'2026-11',recordId:'9007199254740997',baseSalary:'1000.00',lessonAmount:'200.00',primaryClassAmount:'200.00',primaryClassHours:'2.0',primaryClassCount:1,commissionAmount:'5.00',classAttendanceCount:5,classAttendanceUnitPrice:'2.35',classAttendanceCommission:'11.75',totalAmount:'1236.75',confirmStatus:'1',...overrides},attendance:{automaticCount:8,count:5,manual:true},otherAdjustment:'20.00',periodAmount:'618.38'}}
function setup(send){let def;const calls=[],toasts=[],access={selected:()=> 'admin',has:()=>true,can:()=>true};const wx={showToast:o=>toasts.push(o.title),showModal:o=>o.success({confirm:true,content:'1500'})};vm.runInNewContext(source,{Page:p=>def=p,wx,require:id=>id.includes('request')?{request:async o=>{calls.push(o);return send?send(o):{data:detail()}}}:id.includes('salary-components')?require('../utils/salary-components'):access});const p={...def,data:structuredClone(def.data)};p.setData=o=>Object.assign(p.data,o);p.setData({section:'salaries',beginDate:'2026-11-01',endDate:'2026-11-15',entries:[{teacherId:'17',salaryMonth:'2026-11'}]});return {p,calls,toasts,access,wx}}

test('employee wages classify teacher and staff wages and retain the teacher month screen',async()=>{
 const {p,calls,wx,access}=setup(o=>({data:[]}));const navigate=[];wx.navigateTo=o=>navigate.push(o.url);
 await p.openSection({currentTarget:{dataset:{section:'employee-salaries'}}});assert.equal(p.data.section,'employee-salaries');assert.equal(calls.length,0);
 await p.openSection({currentTarget:{dataset:{section:'staff-salaries'}}});assert.equal(navigate[0],'/pages/admin-staff/admin-staff?mode=salary');
 await p.openSection({currentTarget:{dataset:{section:'salaries'}}});assert.equal(p.data.section,'salaries');assert.ok(calls.some(c=>c.url.endsWith('/salaries')));
 p.goBack();assert.equal(p.data.section,'employee-salaries');p.goBack();assert.equal(p.data.section,'home');
 access.can=()=>false;p.openSection({currentTarget:{dataset:{section:'employee-salaries'}}});assert.equal(p.data.section,'home');
});
test('salary card opens a full calendar month and retains saved composition and long IDs',async()=>{
 const {p,calls,wx}=setup();wx.showModal=()=>assert.fail('amount prompt must not open');await p.editEntry({currentTarget:{dataset:{index:0}}});
 assert.equal(calls[0].url,'/miniapp/admin/finance-period/salary-detail/17?salaryMonth=2026-11&beginDate=2026-11-01&endDate=2026-11-30')
 assert.equal(p.data.salaryOpen,true);assert.equal(p.data.salaryDetail.breakdown[0].amount,'200.00');assert.equal(p.data.salaryDetail.baseAmount,'1000.00');assert.equal(p.data.salaryDetail.otherAmount,'20.00');assert.equal(p.data.salaryDetail.periodAmount,'618.38');assert.equal(p.data.salaryDetail.attendanceUnitPrice,'2.35');assert.equal(p.data.salaryAttendanceInput,'5')
})
test('count and automatic reset update this teacher/month with a snapshot and refresh financial totals',async()=>{
 const {p,calls}=setup(async o=>o.url.includes('salary-detail')?{data:detail()}:o.url.includes('salary-attendance')?{data:detail({classAttendanceCount:o.data.count==null?8:o.data.count,classAttendanceCommission:o.data.count==null?'18.80':'28.20',totalAmount:'1253.20'})}:{data:[]});await p.openSalary(p.data.entries[0]);
 p.salaryAttendanceInput({detail:{value:'12'}});assert.equal(p.data.salaryAttendanceTotal,'28.20');await p.saveSalaryAttendance();const save=calls.find(o=>o.method==='PUT');assert.equal(save.data.recordId,'9007199254740997');assert.equal(save.data.expectedTotalAmount,'1236.75');assert.equal(save.data.expectedUnitPrice,'2.35');assert.equal(save.data.count,12);assert.match(save.url,/salaryMonth=2026-11/);assert.equal(p.data.salaryDetail.totalAmount,'1253.20');assert.ok(calls.some(c=>c.url==='/miniapp/admin/finance-period'));
 await p.resetSalaryAttendance();assert.equal(calls.filter(o=>o.method==='PUT')[1].data.count,null)
})
test('invalid counts do not write; read-only users can inspect but cannot update salary or count',async()=>{
 const {p,calls,access}=setup();await p.openSalary(p.data.entries[0]);for(const value of ['-1','1.5','1000000001','']){p.salaryAttendanceInput({detail:{value}});await p.saveSalaryAttendance()}assert.equal(calls.filter(c=>c.method==='PUT').length,0);
 access.can=key=>key!=='system:salaryRecord:edit';await p.reloadSalary();assert.equal(p.data.salaryCanAdjust,false);assert.equal(p.data.salaryCanEditTotal,false);await p.saveSalaryAttendance();assert.equal(calls.filter(c=>c.method==='PUT').length,0)
})
test('slow teacher replies and replies after closing cannot overwrite the current salary',async()=>{
 const first=deferred();const {p}=setup(o=>o.url.includes('/17?')?first.promise:Promise.resolve({data:detail({teacherId:'18',teacherName:'另一个教师'})}));const loading=p.openSalary(p.data.entries[0]);await p.openSalary({teacherId:'18',salaryMonth:'2026-11'});first.resolve({data:detail()});await loading;assert.equal(p.data.salaryDetail.record.teacherId,'18');p.closeSalary();assert.equal(p.data.salaryDetail,null);
 const late=deferred(),other=setup(()=>late.promise);const wait=other.p.openSalary(other.p.data.entries[0]);other.p.closeSalary();late.resolve({data:detail()});await wait;assert.equal(other.p.data.salaryDetail,null)
})
test('uncertain save blocks duplicate submission and closes safely on hide until refreshed',async()=>{
 const pending=deferred(),{p,calls}=setup(o=>o.method==='PUT'?pending.promise:Promise.resolve({data:detail()}));await p.openSalary(p.data.entries[0]);p.salaryAttendanceInput({detail:{value:'12'}});const saving=p.saveSalaryAttendance();await p.saveSalaryAttendance();p.closeSalary();assert.equal(p.data.salaryOpen,true);pending.reject(new Error('timeout'));await saving;assert.equal(p.data.salaryNeedsRefresh,true);await p.saveSalaryAttendance();assert.equal(calls.filter(c=>c.method==='PUT').length,1);await p.reloadSalary();assert.equal(p.data.salaryNeedsRefresh,false);p.onHide();assert.equal(p.data.salaryOpen,false)
})
test('no record shows a preview, requires add permission and sends null record ID when saving',async()=>{
 const {p,calls,access}=setup(o=>({data:{...detail(),missing:true}}));access.can=key=>key!=='system:salaryRecord:add';await p.openSalary(p.data.entries[0]);assert.equal(p.data.salaryCanAdjust,false);access.can=()=>true;await p.reloadSalary();await p.saveSalaryAttendance();assert.equal(calls.find(c=>c.method==='PUT').data.recordId,null)
})
test('manual total editing is preserved inside composition and reloads the saved breakdown',async()=>{
 const {p,calls}=setup(o=>({data:o.url.endsWith('/salaries')?[]:o.url.includes('salary-detail')?detail():{}}));await p.openSalary(p.data.entries[0]);await p.editSalaryTotal();const saved=calls.find(c=>c.method==='PUT');assert.equal(saved.url,'/miniapp/admin/finance-period/salary/9007199254740997');assert.equal(saved.data.expectedAmount,'1236.75');assert.equal(saved.data.amount,'1500');assert.equal(calls.filter(c=>c.url.includes('salary-detail')).length,2)
})

test('a switched login discards pending salary replies and cannot submit old teacher data',async()=>{
 const wait=deferred(),{p,wx,calls}=setup(()=>wait.promise);let token='first';wx.getStorageSync=()=>token;
 const loading=p.openSalary(p.data.entries[0]);token='second';wait.resolve({data:detail()});await loading;assert.equal(p.data.salaryDetail,null);await p.saveSalaryAttendance();assert.equal(calls.filter(c=>c.method==='PUT').length,0)
})

test('salary month selector requests whole leap-year months without changing the finance date range',async()=>{
 const {p,calls}=setup(()=>({data:[]}));await p.loadEntries('salaries');
 assert.equal(calls[0].data.endDate,'2026-11-30');assert.equal(p.data.salaryMonth,'2026-11');
 await p.salaryMonthChange({detail:{value:'2028-02'}});
 assert.equal(calls.at(-1).data.beginDate,'2028-02-01');assert.equal(calls.at(-1).data.endDate,'2028-02-29');
 assert.equal(p.data.beginDate,'2026-11-01');assert.equal(p.data.endDate,'2026-11-15');
 p.goBack();assert.equal(p.data.section,'employee-salaries');
});

test('all three salary components open their own details and return to composition before closing',async()=>{
 const full={...detail(),lessonDetails:{weeks:[],automaticAttendanceCount:0,automaticAttendanceCommission:'0.00',classLessonAmount:'0.00',oneToOneLessonAmount:'0.00'}};
 const {p}=setup(()=>({data:full}));await p.openSalary(p.data.entries[0]);
 for(const type of ['attendance','classes','singles']){
  p.openSalaryComponent({currentTarget:{dataset:{component:type}}});
  assert.equal(p.data.salaryComponent,type);assert.equal(p.data.salaryComponentDetail.error,'');
  assert.equal(p.data.salaryScrollTarget,'salary-component-start');assert.deepEqual(Array.from(p.data.salaryComponentDetail.groups),[]);
  p.goBack();assert.equal(p.data.salaryComponent,'');assert.equal(p.data.salaryOpen,true);
 }
 p.goBack();assert.equal(p.data.salaryOpen,false);assert.equal(p.data.salaryComponentDetail,null);
});

test('component links cannot use an expired login or salary list permission',async()=>{
 const {p,access,wx}=setup();await p.openSalary(p.data.entries[0]);
 access.can=permission=>permission!=='system:salaryRecord:list';p.openSalaryComponent({currentTarget:{dataset:{component:'classes'}}});
 assert.equal(p.data.salaryComponent,'');access.can=()=>true;wx.getStorageSync=()=> 'new-login';
 p.openSalaryComponent({currentTarget:{dataset:{component:'attendance'}}});assert.equal(p.data.salaryComponent,'');
});
