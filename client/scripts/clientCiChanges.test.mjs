import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import {
  mkdtempSync,
  mkdirSync,
  writeFileSync,
  rmSync
} from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import {
  classifyClientChanges,
  readClientCiMode
} from './clientCiChanges.mjs';

test('문서만 변경하면 앱 빌드와 브라우저 검사를 생략한다', () => {
  assert.equal(classifyClientChanges(['client/README.md', 'client/AGENTS.md', 'client/docs/diagram.png']), 'docs');
});

test('배포 설정의 추가·수정·삭제는 빌드를 유지한다', () => {
  assert.equal(classifyClientChanges(['client/vercel.json']), 'build');
  assert.equal(classifyClientChanges(['client/README.md', 'client/.vercelignore']), 'build');
});

test('소스·테스트·의존성·CI 변경이 섞이면 전체 검사를 유지한다', () => {
  for (const path of ['client/src/app/layout.tsx', 'client/src/help.md', 'client/public/icon.svg', 'client/tests/authFlow.spec.ts', 'client/tests/fixtures/sample.md', 'client/package-lock.json', 'client/next.config.ts', 'client/scripts/clientCiChanges.mjs', '.github/workflows/clientCi.yml']) {
    assert.equal(classifyClientChanges(['client/vercel.json', path]), 'full', path);
  }
});

test('비교할 변경이나 이력이 불명확하면 전체 검사를 유지한다', () => {
  assert.equal(classifyClientChanges([]), 'full');
  assert.equal(readClientCiMode('workflow_dispatch', 'a'.repeat(40), 'b'.repeat(40)), 'full');
  assert.equal(readClientCiMode('push', '0'.repeat(40), 'b'.repeat(40)), 'full');
  assert.equal(readClientCiMode('push', '--invalid', 'b'.repeat(40)), 'full');
  assert.equal(readClientCiMode('push', 'a'.repeat(40), 'b'.repeat(40)), 'full');
});

test('실제 Git 이력에서 소스 삭제·문서로 이름 변경·혼합 변경을 전체 검사로 분류한다', () => {
  const directory = mkdtempSync(join(tmpdir(), 'moahome-ci-changes-'));
  const previousDirectory = process.cwd();
  const git = (...args) => execFileSync('git', args, {
    cwd: directory,
    encoding: 'utf8',
    env: {
      ...process.env,
      GIT_CONFIG_NOSYSTEM: '1',
      GIT_CONFIG_GLOBAL: '/dev/null'
    }
  }).trim();
  const commit = () => {
    git('add', '-A');
    git('-c', 'user.name=CI Test', '-c', 'user.email=ci@example.test', '-c', 'commit.gpgsign=false', 'commit', '--quiet', '-m', 'fixture');
    return git('rev-parse', 'HEAD');
  };
  try {
    git('init', '--quiet');
    mkdirSync(join(directory, 'client/src'), {
      recursive: true
    });
    writeFileSync(join(directory, 'client/src/value.ts'), 'export const value = 1;\n');
    const source = commit();
    process.chdir(directory);
    git('mv', 'client/src/value.ts', 'client/README.md');
    const renamed = commit();
    assert.equal(readClientCiMode('pull_request', source, renamed), 'full');
    writeFileSync(join(directory, 'client/README.md'), 'guide\n');
    const docs = commit();
    assert.equal(readClientCiMode('push', renamed, docs), 'docs');
    writeFileSync(join(directory, 'client/vercel.json'), '{}\n');
    const config = commit();
    process.chdir(join(directory, 'client'));
    assert.equal(readClientCiMode('push', docs, config), 'build');
    rmSync(join(directory, 'client/vercel.json'));
    const deletedConfig = commit();
    assert.equal(readClientCiMode('push', config, deletedConfig), 'build');
    writeFileSync(join(directory, 'client/src/value.ts'), 'export const value = 2;\n');
    const mixed = commit();
    assert.equal(readClientCiMode('push', docs, mixed), 'full');
    rmSync(join(directory, 'client/src/value.ts'));
    const deletedSource = commit();
    assert.equal(readClientCiMode('push', mixed, deletedSource), 'full');
  } finally {
    process.chdir(previousDirectory);
    rmSync(directory, {
      recursive: true,
      force: true
    });
  }
});
