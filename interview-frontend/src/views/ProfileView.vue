<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">个人资料</span></h2>
      </div>
    </div>

    <div class="grid">
      <!-- 身份卡：全页唯一的黑底块，视觉主角 -->
      <section class="id-card">
        <span class="id-mark">{{ avatarChar }}</span>
        <h3 class="id-name">{{ form.displayName?.trim() || me?.displayName || '—' }}</h3>
        <p class="id-mail">{{ me?.email || '—' }}</p>
        <dl class="id-meta">
          <div class="meta-row">
            <dt>加入时间</dt>
            <dd>{{ me?.createdAt || '—' }}</dd>
          </div>
          <div class="meta-row">
            <dt>上次登录</dt>
            <dd>{{ me?.lastLoginAt || '这次是首次登录' }}</dd>
          </div>
          <div class="meta-row">
            <dt>账号角色</dt>
            <dd><span class="role-chip">{{ roleText }}</span></dd>
          </div>
        </dl>
      </section>

      <div class="panels">
        <!-- 显示名称 -->
        <section class="panel-card">
          <h3 class="card-title">显示名称</h3>
          <p class="card-hint">侧边栏、面试页与报告里都用这个名字。</p>
          <div class="field">
            <el-input
              id="displayName"
              v-model="form.displayName"
              aria-label="显示名称"
              maxlength="20"
              show-word-limit
              placeholder="比如：杜彬"
              @keyup.enter="saveName"
            />
          </div>
          <p v-if="nameErr" class="field-err" role="alert">{{ nameErr }}</p>
          <div class="card-foot">
            <el-button
              type="primary"
              :loading="saving"
              :disabled="!nameDirty"
              @click="saveName"
            >保存名称</el-button>
            <span v-if="nameSaved && !nameDirty" class="saved-tick">已保存</span>
          </div>
        </section>

        <!-- 登录密码 -->
        <section class="panel-card">
          <h3 class="card-title">登录密码</h3>
          <p class="card-hint">改完密码后，所有设备上的登录都会失效，需要重新登录。</p>
          <el-form
            ref="pwdRef"
            :model="pwd"
            :rules="pwdRules"
            label-position="top"
            @submit.prevent
          >
            <el-form-item label="当前密码" prop="currentPassword">
              <el-input v-model="pwd.currentPassword" type="password" show-password autocomplete="current-password" />
            </el-form-item>
            <el-form-item label="新密码" prop="newPassword">
              <el-input v-model="pwd.newPassword" type="password" show-password autocomplete="new-password" />
            </el-form-item>
            <el-form-item label="再输一次新密码" prop="confirm">
              <el-input v-model="pwd.confirm" type="password" show-password autocomplete="new-password" @keyup.enter="savePassword" />
            </el-form-item>
          </el-form>
          <p v-if="pwdErr" class="field-err" role="alert">{{ pwdErr }}</p>
          <div class="card-foot">
            <el-button
              type="primary"
              plain
              :loading="changing"
              :disabled="!pwdReady"
              @click="savePassword"
            >更新密码</el-button>
          </div>
        </section>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { apiMe, apiUpdateProfile, apiChangePassword } from '../api/http'
import { clearSession, patchUser } from '../api/session'

const router = useRouter()

const me = ref(null)
const form = reactive({ displayName: '' })
const saving = ref(false)
const nameErr = ref('')
const nameSaved = ref(false)

const pwdRef = ref(null)
const pwd = reactive({ currentPassword: '', newPassword: '', confirm: '' })
const changing = ref(false)
const pwdErr = ref('')

const avatarChar = computed(() => (form.displayName?.trim() || me.value?.displayName || '?').slice(0, 1).toUpperCase())
const roleText = computed(() => (me.value?.role === 'ADMIN' ? '管理员' : '练习者'))

/** 与已保存的名字一致就没什么可存的 */
const nameDirty = computed(() => {
  const next = form.displayName.trim()
  return next.length > 0 && next !== (me.value?.displayName || '')
})

const pwdReady = computed(
  () => !!(pwd.currentPassword && pwd.newPassword && pwd.confirm)
)

const pwdRules = {
  currentPassword: [{ required: true, message: '请输入当前密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '新密码不能空着', trigger: 'blur' },
    { min: 8, max: 64, message: '新密码 8–64 位', trigger: 'blur' },
    {
      validator: (_r, v, cb) => {
        if (v && pwd.currentPassword && v === pwd.currentPassword) cb(new Error('新密码和当前密码一样，换一个'))
        else cb()
      },
      trigger: 'blur'
    }
  ],
  confirm: [
    { required: true, message: '再把新密码输一次', trigger: 'blur' },
    {
      validator: (_r, v, cb) => (v && v !== pwd.newPassword ? cb(new Error('两次输入的新密码不一样')) : cb()),
      trigger: 'blur'
    }
  ]
}

onMounted(async () => {
  try {
    const r = await apiMe()
    me.value = r
    form.displayName = r.displayName || ''
    // 顺手把 sessionStorage 里的用户信息校准一次（后台改过名也能同步）
    patchUser({ userId: r.userId, email: r.email, displayName: r.displayName, role: r.role })
  } catch (e) {
    ElMessage.error(e?.message || '资料没加载出来，刷新再试')
  }
})

async function saveName() {
  const next = form.displayName.trim()
  if (!next) {
    nameErr.value = '显示名称不能空着'
    return
  }
  nameErr.value = ''
  saving.value = true
  try {
    const r = await apiUpdateProfile({ displayName: next })
    me.value = r
    form.displayName = r.displayName
    patchUser({ displayName: r.displayName })
    nameSaved.value = true
    ElMessage.success('已保存')
  } catch (e) {
    nameErr.value = e?.message || '没存上，稍后再试'
  } finally {
    saving.value = false
  }
}

async function savePassword() {
  pwdErr.value = ''
  const ok = await pwdRef.value?.validate().catch(() => false)
  if (!ok) return
  changing.value = true
  try {
    await apiChangePassword({ currentPassword: pwd.currentPassword, newPassword: pwd.newPassword })
    clearSession()
    ElMessage.success('密码已更新，用新密码重新登录')
    router.push('/login')
  } catch (e) {
    pwdErr.value = e?.message || '没改成，稍后再试'
    changing.value = false
  }
}
</script>

<style scoped>
.lede { margin: 6px 0 0; font-size: 13px; line-height: 1.6; color: var(--scoot-ink-body); }

.grid {
  display: grid;
  grid-template-columns: 296px minmax(0, 1fr);
  gap: 20px;
  align-items: start;   /* 黑卡按内容高：拉满是 580px 的黑色空腔，比留白更难看 */
}

/* ---------- 身份卡：黑底 + 黄色字母，全页唯一的重音 ---------- */
.id-card {
  padding: 24px 22px 20px;
  background: var(--scoot-black);
  border-radius: 14px;
  color: #fff;
}
.id-mark {
  width: 68px; height: 68px;
  display: flex; align-items: center; justify-content: center;
  background: var(--scoot-yellow); color: var(--scoot-black);
  border-radius: 18px;
  font-size: 30px; font-weight: 900; line-height: 1;
  letter-spacing: -0.02em;
}
.id-name {
  margin: 16px 0 4px;
  font-size: 18px; font-weight: 700;
  color: #fff;
  overflow-wrap: anywhere;
}
.id-mail {
  margin: 0;
  font-size: 12px; line-height: 1.5;
  color: var(--scoot-ink-faint);
  overflow-wrap: anywhere;
}
.id-meta {
  margin: 20px 0 0; padding-top: 16px;
  border-top: 1px solid var(--scoot-track);
  display: flex; flex-direction: column; gap: 11px;
}
.meta-row { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; }
.meta-row dt { font-size: 12px; color: var(--scoot-ink-muted); flex-shrink: 0; }
.meta-row dd { margin: 0; font-size: 12px; color: #e8e8e2; text-align: right; font-variant-numeric: tabular-nums; }
.role-chip {
  display: inline-block; padding: 1px 8px; border-radius: 999px;
  background: var(--scoot-yellow); color: var(--scoot-black);
  font-size: 11px; font-weight: 600;
}

/* ---------- 右侧表单区 ---------- */
.panels { display: flex; flex-direction: column; gap: 16px; min-width: 0; }
.panel-card {
  padding: 20px 22px 18px;
  background: #fff;
  border: 1px solid #ececeb;
  border-radius: 12px;
}
.card-title { margin: 0 0 5px; font-size: 15px; font-weight: 600; color: var(--scoot-black); }
.card-hint { margin: 0 0 16px; font-size: 13px; line-height: 1.6; color: var(--scoot-ink-body); }

.field { max-width: 420px; }

.card-foot { margin-top: 16px; display: flex; align-items: center; gap: 12px; }
.saved-tick { font-size: 13px; color: var(--scoot-ink-strong); }

.field-err {
  margin: 12px 0 0; padding: 8px 11px;
  font-size: 13px; line-height: 1.55; color: var(--scoot-black);
  background: var(--scoot-surface-hover); border-left: 3px solid var(--scoot-black); border-radius: 4px;
}

:deep(.el-form-item) { margin-bottom: 16px; max-width: 420px; }
:deep(.el-form-item__label) { font-size: 13px; color: var(--scoot-ink-strong); padding-bottom: 6px; }

@media (max-width: 900px) {
  .grid { grid-template-columns: 1fr; }
  .id-card { display: grid; grid-template-columns: auto 1fr; column-gap: 16px; align-items: center; }
  .id-mark { grid-row: span 2; }
  .id-name { margin: 0 0 3px; }
  .id-meta { grid-column: 1 / -1; margin-top: 16px; }
}
</style>
