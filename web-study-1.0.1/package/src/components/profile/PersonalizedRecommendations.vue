<template>
  <section class="recommendations" aria-labelledby="recommendation-heading" :aria-busy="pending">
    <header class="section-heading">
      <h2 id="recommendation-heading">
        <el-icon aria-hidden="true"><Compass /></el-icon>个性化学习推荐
      </h2>
      <el-button text type="primary" :icon="Refresh" :disabled="pending" @click="load">
        刷新推荐
      </el-button>
    </header>

    <div v-if="pending" class="notice" role="status">
      <el-icon class="is-loading"><Loading /></el-icon>
      正在根据你的掌握度匹配学习卡片…
    </div>
    <div v-else-if="failed" class="notice" role="alert">
      <el-icon><Warning /></el-icon>
      推荐暂时不可用，其他学情数据仍可查看。
      <el-button link type="primary" @click="load">重试</el-button>
    </div>
    <div v-else-if="!cards.length" class="notice" role="status">
      <el-icon><Reading /></el-icon>
      暂无匹配的学习卡片。完成学习或考核后，可以刷新学情数据再看看。
      <router-link to="/knowledge">浏览课程</router-link>
    </div>

    <ol v-else class="card-list">
      <li v-for="(card, index) in cards" :key="card.itemPk" class="study-card">
        <div class="topic">
          <span class="rank">0{{ index + 1 }}</span>
          <span>{{ card.knowledgePointName }}</span>
          <svg viewBox="0 0 136 60" fill="none" aria-hidden="true">
            <path v-for="n in 11" :key="n" :d="`M0 ${70 - 3*n} C50 ${65 - 7*n} 75 ${-32 + 9*n} 142 ${15 + 3*n}`" />
          </svg>
        </div>
        <div class="content">
          <h3>{{ card.title }}</h3>
          <div class="meta">
            <span v-if="card.difficulty"><el-icon><Histogram /></el-icon>{{ card.difficulty }}</span>
            <span v-if="card.duration"><el-icon><Clock /></el-icon>{{ card.duration }}</span>
          </div>
          <p v-if="card.summary" class="summary">{{ card.summary }}</p>
        </div>
        <div class="action">
          <div class="progress-label">
            <span>知识点掌握度</span>
            <strong>{{ card.masteryScore }}%</strong>
          </div>
          <el-progress :percentage="Number(card.masteryScore)" :show-text="false" :stroke-width="5" color="var(--accent)" />
          <p class="reason">{{ card.reason }}</p>
          <router-link class="start" :to="{ name: 'LearningItem', params: { itemPk: card.itemPk } }"
                       :aria-label="'开始学习 ' + card.title">
            开始学习 <el-icon><Right /></el-icon>
          </router-link>
        </div>
      </li>
    </ol>
  </section>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { Clock, Compass, Histogram, Loading, Reading, Refresh, Right, Warning } from '@element-plus/icons-vue'
import { useRecommendationStore } from '@/stores/recommendation'

const props = defineProps({ mastery: { type: Object, required: true } })
const store = useRecommendationStore()
const cards = computed(() => store.items)
const pending = ref(false)
const failed = ref(false)

async function refresh({ silent = false, force = false } = {}) {
  const quiet = silent || (!force && store.isFresh)
  if (!quiet) {
    pending.value = true
    failed.value = false
  }
  try {
    await store.load()
    failed.value = false
  } catch {
    if (!quiet) failed.value = true
  } finally {
    if (!quiet) pending.value = false
  }
}

const load = () => refresh({ force: true })

// 父页面每次完成掌握度重算和查询后会替换 mastery 对象。
watch(() => props.mastery, () => refresh(), { immediate: true })
</script>

<style scoped>
.recommendations {
  container-type: inline-size;
  margin-bottom: 20px;
  padding: 18px 22px 22px;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  background: #fff;
  color: #0f172a;
}
.section-heading, h2, .notice, .topic, .meta, .meta span, .progress-label, .start {
  display: flex;
  align-items: center;
  gap: 8px;
}
.section-heading, .progress-label { justify-content: space-between; }
.section-heading { flex-wrap: wrap; margin-bottom: 14px; }
.section-heading .el-button { padding-inline: 6px; color: #2563eb; }
h2, h3, p, ol { margin: 0; }
h2 { font-size: 19px; }
h2 .el-icon { font-size: 23px; color: #2563eb; }
.notice {
  flex-wrap: wrap;
  justify-content: center;
  background: #f8fafc;
  border-radius: 10px;
  color: #475569;
  padding: 24px 15px;
  font-size: 14px;
  line-height: 1.65;
}
.notice a { color: #1d4ed8; }
.card-list {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr));
  gap: 16px;
  padding: 0;
  list-style: none;
}
.study-card {
  --accent: #2563eb;
  --tint: #eff6ff;
  display: flex;
  flex-direction: column;
  border: 1px solid #dfe7f1;
  border-radius: 12px;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.study-card:nth-child(2) { --accent: #087e77; --tint: #eaf9f6; }
.study-card:nth-child(3) { --accent: #7051bb; --tint: #f4f1ff; }
.topic {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  background: var(--tint);
  color: var(--accent);
  padding: 13px 18px;
  font-weight: 600;
  font-size: 14px;
}
.rank { font: 700 17px/1.3 ui-monospace, monospace; padding-right: 4px; }
.topic svg {
  position: absolute;
  z-index: -1;
  right: 0;
  bottom: 0;
  width: 34%;
  max-width: 180px;
  stroke: currentColor;
  opacity: .22;
}
.content { padding: 16px 18px; }
h3 { font-size: 17px; line-height: 1.5; }
.meta { flex-wrap: wrap; gap: 16px; margin-top: 8px; color: #52637a; font-size: 13px; }
.meta span { gap: 5px; }
.summary, .reason { color: #52637a; line-height: 1.65; }
.summary {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  margin-top: 10px;
  font-size: 14px;
}
.action { padding: 0 18px 17px; margin-top: auto; }
.progress-label { font-size: 13px; color: #334155; margin-bottom: 7px; }
.progress-label strong { color: var(--accent); font-size: 15px; }
.reason { margin: 10px 0 14px; font-size: 13px; }
.start {
  justify-content: center;
  border-radius: 8px;
  min-height: 38px;
  color: var(--accent);
  background: var(--tint);
  text-decoration: none;
  font-size: 14px;
  font-weight: 600;
}
.study-card:first-child .start, .start:hover { background: var(--accent); color: white; }
.start:hover { filter: brightness(.92); }
.start:focus-visible { outline: 3px solid var(--accent); outline-offset: 3px; }
@container (min-width: 700px) {
  .study-card:only-child { display: grid; grid-template-columns: 1fr 33%; }
  .study-card:only-child .topic { grid-column: 1 / -1; }
  .study-card:only-child .action { margin: 18px 0; padding-bottom: 0; border-left: 1px solid #e2e8f0; }
  .study-card:only-child .summary { -webkit-line-clamp: 3; }
}
@container (max-width: 600px) {
  .card-list { grid-template-columns: minmax(0, 1fr); }
  .section-heading { gap: 4px; }
  h2 { font-size: 16px; }
}
@media (max-width: 720px) {
  .recommendations { padding: 12px; }
  .topic { padding: 11px 13px; }
  .content, .action { padding-inline: 13px; }
  .start { min-height: 44px; }
}
</style>

<style>
/* 只在带推荐区的学生画像页将固定宽度的侧栏改为可横向滚动的导航。 */
@media (max-width: 720px) {
  .layout-container:has(.mastery-page .recommendations) {
    --profile-gutter: 12px;
  }
  .layout-container:has(.mastery-page .recommendations) .header { padding-inline: var(--profile-gutter); }
  .layout-container:has(.mastery-page .recommendations) .system-logo-text { font-size: 14px; }
  .layout-container:has(.mastery-page .recommendations) .user-welcome { display: none; }
  .main-wrapper:has(.mastery-page .recommendations) { flex-direction: column; }
  .main-wrapper:has(.mastery-page .recommendations) > .sidebar {
    width: 100%;
    max-height: 35vh;
    padding: 0;
    overflow: auto;
  }
  .main-wrapper:has(.mastery-page .recommendations) .side-menu-title { display: none; }
  .main-wrapper:has(.mastery-page .recommendations) .menu-section {
    display: flex;
    align-items: flex-start;
    width: max-content;
    margin: 0;
  }
  .main-wrapper:has(.mastery-page .recommendations) .menu-item {
    margin: 4px;
    padding: 12px;
    white-space: nowrap;
  }
  .my-learning-page:has(.mastery-page .recommendations) { padding: 16px var(--profile-gutter); }
  .mastery-page:has(.recommendations) { padding: 0; }
}
</style>
