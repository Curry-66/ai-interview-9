/** 统一错误体（对齐 openapi.yaml components.schemas.Error） */
export class ApiError extends Error {
  constructor(status, payload = {}) {
    super(payload.message || '请求失败，请稍后重试')
    this.name = 'ApiError'
    this.status = status
    this.payload = payload
    this.code = payload.code || 'UNKNOWN'
    this.details = payload.details || []
  }
}

/** 错误码 → 中文话术（页面不拼字符串） */
export const ERROR_TEXT = {
  ANSWER_ALREADY_FINAL: '该题问答已定稿，不能重新提交',
  ANSWER_ORDER_INVALID: '只能回答当前进行中的题目',
  ANSWER_INVALID: '答案长度必须在 1–2000 字符',
  VERSION_CONFLICT: '会话已被其他窗口处理，请刷新后继续',
  SESSION_STATE_CONFLICT: '会话状态已变化，请刷新页面',
  SESSION_EXISTS: '已有进行中的同岗位会话，请先到历史列表恢复',
  DAILY_QUOTA_EXCEEDED: '今日发起次数已达上限，明天再来吧',
  AI_UNAVAILABLE: 'AI 服务暂不可用，请稍后再试',
  FOLLOW_UP_FAILED: '追问生成失败，请重试',
  FOLLOW_UP_ALREADY_READY: '追问已生成，正在加载',
  REPORT_GENERATING: '报告正在生成中，请稍候',
  EMAIL_TAKEN: '该邮箱已注册，请直接登录'
}
