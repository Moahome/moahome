import {
  expect,
  test
} from '@playwright/test';
import {
  visitorWorkspace,
  visit,
  VISITOR_BASE as BASE
} from './support/visitorWorkspace';
import {
  select,
  id
} from './support/vehicleWorkspace';

test('방문 목록은 기간·전체 상태·집계와 전체 페이지 검색을 제공하고 오류를 빈 목록으로 숨기지 않음', async ({ page }) => {
  const state = await visitorWorkspace(page);
  state.rows.push(...Array.from({
    length: 97
  }, (_, index) => ({
    ...visit(index + 10),
    plateNumber: `99가${1000 + index}`
  })));
  state.rows[100].unitNumber = '901';
  await page.goto(BASE);
  await expect(page.getByRole('article', {
    name: '허용 중 98대'
  })).toBeVisible();
  await expect(page.getByRole('table')).toContainText('2026-11-29 ~ 2026-12-01');
  await page.getByRole('textbox', {
    name: '방문 차량 검색'
  }).fill('901호');
  await expect(page.getByRole('table')).toContainText('99가1096');
  expect(page.url()).not.toContain('901');
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await page.getByRole('button', {
    name: '만료',
    exact: true
  }).click();
  await expect(page.getByRole('table')).toContainText('12가4569');
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(1);
  await page.getByRole('button', {
    name: '전체',
    exact: true
  }).click();
  await page.clock.runFor(250);
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.screenshot({
    path: '/tmp/moahome-visitor-list.png',
    fullPage: true
  });
  await page.getByRole('row').filter({
    hasText: '12가4567'
  }).click();
  const detail = page.getByRole('dialog', {
    name: '방문 차량 상세'
  });
  await expect(detail).toContainText('마지막 허용일');
  await expect(detail).toContainText('2026-12-01');
  await page.screenshot({
    path: '/tmp/moahome-visitor-vehicle-detail.png',
    animations: 'disabled'
  });
  await expect(detail.getByRole('textbox')).toHaveCount(0);
  await detail.getByRole('button', {
    name: '차량 상세 닫기',
    exact: true
  }).click();
  state.failList = true;
  await page.reload();
  await expect(page.getByRole('heading', {
    name: '서버에 연결하지 못했어요'
  })).toBeVisible();
});

test('방문 등록은 오늘 기본값·첫날 포함 미리보기·세대 선택을 제공하고 응답 유실에 같은 본문을 재전송', async ({ page }) => {
  const state = await visitorWorkspace(page);
  const residentRequests: string[] = [];
  page.on('request', (request) => { if (request.url().endsWith('/residents')) residentRequests.push(request.url()); });
  await page.goto(`${BASE}/new`);
  await page.getByRole('button', {
    name: '등록',
    exact: true
  }).click();
  await expect(page.getByText('차량번호를 1~20자로 입력해주세요.', {
    exact: true
  })).toBeVisible();
  expect(state.writes).toHaveLength(0);
  await expect(page.getByRole('button', {
    name: '시작일: 2026년 11월 29일'
  })).toBeVisible();
  await page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  }).fill(' 99 가 9999 ');
  await select(page, '동', '101동');
  await select(page, '호수', '102호');
  await page.getByRole('spinbutton', {
    name: '허용 일수',
    exact: true
  }).fill('3');
  await expect(page.getByRole('status', {
    name: '허용 기간 미리보기'
  })).toContainText('2026-12-01');
  await page.clock.runFor(250);
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.screenshot({
    path: '/tmp/moahome-visitor-form.png',
    fullPage: true
  });
  state.lostAction = 'save';
  await page.getByRole('button', {
    name: '등록',
    exact: true
  }).dblclick();
  await expect(page.getByRole('button', {
    name: '다시 확인',
    exact: true
  })).toBeVisible();
  expect(state.writes).toHaveLength(1);
  await expect(page.getByRole('spinbutton', {
    name: '허용 일수',
    exact: true
  })).toBeDisabled();
  await page.clock.fastForward(4 * 86400000);
  await page.getByRole('button', {
    name: '다시 확인',
    exact: true
  }).click();
  await expect(page.getByRole('table')).toContainText('99가9999');
  expect(state.writes[0].body).toEqual(state.writes[1].body);
  expect(state.writes[0].body).toMatchObject({
    startDate: '2026-11-29',
    allowedDays: 3,
    unitId: id(102)
  });
  expect(state.writes[0].body).not.toHaveProperty('residentId');
  expect(residentRequests).toEqual([]);
});

test('예정 방문은 시작일을 변경하고 일수 범위·기간 겹침을 입력 유지와 함께 안내', async ({ page }) => {
  const state = await visitorWorkspace(page);
  await page.goto(`${BASE}/${id(2)}/edit`);
  await page.getByRole('button', {
    name: /시작일:/
  }).click();
  await page.getByRole('button', {
    name: '2026년 12월 3일',
    exact: true
  }).click();
  await expect(page.getByRole('status', {
    name: '허용 기간 미리보기'
  })).toContainText('2026-12-04');
  await page.getByRole('spinbutton', {
    name: '허용 일수',
    exact: true
  }).fill('366');
  await page.getByRole('button', {
    name: '저장',
    exact: true
  }).click();
  await expect(page.getByText('허용 일수를 1~365일로 입력해주세요.', {
    exact: true
  })).toBeVisible();
  expect(state.writes).toHaveLength(0);
  await page.getByRole('spinbutton', {
    name: '허용 일수',
    exact: true
  }).fill('2');
  state.overlap = true;
  await page.getByRole('button', {
    name: '저장',
    exact: true
  }).click();
  await expect(page.getByRole('alert').filter({
    hasText: '방문 기간이 겹쳐요'
  })).toBeVisible();
  await expect(page.getByRole('button', {
    name: '시작일: 2026년 12월 3일'
  })).toBeVisible();
  state.overlap = false;
  await page.getByRole('button', {
    name: '저장',
    exact: true
  }).click();
  await expect(page.getByRole('table')).toContainText('2026-12-03 ~ 2026-12-04');
});

test('연장·해제는 같은 작업으로 재확인하고 연장을 중복 반영하지 않음', async ({ page }) => {
  const state = await visitorWorkspace(page);
  await page.goto(`${BASE}/${id(1)}/edit`);
  await expect(page.getByRole('button', {
    name: /시작일:/
  })).toBeDisabled();
  await expect(page.getByRole('button', {
    name: '기간 연장',
    exact: true
  })).toHaveCount(0);
  await page.goto(BASE);
  await page.getByRole('row').filter({
    hasText: '12가4567'
  }).click();
  const detail = page.getByRole('dialog', {
    name: '방문 차량 상세'
  });
  await detail.getByRole('button', {
    name: '기간 연장',
    exact: true
  }).click();
  const modal = page.getByRole('dialog', {
    name: '기간 연장',
    exact: true
  });
  await expect(page.getByRole('dialog')).toHaveCount(1);
  await modal.getByRole('button', {
    name: '취소',
    exact: true
  }).click();
  await expect(detail).toBeVisible();
  await detail.getByRole('button', {
    name: '기간 연장',
    exact: true
  }).click();
  await expect(page.getByRole('dialog')).toHaveCount(1);
  const bounds = await modal.boundingBox();
  expect(Math.abs(bounds!.x + bounds!.width / 2 - page.viewportSize()!.width / 2)).toBeLessThan(3);
  await modal.getByRole('spinbutton', {
    name: '추가 일수',
    exact: true
  }).fill('2');
  await expect(modal.getByRole('status')).toHaveText('연장 후 2026-12-03까지 · 총 5일');
  await page.screenshot({
    path: '/tmp/moahome-vehicle-extension-step.png',
    animations: 'disabled'
  });
  state.lostAction = 'extend';
  await modal.getByRole('button', {
    name: '연장',
    exact: true
  }).dblclick();
  await expect(modal.getByRole('button', {
    name: '다시 확인'
  })).toBeVisible();
  expect(state.writes).toHaveLength(1);
  await modal.getByRole('button', {
    name: '다시 확인'
  }).click();
  await expect(detail).toContainText('2026-12-03');
  expect(state.rows[0].allowedDays).toBe(5);
  expect(state.writes[0].body).toEqual(state.writes[1].body);
  await page.getByRole('dialog', {
    name: '방문 차량 상세'
  }).getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  const release = page.getByRole('dialog', {
    name: '차량 등록 해제'
  });
  state.lostAction = 'release';
  await release.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  await release.getByRole('button', {
    name: '다시 확인'
  }).click();
  await expect(page.getByRole('dialog', {
    name: '방문 차량 상세'
  })).toContainText('등록 해제');
  await page.getByRole('button', {
    name: '차량 상세 닫기',
    exact: true
  }).click();
  await expect(page.getByRole('table').getByRole('row').filter({
    hasText: '12가4567'
  })).toContainText('등록 해제');
  expect(state.writes.at(-1)?.body).toEqual(state.writes.at(-2)?.body);
});

test('만료·해제는 읽기 전용이고 버전 충돌 후 최신 정보로 다시 구성', async ({ page }) => {
  const state = await visitorWorkspace(page);
  for (const value of [3, 4]) {
    await page.goto(`${BASE}/${id(value)}/edit`);
    await expect(page.getByRole('textbox', {
      name: '차량번호',
      exact: true
    })).toBeDisabled();
    await expect(page.getByRole('button', {
      name: '기간 연장',
      exact: true
    })).toHaveCount(0);
    await expect(page.getByRole('button', {
      name: '저장',
      exact: true
    })).toHaveCount(0);
  }
  await page.goto(`${BASE}/${id(1)}/edit`);
  await page.getByLabel('색상', {
    exact: true
  }).fill('검정');
  state.rows[0].revision = 2;
  state.rows[0].color = '파랑';
  await page.getByRole('button', {
    name: '저장',
    exact: true
  }).click();
  await expect(page.getByLabel('색상', {
    exact: true
  })).toHaveValue('검정');
  await page.getByRole('button', {
    name: '최신 정보 확인'
  }).click();
  await expect(page.getByLabel('색상', {
    exact: true
  })).toHaveValue('파랑');
  await page.goto(BASE);
  await page.getByRole('row').filter({
    hasText: '12가4567'
  }).click();
  await page.getByRole('dialog', {
    name: '방문 차량 상세'
  }).getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  state.rows[0].revision = 3;
  const modal = page.getByRole('dialog', {
    name: '차량 등록 해제'
  });
  await modal.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  await modal.getByRole('button', {
    name: '최신 정보 확인'
  }).click();
  await expect(modal).toHaveCount(0);
  await expect(page.getByRole('button', {
    name: '수정',
    exact: true
  })).toBeVisible();
});

test('한국 자정에 목록은 예정·만료로 바뀌고 열린 상세는 새 변경을 막음', async ({ page }) => {
  const state = await visitorWorkspace(page, new Date('2026-11-29T14:59:58Z'));
  state.rows = [visit(1, '2026-11-29', 1), visit(2, '2026-11-30', 1)];
  await page.goto(BASE);
  await expect(page.getByRole('article', {
    name: '허용 중 1대'
  })).toBeVisible();
  await page.clock.fastForward(3000);
  await expect(page.getByRole('article', {
    name: '만료 1대'
  })).toBeVisible();
  await expect(page.getByRole('article', {
    name: '예정 0대'
  })).toBeVisible();
  await page.goto(`${BASE}/${id(2)}`);
  await expect(page.getByRole('button', {
    name: '수정',
    exact: true
  })).toBeVisible();
  await page.clock.fastForward(86400000);
  await expect(page.getByRole('button', {
    name: '수정',
    exact: true
  })).toHaveCount(0);
});

test('모바일은 폭을 채우는 등록 버튼·공통 헤더 복귀·달력 배치를 제공하고 동 없는 대상도 사용', async ({ page }) => {
  const state = await visitorWorkspace(page);
  state.common.hasBuildings = false;
  state.rows.forEach((row) => { row.buildingId = null; row.buildingName = null; });
  await page.setViewportSize({
    width: 390,
    height: 844
  });
  await page.goto(`${BASE}?status=ACTIVE&size=10`);
  await expect(page.getByRole('combobox', {
    name: '동 필터'
  })).toHaveCount(0);
  const button = page.getByRole('button', {
    name: '방문 등록',
    exact: true
  });
  const bounds = await button.boundingBox();
  const region = await page.getByRole('region', {
    name: '방문 차량',
    exact: true
  }).boundingBox();
  expect(Math.abs(bounds!.width - region!.width)).toBeLessThan(2);
  await button.click();
  await expect(page.getByRole('button', {
    name: '목록',
    exact: true
  })).toBeHidden();
  await page.getByRole('button', {
    name: /시작일:/
  }).click();
  const calendar = page.getByRole('dialog', {
    name: '시작일'
  });
  const calendarBounds = await calendar.boundingBox();
  expect(calendarBounds!.x).toBeGreaterThanOrEqual(0);
  expect(calendarBounds!.x + calendarBounds!.width).toBeLessThanOrEqual(390);
  await page.getByRole('button', {
    name: '2026년 11월 30일',
    exact: true
  }).click();
  await page.clock.runFor(250);
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.screenshot({
    path: '/tmp/moahome-visitor-mobile.png',
    fullPage: true
  });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await page.getByRole('link', {
    name: '뒤로가기',
    exact: true
  }).click();
  await expect(page).toHaveURL(`${BASE}?status=ACTIVE&size=10`);
  await page.getByRole('row').filter({
    hasText: '12가4567'
  }).click();
  await page.getByRole('button', {
    name: '기간 연장',
    exact: true
  }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByRole('spinbutton', {
    name: '추가 일수',
    exact: true
  })).toBeVisible();
  await page.getByRole('button', {
    name: '취소',
    exact: true
  }).click();
  await page.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  await expect(page.getByRole('heading', {
    name: '차량 등록 해제',
    exact: true
  })).toBeVisible();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await page.getByRole('button', {
    name: '취소',
    exact: true
  }).click();
  await page.getByRole('link', {
    name: '뒤로가기',
    exact: true
  }).click();
  await expect(page).toHaveURL(`${BASE}?status=ACTIVE&size=10`);
  for (const width of [320, 767, 768]) {
    await page.setViewportSize({
      width,
      height: 844
    });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  }
});
