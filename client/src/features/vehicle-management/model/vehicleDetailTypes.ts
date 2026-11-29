import type { VehicleReleaseInput } from '../api/vehicleApiTypes';
import type { VisitorVehicleExtendInput } from '../api/visitorVehicleApiTypes';

export type VehicleKind = 'resident' | 'visitor';
export interface VehicleDetailField {
  label: string;
  value: string;
}

export type VehicleDetailCommand =
  | { action: 'release'; input: VehicleReleaseInput }
  | { action: 'extend'; input: VisitorVehicleExtendInput };
