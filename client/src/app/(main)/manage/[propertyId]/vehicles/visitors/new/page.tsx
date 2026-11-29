import type { Metadata } from 'next';
import { VisitorVehicleEditorPage } from '@/screens/vehicle/visitor-vehicle-editor';

export const metadata: Metadata = {
  title: '방문 차량',
  robots: {
    index: false,
    follow: false
  }
};

export default async function Page({
  params
}: PageProps<'/manage/[propertyId]/vehicles/visitors/new'>) {
  const {
    propertyId
  } = await params;

  return (
    <VisitorVehicleEditorPage
      propertyId={propertyId}
    />
  );
}
