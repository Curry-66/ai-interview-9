import { createRouter, createWebHistory } from 'vue-router'
import { getToken, getUser, homePathFor } from '../api/session'

const routes = [
  { path: '/', redirect: '/positions' },
  { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { public: true } },
  { path: '/positions', name: 'positions', component: () => import('../views/PositionsView.vue'), meta: { roles: ['USER'] } },
  { path: '/interview/:sessionId', name: 'interview', component: () => import('../views/InterviewView.vue'), meta: { roles: ['USER'] } },
  { path: '/report/:sessionId', name: 'report', component: () => import('../views/ReportView.vue'), meta: { roles: ['USER'] } },
  { path: '/history', name: 'history', component: () => import('../views/HistoryView.vue'), meta: { roles: ['USER'] } },
  { path: '/growth', name: 'growth', component: () => import('../views/GrowthView.vue'), meta: { roles: ['USER'] } },
  { path: '/weakness', name: 'weakness', component: () => import('../views/WeaknessView.vue'), meta: { roles: ['USER'] } },
  { path: '/plans', name: 'plans', component: () => import('../views/PlanView.vue'), meta: { roles: ['USER'] } },
  { path: '/review-queue', name: 'review-queue', component: () => import('../views/ReviewQueueView.vue'), meta: { roles: ['USER'] } },
  { path: '/transfer', name: 'transfer', component: () => import('../views/TransferView.vue'), meta: { roles: ['USER'] } },
  { path: '/papers', name: 'papers', component: () => import('../views/PaperView.vue'), meta: { roles: ['USER'] } },
  { path: '/review', name: 'review-list', component: () => import('../views/ReviewListView.vue'), meta: { roles: ['USER'] } },
  { path: '/review/:sessionId', name: 'review', component: () => import('../views/ReviewView.vue'), meta: { roles: ['USER'] } },
  { path: '/profile', name: 'profile', component: () => import('../views/ProfileView.vue'), meta: { roles: ['USER', 'ADMIN'] } },
  { path: '/admin', name: 'admin', component: () => import('../views/AdminView.vue'), meta: { roles: ['ADMIN'] } },
  { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('../views/NotFoundView.vue'), meta: { public: true } }
]

const router = createRouter({ history: createWebHistory(), routes })

/** 登录墙（基线拍板）：无 token 一律回 /login；角色不符回各自落地页 */
router.beforeEach((to) => {
  if (to.meta.public) {
    const user = getUser()
    if (to.name === 'login' && getToken() && user) return homePathFor(user)
    return true
  }
  if (!getToken() || !getUser()) {
    return { name: 'login', query: { redirect: encodeURIComponent(to.fullPath) } }
  }
  const user = getUser()
  if (to.meta.roles && !to.meta.roles.includes(user.role)) {
    const home = homePathFor(user)
    // 角色异常时 homePathFor 可能与 to 相同导致死循环，兜底放行
    if (home === to.fullPath) return true
    return home
  }
  return true
})

export default router
