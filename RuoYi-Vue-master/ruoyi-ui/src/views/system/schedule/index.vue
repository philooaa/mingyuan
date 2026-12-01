<template>
  <div class="app-container edu-workspace">
    <div class="edu-page-heading"><div><h2>排课管理</h2><p>查看课程时间与教师安排，维护班课和一对一课程</p></div><div class="edu-result-count">共 <strong>{{ total }}</strong> 条排课</div></div>
    <el-form :model="queryParams" ref="queryForm" size="small" :inline="true" v-show="showSearch" label-width="100px">
      <el-form-item label="排课编码" prop="scheduleCode" v-show="showAdvancedFilters">
        <el-input
          v-model="queryParams.scheduleCode"
          placeholder="请输入排课编码"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="教室" prop="classroomId" v-show="showAdvancedFilters">
        <el-select v-model="queryParams.classroomId" filterable clearable placeholder="全部教室" @change="handleQuery"><el-option v-for="item in dims.classroomList" :key="item.classroomId" :label="item.campusName + ' · ' + item.classroomName" :value="item.classroomId" /></el-select>
      </el-form-item>
      <el-form-item label="课程年份" prop="courseYear" v-show="showAdvancedFilters">
        <el-date-picker v-model="queryParams.courseYear" type="year" value-format="yyyy" placeholder="请选择年份" clearable @change="handleQuery" />
      </el-form-item>
      <el-form-item label="季度" prop="termName" v-show="showAdvancedFilters">
        <el-select v-model="queryParams.termName" filterable clearable placeholder="全部季度" @change="handleQuery"><el-option v-for="item in dims.terms" :key="item.value" :label="item.label" :value="item.value" /></el-select>
      </el-form-item>
      <el-form-item label="期次或上课日" prop="periodName">
        <el-select v-model="queryParams.periodName" filterable clearable placeholder="全部期次或上课日" @change="handleQuery"><el-option v-for="item in periodOptions(queryParams.termName)" :key="item.value" :label="item.label" :value="item.value" /></el-select>
      </el-form-item>
      <el-form-item label="时段" prop="timeSlot" v-show="showAdvancedFilters">
        <el-select v-model="queryParams.timeSlot" filterable clearable placeholder="全部时段" @change="handleQuery"><el-option v-for="item in timeSlotOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select>
      </el-form-item>
      <el-form-item label="开始时间" prop="startTime" v-show="showAdvancedFilters">
        <el-time-picker clearable
          v-model="queryParams.startTime"
          value-format="HH:mm:ss"
          placeholder="请选择开始时间">
        </el-time-picker>
      </el-form-item>
      <el-form-item label="结束时间" prop="endTime" v-show="showAdvancedFilters">
        <el-time-picker clearable
          v-model="queryParams.endTime"
          value-format="HH:mm:ss"
          placeholder="请选择结束时间">
        </el-time-picker>
      </el-form-item>
      <el-form-item label="年级" prop="gradeName">
        <el-select v-model="queryParams.gradeName" filterable clearable placeholder="全部年级" @change="handleQuery"><el-option v-for="item in dims.grades" :key="item.value" :label="item.label" :value="item.value" /></el-select>
      </el-form-item>
      <el-form-item label="科目" prop="subjectName">
        <el-select v-model="queryParams.subjectName" filterable clearable placeholder="全部学科" @change="handleQuery"><el-option v-for="item in dims.subjects" :key="item.value" :label="item.label" :value="item.value" /></el-select>
      </el-form-item>
      <el-form-item label="教师姓名" prop="params.teacherUserId">
        <el-select v-model="queryParams.params.teacherUserId" filterable clearable placeholder="全部教师" @change="handleQuery"><el-option v-for="item in dims.teachers" :key="item.userId" :label="item.nickName + '（' + item.userName + '）'" :value="item.userId" /></el-select>
      </el-form-item>
      <el-form-item label="已报名人数" prop="enrolledCount" v-show="showAdvancedFilters">
        <el-input
          v-model="queryParams.enrolledCount"
          placeholder="请输入已报名人数"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="课程班名称" prop="courseClassName">
        <el-input
          v-model="queryParams.courseClassName"
          placeholder="请输入课程班名称"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="来源Sheet" prop="sourceSheet" v-show="showAdvancedFilters">
        <el-input
          v-model="queryParams.sourceSheet"
          placeholder="请输入来源Sheet"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="来源行" prop="sourceRow" v-show="showAdvancedFilters">
        <el-input
          v-model="queryParams.sourceRow"
          placeholder="请输入来源行"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="来源列" prop="sourceCol" v-show="showAdvancedFilters">
        <el-input
          v-model="queryParams.sourceCol"
          placeholder="请输入来源列"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="el-icon-search" size="mini" @click="handleQuery">搜索</el-button>
        <el-button icon="el-icon-refresh" size="mini" @click="resetQuery">重置</el-button>
        <el-button type="text" @click="showAdvancedFilters = !showAdvancedFilters">{{ showAdvancedFilters ? "收起更多筛选" : "更多筛选" }}</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5" v-hasPermi="['system:schedule:add']">
        <el-dropdown v-if="dims.isAdmin" trigger="click" @command="handleAdd">
          <el-button type="primary" plain icon="el-icon-plus" size="mini">
            新增<i class="el-icon-arrow-down el-icon--right"></i>
          </el-button>
          <el-dropdown-menu slot="dropdown">
            <el-dropdown-item command="class">班课</el-dropdown-item>
            <el-dropdown-item command="single">一对一</el-dropdown-item>
          </el-dropdown-menu>
        </el-dropdown>
        <el-button v-else type="primary" plain icon="el-icon-plus" size="mini" @click="handleAdd()">新增</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button
          type="success"
          plain
          icon="el-icon-edit"
          size="mini"
          :disabled="single"
          @click="handleUpdate"
          v-hasPermi="['system:schedule:edit']"
        >修改</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button
          type="danger"
          plain
          icon="el-icon-delete"
          size="mini"
          :disabled="multiple"
          @click="handleDelete"
          v-hasPermi="['system:schedule:remove']"
        >删除</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button
          type="warning"
          plain
          icon="el-icon-download"
          size="mini"
          @click="handleExport"
          v-hasPermi="['system:schedule:export']"
        >导出</el-button>
      </el-col>
      <el-checkbox v-model="showDetailedColumns" class="edu-column-toggle">详细字段</el-checkbox>
      <right-toolbar :showSearch.sync="showSearch" @queryTable="getList"></right-toolbar>
    </el-row>

    <el-table v-loading="loading" :data="scheduleList" @selection-change="handleSelectionChange">
      <el-table-column type="selection" width="55" align="center" />
      <el-table-column label="课程" prop="courseClassName" min-width="220" fixed="left"><template slot-scope="scope"><div class="edu-table-name">{{ scope.row.courseClassName || '未命名课程' }}</div><div class="edu-table-secondary">{{ scope.row.gradeName }} · {{ scope.row.subjectName }} · {{ scope.row.teacherName || '教师待配置' }}</div></template></el-table-column>
      <el-table-column label="上课时间" min-width="180"><template slot-scope="scope"><div class="edu-table-time">{{ scope.row.startTime || '待配置' }} – {{ scope.row.endTime || '待配置' }}</div><div class="course-meta-line" v-if="$courseDisplay(scope.row)">{{ $courseDisplay(scope.row) }}</div></template></el-table-column>
      <el-table-column v-if="showDetailedColumns" key="detail-scheduleId" label="排课ID" align="center" prop="scheduleId" />
      <el-table-column v-if="showDetailedColumns" key="detail-scheduleCode" label="排课编码" align="center" prop="scheduleCode" />
      <el-table-column v-if="showDetailedColumns" key="detail-classroomId" label="教室ID" align="center" prop="classroomId" />
      <el-table-column label="自定义上课地点" align="center" prop="lessonLocation" min-width="160" />
      <el-table-column v-if="showDetailedColumns" key="detail-timeSlot" label="时段" align="center" prop="timeSlot" />
      <el-table-column v-if="showDetailedColumns" key="detail-startTime" label="开始时间" align="center" prop="startTime" width="180">
        <template slot-scope="scope">
          <span>{{ scope.row.startTime || '待配置' }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="showDetailedColumns" key="detail-endTime" label="结束时间" align="center" prop="endTime" width="180">
        <template slot-scope="scope">
          <span>{{ scope.row.endTime || '待配置' }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="showDetailedColumns" key="detail-gradeName" label="年级" align="center" prop="gradeName" />
      <el-table-column v-if="showDetailedColumns" key="detail-subjectName" label="科目" align="center" prop="subjectName" />
      <el-table-column v-if="showDetailedColumns" key="detail-teacherName" label="教师姓名" align="center" prop="teacherName" />
      <el-table-column label="班型" align="center" prop="classType" />
      <el-table-column label="授课形式" align="center" width="90">
        <template slot-scope="scope">
          <el-tag size="mini" :type="scope.row.classMode === '2' ? 'warning' : 'success'">
            {{ scope.row.classMode === '2' ? '一对一' : '班课' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="报名 / 上限" align="center" width="110">
        <template slot-scope="scope">
          <span>{{ scope.row.enrolledCount || 0 }}</span>
          <span style="color: #c0c4cc"> / {{ scope.row.enrollLimit > 0 ? scope.row.enrollLimit : '不限' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="每课次课时" width="130"><template slot-scope="s">{{ s.row.lessonHours == null ? '待配置' : s.row.lessonHours + ' 小时' }}</template></el-table-column>
      <el-table-column label="课时单价" align="center" prop="unitPrice" />
      <el-table-column label="招生状态" align="center"><template slot-scope="scope">{{ { '0': '可报名', '1': '停招', '2': '满班' }[scope.row.recruitStatus] || '未知' }}</template></el-table-column>
      <el-table-column label="排课状态" align="center"><template slot-scope="scope">{{ scope.row.status === '1' ? '停用' : '正常' }}</template></el-table-column>
      <el-table-column label="排课日期" min-width="210"><template slot-scope="scope">{{ scope.row.startDate && scope.row.endDate ? `${scope.row.startDate} 至 ${scope.row.endDate}` : '待配置' }}</template></el-table-column>

      <el-table-column v-if="showDetailedColumns" key="detail-sourceSheet" label="来源Sheet" align="center" prop="sourceSheet" />
      <el-table-column v-if="showDetailedColumns" key="detail-sourceRow" label="来源行" align="center" prop="sourceRow" />
      <el-table-column v-if="showDetailedColumns" key="detail-sourceCol" label="来源列" align="center" prop="sourceCol" />
      <el-table-column v-if="showDetailedColumns" key="detail-status" label="状态" align="center" prop="status" />
      <el-table-column v-if="showDetailedColumns" key="detail-remark" label="备注" align="center" prop="remark" />
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" fixed="right" width="180">
        <template slot-scope="scope">
          <el-button
            size="mini"
            type="text"
            icon="el-icon-edit"
            @click="handleUpdate(scope.row)"
            v-hasPermi="['system:schedule:edit']"
          >{{ scope.row.classMode === '2' ? '管理' : '修改' }}</el-button>
          <el-button
            v-if="scope.row.classMode !== '2'"
            size="mini"
            type="text"
            icon="el-icon-delete"
            @click="handleDelete(scope.row)"
            v-hasPermi="['system:schedule:remove']"
          >删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination
      v-show="total>0"
      :total="total"
      :page.sync="queryParams.pageNum"
      :limit.sync="queryParams.pageSize"
      @pagination="getList"
    />

    <!-- 添加或修改课程排课对话框 -->
    <el-dialog :title="title" :visible.sync="open" width="500px" append-to-body>
      <el-form ref="form" :model="form" :rules="rules" label-width="100px">
        <el-row>
          <el-col :span="24">
            <el-form-item label="排课编码" prop="scheduleCode">
              <el-input v-model="form.scheduleCode" placeholder="留空自动生成" :disabled="!!form.scheduleId" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item v-if="form.classMode !== '2'" label="教室" prop="classroomId">
              <el-select v-model="form.classroomId" filterable placeholder="请选择教室"><el-option v-for="room in dims.classroomList" :key="room.classroomId" :value="room.classroomId" :label="`${room.campusName} · ${room.classroomName}`" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24" v-if="form.classMode === '2'">
            <el-form-item label="上课地点" prop="lessonLocation"><el-input v-model="form.lessonLocation" maxlength="255" placeholder="填写实际上课地点" /></el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="课程年份" prop="courseYear">
              <el-date-picker v-model="form.courseYear" type="year" value-format="yyyy" placeholder="请选择年份" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="季度" prop="termName">
              <el-select v-model="form.termName" filterable placeholder="请选择季度" style="width:100%"><el-option v-for="item in dims.terms" :key="item.value" :label="item.label" :value="item.value" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24"><schedule-rule-picker :form="form" /></el-col>
          <el-col :span="24"><el-form-item label="上课模式"><el-select v-model="form.classPattern" @change="onClassPatternChange" :disabled="form.classMode === '2'"><el-option label="自定义日期规则" value="CUSTOM_DATES" /><el-option label="每周一次（周一至周日）" value="WEEKLY" /><el-option label="连上无假期（每天上课）" value="DAILY" /><el-option label="上5天休1天" value="DAILY_5_1" /><el-option label="上6天休1天" value="DAILY_6_1" /><el-option label="上5天休2天" value="DAILY_5_2" /><el-option label="上4天休1天" value="DAILY_4_1" /><el-option label="其他（暂不排课）" value="OTHER" /></el-select></el-form-item></el-col>
          <el-col :span="24" v-if="form.classMode !== '2'">
            <el-form-item :label="form.classPattern === 'WEEKLY' ? '上课星期' : '期次'" prop="periodName">
              <el-select v-model="form.periodName" filterable :placeholder="form.classPattern === 'WEEKLY' ? '请选择上课星期' : '请选择期次'" style="width:100%"><el-option v-for="item in formPeriodOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="时段" prop="timeSlot">
              <el-select v-model="form.timeSlot" filterable placeholder="请选择时段" style="width:100%" @change="onTimeSlotChange"><el-option v-for="item in formTimeSlotOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="开始时间" prop="startTime">
              <el-time-picker clearable
                v-model="form.startTime"
                      value-format="HH:mm:ss"
                placeholder="请选择开始时间">
              </el-time-picker>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="结束时间" prop="endTime">
              <el-time-picker clearable
                v-model="form.endTime"
                      value-format="HH:mm:ss"
                placeholder="请选择结束时间">
              </el-time-picker>
            </el-form-item>
          </el-col>
        <el-col :span="24">
          <el-form-item label="每课次课时" prop="lessonHours">
            <el-input-number v-model="form.lessonHours" :min="0.01" :max="24" :precision="2" :step="0.5" @change="manualLessonHours" />
            <el-button type="text" @click="resetLessonHours">恢复自动计算</el-button>
            <div class="form-hint">{{ form.lessonHoursManual ? '手动设置' : '按结束时间减开始时间自动计算' }}，单位：小时；1 次课程可为 1.5 或 2 课时。</div>
          </el-form-item>
        </el-col>
          <el-col :span="24">
            <el-form-item label="年级" prop="gradeName">
              <el-select v-model="form.gradeName" @change="autoCourseName" filterable placeholder="请选择年级" style="width:100%"><el-option v-for="item in dims.grades" :key="item.value" :label="item.label" :value="item.value" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="科目" prop="subjectName">
              <el-select v-model="form.subjectName" @change="autoCourseName" filterable placeholder="请选择学科" style="width:100%"><el-option v-for="item in dims.subjects" :key="item.value" :label="item.label" :value="item.value" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="教师" prop="teacherId">
              <el-select v-model="form.teacherId" @change="autoCourseName" filterable placeholder="请选择教师账号" :disabled="dims.isTeacher && !dims.isAdmin"><el-option v-for="teacher in dims.teachers" :key="teacher.userId" :value="teacher.userId" :label="`${teacher.nickName}（${teacher.userName}）`" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="班型" prop="classType">
              <el-select v-model="form.classType" @change="autoCourseName" placeholder="请选择班型（可不填）" style="width:100%" clearable><el-option v-for="c in dims.classTypes" :key="c.value" :label="c.label" :value="c.value" /></el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="授课形式" prop="classMode">
              <el-select v-model="form.classMode" placeholder="请选择授课形式" :disabled="!form.scheduleId && dims.isTeacher && !dims.isAdmin">
                <el-option label="班课" value="1" />
                <el-option label="一对一" value="2" :disabled="dims.isAdmin" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="已报名人数" prop="enrolledCount">
              <el-input v-model="form.enrolledCount" disabled placeholder="由报名业务维护" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="报名上限" prop="enrollLimit">
              <el-input-number v-model="form.enrollLimit" :min="0" :precision="0" :step="1"
                controls-position="right" style="width: 100%" placeholder="留空或 0 表示不限" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="课时单价(元)" prop="unitPrice">
              <el-select v-model="priceChoice" placeholder="请选择单价" style="width:100%" @change="choosePrice"><el-option v-for="price in [220,250,280]" :key="price" :label="price + '元'" :value="price" /><el-option label="手动填写" value="custom" /></el-select>
              <el-input-number v-if="priceChoice === 'custom'" v-model="form.unitPrice" :min="0" :precision="2" controls-position="right" style="width:100%" placeholder="请输入单价" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="课程班名称" prop="courseClassName">
              <el-input v-model="form.courseClassName" placeholder="请输入课程班名称"><el-button slot="append" :loading="recognizing" :disabled="submitting" @click="recognizeName">识别</el-button></el-input>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="来源Sheet" prop="sourceSheet">
              <el-input v-model="form.sourceSheet" placeholder="请输入来源Sheet" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="来源行" prop="sourceRow">
              <el-input v-model="form.sourceRow" placeholder="请输入来源行" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="来源列" prop="sourceCol">
              <el-input v-model="form.sourceCol" placeholder="请输入来源列" />
            </el-form-item>
          </el-col>
          <el-col :span="24" v-if="form.scheduleId && form.classMode !== '2'"><el-form-item label="计费课次数"><el-button type="text" @click="openLessonCountEditor">查看／修改计费课次数</el-button><div style="color:#909399">按已保存的排课计算；如修改了日期或规则，请先保存课程。教务和管理员可调整，不改变已有订单。</div></el-form-item></el-col>
          <el-col :span="24"><el-form-item label="开课日期"><el-date-picker :disabled="form.classPattern === 'CUSTOM_DATES'" v-model="form.startDate" type="date" value-format="yyyy-MM-dd" placeholder="待配置" /></el-form-item></el-col>
          <el-col :span="24"><el-form-item label="结课日期"><el-date-picker :disabled="form.classPattern === 'CUSTOM_DATES'" v-model="form.endDate" type="date" value-format="yyyy-MM-dd" placeholder="待配置" /></el-form-item></el-col>

          <el-col :span="24"><el-form-item label="招生状态"><el-select v-model="form.recruitStatus"><el-option label="可报名" value="0" /><el-option label="停招" value="1" /><el-option label="满班" value="2" /></el-select></el-form-item></el-col>
          <el-col :span="24"><el-form-item label="排课状态"><el-select v-model="form.status"><el-option label="正常" value="0" /><el-option label="停用" value="1" /></el-select></el-form-item></el-col>
          <el-col :span="24">
            <el-form-item label="备注" prop="remark">
              <el-input v-model="form.remark" type="textarea" placeholder="请输入内容" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <div slot="footer" class="dialog-footer">
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
        <el-button @click="cancel">取 消</el-button>
      </div>
    </el-dialog>
    <OneToOneManager ref="oneToOne" :dims="dims" @changed="getList" />
    <course-lesson-count-editor ref="lessonCounts" />
  </div>
</template>

<script>
import { calculateLessonHours } from '@/utils/courseLessonHours'
import ScheduleRulePicker from "@/components/ScheduleRulePicker"
import { listSchedule, getSchedule, delSchedule, addSchedule, updateSchedule } from "@/api/system/schedule"
import { getTimetableDimensions } from "@/api/system/timetable"
import OneToOneManager from './OneToOneManager.vue'
import CourseLessonCountEditor from '@/components/CourseLessonCountEditor'
import { recognizeAndFill } from '@/utils/course-name-recognition'
import { classPeriodOptions, isWeekday } from '@/utils/class-period'
import { updateAutomaticCourseName } from '@/utils/auto-course-name'

export default {
  name: "Schedule",
  components: { ScheduleRulePicker, OneToOneManager, CourseLessonCountEditor },
  data() {
    return {
      // 遮罩层
      loading: true,
      submitting: false,
      recognizing: false, priceChoice: null,
      dims: { classroomList: [], teachers: [], terms: [], periods: [], periodMap: {}, timeSlots: [], grades: [], subjects: [], classTypes: [], isTeacher: false, isAdmin: false },
      // 选中数组
      ids: [],
      // 非单个禁用
      single: true,
      // 非多个禁用
      multiple: true,
      // 显示搜索条件
      showSearch: true,
      showDetailedColumns: false,
      showAdvancedFilters: false,
      // 总条数
      total: 0,
      // 课程排课表格数据
      scheduleList: [],
      // 弹出层标题
      title: "",
      // 是否显示弹出层
      open: false,
      // 查询参数
      queryParams: {
        pageNum: 1,
        pageSize: 10,
        scheduleCode: null,
        classroomId: null,
        courseYear: null,
        termName: null,
        periodName: null,
        timeSlot: null,
        lessonHours: null, lessonHoursManual: false,
        startTime: null,
        endTime: null,
        gradeName: null,
        subjectName: null,
        // 昵称仅用于展示；按账号 ID 筛选，分页和导出共用同一条件。
        params: { teacherUserId: null },
        classType: null,
        enrolledCount: null,
        enrollLimit: null,
        unitPrice: null,
        recruitStatus: null,
        courseClassName: null,
        sourceSheet: null,
        sourceRow: null,
        sourceCol: null,
        status: null,
      },
      // 表单参数
      form: {},
      // 表单校验
      rules: {
        lessonHours: [{ validator: (rule, value, callback) => (Number(value)>0 && Number(value)<=24) ? callback() : callback(new Error('请填写0至24之间的课时数（不含0）')), trigger: 'change' }],
        unitPrice: [{ validator: (rule, value, callback) => this.form.scheduleId || (value !== null && value !== undefined && Number(value) > 0) ? callback() : callback(new Error('课时单价必须大于0')), trigger: 'change' }],
        lessonLocation: [{ validator: (rule, value, callback) => this.form.classMode !== '2' || (value && value.trim()) ? callback() : callback(new Error("请填写上课地点")), trigger: "blur" }],
        teacherId: [{ required: true, message: "请选择教师账号", trigger: "change" }],
        classroomId: [
          { validator: (rule, value, callback) => this.form.classMode === '2' || value ? callback() : callback(new Error("请选择教室")), trigger: "change" }
        ],
        termName: [
          { required: true, message: "季度不能为空", trigger: "blur" }
        ],
        periodName: [
          { validator: (rule, value, callback) => value && (this.form.classMode === '2' || this.form.classPattern === 'CUSTOM_DATES' || isWeekday(value) === (this.form.classPattern === 'WEEKLY')) ? callback() : callback(new Error(this.form.classPattern === 'WEEKLY' ? '请选择上课星期' : '请选择期次')), trigger: 'change' }
        ],
        timeSlot: [
          { required: true, message: "时段不能为空", trigger: "blur" }
        ],
        gradeName: [
          { required: true, message: "请选择年级", trigger: "change" }
        ],
        subjectName: [
          { required: true, message: "请选择学科", trigger: "change" }
        ],
        courseClassName: [
          { required: true, message: "课程班名称不能为空", trigger: "blur" }
        ],
      }
    }
  },
  computed: {
    formPeriodOptions() { return classPeriodOptions(this.dims, this.form) },
    formTimeSlotOptions() {
      return this.form.classMode === '2' ? (this.dims.singleTimeSlots || []) : this.timeSlotOptions
    },
    timeSlotOptions() {
      const values = [...(this.dims.timeSlots || []).map(item => item.value), this.form.timeSlot].filter(Boolean)
      return [...new Set(values)].map(value => ({ label: value, value }))
    }
  },
  watch: {
    'form.startTime'() { this.syncLessonHours() },
    'form.endTime'() { this.syncLessonHours() },
    'form.startDate'() { this.syncSingleDay() },
    'form.classMode'(mode) {
      this.syncSingleDay(); this.syncLessonHours()
      if (mode === '2' && !(this.dims.singleTimeSlots || []).some(s => s.value === this.form.timeSlot)) {
        this.form.timeSlot = ''; this.form.startTime = null; this.form.endTime = null
      }
    }
  },
  created() {
    this.getList()
    getTimetableDimensions().then(response => { this.dims = response.data || this.dims }).catch(() => {})
  },
  methods: {
    syncLessonHours() {
      if (!this.form.lessonHoursManual)
        this.$set(this.form, 'lessonHours', calculateLessonHours(this.form.startTime, this.form.endTime))
    },
    manualLessonHours() { this.$set(this.form, 'lessonHoursManual', true) },
    resetLessonHours() { this.$set(this.form, 'lessonHoursManual', false); this.syncLessonHours() },

    async openLessonCountEditor() {
      await this.$nextTick()
      const editor=this.$refs.lessonCounts
      if (!editor) { this.$modal.msgError('计费课次数编辑器尚未加载，请刷新页面后重试'); return }
      await editor.openLessonCount(this.form)
    },
    onClassPatternChange() {
      this.$set(this.form, "applyScheduleRule", false)
      this.$set(this.form, "clearScheduleRule", this.form.classPattern !== "CUSTOM_DATES")
      if (!this.formPeriodOptions.some(item => item.value === this.form.periodName)) this.form.periodName = null
      this.$nextTick(() => this.$refs.form && this.$refs.form.clearValidate('periodName'))
    },
    syncSingleDay() {
      if (this.form.classMode !== '2') return
      this.$set(this.form, 'applyScheduleRule', false)
      this.$set(this.form, 'clearScheduleRule', true)
      this.form.classPattern = 'WEEKLY'
      const date = String(this.form.startDate || '').slice(0,10)
      this.form.periodName = date ? ['周日','周一','周二','周三','周四','周五','周六'][new Date(date.replace(/-/g,'/')+' 12:00:00').getDay()] : null
      this.form.endDate = this.form.startDate
    },
    autoCourseName() { updateAutomaticCourseName(this) },
    choosePrice(value) { this.form.unitPrice = value === 'custom' ? null : value },
    recognizeName() { return recognizeAndFill(this) },
    openSingle(row = {}, tab = 'slots') {
      if (!this.dims.isAdmin) { this.$modal.msgError('仅管理员可在网页统一管理一对一'); return }
      return this.$refs.oneToOne.open(row, tab)
    },
    periodOptions(term) {
      const values = [...((this.dims.periodMap || {})[term] || []), ...(this.dims.periods || []).map(item => item.value)]
      return [...new Set(values)].map(value => ({ label: value, value }))
    },
    onTimeSlotChange(value) {
      const parts = String(value || "").match(/^(\d{1,2}:\d{2})-(\d{1,2}:\d{2})$/)
      if (parts) { this.form.startTime = parts[1].padStart(5, "0") + ":00"; this.form.endTime = parts[2].padStart(5, "0") + ":00" }
    },
    /** 查询课程排课列表 */
    getList() {
      this.loading = true
      listSchedule(this.queryParams).then(response => {
        this.scheduleList = response.rows
        this.total = response.total
      }).finally(() => { this.loading = false })
    },
    // 取消按钮
    cancel() {
      this.open = false
      this.reset()
    },
    // 表单重置
    reset() {
      this._automaticCourseName = null
      this.priceChoice = null
      this.form = {
        scheduleId: null,
        scheduleCode: null,
        classroomId: null, lessonLocation: null,
        courseYear: String(new Date().getFullYear()),
        termName: null,
        periodName: null,
        timeSlot: null,
        lessonHours: null, lessonHoursManual: false,
        startTime: null,
        endTime: null,
        startDate: null, endDate: null, classPattern: 'WEEKLY',
        gradeName: null,
        subjectName: null,
        teacherName: null,
        teacherId: this.dims.isTeacher && !this.dims.isAdmin ? this.dims.currentUserId : null,
        classType: null,
        classMode: this.dims.isTeacher && !this.dims.isAdmin ? '2' : '1',
        enrolledCount: 0,
        enrollLimit: null,
        unitPrice: null,
        recruitStatus: '0',
        courseClassName: null,
        sourceSheet: null,
        sourceRow: null,
        sourceCol: null,
        status: '0',
        delFlag: null,
        createBy: null,
        createTime: null,
        updateBy: null,
        updateTime: null,
        remark: null
      }
      this.resetForm("form")
    },
    /** 搜索按钮操作 */
    handleQuery() {
      this.queryParams.pageNum = 1
      this.getList()
    },
    /** 重置按钮操作 */
    resetQuery() {
      this.resetForm("queryForm")
      this.handleQuery()
    },
    // 多选框选中数据
    handleSelectionChange(selection) {
      this.ids = selection.map(item => item.scheduleId)
      this.single = selection.length !== 1
      this.multiple = !selection.length
    },
    /** 新增按钮操作 */
    handleAdd(mode = 'class') {
      if (mode === 'single') return this.openSingle({}, 'slots')
      this.reset()
      this.open = true
      this.title = this.form.classMode === '2' ? '新增一对一排课' : '新增班课排课'
    },
    /** 修改按钮操作 */
    handleUpdate(row) {
      this.reset()
      const scheduleId = row.scheduleId || this.ids[0]
      getSchedule(scheduleId).then(response => {
        if (response.data.classMode === '2' && this.dims.isAdmin) { this.openSingle(response.data, 'courses'); return }
        this.form = response.data
        if (!this.form.classPattern) this.form.classPattern = isWeekday(this.form.periodName) ? 'WEEKLY' : 'DAILY_5_1'
        this.priceChoice = this.form.unitPrice == null ? null : [220,250,280].includes(Number(this.form.unitPrice)) ? Number(this.form.unitPrice) : 'custom'
        this.form.courseYear = this.form.courseYear == null ? null : String(this.form.courseYear)
        this.open = true
        this.title = "修改课程排课"
      })
    },
    /** 提交按钮 */
    submitForm() {
      if (this.form.ruleSelectionLoading) { this.$message.warning('请等待排课规则读取完成'); return }
      if (this.form.classPattern === 'CUSTOM_DATES' && !(this.form.customDates || []).length) { this.$modal.msgError('请选择排课规则'); return }
      if (this.submitting) return
      this.$refs.form.validate(async valid => {
        if (!valid || this.submitting) return
        this.submitting = true
        try {
          const payload = { ...this.form }
          delete payload.enrolledCount
          delete payload.delFlag
          if (payload.scheduleId) {
            try { await this.$modal.confirm('该课程如已有学生报名或签到，修改将影响后续上课安排。已有报名和财务记录保留，不会自动调整费用。确定修改吗？') }
            catch (_) { return }
            await updateSchedule(payload, true)
          }
          else await addSchedule(payload)
          this.$modal.msgSuccess(payload.scheduleId ? '修改成功' : '新增成功')
          this.open = false
          this.getList()
        } finally { this.submitting = false }
      })
    },
    /** 删除按钮操作 */
    handleDelete(row) {
      const selected = row.scheduleId ? [row] : this.scheduleList.filter(s => this.ids.includes(s.scheduleId))
      if (selected.some(s => s.classMode === '2')) { this.$modal.msgWarning('请点击一对一课程行的「管理」，在已发布课程中撤回'); return }
      const scheduleIds = row.scheduleId || this.ids
      this.$modal.confirm('确认删除所选课程？课程将从排课和报名列表移除，已有报名、考勤和收费历史保留，不会自动退款，请先与学员沟通。').then(function() {
        return delSchedule(scheduleIds, true)
      }).then(() => {
        this.getList()
        this.$modal.msgSuccess("删除成功")
      }).catch(() => {})
    },
    /** 导出按钮操作 */
    handleExport() {
      this.download('system/schedule/export', {
        ...this.queryParams
      }, `schedule_${new Date().getTime()}.xlsx`)
    }
  }
}
</script>

<style scoped src="@/assets/styles/education-workspace.css"></style>
