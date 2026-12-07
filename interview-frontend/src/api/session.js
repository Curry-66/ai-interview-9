/**
 * 会话存储：token 存 localStorage，用户信息存 sessionStorage（项目一同款，本阶段不引 Pinia）
 *
 * 注意：currentUser 是响应式的唯一真相源。
 * sessionStorage 本身不是响应式源，早先 App.vue 直接 computed(() => getUser())
 * 会在登录页挂载时求值成 null 并永久缓存 —— 登录跳转后侧栏拿不到角色，
 * 导航整片消失、主区渲染发灰，只有刷新（重新挂载）才恢复。
 * 因此所有读写都必须走 currentUser，getUser() 仅供路由守卫等一次性读取。
 */
import { ref } from 'vue'

const TOKEN_KEY = 'interview.token'
const USER_KEY = 'interview.user'

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setToken(token) {
  if (token) localStorage.setItem(TOKEN_KEY, token)
  else localStorage.removeItem(TOKEN_KEY)
}

export function getUser() {
  try {
    return JSON.parse(sessionStorage.getItem(USER_KEY) || 'null')
  } catch {
    return null
  }
}

/** 响应式当前用户；登录/退出/改资料后视图自动更新 */
export const currentUser = ref(getUser())

export function setUser(user) {
  if (user) sessionStorage.setItem(USER_KEY, JSON.stringify(user))
  else sessionStorage.removeItem(USER_KEY)
  currentUser.value = user || null
}

/** 局部更新（改资料后不整对象重传） */
export function patchUser(patch) {
  setUser({ ...(currentUser.value || getUser() || {}), ...patch })
}

export function clearSession() {
  setToken('')
  setUser(null)
}

/** 按角色落地页：练习者 → 岗位选择；管理员 → 管理后台 */
export function homePathFor(user) {
  return user?.role === 'ADMIN' ? '/admin' : '/positions'
}

export function newAnswerToken() {
  return crypto.randomUUID()
}
