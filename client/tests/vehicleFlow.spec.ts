import {
  expect,
  test
} from '@playwright/test';
import {
  workspace,
  vehicle,
  select,
  id,
  BASE
} from './support/vehicleWorkspace';

test('주민 차량 목록은 공통 표·상태 필터·카드로 표시하고 오류를 빈 목록과 구분', async ({ page }) => {
  const state = await workspace(page);
  await page.goto(BASE);
  await expect(page.getByRole('table', {
    name: '주민 차량',
    exact: true
  })).toContainText('123가4567');
  await expect(page.getByRole('article', {
    name: '등록 차량 1대'
  })).toBeVisible();
  await page.screenshot({
    path: '/tmp/moahome-vehicle-list.png',
    fullPage: true
  });
  await page.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  await expect(page.getByRole('table')).toContainText('234나5678');
  await expect(page.getByRole('combobox', {
    name: '세대 필터'
  })).toHaveCount(0);
  await expect(page.getByRole('link', {
    name: /차량 승인/
  })).toHaveCount(0);
  await page.getByRole('textbox', {
    name: '차량 검색'
  }).fill('102호');
  await expect(page.getByRole('table')).toContainText('검색 조건에 맞는 차량이 없어요.');
  state.failList = true;
  await page.reload();
  await expect(page.getByRole('heading', {
    name: '서버에 연결하지 못했어요'
  })).toBeVisible();
});

test('차량 등록은 세대 변경 시 주민 연결을 해제하고 응답 유실 재시도에 동일 본문을 사용', async ({ page }) => {
  const state = await workspace(page);
  await page.goto(`${BASE}/new`);
  await page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  }).fill('99 가 9999');
  await select(page, '동', '101동');
  await select(page, '호수', '101호');
  await select(page, '연결 주민', '김주민');
  await select(page, '호수', '102호');
  await expect(page.getByRole('combobox', {
    name: '연결 주민',
    exact: true
  })).toHaveText(/연결 안 함/);
  await page.screenshot({
    path: '/tmp/moahome-vehicle-form.png',
    fullPage: true
  });
  state.lostSave = true;
  await page.getByRole('button', {
    name: '등록',
    exact: true
  }).dblclick();
  await expect(page.getByRole('button', {
    name: '다시 확인',
    exact: true
  })).toBeVisible();
  await expect(page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  })).toBeDisabled();
  expect(state.writes).toHaveLength(1);
  await page.getByRole('button', {
    name: '다시 확인',
    exact: true
  }).click();
  await expect(page).toHaveURL(new RegExp(`${BASE}(?:\\?|$)`));
  expect(state.writes).toHaveLength(2);
  expect(state.writes[0].body).toEqual(state.writes[1].body);
  expect(state.writes[0].body.residentId).toBeNull();
  await expect(page.getByRole('table')).toContainText('99가9999');
});

test('차량 정정과 등록 해제는 공통 버튼·확인 모달을 사용하고 해제 재시도는 같은 요청을 유지', async ({ page }) => {
  const state = await workspace(page);
  await page.goto(BASE);
  await page.getByRole('row').filter({
    hasText: '123가4567'
  }).click();
  const detail = page.getByRole('dialog', {
    name: '주민 차량 상세'
  });
  await expect(detail).toBeVisible();
  await expect(detail.getByRole('textbox')).toHaveCount(0);
  await page.screenshot({
    path: '/tmp/moahome-resident-vehicle-detail.png',
    animations: 'disabled'
  });
  const detailBounds = await detail.boundingBox();
  expect(Math.abs(detailBounds!.x + detailBounds!.width / 2 - page.viewportSize()!.width / 2)).toBeLessThan(3);
  await page.keyboard.press('Escape');
  await expect(detail).toHaveCount(0);
  await page.getByRole('row').filter({
    hasText: '123가4567'
  }).click();
  await detail.getByRole('button', {
    name: '수정',
    exact: true
  }).click();
  await page.getByLabel('색상', {
    exact: true
  }).fill('검정');
  await page.getByRole('button', {
    name: '저장',
    exact: true
  }).click();
  await expect(page.getByRole('table')).toContainText('검정');
  await page.getByRole('row').filter({
    hasText: '123가4567'
  }).click();
  await detail.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  const dialog = page.getByRole('dialog', {
    name: '차량 등록 해제'
  });
  await expect(dialog).toBeVisible();
  await expect(page.getByRole('dialog')).toHaveCount(1);
  await dialog.getByRole('button', {
    name: '취소',
    exact: true
  }).click();
  await expect(detail).toBeVisible();
  await detail.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  await expect(page.getByRole('dialog')).toHaveCount(1);
  await page.screenshot({
    path: '/tmp/moahome-vehicle-release-step.png',
    animations: 'disabled'
  });
  const bounds = await dialog.boundingBox();
  const viewport = page.viewportSize()!;
  expect(Math.abs(bounds!.x + bounds!.width / 2 - viewport.width / 2)).toBeLessThan(3);
  state.lostRelease = true;
  await dialog.getByRole('button', {
    name: '등록 해제',
    exact: true
  }).click();
  await expect(dialog.getByRole('button', {
    name: '취소',
    exact: true
  })).toBeDisabled();
  await expect(dialog.getByRole('button', {
    name: '차량 상세 닫기',
    exact: true
  })).toBeDisabled();
  await dialog.getByRole('button', {
    name: '다시 확인',
    exact: true
  }).click();
  await expect(detail.getByRole('button', {
    name: '수정',
    exact: true
  })).toHaveCount(0);
  await detail.getByRole('button', {
    name: '차량 상세 닫기',
    exact: true
  }).click();
  await expect(page.getByRole('table')).not.toContainText('123가4567');
  expect(state.writes.at(-1)?.body).toEqual(state.writes.at(-2)?.body);
});

test('모바일은 공통 헤더로 필터를 유지해 복귀하고 등록 폼이 화면 밖으로 넘치지 않음', async ({ page }) => {
  await workspace(page);
  await page.setViewportSize({
    width: 390,
    height: 844
  });
  await page.goto(`${BASE}?status=ACTIVE&size=10`);
  await page.getByRole('row').filter({
    hasText: '123가4567'
  }).click();
  await expect(page.getByRole('link', {
    name: '뒤로가기',
    exact: true
  })).toBeVisible();
  await expect(page.getByRole('button', {
    name: '목록',
    exact: true
  })).toBeHidden();
  await expect(page).toHaveURL(`${BASE}/${id(1)}?status=ACTIVE&size=10`);
  await expect(page.getByRole('textbox')).toHaveCount(0);
  await page.getByRole('button', {
    name: '수정',
    exact: true
  }).click();
  await expect(page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  })).toBeVisible();
  await page.getByRole('link', {
    name: '뒤로가기',
    exact: true
  }).click();
  await expect(page).toHaveURL(`${BASE}/${id(1)}?status=ACTIVE&size=10`);
  await page.getByRole('link', {
    name: '뒤로가기',
    exact: true
  }).click();
  await expect(page).toHaveURL(`${BASE}?status=ACTIVE&size=10`);
  const registration = page.getByRole('button', {
    name: '차량 등록',
    exact: true
  });
  const registrationBounds = await registration.boundingBox();
  const contentBounds = await page.getByRole('region', {
    name: '주민 차량',
    exact: true
  }).boundingBox();
  expect(registrationBounds).not.toBeNull();
  expect(contentBounds).not.toBeNull();
  expect(Math.abs(registrationBounds!.width - contentBounds!.width)).toBeLessThan(2);
  await registration.click();
  await expect(page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await page.screenshot({
    path: '/tmp/moahome-vehicle-mobile.png',
    fullPage: true
  });
});


test('필수값은 저장 전에 검증하고 수정 충돌에는 입력을 유지한 채 최신 자료를 다시 선택', async ({ page }) => {
  const state = await workspace(page);
  await page.goto(`${BASE}/new`);
  await page.getByRole('button', {
    name: '등록',
    exact: true
  }).click();
  await expect(page.getByText('차량번호를 1~20자로 입력해주세요.', {
    exact: true
  })).toBeVisible();
  expect(state.writes).toHaveLength(0);
  await page.goto(`${BASE}/${id(1)}/edit`);
  await page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  }).fill('99가9999');
  state.rows[0].revision = 2;
  state.rows[0].color = '파랑';
  await page.getByRole('button', {
    name: '저장',
    exact: true
  }).click();
  await expect(page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  })).toHaveValue('99가9999');
  await page.getByRole('button', {
    name: '최신 정보 확인',
    exact: true
  }).click();
  await expect(page.getByLabel('색상', {
    exact: true
  })).toHaveValue('파랑');
  await expect(page.getByRole('textbox', {
    name: '차량번호',
    exact: true
  })).toHaveValue('123가4567');
});


test('전체 차량 검색은 다음 API 페이지의 번호·호수·주민도 찾고 공통 동 필터를 숫자순으로 표시', async ({ page }) => {
  const state = await workspace(page);
  state.buildings.push({
    id: id(300),
    name: '10동'
  }, {
    id: id(200),
    name: '2동'
  });
  state.rows = Array.from({
    length: 101
  }, (_, index) => ({
    ...vehicle(index + 1),
    plateNumber: `12가${1000 + index}`
  }));
  Object.assign(state.rows[100], {
    plateNumber: '99가9876',
    unitNumber: '901',
    residentName: '뒷페이지주민',
    buildingId: id(200),
    buildingName: '2동'
  });
  await page.goto(BASE);
  const search = page.getByRole('textbox', {
    name: '차량 검색'
  });
  await search.fill('99 가 9876');
  await expect(page.getByRole('table')).toContainText('뒷페이지주민');
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(1);
  expect(page.url()).not.toContain('9876');
  await search.fill('901호');
  await expect(page.getByRole('table')).toContainText('99가9876');
  await search.fill('뒷페이지주민');
  await expect(page.getByRole('table')).toContainText('99가9876');
  await search.clear();
  await page.getByRole('combobox', {
    name: '동 필터',
    exact: true
  }).click();
  await expect(page.getByRole('option')).toHaveText(['전체 동', '2동', '10동', '101동']);
  await page.getByRole('option', {
    name: '2동',
    exact: true
  }).click();
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(1);
  await expect(page.getByRole('table')).toContainText('99가9876');
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(20);
});


test('동 없는 관리대상은 동 필터 없이 검색과 초기화를 제공', async ({ page }) => {
  const state = await workspace(page);
  state.hasBuildings = false;
  state.rows.forEach((row) => { row.buildingId = null; row.buildingName = null; });
  await page.goto(BASE);
  await expect(page.getByRole('combobox', {
    name: '동 필터',
    exact: true
  })).toHaveCount(0);
  await page.getByRole('textbox', {
    name: '차량 검색'
  }).fill('123 가 4567');
  await expect(page.getByRole('table')).toContainText('123가4567');
  await page.getByRole('textbox', {
    name: '차량 검색'
  }).fill('없는차량');
  await expect(page.getByRole('table')).toContainText('검색 조건에 맞는 차량이 없어요.');
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await expect(page.getByRole('table')).toContainText('123가4567');
});


test('상세 조회 오류는 모달 안에서 재시도하고 모바일 전환·새로고침에도 같은 상세를 유지', async ({ page }) => {
  const state = await workspace(page);
  state.failDetail = true;
  await page.goto(`${BASE}?status=ACTIVE&size=10`);
  await page.getByRole('row').filter({
    hasText: '123가4567'
  }).click();
  const modal = page.getByRole('dialog', {
    name: '주민 차량 상세'
  });
  await expect(modal.getByRole('heading', {
    name: '서버에 연결하지 못했어요'
  })).toBeVisible();
  state.failDetail = false;
  await modal.getByRole('button', {
    name: '다시 시도',
    exact: true
  }).click();
  await expect(modal).toContainText('123가4567');
  await page.setViewportSize({
    width: 390,
    height: 844
  });
  await expect(page).toHaveURL(`${BASE}/${id(1)}?status=ACTIVE&size=10`);
  await expect(modal).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole('heading', {
    name: '주민 차량 상세',
    exact: true
  })).toBeVisible();
  await expect(page.getByRole('textbox')).toHaveCount(0);
  await page.getByRole('link', {
    name: '뒤로가기',
    exact: true
  }).click();
  await expect(page).toHaveURL(`${BASE}?status=ACTIVE&size=10`);
});
