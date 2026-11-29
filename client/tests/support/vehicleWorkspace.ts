import {
  type Page,
  type Route
} from '@playwright/test';
import type {
  ResidentVehicle,
  VehicleSaveInput
} from '../../src/features/vehicle-management';

export const PROPERTY = 'f5405dd1-42ea-4279-9302-812ffcc2d21b';
export const id = (value: number) => `00000000-0000-0000-0000-${String(value).padStart(12, '0')}`;
export const BASE = `/manage/${PROPERTY}/vehicles`;

export async function workspace(page: Page) {
  const state = {
    hasBuildings: true,
    buildings: [{
      id: id(100),
      name: '101동'
    }],
    writes: [] as { body: Record<string, unknown>; method: string; path: string }[],
    lostSave: false,
    lostRelease: false,
    failList: false,
    failDetail: false,
    rows: [vehicle(1), vehicle(2, 'RELEASED')]
  };
  const commands = new Map<string, { revision: number; id: string }>();
  await page.addInitScript(() => sessionStorage.setItem('moahome.mobile-splash.seen', '1'));
  await page.route('**/api/**', async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    async function json(body: unknown, status = 200) {
      await route.fulfill({
        status,
        contentType: 'application/json',
        headers: {
          'Access-Control-Allow-Origin': new URL(page.url() === 'about:blank' ? 'http://localhost:3100' : page.url()).origin,
          'Access-Control-Allow-Credentials': 'true',
          'Access-Control-Allow-Headers': 'Authorization, Content-Type, X-CSRF-TOKEN',
          'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE, OPTIONS'
        },
        body: JSON.stringify(body)
      });
    }
    if (request.method() === 'OPTIONS') return json({});
    if (path.endsWith('/csrf')) return json({
      csrfToken: 'test-csrf'
    });
    if (path.endsWith('/refresh')) return json({
      accessToken: 'test-access',
      tokenType: 'Bearer',
      accessExpiresAt: await page.evaluate(() => new Date(Date.now() + 3600000).toISOString())
    });
    if (path === '/api/users/me') return json({
      id: id(90),
      displayName: '차량 관리자',
      profileImageUrl: null,
      systemRole: 'USER',
      canCreateProperty: false,
      status: 'ACTIVE'
    });
    if (path.endsWith('/managed-properties')) return json({
      properties: [{
        propertyId: PROPERTY,
        name: '모아빌라',
        role: 'MANAGER'
      }]
    });
    if (path.endsWith('/resident-properties')) return json({
      properties: []
    });
    if (path.endsWith('/access-context') || path.endsWith('/management-context')) return json({
      propertyId: PROPERTY,
      name: '모아빌라',
      role: 'MANAGER',
      residentEligible: false
    });
    if (path.endsWith('/units')) return json({
      propertyId: PROPERTY,
      hasBuildings: state.hasBuildings,
      buildings: state.hasBuildings ? state.buildings : [],
      units: [101, 102].map((value) => ({
        id: id(value),
        buildingId: state.hasBuildings ? id(100) : null,
        unitNumber: String(value),
        displayName: null,
        floor: 1,
        status: 'ACTIVE'
      })),
      residentSummaries: null
    });
    if (path.endsWith('/residents')) return json({
      propertyId: PROPERTY,
      hasBuildings: state.hasBuildings,
      buildings: state.hasBuildings ? state.buildings : [],
      residents: [101, 102].map((unit) => ({
        id: id(unit + 100),
        name: unit === 101 ? '김주민' : '이주민',
        phoneLast4: null,
        unitId: id(unit),
        buildingId: state.hasBuildings ? id(100) : null,
        unitNumber: String(unit),
        relationType: 'FAMILY',
        representative: false,
        signupStatus: 'NOT_JOINED',
        serviceRole: null
      }))
    });
    if (path.includes('/resident-vehicles')) {
      if (request.method() === 'GET' && path.endsWith('/resident-vehicles')) {
        if (state.failList) return json({
          code: 'VEHICLE_SERVICE_UNAVAILABLE'
        }, 503);
        const status = url.searchParams.get('status') ?? 'ACTIVE';
        const unit = url.searchParams.get('unitId');
        const page = Number(url.searchParams.get('page'));
        const size = Number(url.searchParams.get('size'));
        const rows = state.rows.filter((row) => row.status === status && (!unit || row.unitId === unit));
        return json({
          items: rows.slice(page * size, (page + 1) * size),
          page,
          size,
          totalElements: rows.length,
          totalPages: Math.ceil(rows.length / size)
        });
      }
      const target = path.split('/resident-vehicles/')[1]?.split('/')[0];
      if (request.method() === 'GET') return state.failDetail ? json({
        code: 'VEHICLE_SERVICE_UNAVAILABLE'
      }, 503) : json(state.rows.find((row) => row.id === target));
      const input = request.postDataJSON() as VehicleSaveInput;
      state.writes.push({
        body: input as unknown as Record<string, unknown>,
        method: request.method(),
        path
      });
      const previous = commands.get(input.requestId);
      if (previous) return json({
        requestId: input.requestId,
        appliedRevision: previous.revision,
        replayed: true,
        vehicle: state.rows.find((row) => row.id === previous.id)
      });
      const releasing = path.endsWith('/release');
      let row = state.rows.find((item) => item.id === target);
      if (row && row.revision !== input.expectedRevision) return json({
        code: 'VEHICLE_VERSION_CONFLICT'
      }, 409);
      if (!row) {
        row = {
          ...vehicle(1),
          id: input.requestId
        };
        state.rows.push(row);
      }
      if (releasing) {
        row.status = 'RELEASED'; row.releasedAt = '2026-11-29T03:00:00Z';
      } else {
        Object.assign(row, input, {
          unitNumber: input.unitId === id(101) ? '101' : '102',
          residentName: input.residentId === id(201) ? '김주민' : input.residentId === id(202) ? '이주민' : null
        });
      }
      row.revision = target ? row.revision + 1 : 1;
      commands.set(input.requestId, {
        revision: row.revision,
        id: row.id
      });
      if ((releasing && state.lostRelease) || (!releasing && state.lostSave)) {
        state.lostSave = false; state.lostRelease = false;
        return route.abort('failed');
      }
      return json({
        requestId: input.requestId,
        appliedRevision: row.revision,
        replayed: false,
        vehicle: row
      });
    }
    return json({
      code: 'NOT_FOUND'
    }, 404);
  });

  return state;
}

export function vehicle(value: number, status: ResidentVehicle['status'] = 'ACTIVE'): ResidentVehicle {
  return {
    id: id(value),
    plateNumber: value === 1 ? '123가4567' : '234나5678',
    unitId: id(101),
    buildingId: id(100),
    buildingName: '101동',
    unitNumber: '101',
    residentId: id(201),
    residentName: '김주민',
    model: '쏘나타',
    color: '흰색',
    memo: null,
    needsReview: false,
    status,
    revision: 1,
    createdAt: '2026-11-29T01:00:00Z',
    updatedAt: '2026-11-29T01:00:00Z',
    releasedAt: status === 'RELEASED' ? '2026-11-29T02:00:00Z' : null
  };
}

export async function select(page: Page, name: string, option: string) {
  await page.getByRole('combobox', {
    name,
    exact: true
  }).click();
  await page.getByRole('option', {
    name: option,
    exact: true
  }).click();
}
