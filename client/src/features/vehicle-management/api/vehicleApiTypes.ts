export type VehicleStatus = 'ACTIVE' | 'RELEASED';

export interface ResidentVehicle {
  id: string;
  plateNumber: string;
  unitId: string;
  buildingId: string | null;
  buildingName: string | null;
  unitNumber: string | null;
  residentId: string | null;
  residentName: string | null;
  needsReview: boolean;
  model: string | null;
  color: string | null;
  memo: string | null;
  status: VehicleStatus;
  revision: number;
  createdAt: string;
  updatedAt: string;
  releasedAt: string | null;
}

export interface VehicleList {
  items: ResidentVehicle[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface VehicleListInput {
  status: VehicleStatus;
  unitId?: string;
  page: number;
  size: number;
}

export interface VehicleSaveInput {
  requestId: string;
  expectedRevision?: number;
  plateNumber: string;
  unitId: string;
  residentId: string | null;
  model: string | null;
  color: string | null;
  memo: string | null;
}

export interface VehicleReleaseInput {
  requestId: string;
  expectedRevision: number;
}

export interface VehicleMutation {
  requestId: string;
  appliedRevision: number;
  replayed: boolean;
  vehicle: ResidentVehicle;
}
