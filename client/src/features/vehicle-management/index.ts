export {
  getVehicles,
  getVehicleDirectory,
  getVehicle,
  saveVehicle,
  releaseVehicle
} from './api/vehicleApi';
export type {
  ResidentVehicle,
  VehicleStatus,
  VehicleList,
  VehicleListInput,
  VehicleSaveInput,
  VehicleReleaseInput
} from './api/vehicleApiTypes';
export {
  isVehicleResultUncertain,
  getVehicleError
} from './model/vehicleError';

export {
  getVisitorVehicles, getVisitorVehicleDirectory, getVisitorVehicle, saveVisitorVehicle, extendVisitorVehicle, releaseVisitorVehicle
} from './api/visitorVehicleApi';
export type {
  VisitorVehicle, VisitStatus, VisitorVehicleList, VisitorVehicleListInput, VisitorVehicleSaveInput, VisitorVehicleExtendInput
} from './api/visitorVehicleApiTypes';
export {
  getVisitToday, addVisitDays, getVisitStatus, getVisitorError, validateVisitExtension
} from './model/visitPeriod';
export {
  useVisitDate
} from './model/useVisitDate';

export type {
  VehicleKind
} from './model/vehicleDetailTypes';
export {
  useVehicleNavigation
} from './model/useVehicleNavigation';
export {
  VehicleDetails
} from './ui/vehicleDetails';
