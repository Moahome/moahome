import type { Metadata } from 'next';
import { ResidentVehicleEditorPage } from '@/screens/vehicle/resident-vehicle-editor';

export const metadata: Metadata = {
  title: '주민 차량',
  robots: {
    index: false,
    follow: false
  }
};

export default async function Page({
  params
}: PageProps<'/manage/[propertyId]/vehicles/new'>) {
  const {
    propertyId
  } = await params;

  return (
    <ResidentVehicleEditorPage
      propertyId={propertyId}
    />
  );
}
