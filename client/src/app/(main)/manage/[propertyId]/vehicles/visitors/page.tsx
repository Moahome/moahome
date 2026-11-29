import type { Metadata } from 'next';
import { VisitorVehicleListPage } from '@/screens/vehicle/visitor-vehicle-list';

export const metadata: Metadata = {
  title: '방문 차량',
  robots: {
    index: false,
    follow: false
  }
};

export default async function Page({
  params
}: PageProps<'/manage/[propertyId]/vehicles/visitors'>) {
  const {
    propertyId
  } = await params;

  return (
    <VisitorVehicleListPage
      propertyId={propertyId}
    />
  );
}
