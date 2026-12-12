import { MANAGEMENT_NAVIGATION } from '../_constants/managementNavigation';

/** 하위 상세 경로와 이전 수납 주소도 현재 관리 메뉴의 그룹으로 찾습니다. */
export function getActiveManagementGroup(propertyId: string, pathname: string) {
  const basePath = `/manage/${propertyId}/`;

  return MANAGEMENT_NAVIGATION.find((item) => 'children' in item && (
    item.children.some((child) => pathname === basePath + child.path || pathname.startsWith(`${basePath}${child.path}/`))
    || (item.id === 'banking' && (pathname.startsWith(`${basePath}banking/`) || pathname.startsWith(`${basePath}payments/`)))
  ))?.id;
}
