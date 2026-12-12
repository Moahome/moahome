import { ledgerFixture } from './support/accountLedger';
import {
  incomeFixture,
  mockIncomeStatement
} from './support/incomeStatement';
import { mockAccountingAccounts } from './support/accountingAccounts';
import {
  reportPreview,
  closeReportPreview
} from './support/reportDownload';
import {
  expect,
  test,
  type Page
} from '@playwright/test';
import { readFile } from 'node:fs/promises';
import {
  strFromU8,
  unzipSync
} from 'fflate';
import {
  mockSettlement,
  settlementDetailFixture,
  settlementFixture,
  settlementId,
  SETTLEMENT_PROPERTY
} from './support/monthlySettlement';
import type {
  MonthlySettlementClosing,
  SettlementActionRequest
} from '../src/screens/accounting/settlement/api/monthlySettlementApiTypes';

const BASE = `/manage/${SETTLEMENT_PROPERTY}/accounting/settlement`;

test('관리소장은 같은 마감 요청을 재시도하고 사유를 남겨 해제한 뒤 확정본을 다시 볼 수 있다', async ({ page }) => {
  let closing: MonthlySettlementClosing = {
    revision: 0,
    closed: false,
    locked: false,
    canManage: true,
    canClose: true,
    canReopen: false,
    latestClosedMonth: null,
    reportRevision: null,
    checks: [],
    history: []
  };
  const requests: SettlementActionRequest[] = [];
  await mockSettlement(page, undefined, 0, () => ({
    ...settlementFixture(),
    closing: {
      ...closing
    }
  }));
  await page.route('http://localhost:8080/**/closing/monthly/*/actions', async (route) => {
    if (route.request().method() !== 'POST') return route.fallback();
    const request = route.request().postDataJSON() as SettlementActionRequest;
    requests.push(request);
    const closed = request.action === 'CLOSE';
    const revision = request.revision + 1;
    if (closing.revision !== revision) {
      closing = {
        ...closing,
        revision,
        closed,
        locked: closed,
        canClose: !closed,
        canReopen: closed,
        reportRevision: closed ? revision : null,
        latestClosedMonth: closed ? '2026-10' : null,
        history: [{
          revision,
          action: request.action,
          actorName: '관리소장',
          actedAt: '2026-11-01T00:00:00Z',
          reason: request.reason ?? null
        }, ...closing.history]
      };
    }
    if (requests.length === 1) return route.abort();
    return route.fulfill({
      status: 200,
      headers: {
        'Access-Control-Allow-Origin': 'http://localhost:3100',
        'Access-Control-Allow-Credentials': 'true'
      },
      json: {
        revision,
        action: request.action
      }
    });
  });

  await page.goto(`${BASE}?month=2026-10`);
  const status = page.getByRole('region', {
    name: '월 마감 상태'
  });
  await expect(status).toContainText('미마감');
  await expect(status).not.toContainText('가장 최근에 마감한 달부터');
  await status.getByRole('button', {
    name: '월 마감 도움말'
  }).click();
  await expect(page.getByRole('tooltip')).toContainText('가장 최근에 마감한 달부터 해제할 수 있어요.');
  await page.keyboard.press('Escape');
  const close = status.getByRole('button', {
    name: '월 마감',
    exact: true
  });
  const nextMonth = page.getByRole('group', {
    name: '조회 월 이동'
  }).getByRole('button', {
    name: '다음 달',
    exact: true
  });
  const picker = page.getByRole('button', {
    name: '조회 월: 2026년 10월',
    exact: true
  });
  await expect(picker).toHaveCSS('background-color', 'rgb(255, 255, 255)');
  await expect(picker).toHaveCSS('color', 'rgb(15, 23, 42)');
  const monthBox = (await nextMonth.boundingBox())!;
  const closeBox = (await close.boundingBox())!;
  expect(monthBox.y + monthBox.height).toBeLessThan(closeBox.y);
  await close.click();
  await page.getByRole('button', {
    name: '마감 확정',
    exact: true
  }).click();
  await page.getByRole('button', {
    name: '처리 결과 다시 확인',
    exact: true
  }).click();
  await expect(status).toContainText('마감 완료');
  await expect(status).not.toContainText('관리소장');
  expect(requests[1]).toEqual(requests[0]);
  const closedDownload = await downloadExcel(page);
  expect(closedDownload.suggestedFilename()).toBe('모아홈_월별정산_2026-10_확정본1.xlsx');

  await status.getByRole('button', {
    name: '마감 해제',
    exact: true
  }).click();
  const reopen = page.getByRole('button', {
    name: '마감 해제 확인',
    exact: true
  });
  await expect(reopen).toBeDisabled();
  await page.getByRole('textbox', {
    name: '해제 사유'
  }).fill('누락된 지출 정정');
  await reopen.click();
  await expect(status).toContainText('미마감');
  expect(requests[2]).toMatchObject({
    action: 'REOPEN',
    revision: 1,
    reason: '누락된 지출 정정'
  });
  await status.getByRole('button', {
    name: '마감 이력'
  }).click();
  await expect(page.getByRole('dialog')).toContainText('누락된 지출 정정');
  await page.getByRole('button', {
    name: '확정본 보기'
  }).click();
  await expect(page).toHaveURL(/reportRevision=1/);
  await expect(status).toContainText('확정 보고서');
  await expect(status.getByRole('button', {
    name: '월 마감',
    exact: true
  })).toHaveCount(0);
});

/** 파일 생성과 다운로드 시작을 확인한 뒤 미리보기를 닫아 모바일 화면 이탈에 따른 취소를 막습니다. */
async function downloadExcel(page: Page) {
  await page.getByRole('button', {
    name: '다운로드',
    exact: true
  }).click();
  await expect(page.getByRole('radio', {
    name: 'Excel',
    exact: true
  })).toBeChecked();
  const downloadReady = page.waitForEvent('download');

  await page.getByRole('button', {
    name: 'Excel 다운로드',
    exact: true
  }).click();

  const download = await downloadReady;

  await closeReportPreview(page);

  return download;
}

for (const width of [1440, 390]) {
  test(`정산 현황 ${width}px는 회계 메뉴·기존 집계·Excel·조회 월 이동을 제공`, async ({ page }) => {
    await page.setViewportSize({
      width,
      height: 900
    });
    const requested = await mockSettlement(page);
    await page.goto(`${BASE}?month=2026-10`);
    await expect(page).toHaveTitle('정산 현황 | 모아홈');
    const title = page.getByRole('heading', {
      name: '정산 현황',
      exact: true,
      level: 1
    });
    await expect(title).toBeVisible();
    const header = page.locator('header').filter({
      has: title
    });
    const downloadButton = header.getByRole('button', {
      name: '다운로드',
      exact: true
    });
    const monthControl = header.getByRole('group', {
      name: '조회 월 이동'
    });
    const titleBox = (await title.boundingBox())!;
    const downloadBox = (await downloadButton.boundingBox())!;
    const monthBox = (await monthControl.boundingBox())!;
    const monthButton = monthControl.getByRole('button', {
      name: '조회 월: 2026년 10월',
      exact: true
    });
    const monthGap = monthBox.y - downloadBox.y - downloadBox.height;
    expect(monthGap).toBeGreaterThanOrEqual(0);
    expect(monthGap).toBeLessThanOrEqual(12);
    if (width < 768) {
      const monthButtonBox = (await monthButton.boundingBox())!;
      expect(downloadBox.x).toBeCloseTo(titleBox.x, 0);
      expect(downloadBox.width).toBeCloseTo(titleBox.width, 0);
      expect(monthBox.x + monthBox.width / 2).toBeCloseTo(width / 2, 0);
      expect(monthButtonBox.x + monthButtonBox.width / 2).toBeCloseTo(width / 2, 0);
      expect(monthButtonBox.width).toBeGreaterThan(200);
      expect(monthButtonBox.height).toBeGreaterThanOrEqual(56);
    } else {
      expect(downloadBox.x).toBeGreaterThanOrEqual(titleBox.x + titleBox.width);
      expect(Math.abs(titleBox.y + titleBox.height / 2 - downloadBox.y - downloadBox.height / 2)).toBeLessThanOrEqual(1);
      expect(Math.abs(monthBox.x + monthBox.width - downloadBox.x - downloadBox.width)).toBeLessThanOrEqual(1);
    }
    await expect(page.getByRole('article', {
      name: '통장 입금 47,000원',
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('article', {
      name: '통장 출금 27,000원',
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('article', {
      name: '외부 미회수액 6,000원',
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('tab', {
      name: '통장별 잔액',
      exact: true
    })).toHaveAttribute('aria-selected', 'true');
    await expect(page.getByRole('table', {
      name: '통장별 잔액',
      exact: true
    })).toBeVisible();
    await page.getByRole('tab', {
      name: '수납과 미납',
      exact: true
    }).click();
    await expect(page.getByRole('table', {
      name: '수납과 미납',
      exact: true
    }).getByText('40,000원').first()).toBeVisible();
    const tabs = page.getByRole('tablist', {
      name: '월별 정산 상세'
    });
    await expect(tabs.getByRole('tab')).toHaveCount(4);
    const tabBounds = await tabs.getByRole('tab').evaluateAll((elements) => elements.map((element) => ({
      top: element.getBoundingClientRect().top,
      bottom: element.getBoundingClientRect().bottom
    })));
    expect(Math.max(...tabBounds.map((bounds) => bounds.top)) - Math.min(...tabBounds.map((bounds) => bounds.top))).toBeLessThan(1);
    if (width < 768) expect(await tabs.evaluate((element) => element.scrollWidth > element.clientWidth)).toBe(true);

    await expect(page.getByRole('table')).toHaveCount(1);
    for (const name of ['통장별 잔액', '동별 자금', '외부 부담금', '수납과 미납']) {
      await tabs.getByRole('tab', {
        name,
        exact: true
      }).click();
      const table = page.getByRole('table', {
        name,
        exact: true
      });
      await expect(table).toBeVisible();
      const sizeControl = page.getByRole('combobox', {
        name: '정산 상세 표시 개수'
      });
      await expect(sizeControl).toHaveCount(1);
      const tableBox = await table.boundingBox();
      const sizeBox = await sizeControl.boundingBox();
      expect(sizeBox!.y + sizeBox!.height).toBeLessThan(tableBox!.y);
      await expect(page.getByRole('contentinfo').getByRole('combobox')).toHaveCount(0);
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    }
    const statusBox = await page.getByRole('combobox', {
      name: '납부 상태'
    }).boundingBox();
    const resetBox = await page.getByRole('button', {
      name: '초기화',
      exact: true
    }).boundingBox();
    expect(resetBox!.height).toBe(statusBox!.height);
    await expect(page.getByRole('button', {
      name: '이전 월',
      exact: true
    })).toHaveCount(0);
    await expect(page.getByRole('button', {
      name: '다음 월',
      exact: true
    })).toHaveCount(0);
    const requestCount = requested.length;
    await tabs.getByRole('tab', {
      name: '통장별 잔액',
      exact: true
    }).click();
    await expect(page.getByRole('table', {
      name: '통장별 잔액',
      exact: true
    })).toBeVisible();
    await tabs.getByRole('tab', {
      name: '통장별 잔액',
      exact: true
    }).press('End');
    await expect(tabs.getByRole('tab', {
      name: '외부 부담금',
      exact: true
    })).toHaveAttribute('aria-selected', 'true');
    await expect(page.getByRole('table', {
      name: '외부 부담금',
      exact: true
    })).toBeVisible();
    await tabs.getByRole('tab', {
      name: '외부 부담금',
      exact: true
    }).press('ArrowLeft');
    await expect(tabs.getByRole('tab', {
      name: '수납과 미납',
      exact: true
    })).toHaveAttribute('aria-selected', 'true');
    expect(requested).toHaveLength(requestCount);
    if (width < 768) await page.getByRole('button', {
      name: '관리소장님 메뉴 열기',
      exact: true
    }).click();
    await expect(page.getByRole('link', {
      name: '정산 현황',
      exact: true
    })).toHaveAttribute('href', BASE);
    await expect(page.getByRole('button', {
      name: '회계·정산',
      exact: true
    })).toHaveAttribute('aria-expanded', 'true');
    await expect(page.getByRole('link', {
      name: '손익계산서',
      exact: true
    })).toBeVisible();
    for (const title of ['계정과목 설정']) {
      await expect(page.getByRole('link', {
        name: title,
        exact: true
      })).toBeVisible();
    }
    await expect(page.getByRole('link', {
      name: '계정별 원장',
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('link', {
      name: '통장 대사',
      exact: true
    })).toHaveCount(0);
    await expect(page.getByRole('link', {
      name: '보고서',
      exact: true
    })).toHaveCount(0);
    if (width < 768) await page.getByRole('button', {
      name: '메뉴 닫기',
      exact: true
    }).click();
    await expect(page.getByRole('button', {
      name: '마감 확정',
      exact: true
    })).toHaveCount(0);
    const download = await downloadExcel(page);
    expect(download.suggestedFilename()).toBe('모아홈_월별정산_2026-10.xlsx');
    const archive = unzipSync(await readFile((await download.path())!));
    expect([...strFromU8(archive['xl/workbook.xml']).matchAll(/<sheet\b[^>]*name="([^"]+)"/g)].map((match) => match[1])).toEqual([
      '종합 요약', '월말 점검', '통장별 잔액', '동별 자금', '수납과 미납', '입출금 명세', '외부 부담금'
    ]);
    await expect(page.getByRole('link', {
      name: '월별 수납 현황',
      exact: true
    }).last()).toHaveAttribute('href', `/manage/${SETTLEMENT_PROPERTY}/banking/monthly?month=2026-10`);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await monthButton.click();
    if (width < 768) {
      const calendar = page.getByRole('dialog', {
        name: '조회 월',
        exact: true
      });
      const calendarBox = (await calendar.boundingBox())!;
      expect(calendarBox.x + calendarBox.width / 2).toBeCloseTo(width / 2, 0);
      expect(calendarBox.width).toBeGreaterThan(280);
    }
    await page.getByRole('button', {
      name: '2026년 9월',
      exact: true
    }).click();
    await expect(page).toHaveURL(`${BASE}?month=2026-09&tab=collections`);
    await expect(page.getByRole('article', {
      name: '통장 입금 0원',
      exact: true
    })).toBeVisible();
    await monthControl.getByRole('button', {
      name: '다음 달',
      exact: true
    }).click();
    await expect(page).toHaveURL(`${BASE}?month=2026-10&tab=collections`);
    await monthControl.getByRole('button', {
      name: '이전 달',
      exact: true
    }).click();
    await expect(page).toHaveURL(`${BASE}?month=2026-09&tab=collections`);
    await page.reload();
    await expect(page.getByRole('button', {
      name: '조회 월: 2026년 9월',
      exact: true
    })).toBeVisible();
    expect(requested).toContain('2026-09');
    await expect(tabs.getByRole('tab', {
      name: '수납과 미납',
      exact: true
    })).toHaveAttribute('aria-selected', 'true');
  });
}

test('수납 상세의 검색·상태·동·페이지 필터와 독립적으로 전체 명세를 Excel로 출력', async ({ page }) => {
  await mockSettlement(page, {
    failure: false,
    wrongProperty: false
  }, 21);
  await page.goto(`${BASE}?month=2026-10&tab=collections`);
  const table = page.getByRole('table', {
    name: '수납과 미납',
    exact: true
  });
  await expect(table.locator('tbody tr')).toHaveCount(10);
  await page.getByRole('button', {
    name: '2페이지',
    exact: true
  }).click();
  await expect(table.getByText('103동 210호', {
    exact: true
  })).toBeVisible();
  await page.getByRole('textbox', {
    name: '수납·미납 검색',
    exact: true
  }).fill('101호');
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(table.getByText('102동 101호', {
    exact: true
  })).toBeVisible();
  await page.getByRole('textbox', {
    name: '수납·미납 검색',
    exact: true
  }).fill('없는 세대');
  await expect(table.getByText('조회 조건에 맞는 세대가 없습니다.', {
    exact: true
  })).toBeVisible();
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await page.getByRole('combobox', {
    name: '조회 동',
    exact: true
  }).click();
  await page.getByRole('option', {
    name: '102동',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(1);
  const download = await downloadExcel(page);
  const archive = unzipSync(await readFile((await download.path())!));
  const xml = Object.entries(archive).filter(([name]) => name.endsWith('.xml')).map(([, bytes]) => strFromU8(bytes)).join('');
  expect(xml).toContain('모아홈 | 월별 정산 종합보고서');
  expect(xml).toContain('수납과 미납');
  expect(xml).not.toContain('102동 101호 관리비');
  expect(xml).toContain('동별 보유금 현황');
  expect(xml).not.toContain('전기요금 부담');
  expect(xml).toContain('103동 221호');
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await page.getByRole('combobox', {
    name: '납부 상태',
    exact: true
  }).click();
  await page.getByRole('option', {
    name: '일부납부',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(table.getByText('102동 101호', {
    exact: true
  })).toBeVisible();
});

test('조회 실패와 다른 관리대상 응답을 빈 월·0원으로 표시하거나 다운로드하지 않고 재시도', async ({ page }) => {
  const state = {
    failure: true,
    wrongProperty: false
  };
  await mockSettlement(page, state);
  await page.goto(`${BASE}?month=2026-10`);
  await expect(page.getByRole('heading', {
    name: '서버에 연결하지 못했어요',
    exact: true
  })).toBeVisible();
  await expect(page.getByRole('button', {
    name: '다운로드',
    exact: true
  })).toBeDisabled();
  await expect(page.getByRole('article', {
    name: /통장 입금/
  })).toHaveCount(0);
  state.failure = false;
  state.wrongProperty = true;
  await page.getByRole('button', {
    name: '다시 시도',
    exact: true
  }).click();
  await expect(page.getByRole('alert', {
    name: '서버에 연결하지 못했어요',
    exact: true
  }).locator('img')).toHaveAttribute('src', /serverError/);
  await expect(page.getByRole('button', {
    name: '다운로드',
    exact: true
  })).toBeDisabled();
  state.wrongProperty = false;
  await page.getByRole('button', {
    name: '다시 시도',
    exact: true
  }).click();
  await expect(page.getByRole('article', {
    name: '통장 입금 47,000원',
    exact: true
  })).toBeVisible();
  await expect(page.getByRole('button', {
    name: '다운로드',
    exact: true
  })).toBeEnabled();
});

test('정산 상세의 통장·동·외부 검색과 상태 필터 및 정렬이 탭별로 독립적으로 동작', async ({ page }) => {
  const requested = await mockSettlement(page, undefined, 0, settlementDetailFixture);
  await page.goto(`${BASE}?month=2026-10&tab=accounts`);
  const table = page.getByRole('table');
  await expect(table.locator('tbody tr')).toHaveCount(3);
  const count = requested.length;
  await page.getByRole('textbox', {
    name: '통장 잔액 검색',
    exact: true
  }).fill('카카오');
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(table.getByRole('columnheader')).toHaveText(['통장', '장부 잔액', '초기 기준일']);
  await expect(page.getByRole('combobox', {
    name: '잔액 비교 상태',
    exact: true
  })).toHaveCount(0);
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(3);
  await page.getByRole('textbox', {
    name: '통장 잔액 검색',
    exact: true
  }).fill('국민');
  await expect(table.getByText('국민은행 2004', {
    exact: true
  })).toBeVisible();
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await page.getByRole('tab', {
    name: '동별 자금',
    exact: true
  }).click();
  await expect(table.locator('tbody tr td:first-child')).toHaveText(['2동', '10동', '102동', '103동']);
  await page.getByRole('textbox', {
    name: '동별 자금 검색',
    exact: true
  }).fill('103');
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await page.getByRole('combobox', {
    name: '보유금 설정 상태',
    exact: true
  }).click();
  await page.getByRole('option', {
    name: '설정됨',
    exact: true
  }).click();
  await expect(table.getByText('조회 조건에 맞는 내역이 없습니다.', {
    exact: true
  })).toBeVisible();
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(4);
  await page.getByRole('tab', {
    name: '외부 부담금',
    exact: true
  }).click();
  await expect(table.locator('tbody tr td:first-child')).toHaveText(['2026-10-20', '2026-10-16', '2026-10-15', '2026-10-14']);
  await expect(table.locator('tbody tr td:last-child')).toHaveText(['회수 완료', '회수 필요', '일부 회수', '정산 제외']);
  await page.getByRole('combobox', {
    name: '회수 상태',
    exact: true
  }).click();
  await page.getByRole('option', {
    name: '미회수 전체',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(2);
  await page.getByRole('textbox', {
    name: '외부 부담금 검색',
    exact: true
  }).fill('수도');
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(table.getByText('외부 D · 수도요금', {
    exact: true
  })).toBeVisible();
  await page.getByRole('tab', {
    name: '통장별 잔액',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(page.getByRole('textbox', {
    name: '통장 잔액 검색',
    exact: true
  })).toHaveValue('국민');
  await page.getByRole('tab', {
    name: '외부 부담금',
    exact: true
  }).click();
  const download = await downloadExcel(page);
  const archive = unzipSync(await readFile((await download.path())!));
  const xml = Object.entries(archive).filter(([name]) => name.endsWith('.xml')).map(([, bytes]) => strFromU8(bytes)).join('');
  expect(xml).toContain('모아홈 | 월별 정산 종합보고서');
  expect(xml).toContain('수납과 미납');
  expect(xml).not.toContain('102동 101호 관리비');
  expect(xml).toContain('동별 보유금 현황');
  expect(xml).not.toContain('전기요금 부담');
  expect(xml).toContain('회수 완료');
  await page.getByRole('button', {
    name: '초기화',
    exact: true
  }).click();
  await expect(table.locator('tbody tr')).toHaveCount(4);
  expect(requested).toHaveLength(count);
});



for (const width of [1440]) {
  test(`월별 종합보고서 ${width}px는 선택 월 외부 부담금만 집계하고 템플릿의 PDF와 PNG를 저장하며 페이지 버튼을 아래에 배치`, async ({ page }, testInfo) => {
    test.setTimeout(90000);
    await page.setViewportSize({
      width,
      height: 900
    });
    await mockSettlement(page, undefined, 0, () => {
      const data = settlementFixture();
      data.balances.externals.push({
        ...data.balances.externals[0],
        id: settlementId(900),
        date: '2026-09-30',
        label: '지난달 부담금',
        amount: '999999',
        received: '0',
        remaining: '999999'
      });
      return data;
    });
    await page.goto(`${BASE}?month=2026-10&tab=external`);
    await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(2);
    await expect(page.getByRole('article', {
      name: '외부 미회수액 6,000원',
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('table').getByText('지난달 부담금')).toHaveCount(0);
    await page.getByRole('button', {
      name: '다운로드',
      exact: true
    }).click();
    const modal = reportPreview(page);
    await expect(modal.locator('header').getByRole('heading')).toHaveText('2026년 10월 월별 정산 종합보고서');
    await expect(modal.locator('header p')).toHaveCount(0);
    await expect(modal.getByRole('combobox', {
      name: '조회 동',
      exact: true
    })).toHaveCount(0);
    await expect(modal.getByRole('combobox', {
      name: '조회 계좌',
      exact: true
    })).toHaveCount(0);
    await expect(modal.getByText('지난달 부담금')).toHaveCount(0);
    await modal.getByRole('radio', {
      name: 'PDF',
      exact: true
    }).check();
    const first = modal.getByRole('img', {
      name: 'PDF 1페이지 미리보기',
      exact: true
    });
    await expect(first).toBeVisible({
      timeout: 30000
    });
    const bounds = await modal.getByRole('region', {
      name: '문서 페이지 보기',
      exact: true
    }).boundingBox();
    const next = modal.getByRole('button', {
      name: 'PDF 다음 페이지',
      exact: true
    });
    const buttonBounds = await next.boundingBox();
    expect(buttonBounds!.y).toBeGreaterThanOrEqual(bounds!.y + bounds!.height);
    const ready = page.waitForEvent('download');
    await modal.getByRole('button', {
      name: 'PDF 다운로드',
      exact: true
    }).click();
    const download = await ready;
    expect(download.suggestedFilename()).toBe('모아홈_월별정산_2026-10.pdf');
    await download.saveAs(testInfo.outputPath('monthly-template.pdf'));
    const { getDocument } = await import('pdfjs-dist/legacy/build/pdf.mjs');
    const task = getDocument({
      data: new Uint8Array(await readFile((await download.path())!)),
      useSystemFonts: false
    });
    const document = await task.promise;
    expect(document.numPages).toBe(3);
    const text: string[] = [];
    for (let index = 1; index <= document.numPages; index++) {
      const content = await (await document.getPage(index)).getTextContent();
      text.push(content.items.map((item) => 'str' in item ? item.str : '').join(' '));
    }
    expect(text[0]).toContain('월별 정산 종합보고서');
    expect(text[0]).toContain('동별 보유금 현황');
    expect(text[1]).toContain('통장 확인 및 입출금 명세');
    expect(text[2]).toContain('수납·미납 및 외부 부담금');
    expect(text[2]).toContain('6,000원');
    expect(text.join(' ')).not.toContain('지난달 부담금');
    expect(text.join(' ')).not.toContain('마감 미확정');
    await task.destroy();
    await next.click();
    await expect(modal.getByRole('img', {
      name: 'PDF 2페이지 미리보기',
      exact: true
    })).toBeVisible();
    await modal.getByRole('radio', {
      name: '이미지 (PNG)',
      exact: true
    }).check();
    const image = modal.getByRole('img', {
      name: '이미지 1페이지 미리보기',
      exact: true
    });
    await expect(image).toBeVisible({
      timeout: 30000
    });
    await expect.poll(() => image.evaluate((element: HTMLImageElement) => element.naturalWidth)).toBeGreaterThan(1000);
    const imageBounds = await modal.getByRole('region', {
      name: '문서 페이지 보기',
      exact: true
    }).boundingBox();
    const imageButtonBounds = await modal.getByRole('button', {
      name: '이미지 다음 페이지',
      exact: true
    }).boundingBox();
    expect(imageButtonBounds!.y).toBeGreaterThanOrEqual(imageBounds!.y + imageBounds!.height);
    const zipReady = page.waitForEvent('download');
    await modal.getByRole('button', {
      name: '이미지 다운로드',
      exact: true
    }).click();
    const zip = await zipReady;
    expect(zip.suggestedFilename()).toBe('모아홈_월별정산_2026-10.zip');
    const files = unzipSync(await readFile((await zip.path())!));
    expect(Object.keys(files)).toHaveLength(3);
    for (const bytes of Object.values(files)) expect([...bytes.subarray(0, 8)]).toEqual([137, 80, 78, 71, 13, 10, 26, 10]);
    await closeReportPreview(page);
    await expect(modal).toHaveCount(0);
  });
}

for (const [path, title] of [
  ['accounts', '계정과목 설정']
]) {
  test(`${title} 메뉴는 실제 과목 목록을 표시하고 새로고침에도 선택을 유지`, async ({ page }) => {
    await mockSettlement(page);
    await mockAccountingAccounts(page);
    await page.goto(`${BASE}?month=2026-10`);
    const link = page.getByRole('link', {
      name: title,
      exact: true
    });
    await link.click();
    await expect(page).toHaveURL(`/manage/${SETTLEMENT_PROPERTY}/accounting/${path}`);
    await expect(page).toHaveTitle(`${title} | 모아홈`);
    await expect(page.getByRole('heading', {
      name: title,
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('table', {
      name: '계정과목 목록',
      exact: true
    })).toBeVisible();
    await page.reload();
    await expect(link).toHaveAttribute('aria-current', 'page');
    await expect(page.getByRole('button', {
      name: '회계·정산',
      exact: true
    })).toHaveAttribute('aria-expanded', 'true');
  });
}

test('기존 정산 URL은 조회 월과 상세 탭을 유지해 새 경로로 이동', async ({ page }) => {
  await mockSettlement(page);
  await page.goto(`/manage/${SETTLEMENT_PROPERTY}/closing/monthly?month=2026-10&tab=external`);
  await expect(page).toHaveURL(`${BASE}?month=2026-10&tab=external`);
  await expect(page.getByRole('tab', {
    name: '외부 부담금',
    exact: true
  })).toHaveAttribute('aria-selected', 'true');
  const download = await page.request.get(`/manage/${SETTLEMENT_PROPERTY}/closing/monthly/download?month=2026-10`, {
    maxRedirects: 0
  });
  expect(download.status()).toBe(307);
  expect(download.headers().location).toBe(`${BASE}/download?month=2026-10`);
});


test('손익계산서 메뉴는 실제 조회 화면을 열고 새로고침에도 선택을 유지한다', async ({ page }) => {
  await mockSettlement(page);
  await mockIncomeStatement(page);
  await page.goto(`${BASE}?month=2026-10`);
  await page.getByRole('link', {
    name: '손익계산서',
    exact: true
  }).click();
  await expect(page).toHaveURL(`/manage/${SETTLEMENT_PROPERTY}/accounting/income-statement`);
  await expect(page.getByRole('heading', {
    name: '손익계산서',
    exact: true,
    level: 1
  })).toBeVisible();
  await expect(page.getByRole('article', {
    name: '기간 순손익 1,000,000원',
    exact: true
  })).toBeVisible();
  await page.reload();
  await expect(page.getByRole('link', {
    name: '손익계산서',
    exact: true
  })).toHaveAttribute('aria-current', 'page');
});

for (const hasBuildings of [false, true]) {
  test(`동 유무 공통 표시 ${hasBuildings ? '동 있음' : '동 없음'}은 수납·지출·손익·원장 필터와 주민 열을 구분한다`, async ({ page }) => {
    const createFixture = () => {
      const data = settlementFixture();
      if (!hasBuildings) {
        data.banking.buildings = [];
        data.balances.buildings = [];
        data.balances.entries = [];
        data.balances.externals = [];
        data.payments.units = data.payments.units.map((unit) => ({
          ...unit,
          label: '101호',
          buildingName: ''
        }));
      }
      return data;
    };
    await mockSettlement(page, {
      failure: false,
      wrongProperty: false
    }, 0, createFixture);
    const unitId = settlementId(4);
    const residentId = settlementId(5);
    const buildingId = hasBuildings ? settlementId(3) : null;
    const unitLabel = hasBuildings ? '102동 101호' : '101호';
    const unitOptions = {
      propertyId: SETTLEMENT_PROPERTY,
      hasBuildings,
      buildings: hasBuildings ? [{
        id: buildingId,
        name: '102동'
      }] : [],
      units: [{
        id: unitId,
        buildingId,
        unitNumber: '101',
        status: 'ACTIVE'
      }]
    };
    await page.route('http://localhost:8080/api/properties/**', async (route) => {
      const url = new URL(route.request().url());
      const path = url.pathname;
      let body: unknown;
      if (path.endsWith('/units')) body = unitOptions;
      else if (path.endsWith('/residents')) body = {
        ...unitOptions,
        residents: [{
          id: residentId,
          name: '주민',
          phoneLast4: null,
          unitId,
          buildingId,
          unitNumber: '101',
          relationType: 'OWNER',
          representative: true,
          signupStatus: 'NOT_JOINED'
        }]
      };
      else if (path.endsWith('/membership-requests/unlinked-residents')) body = {
        propertyId: SETTLEMENT_PROPERTY,
        residents: [{
          residentId,
          name: '주민',
          phoneLast4: null,
          buildingName: hasBuildings ? '102동' : null,
          unitNumber: '101',
          relationType: 'OWNER'
        }]
      };
      else if (path.endsWith('/membership-requests')) body = {
        propertyId: SETTLEMENT_PROPERTY,
        requests: []
      };
      else if (path.endsWith('/resident-invitations')) body = {
        propertyId: SETTLEMENT_PROPERTY,
        invitations: []
      };
      else if (path.endsWith('/accounting/income-statement')) {
        const data = incomeFixture();
        data.range = {
          startMonth: '2026-10',
          endMonth: '2026-10'
        };
        data.records = data.records.filter((record) => record.month === '2026-10');
        if (!hasBuildings) {
          data.buildings = [];

        }
        body = {
          ...data,
          records: data.records.map((record) => ({
            ...record,
            buildingId: hasBuildings ? record.buildingId : null
          }))
        };
      } else if (path.endsWith('/accounting/ledger')) {
        const data = ledgerFixture(url.searchParams);
        if (!hasBuildings) {
          data.buildings = [];
          data.rows = data.rows.map((row) => ({
            ...row,
            entry: {
              ...row.entry,
              buildingId: null
            }
          }));
        }
        body = data;
      } else return route.fallback();
      await route.fulfill({
        json: body,
        headers: {
          'Access-Control-Allow-Origin': 'http://localhost:3100',
          'Access-Control-Allow-Credentials': 'true'
        }
      });
    });
    const root = `/manage/${SETTLEMENT_PROPERTY}`;
    const cases = [
      ['banking/monthly?month=2026-10', '세대별 월별 수납 현황', '수납 현황 동 필터'],
      ['banking/expenses?month=2026-10', '지출 내역', '부담 동'],
      ['accounting/income-statement?startMonth=2026-10&endMonth=2026-10', '계정과목별 손익계산서', '조회 동'],
      ['accounting/ledger?startMonth=2026-10&endMonth=2026-10', '계정별 원장', '조회 동']
    ];
    for (const [path, table, filter] of cases) {
      await page.goto(`${root}/${path}`);
      await expect(page.getByRole('table', {
        name: table,
        exact: true
      })).toBeVisible();
      await expect(page.getByRole('combobox', {
        name: filter,
        exact: true
      })).toHaveCount(hasBuildings ? 1 : 0);
    }
    await page.goto(`${root}/banking/balances?month=2026-10`);
    await expect(page.getByRole('region', {
      name: '통장별 장부 잔액',
      exact: true
    })).toBeVisible();
    await expect(page.getByRole('article', {
      name: /^동별 잔고 합계/
    })).toHaveCount(hasBuildings ? 1 : 0);
    await expect(page.getByRole('article', {
      name: /^잔고 차이/
    })).toHaveCount(hasBuildings ? 1 : 0);
    await expect(page.getByRole('combobox', {
      name: '조회 동',
      exact: true
    })).toHaveCount(hasBuildings ? 1 : 0);
    await page.goto(`${BASE}?month=2026-10&tab=buildings`);
    await expect(page.getByRole('article', {
      name: hasBuildings ? /^동별 보유금/ : '통장 잔액 합계 120,000원'
    })).toBeVisible();
    await expect(page.getByRole('tab', {
      name: '동별 자금',
      exact: true
    })).toHaveCount(hasBuildings ? 1 : 0);
    for (const [path, table] of [['residents', '주민 목록'], ['join-requests', '미연결 주민 목록'], ['invitations', '가입 요청 목록']]) {
      await page.goto(`${root}/${path}`);
      const view = page.getByRole('table', {
        name: table,
        exact: true
      });
      await expect(view.getByRole('columnheader', {
        name: hasBuildings ? '동·호수' : '호수',
        exact: true
      })).toBeVisible();
      if (path !== 'invitations')
        await expect(view).toContainText(unitLabel);
    }
  });
}

test('동 없는 정산 PDF는 통장 합계와 다섯 점검을 표시하고 동별 표를 제외한다', async ({ page }, testInfo) => {
  const data = settlementFixture();
  data.banking.buildings = [];
  data.balances.buildings = [];
  data.balances.entries = [];
  data.payments.units = data.payments.units.map((unit) => ({
    ...unit,
    label: '101호',
    buildingName: ''
  }));
  await mockSettlement(page, {
    failure: false,
    wrongProperty: false
  }, 0, () => data);
  await page.goto(`${BASE}?month=2026-10`);
  await expect(page.getByRole('article', {
    name: '통장 잔액 합계 120,000원',
    exact: true
  })).toBeVisible();
  await page.getByRole('button', {
    name: '다운로드',
    exact: true
  }).click();
  const modal = reportPreview(page);
  await modal.getByRole('radio', {
    name: 'PDF',
    exact: true
  }).check();
  await expect(modal.getByRole('img', {
    name: 'PDF 1페이지 미리보기',
    exact: true
  })).toBeVisible({
    timeout: 30000
  });
  const ready = page.waitForEvent('download');
  await modal.getByRole('button', {
    name: 'PDF 다운로드',
    exact: true
  }).click();
  const download = await ready;
  await download.saveAs(testInfo.outputPath('noBuildingSettlement.pdf'));
  const { getDocument } = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const task = getDocument({
    data: new Uint8Array(await readFile((await download.path())!)),
    useSystemFonts: false
  });
  const pdf = await task.promise;
  const text: string[] = [];
  for (let index = 1; index <= pdf.numPages; index++) {
    const content = await (await pdf.getPage(index)).getTextContent();
    text.push(content.items.map((item) => 'str' in item ? item.str : '').join(' '));
  }
  expect(text.join(' ')).toContain('통장 잔액 합계');
  expect(text.join(' ')).not.toContain('동별');
  expect(text.join(' ')).toContain('수납·미납 및 외부 부담금');
  await task.destroy();
});
