const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path')
const source=fs.readFileSync(path.join(__dirname,'../src/views/system/timetable/timetableStartBuckets.js'),'utf8')
const modulePromise=import('data:text/javascript;base64,'+Buffer.from(source).toString('base64'))
test('six buckets include exactly the requested starting-minute boundaries',async()=>{
 const m=await modulePromise
 for(const [value,expected] of [['08:00','8:00'],['08:30:59','8:00'],['10:15','10:15'],['10:30','10:15'],['13:15','13:15'],['13:30','13:15'],['15:00','15:30'],['15:30','15:30'],['17:30','17:30'],['17:30:59','17:30'],['18:30','18:30'],['20:40','18:30'],['23:59','18:30']])assert.equal(m.startBucket({startTime:value}),expected,value)
 for(const value of ['07:59','08:31','10:14','10:31','13:14','13:31','14:59','15:31','17:29','17:31','18:29'])assert.equal(m.startBucket({startTime:value}),m.OTHER_TIME,value)
})
test('actual start is authoritative; missing time uses a recognizable legacy label without losing bad data',async()=>{
 const m=await modulePromise
 assert.equal(m.startBucket({startTime:'20:40',timeSlot:'8:00-10:00'}),'18:30')
 assert.equal(m.startBucket({timeSlot:'周六 8:30-10:00'}),'8:00')
 for(const s of [{},{timeSlot:'未识别时段'},{startTime:'25:00',timeSlot:'8:00-10:00'}])assert.equal(m.startBucket(s),m.MISSING_TIME)
})
test('grouping preserves original courses and times, including unassigned rooms and unmatched starts',async()=>{
 const m=await modulePromise,early={scheduleId:'1',classroomId:'9',startTime:'08:00',endTime:'10:00',timeSlot:'8:00-10:00'},later={scheduleId:'2',classroomId:9,startTime:'08:30',endTime:'10:00',timeSlot:'8:30-10:00'}
 const raw={'9@8:30-10:00':[later],'9@8:00-10:00':[early],'-@-':[{scheduleId:'3',classroomId:null,startTime:'17:31'},{scheduleId:'4',classroomId:null}]},snapshot=JSON.stringify(raw)
 const grouped=m.bucketMap(raw);assert.deepEqual(grouped['9@8:00'],[early,later]);assert.equal(grouped['-@其他时间'].length,1);assert.equal(grouped['-@未指定时段'].length,1)
 assert.equal(JSON.stringify(raw),snapshot);assert.equal(Object.values(grouped).flat().length,4)
 assert.deepEqual(m.bucketColumns(raw).map(x=>x.value),['8:00','10:15','13:15','15:30','17:30','18:30','其他时间','未指定时段'])
 assert.deepEqual(m.bucketColumns({}).map(x=>x.value),['8:00','10:15','13:15','15:30','17:30','18:30'])
})
test('adding in a bucket chooses a complete enabled interval; it never invents an ending time',async()=>{
 const m=await modulePromise,options=[{value:'8:30-10:00'},{value:'8:00-10:00'},{value:'15:00-17:00'},{value:'15:30-17:30'}]
 assert.equal(m.presetTimeSlot('8:00',options),'8:00-10:00');assert.equal(m.presetTimeSlot('15:30',options),'15:30-17:30')
 assert.equal(m.presetTimeSlot('其他时间',options),'');assert.equal(m.presetTimeSlot('10:15',options),'')
})
test('conflict warnings use actual overlapping intervals across buckets, not card count',async()=>{
 const m=await modulePromise,a={classroomId:1,startTime:'18:30',endTime:'20:00'},b={classroomId:1,startTime:'20:00',endTime:'22:00'}
 assert.equal(m.overlappingCourses([a,b]).length,0)
 const c={classroomId:1,startTime:'20:40',endTime:'22:40'};assert.deepEqual(m.overlappingCourses([b,c]),[b,c])
 const early={classroomId:1,startTime:'08:30',endTime:'10:30'},next={classroomId:1,startTime:'10:15',endTime:'12:15'};assert.equal(m.overlappingCourses([early,next]).length,2)
 assert.equal(m.overlappingCourses([b,{...c,classroomId:2}]).length,0)
 assert.equal(m.overlappingCourses([{...b,classroomId:null},{...c,classroomId:null}]).length,0)
 assert.equal(m.overlappingCourses([{...b,startDate:'2026-09-01',endDate:'2026-09-30'},{...c,startDate:'2026-10-01',endDate:'2026-10-31'}]).length,0)
})

test('classroom order compares floors and room numbers numerically without changing the source',async()=>{
 const m=await modulePromise,names=['万达21楼教室1','万达7楼教室10','万达7楼教室8','万达7楼教室2']
 const rooms=names.map((classroomName,i)=>({classroomName,classroomId:i+1,sheetCode:i===2?'7-1':''})),snapshot=JSON.stringify(rooms)
 assert.deepEqual(m.sortClassrooms(rooms).map(x=>x.classroomName),['万达7楼教室2','万达7楼教室8','万达7楼教室10','万达21楼教室1'])
 assert.equal(JSON.stringify(rooms),snapshot)
})
