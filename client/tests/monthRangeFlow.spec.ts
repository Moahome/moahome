import {
  expect,
  test
} from '@playwright/test';
import { readFile } from 'node:fs/promises';
import {
  mockSettlement,
  settlementFixture,
  settlementId,
  SETTLEMENT_PROPERTY
} from './support/monthlySettlement';
import { selectDateRange } from './support/monthRange';
import { closeReportPreview } from './support/reportDownload';

const BASE = `/manage/${SETTLEMENT_PROPERTY}`;

/** 과거 선입금이 월마다 충당되는 같은 세대를 연도 경계 양쪽에서 확인합니다. */
function fixture() {
  const data = settlementFixture();
  const ledger = data.payments;
  ledger.asOf = '2027-03-31';
  ledger.units = [ledger.units[0]];
  ledger.payments = [];
  ledger.openingCredits = [{
    id: settlementId(880),
    unitId: ledger.units[0].id,
    date: '2026-10-31',
    amount: '30000',
    allocations: []
  }];
  ledger.charges = ['2026-11', '2026-12', '2027-01', '2027-02', '2027-03'].map((month, index) => ({
    id: settlementId(800 + index),
    unitId: ledger.units[0].id,
    month,
    amount: '10000',
    status: 'ISSUED'
  }));
  data.banking.asOf = '2027-03-31';
  data.banking.rows = [
    {
      ...data.banking.rows[0],
      id: settlementId(900),
      date: '2026-10-31',
      payer: '기간 이전'
    },
    {
      ...data.banking.rows[0],
      id: settlementId(901),
      date: '2026-11-01',
      payer: '시작 월 입금'
    },
    {
      ...data.banking.rows[0],
      id: settlementId(902),
      date: '2027-03-31',
      payer: '종료 월 입금'
    },
    {
      ...data.banking.rows[0],
      id: settlementId(903),
      date: '2027-04-01',
      payer: '기간 이후'
    }
  ];
  return data;
}

for (const width of [1440, 320]) {
  test(`월별 수납 ${width}px는 한 달씩 조회하고 연도 경계를 이동한다`, async ({ page }) => {
    await page.setViewportSize({
      width,
      height: 1000
    });
    const errors: string[] = [];
    page.on('pageerror', (error) => errors.push(error.message));
    await mockSettlement(page, {
      failure: false,
      wrongProperty: false
    }, 0, fixture);
    await page.goto(`${BASE}/banking/monthly?startMonth=2026-11&endMonth=2027-03`);
    const monthFilters = page.getByRole('region', {
      name: '수납 조회 조건',
      exact: true
    });
    const monthButton = monthFilters.getByRole('button', {
      name: /^조회 월:/
    });
    const previousMonth = page.getByRole('button', {
      name: '이전 달',
      exact: true
    });
    await expect(monthButton).toHaveAccessibleName('조회 월: 2027년 3월');
    const search = page.getByRole('textbox', {
      name: '수납 현황 세대 검색',
      exact: true
    });
    const building = page.getByRole('combobox', {
      name: '수납 현황 동 필터',
      exact: true
    });
    const pageSize = page.getByRole('combobox', {
      name: '수납 현황 표시 개수',
      exact: true
    });
    for (const control of [search, building, pageSize])
      await expect(control.locator('..')).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    await previousMonth.focus();
    const focusedArrow = await previousMonth.evaluate((element) => {
      const style = getComputedStyle(element);
      const ring = Math.max(0, parseFloat(style.outlineWidth) + parseFloat(style.outlineOffset));

      return element.getBoundingClientRect().right + ring;
    });
    expect(focusedArrow).toBeLessThanOrEqual((await monthButton.boundingBox())!.x);
    const table = page.getByRole('table', {
      name: '세대별 월별 수납 현황',
      exact: true
    });
    const rows = table.getByRole('row').filter({
      has: page.locator('td')
    });
    await expect(rows).toHaveCount(1);
    await expect(monthFilters.getByRole('combobox', {
      name: '수납 현황 동 필터',
      exact: true
    })).toBeVisible();
    await expect(search.locator('../..').locator('../..')).toHaveCSS('border-top-width', '0px');
    const searchBounds = (await search.boundingBox())!;
    const buildingBounds = (await building.boundingBox())!;
    expect(searchBounds.y).toBeGreaterThan(buildingBounds.y + buildingBounds.height);
    await expect(page.getByRole('article', {
      name: '당월 관리비 발생액 10,000원',
      exact: true
    })).toBeVisible();

    await monthButton.click();
    const panel = page.getByRole('dialog', {
      name: '조회 월',
      exact: true
    });
    await expect(panel).toBeVisible();
    await expect(panel.getByRole('group', {
      name: '월 선택 방식',
      exact: true
    })).toHaveCount(0);
    const bounds = await panel.boundingBox();
    expect(bounds!.x).toBeGreaterThanOrEqual(0);
    expect(bounds!.x + bounds!.width).toBeLessThanOrEqual(width);
    await panel.getByRole('button', {
      name: '2027년 1월',
      exact: true
    }).click();
    await expect(monthButton).toHaveAccessibleName('조회 월: 2027년 1월');
    await expect(rows.first()).toContainText('납부완료');
    await previousMonth.click();
    await expect(monthButton).toHaveAccessibleName('조회 월: 2026년 12월');
    await page.getByRole('button', {
      name: '다음 달',
      exact: true
    }).click();
    await expect(page).toHaveURL(/startMonth=2027-01&endMonth=2027-01/);
    await expect(rows).toHaveCount(1);

    await page.getByRole('button', {
      name: '편집',
      exact: true
    }).click();
    await rows.first().getByRole('checkbox').check();
    await expect(page.getByRole('status').filter({
      hasText: '1세대 선택'
    })).toBeVisible();
    await page.getByRole('button', {
      name: '선택 다운로드',
      exact: true
    }).click();
    await expect(page.getByRole('region', {
      name: 'Excel 미리보기',
      exact: true
    }).getByRole('table')).toContainText('102동');
    await closeReportPreview(page);
    await expect(monthButton).toHaveAccessibleName('조회 월: 2027년 1월');
    if (width >= 768) {
      await expect(rows.first().getByRole('checkbox')).toBeChecked();
      await page.getByRole('button', {
        name: '완료',
        exact: true
      }).click();
    } else {
      await rows.first().click();
      await expect(page).toHaveURL(/monthly\/2027-01\/.*startMonth=2027-01&endMonth=2027-01/);
      await page.reload();
      await page.getByRole('link', {
        name: '뒤로가기',
        exact: true
      }).click();
      await expect(monthButton).toHaveAccessibleName('조회 월: 2027년 1월');
      await expect(rows).toHaveCount(1);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    expect(errors).toEqual([]);
  });
}

for (const [view, title] of [['transactions', '통장 거래'], ['expenses', '지출 내역']] as const) {
  for (const width of [1440, 320]) {
    test(`${title} 필터 ${width}px는 달력·통장과 검색·추가 조건·표시 개수를 구분한다`, async ({ page }) => {
      await page.setViewportSize({
        width,
        height: 900
      });
      await mockSettlement(page, undefined, 0, fixture);
      await page.goto(`${BASE}/banking/${view}?month=2026-11`);
      const filters = page.getByRole('region', {
        name: view === 'expenses' ? '지출 조회 조건' : '거래 조회 조건',
        exact: true
      });
      const date = filters.getByRole('button', {
        name: '조회 기간: 2026.11.01 ~ 2026.11.30',
        exact: true
      });
      const account = filters.getByRole('combobox', {
        name: '조회 통장',
        exact: true
      });
      const search = filters.getByRole('textbox', {
        name: '거래 검색',
        exact: true
      });
      const status = filters.getByRole('combobox', {
        name: view === 'expenses' ? '부담 동' : '처리 상태',
        exact: true
      });
      const size = filters.getByRole('combobox', {
        name: '표시 개수',
        exact: true
      });
      await expect(date).toBeVisible();
      await expect(account).toHaveText('전체 통장');
      await expect(status).toHaveText(view === 'expenses' ? '전체 동' : '모든 상태');
      await expect(size).toHaveText('10개씩 보기');
      await expect(filters.getByText('조회 기간 2026.11.01 ~ 2026.11.30', {
        exact: true
      })).toHaveCount(0);
      await expect(search.locator('..')).toHaveCSS('background-color', 'rgb(255, 255, 255)');
      const [dateBox, accountBox, searchBox, statusBox, sizeBox] = await Promise.all([
        date.boundingBox(),
        account.boundingBox(),
        search.locator('..').boundingBox(),
        status.locator('..').boundingBox(),
        size.locator('..').boundingBox()
      ]);
      expect(searchBox!.y).toBeGreaterThan(accountBox!.y + accountBox!.height);
      if (width >= 768) {
        expect(Math.abs(dateBox!.y + dateBox!.height / 2 - accountBox!.y - accountBox!.height / 2)).toBeLessThan(1);
        expect(statusBox!.x).toBeGreaterThan(searchBox!.x + searchBox!.width);
        expect(statusBox!.width).toBeGreaterThanOrEqual(150);
        expect(sizeBox!.x - statusBox!.x - statusBox!.width).toBeGreaterThanOrEqual(12);
      } else {
        expect(statusBox!.y).toBeGreaterThan(searchBox!.y);
        expect(sizeBox!.y - statusBox!.y - statusBox!.height).toBeGreaterThanOrEqual(12);
      }
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
      if (view === 'transactions') {
        const edit = page.getByRole('button', {
          name: '편집',
          exact: true
        });
        const toolbar = edit.locator('../..');
        await expect(toolbar).toHaveCSS('padding-top', '12px');
        await expect(toolbar).toHaveCSS('padding-bottom', '12px');
      }

      await status.click();
      await expect(status).toHaveAttribute('aria-expanded', 'true');
      const statusMenu = page.getByRole('listbox');
      await expect(statusMenu).toBeVisible();
      const menuBounds = (await statusMenu.boundingBox())!;
      expect(menuBounds.x).toBeGreaterThanOrEqual(0);
      expect(menuBounds.x + menuBounds.width).toBeLessThanOrEqual(width);
      if (width >= 768)
        expect(menuBounds.x + menuBounds.width).toBeLessThan(sizeBox!.x);
      await status.press('Escape');

      await account.click();
      await page.getByRole('option', {
        name: '하나은행 1234',
        exact: true
      }).click();
      await expect(page).toHaveURL(/month=2026-11&account=/);
      await expect(account).toHaveText('하나은행 1234');
      await size.click();
      await page.getByRole('option', {
        name: '20개씩 보기',
        exact: true
      }).click();
      await expect(size).toHaveText('20개씩 보기');
    });
  }
}

test('통장 거래 기간은 시작·종료 월 전체 날짜를 포함하고 경계 밖 거래를 제외한다', async ({ page }) => {
  await mockSettlement(page, {
    failure: false,
    wrongProperty: false
  }, 0, fixture);
  await page.goto(`${BASE}/banking/transactions?startDate=2026-11-01&endDate=2027-03-31`);
  const table = page.getByRole('table', {
    name: '통장 거래 내역',
    exact: true
  });
  await expect(table).toContainText('시작 월 입금');
  await expect(table).toContainText('종료 월 입금');
  await expect(table).not.toContainText('기간 이전');
  await expect(table).not.toContainText('기간 이후');
  await selectDateRange(page, '2026-11-02', '2027-03-30');
  await expect(table).not.toContainText('시작 월 입금');
  await expect(table).not.toContainText('종료 월 입금');
  await expect(page).toHaveURL(/startDate=2026-11-02&endDate=2027-03-30/);
  await expect(page.getByRole('button', {
    name: '조회 기간: 2026.11.02 ~ 2027.03.30',
    exact: true
  })).toBeVisible();
  await page.getByRole('button', {
    name: /^조회 기간:/
  }).click();
  const calendar = page.getByRole('dialog', {
    name: '조회 기간 선택',
    exact: true
  });
  await expect(calendar.getByRole('button', {
    name: '2027년 3월 29일',
    exact: true
  })).toHaveAttribute('aria-pressed', 'true');
  await expect(calendar.getByRole('button', {
    name: '2027년 3월 30일',
    exact: true
  })).toHaveAttribute('aria-pressed', 'true');
  await expect(calendar.getByRole('button', {
    name: '2027년 3월 31일',
    exact: true
  })).toHaveAttribute('aria-pressed', 'false');
  await page.keyboard.press('Escape');

});

test('월별 수납 보고서는 이전 기간 주소에서도 한 달만 PDF·PNG에 저장한다', async ({ page }) => {
  await mockSettlement(page, {
    failure: false,
    wrongProperty: false
  }, 0, fixture);
  await page.goto(`${BASE}/banking/monthly?startMonth=2026-11&endMonth=2027-03`);
  await page.getByRole('button', {
    name: '다운로드',
    exact: true
  }).click();
  const dialog = page.getByRole('dialog', {
    name: /월별 수납 현황/
  });
  await expect(dialog).toBeVisible();
  await dialog.getByRole('radio', {
    name: 'PDF',
    exact: true
  }).check();
  const pending = page.waitForEvent('download');
  await dialog.getByRole('button', {
    name: 'PDF 다운로드',
    exact: true
  }).click();
  const download = await pending;
  expect(download.suggestedFilename()).toMatch(/2027-03[^0-9]*\.pdf$/);
  const { getDocument } = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const task = getDocument({
    data: new Uint8Array(await readFile((await download.path())!)),
    useSystemFonts: false
  });
  const pdf = await task.promise;
  const pageCount = pdf.numPages;
  const content = await (await pdf.getPage(1)).getTextContent();
  const reportText = content.items.map((item) => 'str' in item ? item.str : '').join(' ');
  expect(reportText).toContain('2027년 3월');
  expect(reportText).not.toContain('2026년 11월');
  await task.destroy();
  await dialog.getByRole('radio', {
    name: '이미지 (PNG)',
    exact: true
  }).check();
  await expect(dialog.getByRole('img', {
    name: /미리보기/
  }).first()).toBeVisible();
  const image = page.waitForEvent('download');
  await dialog.getByRole('button', {
    name: '이미지 다운로드',
    exact: true
  }).click();
  expect((await image).suggestedFilename()).toMatch(pageCount === 1 ? /\.png$/ : /\.zip$/);
});

for (const width of [1440, 320]) {
  test(`동별 잔고 ${width}px는 한 달씩 조회하고 상세와 보고서도 같은 달을 유지한다`, async ({ page }) => {
    await page.setViewportSize({
      width,
      height: 1000
    });
    await mockSettlement(page);
    const requests: string[] = [];
    await page.route(`http://localhost:8080/api/properties/${SETTLEMENT_PROPERTY}/banking/balances*`, (route) => {
      if (route.request().method() === 'OPTIONS') return route.fallback();
      const url = new URL(route.request().url());
      requests.push(url.search);
      const data = settlementFixture().balances;
      data.month = url.searchParams.get('month') ?? '2026-10';
      data.startMonth = url.searchParams.get('startMonth') ?? data.month;
      data.accountId = url.searchParams.get('accountId');
      if (data.month === '2026-09') {
        data.buildings[0].startBalance = '80000';
        data.buildings[0].income = '20000';
        data.entries = [{
          id: settlementId(990),
          buildingId: settlementId(3),
          accountId: settlementId(2),
          date: '2026-09-05',
          time: null,
          label: '9월 입금',
          income: '20000',
          expense: '0'
        }];
      }
      return route.fulfill({
        json: data,
        headers: {
          'Access-Control-Allow-Origin': 'http://localhost:3100',
          'Access-Control-Allow-Credentials': 'true'
        }
      });
    });
    await page.goto(`${BASE}/banking/balances?startMonth=2026-09&endMonth=2026-10`);
    const monthButton = page.getByRole('button', {
      name: /^조회 월:/
    });
    const table = page.getByRole('table', {
      name: '동별 잔고',
      exact: true
    });
    await expect(monthButton).toHaveAccessibleName('조회 월: 2026년 10월');
    await expect(table).toContainText('40,000원');
    const buildingName = table.getByRole('cell', {
      name: '102동',
      exact: true
    });
    await expect(buildingName).toHaveCSS('text-decoration-line', 'none');
    await expect(buildingName).toHaveCSS('color', await table.getByText('40,000원', {
      exact: true
    }).evaluate((cell) => getComputedStyle(cell).color));
    await monthButton.click();
    const panel = page.getByRole('dialog', {
      name: '조회 월',
      exact: true
    });
    await expect(panel).toBeVisible();
    await expect(panel.getByRole('group', {
      name: '월 선택 방식',
      exact: true
    })).toHaveCount(0);
    await page.keyboard.press('Escape');
    await page.getByRole('button', {
      name: '이전 달',
      exact: true
    }).click();
    await expect(monthButton).toHaveAccessibleName('조회 월: 2026년 9월');
    await expect(table).toContainText('80,000원');
    await page.getByRole('button', {
      name: '다음 달',
      exact: true
    }).click();
    await expect(page).toHaveURL(/startMonth=2026-10&endMonth=2026-10/);
    await expect(table).toContainText('40,000원');
    expect(new Set(requests)).toEqual(new Set(['?month=2026-10', '?month=2026-09']));
    await page.reload();
    await expect(table).toContainText('40,000원');
    if (width < 768) {
      await page.getByRole('combobox', {
        name: '조회 통장',
        exact: true
      }).click();
      await page.getByRole('option', {
        name: /하나은행/
      }).click();
      await table.getByRole('row').filter({
        hasText: '102동'
      }).click();
      await expect(page.getByRole('table', {
        name: '동별 상세 원장',
        exact: true
      })).toContainText('동별 기타 입금');
      await page.reload();
      await page.getByRole('banner').getByRole('link', {
        name: '뒤로가기',
        exact: true
      }).click();
      await expect(page).toHaveURL((url) => url.searchParams.get('startMonth') === '2026-10' && url.searchParams.get('endMonth') === '2026-10' && url.searchParams.get('account') === settlementId(2));
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
      return;
    }
    await page.getByRole('button', {
      name: '다운로드',
      exact: true
    }).click();
    const dialog = page.getByRole('dialog', {
      name: /동별 입출금 내역/
    });
    await dialog.getByRole('radio', {
      name: 'PDF',
      exact: true
    }).check();
    const waiting = page.waitForEvent('download');
    await dialog.getByRole('button', {
      name: 'PDF 다운로드',
      exact: true
    }).click();
    const download = await waiting;
    expect(download.suggestedFilename()).toBe('모아빌라_동별입출금내역_2026-10.pdf');
    const { getDocument } = await import('pdfjs-dist/legacy/build/pdf.mjs');
    const task = getDocument({
      data: new Uint8Array(await readFile((await download.path())!)),
      useSystemFonts: false
    });
    const pdf = await task.promise;
    const content = await (await pdf.getPage(1)).getTextContent();
    const text = content.items.map((item) => 'str' in item ? item.str : '').join(' ');
    expect(text).toContain('모아빌라 동별 입출금 내역');
    expect(text).not.toContain('9월 입금');
    expect(text).toContain('2026년 10월');
    expect(text).toContain('동별 기타 입금');
    await task.destroy();
  });
}

test('지출 내역의 잔액은 동별 지출액과 구분하고 이후 은행·수동 입금을 역산한다', async ({ page }) => {
  await mockSettlement(page, undefined, 0, () => {
    const data = settlementFixture();
    const dates = ['2026-10-18', '2026-10-15', '2026-10-20', '2026-10-21'];
    data.banking.rows = data.banking.rows.map((row, index) => ({
      ...row,
      date: dates[index]
    }));
    return data;
  });
  await page.goto(`${BASE}/banking/expenses?startDate=2026-10-15&endDate=2026-10-15`);
  const table = page.getByRole('table', {
    name: '지출 내역',
    exact: true
  });
  await expect(table.getByRole('columnheader')).toHaveText(['거래일', '계정과목', '지출명', '지출액', '거래 후 잔액']);
  const expense = table.getByRole('row').filter({
    hasText: '전기요금'
  });
  await expect(expense).toContainText('12,000원');
  await expect(expense.getByText('80,000원', {
    exact: true
  })).toHaveAttribute('title', '통장 장부에서 계산한 잔액');
  await page.getByRole('textbox', {
    name: '거래 검색'
  }).fill('전기요금');
  await expect(expense).toContainText('80,000원');
});
