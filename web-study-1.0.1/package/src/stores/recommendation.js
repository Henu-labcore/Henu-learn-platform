import { defineStore } from 'pinia'
import { useAuthStore } from './auth'
import { getMyRecommendations } from '@/api/recommendation'

const FRESH_MS = 10 * 60 * 1000

export const useRecommendationStore = defineStore('recommendation', {
  state: () => ({ items: [], owner: null, updatedAt: 0, epoch: 0 }),
  getters: {
    isFresh: state => state.owner !== null && state.updatedAt > 0 && Date.now() - state.updatedAt < FRESH_MS
  },
  actions: {
    reset() {
      this.epoch++
      this.items = []
      this.owner = null
      this.updatedAt = 0
    },
    async load() {
      const auth = useAuthStore()
      const user = auth.user?.userId ?? auth.user?.id
      if (!auth.isAuthenticated || !user || auth.isAdmin) {
        this.reset()
        return []
      }
      if (this.owner !== null && String(this.owner) !== String(user)) this.reset()
      const epoch = ++this.epoch
      const items = await getMyRecommendations()
      const rows = Array.isArray(items) ? items : []
      if (epoch === this.epoch) {
        this.owner = user
        this.items = rows
        this.updatedAt = Date.now()
      }
      return rows
    }
  }
})

export function refreshRecommendationsQuietly() {
  try {
    useRecommendationStore().load().catch(() => {})
  } catch (error) {
    // 未登录或 Pinia 未激活时忽略
  }
}
