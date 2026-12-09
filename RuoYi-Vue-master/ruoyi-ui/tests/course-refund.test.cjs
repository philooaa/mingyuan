const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
const file=path.resolve(__dirname,'../src/views/system/tuitionRefund/CourseRefund.vue')
function harness(extra={}){
 const source=fs.readFileSync(file,'utf8').match(/<script>([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm,'').replace('export default','definition ='),store=new Map(),calls=[]
 const record={courseRefundId:'9007199254740993',studentName:'孩子',courseName:'数学',amount:'150.00',refundStatus:'WAIT_ADMIN',version:0,evidenceCount:0}
 const context={definition:null,sessionStorage:{getItem:k=>store.get(k)||null,setItem:(k,v)=>store.set(k,v),removeItem:k=>store.delete(k)},listCourseRefunds:async()=>({rows:[],total:0}),getCourseRefund:async()=>({data:record}),createCourseRefund:async body=>{calls.push({method:'create',body:structuredClone(body)});return {data:record}},confirmCourseRefund:async(id,body)=>{calls.push({method:'confirm',id,body:structuredClone(body)});return {data:{...record,refundStatus:'WAIT_ARCHIVE',version:1}}},archiveCourseRefund:async(id,body)=>{calls.push({method:'archive',id,body:structuredClone(body)});return {data:{...record,refundStatus:'SUCCESS',version:2}}},uploadCourseRefundEvidence:async(id,raw)=>{calls.push({method:'upload',id});return {data:{evidenceKey:'proof.png'}}},...extra}
 vm.runInNewContext(source,context);const d=context.definition,p={...d.data(),$store:{getters:{roles:['education'],id:'5',permissions:['*:*:*']}},$confirm:async()=>true}
 for(const [key,fn]of Object.entries(d.methods))p[key]=fn.bind(p)
 for(const [key,fn]of Object.entries(d.computed))Object.defineProperty(p,key,{get:()=>fn.call(p)})
 p.load=async()=>{};return {p,calls,store,record}
}
test('course refund Vue template and script compile with current Vue2 tools',()=>{
 const compiler=require('vue-template-compiler'),parser=require('@babel/parser'),sfc=compiler.parseComponent(fs.readFileSync(file,'utf8'))
 assert.deepEqual(compiler.compile(sfc.template.content).errors,[]);parser.parse(sfc.script.content,{sourceType:'module'})
})
test('web administrator confirmation preserves exact course request and approved amount',async()=>{
 const h=harness();h.p.detail=h.record;assert.equal(h.p.canPrepare,true);assert.equal(h.p.canConfirm,false);h.p.$store.getters.roles=['business_admin'];assert.equal(h.p.canPrepare,false);assert.equal(h.p.canConfirm,true)
 await h.p.confirm(true);assert.deepEqual(h.calls[0],{method:'confirm',id:'9007199254740993',body:{approved:true,remark:'',version:0}});assert.equal(h.p.detail.refundStatus,'WAIT_ARCHIVE');assert.equal(h.calls.some(c=>c.method==='archive'),false)
})
test('web upload belongs to current course request and archive submits immutable version with proofs',async()=>{
 const h=harness();h.p.detail={...h.record,refundStatus:'WAIT_ARCHIVE',version:1};h.p.detailOpen=true
 await h.p.archive();assert.equal(h.calls.length,0)
 await h.p.addFile({uid:1,size:10,name:'退款.png',raw:{}});assert.equal(h.calls[0].id,h.record.courseRefundId);assert.deepEqual(Array.from(h.p.evidenceKeys),['proof.png'])
 await h.p.archive();assert.deepEqual(h.calls[1],{method:'archive',id:h.record.courseRefundId,body:{version:1,evidenceKeys:['proof.png'],remark:''}});assert.equal(h.p.detail.refundStatus,'SUCCESS')
})
test('malformed create response retains web retry intent and changing amount cannot alter it',async()=>{
 const h=harness({createCourseRefund:async()=>({data:{}})});h.p.selected={enrollmentId:'9007199254740994',studentName:'孩子',courseName:'数学',refundableAmount:'800.00'};h.p.form={amount:'150',reason:'已沟通退课'}
 await h.p.create();assert.match(h.p.dialogError,/结果尚未确定/);assert.ok(h.store.get('course-refund:9007199254740994'))
 h.p.form.amount='200';await h.p.create();assert.equal(h.p.form.amount,'150');assert.match(h.p.dialogError,/恢复原金额/)
})
