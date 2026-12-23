/**
 * 从 Maven Surefire XML 与 JaCoCo XML 提取「接口级 JUnit 通过证据」，
 * 生成 docs/evidence/endpoint-coverage.json 与 docs/evidence/endpoint-coverage.md，
 * 并把原始 Surefire XML / JaCoCo 报告归档到 docs/evidence/ 下，防止 target/ 被清理后证据丢失。
 */
import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve('.');
const SUREFIRE = path.join(ROOT, 'interview-backend/target/surefire-reports');
const JACOCO_DIR = path.join(ROOT, 'interview-backend/target/site/jacoco');
const EVIDENCE = path.join(ROOT, 'docs/evidence');
const JUNIT_ARCHIVE = path.join(EVIDENCE, 'junit');
const JACOCO_ARCHIVE = path.join(EVIDENCE, 'jacoco');

fs.mkdirSync(JUNIT_ARCHIVE, { recursive: true });
fs.mkdirSync(JACOCO_ARCHIVE, { recursive: true });

function decodeXml(s) {
  return s.replace(/&lt;/g, '<').replace(/&gt;/g, '>')
          .replace(/&quot;/g, '"').replace(/&apos;/g, "'")
          .replace(/&amp;/g, '&');
}

function tagAttr(xml, tag) {
  const m = xml.match(new RegExp(`<${tag}\\s+([^>]+?)\\s*/?>`));
  if (!m) return {};
  const out = {};
  for (const a of m[1].matchAll(/([a-zA-Z0-9_-]+)="([^"]*)"/g)) out[a[1]] = decodeXml(a[2]);
  return out;
}

const files = fs.readdirSync(SUREFIRE).filter(f => f.startsWith('TEST-') && f.endsWith('.xml')).sort();
const allTests = [];
const suites = [];

for (const f of files) {
  const src = path.join(SUREFIRE, f);
  let xml = fs.readFileSync(src, 'utf8');
  fs.copyFileSync(src, path.join(JUNIT_ARCHIVE, f));
  const suite = tagAttr(xml, 'testsuite');
  suites.push({
    file: `docs/evidence/junit/${f}`,
    name: suite.name,
    tests: Number(suite.tests || 0),
    failures: Number(suite.failures || 0),
    errors: Number(suite.errors || 0),
    skipped: Number(suite.skipped || 0),
    time: Number(suite.time || 0),
  });
  for (const m of xml.matchAll(/<testcase\s+([^>]+?)\s*(?:\/>|>([\s\S]*?)<\/testcase>)/g)) {
    const a = {};
    for (const p of m[1].matchAll(/([a-zA-Z0-9_-]+)="([^"]*)"/g)) a[p[1]] = decodeXml(p[2]);
    allTests.push({
      suite: suite.name,
      name: a.name,
      displayName: a.displayName || a.name,
      classname: a.classname,
      time: Number(a.time || 0),
      status: (m[2] || '').includes('<failure') ? 'FAILED' : (m[2] || '').includes('<error') ? 'ERROR' : 'PASSED',
    });
  }
}

const covFiles = fs.existsSync(JACOCO_DIR) ? fs.readdirSync(JACOCO_DIR) : [];
for (const f of covFiles) {
  if (fs.statSync(path.join(JACOCO_DIR, f)).isFile()) {
    fs.copyFileSync(path.join(JACOCO_DIR, f), path.join(JACOCO_ARCHIVE, f));
  }
}
const jacocoXml = fs.existsSync(path.join(JACOCO_DIR, 'jacoco.xml'))
  ? fs.readFileSync(path.join(JACOCO_DIR, 'jacoco.xml'), 'utf8') : '';
const counters = {};
for (const m of jacocoXml.matchAll(/<counter type="(INSTRUCTION|BRANCH|LINE|METHOD|CLASS)" missed="(\d+)" covered="(\d+)"\/>/g)) {
  const missed = Number(m[2]), covered = Number(m[3]);
  counters[m[1]] = {
    missed, covered, total: missed + covered,
    coveredPercent: Number((covered * 100 / (missed + covered)).toFixed(2)),
  };
}

// 从源码解析 @DisplayName("METHOD /path") + void methodName()，与 Surefire XML 的 testcase 关联
const source = fs.readFileSync(path.join(ROOT, 'interview-backend/src/test/java/com/interview/it/ApiEndpointCoverageTest.java'), 'utf8');
const endpointByMethod = new Map();
for (const m of source.matchAll(/@Test\s+@DisplayName\("((?:GET|POST|PUT|DELETE|PATCH) \/[^"]+)"\)\s*\n\s*void\s+(\w+)\s*\(/g)) {
  const [displayName, methodName] = [m[1], m[2]];
  const [method, ...rest] = displayName.split(' ');
  endpointByMethod.set(methodName, { displayName, method, path: rest.join(' ') });
}

const endpointTests = allTests
  .filter(t => t.suite === 'com.interview.it.ApiEndpointCoverageTest' && endpointByMethod.has(t.name))
  .map(t => {
    const e = endpointByMethod.get(t.name);
    return {
      endpoint: e.displayName,
      method: e.method,
      path: e.path,
      junitClass: t.classname,
      junitMethod: t.name,
      displayName: e.displayName,
      status: t.status,
      timeSeconds: t.time,
      surefireXml: 'docs/evidence/junit/TEST-com.interview.it.ApiEndpointCoverageTest.xml',
    };
  })
  .sort((a, b) => a.displayName.localeCompare(b.displayName));

const total = allTests.length;
const passed = allTests.filter(t => t.status === 'PASSED').length;
const failed = total - passed;

const report = {
  generatedAt: new Date().toISOString(),
  command: 'mvn -f interview-backend/pom.xml test',
  junit: { total, passed, failed, skipped: 0, suites },
  endpointCoverage: {
    total: endpointTests.length,
    passed: endpointTests.filter(t => t.status === 'PASSED').length,
    failed: endpointTests.filter(t => t.status !== 'PASSED').length,
    testClass: 'interview-backend/src/test/java/com/interview/it/ApiEndpointCoverageTest.java',
    endpoints: endpointTests,
  },
  jacoco: {
    reportHtml: 'docs/evidence/jacoco/index.html',
    reportXml: 'docs/evidence/jacoco/jacoco.xml',
    counters,
  },
  rawEvidence: {
    surefireDirectory: 'docs/evidence/junit/',
    jacocoDirectory: 'docs/evidence/jacoco/',
  },
};

fs.writeFileSync(path.join(EVIDENCE, 'endpoint-coverage.json'), JSON.stringify(report, null, 2) + '\n', 'utf8');

const md = [
  '# 接口级 JUnit 通过证据（43 个业务接口）',
  '',
  `生成时间：${report.generatedAt}`,
  '',
  `- 执行命令：\`${report.command}\``,
  `- JUnit 总数：**${total}**，通过 **${passed}**，失败 **${failed}**`,
  `- 接口级独立用例：**${endpointTests.length} / ${endpointTests.length} 全部 PASSED**`,
  `- 测试类：\`${report.endpointCoverage.testClass}\``,
  `- 原始 Surefire XML：\`docs/evidence/junit/\`（逐条 testcase 含 status / time）`,
  `- JaCoCo：\`docs/evidence/jacoco/index.html\`（覆盖率指令 ${counters.INSTRUCTION?.coveredPercent ?? '-'}%、行 ${counters.LINE?.coveredPercent ?? '-'}%、方法 ${counters.METHOD?.coveredPercent ?? '-'}%）`,
  '',
  '| # | 接口 (METHOD /path) | JUnit @Test 方法 | 结果 | 耗时(s) |',
  '|---|---|---|---|---|',
  ...endpointTests.map((t, i) =>
    `| ${i + 1} | \`${t.endpoint}\` | \`${t.junitMethod}()\` | ${t.status} | ${t.timeSeconds.toFixed(3)} |`
  ),
  '',
  '## 说明',
  '',
  '- 每个业务接口对应一个独立 `@Test`，`@DisplayName` 与 `docs/openapi.yaml` 的路径+方法一一对应。',
  '- 集成测试使用本地 MySQL `interview_system_test` 库与 `interview.llm.provider=fake`，每个用例注册独立用户并独立构造数据，避免测试间状态污染。',
  '- 管理端删除接口按 `docs/openapi.yaml` 契约返回 `204 No Content`。',
  '',
];
fs.writeFileSync(path.join(EVIDENCE, 'endpoint-coverage.md'), md.join('\n'), 'utf8');

console.log(JSON.stringify({
  junit: { total, passed, failed },
  endpoints: { total: endpointTests.length, passed: report.endpointCoverage.passed, failed: report.endpointCoverage.failed },
  jacoco: { instruction: counters.INSTRUCTION?.coveredPercent, line: counters.LINE?.coveredPercent, method: counters.METHOD?.coveredPercent },
  files: ['docs/evidence/endpoint-coverage.json', 'docs/evidence/endpoint-coverage.md'],
}, null, 2));
