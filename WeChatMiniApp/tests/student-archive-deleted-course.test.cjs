const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');

test('archive excludes deleted courses from quarter and payment filters but keeps disabled/stopped history',async()=>{
 const common={enrollmentStatus:'1',courseYear:2026,termName:'秋季',billingStatus:'OPEN',billingPayStatus:'1',courseDelFlag:'0'};
 const rows=[
  {...common,enrollmentId:'101',scheduleId:'11',studentId:'1',parentId:'21',studentName:'仅有已删除课',courseDelFlag:'1'},
  {...common,enrollmentId:'102',scheduleId:'12',studentId:'2',parentId:'22',studentName:'停用课学员',courseStatus:'1'},
  {...common,enrollmentId:'103',scheduleId:'13',studentId:'3',parentId:'23',studentName:'停招课学员',recruitStatus:'1'},
  {...common,enrollmentId:'104',scheduleId:'14',studentId:'4',parentId:'24',studentName:'混合报名',courseDelFlag:'2'},
  {...common,enrollmentId:'105',scheduleId:'15',studentId:'4',parentId:'24',studentName:'混合报名',billingPayStatus:'0'},
  {...common,enrollmentId:'106',scheduleId:'16',studentId:'5',parentId:'25',studentName:'删除季度不提供',courseYear:2025,termName:'春季',courseDelFlag:'1'},
  {...common,enrollmentId:'107',scheduleId:'17',studentId:'6',parentId:'26',studentName:'停招季度保留',courseYear:2025,termName:'暑假',recruitStatus:'1'}
 ];
 const profiles=[...new Map(rows.map(r=>[r.studentId,{studentId:r.studentId,parentId:r.parentId,studentName:r.studentName}])).values()];
 let def;const request=async o=>o.url==='/system/enrollment/list'?{rows,total:rows.length}:o.url.endsWith('student-profiles')?{data:profiles}:{data:[]};
 vm.runInNewContext(fs.readFileSync('WeChatMiniApp/pages/admin-students/admin-students.js','utf8'),{Page:p=>def=p,require:id=>id.includes('enrollment-payment-status')?require('../utils/enrollment-payment-status'):{request},wx:{showToast(){}}});
 const page={...def,data:structuredClone(def.data),setData(data){Object.assign(this.data,data)}};await page.load();
 const select=(quarter,status)=>{page.data.quarterIndex=page.data.quarterOptions.findIndex(o=>o.value===quarter);assert.ok(page.data.quarterIndex>=0);page.data.filterStatus=status;page.applyFilter(true);assert.equal(page.data.total,page.data.list.length);return Array.from(page.data.list,s=>s.studentName).sort()};
 assert.deepEqual(select('2026|秋季','已支付'),['停招课学员','停用课学员'].sort());
 assert.deepEqual(select('2026|秋季','未支付'),['混合报名']);
 assert.deepEqual(select('2026|秋季',''),['停招课学员','停用课学员','混合报名'].sort());
 assert.ok(select('2026|秋季','未报名').includes('仅有已删除课'));
 assert.ok(!select('','已支付').includes('仅有已删除课'));
 assert.ok(page.data.quarterOptions.every(o=>o.value!=='2025|春季'));
 assert.ok(page.data.quarterOptions.some(o=>o.value==='2025|暑假'));
 const archived=page._all.find(s=>s.studentId==='1');assert.equal(archived.activeCount,0);assert.equal(archived.statusText,'未报名');assert.equal(archived.courses.length,0);assert.equal(archived.orders.length,0);
 page.openDetail({currentTarget:{dataset:{key:archived.key}}});assert.equal(page.data.detail.courses.length,0);
 assert.equal(page._all.find(s=>s.studentId==='2').activeCount,1);assert.equal(page._all.find(s=>s.studentId==='3').activeCount,1);
});
