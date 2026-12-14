/** Domain models shared by the phone and wearable apps. */

export class Session {
  token: string = '';
  refreshToken: string = '';
  communityToken: string = '';
  mobile: string = '';
  communityUserId: string = '';
  memberId: string = '';
  iovUserId: string = '';
  nickname: string = '';
  avatarUrl: string = '';
  carId: string = '';
  vin: string = '';
  plate: string = '';
  carName: string = '';
  seriesName: string = '';
  seriesCode: string = '';
  netLinkCar: number = 1;
  isNev: boolean = false;
  featuresRaw: string = '';

  get loggedIn(): boolean {
    return this.communityToken.length > 0;
  }

  get iovReady(): boolean {
    return this.token.length > 0 && this.carId.length > 0 && this.iovUserId.length > 0;
  }

  get useMqttCondition(): boolean {
    return this.netLinkCar === 0 || this.isLaserEdition;
  }

  get isLaserEdition(): boolean {
    return this.seriesCode.indexOf('26CY2') >= 0 || this.seriesName.indexOf('26CY2') >= 0;
  }

  get displaySeries(): string {
    if (this.isLaserEdition) {
      return 'EZ-60 激光版';
    }
    if (this.seriesCode === 'J90K' || this.seriesName === 'J90K' || this.seriesName === 'Mazda EZ-60' ||
      this.seriesName === 'EZ-60') {
      return 'EZ-60';
    }
    return this.seriesName.length > 0 ? this.seriesName : 'EZ-60';
  }

  get displayName(): string {
    return this.carName.length > 0 ? this.carName : '我的爱车';
  }

  get accountName(): string {
    if (this.nickname.length > 0) {
      return this.nickname;
    }
    return this.maskedMobile.length > 0 ? this.maskedMobile : '未命名用户';
  }

  get maskedMobile(): string {
    if (this.mobile.length === 11) {
      return this.mobile.substring(0, 3) + '****' + this.mobile.substring(7);
    }
    return this.mobile;
  }
}

export class MemberVehicle {
  vin: string = '';
  seriesName: string = '';
  modelName: string = '';
  series: string = '';
  plate: string = '';
  isDefault: boolean = false;
  isOwner: boolean = false;
  isAuthorized: boolean = false;

  get supportsControl(): boolean {
    return this.isOwner || this.isAuthorized;
  }

  get displayTitle(): string {
    if (this.seriesName.indexOf('26CY2') >= 0 || this.series.indexOf('26CY2') >= 0) {
      return 'EZ-60 激光版';
    }
    if (this.seriesName.length > 0) {
      return this.seriesName;
    }
    if (this.modelName.length > 0) {
      return this.modelName;
    }
    if (this.series.length > 0) {
      return this.series;
    }
    return '未命名车辆';
  }

  get subtitle(): string {
    const parts: string[] = [];
    if (this.plate.length > 0) {
      parts.push(this.plate);
    }
    if (this.vin.length >= 6) {
      parts.push('VIN 尾号 ' + this.vin.substring(this.vin.length - 6));
    }
    return parts.join(' · ');
  }
}

export class HealthFlag {
  label: string;
  key: string;
  raw: number;

  constructor(label: string, key: string, raw: number) {
    this.label = label;
    this.key = key;
    this.raw = raw;
  }

  get active(): boolean {
    return this.raw !== 0;
  }
}

export class HealthFault {
  label: string;
  count: number;
  codes: string;

  constructor(label: string, count: number, codes: string) {
    this.label = label;
    this.count = count;
    this.codes = codes;
  }
}

export class TyreReading {
  label: string;
  kpa: number;
  warning: boolean;

  constructor(label: string, kpa: number, warning: boolean) {
    this.label = label;
    this.kpa = kpa;
    this.warning = warning;
  }
}

export class PackReading {
  cellMaxVolt: number = 0;
  cellMinVolt: number = 0;
  tempMax: number = 0;
  tempMin: number = 0;
  insulationKohm: number = 0;
  totalVolt: number = 0;
  totalCurrent: number = 0;
  auxVolt: number = 0;

  get hasData(): boolean {
    return this.cellMaxVolt > 0 || this.totalVolt > 0 || this.tempMax !== 0 || this.tempMin !== 0 ||
      this.auxVolt > 0;
  }
}

export class EngineReading {
  running: boolean = false;
  rpm: number = 0;
  runMileageKm: number = 0;
  waterTempC: number = 0;
  fuelPer100Km: number = 0;

  get hasData(): boolean {
    return this.running || this.rpm > 0 || this.runMileageKm > 0 || this.waterTempC !== 0 ||
      this.fuelPer100Km > 0;
  }
}

export class VehicleHealth {
  synced: boolean = false;
  maxAlarmLevel: number = -1;
  alarms: HealthFlag[] = [];
  faults: HealthFault[] = [];
  tyres: TyreReading[] = [];
  pack: PackReading | null = null;
  engine: EngineReading | null = null;
  maintainKm: number = 0;
  maintainDays: number = 0;

  get allClear(): boolean {
    for (let i = 0; i < this.alarms.length; i++) {
      if (this.alarms[i].active) {
        return false;
      }
    }
    for (let i = 0; i < this.faults.length; i++) {
      if (this.faults[i].count > 0) {
        return false;
      }
    }
    return true;
  }
}

export class VehicleSnapshot {
  socDsp: number = 0;
  remainedPowerMile: number = 0;
  remainedOilMile: number = -1;
  remainingFuel: number = -1;
  fuelLeftover: number = 0;
  totalOdometer: string = '—';
  preSetChargeSoc: number = 0;
  driverDoorLock: number = 0;
  passengerDoorLock: number = 0;
  leftRearDoorLock: number = 0;
  rightRearDoorLock: number = 0;
  diverWindow: number = 0;
  passengerWindow: number = 0;
  leftRearWindow: number = 0;
  rightRearWindow: number = 0;
  sunroof: number = 0;
  trunk: number = 0;
  energyTrunk: number = 0;
  airStatus: number = 0;
  airNestedStatus: number = 0;
  airConditioningSetTemperature: string = '';
  vehicleTemperature: string = '';
  frontReqWindLevel: number = 0;
  airConditioningHairRatings: number = 0;
  airConditioningHairDirection: number = 0;
  powerStatusFeedBack: number = 0;
  accStatus: number = 0;
  vehicleSpeed: number = 0;
  frontDefrosterSwitch: number = 0;
  rearDefrosterSwitch: number = 0;
  airPurifierStatus: number = 1;
  batteryChargeStatus: number = 0;
  chargeStatus: number = 0;
  acChargeGunConnectionState: number = 0;
  dcChargeGunConnectionState: number = 0;
  engineStatus: number = 0;
  validGps: number = 0;
  gpsTime: string = '—';
  address: string = '定位未同步';
  lat: number = 0;
  lng: number = 0;
  lfSeat: number = 0;
  rfSeat: number = 0;
  lfSeatVent: number = 0;
  rfSeatVent: number = 0;
  wheelHeat: number = 0;
  sentry: number = 0;
  sentryFromCloud: boolean = false;
  sentryLv: number = 1;
  valley: number = 0;
  acPlan: number = 0;
  acPlanText: string = '';
  valleyText: string = '';
  chargeReserveOn: boolean = false;
  chargeStartHm: string = '';
  chargeStopHm: string = '';
  chargeUntilFull: boolean = true;
  chargeTasksSynced: boolean = false;
  batteryHeatSynced: boolean = false;
  acPlanSynced: boolean = false;
  chargeTaskId: string = '';
  chargeWeeks: string = '1,2,3,4,5,6,7';
  batteryHeatOn: boolean = false;
  batteryHeatHm: string = '';
  batteryHeatTaskId: string = '';
  acPlanHm: string = '';
  acPlanTemp: string = '';
  acPlanTaskId: string = '';
  acPlanWeeks: string = '1,2,3,4,5,6,7';
  chargePower: string = '';
  remainChargeTime: string = '';
  leftAnteriorWindowDegree: number = 0;
  rightAnteriorWindowDegree: number = 0;
  leftRearWindowDegree: number = 0;
  rightRearWindowDegree: number = 0;
  health: VehicleHealth = new VehicleHealth();
  syncedAt: string = '尚未同步';
  stale: boolean = true;
  totalRangeMile: number = 0;

  get doorsLocked(): boolean {
    return this.driverDoorLock !== 1;
  }

  get windowsOpen(): boolean {
    return this.diverWindow === 1 || this.passengerWindow === 1 || this.leftRearWindow === 1 ||
      this.rightRearWindow === 1 || this.leftAnteriorWindowDegree >= 0.02 ||
      this.rightAnteriorWindowDegree >= 0.02 || this.leftRearWindowDegree >= 0.02 ||
      this.rightRearWindowDegree >= 0.02;
  }

  get windowsClosed(): boolean {
    return !this.windowsOpen;
  }

  get sunroofOpen(): boolean {
    return this.sunroof === 1;
  }

  get trunkOpen(): boolean {
    return this.trunk === 1 || (this.energyTrunk >= 1 && this.energyTrunk <= 4);
  }

  get moving(): boolean {
    return this.vehicleSpeed > 0;
  }

  get poweredOn(): boolean {
    return (this.powerStatusFeedBack >= 2 && this.powerStatusFeedBack <= 3) || this.accStatus === 1;
  }

  get airOn(): boolean {
    return this.airStatus === 1 || this.airNestedStatus === 1 || this.frontReqWindLevel !== 0 ||
      ((this.powerStatusFeedBack === 2 || this.powerStatusFeedBack === 3) && this.airConditioningHairRatings > 0);
  }

  get hasFuel(): boolean {
    return this.remainedOilMile >= 0;
  }

  get rangeText(): string {
    return this.totalRangeMile > 0 ? this.totalRangeMile.toString() : '—';
  }

  get fuelPercent(): number {
    if (!this.hasFuel) {
      return -1;
    }
    if (this.remainingFuel >= 0 && this.remainingFuel <= 100) {
      return this.remainingFuel;
    }
    if (this.fuelLeftover > 0 && this.fuelLeftover <= 100) {
      return Math.floor(this.fuelLeftover);
    }
    return -1;
  }

  get charging(): boolean {
    return this.batteryChargeStatus === 1;
  }

  get gunConnected(): boolean {
    return this.acChargeGunConnectionState === 1 || this.dcChargeGunConnectionState === 1 ||
      this.batteryChargeStatus === 4;
  }

  get chargeLabel(): string {
    if (this.charging) {
      return '充电中';
    }
    if (this.gunConnected && this.batteryChargeStatus === 0) {
      return '已插枪';
    }
    switch (this.batteryChargeStatus) {
      case 2: return '充电完成';
      case 3: return '充电结束';
      case 4: return '充电枪已连接';
      case 5: return '预约等待中';
      case 6: return '电池加热中';
      case 7: return '充电异常';
      case 8: return '放电枪已连接';
      case 9: return '放电中';
      default: return '未充电';
    }
  }

  get airTempText(): string {
    if (this.airConditioningSetTemperature.length === 0) {
      return '';
    }
    return parseValidAirTemp(this.airConditioningSetTemperature).toString();
  }

  get frontDefrostOn(): boolean {
    return this.frontDefrosterSwitch === 1;
  }

  get rearDefrostOn(): boolean {
    return this.rearDefrosterSwitch === 1;
  }

  get purifierOn(): boolean {
    return this.airPurifierStatus === 0;
  }

  get lfSeatUi(): number {
    return this.lfSeat >= 1 && this.lfSeat <= 3 ? this.lfSeat : 0;
  }

  get rfSeatUi(): number {
    return this.rfSeat >= 1 && this.rfSeat <= 3 ? this.rfSeat : 0;
  }

  get lfSeatVentUi(): number {
    return this.lfSeatVent >= 1 && this.lfSeatVent <= 3 ? this.lfSeatVent : 0;
  }

  get rfSeatVentUi(): number {
    return this.rfSeatVent >= 1 && this.rfSeatVent <= 3 ? this.rfSeatVent : 0;
  }

  get healthKnown(): boolean {
    return this.health.synced;
  }

  get healthOk(): boolean {
    return this.health.allClear;
  }

  get hasFix(): boolean {
    return this.lat !== 0 && this.lng !== 0;
  }

  /** Initial/synced A/C temperature shown by the UI (18..32). */
  resolvedAirTemp(): number {
    const setRaw = parseValidAirTemp(this.airConditioningSetTemperature);
    const setValid = this.airConditioningSetTemperature.trim().length > 0 ? setRaw : -1;
    const cabinValid = this.vehicleTemperature.trim().length > 0 ? parseValidAirTemp(this.vehicleTemperature) : -1;
    if (this.airOn) {
      if (setValid > 0) {
        return setValid;
      }
      if (cabinValid > 0) {
        return cabinValid;
      }
      return 24;
    }
    if (setValid > 0 && setValid < 32) {
      return setValid;
    }
    if (cabinValid > 0) {
      return cabinValid;
    }
    return 24;
  }
}

export function parseValidAirTemp(raw: string): number {
  let t = raw.trim();
  while (t.endsWith('°')) {
    t = t.substring(0, t.length - 1);
  }
  if (t.length === 0) {
    return 24;
  }
  if (t.toUpperCase() === 'LO') {
    return 18;
  }
  if (t.toUpperCase() === 'HI') {
    return 32;
  }
  let n = parseFloat(t);
  if (isNaN(n)) {
    return 24;
  }
  if (n === 254 || n === 255) {
    return 24;
  }
  if (n >= 150 && n <= 350) {
    n = n / 10;
  }
  if (n < 14 || n > 36) {
    return 24;
  }
  return Math.min(32, Math.max(18, Math.round(n)));
}

export function splitAirTemp(raw: string): string {
  return parseValidAirTemp(raw).toString();
}

/* ------------------------------------------------------------------------- */
/* Control commands                                                          */
/* ------------------------------------------------------------------------- */

export const CONFIRM_TAP: number = 0;
export const CONFIRM_HOLD: number = 1;
export const CONFIRM_PIN: number = 2;

export class CmdSpec {
  cloud: string;
  label: string;
  level: number;
  ble: string;
  bleCode: number;

  constructor(cloud: string, label: string, level: number, ble: string = '', bleCode: number = 0) {
    this.cloud = cloud;
    this.label = label;
    this.level = level;
    this.ble = ble;
    this.bleCode = bleCode;
  }

  get hasBle(): boolean {
    return this.ble.length > 0 && this.bleCode > 0;
  }
}

export const CMD = {
  LockDoor: new CmdSpec('LockDoor', '锁车', CONFIRM_TAP, 'lockCar', 16908800),
  UnLockDoor: new CmdSpec('UnLockDoor', '解锁', CONFIRM_TAP, 'unlockCar', 16908544),
  CloseWindow: new CmdSpec('CloseWindow', '关车窗', CONFIRM_TAP, 'raiseWindow', 16974592),
  OpenWindow: new CmdSpec('OpenWindow', '开车窗', CONFIRM_HOLD, 'downWindow', 16974848),
  WindowSlit: new CmdSpec('WindowSlit', '车窗留缝', CONFIRM_HOLD),
  CloseDormer: new CmdSpec('CloseDormer', '关遮阳帘', CONFIRM_TAP),
  OpenDormer: new CmdSpec('OpenDormer', '开遮阳帘', CONFIRM_TAP),
  CloseTrunk: new CmdSpec('CloseTrunk', '关尾门', CONFIRM_TAP, 'closeTrunk', 16843264),
  OpenTrunk: new CmdSpec('OpenTrunk', '开尾门', CONFIRM_HOLD, 'openTrunk', 16843008),
  RemoteSearchCar: new CmdSpec('RemoteSearchCar', '寻车', CONFIRM_TAP, 'searchCar', 17039616),
  FlashLight: new CmdSpec('FlashLight', '闪灯', CONFIRM_TAP),
  Whistle: new CmdSpec('Whistle', '鸣笛', CONFIRM_TAP),
  OpenAir: new CmdSpec('OpenAir', '开空调', CONFIRM_TAP),
  CloseAir: new CmdSpec('CloseAir', '关空调', CONFIRM_TAP),
  RearDefrostCtl: new CmdSpec('RearDefrostCtl', '后除霜', CONFIRM_TAP),
  OpenClosePurifier: new CmdSpec('OpenClosePurifier', '空气净化', CONFIRM_TAP),
  ReserveCycleOpenAir: new CmdSpec('ReserveCycleOpenAir', '预约空调', CONFIRM_TAP),
  CancelReserveCycleOpenAir: new CmdSpec('CancelReserveCycleOpenAir', '取消预约空调', CONFIRM_TAP),
  SeatHeating: new CmdSpec('SeatHeating', '座椅加热', CONFIRM_TAP),
  SeatVentilation: new CmdSpec('SeatVentilation', '座椅通风', CONFIRM_TAP),
  SteeringWheelHeating: new CmdSpec('SteeringWheelHeating', '方向盘加热', CONFIRM_TAP),
  UnlockKeyDriving: new CmdSpec('unlockKeyDriving', '无钥匙驾驶', CONFIRM_PIN),
  SetSentryMode: new CmdSpec('setSentryMode', '哨兵模式', CONFIRM_TAP),
  SetChargeSoc: new CmdSpec('SetChargeSoc', '充电上限', CONFIRM_TAP),
  ReserveCharge: new CmdSpec('ReserveCharge', '预约充电', CONFIRM_TAP),
  CancelReserve: new CmdSpec('CancelReserve', '取消预约充电', CONFIRM_TAP),
  ReservationBatteryHeating: new CmdSpec('ReservationBatteryHeating', '电池预热', CONFIRM_TAP),
  CancelReserveBatteryHeating: new CmdSpec('CancelReserveBatteryHeating', '取消电池预热', CONFIRM_TAP),
  StartEngine: new CmdSpec('startEngine', '远程启动', CONFIRM_HOLD, 'startEngine', 17105152),
  StopEngine: new CmdSpec('stopEngine', '远程熄火', CONFIRM_TAP, 'stopEngine', 17105408),
  RemotePreWake: new CmdSpec('remotePreWakeCtl', '预唤醒', CONFIRM_TAP),
  UpCarCondition: new CmdSpec('UpCarCondition', '刷新车况', CONFIRM_TAP),
  UnlockChargingGun: new CmdSpec('unlockChargingGun', '慢充枪解锁', CONFIRM_HOLD)
};

export class ControlRequest {
  cmd: CmdSpec;
  args: Map<string, string>;
  pin: string;

  constructor(cmd: CmdSpec, args: Map<string, string> = new Map<string, string>(), pin: string = '') {
    this.cmd = cmd;
    this.args = args;
    this.pin = pin;
  }
}

/* ------------------------------------------------------------------------- */
/* Appearance                                                                */
/* ------------------------------------------------------------------------- */

export class Palette {
  isDark: boolean = true;
  live: string = '#00D2E6';
  accent2: string = '#3B82F6';
  ink: string = '#38E8FF';
  bg: string = '#090C11';
  bgTop: string = '#0E141C';
  card: string = '#121821';
  card2: string = '#18202B';
  text: string = '#EDF2F7';
  text2: string = '#9AA6B5';
  text3: string = '#64707F';
  line: string = '#223040';
  positive: string = '#34D399';
  attn: string = '#FBBF24';
  alert: string = '#F87171';
  onLive: string = '#03151A';
}

export const THEME_NAMES: string[] = ['极光座舱', '魂动赤曜', '暗夜紫晶', '钛影极黑', '车漆共生'];
export const THEME_IDS: string[] = ['cyber', 'crimson', 'nebula', 'stealth', 'paint'];

export function paletteFor(themeId: string, dark: boolean): Palette {
  const p = new Palette();
  p.isDark = dark;
  if (!dark) {
    p.bg = '#F2F5F9';
    p.bgTop = '#FFFFFF';
    p.card = '#FFFFFF';
    p.card2 = '#EDF1F6';
    p.text = '#101820';
    p.text2 = '#5A6776';
    p.text3 = '#8A95A3';
    p.line = '#DCE3EC';
  }
  switch (themeId) {
    case 'crimson':
      p.live = '#E1263B';
      p.accent2 = '#FB7185';
      p.ink = dark ? '#FF6B7B' : '#BE1226';
      break;
    case 'nebula':
      p.live = '#9333EA';
      p.accent2 = '#C084FC';
      p.ink = dark ? '#C4B5FD' : '#7E22CE';
      break;
    case 'stealth':
      p.live = '#10B981';
      p.accent2 = '#06B6D4';
      p.ink = dark ? '#34D399' : '#059669';
      break;
    case 'paint':
      p.live = '#A8121F';
      p.accent2 = '#D6DDE6';
      p.ink = dark ? '#FF8896' : '#8E0F1A';
      break;
    default:
      p.live = '#00D2E6';
      p.accent2 = '#3B82F6';
      p.ink = dark ? '#38E8FF' : '#0284C7';
      break;
  }
  return p;
}
