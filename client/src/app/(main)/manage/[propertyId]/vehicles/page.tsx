import type { Metadata } from 'next';
import { ResidentVehicleListPage } from '@/screens/vehicle/resident-vehicle-list';

export const metadata: Metadata = {
  title: '주민 차량',
  robots: {
    index: false,
    follow: false
  }
};

export default async function Page({
  params
}: PageProps<'/manage/[propertyId]/vehicles'>) {
  const {
    propertyId
  } = await params;

  return (
    <ResidentVehicleListPage
      propertyId={propertyId}
    />
  );
}
