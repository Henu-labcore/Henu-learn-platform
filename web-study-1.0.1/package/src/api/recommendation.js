import request from '@/api/request'

export async function getMyRecommendations() {
  const cards = await request.get('/recommendation/me', { timeout: 65000 })
  if (!Array.isArray(cards) || cards.some(card => !card?.title || !/^[1-9]\d*$/.test(card.itemPk))) {
    throw new Error('推荐数据格式异常')
  }
  return cards
}
