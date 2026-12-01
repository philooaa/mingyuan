const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
test('quarter options exclude plain and dated one-to-one entries while preserving other filter values',async()=>{
 const response={data:{terms:[{label:'春季',value:'春季'},{label:'暑假',value:'暑假'},{label:'秋季',value:'秋季'},{label:'寒假',value:'寒假'},{label:'一对一',value:'一对一'},{label:'一对一2026-10-30',value:'一对一2026-10-30',extra:'Y'},{label:'一对一',value:'一对一2026-11-30',extra:'Y'},{label:'未识别学期',value:'未识别学期',extra:'Y'}]}}
 const source=fs.readFileSync(path.join(__dirname,'../src/api/system/timetable.js'),'utf8').replace("import request from '@/utils/request'",'').replace(/export function /g,'function ')
 const context={request:async()=>structuredClone(response)};vm.createContext(context);vm.runInContext(source,context)
 const result=await context.getTimetableDimensions()
 assert.deepEqual(Array.from(result.data.terms,term=>term.value),['春季','暑假','秋季','寒假','未识别学期'])
 assert.equal(result.data.terms[4].extra,'Y');assert.equal(response.data.terms.length,8)
})
