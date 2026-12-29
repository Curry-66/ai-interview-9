<template>
  <div class="layout" v-if="!isPublic">
    <div class="shell">
      <aside class="sidebar">
        <div class="brand">
          <span class="brand-mark">M</span>
          <span class="brand-text">MOCK<small>AI 模拟面试与能力提升平台</small></span>
        </div>
        <nav class="nav">
          <template v-for="group in navGroups" :key="group.label">
            <div class="nav-group-label">{{ group.label }}</div>
            <router-link v-for="item in group.items" :key="item.to" :to="item.to" class="nav-item"
                         :class="{ 'is-sub-active': item.to === '/review' && route.path.startsWith('/review/') }">
              <el-icon :size="18" class="nav-ic"><component :is="item.icon" /></el-icon>
              <span>{{ item.label }}</span>
            </router-link>
          </template>
        </nav>
        <!-- 底部弹簧：整个块贴住侧栏底，贴士显隐不再影响布局 -->
        <div class="sidebar-bottom">
          <div class="tip-card" v-if="tipVisible">
            <div class="tip-head">
              <span class="tip-badge">贴士</span>
              <button class="tip-close" @click="dismissTips" title="关闭贴士">
                <el-icon :size="12"><Close /></el-icon>
              </button>
            </div>
            <div class="tip-body" @click="tipBodyClick" @pointerdown="tipDown" @pointerup="tipUp" @pointercancel="tipCancel"
                 @mouseenter="pauseTip" @mouseleave="resumeTip" title="点击切换 · 支持左右拖拽切换">
              <transition :name="tipSlide">
                <p class="tip-text" :key="tipIndex">{{ tips[tipIndex] }}</p>
              </transition>
            </div>
            <div class="tip-foot">
              <button class="tip-arrow" @click="stepTip(-1)" title="上一条">‹</button>
              <div class="tip-dots">
                <button v-for="(t, i) in tips" :key="i" class="dot" :class="{ on: i === tipIndex }" @click="tipIndex = i" :title="`第 ${i + 1} 条`"></button>
              </div>
              <button class="tip-arrow" @click="stepTip(1)" title="下一条">›</button>
            </div>
          </div>
          <div class="sidebar-foot">
            <button class="who-btn" @click="router.push('/profile')" title="个人资料与设置">
              <span class="avatar">{{ avatarChar }}</span>
              <span class="who">{{ user?.displayName }}</span>
              <el-icon class="who-edit" :size="13"><ArrowRight /></el-icon>
            </button>
            <el-dropdown trigger="click" @command="onAccountCommand">
              <el-button class="logout-btn" link title="账号操作">
                <el-icon :size="17"><SwitchButton /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="profile">个人资料</el-dropdown-item>
                  <el-dropdown-item command="logout">退出登录</el-dropdown-item>
                  <el-dropdown-item command="deactivate" divided class="danger-item">注销账号…</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </div>
      </aside>
      <el-main class="main">
        <!-- key 绑路径：同路由换参数也会重建组件，表头入场动画每次切入都重播 -->
        <router-view v-slot="{ Component }">
          <transition name="page" appear>
            <component :is="Component" :key="$route.fullPath" />
          </transition>
        </router-view>
      </el-main>
    </div>
  </div>
  <router-view v-else />
</template>

<script setup>
import { computed, ref, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Briefcase, Files, TrendCharts, Setting, SwitchButton, Close, ArrowRight, Notebook, VideoPlay, Calendar, Clock, Collection, Connection } from '@element-plus/icons-vue'
import { currentUser, clearSession } from './api/session'
import { apiLogout, apiDeactivate } from './api/http'

const route = useRoute()
const router = useRouter()
const isPublic = computed(() => route.meta.public === true)
/** 直接用响应式 ref —— 登录/退出/改资料都会即时反映到侧栏与头像 */
const user = currentUser

/* 导航按功能分三组：面试练习（开始一场）、记录复盘（看过去）、巩固提升（练弱项） */
const USER_NAV_GROUPS = [
  {
    label: '面试练习',
    items: [
      { to: '/positions', label: '岗位选择', icon: Briefcase },
      { to: '/papers', label: '我的套卷', icon: Collection }
    ]
  },
  {
    label: '记录与复盘',
    items: [
      { to: '/history', label: '历史练习', icon: Files },
      { to: '/review', label: '面试回放', icon: VideoPlay },
      { to: '/growth', label: '成长曲线', icon: TrendCharts }
    ]
  },
  {
    label: '巩固提升',
    items: [
      { to: '/weakness', label: '错题本', icon: Notebook },
      { to: '/plans', label: '练习计划', icon: Calendar },
      { to: '/review-queue', label: '复习队列', icon: Clock },
      { to: '/transfer', label: '迁移复答', icon: Connection }
    ]
  }
]
const ADMIN_NAV_GROUPS = [{ label: '管理', items: [{ to: '/admin', label: '管理后台', icon: Setting }] }]
const navGroups = computed(() =>
  user.value?.role === 'ADMIN' ? ADMIN_NAV_GROUPS :
  user.value?.role === 'USER' ? USER_NAV_GROUPS : []
)
const avatarChar = computed(() => (user.value?.displayName || '?').slice(0, 1).toUpperCase())

async function logout() {
  try { await apiLogout() } catch { /* token 已失效也无妨 */ }
  clearSession()
  ElMessage.success('已退出')
  router.push('/login')
}

function onAccountCommand(cmd) {
  if (cmd === 'profile') router.push('/profile')
  else if (cmd === 'logout') logout()
  else if (cmd === 'deactivate') deactivate()
}

/** 注销账号（软删，不可恢复）：二次确认后才发请求 */
async function deactivate() {
  try {
    await ElMessageBox.confirm(
      '注销后该账号将无法登录，进行中的面试将无法继续；历史会话与报告会保留。此操作不可恢复，确定注销？',
      '注销账号',
      { confirmButtonText: '确认注销', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch { return /* 用户取消 */ }
  try { await apiDeactivate() } catch { /* token 已失效也无妨 */ }
  clearSession()
  ElMessage.success('账号已注销')
  router.push('/login')
}

/* ---------- 贴士轮播 ----------
   各页面的说明文字都收进这里：切到哪一页，贴士就讲哪一页的事。
   页面本身只留标题，标题不再挂标语。 */
const GENERAL_TIPS = [
  '未作答不计入分母，大胆作答',
  '追问是加分项：回答后主动补充边界条件',
  '每道题最多 2 轮追问，答到点子上再展开',
  '结束后复盘报告会给出逐题点评与改进建议',
  '场景题先定影响面，再给排查步骤，最后讲预防'
]
const TIPS_BY_ROUTE = {
  '/positions': [
    '一场 5 题 · 每题最多 2 轮追问 · 提交即定稿',
    '搜岗位时可以直接搜考察点，例如「索引」「分片」',
    '同一岗位连着练，系统换题不换考点'
  ],
  '/history': [
    '记录不会自动清理，删除与清空都是物理删除、不可恢复',
    '「已放弃」只是状态标记，记录本身仍可删除。想腾地方就手动清，系统不代劳。',
    '回放能逐句看当时的问答，比只看分数有用'
  ],
  '/review': [
    '回放是只读的：当时的提问和你的原话都在',
    '追问轮次也记下来了，别只盯第一问',
    '复盘先看自己答偏的那一问'
  ],
  '/report': [
    '四维分数看的是回答质量，不是话多',
    '每条评分都带评语，逐条读比看总分有用'
  ],
  '/interview': [
    '提交即定稿，写错了也不能改',
    '回答后主动补充边界条件，追问会更具体'
  ],
  '/growth': [
    '按岗位分线，不同岗位的分数不可直接比较',
    '线上的点是每场总分，不是四维平均'
  ],
  '/weakness': [
    '5 分制下 ≤2 分的作答计入错题本',
    '同一考点反复出错，比一次低分更值得练',
    '薄弱维度看的是多份报告的均值'
  ],
  '/plans': [
    '计划从最近一场报告的最弱两个维度生成',
    '每个任务每天只能打卡一次，累计三次完成',
    '全部任务完成后计划自动标记为已完成'
  ],
  '/transfer': [
    '先看首答缺了哪些能力要点，一周后再换陌生背景复答',
    '盲评时先分别判定 A/B 是否命中同一组要点，再揭晓来源',
    '结论要能解释“为什么换一道题仍然答对”，而不是只写分数'
  ],
  '/profile': [
    '邮箱是登录身份，这里改不了',
    '改完显示名，顶部和历史记录里都跟着变'
  ],
  '/admin': [
    '改动只影响未来新会话，历史报告不受影响',
    '岗位停用后不能再开新场，旧记录仍在'
  ]
}
const routeKey = computed(() => {
  const p = route.path
  if (p.startsWith('/review')) return '/review'
  if (p.startsWith('/report')) return '/report'
  if (p.startsWith('/interview')) return '/interview'
  return p
})
const tips = computed(() => TIPS_BY_ROUTE[routeKey.value] || GENERAL_TIPS)

const tipIndex = ref(0)
const tipVisible = ref(true)
const tipSlide = ref('tip-left')

/* 换页换贴士：内容变了就回到第一条，重新起播 */
watch(tips, () => { tipIndex.value = 0 })

/* 轮播：5 秒自动前进，悬停暂停；点正文/箭头/dot 都能手动切 */
let tipTimer = null

function stepTip(dir) {
  tipSlide.value = dir > 0 ? 'tip-left' : 'tip-right'
  tipIndex.value = (tipIndex.value + dir + tips.value.length) % tips.value.length
}

/* 左右滑动手势：pointer 按下/抬起横向位移超过 30px 判定为滑动。
   按下即指针捕获——贴士卡只有 280px 宽，真实拖拽常拖出卡片边界，
   不捕获的话 pointerup 落在别处、手势就失效了。
   滑动后短暂屏蔽 click（pointerup 会附带触发 click，否则一次左滑会翻两页） */
let tipStartX = 0
let tipSwiped = false
function tipDown(e) {
  tipStartX = e.clientX
  try { e.currentTarget.setPointerCapture(e.pointerId) } catch { /* 忽略 */ }
}
function tipUp(e) {
  const dx = e.clientX - tipStartX
  if (Math.abs(dx) > 30) {
    tipSwiped = true
    stepTip(dx < 0 ? 1 : -1)
    setTimeout(() => { tipSwiped = false }, 350)
  }
}
function tipCancel() { tipSwiped = false }
function tipBodyClick() {
  if (tipSwiped) return
  stepTip(1)
}

function startTipAuto() {
  stopTipAuto()
  tipTimer = setInterval(() => stepTip(1), 5000)
}
function stopTipAuto() { if (tipTimer) { clearInterval(tipTimer); tipTimer = null } }
function pauseTip() { stopTipAuto() }
function resumeTip() { if (tipVisible.value) startTipAuto() }

function dismissTips() {
  tipVisible.value = false
  stopTipAuto()
  sessionStorage.setItem('tipsDismissed', '1')
}

onMounted(() => {
  if (sessionStorage.getItem('tipsDismissed') === '1') tipVisible.value = false
  else startTipAuto()
})
</script>

<style>
* { box-sizing: border-box; }
body { margin: 0; font-family: "Microsoft YaHei", system-ui, sans-serif; background: #F2F1EC; }
.layout { min-height: 100vh; padding: 20px; background: #F2F1EC; }
.shell {
  display: flex;
  /* 应用壳式滚动：shell 锁定一屏高，只有 main 内部滚动——
     侧栏（导航 + 贴士 + 用户区）长页面下始终可见，不再滚到底才看到 */
  height: calc(100vh - 40px);
  background: #fff; border-radius: 16px; overflow: hidden;
  box-shadow: 0 8px 32px rgba(28, 28, 27, 0.08);
}

/* ---------- 侧边栏 ---------- */
/* 四档暖中性色阶，从左到右逐级提亮：
   外壳 #F1EFE8 → 侧栏 var(--scoot-surface-rail) → 主区 var(--scoot-surface-canvas) → 卡片纯白。
   侧栏比主区深一档（不是同色块的微差），跟外壳也不是同一档，
   靠明度差自然分开，不画边框。 */
/* padding-top 38px：让 logo 徽标中心与右侧页头标题文字中心落在同一水平线上
   （实测徽标中心 70 → 页头 h2 中心 75，差 5px，靠主区上移 4 + 此处下移 5 抵消） */
.sidebar {
  width: 220px; flex-shrink: 0;
  display: flex; flex-direction: column;
  padding: 38px 0 20px;
  background: var(--scoot-surface-rail);
}
/* 品牌区：独立成块，通栏发丝线把 logo 与下方选项卡切开 */
.brand {
  position: relative;
  padding: 0 20px 16px; display: flex; align-items: center; gap: 10px;
  margin-bottom: 22px;
}
/* logo 与下方选项卡的分隔：2px + 压深。
   原来 1px #D2CEBE 在侧栏底 var(--scoot-surface-rail) 上对比只有 1.2:1，几乎看不见。
   现在 var(--scoot-line-strong) 对比 1.76:1，配合 2px 厚度才真的切得开 */
.brand::after {
  content: '';
  position: absolute; left: 0; right: 0; bottom: 0;
  height: 2px; background: var(--scoot-line-strong);
}
.brand-mark {
  width: 34px; height: 34px; border-radius: 9px; flex-shrink: 0;
  background: var(--scoot-yellow); color: var(--scoot-black);
  border: 2px solid var(--scoot-black);
  font-size: 16px; font-weight: 600;
  display: flex; align-items: center; justify-content: center;
}
/* 方块只放单字母（16px 下四字母不可辨），词标另置 */
.brand-text { font-weight: 600; font-size: 15px; color: var(--scoot-black); line-height: 1.25; }
.brand-text small { display: block; font-size: 11px; font-weight: 400; letter-spacing: 0; color: var(--scoot-ink-nav); white-space: nowrap; }
/* 导航分区标签：离自己下面的项更近，离上方品牌区更远 */
.nav { display: flex; flex-direction: column; gap: 8px; }
/* 分组小标题：贴近其下方第一项（gap 8px 内），与上方项之间用更大的 margin 拉开。
   不缩进，直接与菜单项左缘对齐 */
.nav-group-label {
  font-size: 11px; font-weight: 600; letter-spacing: 0.05em;
  color: var(--scoot-ink-muted);
  margin: 8px 14px -2px;
  user-select: none;
}
/* 紧跟分组标题的第一项不再需要额外的组间空隙补偿，标题的 margin 已承担 */
.nav-group-label + .nav-item { margin-top: 2px; }
/* 未选中项：文字与图标同色，都提深一档。
   var(--scoot-ink-nav) 在侧栏底 var(--scoot-surface-rail) 上虽然有 5.7:1，但两者都是低饱和暖灰，
   色相贴太近 → 看起来"糊"。压到 #2E2E2A（对比 ~11:1）后一眼可辨，
   且仍与选中态的纯黑 var(--scoot-black) 留一级差，选中黄块不失去重量 */
.nav-item {
  display: flex; align-items: center; justify-content: center; gap: 8px;
  /* 居中略向左偏：右侧留白大于左侧，使图标+文字在黄块内再向左移约 8px；选中背景不动 */
  margin: 0 14px; padding: 9px 22px 9px 4px;
  border-radius: 10px;
  color: #2E2E2A; font-size: 14px; font-weight: 500; text-decoration: none;
  transition: background 0.15s, color 0.15s, box-shadow 0.15s;
}
/* 图标同步提深并放大一点，与文字同权重。
   el-icon 的 size 是内联样式，窄屏要缩回去只能靠 CSS 变量覆盖 */
.nav-item .el-icon { color: #2E2E2A; }
.nav-item .nav-ic { font-size: 18px !important; }
/* 文字列统一预留 4 个汉字宽：三字标签与同组四项标签的图标、文字左缘对齐 */
.nav-item > span { min-width: 4em; text-align: left; }
.nav-item:hover { background: var(--scoot-surface-hover); color: var(--scoot-black); }
.nav-item:hover .el-icon { color: var(--scoot-black); }
.nav-item.router-link-active {
  background: var(--scoot-yellow); color: var(--scoot-black); font-weight: 600;
  /* 左侧黑条标出「当前位置」——黄块之外再加一层结构定位 */
  box-shadow: inset 3px 0 0 var(--scoot-black);
}
.nav-item.router-link-active .el-icon { color: var(--scoot-black); }
/* 回放详情页 /review/:id 是独立路由，router-link-active 不认子路径，手动补激活态 */
.nav-item.is-sub-active {
  background: var(--scoot-yellow); color: var(--scoot-black); font-weight: 600;
  box-shadow: inset 3px 0 0 var(--scoot-black);
}
.nav-item.is-sub-active .el-icon { color: var(--scoot-black); }
.tip-card {
  margin: 14px 14px 12px;
  padding: 12px 14px 10px;
  background: var(--scoot-black); border-radius: 10px;
  display: flex; flex-direction: column; gap: 8px;
}
.tip-head { display: flex; align-items: center; justify-content: space-between; }
.tip-badge {
  font-size: 11px; font-weight: 500; color: var(--scoot-black);
  background: var(--scoot-yellow); padding: 1px 7px; border-radius: 4px;
}
.tip-close {
  border: none; background: none; cursor: pointer;
  color: var(--scoot-ink-muted); padding: 2px; border-radius: 4px;
  display: flex; align-items: center;
  transition: color 0.15s, background 0.15s;
}
.tip-close:hover { color: #fff; background: rgba(255, 255, 255, 0.12); }
.tip-body {
  min-height: 36px; overflow: hidden;
  position: relative;
  cursor: pointer;
  user-select: none;
  -webkit-user-select: none;
}
.tip-text { color: #e8e8e2; font-size: 12px; line-height: 1.5; margin: 0; }
.tip-foot { display: flex; align-items: center; justify-content: space-between; }
.tip-arrow {
  border: none; background: none; cursor: pointer;
  color: var(--scoot-ink-muted); font-size: 16px; line-height: 1;
  padding: 0 4px; border-radius: 4px;
  transition: color 0.15s;
}
.tip-arrow:hover { color: var(--scoot-yellow); }
.tip-dots { display: flex; gap: 5px; }
.dot {
  width: 5px; height: 5px; border-radius: 50%;
  border: none; padding: 0; cursor: pointer;
  background: var(--scoot-ink-nav);
  transition: background 0.2s, width 0.2s;
}
.dot.on { background: var(--scoot-yellow); width: 12px; border-radius: 999px; }

/* 贴士切换动效：左进（前进） / 右进（后退） */
.tip-left-enter-active, .tip-left-leave-active,
.tip-right-enter-active, .tip-right-leave-active {
  transition: transform 0.22s ease, opacity 0.22s ease;
}
.tip-left-enter-from { transform: translateX(16px); opacity: 0; }
.tip-left-leave-to { transform: translateX(-16px); opacity: 0; }
.tip-right-enter-from { transform: translateX(-16px); opacity: 0; }
.tip-right-leave-to { transform: translateX(16px); opacity: 0; }
/* 切换时新旧文案同位重叠 */
.tip-left-leave-active, .tip-right-leave-active,
.tip-left-enter-active, .tip-right-enter-active { position: absolute; }

/* 底部弹簧：贴士 + 用户区整块贴住侧栏底部，贴士显隐互不影响 */
.sidebar-bottom { margin-top: auto; }
.sidebar-foot {
  margin-top: 0; padding: 16px 14px 0;
  /* 用户区分隔线：与 logo 分隔线同规格（2px + var(--scoot-line-strong)）。
     原来 1px #D8D4C4 对比只有 1.13:1，比 logo 那条还淡 */
  border-top: 2px solid var(--scoot-line-strong);
  display: flex; align-items: center; gap: 6px;
}
.who-btn {
  flex: 1; min-width: 0;
  display: flex; align-items: center; gap: 10px;
  padding: 5px 8px 5px 5px; margin-left: -5px;
  border: none; background: none; border-radius: 9px;
  cursor: pointer; text-align: left;
  transition: background 0.15s, color 0.15s;
}
.who-btn:hover { background: var(--scoot-surface-hover); }
.who-btn:hover .who-edit { opacity: 1; transform: none; }
.who-btn:focus-visible { outline: 2px solid var(--scoot-black); outline-offset: 1px; }
.who-edit {
  color: #9a9a94; flex-shrink: 0;
  opacity: 0; transform: translateX(-3px);
  transition: opacity 0.15s, transform 0.15s, color 0.15s;
}
.who-btn:hover .who-edit { color: var(--scoot-black); }
.avatar {
  width: 30px; height: 30px; border-radius: 50%;
  background: var(--scoot-yellow); color: var(--scoot-black);
  font-size: 13px; font-weight: 600;
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.who { font-size: 13px; color: var(--scoot-black); flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.logout-btn { color: #b0b0aa; --el-button-hover-text-color: #1C1C1B; }
.logout-btn:hover { color: var(--scoot-black); }
.danger-item { color: #d03050; }

/* ---------- 主区 ---------- */
/* 主区是浅暖白画布：比侧栏亮一档，白色卡片浮在上面，层次靠明度差而不是线。
   padding-top 24px：比侧栏 logo 更靠上一点，让两侧的标题块中心对齐 */
.main { padding: 24px 32px; background: var(--scoot-surface-canvas); overflow-y: auto; }
.page { max-width: 960px; margin: 0 auto; }

/* 页面切换：新页淡入+上移，旧页瞬间让位——只做一次入场，180ms 不拖泥带水 */
.page-enter-active { transition: opacity 0.18s ease, transform 0.18s ease; }
.page-enter-from { opacity: 0; transform: translateY(8px); }
.page-leave-active { display: none; }

/* ---------- 窄屏：侧栏翻成顶部条 ----------
   原先 sidebar 锁死 220px 且不收缩，860px 以下主区被挤成一条，
   资料页的黑卡会变成竖排窄条。这里把整块导航翻成横条，主区吃满宽度。 */
@media (max-width: 860px) {
  .layout { padding: 0; }
  /* padding 归零后高度补偿回整屏，其余滚动逻辑与桌面一致（main 内部滚） */
  .shell { height: 100vh; border-radius: 0; box-shadow: none; flex-direction: column; }

  .sidebar {
    width: 100%; flex-direction: row; align-items: center;
    gap: 8px; padding: 10px 12px;
    margin: 0; border: none; border-bottom: 1px solid #D2CEBE;
    border-radius: 0;
    position: sticky; top: 0; z-index: 20;
  }
  /* 横条模式下 logo 与选项卡并排，不需要那条竖向分区线 */
  .brand { margin-bottom: 0; padding: 0; flex-shrink: 0; }
  .brand::after { display: none; }
  .brand-text small { display: none; }

  .nav {
    flex-direction: row; flex: 1; min-width: 0;
    gap: 2px; overflow-x: auto; scrollbar-width: none;
  }
  .nav::-webkit-scrollbar { display: none; }
  /* 横条模式没有纵向分组的余地，小标题隐藏，导航项顺序不变 */
  .nav-group-label { display: none; }
  .nav-item {
    margin: 0; padding: 8px 10px; gap: 8px;
    font-size: 13px; white-space: nowrap;
  }
  /* 窄屏横条空间有限，图标缩回原尺寸避免顶满 */
  .nav-item .nav-ic { font-size: 16px !important; }
  .nav-item > span { min-width: 0; }

  /* 贴士卡在窄屏会吃掉半屏高度，收起（桌面仍可用） */
  .tip-card { display: none; }
  .sidebar-bottom { margin-top: 0; }

  .sidebar-foot { margin-top: 0; padding: 0; border-top: none; flex-shrink: 0; }
  .who-btn { flex: 0 0 auto; padding: 3px; margin: 0; }
  .who-btn .who, .who-btn .who-edit { display: none; }

  .main { padding: 16px 14px 24px; }
}
</style>
