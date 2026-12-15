<template>
  <el-form-item v-if="form.classMode !== '2'" label="排课规则">
    <template v-if="form.classPattern === 'CUSTOM_DATES'">
      <div v-if="form.scheduleRuleName">{{ form.scheduleRuleName }} · {{ shownDates.length }} 次计划课</div>
      <el-select v-model="selected" filterable placeholder="选择或重新应用启用规则" @change="apply">
        <el-option v-for="rule in rules" :key="rule.ruleId" :value="String(rule.ruleId)" :label="rule.ruleName" />
      </el-select>
      <el-button type="text" :disabled="!selected || loading" @click="apply(selected)">应用最新规则</el-button>
      <div v-if="loading">正在读取规则…</div>
      <div v-if="shownDates.length" style="line-height:1.8;word-break:break-word">{{ shownDates.join('、') }}</div>
      <div>已有出勤的讲次和日期须保持不变。修改模板后，需重新应用才会更新本课。</div>
    </template>

  </el-form-item>
</template>
<script>
import { listRules, getRule } from '@/api/system/scheduleRule'
export default {
  name: 'ScheduleRulePicker',
  props: { form: { type: Object, required: true } },
  data () { return { rules: [], selected: '', loading: false, serial: 0 } },
  computed: { shownDates () { return this.form.effectiveDates || this.form.customDates || [] } },
  watch: {
    form (value, previous) {
      if (value === previous) return
      this.selected = value.scheduleRuleId ? String(value.scheduleRuleId) : ''; this.serial++; this.loading = false
      if (value.classPattern === 'CUSTOM_DATES') this.load()
    },
    'form.scheduleRuleId': { immediate: true, handler (id) { this.selected = id ? String(id) : '' } },
    'form.classPattern': { immediate: true, handler (value) { if (value === 'CUSTOM_DATES') this.load() } }
  },
  methods: {
    async load () { const r = await listRules({ enabledOnly: true }); this.rules = r.data || [] },
    async apply (id) {
      if (!id) return
      const serial = ++this.serial
      const form = this.form
      this.loading = true
      this.$set(form, 'ruleSelectionLoading', true)
      this.$set(form, 'ruleSelectionFailed', false)
      try {
        const r = await getRule(id)
        if (serial !== this.serial || form !== this.form || form.classPattern !== 'CUSTOM_DATES') return
        const rule = r.data
        if (rule.status !== '0' || !rule.dates || (!rule.dates.length && rule.ruleName !== '暂无排课')) throw new Error('规则已停用或未配置日期')
        const dates = [...new Set(rule.dates)].sort()
        for (const [key, value] of Object.entries({ scheduleRuleId: rule.ruleId, scheduleRuleName: rule.ruleName, scheduleRuleVersion: rule.version, customDates: dates, effectiveDates: dates, startDate: dates[0] || null, endDate: dates[dates.length - 1] || null, applyScheduleRule: true, clearScheduleRule: false })) this.$set(form, key, value)
        if (dates.length && !form.scheduleId && !form.requestedLessonCount) this.$set(form, 'requestedLessonCount', dates.length)
      } catch (e) {
        if (serial === this.serial && form === this.form) {
          this.$set(form, 'ruleSelectionFailed', true)
          if (e.message) this.$message.error(e.message)
        }
      } finally { if (serial === this.serial) { this.loading = false; this.$set(form, 'ruleSelectionLoading', false) } }
    }
  }
}
</script>
