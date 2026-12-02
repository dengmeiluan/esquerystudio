#!/usr/bin/env node
/*
 * Release 正文自检：docs/release-body.md 是 Release 的唯一事实源，必须
 *   1) 首段写的是**当前版本**（不是上一个版本——曾把 1.0.103 段堆在首段）；
 *   2) 含 `X-Request-Id` 指纹（release.yml 用它校验「正文确实取自本文件」）；
 *   3) 第一行标题与 release.yml 里的 Release 标题逐字一致。
 * 任何一条不满足，Release 发布出去的就是错内容，所以这里直接阻断。
 */
import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (p) => readFileSync(join(ROOT, p), 'utf8');

const pom = read('pom.xml');
const at = pom.indexOf('<artifactId>esquerystudio</artifactId>');
const version = /<version>([^<]+)<\/version>/.exec(pom.slice(at))[1];

const body = read('docs/release-body.md');
const lines = body.split(/\r?\n/);

const fails = [];

/* 1) 首段必须点名当前版本 */
const hero = lines.find((l) => l.trim().startsWith('**') && l.trim().endsWith('**') === false && l.includes('本版'));
const firstVersionLine = lines.findIndex((l) => /本版\s*v?\d+\.\d+\.\d+/.test(l));
if (firstVersionLine < 0) {
  fails.push('正文里找不到任何「本版 x.y.z」段落');
} else {
  const declared = /本版\s*v?(\d+\.\d+\.\d+)/.exec(lines[firstVersionLine])[1];
  if (declared !== version) {
    fails.push(`正文首段写的是 ${declared}，当前版本是 ${version}（首段必须是当前版本）`);
  }
}
if (hero && !hero.includes(version) && firstVersionLine >= 0 && !lines[firstVersionLine].includes(version)) {
  fails.push(`正文没有以当前版本 ${version} 领起`);
}

/* 2) 指纹串 */
if (!body.includes('X-Request-Id')) {
  fails.push('正文缺少 `X-Request-Id` 指纹（release.yml 的元数据校验依赖它）');
}

/* 3) 标题逐字一致 */
const workflow = read('.github/workflows/release.yml');
const m = /TITLE="([^"]+)"/.exec(workflow);
const expectedTitle = m ? m[1] : null;
const heading = (lines.find((l) => l.startsWith('## ')) || '').replace(/^##\s+/, '').trim();
if (expectedTitle && heading !== expectedTitle) {
  fails.push(`正文标题「${heading}」与 release.yml 的「${expectedTitle}」不一致`);
}

if (fails.length) {
  console.error('[release-body] FAIL');
  for (const f of fails) console.error('  - ' + f);
  process.exit(1);
}
console.log(`[release-body] OK — 首段 ${version} · 指纹就位 · 标题一致`);
