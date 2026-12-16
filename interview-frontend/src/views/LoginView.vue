<template>
  <div class="login-wrap">
    <!-- 左侧品牌叙事区（实拍静物：面试桌与纸面批注） -->
    <div class="hero">
      <!-- 插画与黑雾合成一组，由一条倾斜遮罩整体溶解——不裁切，见得到底下的主渐变 -->
      <div class="hero-art" aria-hidden="true">
        <img class="hero-img" :src="heroImg" alt="" />
        <div class="hero-veil" />
      </div>
      <!-- 台灯落光：一次性的"灯亮"演出，扫过纸面。
           放在 hero 层而不是 hero-art 层——遮罩会溶解插画，
           光必须活在溶解之外，否则连光一起被吃掉 -->
      <div class="hero-lamp" aria-hidden="true" />
      <!-- 纸面手写批注：签名细节，随追问逐条浮现（同样脱离遮罩）。
           三条线压在纸上第 2/4/6 行手写文字的正下方，位置由原图像素实测标定 -->
      <svg class="hero-marks" viewBox="0 0 242 88" preserveAspectRatio="none" aria-hidden="true">
        <path class="mk mk-1" d="M16 14 q58 -7 116 -3 t94 -6" />
        <path class="mk mk-2" d="M28 48 q52 4 104 -2 t92 -7" />
        <path class="mk mk-3" d="M14 76 q58 -6 116 -3 t96 -6" />
      </svg>
      <div class="hero-brand">
        <span class="brand-mark">M</span>
        <span class="brand-name">MOCK</span>
        <span class="brand-full">AI 模拟面试与能力提升平台</span>
      </div>
      <div class="hero-body">
        <!-- 标语逐行落定：两行各自入场，荧光笔最后划过「肌肉记忆」收尾 -->
        <h1>
          <span class="line l1">把面试，</span><br />
          <span class="line l2">练成<span class="hl">肌肉记忆</span>。</span>
        </h1>
        <p class="sub">真实追问节奏 × 证据化评分 × 可追踪成长</p>
        <ul class="feats">
          <li v-for="f in feats" :key="f.title">
            <span class="feat-icon"><el-icon :size="16"><component :is="f.icon" /></el-icon></span>
            <div><b>{{ f.title }}</b><small>{{ f.desc }}</small></div>
          </li>
        </ul>
      </div>
    </div>

    <!-- 右侧表单区 -->
    <div class="panel">
      <div class="form-box" :class="{ 'is-shake': shaking }">
        <h2>{{ tab === 'login' ? '欢迎回来' : '创建你的账号' }}</h2>
        <p class="form-sub">{{ tab === 'login' ? '登录后继续你的练习计划' : '注册即自动登录，30 秒开始第一场' }}</p>
        <el-tabs v-model="tab" stretch @tab-change="errMsg = ''">
          <el-tab-pane label="登录" name="login">
            <el-form label-position="top" @submit.prevent="doLogin">
              <el-form-item label="邮箱">
                <el-input v-model="loginForm.email" type="email" placeholder="you@example.com" size="large" />
              </el-form-item>
              <el-form-item label="密码">
                <el-input v-model="loginForm.password" type="password" show-password size="large" @keyup.enter="doLogin" />
              </el-form-item>
              <el-button type="primary" class="w-full" size="large" :loading="busy" @click="doLogin">登 录</el-button>
            </el-form>
          </el-tab-pane>
          <el-tab-pane label="注册" name="register">
            <el-form label-position="top" @submit.prevent="doRegister">
              <el-form-item label="邮箱">
                <el-input v-model="regForm.email" type="email" placeholder="you@example.com" size="large" />
              </el-form-item>
              <el-form-item label="密码（≥8 位）">
                <el-input v-model="regForm.password" type="password" show-password size="large" />
              </el-form-item>
              <el-form-item label="昵称">
                <el-input v-model="regForm.displayName" maxlength="20" placeholder="报告里怎么称呼你" size="large" />
              </el-form-item>
              <el-button type="primary" class="w-full" size="large" :loading="busy" @click="doRegister">注册并登录</el-button>
            </el-form>
          </el-tab-pane>
        </el-tabs>
        <p v-if="errMsg" class="form-err" role="alert">{{ errMsg }}</p>
        <div class="tip">管理员账号由种子数据提供，不开放注册</div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ChatDotRound, DocumentChecked, TrendCharts } from '@element-plus/icons-vue'
import heroImg from '../assets/login-hero-desk.png'
import { apiLogin, apiRegister } from '../api/http'
import { setToken, setUser, homePathFor } from '../api/session'
import { ApiError, ERROR_TEXT } from '../api/error'

const route = useRoute()
const router = useRouter()
const tab = ref('login')
const busy = ref(false)
const errMsg = ref('')
const shaking = ref(false)
const loginForm = reactive({ email: '', password: '' })
const regForm = reactive({ email: '', password: '', displayName: '' })

/* 失败反馈：内联提示 + 卡片短促抖动。抖动只抖一次（靠 remove 后再 add 重启动画）。 */
let shakeTimer = 0
function fail(msg) {
  errMsg.value = msg
  shaking.value = false
  clearTimeout(shakeTimer)
  // 下一帧再加类，保证连续两次失败也能重新触发
  requestAnimationFrame(() => {
    shaking.value = true
    shakeTimer = setTimeout(() => { shaking.value = false }, 480)
  })
}

onBeforeUnmount(() => {
  clearTimeout(shakeTimer)
})

const feats = [
  { title: '真实追问链', desc: '每道主问最多 2 层追问，还原真实面试节奏', icon: ChatDotRound },
  { title: '证据化评分', desc: '每一分都附评语与知识库引用，拒绝凭感觉打分', icon: DocumentChecked },
  { title: '成长曲线', desc: '按岗位分线记录进步，弱项一目了然', icon: TrendCharts }
]

// 插画作为 <img> 层接入，以便做 kenburns 呼吸动画；遮罩单独一层

function done(resp) {
  setToken(resp.token)
  setUser({ role: resp.role, displayName: resp.displayName })
  // 登录后一律进各自的落地页（求职者→岗位选择，管理员→管理台），
  // 不再回到被登录墙弹出的旧页面——用户拍板：登录进来先看到岗位选择
  const redirect = homePathFor(resp)
  router.push(redirect)
}

async function doLogin() {
  errMsg.value = ''
  if (!loginForm.email || !loginForm.password) return ElMessage.warning('请填写邮箱和密码')
  busy.value = true
  try {
    done(await apiLogin(loginForm))
  } catch (e) {
    if (e instanceof ApiError) {
      fail(e.status === 401 ? '邮箱或密码不对。检查一下大小写，确认是这个平台的账号再试。' : e.message)
    }
  } finally { busy.value = false }
}

async function doRegister() {
  errMsg.value = ''
  if (!regForm.email || !regForm.password || regForm.password.length < 8) {
    return ElMessage.warning('请填写邮箱和至少 8 位密码')
  }
  busy.value = true
  try {
    done(await apiRegister(regForm))
  } catch (e) {
    if (e instanceof ApiError) fail(ERROR_TEXT[e.code] || e.message)
  } finally { busy.value = false }
}
</script>

<style scoped>
/* 主渐变：一条横跨全页的横向渐变（左暗→右白），它是整页唯一的「地基」。
   左右两屏都不再自设底色——左屏的暗由 .hero-art 溶解进它，右屏的白直接取它的末端，
   所以 40% 分界处不存在任何两块背景相接的缝。
   86deg 微倾：白来得比顶部略晚，黑区下底比上底宽，避免正水平的机械感。

   黑区被拉到 30%：hero 的溶解带落在轴向 30.8%–40.3%，那一段若透出中灰，
   插画暗部与主渐变之间会立起一条灰柱（旧版正是如此）。
   现在把灰阶整体后移到 41% 之后，溶解带全程待在纯黑里，柱状断层消失；
   白色起点 56%→58%，表单卡片仍落在近白底上，右侧观感不变。
   第一层是防色带的抖动噪点：Chrome 不对渐变做 dither，这条渐变每 2~3px 才走 1 个色阶，
   人眼 Mach 效应会把每个 1 级台阶放大成一条竖带。噪点用 overlay 混合——
   该模式在纯黑/纯白处灵敏度为 0，所以黑仍是 #1C1C1B、白仍是 #fff，只在中间灰区抖动。
   噪点幅度被压到 0.495~0.505（±0.5%），只够打散量化台阶，看不出颗粒。 */
.login-wrap {
  /* B7 基础曲线：动效统一走这条减速曲线，禁用浏览器默认 ease 系列 */
  --ease-base: cubic-bezier(0.22, 1, 0.36, 1);
  min-height: 100vh; display: flex;
  background:
    /* 高光颗粒（乘算）：像素 255-δ。overlay 在纯白处灵敏度为 0，
       白色区会瞬间变成"没有颗粒"的死白——和左边有颗粒的渐变之间
       就显出一条纹理分界线。这一层负责把颗粒一直带进白区。 */
    url('../assets/grain-hi.png') 0 0 / 96px 96px repeat,
    /* 中段颗粒：中性灰 128±4 配 overlay，纯黑/纯白两端不会被改动 */
    url('../assets/grain.png') 0 0 / 96px 96px repeat,
    linear-gradient(86deg,
      #1C1C1B 0%,
      #1C1C1B 30%,
      #24241F 36%,
      #33322D 41%,
      #4E4D47 44.5%,
      #73726B 47.5%,
      #9C9B93 50%,
      #C4C3BB 52%,
      #D9D8D1 53.5%,
      #E8E7E1 54.8%,
      #F3F2ED 55.8%,
      #FAFAF6 56.8%,
      #FFFFFF 58%) 0 0 / 100% 100% no-repeat;
  background-blend-mode: multiply, overlay, normal;
}

/* ---------- 左侧品牌区（插画背景：上部实黑渐隐，下部插画） ---------- */
.hero {
  flex: 0 0 40%;
  position: relative;
  isolation: isolate;
  background: transparent; color: #fff;
  display: flex; flex-direction: column;
  padding: 44px 44px 36px;
  overflow: hidden;
}
.hero > * { position: relative; z-index: 2; }
.hero > .hero-art { position: absolute; inset: 0; z-index: 0; }

/* 插画 + 黑雾作为一组整体溶解：一条 88° 倾斜遮罩把两者一起做到 0。
   注意 88° 会让渐变轴比容器更宽（607px > hero 576px），
   所以零点必须按轴长算，不能按百分比直觉写——最后一个色标落在 97.4%，
   实际归零位置为顶部 x≈558、底部 x≈576，双双贴住 hero 右缘，
   overflow:hidden 的裁切线才不会切出一道竖直硬边。

   溶解带整体右移（实心区延到 74%），原因只有一个：台灯在这张图里是唯一光源，
   而灯泡落在遮罩轴向的 75.95% 处——旧曲线在这里只剩 0.35 不透明度，
   等于把灯连同灯光一起溶解掉，画面就失去了焦点。
   现在 74% 之前完全实心，灯泡处透明度 0.98，灯罩往右渐隐成光晕。 */
.hero-art {
  -webkit-mask-image: linear-gradient(88deg,
      #000 0%, #000 74%,
      rgba(0, 0, 0, 0.93) 81%,
      rgba(0, 0, 0, 0.70) 87%,
      rgba(0, 0, 0, 0.42) 91.5%,
      rgba(0, 0, 0, 0.20) 94.5%,
      rgba(0, 0, 0, 0.07) 96.5%,
      transparent 97.4%);
  mask-image: linear-gradient(88deg,
      #000 0%, #000 74%,
      rgba(0, 0, 0, 0.93) 81%,
      rgba(0, 0, 0, 0.70) 87%,
      rgba(0, 0, 0, 0.42) 91.5%,
      rgba(0, 0, 0, 0.20) 94.5%,
      rgba(0, 0, 0, 0.07) 96.5%,
      transparent 97.4%);
}

/* 插画层：一次性淡入。
   原 Ken Burns 无限循环属「无理由循环动画」——landing-page-design B7 与
   unslop 动效纪律均禁止，已移除；改为静态呈现 + 一次性入场 */
.hero-img {
  position: absolute; inset: 0;
  width: 100%; height: 100%;
  object-fit: cover; object-position: center bottom;
  opacity: 0;
  animation: art-in 0.9s var(--ease-base) both;
}
@keyframes art-in {
  from { opacity: 0; transform: scale(1.04); }
  to   { opacity: 1; transform: scale(1); }
}

/* 遮罩层：双层黑雾——
   ① 垂直向：上半部压暗保护文字区，下半大幅减淡让静物明亮；
   ② 水平向：左侧黑雾向右消退，与插画自带暗部同系，形成「从黑雾中浮现」。
   右上角开一处透光窗：台灯是这张图里唯一的光源，压死了画面就失去主光源。
   灯泡在容器内约 x=438 y=234（76% / 26%），窗口开在这里。 */
.hero-veil {
  position: absolute; inset: 0;
  background:
    radial-gradient(22% 17% at 76% 26%,
      rgba(24, 23, 21, 0) 0%,
      rgba(24, 23, 21, 0.08) 50%,
      rgba(24, 23, 21, 0.72) 100%),
    linear-gradient(180deg,
      rgba(24, 23, 21, 0.80) 0%,
      rgba(24, 23, 21, 0.74) 26%,
      rgba(24, 23, 21, 0.42) 42%,
      rgba(24, 23, 21, 0.08) 58%,
      rgba(24, 23, 21, 0) 66%),
    linear-gradient(90deg,
      rgba(24, 23, 21, 0.76) 0%,
      rgba(24, 23, 21, 0.40) 24%,
      rgba(24, 23, 21, 0.14) 44%,
      rgba(24, 23, 21, 0) 62%);
}

/* 台灯落光：从右上角斜切下来的暖光楔，一次性扫过纸面。
   这是"面试回合"的开始动作——灯亮了 = 开始练习。
   光心对准灯泡在容器内的位置（76% / 26%，原图像素 576×296）。
   它挂在 .hero 层而非 .hero-art 层：插画可以被溶解，光不能。
   mix-blend-mode 需要父级形成层叠上下文，.hero 用 isolation:isolate 兜住，
   这样 screen 只与插画混合，不会穿到右侧白底上把整个右屏染色。 */
.hero > .hero-lamp {
  position: absolute;
  inset: 0;
  z-index: 1;
  background: radial-gradient(85% 66% at 76% 26%,
    rgba(255, 224, 120, 0.30) 0%,
    rgba(255, 212, 88, 0.16) 20%,
    rgba(255, 200, 60, 0.04) 42%,
    transparent 62%);
  opacity: 0;
  animation: lamp-on 1.1s var(--ease-base) 0.25s both;
  mix-blend-mode: screen;
}
@keyframes lamp-on {
  from { opacity: 0; transform: scale(0.82); transform-origin: 76% 26%; }
  to   { opacity: 1; transform: scale(1); }
}

/* 纸面手写批注：签名细节——用与全站荧光笔同源的黄，
   画成三条手写下划线，随追问逐条落下。
   位置按渲染实测标定（原图 768×1152，cover 缩放 0.78125、水平偏移 −12px）：
   纸面落在容器 x121–363、y523–624，其上 6 行手写文字分别位于
   y542–550 / 560–570 / 577–588 / 597–610 / 613–627 / 630–640。
   三条线各挑第 2、4、6 行下沿（y574 / 614 / 642）压住，
   viewBox 与显示区 1:1（242×88），线不会因缩放变形；
   vector-effect 锁死线宽，横向铺满一行，与全站标题的荧光笔同源同宽。 */
.hero > .hero-marks {
  position: absolute;
  left: 21%; top: 62.9%;
  width: 42%; height: 9.8%;
  z-index: 1;
  overflow: visible;
}
.hero-marks .mk {
  fill: none;
  stroke: #FFE900;
  stroke-width: 2.4;
  stroke-linecap: round;
  opacity: 0.92;
  vector-effect: non-scaling-stroke;
  stroke-dasharray: 320;
  stroke-dashoffset: 320;
  animation: mk-draw 0.7s var(--ease-base) both;
}
.hero-marks .mk-1 { animation-delay: 1.05s; }
.hero-marks .mk-2 { animation-delay: 1.25s; }
.hero-marks .mk-3 { animation-delay: 1.45s; }
@keyframes mk-draw {
  from { stroke-dashoffset: 240; }
  to   { stroke-dashoffset: 0; }
}

/* 文字区（落在实黑上，无需投影） + 入场编排
   时间线：插画淡入 → 台灯亮起(0.25s) → 黄块 logo 滑入(0.05s) → 标语逐行落定(0.15/0.27s)
   → 荧光笔划线(0.6s) → 副标(0.4s) → 三特性(0.55/0.67/0.79s) → 纸面批注(1.05s起)
   → 表单(0.5s起) */
.hero-brand { display: flex; align-items: center; gap: 10px; font-size: 14px; color: #f0f0ea; animation: riseIn 0.5s var(--ease-base) 0.05s both; }
.brand-mark {
  width: 34px; height: 34px; border-radius: 9px;
  background: #FFE900; color: #1C1C1B;
  font-size: 16px; font-weight: 900;
  display: flex; align-items: center; justify-content: center;
  animation: mark-in 0.4s var(--ease-base) 0.05s both;
}
@keyframes mark-in { from { opacity: 0; transform: translateX(-14px) scale(0.9); } }
/* 锁定组合：单字母方块 + 字标 + 发丝线 + 全称（黑底上副标不能再压暗到 #9a9a94 那种程度） */
.hero-brand .brand-name { font-weight: 900; letter-spacing: -0.01em; }
.hero-brand .brand-full {
  padding-left: 12px;
  border-left: 1px solid rgba(255, 255, 255, 0.18);
  font-size: 13px; font-weight: 400; letter-spacing: 0.02em;
  color: #a8a8a0;
}
.hero-body { flex: 1; display: flex; flex-direction: column; justify-content: flex-start; padding-top: 14px; }
.hero-body h1 { font-size: 36px; line-height: 1.4; margin: 0 0 14px; font-weight: 800; }
@keyframes riseIn { from { opacity: 0; transform: translateY(14px); } to { opacity: 1; transform: translateY(0); } }
/* 标语逐行落定 */
.hero-body h1 .line { display: inline-block; animation: riseIn 0.5s var(--ease-base) both; }
.hero-body h1 .l1 { animation-delay: 0.15s; }
.hero-body h1 .l2 { animation-delay: 0.27s; }
/* 荧光笔收尾：黄条从左往右划过「肌肉记忆」，锚定在字脚下不盖字。
   B7 只准动 transform/opacity——background-size 版改为 ::after 覆层 scaleX */
.hl {
  position: relative;
  padding: 0 4px;
}
.hl::after {
  content: '';
  position: absolute; left: 0; right: 0; bottom: 0.06em;
  height: 0.3em;
  background: #FFE900;
  z-index: -1;
  transform: scaleX(0);
  transform-origin: left;
  animation: hl-wipe 0.5s var(--ease-base) 0.6s both;
}
@keyframes hl-wipe { from { transform: scaleX(0); } to { transform: scaleX(1); } }
.sub { color: #d8d8d2; font-size: 13px; margin: 0 0 32px; letter-spacing: 0.5px; animation: riseIn 0.5s var(--ease-base) 0.4s both; }
.feats { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 16px; }
.feats li { display: flex; gap: 16px; align-items: flex-start; }
.feats li:nth-child(1) { animation: riseIn 0.5s var(--ease-base) 0.55s both; }
.feats li:nth-child(2) { animation: riseIn 0.5s var(--ease-base) 0.67s both; }
.feats li:nth-child(3) { animation: riseIn 0.5s var(--ease-base) 0.79s both; }
.feat-icon {
  width: 34px; height: 34px; border-radius: 9px; flex-shrink: 0;
  background: #FFE900; color: #1C1C1B;
  display: flex; align-items: center; justify-content: center;
}
.feats b { display: block; font-size: 15px; font-weight: 600; margin-bottom: 3px; }
.feats small { color: #d8d8d2; font-size: 12px; }

/* ---------- 右侧表单区（白） ---------- */
/* 右屏不自设白底：白直接来自主渐变末端，两屏共用一条渐变 */
.panel { flex: 1; position: relative; display: flex; align-items: center; justify-content: center; background: transparent; overflow: hidden; }
.form-box { width: 380px; padding: 32px 0; position: relative; z-index: 1; }
.form-box h2 { margin: 0 0 6px; font-size: 26px; color: #1C1C1B; }
.form-box h2::before {
  content: '';
  display: block; width: 30px; height: 5px;
  background: #FFE900; border-radius: 3px;
  margin-bottom: 14px;
}

/* 右屏补上与左屏同源的入场编排：左屏 0–1.1s，右屏 0.5–1.1s，收成一个连续动作。
   只编排四个外层块——字段跟着 tabs 一起进场，切 Tab 时不会重播。 */
.form-box h2,
.form-box .form-sub,
.form-box .el-tabs,
.form-box .tip {
  animation: riseIn 0.5s var(--ease-base) both;
}
.form-box h2 { animation-delay: 0.5s; }
.form-box .form-sub { animation-delay: 0.58s; }
.form-box .el-tabs { animation-delay: 0.66s; }
.form-box .tip { animation-delay: 0.95s; }

/* 系统开启「减少动态效果」时全部静止，内容直接可见。
   B7：位移动效退化为纯透明度变化；荧光笔覆层必须直接落到划完状态 */
@media (prefers-reduced-motion: reduce) {
  .hero-brand, .brand-mark, .hero-body h1 .line, .hl, .sub, .feats li,
  .form-box h2, .form-box .form-sub, .form-box .el-tabs, .form-box .tip {
    animation: none !important;
  }
  .hl::after { animation: none !important; transform: scaleX(1); }
  /* 新增的台灯落光与纸面批注：关掉动画后直接呈现最终态 */
  .hero-lamp { animation: none !important; opacity: 1; transform: none; }
  .hero-marks .mk { animation: none !important; stroke-dashoffset: 0; }
}

/* 按压反馈：一点回弹，让按钮像有厚度 */
.form-box .el-button {
  transition: transform 0.16s var(--ease-base),
              box-shadow 0.2s ease, background-color 0.2s ease;
}
.form-box .el-button:not(.is-loading):active { transform: translateY(1px) scale(0.986); }

/* 失败反馈：卡片短促横抖一次（480ms 后由 JS 摘掉类） */
@keyframes shakeX {
  0%, 100% { transform: translateX(0); }
  15% { transform: translateX(-7px); }
  32% { transform: translateX(5px); }
  50% { transform: translateX(-3px); }
  68% { transform: translateX(2px); }
  85% { transform: translateX(-1px); }
}
.form-box.is-shake { animation: shakeX 0.46s cubic-bezier(0.36, 0.07, 0.19, 0.97); }

/* 内联错误：安静的消息块——黄色只留给主操作按钮，这里用黑条 + 暖灰底 */
.form-err {
  margin: 16px 0 0; padding: 9px 12px;
  font-size: 13px; line-height: 1.55; color: #1C1C1B;
  background: #F4F3EE;
  border-left: 3px solid #1C1C1B; border-radius: 4px;
  animation: errIn 0.28s var(--ease-base) both;
}
@keyframes errIn {
  from { opacity: 0; transform: translateY(-5px); }
  to { opacity: 1; transform: none; }
}
@media (prefers-reduced-motion: reduce) {
  .form-box h2, .form-box .form-sub, .form-box .el-tabs, .form-box .tip,
  .form-box.is-shake, .form-err { animation: none; }
}
.form-sub { color: #909399; font-size: 14px; margin: 0 0 28px; }
.w-full { width: 100%; margin-top: 4px; }
.tip { font-size: 12px; color: #6B6B66; margin-top: 18px; text-align: center; }

/* 右侧简约装饰：黄边几何小件，低存在感 */
/* 右上角装饰环已移除：它是无信息量的 filler，且会跨到左屏边缘。
   unslop 纪律「Decorative filler goes」——去掉后画面更安静。
   右侧的层次改由表单区自身的排版与留白承担。 */
@media (prefers-reduced-motion: reduce) {
  .form-box h2, .form-box .form-sub, .form-box .el-tabs, .form-box .tip,
  .form-box.is-shake, .form-err { animation: none; }
}

/* 900–1024px 左屏内容宽只剩 ~300px，锁标收窄：保留 [M] MOCK，全称让位 */
@media (max-width: 1024px) {
  .hero-brand .brand-full { display: none; }
}

@media (max-width: 900px) {
  .hero { display: none; }
  .login-wrap { background: #1C1C1B; }
  .panel { background: transparent; }
  .form-box { background: #fff; border-radius: 16px; padding: 32px 28px; border-top: 5px solid #FFE900; }
}</style>
