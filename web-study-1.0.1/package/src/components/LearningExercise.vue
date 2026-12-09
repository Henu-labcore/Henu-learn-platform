<template>
  <section class="exercise">
    <h3>编程练习</h3>
    <p v-if="loading">正在加载练习题…</p>
    <template v-else-if="loadError">
      <p role="alert">{{ loadError }}</p>
      <el-button @click="load">重新加载</el-button>
    </template>
    <template v-else>
      <!-- 学员视角：已布置练习且未确认开始时，先收起完整模块，避免打断学习节奏 -->
      <div v-if="showLocked" class="practice-teaser">
        <div class="teaser-text">
          <strong>本卡片已布置编程练习</strong>
          <p>完成编程练习才算完成本模块的学习。浏览到页面底部时会提醒你开始，也可以直接点击下方按钮。</p>
        </div>
        <el-button type="primary" @click="startPractice">开始练习</el-button>
      </div>
      <template v-else>
      <form v-if="auth.isAdmin" class="fields" @submit.prevent="save">
        <label>题目要求<textarea v-model="draft.requirements" required maxlength="8000" rows="3" /></label>
        <fieldset v-for="(test, index) in draft.cases" :key="index" :disabled="saving || running">
          <legend>测试用例 {{ index + 1 }}</legend>
          <div class="columns">
            <label>测试输入<textarea v-model="test.input" maxlength="8000" rows="3" /></label>
            <label>预期输出<textarea v-model="test.output" maxlength="8000" rows="3" /></label>
          </div>
          <el-button v-if="draft.cases.length > 1" @click="draft.cases.splice(index, 1)">移除此组</el-button>
        </fieldset>
        <el-button :disabled="draft.cases.length >= 10 || saving || running"
          @click="draft.cases.push({ input: '', output: '' })">添加测试用例</el-button>
        <el-button native-type="submit" type="primary" :loading="saving" :disabled="running">发布练习</el-button>
      </form>
      <p v-if="!exercise.requirements">本卡片暂未布置练习题。</p>
      <template v-else>
        <p class="requirements">{{ exercise.requirements }}</p>
        <p>共 {{ exercise.cases.length }} 组用例，全部通过才算通过。以下为第一组示例。</p>
        <div class="columns">
          <div><strong>测试输入</strong><pre>{{ exercise.cases[0].input || '（空）' }}</pre></div>
          <div><strong>预期输出</strong><pre>{{ exercise.cases[0].output || '（空）' }}</pre></div>
        </div>
      </template>
      <label class="code-label">Python 代码
        <textarea v-model="code" rows="8" maxlength="16000" spellcheck="false"
          placeholder="从标准输入读取数据，使用 print 输出结果" :disabled="!exercise.requirements || running" />
      </label>
      <el-button type="primary" :loading="running" :disabled="!exercise.requirements || !code.trim() || saving || reporting" @click="run">
        开始测评
      </el-button>
      <div v-if="result" class="result" role="status">
        <strong>{{ result.message }}</strong>
        <p v-if="reportError">本次结果尚未保存。<el-button text :loading="reporting" @click="report">重试保存</el-button></p>
        <p v-if="result.score !== undefined">本次得分 {{ result.score }} / 100</p>
        <ExerciseCaseResults :tests="result.tests" />
      </div>
      <section class="history" aria-label="我的测评记录">
        <h4>我的测评记录</h4>
        <p v-if="historyLoading">正在读取测评记录…</p>
        <el-button v-else-if="historyError" text @click="loadHistory()">记录读取失败，重试</el-button>
        <p v-else-if="!history.length">暂无测评记录。</p>
        <template v-else>
          <p>{{ historyPage === 1 ? "最近一次测评：" + scoreLabel(history[0]) : "" }}</p>
          <el-table :data="history" row-key="id">
          <el-table-column prop="createdAt" label="测评时间" min-width="170" />
          <el-table-column label="得分" min-width="90">
            <template #default="{ row }">{{ scoreLabel(row) }}</template>
          </el-table-column>
          <el-table-column label="通过用例" min-width="95">
            <template #default="{ row }">{{ row.passed }} / {{ row.total }}</template>
          </el-table-column>
          <el-table-column label="操作" min-width="90">
            <template #default="{ row }"><el-button link type="primary" @click="showAttempt(row)">查看详情</el-button></template>
          </el-table-column>
          </el-table>
          <el-pagination v-if="historyTotal > 20" layout="prev, pager, next, total"
            :total="historyTotal" :page-size="20" :current-page="historyPage" @current-change="loadHistory" />
        </template>
        <el-dialog v-model="attemptVisible" title="测评详情" width="min(850px, 92vw)">
          <p v-if="selectedAttempt">{{ scoreLabel(selectedAttempt) }} · 通过 {{ selectedAttempt.passed }} / {{ selectedAttempt.total }} 组</p>
          <p v-if="attemptLoading">正在读取用例明细…</p>
          <el-button v-else-if="attemptError" text @click="showAttempt(selectedAttempt)">明细读取失败，重试</el-button>
          <ExerciseCaseResults v-else-if="attemptTests.length" :tests="attemptTests" />
          <p v-else>这次测评仅保存了得分和通过用例数。</p>
        </el-dialog>
      </section>
      </template>
    </template>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import ExerciseCaseResults from './ExerciseCaseResults.vue'

const props = defineProps({ itemPk: { type: [Number, String], required: true } })
const auth = useAuthStore()
const storageKey = 'labcore.exercise.pending:' + auth.user?.userId + ':' + props.itemPk
const endpoint = '/learning-items/' + props.itemPk + '/exercise'
function toForm({ requirements, input, output, additionalCases = [] }) {
  return { requirements, cases: [{ input, output }, ...additionalCases.map(test => ({ ...test }))] }
}

const exercise = ref(null)
const draft = ref(null)
const code = ref('')
const loading = ref(true)
const loadError = ref('')
const saving = ref(false)
const running = ref(false)
const result = ref(null)
const reportError = ref(false)
const reporting = ref(false)
let pendingAttempts = []

function readPendingAttempts() {
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey) || '[]')
    return Array.isArray(saved) ? saved : saved ? [saved] : []
  } catch {
    return []
  }
}

const history = ref([])
const historyTotal = ref(0)
const historyPage = ref(1)
const historyLoading = ref(false)
const historyError = ref(false)
const attemptVisible = ref(false)
const selectedAttempt = ref(null)
const attemptTests = ref([])
const attemptLoading = ref(false)
const attemptError = ref(false)
let detailRequest = 0

const score = (passed, total) => Math.round(1000 * passed / total) / 10

// ---------- 编程练习收起/展开交互 ----------
// 学员且卡片已布置练习时，模块默认收起；每次滚动到页面底部都弹窗询问是否开始
// （编程练习是完成学习的必要环节，不能只询问一次）。
const practiceStarted = ref(false)
let promptBusy = false

const showLocked = computed(() =>
  !auth.isAdmin && Boolean(exercise.value?.requirements) && !practiceStarted.value)

function startPractice() {
  practiceStarted.value = true
  nextTick(() => {
    document.querySelector('.exercise')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  })
}

// 主布局的 .main-content 是真正滚动容器（与 KnowledgeDetails 的滚动逻辑一致），
// scroll 事件不冒泡，必须用捕获阶段监听。
function isNearBottom() {
  const container = document.querySelector('.main-content')
  if (container) {
    return container.scrollTop + container.clientHeight >= container.scrollHeight - 150
  }
  const doc = document.documentElement
  return window.innerHeight + window.scrollY >= doc.scrollHeight - 150
}

function handleScrollPrompt() {
  if (!showLocked.value || promptBusy) return
  if (!isNearBottom()) return
  promptBusy = true
  ElMessageBox.confirm('你已浏览完本页内容，要开始本卡片的编程练习吗？', '编程练习', {
    confirmButtonText: '开始练习',
    cancelButtonText: '稍后再说',
    type: 'info'
  }).then(() => {
    startPractice()
  }).catch(() => {
    // 选择“稍后再说”：再次滚动到底部时会再次弹窗，持续提醒完成练习。
  }).finally(() => {
    promptBusy = false
  })
}
// ---------- 交互部分结束 ----------

const scoreLabel = record => record.graded === false || record.graded === 0
  ? '未计分'
  : score(record.passed, record.total) + ' / 100 分'

async function loadHistory(page = 1) {
  historyLoading.value = true
  historyError.value = false
  try {
    const data = await request.get(endpoint + '/attempts', { params: { page } })
    history.value = data.records
    historyTotal.value = data.total
    historyPage.value = data.page
  } catch {
    historyError.value = true
  } finally {
    historyLoading.value = false
  }
}

async function showAttempt(attempt) {
  const current = ++detailRequest
  selectedAttempt.value = attempt
  attemptVisible.value = true
  attemptLoading.value = true
  attemptError.value = false
  try {
    const tests = await request.get(endpoint + '/attempts/' + attempt.id)
    if (current === detailRequest) attemptTests.value = tests
  } catch {
    if (current === detailRequest) attemptError.value = true
  } finally {
    if (current === detailRequest) attemptLoading.value = false
  }
}

function persistPending() {
  try {
    if (pendingAttempts.length) localStorage.setItem(storageKey, JSON.stringify(pendingAttempts))
    else localStorage.removeItem(storageKey)
  } catch {
    // The in-memory queue remains available for another save attempt.
  }
}

async function report() {
  if (reporting.value) return
  reporting.value = true
  reportError.value = false
  try {
    while (pendingAttempts.length) {
      await request.post(endpoint + '/attempts', pendingAttempts[0])
      pendingAttempts.shift()
      persistPending()
    }
  } catch {
    reportError.value = true
  } finally {
    reporting.value = false
    await loadHistory()
  }
}
let worker
let timer

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await request.get(endpoint)
    exercise.value = toForm(data)
    draft.value = toForm(data)
  } catch (error) {
    loadError.value = error.message
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  try {
    const { requirements, cases: [first, ...additionalCases] } = draft.value
    const data = await request.put(endpoint, { requirements, ...first, additionalCases })
    exercise.value = toForm(data)
    draft.value = toForm(data)
    result.value = null
    ElMessage.success('练习已发布')
  } catch {
    // The shared request client displays the error.
  } finally {
    saving.value = false
  }
}

let cancelled = false
let cancelCase

const normalize = text => text.replace(/\r\n?/g, '\n').replace(/\n$/, '')

function evaluate(code, input) {
  return new Promise(resolve => {
    function finish(data) {
      clearTimeout(timer)
      worker?.terminate()
      worker = undefined
      cancelCase = undefined
      resolve(data)
    }
    cancelCase = () => finish({ message: '已取消' })
    try {
      // 同源 Worker：加载 public/pyodide-worker.js。Pyodide 运行时自托管在 public/pyodide/。
      // 不要改回 data-URL Worker——opaque origin 下 fetch 运行时文件会触发 CORS 失败。
      worker = new Worker((import.meta.env.BASE_URL || '/') + 'pyodide-worker.js')
      worker.onmessage = ({ data }) => {
        if (data.ready) {
          clearTimeout(timer)
          timer = setTimeout(() => finish({ message: '运行超时' }), 30000)
          return
        }
        finish(data.error ? { message: '运行失败', error: data.error, infrastructure: data.infrastructure } : data)
      }
      worker.onerror = () => finish({ message: 'Python 运行环境加载失败', infrastructure: true })
      timer = setTimeout(() => finish({ message: 'Python 运行环境加载超时', infrastructure: true }), 30000)
      worker.postMessage({ code, input, runtime: location.origin + (import.meta.env.BASE_URL || '/') + 'pyodide/' })
    } catch {
      finish({ message: '无法启动浏览器测评环境', infrastructure: true })
    }
  })
}

async function run() {
  const submission = code.value
  const tests = []
  running.value = true
  cancelled = false
  reportError.value = false
  result.value = { message: '正在测评…', tests }
  try {
    for (const { input, output: expected } of exercise.value.cases) {
      const actual = await evaluate(submission, input)
      if (cancelled) return
      const passed = typeof actual.output === 'string' && normalize(actual.output) === normalize(expected)
      tests.push({ input, expected, ...actual, passed,
        message: actual.message || (passed ? '通过' : '输出与预期不一致') })
      result.value = { message: '正在测评…', tests: [...tests] }
    }
    const count = tests.filter(test => test.passed).length
    const completed = tests.every(test => !test.infrastructure)
    result.value = {
      message: completed ? (count === tests.length ? '全部通过' : `通过 ${count}/${tests.length} 组`) : '测评环境异常，本次未计分',
      score: completed ? score(count, tests.length) : undefined,
      tests
    }
    const id = [...crypto.getRandomValues(new Uint8Array(16))]
    id[6] = (id[6] & 15) | 64
    id[8] = (id[8] & 63) | 128
    const hex = id.map(value => value.toString(16).padStart(2, '0')).join('')
    const uuid = hex.replace(/^(........)(....)(....)(....)(............)$/, '$1-$2-$3-$4-$5')
    pendingAttempts.push({ id: uuid, passed: count, total: tests.length, tests, graded: completed })
    persistPending()
    await report()
  } finally {
    running.value = false
  }
}

onMounted(() => {
  load()
  pendingAttempts = readPendingAttempts()
  if (pendingAttempts.length) {
    const { passed, total, tests, graded } = pendingAttempts[pendingAttempts.length - 1]
    result.value = { message: '上次测评', score: graded === false ? undefined : score(passed, total), tests }
    report()
  } else {
    loadHistory()
  }
  window.addEventListener('scroll', handleScrollPrompt, { passive: true, capture: true })
})
onBeforeUnmount(() => {
  cancelled = true
  cancelCase?.()
  window.removeEventListener('scroll', handleScrollPrompt, true)
})
</script>

<style scoped>
.exercise { margin-top: 24px; padding: 24px; border: 1px solid #e2e8f0; border-radius: 12px; background: #fff; }
.exercise h3 { margin: 0 0 16px; font-size: 20px; }
fieldset { border: 1px solid #e2e8f0; border-radius: 6px; margin: 0 0 12px; padding: 8px 12px; }
.fields, .code-label, .result { margin: 0 0 16px; }
.requirements { white-space: pre-wrap; overflow-wrap: anywhere; }
.columns { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr)); gap: 12px; }
label { display: block; font-weight: 600; }
textarea, pre { display: block; box-sizing: border-box; width: 100%; margin: 6px 0 12px; padding: 10px; border: 1px solid #cbd5e1; border-radius: 6px; background: #f8fafc; color: #172033; }
textarea { resize: vertical; }
.code-label textarea, pre { font-family: Consolas, monospace; }
pre { white-space: pre-wrap; overflow-wrap: anywhere; }
.result { margin-top: 16px; }
.history { margin-top: 24px; }
.practice-teaser {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 22px;
  border: 1px dashed #93c5fd;
  border-radius: 10px;
  background: #f0f9ff;
}
.practice-teaser .teaser-text { margin: 0; }
.practice-teaser strong { font-size: 15px; color: #1e3a8a; }
.practice-teaser p { margin: 6px 0 0; font-size: 13px; color: #6b7280; line-height: 1.6; }
@media (max-width: 640px) {
  .practice-teaser { flex-direction: column; align-items: stretch; text-align: center; }
}
</style>
