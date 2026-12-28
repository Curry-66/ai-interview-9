import axios from 'axios'
import { ApiError } from './error'
import { getToken, clearSession, getUser } from './session'

export const API_BASE = import.meta.env.VITE_API_BASE || '/api/v1'

const http = axios.create({
  baseURL: API_BASE,
  timeout: 15000
})

http.interceptors.request.use((config) => {
  const token = getToken()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

let redirectingToLogin = false

http.interceptors.response.use(
  (response) => response.data,
  (error) => {
    const status = error.response?.status || 0
    const payload = error.response?.data || { code: 'NETWORK_ERROR', message: '网络异常，请检查后端服务' }

    // 401 统一弹回登录（登录接口自身的 401 不在此列）
    if (status === 401 && !redirectingToLogin && !String(error.config?.url || '').includes('/auth/login')) {
      redirectingToLogin = true
      clearSession()
      const current = encodeURIComponent(window.location.pathname + window.location.search)
      window.location.assign(`/login?redirect=${current}`)
    }

    throw new ApiError(status, payload)
  }
)

export async function request({ method = 'get', url, data, params, timeout }) {
  return http.request({ method, url, data, params, timeout })
}

// ---------- Identity ----------
export const apiRegister = (body) => request({ method: 'post', url: '/auth/register', data: body })
export const apiLogin = (body) => request({ method: 'post', url: '/auth/login', data: body })
export const apiLogout = () => request({ method: 'post', url: '/auth/logout' })
export const apiDeactivate = () => request({ method: 'post', url: '/auth/deactivate' })
export const apiMe = () => request({ url: '/auth/me' })
export const apiUpdateProfile = (body) => request({ method: 'put', url: '/auth/me', data: body })
export const apiChangePassword = (body) => request({ method: 'put', url: '/auth/me/password', data: body })

// ---------- Practice ----------
export const apiPositions = () => request({ url: '/positions' })
export const apiPositionQuestions = (positionId) => request({ url: `/positions/${positionId}/questions` })
export const apiCreateSession = (payload) => request({ method: 'post', url: '/sessions', data: typeof payload === 'number' ? { positionId: payload } : payload })
export const apiHistory = () => request({ url: '/sessions' })
export const apiSessionDetail = (id) => request({ url: `/sessions/${id}` })
export const apiSubmitAnswer = (id, body) =>
  request({ method: 'post', url: `/sessions/${id}/answers`, data: body })
export const apiRetryFollowUp = (id, itemId) =>
  request({ method: 'post', url: `/sessions/${id}/questions/${itemId}/follow-up/retry` })
/** SSE 追问流：EventSource 无法带 Authorization 头，token 走 ?token= 查询参数（后端 AuthInterceptor 兜底解析） */
export function followUpStreamUrl(id, itemId) {
  const token = getToken()
  const qs = token ? `?token=${encodeURIComponent(token)}` : ''
  return `${API_BASE}/sessions/${id}/questions/${itemId}/follow-up/stream${qs}`
}
export const apiFinish = (id) => request({ method: 'post', url: `/sessions/${id}/finish` })
export const apiGenerateReport = (id) =>
  request({ method: 'post', url: `/sessions/${id}/report`, timeout: 150000 })
export const apiGetReport = (id) => request({ url: `/sessions/${id}/report` })
export const apiDeleteSession = (id) => request({ method: 'delete', url: `/sessions/${id}` })
export const apiClearHistory = () => request({ method: 'delete', url: '/sessions' })

// ---------- Growth ----------
export const apiGrowth = (positionId) =>
  request({ url: '/me/growth', params: positionId ? { positionId } : {} })
export const apiQuota = () => request({ url: '/me/quota' })
export const apiWeaknesses = () => request({ url: '/me/weaknesses' })

// ---------- Practice plan / audit (V7) ----------
export const apiPlans = () => request({ url: '/me/plans' })
export const apiPlanStats = () => request({ url: '/me/plans/stats' })
export const apiCreatePlan = (body = {}) => request({ method: 'post', url: '/me/plans', data: body })
export const apiPlanDetail = (id) => request({ url: `/me/plans/${id}` })
export const apiPlanCheckin = (id, body) => request({ method: 'post', url: `/me/plans/${id}/check-in`, data: body })
export const apiArchivePlan = (id) => request({ method: 'delete', url: `/me/plans/${id}` })
export const apiAuditLog = (params) => request({ url: '/me/audit-log', params })

/** 报告导出走 fetch：响应是二进制 blob，不能过 axios 的 JSON 拦截器 */
export async function apiExportReport(sessionId, format = 'json') {
  const token = getToken()
  const res = await fetch(
    `${API_BASE}/sessions/${sessionId}/report/export?format=${encodeURIComponent(format)}`,
    { headers: token ? { Authorization: `Bearer ${token}` } : {} }
  )
  if (!res.ok) {
    let payload = {}
    try { payload = await res.json() } catch { /* 非 JSON 错误体 */ }
    throw new ApiError(res.status, payload)
  }
  return res.blob()
}

// ---------- 错题复习队列（V10） ----------
export const apiReviewQueue = (params) => request({ url: '/me/review-queue', params })
export const apiImportWeaknesses = () => request({ method: 'post', url: '/me/review-queue/from-weaknesses' })
export const apiReviewMaster = (id) => request({ method: 'post', url: `/me/review-queue/${id}/master` })
export const apiReviewDefer = (id, body = {}) => request({ method: 'post', url: `/me/review-queue/${id}/defer`, data: body })
/** P2：默认 variant=true，到期优先同能力、不同业务背景的变式题；variant=false 才回退同分类专项加练 */
export const apiReviewDrill = (id, variant = true) =>
  request({ method: 'post', url: `/me/review-queue/${id}/drill`, params: { variant } })

// ---------- 收藏夹与自建套卷（V11） ----------
export const apiFavorites = () => request({ url: '/me/favorites' })
export const apiAddFavorite = (body) => request({ method: 'post', url: '/me/favorites', data: body })
export const apiRemoveFavorite = (questionId) => request({ method: 'delete', url: `/me/favorites/${questionId}` })
export const apiPapers = () => request({ url: '/me/papers' })
export const apiCreatePaper = (body) => request({ method: 'post', url: '/me/papers', data: body })
export const apiPaperDetail = (id) => request({ url: `/me/papers/${id}` })
export const apiDeletePaper = (id) => request({ method: 'delete', url: `/me/papers/${id}` })
export const apiStartPaperSession = (id) => request({ method: 'post', url: `/me/papers/${id}/sessions` })

// ---------- JD 匹配定制组卷（V12） ----------
export const apiPublicJd = (positionId) => request({ url: `/positions/${positionId}/jd` })
export const apiAdminJd = (positionId) => request({ url: `/admin/positions/${positionId}/jd` })
export const apiAdminUpsertJd = (positionId, body) => request({ method: 'put', url: `/admin/positions/${positionId}/jd`, data: body })
export const apiAdminJdPreview = (positionId, limit = 5) =>
  request({ url: `/admin/positions/${positionId}/jd/match-preview`, params: { limit } })

// ---------- 第九组后续改进：岗位能力 / 盲评（P1）与迁移复答（P2） ----------
export const apiAdminCompetencies = (positionId) =>
  request({ url: `/admin/positions/${positionId}/competencies` })
export const apiAdminSaveCompetencies = (positionId, body) =>
  request({ method: 'put', url: `/admin/positions/${positionId}/competencies`, data: body })
export const apiAdminCreateBlindPaper = (positionId) =>
  request({ url: `/admin/positions/${positionId}/blind-review` })
export const apiAdminSubmitBlindReview = (positionId, reviewId, body) =>
  request({ method: 'post', url: `/admin/positions/${positionId}/blind-review`, params: { reviewId }, data: body })
export const apiAdminBlindRecords = (positionId) =>
  request({ url: `/admin/positions/${positionId}/blind-review/records` })

export const apiVariants = (positionId) => request({ url: `/positions/${positionId}/variants` })
export const apiComparisons = () => request({ url: '/me/answer-comparisons' })
export const apiCreateComparison = (body) =>
  request({ method: 'post', url: '/me/answer-comparisons', data: body })
export const apiReviewComparison = (id, body) =>
  request({ method: 'post', url: `/me/answer-comparisons/${id}/review`, data: body })

// ---------- Admin ----------
export const apiAdminPositions = () => request({ url: '/admin/positions' })
export const apiAdminCreatePosition = (body) => request({ method: 'post', url: '/admin/positions', data: body })
export const apiAdminUpdatePosition = (id, body) => request({ method: 'put', url: `/admin/positions/${id}`, data: body })
export const apiAdminQuestions = (params) => request({ url: '/admin/questions', params })
export const apiAdminCreateQuestion = (body) => request({ method: 'post', url: '/admin/questions', data: body })
export const apiAdminUpdateQuestion = (id, body) => request({ method: 'put', url: `/admin/questions/${id}`, data: body })
export const apiAdminDeleteQuestion = (id) => request({ method: 'delete', url: `/admin/questions/${id}` })
export const apiAdminKnowledge = (params) => request({ url: '/admin/knowledge-items', params })
export const apiAdminCreateKnowledge = (body) => request({ method: 'post', url: '/admin/knowledge-items', data: body })
export const apiAdminUpdateKnowledge = (id, body) => request({ method: 'put', url: `/admin/knowledge-items/${id}`, data: body })
export const apiAdminDeleteKnowledge = (id) => request({ method: 'delete', url: `/admin/knowledge-items/${id}` })
