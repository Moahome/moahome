import {
  expect,
  test
} from '@playwright/test';
import {
  clearSession,
  setSession
} from '../src/entities/session';
import {
  getVisitorVehicles,
  getVisitorVehicleDirectory,
  getVisitorVehicle,
  saveVisitorVehicle,
  extendVisitorVehicle,
  releaseVisitorVehicle,
  validateVisitExtension,
  getVisitToday,
  addVisitDays,
  getVisitStatus
} from '../src/features/vehicle-management';
import {
  validateVisitor,
  initialVisitorValues
} from '../src/screens/vehicle/visitor-vehicle-editor/model/visitorForm';
import { visit } from './support/visitorWorkspace';
import {
  id,
  PROPERTY
} from './support/vehicleWorkspace';

const originalFetch = globalThis.fetch;
const originalWindow = Object.getOwnPropertyDescriptor(globalThis, 'window');
const originalApiHost = process.env.NEXT_PUBLIC_API_HOST;

test.beforeEach(() => {
  process.env.NEXT_PUBLIC_API_HOST = 'http://localhost:8080';
  Object.defineProperty(globalThis, 'window', {
    value: {},
    configurable: true
  });
  setSession({
    accessToken: 'test-access',
    tokenType: 'Bearer',
    csrfToken: 'test-csrf',
    accessExpiresAt: new Date(Date.now() + 3600000).toISOString()
  });
});

test.afterEach(() => {
  clearSession();
  globalThis.fetch = originalFetch;
  if (originalWindow) Object.defineProperty(globalThis, 'window', originalWindow);
  else Reflect.deleteProperty(globalThis, 'window');
  if (originalApiHost === undefined) delete process.env.NEXT_PUBLIC_API_HOST;
  else process.env.NEXT_PUBLIC_API_HOST = originalApiHost;
});

test('방문 기간은 한국 첫날을 포함하고 월말·윤년·자정 경계에서 상태를 구분', () => {
  expect(addVisitDays('2026-11-29', 2)).toBe('2026-12-01');
  expect(addVisitDays('2028-02-28', 1)).toBe('2028-02-29');
  expect(addVisitDays('2026-12-31', 1)).toBe('2027-01-01');
  expect(addVisitDays('2026-02-30', 1)).toBe('');
  expect(getVisitToday(Date.parse('2026-11-29T14:59:59Z'))).toBe('2026-11-29');
  expect(getVisitToday(Date.parse('2026-11-29T15:00:00Z'))).toBe('2026-11-30');
  const row = visit();
  expect(getVisitStatus(row, '2026-11-28')).toBe('SCHEDULED');
  expect(getVisitStatus(row, '2026-12-01')).toBe('ACTIVE');
  expect(getVisitStatus(row, '2026-12-02')).toBe('EXPIRED');
  expect(getVisitStatus({
    ...row,
    releasedAt: row.createdAt
  }, '2026-11-28')).toBe('RELEASED');
});

test('방문 입력은 과거 시작·일수 범위·시작 후 첫날 변경·이미 끝난 기간과 잘못된 소속을 거부', () => {
  const row = visit();
  const values = initialVisitorValues(row);
  expect(validateVisitor(values, [row.unitId], '2026-11-29', row)).toEqual({});
  expect(validateVisitor({
    ...values,
    startDate: '2026-11-28'
  }, [row.unitId], '2026-11-29')).toHaveProperty('startDate');
  expect(validateVisitor({
    ...values,
    startDate: '2026-11-30'
  }, [row.unitId], '2026-11-29', row)).toHaveProperty('startDate');
  expect(validateVisitor({
    ...values,
    startDate: '2026-02-30'
  }, [row.unitId], '2026-01-01')).toHaveProperty('startDate');
  for (const allowedDays of ['0', '366', '1.5', '1e2', '']) {
    expect(validateVisitor({
      ...values,
      allowedDays
    }, [row.unitId], '2026-11-29')).toHaveProperty('allowedDays');
  }
  expect(validateVisitor({
    ...values,
    allowedDays: '1'
  }, [row.unitId], '2026-11-30', row)).toHaveProperty('allowedDays');
  expect(validateVisitor(values, [], '2026-11-29', row)).toHaveProperty('unitId');
  expect(validateVisitExtension('2', 363)).toBe('');
  expect(validateVisitExtension('3', 363)).toContain('1~2일');
});

test('방문 목록·상세는 인증하고 날짜·응답 상태·개인정보·식별자 불일치를 거부', async () => {
  const row = visit();
  let authorization = '';
  const valid = {
    items: [row],
    page: 0,
    size: 100,
    totalElements: 1,
    totalPages: 1,
    generatedAt: row.generatedAt
  };
  let response: unknown = valid;
  globalThis.fetch = async (_input, init) => {
    authorization = new Headers(init?.headers).get('Authorization') ?? '';
    return Response.json(response);
  };
  await getVisitorVehicles(PROPERTY, {
    page: 0,
    size: 100
  });
  expect(authorization).toBe('Bearer test-access');
  for (const bad of [
    {
      ...row,
      endDate: '2026-12-02'
    }, {
      ...row,
      status: 'EXPIRED'
    },
    {
      ...row,
      expiresAt: '2026-12-01T23:59:59+09:00'
    }, {
      ...row,
      allowedDays: 0
    },
    {
      ...row,
      startDate: '2026-02-30'
    }, {
      ...row,
      generatedAt: null
    },
    {
      ...row,
      plateHmac: 'secret'
    }, {
      ...row,
      residentId: id(88)
    }, {
      ...row,
      phone: 'private'
    }
  ]) {
    response = {
      ...valid,
      items: [bad]
    };
    await expect(getVisitorVehicles(PROPERTY, {
      page: 0,
      size: 100
    })).rejects.toMatchObject({
      code: 'INVALID_RESPONSE'
    });
  }
  response = {
    ...valid,
    items: []
  };
  await expect(getVisitorVehicles(PROPERTY, {
    page: 0,
    size: 100
  })).rejects.toMatchObject({
    code: 'INVALID_RESPONSE'
  });
  response = row;
  await expect(getVisitorVehicle(PROPERTY, id(88))).rejects.toMatchObject({
    code: 'INVALID_RESPONSE'
  });
});

test('전체 페이지를 읽어 검색에 사용하며 조회 중 누락·중복·날짜 경계 변경을 성공으로 처리하지 않음', async () => {
  const rows = Array.from({
    length: 101
  }, (_, index) => visit(index + 1));
  let mode = '';
  const requests: string[] = [];
  globalThis.fetch = async (input) => {
    const url = new URL(String(input));
    requests.push(url.search);
    const page = Number(url.searchParams.get('page'));
    const items = page === 0 ? rows.slice(0, 100) : mode === 'duplicate' ? [rows[0]] : [rows[100]];
    const generatedAt = page > 0 && mode === 'date' ? '2026-11-30T00:00:00+09:00' : page > 0 ? '2026-11-29T03:00:01Z' : rows[0].generatedAt;
    return Response.json({
      items: items.map((row) => ({
        ...row,
        generatedAt
      })),
      page,
      size: 100,
      totalElements: page > 0 && mode === 'total' ? 102 : 101,
      totalPages: 2,
      generatedAt
    });
  };
  const directory = await getVisitorVehicleDirectory(PROPERTY);
  expect(directory.items).toHaveLength(101);
  expect(directory.generatedAt).toBe('2026-11-29T03:00:01Z');
  expect(requests).toHaveLength(2);
  for (mode of ['duplicate', 'total', 'date']) {
    await expect(getVisitorVehicleDirectory(PROPERTY)).rejects.toMatchObject({
      code: 'INVALID_RESPONSE'
    });
  }
});

test('등록·정정·연장·해제는 원 요청을 전달하고 재시도의 적용 버전과 현재 버전을 구분', async () => {
  const row = visit();
  const input = {
    requestId: id(77),
    expectedRevision: 1,
    plateNumber: row.plateNumber,
    unitId: row.unitId,
    startDate: row.startDate,
    allowedDays: row.allowedDays,
    model: null,
    color: null,
    memo: null
  };
  const writes: {url: string; method: string; body: unknown}[] = [];
  globalThis.fetch = async (url, init) => {
    const body = JSON.parse(String(init?.body));
    writes.push({
      url: String(url),
      method: init!.method!,
      body
    });
    return Response.json({
      requestId: body.requestId,
      appliedRevision: 2,
      replayed: true,
      vehicle: {
        ...row,
        id: String(url).endsWith('/visitor-vehicles') ? body.requestId : row.id,
        revision: 3
      }
    });
  };
  expect((await saveVisitorVehicle(PROPERTY, undefined, input)).appliedRevision).toBe(2);
  await saveVisitorVehicle(PROPERTY, row.id, input);
  const extend = {
    requestId: id(78),
    expectedRevision: 1,
    additionalDays: 2
  };
  await extendVisitorVehicle(PROPERTY, row.id, extend);
  await releaseVisitorVehicle(PROPERTY, row.id, {
    requestId: id(79),
    expectedRevision: 1
  });
  expect(writes.map((write) => write.method)).toEqual(['POST', 'PUT', 'POST', 'POST']);
  expect(writes[0].body).toEqual(input);
  expect(writes[2].body).toEqual(extend);
  globalThis.fetch = async () => Response.json({
    requestId: id(99),
    appliedRevision: 2,
    replayed: true,
    vehicle: {
      ...row,
      revision: 3
    }
  });
  await expect(extendVisitorVehicle(PROPERTY, row.id, extend)).rejects.toMatchObject({
    code: 'INVALID_RESPONSE'
  });
});
