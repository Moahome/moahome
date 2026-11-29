import type {
  ResidentVehicle,
  VehicleReleaseInput
} from './vehicleApiTypes';

export type VisitStatus = 'SCHEDULED' | 'ACTIVE' | 'EXPIRED' | 'RELEASED';
export interface VisitorVehicle extends Omit<ResidentVehicle, 'residentId' | 'residentName' | 'status'> {
  startDate: string;
  allowedDays: number;
  endDate: string;
  startsAt: string;
  expiresAt: string;
  status: VisitStatus;
  generatedAt: string;
}
export interface VisitorVehicleListInput {
  status?: VisitStatus;
  unitId?: string;
  page: number;
  size: number;
}
export interface VisitorVehicleList {
  items: VisitorVehicle[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  generatedAt: string;
}
export interface VisitorVehicleSaveInput {
  requestId: string;
  expectedRevision?: number;
  plateNumber: string;
  unitId: string;
  startDate: string;
  allowedDays: number;
  model: string | null;
  color: string | null;
  memo: string | null;
}
export interface VisitorVehicleExtendInput extends VehicleReleaseInput {
  additionalDays: number;
}
export interface VisitorVehicleMutation {
  requestId: string;
  appliedRevision: number;
  replayed: boolean;
  vehicle: VisitorVehicle;
}
export interface VisitorVehicleDirectory {
  items: VisitorVehicle[];
  generatedAt: string;
}
