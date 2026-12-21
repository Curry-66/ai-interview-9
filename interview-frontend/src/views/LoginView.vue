<template>
  <div class="login-wrap">
    <!-- 左侧品牌叙事区：写实静物（桌面上的复盘纸、钢笔、咖啡，纸面一道黄荧光笔痕） + 仅标题 -->
    <div class="hero">
      <div class="hero-art" aria-hidden="true">
        <img class="hero-img" :src="heroImg" alt="" />
      </div>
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
      </div>
    </div>

    <!-- 右侧表单区 -->
    <div class="panel">
      <div class="form-box" :class="{ 'is-shake': shaking }">
        <h2>{{ tab === 'login' ? '登录 MOCK' : '注册 MOCK' }}</h2>
        <p class="form-sub">{{ tab === 'login' ? '继续你的下一场模拟面试' : '注册即登录，直接开始第一场' }}</p>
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
import heroImg from '../assets/login-hero-photo.jpg'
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
   左右两屏都不再自设底色——左屏的暗由渐变承载，右屏的白直接取它的末端，
   所以 40% 分界处不存在任何两块背景相接的缝。
   86deg 微倾：白来得比顶部略晚，黑区下底比上底宽，避免正水平的机械感。

   灰阶起点比上一版整体左移 5%（黑区 0–25%，灰阶 31%–53%，白区 53% 起）：
   上一版灰阶从 41% 才起步，视觉上过渡带压在页面右半边，和左屏桌面末尾脱节；
   现在中灰段落在 42%–47%，正好接住左屏静物的溶解带（桌面末尾），
   看起来是从桌子尽头一路亮到表单白底；表单左缘在 56% 之后，仍落在纯白上。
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
      #1C1C1B 25%,
      #24241F 31%,
      #33322D 36%,
      #4E4D47 39.5%,
      #73726B 42.5%,
      #9C9B93 45%,
      #C4C3BB 47%,
      #D9D8D1 48.5%,
      #E8E7E1 49.8%,
      #F3F2ED 50.8%,
      #FAFAF6 51.8%,
      #FFFFFF 53%) 0 0 / 100% 100% no-repeat;
  background-blend-mode: multiply, overlay, normal;
}

/* ---------- 左侧品牌区（写实静物：深色桌面上的复盘纸、钢笔与咖啡） ---------- */
.hero {
  flex: 0 0 40%;
  position: relative;
  background: transparent; color: #fff;
  display: flex; flex-direction: column;
  padding: 44px 44px 36px;
  overflow: hidden;
}
.hero > * { position: relative; z-index: 2; }
.hero > .hero-art { position: absolute; inset: 0; z-index: 0; }

/* 静物右侧溶进主渐变。
   之前用 88° 斜向短遮罩（74%→94.2% 归零），在 1024~1280 窗口下 hero 只有
   410~512px 宽，溶解带被压到 40~60px：暖色桌面/纸面在二十来像素内退成中性灰，
   加上 88° 的零点在底部逼近甚至越过 576 右缘被 overflow:hidden 硬切，
   看上去就是一根竖线。
   现在改成横向长溶解，且终点从 98% 左移到 94%（纯实心到 38%，94% 归零，
   91% 处仅剩 0.04），溶解带整体往左收：桌面末尾（约 60%–70%）开始明显变淡，
   到 94% 已完全交给主渐变；背景灰阶也同步左移 5%，两者同一段接上，
   看起来是从桌子尽头渐变出去的，而不是拖到左屏最右边才化开。 */
.hero-art {
  -webkit-mask-image: linear-gradient(to right,
      #000 0%, #000 38%,
      rgba(0, 0, 0, 0.94) 45%,
      rgba(0, 0, 0, 0.84) 52%,
      rgba(0, 0, 0, 0.70) 59%,
      rgba(0, 0, 0, 0.54) 66%,
      rgba(0, 0, 0, 0.37) 73%,
      rgba(0, 0, 0, 0.22) 80%,
      rgba(0, 0, 0, 0.11) 86%,
      rgba(0, 0, 0, 0.04) 91%,
      transparent 94%);
  mask-image: linear-gradient(to right,
      #000 0%, #000 38%,
      rgba(0, 0, 0, 0.94) 45%,
      rgba(0, 0, 0, 0.84) 52%,
      rgba(0, 0, 0, 0.70) 59%,
      rgba(0, 0, 0, 0.54) 66%,
      rgba(0, 0, 0, 0.37) 73%,
      rgba(0, 0, 0, 0.22) 80%,
      rgba(0, 0, 0, 0.11) 86%,
      rgba(0, 0, 0, 0.04) 91%,
      transparent 94%);
}

/* 静物层：一次性淡入，无循环动画；裁切锚在底部，保证纸/杯/笔不被切 */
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

/* 品牌锁定：单字母黄块 + 字标 + 发丝线 + 全称 */
.hero-brand { display: flex; align-items: center; gap: 10px; font-size: 14px; color: #f0f0ea; animation: riseIn 0.5s var(--ease-base) 0.05s both; }
.brand-mark {
  width: 34px; height: 34px; border-radius: 9px;
  background: #FFE900; color: #1C1C1B;
  font-size: 16px; font-weight: 700;
  display: flex; align-items: center; justify-content: center;
  animation: mark-in 0.4s var(--ease-base) 0.05s both;
}
@keyframes mark-in { from { opacity: 0; transform: translateX(-14px) scale(0.9); } }
.hero-brand .brand-name { font-weight: 700; letter-spacing: -0.01em; }
.hero-brand .brand-full {
  padding-left: 12px;
  border-left: 1px solid rgba(255, 255, 255, 0.18);
  font-size: 13px; font-weight: 400; letter-spacing: 0.02em;
  color: #a8a8a0;
}

/* 文字压在图的上半部黑区（镜头里桌面以上本就是深墨背景），下面整片留给静物 */
.hero-body { flex: 1; display: flex; flex-direction: column; justify-content: flex-start; padding-top: 30px; }
.hero-body h1 { font-size: 36px; line-height: 1.4; margin: 0; font-weight: 700; }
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

/* ---------- 右侧表单区（白） ---------- */
/* 右屏不自设白底：白直接来自主渐变末端，两屏共用一条渐变 */
.panel { flex: 1; position: relative; display: flex; align-items: center; justify-content: center; background: transparent; overflow: hidden; }
.form-box { width: 380px; padding: 32px 0; position: relative; z-index: 1; }
.form-box h2 { margin: 0 0 6px; font-size: 24px; line-height: 32px; font-weight: 600; color: #1C1C1B; }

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
  .hero-img, .hero-brand, .brand-mark, .hero-body h1 .line, .hl,
  .form-box h2, .form-box .form-sub, .form-box .el-tabs, .form-box .tip {
    animation: none !important;
  }
  .hero-img { opacity: 1; transform: none; }
  .hl::after { animation: none !important; transform: scaleX(1); }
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
.form-sub { color: #6B6B66; font-size: 14px; line-height: 1.6; margin: 0 0 24px; }
.w-full { width: 100%; margin-top: 4px; }
.tip { font-size: 12px; color: #6B6B66; margin-top: 18px; text-align: center; }

/* 中等宽度：收紧左屏留白与字号，让标题不压到桌面主体 */
@media (max-width: 1120px) {
  .hero { padding: 36px 32px 28px; }
  .hero-body h1 { font-size: 32px; }
  .hero-body { padding-top: 22px; }
}

/* 900–1024px 左屏内容宽只剩 ~300px，锁标收窄：保留 [M] MOCK，全称让位 */
@media (max-width: 1024px) {
  .hero-brand .brand-full { display: none; }
}

@media (max-width: 900px) {
  .hero { display: none; }
  .login-wrap { background: #1C1C1B; }
  .panel { background: transparent; }
  .form-box { width: calc(100vw - 32px); max-width: 400px; background: #fff; border-radius: 16px; padding: 30px 24px; border: 1px solid rgba(28, 28, 27, 0.08); }
}</style>
