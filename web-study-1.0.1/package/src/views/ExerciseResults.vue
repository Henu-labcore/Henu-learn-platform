<template>
  <main class="results">
    <h1>练习测评统计</h1>
    <p>结果由学生浏览器上报。测评通过率为全部用例通过的次数 ÷ 已计分测评次数。</p>
    <el-tabs v-model="view" @tab-change="loadView">
      <el-tab-pane label="按习题" name="exercise" />
      <el-tab-pane label="按学生" name="student" />
    </el-tabs>
    <el-table v-if="view === 'exercise'" v-loading="questionLoading" :data="questions" row-key="itemPk"
      :empty-text="questionError ? '习题统计读取失败' : '暂无已布置习题'">
      <el-table-column label="知识卡片" min-width="175">
        <template #default="{ row }">
          <router-link :to="{ name: 'LearningItem', params: { itemPk: row.itemPk } }">{{ row.title }}</router-link>
        </template>
      </el-table-column>
      <el-table-column prop="requirements" label="习题要求" min-width="260" show-overflow-tooltip />
      <el-table-column prop="participants" label="参与人数" width="95" />
      <el-table-column prop="attempts" label="已计分次数" width="105" />
      <el-table-column prop="passes" label="通过次数" width="95" />
      <el-table-column label="通过率" width="95">
        <template #default="{ row }">{{ rate(row) }}</template>
      </el-table-column>
      <el-table-column prop="ungraded" label="未计分次数" width="105" />
      <el-table-column label="最近测评" min-width="165">
        <template #default="{ row }">{{ row.lastAttempt || '未测评' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100">
        <template #default="{ row }"><el-button link type="primary" @click="showQuestion(row)">查看详情</el-button></template>
      </el-table-column>
    </el-table>
    <el-button v-if="view === 'exercise' && questionError" @click="loadQuestions">重新加载</el-button>
    <template v-if="view === 'student'">
      <el-form class="search" @submit.prevent="search">
        <el-input v-model="keyword" placeholder="按姓名或账号搜索" aria-label="按姓名或账号搜索" clearable />
        <el-button native-type="submit" type="primary" :loading="loading">查询</el-button>
      </el-form>
      <el-table v-loading="loading" :data="students" row-key="userId" empty-text="未找到学生">
        <el-table-column prop="studentName" label="学生" min-width="130" />
        <el-table-column prop="username" label="账号" min-width="130" />
        <el-table-column prop="attempts" label="测评次数" width="100" />
        <el-table-column prop="passes" label="通过次数" width="100" />
        <el-table-column label="测评通过率" width="115">
          <template #default="{ row }">{{ rate(row) }}</template>
        </el-table-column>
        <el-table-column label="通过 / 已练题数" width="150">
          <template #default="{ row }">{{ row.passedItems }} / {{ row.triedItems }}</template>
        </el-table-column>
        <el-table-column prop="lastAttempt" label="最近测评" min-width="180">
          <template #default="{ row }">{{ row.lastAttempt || '未测评' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="95">
          <template #default="{ row }"><el-button link type="primary" @click="showDetails(row)">查看详情</el-button></template>
        </el-table-column>
      </el-table>
      <el-pagination layout="prev, pager, next, total" :total="total" :page-size="20"
        :current-page="page" @current-change="load" />
    </template>
    <el-dialog v-model="questionVisible" :title="selectedQuestion?.title + ' · 测评详情'" width="min(1120px, 94vw)" class="exercise-detail-dialog" modal-class="exercise-detail-overlay"
      align-center append-to-body>
      <p class="question-requirements">{{ selectedQuestion?.requirements }}</p>
      <el-button v-if="questionDetailError" @click="showQuestion(selectedQuestion)">读取失败，重试</el-button>
      <template v-else>
        <el-radio-group v-model="participation" :disabled="questionDetailLoading" aria-label="筛选参与情况">
          <el-radio-button value="all">全部（{{ questionStudents.length }}）</el-radio-button>
          <el-radio-button value="done">已测评（{{ participated }}）</el-radio-button>
          <el-radio-button value="pending">未测评（{{ questionStudents.length - participated }}）</el-radio-button>
        </el-radio-group>
        <el-table v-loading="questionDetailLoading" :data="filteredStudents" row-key="userId" empty-text="暂无符合条件的学生" max-height="min(480px, 45vh)">
          <el-table-column prop="studentName" label="学生" min-width="115" />
          <el-table-column prop="username" label="账号" min-width="115" />
          <el-table-column label="参与情况" width="90">
            <template #default="{ row }">{{ row.submissions ? '已测评' : '未测评' }}</template>
          </el-table-column>
          <el-table-column prop="submissions" label="测评次数" width="95" />
          <el-table-column label="通过 / 已计分" width="115">
            <template #default="{ row }">{{ row.passes }} / {{ row.attempts }}</template>
          </el-table-column>
          <el-table-column label="通过率" width="85">
            <template #default="{ row }">{{ rate(row) }}</template>
          </el-table-column>
          <el-table-column label="最近得分" width="100">
            <template #default="{ row }">{{ row.latestScore ?? (row.submissions ? '未计分' : '—') }}</template>
          </el-table-column>
          <el-table-column label="最近通过用例" width="120">
            <template #default="{ row }">{{ row.submissions ? row.latestPassed + ' / ' + row.latestTotal : '—' }}</template>
          </el-table-column>
          <el-table-column prop="lastAttempt" label="最近测评" min-width="165" />
        </el-table>
      </template>
    </el-dialog>
    <el-dialog v-model="visible" :title="detailTitle" width="min(900px, 92vw)">
      <el-table v-loading="detailLoading" :data="exercises" empty-text="暂无测评记录">
        <el-table-column prop="title" label="知识卡片" min-width="160" />
        <el-table-column prop="requirements" label="习题要求" min-width="210" show-overflow-tooltip />
        <el-table-column prop="attempts" label="测评次数" width="100" />
        <el-table-column label="测评通过率" width="115">
          <template #default="{ row }">{{ rate(row) }}</template>
        </el-table-column>
        <el-table-column label="最近通过用例" width="135">
          <template #default="{ row }">{{ row.latestPassed }} / {{ row.latestTotal }}</template>
        </el-table-column>
        <el-table-column prop="lastAttempt" label="最近测评" min-width="180" />
      </el-table>
    </el-dialog>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import request from '@/api/request'

const endpoint = '/admin/exercise-results'
const view = ref('exercise')
const questions = ref([])
const questionLoading = ref(false)
const questionError = ref(false)
const students = ref([])
const exercises = ref([])
const keyword = ref('')
const page = ref(1)
const total = ref(0)
const loading = ref(false)
const detailLoading = ref(false)
const detailTitle = ref('')
const visible = ref(false)
let activeKeyword = ''
let detailRequest = 0

const rate = row => row.attempts ? (100 * row.passes / row.attempts).toFixed(1) + '%' : '—'

async function load(nextPage = 1) {
  loading.value = true
  try {
    const data = await request.get(endpoint, { params: { page: nextPage, keyword: activeKeyword } })
    students.value = data.records
    total.value = data.total
    page.value = data.page
  } catch {
    // The request client displays the error.
  } finally {
    loading.value = false
  }
}

function search() {
  activeKeyword = keyword.value.trim()
  load()
}

async function showDetails(row) {
  const current = ++detailRequest
  detailTitle.value = row.studentName + '的测评详情'
  visible.value = true
  detailLoading.value = true
  exercises.value = []
  try {
    const data = await request.get(endpoint + '/' + row.userId)
    if (current === detailRequest) exercises.value = data
  } catch {
    // The request client displays the error.
  } finally {
    if (current === detailRequest) detailLoading.value = false
  }
}

const questionVisible = ref(false)
const selectedQuestion = ref(null)
const questionStudents = ref([])
const questionDetailLoading = ref(false)
const questionDetailError = ref(false)
const participation = ref('all')
let questionRequest = 0

const participated = computed(() => questionStudents.value.filter(row => row.submissions > 0).length)
const filteredStudents = computed(() => {
  if (participation.value === 'all') return questionStudents.value
  return questionStudents.value.filter(row => (row.submissions > 0) === (participation.value === 'done'))
})

async function showQuestion(question) {
  const current = ++questionRequest
  selectedQuestion.value = question
  questionVisible.value = true
  questionDetailLoading.value = true
  questionDetailError.value = false
  questionStudents.value = []
  participation.value = 'all'
  try {
    const rows = await request.get(endpoint + '/by-exercise/' + question.itemPk + '/students')
    if (current === questionRequest) questionStudents.value = rows
  } catch {
    if (current === questionRequest) questionDetailError.value = true
  } finally {
    if (current === questionRequest) questionDetailLoading.value = false
  }
}

async function loadQuestions() {
  questionLoading.value = true
  questionError.value = false
  try {
    questions.value = await request.get(endpoint + '/by-exercise')
  } catch {
    questionError.value = true
  } finally {
    questionLoading.value = false
  }
}

function loadView(tab) {
  if (tab === 'exercise') loadQuestions()
  else load(page.value)
}

onMounted(loadQuestions)
</script>

<style scoped>
.results { max-width: 1280px; margin: 24px auto; padding: 24px; background: #fff; border-radius: 12px; }
.results h1 { margin: 0 0 8px; font-size: 24px; }
.results p { color: #475569; }
.search { display: flex; gap: 12px; max-width: 360px; margin: 16px 0; }
.question-requirements { white-space: pre-wrap; overflow-wrap: anywhere; }
.el-pagination { margin-top: 16px; }
</style>

<style>
.exercise-detail-overlay {
  background: rgb(15 35 60 / 30%);
  backdrop-filter: blur(8px);
}

.el-dialog.exercise-detail-dialog {
  --el-dialog-padding-primary: clamp(18px, 3vw, 30px);
  --el-dialog-border-radius: 24px;
  background: linear-gradient(145deg, rgb(255 255 255 / 96%), rgb(235 246 255 / 88%));
  border: 1px solid rgb(255 255 255 / 80%);
  border-radius: 24px;
  box-shadow: 0 24px 72px rgb(15 43 73 / 22%);
  backdrop-filter: blur(18px);
  max-height: 90vh;
  overflow: auto;
}

.exercise-detail-dialog .el-dialog__title {
  color: #16334e;
  font-weight: 650;
}

.exercise-detail-dialog .question-requirements {
  margin: 0 0 16px;
  color: #405873;
  line-height: 1.65;
}

.exercise-detail-dialog .el-table {
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: rgb(255 255 255 / 46%);
  --el-table-header-bg-color: rgb(224 239 253 / 80%);
  --el-table-row-hover-bg-color: rgb(224 239 253 / 65%);
  --el-table-border-color: rgb(126 159 191 / 22%);
  margin-top: 14px;
  border: 1px solid var(--el-table-border-color);
  border-radius: 14px;
  overflow: hidden;
}

.exercise-detail-dialog .el-table::before {
  display: none;
}
</style>
