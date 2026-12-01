<template>
  <div class="app-container">
    <el-alert title="教务可修改家长和老师的密码，管理员可修改所有小程序用户的密码。仅修改小程序登录密码，不影响网页登录密码；代设后仍提醒用户本人改密。" type="info" :closable="false" style="margin-bottom:20px" />
    <el-form :inline="true" @submit.native.prevent="search"><el-form-item label="用户"><el-input v-model="keyword" placeholder="姓名、手机号或账号" clearable @keyup.enter.native="search" /></el-form-item><el-form-item><el-button type="primary" icon="el-icon-search" @click="search">搜索</el-button></el-form-item></el-form>
    <el-table v-loading="loading" :data="users"><el-table-column prop="nickName" label="姓名" /><el-table-column prop="userName" label="账号" /><el-table-column prop="phonenumber" label="手机号" /><el-table-column prop="roleNames" label="身份" /><el-table-column label="状态"><template slot-scope="s">{{ s.row.status === '0' ? '正常' : '已停用' }}</template></el-table-column><el-table-column label="操作" width="190"><template slot-scope="s"><el-button type="text" @click="edit(s.row)">修改小程序密码</el-button></template></el-table-column></el-table>
    <pagination v-show="total > 0" :total="total" :page.sync="pageNum" :limit.sync="pageSize" @pagination="load" />
    <el-dialog title="修改用户小程序密码" :visible.sync="open" width="440px" :close-on-click-modal="false" :before-close="close">
      <p>{{ target.nickName || target.userName }} · {{ target.phonenumber }}</p><el-form ref="form" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="新密码" prop="newPassword"><el-input v-model="form.newPassword" type="password" show-password maxlength="72" placeholder="6位及以上数字，最长72位" :disabled="saving" /></el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword"><el-input v-model="form.confirmPassword" type="password" show-password maxlength="72" :disabled="saving" /></el-form-item>
      </el-form><span slot="footer"><el-button :disabled="saving" @click="close">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存小程序密码</el-button></span>
    </el-dialog>
  </div>
</template>
<script>
import { listPasswordUsers, resetMiniappPassword } from '@/api/system/miniappPassword'
export default {
  name: 'MiniappPassword',
  data() { return { keyword: '', users: [], total: 0, pageNum: 1, pageSize: 20, loading: false, open: false, saving: false, target: {}, form: { newPassword: '', confirmPassword: '' },
    rules: { newPassword: [{ required: true, pattern: /^[0-9]{6,72}$/, message: '请输入6位及以上数字密码，最长72位', trigger: 'blur' }], confirmPassword: [{ required: true, validator: (rule, value, callback) => value === this.form.newPassword ? callback() : callback(new Error('两次输入的密码不一致')), trigger: 'blur' }] } } },
  created() { this.load() },
  methods: {
    async load() { const generation = this._generation = (this._generation || 0) + 1; this.loading = true; try { const r = await listPasswordUsers({ keyword: this.keyword.trim(), pageNum: this.pageNum, pageSize: this.pageSize }); if (generation === this._generation) { this.users = r.data.rows || []; this.total = r.data.total || 0 } } finally { if (generation === this._generation) this.loading = false } },
    search() { this.pageNum = 1; this.load() },
    edit(user) { this.target = user; this.form = { newPassword: '', confirmPassword: '' }; this.open = true; this.$nextTick(() => this.$refs.form.clearValidate()) },
    close() { if (!this.saving) { this.open = false; this.form = { newPassword: '', confirmPassword: '' } } },
    save() { this.$refs.form.validate(async valid => { if (!valid || this.saving) return; this.saving = true; try { await resetMiniappPassword(this.target.userId, this.form.newPassword); this.saving = false; this.close(); this.$modal.msgSuccess('小程序密码已修改') } finally { this.saving = false } }) }
  }
}
</script>
