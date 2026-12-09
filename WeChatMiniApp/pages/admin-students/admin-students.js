const { request } = require('../../utils/request')
const { paymentStatus } = require('../../utils/enrollment-payment-status')
const access = require('../../utils/access')

// 报名状态里出现「取消」即视为已取消；其余（报名成功 / 1 / 待确认…）视为在读
function isActiveStatus(s) {
  const v = String(s == null ? '' : s).trim()
  if (!v) return false
  return v !== '2' && v !== '3' && v.indexOf('取消') < 0 && v.indexOf('拒绝') < 0
}

function dateOnly(v) { return (v || '').slice(0, 10) }
async function allEnrollments() {
  const rows=[]; let page=1, total=0
  do {
    const result=await request({url:'/system/enrollment/list',data:{pageNum:page,pageSize:500}})
    const batch=result.rows || []; total=Number(result.total || 0); rows.push(...batch); page++
    if(!batch.length && rows.length<total) throw new Error('报名数据未能完整加载，请重试')
  } while(rows.length<total)
  return rows
}

// 真名优先；真名是纯英文账号名（如 teacher_demo）而昵称是中文时，用昵称更可读
function pickRealName(nick, real) {
  const n = (nick || '').trim()
  const r = (real || '').trim()
  if (!r) return n
  if (!n) return r
  if (/^[\x00-\x7F]+$/.test(r) && /[\u4e00-\u9fa5]/.test(n)) return n
  return r
}

Page({
  data: {
    loading: false,
    keyword: '',
    filterStatus: '',
    quarterIndex: 0,
    quarterOptions: [{label:'全部季度',value:''}],
    list: [],
    shown: [],
    pageSize: 30,
    shownCount: 0,
    hasMore: true,
    total: 0,
    showEmpty: false,
    detail: null,
    canManageAccounts: false,
    canSupplementStudents: false,
    canDeleteOrders:false, deletingOrder:false,
    canEditProfiles:false, editMode:false, deletingProfile:false,
    statusOptions: [
      { label: '全部', value: '' },
      { label: '已支付', value: '已支付' },
      { label: '未支付', value: '未支付' },
      { label: '待核价', value: '待核价' },
      { label: '未报名', value: '未报名' }
    ]
  },

  onShow() { this._visible=true;this.setData({canSupplementStudents:this.canSupplementStudents(),canDeleteOrders:this.canDeleteOrders(),canEditProfiles:this.canEditProfiles(),canManageAccounts:access.selected()==='admin' && access.has('admin') && access.can('edu:transaction:manage')});this.load() },
  canSupplementStudents(){return ['admin','education'].includes(access.selected()) && access.staff()},
  openSupplementStudents(){if(this.canSupplementStudents())wx.navigateTo({url:'/pages/attendance-roster/attendance-roster'})},
  onHide(){this._visible=false;this._loadVersion=(this._loadVersion||0)+1;this.setData({detail:null,loading:false,editMode:false})},
  onUnload(){this.onHide()},
  canDeleteOrders(){return typeof access.selected==='function'&&['admin','education'].includes(access.selected())&&(access.has('admin')||access.has('education'))&&(access.can('system:enrollment:remove')||access.can('system:tuition:collect'))},
  canEditProfiles(){return typeof access.selected==='function'&&['admin','education'].includes(access.selected())&&(access.has('admin')||access.has('education'))&&access.can('system:enrollment:remove')},
  onPullDownRefresh() { this.load().finally(() => wx.stopPullDownRefresh()) },
  onReachBottom() { this.showMore() },

  async load() {
    const version=this._loadVersion=(this._loadVersion||0)+1,session=typeof wx.getStorageSync==='function'?wx.getStorageSync('token'):'';const current=()=>version===this._loadVersion&&this._visible!==false&&(typeof wx.getStorageSync!=='function'||wx.getStorageSync('token')===session);
    this.setData({ loading: true })
    try {
      const [enrollRows, teacherRes, profilesRes, optionRes] = await Promise.all([
        allEnrollments(),
        // 教师花名册：排课里存的是昵称（如「张老师」），这里换成真名展示
        request({ url: '/system/salaryConfig/teachers' }).catch(() => ({ data: [] })),
        request({url:'/miniapp/admin/enrollment/student-profiles'}),
        request({url:'/miniapp/admin/enrollment/filter-options'})
      ])
      if(!current())return
      const nameByNick = {}
      ;(teacherRes.data || []).forEach((t) => {
        const nick = (t.teacherName || '').trim()
        const real = pickRealName(nick, t.realName)
        // 昵称与真名都建映射：新数据 enrollment.teacherName 已是真名，旧数据可能还是昵称
        if (nick && !nameByNick[nick]) nameByNick[nick] = real
        if (real && !nameByNick[real]) nameByNick[real] = real
      })
      const realName = (n) => {
        const v = (n || '').trim()
        if (!v) return '—'
        return nameByNick[v] || v
      }

      const rows = enrollRows.filter((r) => r.delFlag !== '2' && (r.courseDelFlag == null || String(r.courseDelFlag) === '0'))
      // 优先按稳定学生身份聚合；无学生 ID 的旧报名仅在家长与姓名唯一匹配时归入档案。
      const map = {}
      const order = []
      const profileNames = {},profileAccounts={},seenEnrollmentIds=new Set()
      ;(profilesRes.data || []).forEach(st=>{
        const parentId=String(st.parentId || ''), studentName=String(st.studentName || '').trim()
        if(!studentName || !st.studentId)return
        const key='student:'+String(st.studentId), nameKey=parentId+'|'+studentName
        if(map[key])return
        String(st.accountIds||'').split(',').filter(Boolean).forEach(id=>{profileAccounts[id]=key})
        ;(profileNames[nameKey] ||= []).push(key)
        map[key]={key,studentId:String(st.studentId),canDeleteProfile:[true,1,'1'].includes(st.canDelete),parentId,studentName,studentPhone:st.studentPhone || '',contactPhone:'',parentPhone:st.parentPhone || '',courses:[],activeCount:0,cancelledCount:0,latestTime:''}
        order.push(key)
      })
      rows.forEach((r) => {
        if(r.enrollmentId){const id=String(r.enrollmentId);if(seenEnrollmentIds.has(id))return;seenEnrollmentIds.add(id)}
        const studentName = (r.studentName || '').trim()
        if (!studentName) return
        const parentId = r.parentId == null ? '' : String(r.parentId)
        const nameKey = `${parentId}|${studentName}`
        const accountKey=r.lessonAccountId&&profileAccounts[String(r.lessonAccountId)],accountProfile=accountKey&&map[accountKey]
        const idKey = accountProfile&&accountProfile.parentId===parentId&&accountProfile.studentName===studentName?accountKey:r.studentId?'student:'+String(r.studentId):''
        if(!idKey && (profileNames[nameKey] || []).length>1) profileNames[nameKey].forEach(k=>{map[k].ambiguousEnrollment=true})
        const key = idKey && map[idKey] ? idKey : (!idKey && (profileNames[nameKey] || []).length===1 ? profileNames[nameKey][0] : idKey || 'legacy:'+nameKey)
        let s = map[key]
        if (!s) {
          s = map[key] = {
            key,
            parentId,
            studentName,
            studentPhone: '',
            contactPhone: '',
            parentPhone: '',
            courses: [],
            activeCount: 0,
            cancelledCount: 0,
            latestTime: ''
          }
          order.push(key)
        }
        if (!s.studentPhone && r.studentPhone) s.studentPhone = r.studentPhone
        if (!s.contactPhone && r.contactPhone) s.contactPhone = r.contactPhone
        if (!s.parentPhone && r.parentPhone) s.parentPhone = r.parentPhone

        const active = isActiveStatus(r.enrollmentStatus)
        if (active) s.activeCount += 1
        else s.cancelledCount += 1

        const time = r.createTime || ''
        if (time > s.latestTime) s.latestTime = time

        s.courses.push({
          enrollmentId: r.enrollmentId,
          enrollmentCode: r.enrollmentCode || '—',
          orderId:r.orderEnrollmentId||r.enrollmentId,orderCode:r.orderEnrollmentCode||r.enrollmentCode||'—',
          scheduleId:r.scheduleId,
          courseDeleted: r.courseDelFlag != null && String(r.courseDelFlag) !== '0',
          courseClassName: r.courseClassName || '—',
          gradeName: r.gradeName || '—',
          subjectName: r.subjectName || '—',
          classType: r.classType || '—',
          termText: [r.courseYear, r.termName, r.periodName].filter(Boolean).join(' · ') || '季度待核对',
          quarter: r.courseYear && r.termName ? String(r.courseYear)+'|'+r.termName : '',
          teacherName: realName(r.teacherName),
          enrollmentStatus: r.enrollmentStatus || '—',
          paymentStatusText: paymentStatus(r),
          payStatus: r.payStatus || '—',
          active,
          createTime: dateOnly(r.createTime),
          remark: r.remark || ''
        })
      })

      const all = order.map((k) => {
        const s = map[k]
        s.courses.sort((a, b) => (b.createTime || '').localeCompare(a.createTime || ''))
        const courseKey=c=>c.scheduleId?String(c.scheduleId):'enrollment:'+c.enrollmentId
        s.courseCount = new Set(s.courses.map(courseKey)).size
        s.canDeleteProfile=!!s.canDeleteProfile && s.courseCount===0 && !String(s.parentPhone || '').trim()
        s.activeCount = new Set(s.courses.filter(c=>c.active && !c.courseDeleted).map(courseKey)).size
        const orders=new Map()
        s.courses.forEach((c,index)=>{const id=c.orderId?String(c.orderId):'legacy:'+index;if(!orders.has(id))orders.set(id,{orderId:c.orderId,orderCode:c.orderCode,courses:[],createTime:c.createTime});orders.get(id).courses.push(c)})
        s.orders=Array.from(orders.values()).map(order=>({...order,paymentStatusText:order.courses[0].paymentStatusText,canDelete:!!order.orderId&&order.courses.every(c=>['未支付','待核价'].includes(c.paymentStatusText))}))
        s.orderCount=s.orders.length
        s.latestDate = dateOnly(s.latestTime)
        s.statusText = s.activeCount > 0 ? `在读 ${s.activeCount} 门` : s.courseCount ? (s.courses.some(c=>c.active && c.courseDeleted) ? '无在读课程' : '已全部取消') : '未报名'
        s.searchText = [
          s.studentName, s.studentPhone, s.contactPhone, s.parentPhone,
          ...s.courses.map((c) => `${c.courseClassName} ${c.subjectName} ${c.teacherName}`)
        ].join(' ')
        return s
      }).sort((a, b) => (b.latestTime || '').localeCompare(a.latestTime || '') || a.studentName.localeCompare(b.studentName))

      this._all = all
      const quarterMap={}
      ;(optionRes.data || []).forEach(o=>{if(o.courseYear && o.termName) quarterMap[String(o.courseYear)+'|'+o.termName]=String(o.courseYear)+' · '+o.termName})
      rows.forEach(o=>{if((o.courseDelFlag == null || String(o.courseDelFlag)==='0') && o.courseYear && o.termName) quarterMap[String(o.courseYear)+'|'+o.termName]=String(o.courseYear)+' · '+o.termName})
      const previous=(this.data.quarterOptions[this.data.quarterIndex] || {}).value
      const quarterOptions=[{label:'全部季度',value:''},...Object.keys(quarterMap).sort().reverse().map(value=>({label:quarterMap[value],value}))]
      this.setData({ loading: false,quarterOptions,quarterIndex:Math.max(0,quarterOptions.findIndex(o=>o.value===previous)) })
      this.applyFilter(true)
    } catch (e) {
      if(!current())return
      this.setData({ loading: false, list: [], shown: [], showEmpty: true })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    }
  },

  onKeyword(e) { this.setData({ keyword: e.detail.value }); this.applyFilter(true) },
  onStatus(e) { this.setData({ filterStatus: e.currentTarget.dataset.value }); this.applyFilter(true) },
  onQuarter(e) { this.setData({quarterIndex:Number(e.detail.value)});this.applyFilter(true) },

  applyFilter(reset) {
    const kw = (this.data.keyword || '').trim()
    const st = this.data.filterStatus
    const quarter=(this.data.quarterOptions[this.data.quarterIndex] || {}).value || ''
    const list = (this._all || []).filter((s) => {
      const active=s.courses.filter(c=>c.active && !c.courseDeleted)
      const inQuarter=active.filter(c=>!quarter || c.quarter===quarter)
      if(st==='未报名') { if(s.ambiguousEnrollment || inQuarter.length || (quarter && active.some(c=>!c.quarter)))return false }
      else if(st) { if(!inQuarter.some(c=>c.paymentStatusText===st))return false }
      else if(quarter && !inQuarter.length)return false
      if (!kw) return true
      return (s.searchText || '').indexOf(kw) >= 0
    })
    const pageSize = this.data.pageSize
    const shownCount = reset ? Math.min(pageSize, list.length) : this.data.shownCount
    this.setData({
      list,
      total: list.length,
      shown: list.slice(0, shownCount),
      shownCount,
      hasMore: shownCount < list.length,
      showEmpty: list.length === 0
    })
  },

  showMore() {
    if (!this.data.hasMore) return
    this.setData({ shownCount: this.data.shownCount + this.data.pageSize })
    this.applyFilter(false)
  },

  openDetail(e) {
    const key = e.currentTarget.dataset.key
    const item = (this._all || []).find((s) => s.key === key)
    if (item) this.setData({ detail: item })
  },
  closeDetail() { if(!this.data.deletingOrder&&!this.data.deletingProfile)this.setData({ detail: null }) },

  toggleEditing(){if(this.canEditProfiles()&&!this.data.loading&&!this.data.deletingProfile)this.setData({editMode:!this.data.editMode})},
  async deleteProfile(e){
    if(!this.canEditProfiles()||!this.data.editMode||this.data.loading||this.data.deletingProfile)return
    const key=e.currentTarget.dataset.key,item=(this._all||[]).find(s=>s.key===key)
    if(!item||!item.studentId||!item.canDeleteProfile)return
    const session=typeof wx.getStorageSync==='function'?wx.getStorageSync('token'):''
    const current=()=>this._visible!==false&&this.data.editMode&&this.canEditProfiles()&&(typeof wx.getStorageSync!=='function'||wx.getStorageSync('token')===session)
    this.setData({deletingProfile:true})
    try{
      const answer=await new Promise(resolve=>wx.showModal({title:'删除学生档案',content:'确定删除“'+item.studentName+'”的学生档案吗？删除后将不再显示此档案。',confirmText:'确认删除',confirmColor:'#d43c3c',success:resolve,fail:()=>resolve({confirm:false})}))
      if(!answer.confirm||!current())return
      await request({url:'/miniapp/admin/enrollment/student-profiles/'+encodeURIComponent(item.studentId),method:'DELETE'})
      if(!current())return
      this.setData({detail:null});wx.showToast({title:'档案已删除',icon:'success'});await this.load()
    }catch(error){if(current()){wx.showToast({title:error.message||'删除未确认，请刷新核对',icon:'none'});await this.load()}}
    finally{this.setData({deletingProfile:false})}
  },

  openAccounts() {
    if(access.selected()!=='admin' || !access.has('admin') || !access.can('edu:transaction:manage'))return
    wx.navigateTo({url:'/pages/admin-transactions/admin-transactions'})
  },
  openStudentAccount() {
    if(access.selected()!=='admin' || !access.has('admin') || !access.can('edu:transaction:manage'))return
    const parentId=this.data.detail && this.data.detail.parentId
    if(!parentId) {wx.showToast({title:'家长账户待核对',icon:'none'});return}
    wx.navigateTo({url:'/pages/admin-transactions/admin-transactions?parentId='+encodeURIComponent(parentId)})
  },

  async deleteOrder(e){
    if(!this.canDeleteOrders()||this.data.deletingOrder||!this.data.detail)return;
    const id=String(e.currentTarget.dataset.id),order=this.data.detail.orders.find(o=>String(o.orderId)===id);if(!order||!order.canDelete)return;
    const detailKey=this.data.detail.key,session=typeof wx.getStorageSync==='function'?wx.getStorageSync('token'):'';
    const current=()=>this._visible!==false&&this.data.detail?.key===detailKey&&(typeof wx.getStorageSync!=='function'||wx.getStorageSync('token')===session)&&this.canDeleteOrders();
    this.setData({deletingOrder:true});
    try{const confirmed=await new Promise(resolve=>wx.showModal({title:'删除未缴费订单',content:'合并订单中的全部课程将一起取消并释放名额。已有收款、待核验或考勤记录时不会删除。',confirmText:'确认删除',success:resolve,fail:()=>resolve({confirm:false})}));if(!confirmed.confirm||!current())return;
      await request({url:'/miniapp/admin/enrollment/'+encodeURIComponent(id)+'/unpaid',method:'DELETE'});if(!current())return;this.setData({detail:null});wx.showToast({title:'未缴费订单已删除',icon:'none'});await this.load();
    }catch(error){if(current())wx.showToast({title:error.message||'删除未确认，请刷新核对',icon:'none'})}finally{this.setData({deletingOrder:false})}
  },
  openOrder(e){wx.navigateTo({url:'/pages/admin-tuition/admin-tuition?id='+encodeURIComponent(e.currentTarget.dataset.id)})},
  openEnrollment(e) { wx.navigateTo({url: '/pages/admin-enrollment-detail/admin-enrollment-detail?id='+e.currentTarget.dataset.id}) },
  noop() {}
})
