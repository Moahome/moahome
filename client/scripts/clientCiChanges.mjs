import { spawnSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

/** 문서·배포 설정만 바뀐 경우를 구분하고, 나머지 변경은 전체 검증으로 처리합니다. */
export function classifyClientChanges(paths) {
  if (paths.length === 0) return 'full';

  let mode = 'docs';
  for (const path of paths) {
    // 검증 코드·의존성·공통 설정의 변경은 파일 종류와 관계없이 전체 검사를 거칩니다.
    if (!path.startsWith('client/')) return 'full';
    if (path === 'client/vercel.json' || path === 'client/.vercelignore') {
      mode = 'build';
      continue;
    }
    if (/^client\/[^/]+\.md$/.test(path) || path.startsWith('client/docs/')) continue;
    return 'full';
  }
  return mode;
}

/** 비교 이력이 없거나 수동 실행이면 생략을 추측하지 않고 전체 검증을 선택합니다. */
export function readClientCiMode(eventName, baseSha, headSha) {
  const isCommit = (sha) => /^[a-f0-9]{40}$/.test(sha || '') && !/^0+$/.test(sha);
  if (eventName === 'workflow_dispatch' || !isCommit(baseSha) || !isCommit(headSha)) return 'full';

  // 이름 변경도 이전·새 경로를 모두 검사하여 소스가 문서로 이동한 경우를 놓치지 않습니다.
  const result = spawnSync('git', ['diff', '--name-only', '--no-relative', '--no-renames', '-z', baseSha, headSha, '--'], {
    encoding: 'utf8',
  });
  if (result.status !== 0) return 'full';
  const paths = result.stdout.split('\0').filter(Boolean).filter((path) =>
    path.startsWith('client/') || path === '.github/workflows/clientCi.yml');
  return classifyClientChanges(paths);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const mode = readClientCiMode(process.env.CI_EVENT_NAME, process.env.CI_BASE_SHA, process.env.CI_HEAD_SHA);
  if (process.env.GITHUB_OUTPUT) appendFileSync(process.env.GITHUB_OUTPUT, `mode=${mode}\n`);
  console.log(`Client verification: ${mode}`);
}
