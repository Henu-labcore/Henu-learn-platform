import { test, expect } from '@playwright/test'

const profile = '/my-learning/profile'
const card = {
  itemPk: 11, title: '数字水印综述', summary: '扩频水印嵌入与提取',
  difficulty: '中等', duration: '3小时', knowledgePointName: '数字水印技术',
  masteryScore: 20, reason: '建议复习数字水印技术。'
}

async function openProfile(page, respond) {
  const student = { userId: 7, username: 'demo', displayName: '测试学生', role: 'USER' }
  await page.addInitScript(user => {
    localStorage.setItem('token', 'test-student')
    localStorage.setItem('user', JSON.stringify(user))
  }, student)
  let reads = 0
  await page.route('**/api/**', async route => {
    const path = new URL(route.request().url()).pathname
    if (!path.startsWith('/api/')) return route.continue()
    const ok = data => route.fulfill({ json: { success: true, data } })
    if (path === '/api/personalized/student/mastery/me') {
      reads++
      return ok({ student, count: 1, summary: { highRiskCount: 1 }, data: [card] })
    }
    if (path === '/api/recommendation/me') {
      expect(reads).toBeGreaterThan(0)
      expect(route.request().headers().authorization).toBe('Bearer test-student')
      return respond(route, ok, reads)
    }
    if (path === '/api/personalized/student/profile') return ok(null)
    if (path === '/api/learning-items/11') return ok({ ...card, id: 11, features: [], steps: [] })
    return ok([])
  })
  await page.goto(profile)
  return page.getByRole('region', { name: '个性化学习推荐' })
}

test('加载推荐时画像可用，刷新学情后展示新结果', async ({ page }) => {
  let finish
  const delay = new Promise(resolve => { finish = resolve })
  const panel = await openProfile(page, async (_, ok, reads) => {
    if (reads === 1) await delay
    return ok(reads === 1 ? [card] : [])
  })
  await expect(panel.getByRole('status')).toContainText('正在根据')
  await expect(page.getByRole('heading', { name: '能力画像' })).toBeVisible()
  finish()
  await expect(panel.getByRole('heading', { name: card.title })).toBeVisible()
  await expect(panel).toContainText(card.reason)
  await expect(panel).toContainText('20%')
  await page.getByRole('button', { name: '刷新数据' }).click()
  await expect(panel).toContainText('暂无匹配')
  await expect(panel.getByRole('link', { name: '浏览课程' })).toHaveAttribute('href', '/knowledge')
})

test('服务失败后可重试并从推荐卡片进入对应课程', async ({ page }) => {
  let attempts = 0
  const panel = await openProfile(page, (route, ok) => {
    if (++attempts === 1) return route.fulfill({ status: 503, json: { success: false, message: '服务繁忙' } })
    return ok([card])
  })
  await expect(panel.getByRole('alert')).toBeVisible()
  await panel.getByRole('button', { name: '重试' }).click()
  await panel.getByRole('link', { name: '开始学习 数字水印综述' }).click()
  await expect(page).toHaveURL(/\/learning\/item\/11$/)
})

test('窄屏按推荐顺序单列显示并支持手动刷新', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  let attempts = 0
  const panel = await openProfile(page, (_, ok) => ok(++attempts === 1
    ? [card, { ...card, itemPk: 12, title: '频域水印' }, { ...card, itemPk: 14, title: '密钥管理' }]
    : [card]))
  const items = panel.getByRole('listitem')
  await expect(items).toHaveCount(3)
  const positions = await items.evaluateAll(nodes => nodes.map(el => el.getBoundingClientRect().toJSON()))
  expect(positions[0].width).toBeGreaterThan(260)
  expect(positions[1].top).toBeGreaterThan(positions[0].bottom)
  expect(positions[2].right).toBeLessThanOrEqual(390)
  await panel.getByRole('button', { name: '刷新推荐' }).click()
  await expect(items).toHaveCount(1)
})
