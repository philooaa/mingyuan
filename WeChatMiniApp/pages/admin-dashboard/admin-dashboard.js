const { request } = require('../../utils/request')
const access = require('../../utils/access')
const { weekStart, addDays, formatDate } = require('../../utils/course-calendar')
const { buildSalaryComponent } = require('../../utils/salary-components')
function currentStatisticsPeriod() {
 const today=new Date(Date.now()+8*60*60*1000).toISOString().slice(0,10)
 return {courseYear:today.slice(0,4),weekStart:formatDate(weekStart(today))}
}
function weekOptions(year) {
 const options=[{value:'',label:'全部周次'}]
 if(!year)return options
 const last=new Date(Number(year),11,31)
 for(let monday=weekStart(year+'-01-01');monday<=last;monday=addDays(monday,7)){
  const isoYear=addDays(monday,3).getFullYear()
  const firstMonday=weekStart(isoYear+'-01-04')
  const number=1+Math.round((monday-firstMonday)/(7*86400000))
  const first=formatDate(monday),lastDay=formatDate(addDays(monday,6))
  options.push({value:first,label:'第'+number+'周（'+first.slice(5)+' 至 '+lastDay.slice(5)+'）'})
 }
 return options
}
function monthRange(month) {
 if(!/^\d{4}-\d{2}$/.test(String(month)))throw new Error('请选择有效工资月份');
 const [year,number]=month.split('-').map(Number);
 if(year<2000||year>2100||number<1||number>12)throw new Error('请选择有效工资月份');
 return {beginDate:month+'-01',endDate:month+'-'+new Date(year,number,0).getDate()};
}
Page({
 data: { statsCourses:[],statsCoursesTotal:0,statsCoursesHasMore:false,statsCourse:null, statsStudentOpen:false,statsStudent:null,statsStudentRows:[],statsStudentLoading:false,statsStudentError:'',statsStudentHasMore:false,statsStudentTotal:0, statsFilter:{courseYear:'',termName:'',stage:'',subjectName:'',weekStart:'',teacherId:''}, statsFields:[], statsOptions:{}, statsOptionsLoading:false, statsLoading:false, statsError:'', statsReport:null, statsRows:[], statsDetailsLoading:false, statsDetailsError:'', statsHasMore:false, statsDetailsTotal:0, statsMetric:'registered', salaryOpen:false, salaryComponent:'', salaryComponentDetail:null, salaryScrollTarget:'', salaryDetail:null, salaryLoading:false, salaryError:'', salarySaving:false, salaryNeedsRefresh:false, salaryAttendanceInput:'', salaryAttendanceTotal:'0.00', salaryCanAdjust:false, salaryCanEditTotal:false, salaryEntryAllowed:false, salaryMonth:'', section:'home', date:'', loading:false, error:'', weekStart:'', weekEnd:'', lessons:[], refunds:[], teacherRows:[], teachers:[], total:0, refundTotal:'0.00', terms:['全部季度'], courses:['全部课程'], times:['全部时段'], termIndex:0, courseIndex:0, timeIndex:0 },
 onShow() { this.setData({salaryEntryAllowed:this.canViewSalary()});if(access.selected()!=='admin' || !access.has('admin') || !access.can('system:enrollment:list') || !access.can('system:tuition:list')) { this.invalidateStatistics();this.invalidateSalary();wx.showToast({title:'无权查看数据看板',icon:'none'}); return } if(!this.data.date){const now=new Date();this.setData({date:[now.getFullYear(),String(now.getMonth()+1).padStart(2,'0'),String(now.getDate()).padStart(2,'0')].join('-')})} this._statsVisible=true;if(['statistics','course-students'].includes(this.data.section))this.initStatistics();this.load(); if(access.can('system:finance:list')){if(!this.data.beginDate){const today=this.data.date;this.setData({beginDate:today.slice(0,7)+'-01',endDate:today})}this.loadFinance()} },
 async load() {
  const version=this._version=(this._version||0)+1; this.setData({loading:true,error:''})
  try { const res=await request({url:'/miniapp/admin/teaching-dashboard',data:this.data.date?{date:this.data.date}:{}}); if(version!==this._version)return
   const d=res.data, rows=d.teachers||[], unique=(key)=>Array.from(new Set(rows.map(r=>r[key]).filter(v=>v!==null&&v!==undefined&&String(v).trim()))).sort((a,b)=>String(a).localeCompare(String(b),'zh-CN'))
   const normalized=rows.map(r=>({...r,termLabel:[r.courseYear,r.termName].filter(Boolean).join(' · ')}));
   this.setData({weekStart:d.weekStart,weekEnd:d.weekEnd,lessons:d.lessons||[],refunds:d.refunds||[],teacherRows:normalized,total:(d.lessons||[]).reduce((s,r)=>s+Number(r.consumptionCount||0),0),refundTotal:(d.refunds||[]).reduce((s,r)=>s+Number(r.approvedAmount||0),0).toFixed(2),terms:['全部季度',...uniqueTerm(normalized)],courses:['全部课程',...unique('courseClassName')],times:['全部时段',...unique('timeSlot')],termIndex:0,courseIndex:0,timeIndex:0}); this.filter()
  } catch(e) { if(version===this._version)this.setData({error:e.message||'加载失败',lessons:[],refunds:[],teachers:[]}) } finally {if(version===this._version)this.setData({loading:false})}
 },
 onHide(){this.invalidateStatistics();this.invalidateSalary()},
 onUnload(){this._version=(this._version||0)+1;this._entriesVersion=(this._entriesVersion||0)+1;this.invalidateStatistics();this.invalidateSalary()},
 openSalaryPrint(){if(!this.canViewSalary())return;const scope='teachers';wx.navigateTo({url:'/pages/salary-print/salary-print?scope='+scope+'&month='+encodeURIComponent(this.data.salaryMonth||this.data.date.slice(0,7))})},
 canViewSalary(){return access.selected()==='admin' && access.has('admin') && access.can('system:finance:list') && access.can('system:salaryRecord:list')},
 openSection(e){const section=e.currentTarget.dataset.section;if(['employee-salaries','staff-salaries','salaries'].includes(section)&&!this.canViewSalary())return;if(section==='staff-salaries'){wx.navigateTo({url:'/pages/admin-staff/admin-staff?mode=salary'});return;}if(!['statistics','lessons','history','teachers','finance','finance-months','finance-sources','refunds','salaries','employee-salaries','expenses'].includes(section))return;this.setData({section});if(section==='statistics'){this._statsVisible=true;return this.initStatistics()}if(section==='history')this.openHistory();if(section==='salaries'||section==='expenses')return this.loadEntries(section)},
 goBack(){
  if(this.data.statsStudentOpen){this.closeStatsStudent();return}
  this._statsDetailsVersion=(this._statsDetailsVersion||0)+1;this.setData({statsDetailsLoading:false});
  if(this.data.salaryOpen){if(this.data.salaryComponent)this.backSalaryComposition();else this.closeSalary();return}this.closeDetail();this.closeHistory();
  const section=this.data.section;
  if(section==='course-students'){this.setData({section:'statistics',statsCourse:null,statsRows:[]});return}
  if(section==='statistics')this.invalidateStatistics();
  this.setData({section:section==='salaries'?'employee-salaries':section==='history'?'statistics':['finance-months','finance-sources','refunds','expenses'].includes(section)?'finance':'home'});if(section==='history'&&!this.data.statsReport&&this.statsAllowed())return this.initStatistics();
 },
 async showLesson(e){const item=this.data.lessons[Number(e.currentTarget.dataset.index)];if(!item)return;this.setData({detailTitle:item.courseClassName+' · '+item.classDate,detailOpen:true,detailRows:[],detailError:'',detailLoading:true});const v=this._detailVersion=(this._detailVersion||0)+1;try{const r=await request({url:'/miniapp/admin/teaching-dashboard/lesson-details',data:{scheduleId:item.scheduleId,date:item.classDate}});if(v===this._detailVersion)this.setData({detailRows:r.data||[]})}catch(err){if(v===this._detailVersion)this.setData({detailError:err.message||'加载失败'})}finally{if(v===this._detailVersion)this.setData({detailLoading:false})}},
 closeDetail(){this._detailVersion=(this._detailVersion||0)+1;this.setData({detailOpen:false})},
 async openHistory(){this.setData({historyOpen:true,historyRows:[],historyPage:0,historyError:''});await this.loadHistory(0)},
 async loadHistory(page){if(this.data.historyLoading)return;const v=this._historyVersion=(this._historyVersion||0)+1;this.setData({historyLoading:true,historyError:''});try{const r=await request({url:'/miniapp/admin/teaching-dashboard/weekly-history',data:{page}});if(v===this._historyVersion && this.data.historyOpen)this.setData({historyRows:page?this.data.historyRows.concat(r.data||[]):r.data||[],historyPage:page})}catch(e){if(v===this._historyVersion)this.setData({historyError:e.message||'加载失败'})}finally{if(v===this._historyVersion)this.setData({historyLoading:false})}},
 moreHistory(){this.loadHistory((this.data.historyPage||0)+1)}, closeHistory(){this._historyVersion=(this._historyVersion||0)+1;this.setData({historyOpen:false,historyLoading:false})},
 retryHistory(){this.loadHistory(this.data.historyPage||0)},
 async loadFinance(){const v=this._financeVersion=(this._financeVersion||0)+1;this.setData({financeLoading:true,financeError:''});try{const r=await request({url:'/miniapp/admin/finance-period',data:{beginDate:this.data.beginDate,endDate:this.data.endDate}});if(v===this._financeVersion)this.setData({finance:r.data})}catch(e){if(v===this._financeVersion)this.setData({finance:null,financeError:e.message||'财务数据加载失败'})}finally{if(v===this._financeVersion)this.setData({financeLoading:false})}},
 financeDate(e){const key=e.currentTarget.dataset.key,value=e.detail.value,other=key==='beginDate'?this.data.endDate:this.data.beginDate;if(key==='beginDate'&&value>other||key==='endDate'&&value<other){wx.showToast({title:'开始日期不能晚于结束日期',icon:'none'});return}this.invalidateSalary();this.setData({[key]:value});if(this.data.section==='salaries')this.loadEntries('salaries');this.loadFinance()},
 async loadEntries(section){const v=this._entriesVersion=(this._entriesVersion||0)+1;this.setData({entries:[],entriesLoading:true,entriesError:''});try{const range=section==='salaries'?this.salaryRange():{beginDate:this.data.beginDate,endDate:this.data.endDate};if(section==='salaries')this.setData({salaryMonth:range.beginDate.slice(0,7)});const r=await request({url:'/miniapp/admin/finance-period/'+section,data:range});if(v===this._entriesVersion&&this.data.section===section)this.setData({entries:r.data||[]})}catch(e){if(v===this._entriesVersion)this.setData({entriesError:e.message||'加载失败'})}finally{if(v===this._entriesVersion)this.setData({entriesLoading:false})}},
 salaryRange(){return monthRange(this.data.salaryMonth || (this.data.beginDate || this.data.date || new Date().toISOString()).slice(0,7))},
 salaryMonthChange(e){
  if(this._salaryWritePending||this.data.entrySaving||this.data.salarySaving||!this.canViewSalary())return;
  try{monthRange(e.detail.value)}catch(error){wx.showToast({title:error.message,icon:'none'});return}
  this.invalidateSalary();this.setData({salaryMonth:e.detail.value});return this.loadEntries('salaries');
 },
 reloadEntries(){return this.loadEntries(this.data.section)},
 async addExpense(){
  if(this.data.entrySaving)return;const section='expenses',still=()=>this.data.section===section;
  this.setData({entrySaving:true});
  try {
   const typesRes=await request({url:'/miniapp/admin/finance-period/expense-types'});if(!still())return;
   const types=typesRes.data||[];if(!types.length)throw new Error('暂无可用支出类型');
   const choice=await new Promise(resolve=>wx.showActionSheet({itemList:types.map(t=>t.dictLabel),success:resolve,fail:()=>resolve({tapIndex:-1})}));if(!still()||choice.tapIndex<0||!types[choice.tapIndex])return;
   const prompt=(title,placeholder)=>new Promise(resolve=>wx.showModal({title,editable:true,placeholderText:placeholder,success:resolve,fail:()=>resolve({confirm:false})}));
   const title=await prompt('成本摘要（选填）','可留空');if(!title.confirm||!still())return;const name=String(title.content||'').trim();if(name.length>100)throw new Error('摘要不能超过100字');
   const detail=await prompt('成本明细（选填）','可留空');if(!detail.confirm||!still())return;const description=String(detail.content||'').trim();if(description.length>500)throw new Error('明细不能超过500字');
   const value=await prompt('成本金额','请输入金额（元）');if(!value.confirm||!still())return;const amount=String(value.content||'').trim();if(!/^\d{1,8}(\.\d{1,2})?$/.test(amount))throw new Error('请输入有效金额');
   const date=this.data.endDate,type=types[choice.tapIndex];const confirm=await new Promise(resolve=>wx.showModal({title:'确认新增成本',content:`${name || "未填写摘要"}：${amount}元，日期 ${date}，类型 ${type.dictLabel}。`,success:resolve,fail:()=>resolve({confirm:false})}));if(!confirm.confirm||!still())return;
   await request({url:'/miniapp/admin/finance-period/expense',method:'POST',data:{title:name,detail:description,expenseType:type.dictValue,amount,expenseDate:date}});wx.showToast({title:'已保存',icon:'success'});await Promise.all([this.loadEntries(section),this.loadFinance()]);
  }catch(e){wx.showToast({title:e.message||'保存失败',icon:'none'})}finally{this.setData({entrySaving:false})}
 },
 editEntry(e){const section=this.data.section,item=(this.data.entries||[])[Number(e.currentTarget.dataset.index)];if(!item||this.data.entrySaving)return;if(section==='salaries')return this.openSalary(item);if(section==='expenses')return this.editAmount(item,section)},
 async editAmount(item,section){
  if(this.data.entrySaving)return false;
  const salary=section==='salaries',missing=salary&&item.missing,old=missing?'':String(salary?item.totalAmount:item.amount);
  const version=this._salaryVersion,still=()=>this.data.section===section&&(!salary||this.salaryCurrent(version));
  const dialog=await new Promise(resolve=>wx.showModal({title:salary?(missing?'录入整月工资':'修改整月工资'):'修改成本金额',content:old,editable:true,placeholderText:'请输入金额（元）',success:resolve,fail:()=>resolve({confirm:false})}));
  if(!dialog.confirm||!still())return false;
  const amount=String(dialog.content||'').trim();if(!/^\d{1,8}(\.\d{1,2})?$/.test(amount)){wx.showToast({title:'请输入有效金额',icon:'none'});return false}
  this.setData({entrySaving:true});
  try{
   await request({url:'/miniapp/admin/finance-period/'+(missing?'salary':(salary?'salary/':'expense/')+(salary?item.recordId:item.expenseId)),method:missing?'POST':'PUT',data:missing?{teacherId:item.teacherId,salaryMonth:item.salaryMonth,amount}:{amount,expectedAmount:old}});
   if(still())wx.showToast({title:'已保存',icon:'success'});
   await Promise.all([this.loadEntries(section),this.loadFinance()]);return true;
  }catch(err){if(still()){if(salary)this.setData({salaryNeedsRefresh:true});wx.showToast({title:err.message||'保存失败',icon:'none'})}return false}
  finally{this.setData({entrySaving:false})}
 },
 salarySession(){return typeof wx.getStorageSync==='function'?(wx.getStorageSync('token')||''):''},
 salaryCurrent(version){return this._salarySession===this.salarySession()&&version===this._salaryVersion&&this.data.salaryOpen&&this.data.section==='salaries'&&access.selected()==='admin'&&access.has('admin')&&access.can('system:finance:list')},
 invalidateSalary(){this._salaryVersion=(this._salaryVersion||0)+1;this.setData({salaryOpen:false,salaryComponent:'',salaryComponentDetail:null,salaryScrollTarget:'',salaryDetail:null,salaryLoading:false,salaryError:''})},
 closeSalary(){if(this._salaryWritePending||this.data.entrySaving)return;this.invalidateSalary()},
 noop(){},
 async openSalary(item){
  if(this._salaryWritePending||access.selected()!=='admin'||!access.has('admin')||!access.can('system:finance:list')||!access.can('system:salaryRecord:list'))return;
  this._salarySession=this.salarySession();
  this._salaryTarget={teacherId:item.teacherId,salaryMonth:item.salaryMonth,...monthRange(item.salaryMonth)};
  this.setData({salaryOpen:true,salaryComponent:'',salaryComponentDetail:null,salaryScrollTarget:'salary-composition-start',salaryDetail:null,salaryError:'',salaryAttendanceInput:'',salaryNeedsRefresh:false});
  return this.reloadSalary();
 },
 salaryUrl(path){const t=this._salaryTarget;return '/miniapp/admin/finance-period/'+path+'/'+encodeURIComponent(t.teacherId)+'?salaryMonth='+encodeURIComponent(t.salaryMonth)+'&beginDate='+t.beginDate+'&endDate='+t.endDate},
 async reloadSalary(){
  if(this._salaryWritePending||!this.data.salaryOpen)return;
  const v=this._salaryVersion=(this._salaryVersion||0)+1;this.setData({salaryLoading:true,salaryError:'',salaryDetail:null});
  try{const r=await request({url:this.salaryUrl('salary-detail')});if(this.salaryCurrent(v))this.applySalary(r.data)}
  catch(e){if(this.salaryCurrent(v))this.setData({salaryError:e.message||'工资明细加载失败'})}
  finally{if(this.salaryCurrent(v))this.setData({salaryLoading:false})}
 },
 applySalary(detail){
  if(!detail||!detail.record)throw new Error('工资明细返回不完整，请刷新');
  const r=detail.record,money=v=>Number(v||0).toFixed(2),types=[['primaryClass','小学班课'],['jhClass','初高中班课'],['specialClass','特价课'],['primary1on1','小学一对一'],['junior1on1','初中一对一'],['senior1on1','高中一对一']];
  const breakdown=types.map(([key,label])=>({key,label,count:r[key+'Count']||0,hours:r[key+'Hours']||0,amount:money(r[key+'Amount'])}));
  const canEdit=access.can('system:salaryRecord:edit')&&(!detail.missing||access.can('system:salaryRecord:add'));
  const value={...detail,breakdown,classLessonAmount:money(breakdown.slice(0,3).reduce((sum,item)=>sum+Number(item.amount),0)),oneToOneLessonAmount:money(breakdown.slice(3).reduce((sum,item)=>sum+Number(item.amount),0)),hasFixedCommission:Number(r.commissionAmount||0)!==0,baseAmount:money(r.baseSalary),lessonAmount:money(r.lessonAmount),fixedCommission:money(r.commissionAmount),otherAmount:money(detail.otherAdjustment),hasOther:Number(detail.otherAdjustment||0)!==0,totalAmount:money(r.totalAmount),attendanceUnitPrice:money(r.classAttendanceUnitPrice),attendanceCommission:money(r.classAttendanceCommission),periodAmount:money(detail.periodAmount)};
  this.setData({salaryDetail:value,salaryComponentDetail:this.data.salaryComponent?buildSalaryComponent(value,this.data.salaryComponent):null,salaryAttendanceInput:String(r.classAttendanceCount||0),salaryAttendanceTotal:value.attendanceCommission,salaryCanAdjust:canEdit&&!!detail.attendance&&!detail.attendanceError,salaryCanEditTotal:canEdit,salaryNeedsRefresh:false});
 },
 openSalaryComponent(e){
  const type=e.currentTarget.dataset.component;
  if(!['attendance','classes','singles'].includes(type)||this._salaryWritePending||this.data.salaryLoading||!this.salaryCurrent(this._salaryVersion)||!access.can('system:salaryRecord:list')||!this.data.salaryDetail)return;
  this.setData({salaryComponent:type,salaryComponentDetail:buildSalaryComponent(this.data.salaryDetail,type),salaryScrollTarget:'salary-component-start'});
 },
 backSalaryComposition(){
  if(this._salaryWritePending||this.data.entrySaving)return;
  this.setData({salaryComponent:'',salaryComponentDetail:null,salaryScrollTarget:'salary-composition-start'});
 },
 salaryAttendanceInput(e){this.setData({salaryAttendanceInput:e.detail.value});this.previewSalaryCommission()},
 previewSalaryCommission(){
  const detail=this.data.salaryDetail;if(!detail)return;const n=String(this.data.salaryAttendanceInput).trim();
  if(!/^\d+$/.test(n)||Number(n)>1000000000){this.setData({salaryAttendanceTotal:'—'});return}
  const cents=Math.round(Number(detail.attendanceUnitPrice)*100)*Number(n);
  this.setData({salaryAttendanceTotal:Number.isSafeInteger(cents)&&cents<=9999999999?(cents/100).toFixed(2):'超出金额范围'});
 },
 saveSalaryAttendance(){return this.adjustSalaryAttendance(false)},
 resetSalaryAttendance(){return this.adjustSalaryAttendance(true)},
 async adjustSalaryAttendance(reset){
  const d=this.data.salaryDetail;
  if(!this.salaryCurrent(this._salaryVersion)||!access.can('system:salaryRecord:edit')||!d||!this.data.salaryCanAdjust||this.data.salaryLoading||this._salaryWritePending||this.data.salaryNeedsRefresh||this.data.entrySaving)return;
  const count=String(this.data.salaryAttendanceInput).trim();if(!reset&&(!/^\d+$/.test(count)||Number(count)>1000000000)){wx.showToast({title:'人次须为0至10亿的整数',icon:'none'});return}
  const r=d.record,v=this._salaryVersion,url=this.salaryUrl('salary-attendance');
  this._salaryWritePending=true;this.setData({salarySaving:true});
  try{
   const res=await request({url,method:'PUT',data:{count:reset?null:Number(count),recordId:d.missing?null:r.recordId,expectedTotalAmount:String(r.totalAmount||0),expectedCount:r.classAttendanceCount||0,expectedUnitPrice:String(r.classAttendanceUnitPrice||0),expectedCommission:String(r.classAttendanceCommission||0)}});
   if(this.salaryCurrent(v)){this.applySalary(res.data);wx.showToast({title:reset?'已恢复自动统计并更新工资':'人次与工资已更新',icon:'success'})}
   if(this.salaryCurrent(v))await Promise.all([this.loadEntries('salaries'),this.loadFinance()]);
  }catch(e){if(this.salaryCurrent(v)){this.setData({salaryNeedsRefresh:true});wx.showToast({title:e.message||'保存结果未确认，请刷新核对',icon:'none'})}}
  finally{this._salaryWritePending=false;this.setData({salarySaving:false})}
 },
 async editSalaryTotal(){
  if(!this.salaryCurrent(this._salaryVersion)||!access.can('system:salaryRecord:edit')||!this.data.salaryCanEditTotal||this._salaryWritePending||this.data.salaryLoading||this.data.salaryNeedsRefresh)return;
  const d=this.data.salaryDetail;if(!d)return;
  const v=this._salaryVersion;this._salaryWritePending=true;this.setData({salarySaving:true});
  let saved=false;
  try{saved=await this.editAmount({...d.record,missing:d.missing},'salaries')}
  finally{this._salaryWritePending=false;this.setData({salarySaving:false})}
  if(saved&&this.salaryCurrent(v))await this.reloadSalary();
 },
 statsSession(){return typeof wx.getStorageSync==='function'?(wx.getStorageSync('token')||''):''},
 statsAllowed(){return this._statsVisible!==false&&this._statsToken===this.statsSession()&&access.selected()==='admin'&&access.has('admin')&&access.can('system:enrollment:list')&&access.can('system:tuition:list')},
 invalidateStatistics(){this.closeStatsStudent();this._statsVisible=false;this._statsVersion=(this._statsVersion||0)+1;this._statsOptionsVersion=(this._statsOptionsVersion||0)+1;this._statsDetailsVersion=(this._statsDetailsVersion||0)+1;this._statsApplied=null;this.setData({statsReport:null,statsCourses:[],statsCoursesTotal:0,statsCoursesHasMore:false,statsCourse:null,statsRows:[],statsDetailsTotal:0,statsHasMore:false,statsLoading:false,statsOptionsLoading:false,statsDetailsLoading:false,...(this.data.section==='course-students'?{section:'statistics'}:{})})},
 async initStatistics(){
  this._statsToken=this.statsSession();if(!this.statsAllowed())return;
  if(!this._statsInitialized)this.setData({statsFilter:{...this.data.statsFilter,...currentStatisticsPeriod()}})
  if(this._statsInitialized){this.buildStatsFields();return this.loadStatistics()}
  const v=this._statsOptionsVersion=(this._statsOptionsVersion||0)+1;this.setData({statsOptionsLoading:true,statsError:''});
  try{
   const r=await request({url:'/miniapp/admin/teaching-dashboard/statistics/options'});if(!this.statsAllowed()||v!==this._statsOptionsVersion)return;
   const raw=r.data||{},options={},definitions=[['courseYear','年份','years','全部年份'],['termName','季度','terms','全部季度'],['stage','学段','stages','全部学段'],['subjectName','学科','subjects','全部学科'],['teacherId','教师','teachers','全部教师']];
   definitions.forEach(([key,label,source,all])=>{options[key]=[{value:'',label:all},...(raw[source]||[]).map(o=>({value:String(o.value),label:o.label}))]});
   const year=currentStatisticsPeriod().courseYear;if(!options.courseYear.some(o=>o.value===year))options.courseYear.splice(1,0,{value:year,label:year+'年'});
   const filters={...this.data.statsFilter};Object.keys(filters).forEach(key=>{if(options[key]&&!options[key].some(o=>o.value===String(filters[key])))filters[key]=''});
   this._statsInitialized=true;this.setData({statsOptions:options,statsFilter:filters});this.buildStatsFields();await this.loadStatistics();
  }catch(e){if(this.statsAllowed()&&v===this._statsOptionsVersion)this.setData({statsError:e.message||'筛选项加载失败'})}
  finally{if(this.statsAllowed()&&v===this._statsOptionsVersion)this.setData({statsOptionsLoading:false})}
 },
 buildStatsFields(){
  const labels={courseYear:'年份',termName:'季度',stage:'学段',subjectName:'学科',weekStart:'周次',teacherId:'教师'}
  const filter=this.data.statsFilter
  const fields=Object.entries(labels).map(([key,label])=>{
   const options=key==='weekStart'?weekOptions(filter.courseYear):this.data.statsOptions[key]||[]
   const index=Math.max(0,options.findIndex(option=>option.value===String(filter[key])))
   const disabled=!filter.courseYear&&(key==='termName'||key==='weekStart')
   return {key,label,options,index,disabled,current:disabled?'请先选年份':options[index]?.label||label}
  })
  const statsWeekRange=filter.weekStart ? filter.weekStart+' 至 '+formatDate(addDays(weekStart(filter.weekStart),6)) : ''
  this.setData({statsFields:fields,statsWeekRange})
 },
 statsQuery(){
  const filter=this.data.statsFilter,data={}
  for(const [key,value] of Object.entries(filter)){
   if(value!==''&&value!=null&&(filter.courseYear||!['termName','weekStart'].includes(key)))data[key]=value
  }
  return data
 },
 statisticsChange(e){
  if(!this.statsAllowed()||this.data.statsOptionsLoading)return
  const key=e.currentTarget.dataset.key,field=this.data.statsFields.find(item=>item.key===key)
  const option=field?.options[Number(e.detail.value)]
  if(!option||field.disabled)return
  const filter={...this.data.statsFilter,[key]:option.value}
  if(key==='courseYear'&&option.value!==this.data.statsFilter.courseYear){
   const period=currentStatisticsPeriod()
   filter.termName=''
   filter.weekStart=option.value===period.courseYear?period.weekStart:''
  }
  this.setData({statsFilter:filter});this.buildStatsFields();return this.loadStatistics()
 },
 resetStatistics(){if(!this.statsAllowed())return;this.setData({statsFilter:{...currentStatisticsPeriod(),termName:'',stage:'',subjectName:'',teacherId:''}});this.buildStatsFields();return this.loadStatistics()},
 async loadStatistics(more=false){
  if(!this.statsAllowed()||more&&this.data.statsLoading)return;
  if(!more){this.closeStatsStudent();this._statsDetailsVersion=(this._statsDetailsVersion||0)+1;this.setData({section:'statistics',statsCourse:null,statsRows:[],statsDetailsLoading:false});}
  const v=this._statsVersion=(this._statsVersion||0)+1,scope=more?{...this._statsApplied}:this.statsQuery(),page=more?(this._statsCoursesPage||1)+1:1;
  if(!more)this._statsApplied=null;
  this.setData({statsLoading:true,statsError:'',...(more?{}:{statsReport:null,statsCourses:[],statsCoursesTotal:0,statsCoursesHasMore:false})});
  try{
   const r=await request({url:'/miniapp/admin/teaching-dashboard/statistics/courses',data:{...scope,page,pageSize:30}});if(!this.statsAllowed()||v!==this._statsVersion||this.data.section!=='statistics')return;
   const d=r.data;if(!d||!Array.isArray(d.rows)||!Number.isFinite(Number(d.registeredCount))||!Number.isFinite(Number(d.consumedCount)))throw new Error('课程统计结果不完整，请重试');
   this._statsApplied={...scope};this._statsCoursesPage=page;this.setData({statsReport:{registeredCount:d.registeredCount,consumedCount:d.consumedCount},statsCourses:more?this.data.statsCourses.concat(d.rows):d.rows,statsCoursesTotal:d.total,statsCoursesHasMore:!!d.hasMore});
  }catch(e){if(this.statsAllowed()&&v===this._statsVersion)this.setData({statsError:e.message||'统计加载失败'})}
  finally{if(this.statsAllowed()&&v===this._statsVersion)this.setData({statsLoading:false})}
 },
 retryStatistics(){return this._statsInitialized?this.loadStatistics(!!this.data.statsCourses.length):this.initStatistics()},
 moreStatsCourses(){return this.loadStatistics(true)},
 openStatsCourse(e){
  if(!this.statsAllowed()||!this._statsApplied||this.data.statsLoading||this.data.section!=='statistics')return;
  const course=this.data.statsCourses[Number(e.currentTarget.dataset.index)];if(!course||!course.scheduleId)return;
  this.closeStatsStudent();this._statsDetailsVersion=(this._statsDetailsVersion||0)+1;this.setData({section:'course-students',statsCourse:course,statsRows:[],statsDetailsTotal:0,statsDetailsLoading:false,statsHasMore:false});return this.loadStatisticsDetails(false);
 },
 async loadStatisticsDetails(more=false){
  if(!this.statsAllowed()||!this._statsApplied||this.data.statsDetailsLoading||this.data.section!=='course-students'||!this.data.statsCourse)return;
  const version=this._statsDetailsVersion=(this._statsDetailsVersion||0)+1,scopeVersion=this._statsVersion,courseId=this.data.statsCourse.scheduleId,page=more?(this._statsDetailsPage||1)+1:1,scope={...this._statsApplied};
  this.setData({statsDetailsLoading:true,statsDetailsError:'',...(more?{}:{statsRows:[]})});
  const current=()=>this.statsAllowed()&&version===this._statsDetailsVersion&&scopeVersion===this._statsVersion&&this.data.section==='course-students'&&this.data.statsCourse?.scheduleId===courseId;
  try{
   const r=await request({url:'/miniapp/admin/teaching-dashboard/statistics/course-students',data:{...scope,scheduleId:courseId,page,pageSize:30}});if(!current())return;
   const d=r.data;if(!d||!Array.isArray(d.rows))throw new Error('学员总览返回不完整');this._statsDetailsPage=page;
   this.setData({statsRows:more?this.data.statsRows.concat(d.rows):d.rows,statsDetailsTotal:d.total,statsHasMore:!!d.hasMore,statsCourse:{...this.data.statsCourse,registeredCount:d.registeredCount,consumedCount:d.consumedCount}});
  }catch(e){if(current())this.setData({statsDetailsError:e.message||'学员总览加载失败'})}
  finally{if(current())this.setData({statsDetailsLoading:false})}
 },
 moreStatistics(){return this.loadStatisticsDetails(true)},
 retryStatisticsDetails(){return this.loadStatisticsDetails(!!this.data.statsRows.length)},
 closeStatsStudent(){this._statsStudentVersion=(this._statsStudentVersion||0)+1;this._statsStudentTarget=null;this.setData({statsStudentOpen:false,statsStudent:null,statsStudentRows:[],statsStudentLoading:false,statsStudentError:'',statsStudentHasMore:false,statsStudentTotal:0})},
 openStatsStudent(e){
  if(!this.statsAllowed()||!this._statsApplied||this.data.section!=='course-students'||!this.data.statsCourse)return;
  const row=this.data.statsRows[Number(e.currentTarget.dataset.index)];if(!row||!row.studentKey)return;
  this.closeStatsStudent();this._statsStudentTarget={studentKey:row.studentKey,scheduleId:this.data.statsCourse.scheduleId,scope:{...this._statsApplied},scopeVersion:this._statsVersion};
  this.setData({statsStudentOpen:true,statsStudent:row});return this.loadStatsStudent(false);
 },
 async loadStatsStudent(more=false){
  const target=this._statsStudentTarget;
  if(!this.statsAllowed()||!this.data.statsStudentOpen||!target||this.data.statsStudentLoading||target.scopeVersion!==this._statsVersion)return;
  const version=this._statsStudentVersion=(this._statsStudentVersion||0)+1,page=more?(this._statsStudentPage||1)+1:1;
  const current=()=>this.statsAllowed()&&this.data.statsStudentOpen&&this._statsStudentTarget===target&&target.scopeVersion===this._statsVersion&&version===this._statsStudentVersion&&this.data.section==='course-students'&&this.data.statsCourse?.scheduleId===target.scheduleId;
  this.setData({statsStudentLoading:true,statsStudentError:'',...(more?{}:{statsStudentRows:[]})});
  try{
   const r=await request({url:'/miniapp/admin/teaching-dashboard/statistics/course-student-lessons',data:{...target.scope,scheduleId:target.scheduleId,studentKey:target.studentKey,page,pageSize:30}});if(!current())return;
   const d=r.data;if(!d||!Array.isArray(d.rows))throw new Error('每讲明细返回不完整');
   this._statsStudentPage=page;this.setData({statsStudentRows:more?this.data.statsStudentRows.concat(d.rows):d.rows,statsStudentTotal:d.total,statsStudentHasMore:!!d.hasMore,statsStudent:{...this.data.statsStudent,consumedCount:d.personCount,consumedActualCount:d.consumedActualCount}});
  }catch(e){if(current())this.setData({statsStudentError:e.message||'每讲明细加载失败'})}
  finally{if(current())this.setData({statsStudentLoading:false})}
 },
 moreStatsStudent(){return this.loadStatsStudent(true)},
 retryStatsStudent(){return this.loadStatsStudent(!!this.data.statsStudentRows.length)},
 dateChange(e){this.setData({date:e.detail.value});this.load()},
 change(e){this.setData({[e.currentTarget.dataset.key]:Number(e.detail.value)});this.filter()},
 filter(){const d=this.data, grouped=new Map();d.teacherRows.filter(r=>(!d.termIndex||r.termLabel===d.terms[d.termIndex])&&(!d.courseIndex||r.courseClassName===d.courses[d.courseIndex])&&(!d.timeIndex||r.timeSlot===d.times[d.timeIndex])).forEach(r=>{const key=r.teacherId?'id:'+r.teacherId:'name:'+r.teacherName;if(!grouped.has(key))grouped.set(key,{key,name:r.teacherName,count:0});grouped.get(key).count+=Number(r.studentCount||0)});this.setData({teachers:Array.from(grouped.values())})}
})
function uniqueTerm(rows){return Array.from(new Set(rows.map(r=>r.termLabel).filter(Boolean))).sort().reverse()}
