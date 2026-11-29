import type { Metadata } from 'next';
import { VehicleDetailPage } from '@/screens/vehicle/vehicle-detail';

export const metadata: Metadata = {
  title: '방문 차량 상세',
  robots: {
    index: false,
    follow: false
  }
};

export default async function Page({
  params
}: PageProps<'/manage/[propertyId]/vehicles/visitors/[vehicleId]'>) {
  const {
    propertyId, vehicleId
  } = await params;

  return (
    <VehicleDetailPage
      propertyId={propertyId}
      vehicleId={vehicleId}
      kind={'visitor'}
    />
  );
}
