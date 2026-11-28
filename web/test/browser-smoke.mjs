#!/usr/bin/env node
/**
 * 浏览器冒烟：真实 Chrome 遍历三端页面，捕获 console.error / pageerror（门禁 8）。
 *
 * 前置：backend 已在 BASE_URL（默认 http://127.0.0.1:8181）运行。
 * 本脚本前台起 vite dev server（--port 5179，代理 /api → BASE_URL），
 * 用 puppeteer-core 驱动本机 Chrome（不下载 Chromium），跑完 trap 清理。
 *
 * 用法：BASE_URL=http://127.0.0.1:8181 node web/test/browser-smoke.mjs
 * 退出码：0 = 0 条 console error；1 = 捕获到 error 或页面无法访问。
 */
import { spawn } from 'node:child_process';
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const WEB = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const ROOT = path.resolve(WEB, '..');
const BASE_URL = process.env.BASE_URL || 'http://127.0.0.1:8181';
const PORT = Number(process.env.SMOKE_PORT || 5179);
const CHROME = process.env.CHROME_PATH || [
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  '/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser',
].find((p) => fs.existsSync(p))
  // CI（无系统 Chrome）兜底：puppeteer 完整包自带的 Chromium
  || await (async () => { try { return (await import('puppeteer')).executablePath(); } catch { return ''; } })();

let vite, browser, exitCode = 1;
const cleanup = () => {
  try { browser?.close(); } catch {}
  try { vite?.kill('SIGTERM'); } catch {}
};
process.on('SIGINT', () => { cleanup(); process.exit(130); });
process.on('SIGTERM', () => { cleanup(); process.exit(143); });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function waitHttp(url, ms = 30000) {
  const until = Date.now() + ms;
  while (Date.now() < until) {
    try { const r = await fetch(url); if (r.ok || r.status < 500) return true; } catch {}
    await sleep(300);
  }
  return false;
}

async function main() {
  if (!CHROME) {
    console.error('✗ 未找到 Chrome；设置 CHROME_PATH 指向可执行文件');
    return;
  }
  if (!await waitHttp(BASE_URL + '/api/login', 5000)) {
    // /api/login GET 可能 405，只要非 5xx 就算后端在
    console.error(`✗ 后端不可达：${BASE_URL}`);
    return;
  }

  // 起 vite（用临时配置把代理指向 BASE_URL，避免改动仓库 vite.config.js）
  const cfg = path.join(WEB, `.vite-smoke-${PORT}.config.mjs`);
  fs.writeFileSync(cfg, `import { defineConfig } from 'vite'\nimport vue from '@vitejs/plugin-vue'\nexport default defineConfig({ plugins:[vue()], server:{ host:'127.0.0.1', port:${PORT}, strictPort:true, proxy:{ '/api': '${BASE_URL}' } } })\n`);
  vite = spawn('npx', ['vite', '--config', cfg], { cwd: WEB, stdio: 'ignore', detached: false });
  const front = `http://127.0.0.1:${PORT}`;
  if (!await waitHttp(front, 40000)) {
    console.error('✗ vite dev server 未就绪');
    return;
  }
  console.log(`✓ vite 就绪 ${front} → ${BASE_URL}`);

  browser = await puppeteer.launch({
    executablePath: CHROME,
    headless: 'new',
    args: ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
  });
  const page = await browser.newPage();
  const errors = [];
  page.on('console', (m) => {
    if (m.type() === 'error') {
      const loc = m.location();
      const src = loc?.url ? ` @ ${loc.url}` : '';
      errors.push(`console.error: ${m.text()}${src}`);
    }
  });
  page.on('pageerror', (e) => errors.push(`pageerror: ${e.message}`));
  page.on('response', (r) => {
    // 401/403 是业务可预期的鉴权响应，不算 console error；单独记录便于诊断
    if (r.status() === 401 || r.status() === 403) console.log(`    [auth] ${r.status()} ${r.url()}`);
  });

  // 1. 登录页（未登录）
  await page.goto(`${front}/login`, { waitUntil: 'networkidle2', timeout: 30000 });
  const title = await page.title();
  console.log(`  访问登录页：${title}`);

  // 2. 真实登录（教师），走 UI（不是直接塞 token）——覆盖登录链路
  // 身份 tab 是 button.role-tab，教师通常是第一个；点击含「教师」的 tab
  const roleTabs = await page.$$('button.role-tab');
  for (const t of roleTabs) {
    const txt = await t.evaluate((el) => el.textContent);
    if (/教师/.test(txt)) { await t.click(); break; }
  }
  const inputs = await page.$$('input.input');
  if (inputs.length >= 2) {
    await inputs[0].type('lht');
    await inputs[1].type('123456');
    const btns = await page.$$('button.btn-primary');
    if (btns.length) await btns[0].click();
    await sleep(2000);
    console.log(`  登录后 URL：${page.url()}`);
  }

  // 3. 遍历全部真实路由（来自 web/src/router/index.js）
  for (const p of [
    '/teacher/projects', '/teacher/result', '/teacher/students', '/teacher/teachers',
  ]) {
    await page.goto(`${front}${p}`, { waitUntil: 'networkidle2', timeout: 20000 }).catch(() => {});
    await sleep(200);
    console.log(`  遍历 ${p} → ${page.url()}`);
  }
  // 学生端：用全新 page（默认 form.role=STUDENT），避免教师登录态残留。
  // 账号通过 API 注册（幂等：已存在则复用同名账号）。
  const uname = 'smoke' + Date.now().toString().slice(-6);
  const regResp = await fetch(`${BASE_URL}/api/auth/register`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: uname, password: '1234' }),
  }).catch(() => null);
  console.log(`  注册学生 ${uname}: HTTP ${regResp?.status}`);
  const sPage = await browser.newPage();
  sPage.on('console', (m) => { if (m.type() === 'error') errors.push(`[学生] console.error: ${m.text()} @ ${m.location()?.url || ''}`); });
  sPage.on('pageerror', (e) => errors.push(`[学生] pageerror: ${e.message}`));
  sPage.on('response', (r) => { if (r.status() === 401 || r.status() === 403) console.log(`    [学生 auth] ${r.status()} ${r.url()}`); });
  await sPage.goto(`${front}/login`, { waitUntil: 'networkidle2', timeout: 20000 });
  const sInputs = await sPage.$$('input.input');
  if (sInputs.length >= 2) {
    await sInputs[0].type(uname);
    await sInputs[1].type('1234');
    const btns = await sPage.$$('button.btn-primary');
    if (btns.length) await btns[0].click();
    await sleep(2000);
    console.log(`  学生登录后 URL：${sPage.url()}`);
  }
  for (const p of ['/student/score', '/student/mine']) {
    await sPage.goto(`${front}${p}`, { waitUntil: 'networkidle2', timeout: 20000 }).catch(() => {});
    await sleep(200);
    console.log(`  遍历 ${p} → ${sPage.url()}`);
  }

  // 4. 汇总
  if (errors.length === 0) {
    console.log('✓ console error = 0，pageerror = 0');
    exitCode = 0;
  } else {
    console.error(`✗ 捕获 ${errors.length} 条错误：`);
    for (const e of [...new Set(errors)].slice(0, 30)) console.error('  ' + e);
  }
}

try {
  await main();
} catch (e) {
  console.error('✗ 浏览器冒烟异常：', e.message);
} finally {
  cleanup();
  // 清理临时 vite 配置
  try { fs.unlinkSync(path.join(WEB, `.vite-smoke-${PORT}.config.mjs`)); } catch {}
}
process.exit(exitCode);
