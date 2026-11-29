import { getUnitLabel } from '@/entities/property';
import type { ResidentVehicle } from '@/features/vehicle-management';

/** 번호의 공백·영문 대소문자를 구분하지 않고 전체 차량에서 검색한 다음 페이지를 나눕니다. */
export function getVehicleListView(rows: ResidentVehicle[], query: string, buildingId: string, page: number, size: number) {
  const normalized = query.normalize('NFC').replace(/\s/gu, '').toLocaleLowerCase();
  const filtered = rows.filter((row) => {
    if (buildingId && row.buildingId !== buildingId) {
      return false;
    }
    const unit = row.unitNumber ? getUnitLabel({
      unitNumber: row.unitNumber,
      displayName: null
    }) : '';
    const text = [row.plateNumber, row.buildingName, unit, row.residentName, row.model, row.color]
      .filter(Boolean).join('').normalize('NFC').replace(/\s/gu, '').toLocaleLowerCase();

    return text.includes(normalized);
  });
  const pageCount = Math.max(1, Math.ceil(filtered.length / size));
  const currentPage = Math.min(page, pageCount);

  return {
    rows: filtered.slice((currentPage - 1) * size, currentPage * size),
    total: filtered.length,
    pageCount,
    currentPage
  };
}
