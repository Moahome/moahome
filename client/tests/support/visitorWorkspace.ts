import type { Page } from '@playwright/test';
import type { VisitorVehicle } from '../../src/features/vehicle-management';
import {
  workspace,
  id,
  PROPERTY
} from './vehicleWorkspace';
export const VISITOR_BASE = `/manage/${PROPERTY}/vehicles/visitors`;
export const VISIT_NOW = new Date('2026-11-29T03:00:00Z');

function dateAfter(date: string, days: number) {
  return new Date(Date.parse(`${date}T00:00:00Z`) + days * 86400000).toISOString().slice(0, 10);
}

export function visit(value = 1, startDate = '2026-11-29', allowedDays = 3): VisitorVehicle {
  return {
    id: id(value),
    plateNumber: `12가${4566 + value}`,
    unitId: id(101),
    buildingId: id(100),
    buildingName: '101동',
    unitNumber: '101',
    needsReview: false,
    model: '쏘나타',
    color: '흰색',
    memo: null,
    startDate,
    allowedDays,
    endDate: dateAfter(startDate, allowedDays - 1),
    startsAt: `${startDate}T00:00:00+09:00`,
    expiresAt: `${dateAfter(startDate, allowedDays)}T00:00:00+09:00`,
    status: 'ACTIVE',
    revision: 1,
    createdAt: '2026-11-29T01:00:00Z',
    updatedAt: '2026-11-29T01:00:00Z',
    releasedAt: null,
    generatedAt: VISIT_NOW.toISOString()
  };
}

export async function visitorWorkspace(page: Page, now = VISIT_NOW) {
  const common = await workspace(page);
  await page.clock.install({
    time: now
  });
  const state = {
    rows: [visit(), visit(2, '2026-12-02', 2), visit(3, '2026-11-27', 1), {
      ...visit(4),
      releasedAt: '2026-11-29T02:00:00Z'
    }],
    writes: [] as {path: string; body: Record<string, unknown>}[],
    lostAction: '',
    failList: false,
    overlap: false,
    common
  };
  const commands = new Map<string, {id: string; revision: number}>();
  function view(row: VisitorVehicle) {
    const now = new Date();
    return {
      ...row,
      endDate: dateAfter(row.startDate, row.allowedDays - 1),
      startsAt: `${row.startDate}T00:00:00+09:00`,
      expiresAt: `${dateAfter(row.startDate, row.allowedDays)}T00:00:00+09:00`,
      status: row.releasedAt ? 'RELEASED' : now < new Date(`${row.startDate}T00:00:00+09:00`) ? 'SCHEDULED' : now >= new Date(`${dateAfter(row.startDate, row.allowedDays)}T00:00:00+09:00`) ? 'EXPIRED' : 'ACTIVE',
      generatedAt: now.toISOString()
    };
  }
  // Test runtime Date is independent of the browser clock; read its fixed/advanced time for each mocked server response.
  let browserNow = now.getTime();
  await page.route('**/api/properties/*/visitor-vehicles**', async (route) => {
    browserNow = await page.evaluate(() => Date.now());
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    const json = (body: unknown, status = 200) => route.fulfill({
      status,
      contentType: 'application/json',
      headers: {
        'Access-Control-Allow-Origin': new URL(page.url()).origin,
        'Access-Control-Allow-Credentials': 'true',
        'Access-Control-Allow-Headers': 'Authorization, Content-Type, X-CSRF-TOKEN',
        'Access-Control-Allow-Methods': 'GET, POST, PUT, OPTIONS'
      },
      body: JSON.stringify(body)
    });
    const response = (row: VisitorVehicle) => {
      const value = view(row);
      value.generatedAt = new Date(browserNow).toISOString();
      value.status = row.releasedAt ? 'RELEASED' : browserNow < Date.parse(value.startsAt) ? 'SCHEDULED' : browserNow >= Date.parse(value.expiresAt) ? 'EXPIRED' : 'ACTIVE';
      return value;
    };
    if (request.method() === 'OPTIONS') return json({});
    if (request.method() === 'GET' && path.endsWith('/visitor-vehicles')) {
      if (state.failList) return json({
        code: 'VEHICLE_SERVICE_UNAVAILABLE'
      }, 503);
      const pageNumber = Number(url.searchParams.get('page'));
      const size = Number(url.searchParams.get('size'));
      const rows = state.rows.map(response).filter((row) => !url.searchParams.get('status') || row.status === url.searchParams.get('status'));
      return json({
        items: rows.slice(pageNumber * size, (pageNumber + 1) * size),
        page: pageNumber,
        size,
        totalElements: rows.length,
        totalPages: Math.ceil(rows.length / size),
        generatedAt: new Date(browserNow).toISOString()
      });
    }
    const target = path.split('/visitor-vehicles/')[1]?.split('/')[0];
    let row = state.rows.find((item) => item.id === target);
    if (request.method() === 'GET') return json(row ? response(row) : {
      code: 'VISITOR_VEHICLE_NOT_FOUND'
    }, row ? 200 : 404);
    const input = request.postDataJSON();
    state.writes.push({
      path,
      body: input
    });
    const previous = commands.get(input.requestId);
    if (previous) return json({
      requestId: input.requestId,
      appliedRevision: previous.revision,
      replayed: true,
      vehicle: response(state.rows.find((item) => item.id === previous.id)!)
    });
    if (state.overlap && !path.endsWith('/release')) return json({
      code: 'VISITOR_VEHICLE_PERIOD_OVERLAP'
    }, 409);
    if (row && row.revision !== input.expectedRevision) return json({
      code: 'VEHICLE_VERSION_CONFLICT'
    }, 409);
    const action = path.endsWith('/release') ? 'release' : path.endsWith('/extend') ? 'extend' : 'save';
    if (!row) {
      row = {
        ...visit(),
        id: input.requestId
      };
      state.rows.push(row);
    }
    if (action === 'release') row.releasedAt = new Date(browserNow).toISOString();
    else if (action === 'extend') row.allowedDays += input.additionalDays;
    else Object.assign(row, {
      plateNumber: input.plateNumber,
      unitId: input.unitId,
      startDate: input.startDate,
      allowedDays: input.allowedDays,
      model: input.model,
      color: input.color,
      memo: input.memo,
      unitNumber: input.unitId === id(101) ? '101' : '102'
    });
    row.revision = target ? row.revision + 1 : 1;
    commands.set(input.requestId, {
      id: row.id,
      revision: row.revision
    });
    if (state.lostAction === action) {
      state.lostAction = '';
      return route.abort('failed');
    }
    return json({
      requestId: input.requestId,
      appliedRevision: row.revision,
      replayed: false,
      vehicle: response(row)
    });
  });
  return state;
}
