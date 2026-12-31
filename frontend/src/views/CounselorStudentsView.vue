<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  fetchDifficultyRecords,
  fetchMyStudents,
  updateStudentDifficulty,
  type CounselorStudentRow,
  type DifficultyRecordRow
} from '@/api/counselor'

const rows = ref<CounselorStudentRow[]>([])
const total = ref(0)
const loading = ref(false)
const filters = reactive({ keyword: '', page: 1, size: 8 })

const LEVEL_OPTIONS = [
  { value: 3, label: '特别困难（3 级）' },
  { value: 2, label: '困难（2 级）' },
  { value: 1, label: '一般困难（1 级）' },
  { value: 0, label: '未认定' }
]

function levelTone(level: number) {
  if (level === 3) return 'danger'
  if (level === 2) return 'warning'
  if (level === 1) return 'success'
  return 'info'
}

async function load() {
  loading.value = true
  try {
    const response = await fetchMyStudents({
      keyword: filters.keyword || undefined,
      page: filters.page,
      size: filters.size
    })
    rows.value = response.data.data.records
    total.value = response.data.data.total
  } finally {
    loading.value = false
  }
}

function search() {
  filters.page = 1
  load()
}

function changePage(page: number) {
  filters.page = page
  load()
}

const difficultyDialog = reactive({
  visible: false,
  saving: false,
  student: null as CounselorStudentRow | null,
  level: 0,
  academicYear: '',
  remark: ''
})

function openDifficulty(row: CounselorStudentRow) {
  difficultyDialog.student = row
  difficultyDialog.level = row.difficultyLevel ?? 0
  difficultyDialog.academicYear = ''
  difficultyDialog.remark = ''
  difficultyDialog.visible = true
}

async function submitDifficulty() {
  if (!difficultyDialog.student) return
  difficultyDialog.saving = true
  try {
    await updateStudentDifficulty(difficultyDialog.student.id, {
      difficultyLevel: difficultyDialog.level,
      academicYear: difficultyDialog.academicYear || undefined,
      remark: difficultyDialog.remark || undefined
    })
    ElMessage.success('困难等级已更新，认定记录已保存')
    difficultyDialog.visible = false
    await load()
  } finally {
    difficultyDialog.saving = false
  }
}

const detailDialog = reactive({
  visible: false,
  loading: false,
  student: null as CounselorStudentRow | null,
  records: [] as DifficultyRecordRow[]
})

async function openDetail(row: CounselorStudentRow) {
  detailDialog.student = row
  detailDialog.records = []
  detailDialog.visible = true
  detailDialog.loading = true
  try {
    const response = await fetchDifficultyRecords(row.id)
    detailDialog.records = response.data.data || []
  } finally {
    detailDialog.loading = false
  }
}

onMounted(load)
</script>

<template>
  <section class="counselor-page">
    <div class="page-head">
      <div>
        <h1>我的学生</h1>
        <p class="sub">查看名下学生基本信息，配置家庭经济困难等级并留存认定记录。</p>
      </div>
    </div>

    <div class="toolbar">
      <el-input
        v-model="filters.keyword"
        placeholder="学号 / 姓名 / 专业 / 班级"
        clearable
        style="width: 240px"
        @keyup.enter="search"
        @clear="search"
      />
      <el-button type="primary" plain @click="search">搜索</el-button>
    </div>

    <el-table v-loading="loading" :data="rows" class="student-table">
      <el-table-column label="学号" width="120">
        <template #default="{ row }">{{ row.studentNo || '—' }}</template>
      </el-table-column>
      <el-table-column prop="realName" label="姓名" width="90" />
      <el-table-column label="学院" min-width="150">
        <template #default="{ row }">{{ row.orgName || '—' }}</template>
      </el-table-column>
      <el-table-column label="年级 / 专业 / 班级" min-width="200">
        <template #default="{ row }">
          <span class="muted">{{ [row.grade, row.major, row.className].filter(Boolean).join(' · ') || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="学籍状态" width="96">
        <template #default="{ row }">{{ row.studentStatus || '—' }}</template>
      </el-table-column>
      <el-table-column label="困难等级" width="130">
        <template #default="{ row }">
          <el-tag size="small" :type="levelTone(row.difficultyLevel)">{{ row.difficultyText }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="联系电话" width="130">
        <template #default="{ row }">{{ row.phone || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" size="small" @click="openDifficulty(row)">配置困难等级</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div v-if="total > filters.size" class="pager">
      <el-pagination
        layout="total, prev, pager, next"
        :total="total"
        :page-size="filters.size"
        :current-page="filters.page"
        @current-change="changePage"
      />
    </div>
    <p v-if="!loading && !rows.length" class="empty">名下暂无学生，请联系管理员在「用户与权限」中绑定辅导员。</p>

    <el-dialog v-model="difficultyDialog.visible" title="配置困难等级" width="460px">
      <template v-if="difficultyDialog.student">
        <p class="dialog-student">
          {{ difficultyDialog.student.realName }}（{{ difficultyDialog.student.studentNo || '#' + difficultyDialog.student.id }}）
          · 当前：{{ difficultyDialog.student.difficultyText }}
        </p>
        <el-form label-width="90px">
          <el-form-item label="困难等级" required>
            <el-select v-model="difficultyDialog.level" style="width: 100%">
              <el-option v-for="option in LEVEL_OPTIONS" :key="option.value" :label="option.label" :value="option.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="认定学年">
            <el-input v-model="difficultyDialog.academicYear" placeholder="留空按当前学年，如 2025-2026" />
          </el-form-item>
          <el-form-item label="认定备注">
            <el-input v-model="difficultyDialog.remark" type="textarea" :rows="2" placeholder="如：依据家庭经济困难认定材料复核" />
          </el-form-item>
        </el-form>
        <p class="dialog-hint">保存后学生档案困难等级立即生效，并写入认定记录。</p>
      </template>
      <template #footer>
        <el-button @click="difficultyDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="difficultyDialog.saving" @click="submitDifficulty">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailDialog.visible" title="学生信息" width="560px">
      <template v-if="detailDialog.student">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="姓名">{{ detailDialog.student.realName }}</el-descriptions-item>
          <el-descriptions-item label="学号">{{ detailDialog.student.studentNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="学院">{{ detailDialog.student.orgName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="专业">{{ detailDialog.student.major || '—' }}</el-descriptions-item>
          <el-descriptions-item label="年级">{{ detailDialog.student.grade || '—' }}</el-descriptions-item>
          <el-descriptions-item label="班级">{{ detailDialog.student.className || '—' }}</el-descriptions-item>
          <el-descriptions-item label="学籍状态">{{ detailDialog.student.studentStatus || '—' }}</el-descriptions-item>
          <el-descriptions-item label="困难等级">{{ detailDialog.student.difficultyText }}</el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ detailDialog.student.phone || '—' }}</el-descriptions-item>
          <el-descriptions-item label="邮箱">{{ detailDialog.student.email || '—' }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="section-title">困难认定记录</h4>
        <el-table v-loading="detailDialog.loading" :data="detailDialog.records" size="small">
          <el-table-column prop="academicYear" label="学年" width="100" />
          <el-table-column prop="difficultyText" label="等级" width="90" />
          <el-table-column prop="recognizedByName" label="认定人" width="90" />
          <el-table-column label="认定时间" width="140">
            <template #default="{ row }">{{ row.recognizedAt ? row.recognizedAt.replace('T', ' ').slice(0, 16) : '—' }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="110" show-overflow-tooltip />
        </el-table>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 14px;
}

.student-table {
  background: var(--surface);
  border: 1px solid var(--sep);
  border-radius: var(--r-card);
  padding: 6px 10px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.empty {
  margin-top: 14px;
  color: var(--text-3);
  font-size: 13px;
}

.dialog-student {
  margin-bottom: 12px;
  font-size: 13px;
  color: var(--text-2);
}

.dialog-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-3);
}

.section-title {
  margin: 18px 0 8px;
  font-size: 14px;
}
</style>
