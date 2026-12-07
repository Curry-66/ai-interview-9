/**
 * 一键生产构建：前端 build → 拷贝 dist 到后端 static → 打后端 jar
 * 运行：node scripts/deploy.mjs
 * 产物：interview-backend/target/interview-backend-0.1.0.jar（单 jar 含前端）
 * 启动：java -jar interview-backend/target/interview-backend-0.1.0.jar（建议配 DEEPSEEK_API_KEY 环境变量）
 */
import { execSync } from 'node:child_process'
import { existsSync, rmSync, cpSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = dirname(dirname(fileURLToPath(import.meta.url)))
const fe = join(root, 'interview-frontend')
const be = join(root, 'interview-backend')
const dist = join(fe, 'dist')
const staticDir = join(be, 'src', 'main', 'resources', 'static')

const run = (cmd, cwd) => {
  console.log(`\n$ ${cmd}  (cwd: ${cwd})`)
  execSync(cmd, { cwd, stdio: 'inherit' })
}

console.log('== [1/3] 前端构建 ==')
run('npm run build', fe)

console.log('== [2/3] 拷贝 dist → backend static ==')
if (existsSync(staticDir)) rmSync(staticDir, { recursive: true, force: true })
if (!existsSync(dist)) throw new Error('前端 dist 不存在，构建失败？')
cpSync(dist, staticDir, { recursive: true })
console.log('copied:', staticDir)

console.log('== [3/3] 后端打包 ==')
run('mvn -q package -DskipTests', be)

console.log('\n✅ 构建完成：interview-backend/target/interview-backend-0.1.0.jar')
console.log('   启动：java -jar interview-backend/target/interview-backend-0.1.0.jar')
console.log('   访问：http://127.0.0.1:8081  （单进程含前端+API）')
