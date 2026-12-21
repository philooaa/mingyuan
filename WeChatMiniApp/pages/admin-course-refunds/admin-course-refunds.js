const t = require('../../utils/tuition')
const access = require('../../utils/access')
const base = '/system/course-refunds'
const labels = { WAIT_ADMIN:'待管理员确认', WAIT_ARCHIVE:'待教务退款归档', SUCCESS:'已退款退课', REJECTED:'已驳回' }
const display = row => {if(!row||typeof row.courseRefundId!=='string'||!/^\d+$/.test(row.courseRefundId)||!labels[row.refundStatus])throw new Error('处理结果尚未确定，请刷新核对，勿重复操作');return {...row,statusText:labels[row.refundStatus],amountText:t.money(row.amount),evidenceIndexes:Array.from({length:Number(row.evidenceCount||0)},(_,i)=>i)}}
Page({
 data:{loading:false,busy:false,error:'',detail:null,rows:[],total:0,pageNum:1,keyword:'',filters:['全部退费','待管理员确认','待教务归档','已退款退课','已驳回'],filterIndex:0,allowed:{},formOpen:false,formStep:'course',courseKeyword:'',courses:[],courseTotal:0,coursePage:1,selected:null,amount:'',reason:'',remark:'',evidence:[],searching:false,uploading:false},
 onLoad(options={}){this.id=String(options.id||'');this._visit=0;this.setData({isDetail:!!this.id})},
 onShow(){this._active=true;const token=wx.getStorageSync('token'),role=access.selected();if(this._token&&(this._token!==token||this._role!==role)){this._choosing=false;this.setData({uploading:false,evidence:[],detail:null,rows:[],allowed:{},formOpen:false})}if(this._choosing||this.data.uploading)return;this._visit++;this._token=token;this._role=role;return this.load()},
 onHide(){this._active=false;if(!this._choosing&&!this.data.uploading)this._visit++},
 onUnload(){this._unloaded=true;this._active=false;this._visit++},
 current(visit=this._visit){return !this._unloaded&&this._active&&visit===this._visit&&this._token===wx.getStorageSync('token')&&this._role===access.selected()},
 preparation(){return (access.roles().includes('education')&&access.selected()==='education')||(String((getApp().globalData.userInfo||{}).userId)==='1'&&access.selected()==='admin')},
 async permissions(){const token=wx.getStorageSync('token');const info=await t.request({url:'/getInfo'});if(token!==wx.getStorageSync('token'))throw new Error('登录已变化，请重新打开页面');Object.assign(getApp().globalData,{roles:info.roles||[],permissions:info.permissions||[]});return {list:t.can('system:tuitionRefund:list'),query:t.can('system:tuitionRefund:query'),create:this.preparation()&&t.can('system:tuitionRefund:apply'),archive:this.preparation()&&t.can('system:tuitionRefund:archive'),confirm:access.selected()==='admin'&&access.has('admin')&&t.can('system:tuitionRefund:markRefunded')}},
 async load(reset=true){if(this.data.busy)return;const visit=this._visit,sequence=this._sequence=(this._sequence||0)+1;this.setData({loading:true,error:'',allowed:{}});try{
  if(!access.staff()||!['admin','education'].includes(access.selected()))throw new Error('仅授权教务或管理员可处理退费')
  const allowed=await this.permissions();if(!this.current(visit)||sequence!==this._sequence)return;this.setData({allowed});if(!allowed[this.id?'query':'list'])throw new Error('当前账号没有退费查看权限')
  const pageNum=reset?1:this.data.pageNum+1,res=await t.request({url:this.id?base+'/'+this.id:base,data:this.id?{}:{keyword:this.data.keyword,refundStatus:['','WAIT_ADMIN','WAIT_ARCHIVE','SUCCESS','REJECTED'][this.data.filterIndex],pageNum,pageSize:20}})
  if(!this.current(visit)||sequence!==this._sequence)return
  if(this.id){if(String((res.data||{}).courseRefundId)!==this.id)throw new Error('退费记录不存在');this.setData({detail:display(res.data)})}else this.setData({rows:(reset?[]:this.data.rows).concat((res.rows||[]).map(display)),total:res.total||0,pageNum})
 }catch(e){if(this.current(visit))this.setData({error:e.message})}finally{if(this.current(visit)&&sequence===this._sequence)this.setData({loading:false})}},
 onPullDownRefresh(){return this.load().finally(()=>wx.stopPullDownRefresh())},
 onReachBottom(){if(!this.id&&!this.data.loading&&this.data.rows.length<this.data.total)return this.load(false)},
 input(e){const field=e.currentTarget.dataset.field;if(!this.data.busy&&!this.data.uploading&&['keyword','courseKeyword','amount','reason','remark'].includes(field))this.setData({[field]:e.detail.value})},
 filter(e){this.setData({filterIndex:Number(e.detail.value)});return this.load()},
 search(){return this.load()},
 legacy(){wx.navigateTo({url:'/pages/admin-tuition-refunds/admin-tuition-refunds?legacy=1'})},
 openDetail(e){if(this.data.allowed.query)wx.navigateTo({url:'/pages/admin-course-refunds/admin-course-refunds?id='+encodeURIComponent(e.currentTarget.dataset.id)})},
 openCreate(){if(this.data.allowed.create)this.setData({formOpen:true,formStep:'course',selected:null,courses:[],courseTotal:0,amount:'',reason:'',courseKeyword:'',error:''})},
 closeCreate(){if(!this.data.busy)this.setData({formOpen:false})},
 async searchCourses(e){if(this.data.searching||!this.data.allowed.create)return;const next=e&&e.currentTarget&&e.currentTarget.dataset.next,pageNum=next?this.data.coursePage+1:1,visit=this._visit;this.setData({searching:true,error:''});try{const res=await t.request({url:base+'/courses',data:{keyword:this.data.courseKeyword,pageNum,pageSize:20}});if(this.current(visit))this.setData({courses:(next?this.data.courses:[]).concat((res.rows||[]).map(r=>({...r,paidText:t.money(r.paidAmount),refundableText:t.money(r.refundableAmount)}))),courseTotal:res.total||0,coursePage:pageNum})}catch(e){if(this.current(visit))this.setData({error:e.message})}finally{if(this.current(visit))this.setData({searching:false})}},
 selectCourse(e){if(this.data.busy)return;const selected=this.data.courses[Number(e.currentTarget.dataset.index)];if(!selected||t.cents(selected.refundableAmount)<=0)return;const same=this.data.selected&&this.data.selected.enrollmentId===selected.enrollmentId;const pending=t.savedIntent('course-refund',selected.enrollmentId);this.setData({selected,formStep:'amount',error:'',amount:pending?pending.amount:same?this.data.amount:'',reason:pending?pending.reason:same?this.data.reason:''})},
 reselectCourse(){if(!this.data.busy)this.setData({formStep:'course',error:''})},
 async create(){if(!this.data.selected||this.data.busy)return;const selected=this.data.selected;return this.run(async visit=>{
  const amount=t.amount(this.data.amount),reason=this.data.reason.trim();const pending=t.savedIntent('course-refund',selected.enrollmentId);if(pending&&(t.amount(pending.amount)!==amount||pending.reason!==reason)){this.setData({amount:pending.amount,reason:pending.reason});throw new Error('原申请结果待核对，已恢复原金额和原因，请再次确认或刷新列表')}if(t.cents(amount)<=0||t.cents(amount)>t.cents(selected.refundableAmount)||!reason||reason.length>500)throw new Error('请填写可退范围内的金额及退费原因')
  if(!await t.confirm('确认课程退费','学生：'+selected.studentName+'；课程：'+selected.courseName+'；退费 '+t.money(amount)+' 元。提交管理员确认，归档后仅退出此课程。')||!this.current(visit))return
  const body=t.intent('course-refund',selected.enrollmentId,{enrollmentId:selected.enrollmentId,amount,reason});const res=await t.request({url:base,method:'POST',data:body});const created=display(res.data);t.clearIntent('course-refund',selected.enrollmentId)
  if(this.current(visit)){this.setData({formOpen:false});wx.navigateTo({url:'/pages/admin-course-refunds/admin-course-refunds?id='+created.courseRefundId})}
 },'create')},
 async confirm(e){const approved=e.currentTarget.dataset.approved==='yes';return this.run(async visit=>{const detail=this.data.detail;if(!detail||detail.refundStatus!=='WAIT_ADMIN')throw new Error('退费状态已变化');const remark=this.data.remark.trim();if(!approved&&!remark)throw new Error('请填写驳回原因');if(!await t.confirm(approved?'管理员确认退费':'驳回退费',approved?'确认同意退还 '+detail.amountText+' 元？由教务实际退款并上传凭证后才退出该课程。':'确定驳回此申请？')||!this.current(visit))return;const res=await t.request({url:base+'/'+this.id+'/confirm',method:'POST',data:{approved,remark,version:detail.version}});if(this.current(visit))this.setData({detail:display(res.data),remark:''})},'confirm')},
 chooseEvidence(){
  const remaining=6-this.data.evidence.length
  if(!this.current()||!this.data.allowed.archive||this.data.detail?.refundStatus!=='WAIT_ARCHIVE'||this.data.busy||this.data.uploading||this._choosing||remaining<=0)return
  const picker={},visit=this._visit,token=this._token,role=this._role
  this._choosing=picker
  // Native album and camera screens may hide the page before returning files.
  const sameOwner=()=>!this._unloaded&&visit===this._visit&&token===wx.getStorageSync('token')&&role===access.selected()
  const finish=()=>{
   if(this._choosing!==picker)return false
   this._choosing=false
   return sameOwner()
  }
  const fail=error=>{
   if(finish()&&!/cancel/i.test(error?.errMsg||''))this.setData({error:'无法选择凭证，请检查微信的相册或相机权限后重试'})
  }
  const selected=files=>{
   if(finish()&&files.length&&this.data.allowed.archive&&this.data.detail?.refundStatus==='WAIT_ARCHIVE'){
    return this.uploadFiles(files,token,sameOwner)
   }
  }
  wx.showActionSheet({itemList:['从相册选择图片','拍照上传','从微信聊天选择 PDF 或图片'],fail,success:choice=>{
   if(this._choosing!==picker||!sameOwner()){finish();return}
   if(choice.tapIndex===2){
    wx.chooseMessageFile({count:remaining,type:'file',extension:['pdf','png','jpg','jpeg'],fail,
     success:r=>selected(r.tempFiles||[])})
   }else if(choice.tapIndex===0||choice.tapIndex===1){
    const camera=choice.tapIndex===1
    wx.chooseMedia({count:camera?1:remaining,mediaType:['image'],sourceType:[camera?'camera':'album'],sizeType:['compressed'],fail,
     success:r=>selected((r.tempFiles||[]).map(file=>({path:file.tempFilePath,size:file.size,name:camera?'拍照退款凭证':'相册退款凭证'})))})
   }else finish()
  }})
 },
 async uploadFiles(files,token,sameOwner){
  this.setData({uploading:true,error:''})
  try{
   for(const file of files){
    if(!sameOwner()||this.data.evidence.length>=6)return
    if(!file.path||!file.size||file.size>10*1024*1024)throw new Error('请选择10MB以内的PDF或图片')
    const key=await new Promise((resolve,reject)=>wx.uploadFile({
     url:getApp().globalData.baseUrl+base+'/'+this.id+'/evidence',
     filePath:file.path,name:'file',header:{Authorization:'Bearer '+token},timeout:30000,
     success:r=>{try{const data=JSON.parse(r.data);if(r.statusCode!==200||data.code!==200||!data.data?.evidenceKey)throw new Error(data.msg||'上传失败');resolve(data.data.evidenceKey)}catch(e){reject(e)}},
     fail:()=>reject(new Error('上传失败，请重试'))
    }))
    if(sameOwner())this.setData({evidence:this.data.evidence.concat({key,name:file.name||'退款凭证'})})
   }
  }catch(e){if(sameOwner())this.setData({error:e.message})}
  finally{if(sameOwner())this.setData({uploading:false})}
 },
 removeEvidence(e){if(!this.data.busy&&!this.data.uploading)this.setData({evidence:this.data.evidence.filter((_,i)=>i!==Number(e.currentTarget.dataset.index))})},
 archive(){return this.run(async visit=>{const detail=this.data.detail;if(!detail||detail.refundStatus!=='WAIT_ARCHIVE'||!this.data.evidence.length)throw new Error('请先上传实际退款记录');if(!await t.confirm('确认退款归档并退课','确认已实际退款 '+detail.amountText+' 元并保存凭证？完成后该学员退出“'+detail.courseName+'”，历史考勤保留，其他课程不受影响。')||!this.current(visit))return;const res=await t.request({url:base+'/'+this.id+'/archive',method:'POST',data:{version:detail.version,evidenceKeys:this.data.evidence.map(e=>e.key),remark:this.data.remark.trim()}});if(this.current(visit))this.setData({detail:display(res.data),evidence:[],remark:''})},'archive')},
 async run(action,permission){if(this.data.busy||this.data.loading||this.data.uploading)return;const visit=this._visit;this.setData({busy:true,error:''});try{const allowed=await this.permissions();if(!this.current(visit))return;this.setData({allowed});if(!allowed[permission])throw new Error('当前身份无权执行此步骤');await action(visit)}catch(e){if(this.current(visit))this.setData({error:e.uncertain?'处理结果待核对，请刷新状态后再操作。':e.message})}finally{if(this.current(visit))this.setData({busy:false})}},
 evidence(e){if(!this.data.allowed.query)return;const token=this._token,index=Number(e.currentTarget.dataset.index);wx.downloadFile({url:getApp().globalData.baseUrl+base+'/'+this.id+'/evidence/'+index,header:{Authorization:'Bearer '+token},success:r=>{if(!this.current()||r.statusCode!==200)return wx.showToast({title:'凭证下载失败',icon:'none'});wx.getFileSystemManager().readFile({filePath:r.tempFilePath,success:f=>{const head=String.fromCharCode(...new Uint8Array(f.data).slice(0,5));if(head==='%PDF-')wx.openDocument({filePath:r.tempFilePath,fileType:'pdf',showMenu:true});else wx.previewImage({urls:[r.tempFilePath]})}})},fail:()=>wx.showToast({title:'凭证下载失败',icon:'none'})})}
})
