<template>
  <div class="case-results">
    <details v-for="(test, index) in tests" :key="index" :open="!test.passed">
          <summary>用例 {{ index + 1 }} · {{ test.message }}</summary>
          <div class="columns">
            <div>输入<pre>{{ test.input || '（空）' }}</pre></div>
            <div>预期输出<pre>{{ test.expected || '（空）' }}</pre></div>
            <div v-if="test.output !== undefined">实际输出<pre>{{ test.output || '（空）' }}</pre></div>
          </div>
          <pre v-if="test.error">{{ test.error }}</pre>
        </details>
  </div>
</template>

<script setup>
defineProps({ tests: { type: Array, required: true } })
</script>

<style scoped>
details { margin-top: 8px; padding: 8px 12px; border: 1px solid #e2e8f0; border-radius: 6px; }
summary { cursor: pointer; font-weight: 600; }
.columns { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr)); gap: 12px; margin-top: 8px; }
pre { white-space: pre-wrap; overflow-wrap: anywhere; margin: 6px 0; padding: 8px; background: #f8fafc; color: #172033; }
</style>
