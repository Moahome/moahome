import {
  expect,
  type Locator,
  type Page
} from '@playwright/test';

/** 열린 달력에서 연도를 이동한 뒤 선택할 월을 찾습니다. */
async function pickMonth(calendar: Locator, value: string) {
  const yearButton = calendar.getByRole('button', {
    name: '연월 선택',
    exact: true
  });
  const currentYear = Number((await yearButton.innerText()).match(/\d{4}/)![0]);
  const targetYear = Number(value.slice(0, 4));
  for (let step = 0; step < Math.abs(targetYear - currentYear); step++) {
    await calendar.getByRole('button', {
      name: targetYear > currentYear ? '다음 연도' : '이전 연도',
      exact: true
    }).click();
  }
  await calendar.getByRole('button', {
    name: `${targetYear}년 ${Number(value.slice(5, 7))}월`,
    exact: true
  }).click();
}

/** 월 조회 화면은 월 달력을, 실제 거래 목록은 해당 월의 양 끝 날짜를 선택합니다. */
export async function selectMonthRange(page: Page, startMonth: string, endMonth = startMonth) {
  const trigger = page.getByRole('button', {
    name: /^조회 월:/
  });
  const dateTrigger = page.getByRole('button', {
    name: /^조회 기간:/
  });
  await expect(trigger.or(dateTrigger).first()).toBeVisible();
  if (!(await trigger.isVisible())) {
    const end = new Date(`${endMonth}-01T00:00:00Z`);
    end.setUTCMonth(end.getUTCMonth() + 1, 0);
    await selectDateRange(page, `${startMonth}-01`, end.toISOString().slice(0, 10));

    return;
  }
  await trigger.click();
  const calendar = page.getByRole('dialog', {
    name: /^조회 월(?: 선택)?$/
  });
  const modes = calendar.getByRole('group', {
    name: '월 선택 방식'
  });
  if (await modes.count()) {
    await modes.getByRole('button', {
      name: startMonth === endMonth ? '한 달' : '여러 달',
      exact: true
    }).click();
  }
  await pickMonth(calendar, startMonth);
  if (startMonth !== endMonth)
    await pickMonth(calendar, endMonth);
  await expect(calendar).toBeHidden();
}

/** 실제 거래는 달력 하나에 두 날짜를 입력하고 두 번째 날짜에서 바로 적용합니다. */
export async function selectDateRange(page: Page, startDate: string, endDate: string) {
  await page.getByRole('button', {
    name: /^조회 기간:/
  }).click();
  const calendar = page.getByRole('dialog', {
    name: '조회 기간 선택',
    exact: true
  });
  for (const date of [startDate, endDate]) {
    await calendar.getByRole('button', {
      name: '연월 선택',
      exact: true
    }).click();
    await pickMonth(calendar, date);
    await calendar.getByRole('button', {
      name: `${Number(date.slice(0, 4))}년 ${Number(date.slice(5, 7))}월 ${Number(date.slice(8))}일`,
      exact: true
    }).click();
  }
  await expect(calendar).toBeHidden();
}
