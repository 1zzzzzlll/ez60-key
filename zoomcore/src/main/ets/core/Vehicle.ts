/**
 * `car/data` → VehicleSnapshot mapping, battery task merge and GB/T 32960
 * health decoding, ported 1:1 from the Android client (VehicleRepository.kt).
 */

import {
  VehicleSnapshot, VehicleHealth, HealthFlag, HealthFault, TyreReading, PackReading, EngineReading,
  ControlRequest
} from './Models';
import {
  JsonObject, dataList, deepDouble, deepInt, deepStr, hasAnyKey, hmOf, int, obj, nowHms,
  parseJson, str, strAny, unwrapData, unwrapDeep
} from './Json';
import { base64ToBytes } from './Algorithms';

export const WINDOW_CLOSE: number = 0;
export const WINDOW_OPEN: number = 1;
export const DOOR_LOCKED: number = 0;
export const DOOR_UNLOCKED: number = 1;
export const PURIFIER_ON: number = 0;
export const PURIFIER_OFF: number = 1;

export const ALARM_FLAGS: string[][] = [
  ['batteryAlarm', '电池高温报警'],
  ['temperatureDifferenceAlarm', '温度差异报警'],
  ['batteryConsistencyDifferenceAlarm', '单体一致性差报警'],
  ['insulationAlarm', '绝缘报警'],
  ['socLowAlarm', 'SOC 低报警'],
  ['socHighAlarm', 'SOC 过高报警'],
  ['socJumpAlarm', 'SOC 跳变报警'],
  ['singleBatteryOverVoltageAlarm', '单体过压报警'],
  ['singleBatteryUnderVoltageAlarm', '单体欠压报警'],
  ['batteryVoltageError', '电池电压异常'],
  ['vehicleStorageDeviceOvervoltageAlarm', '储能装置过压报警'],
  ['vehicleStorageDeviceUndervoltageAlarm', '储能装置欠压报警'],
  ['vehiclePureDeviceTypeOvercharge', '储能装置过充报警'],
  ['rechargeableStorageDeviceMismatchAlarm', '储能系统不匹配报警'],
  ['driveMotorTemperatureAlarm', '驱动电机温度报警'],
  ['driveMotorControllerTemperatureAlarm', '电机控制器温度报警'],
  ['dcdcStatusAlarm', 'DC-DC 状态报警'],
  ['dcdcTemperatureAlarm', 'DC-DC 温度报警'],
  ['highVoltageInterlockStateAlarm', '高压互锁报警'],
  ['brakeSystemAlarm', '制动系统报警']
];

class GbAlarmBit {
  bit: number;
  key: string;
  label: string;

  constructor(bit: number, key: string, label: string) {
    this.bit = bit;
    this.key = key;
    this.label = label;
  }
}

const GB_ALARM_BITS: GbAlarmBit[] = [
  new GbAlarmBit(0, 'temperatureDifferenceAlarm', '温度差异报警'),
  new GbAlarmBit(1, 'batteryAlarm', '电池高温报警'),
  new GbAlarmBit(2, 'vehicleStorageDeviceOvervoltageAlarm', '储能装置过压报警'),
  new GbAlarmBit(3, 'vehicleStorageDeviceUndervoltageAlarm', '储能装置欠压报警'),
  new GbAlarmBit(4, 'socLowAlarm', 'SOC 低报警'),
  new GbAlarmBit(5, 'singleBatteryOverVoltageAlarm', '单体过压报警'),
  new GbAlarmBit(6, 'singleBatteryUnderVoltageAlarm', '单体欠压报警'),
  new GbAlarmBit(7, 'socHighAlarm', 'SOC 过高报警'),
  new GbAlarmBit(8, 'socJumpAlarm', 'SOC 跳变报警'),
  new GbAlarmBit(9, 'rechargeableStorageDeviceMismatchAlarm', '储能系统不匹配报警'),
  new GbAlarmBit(10, 'batteryConsistencyDifferenceAlarm', '单体一致性差报警'),
  new GbAlarmBit(11, 'insulationAlarm', '绝缘报警'),
  new GbAlarmBit(12, 'dcdcTemperatureAlarm', 'DC-DC 温度报警'),
  new GbAlarmBit(13, 'brakeSystemAlarm', '制动系统报警'),
  new GbAlarmBit(14, 'dcdcStatusAlarm', 'DC-DC 状态报警'),
  new GbAlarmBit(15, 'driveMotorControllerTemperatureAlarm', '电机控制器温度报警'),
  new GbAlarmBit(16, 'highVoltageInterlockStateAlarm', '高压互锁报警'),
  new GbAlarmBit(17, 'driveMotorTemperatureAlarm', '驱动电机温度报警'),
  new GbAlarmBit(18, 'vehiclePureDeviceTypeOvercharge', '储能装置过充报警')
];

class GbAlarmParsed {
  maxLevel: number = -1;
  alarms: HealthFlag[] = [];
  faults: HealthFault[] = [];
}

class GbExtremumParsed {
  cellMaxVolt: number = 0;
  cellMinVolt: number = 0;
  tempMax: number = 0;
  tempMin: number = 0;
}

function parseNum(raw: string): number {
  if (raw.trim().length === 0) {
    return NaN;
  }
  const n = Number(raw.trim());
  return isNaN(n) || !isFinite(n) ? NaN : n;
}

function toIntOr(raw: string, def: number): number {
  const n = parseNum(raw);
  return isNaN(n) ? def : Math.trunc(n);
}

function u16(b: Uint8Array, offset: number): number {
  return ((b[offset] & 0xFF) << 8) | (b[offset + 1] & 0xFF);
}

function pad2(n: number): string {
  return n < 10 ? '0' + n.toString() : n.toString();
}

function formatHex8(v: number): string {
  let s = (v >>> 0).toString(16).toUpperCase();
  while (s.length < 8) {
    s = '0' + s;
  }
  return '0x' + s;
}

export function mapCondition(root: JsonObject, fromMqtt: boolean): VehicleSnapshot {
  const d = unwrapDeep(root);
  const s = new VehicleSnapshot();
  const milg = obj(d, 'resiMilgInfo');

  let remain = toIntOr(deepStr(d, ['remainedPowerMile', 'remainPowerMile', 'remainMile']), -1);
  if (remain < 0 && milg !== null) {
    remain = toIntOr(strAny(milg, ['vcuResiMilg', 'resiMilg']), -1);
  }
  if (remain < 0) {
    remain = deepInt(d, ['remainPower', 'remainedPowerMile'], 0);
  }
  s.remainedPowerMile = remain;

  s.remainedOilMile = toIntOr(deepStr(d, ['remainedOilMile', 'remainOilMile']), -1);
  s.remainingFuel = toIntOr(deepStr(d, ['remainingFuel']), -1);
  s.fuelLeftover = deepDouble(d, ['fuelLeftover']);

  s.socDsp = readReportedSoc(d);

  const wheelRaw = deepStr(d, ['steeringWheelHeating', 'wheelHeat']);
  if (wheelRaw === '0') {
    s.wheelHeat = 1;
  } else if (wheelRaw === '1') {
    s.wheelHeat = 0;
  } else {
    s.wheelHeat = deepInt(d, ['steeringWheelHeating', 'wheelHeat']);
  }

  const driverLock = deepInt(d, ['driverDoorLock', 'leftFrontDoorLock']);
  const lockSts = driverLock === 1 ? 1 : 0;
  s.driverDoorLock = lockSts;
  s.passengerDoorLock = lockSts;
  s.leftRearDoorLock = lockSts;
  s.rightRearDoorLock = lockSts;

  const validGpsRaw = deepStr(d, ['validGps', 'mValidGps']);
  const lat = deepDouble(d, ['lat', 'latitude']);
  const lng = deepDouble(d, ['lng', 'longitude']);
  let validGps = 0;
  if (validGpsRaw.toLowerCase() === 'true') {
    validGps = 1;
  } else if (validGpsRaw.toLowerCase() === 'false') {
    validGps = 0;
  } else if (lat !== 0 && lng !== 0) {
    validGps = 1;
  } else {
    validGps = deepInt(d, ['validGps', 'mValidGps']);
  }
  s.validGps = validGps;
  s.lat = lat;
  s.lng = lng;
  s.gpsTime = deepStr(d, ['gpsTime']);
  if (s.gpsTime.length === 0) {
    s.gpsTime = '—';
  }
  s.address = deepStr(d, ['address', 'addr']);
  if (s.address.length === 0) {
    s.address = '定位未同步';
  }

  const frontWind = deepInt(d, ['frontReqWindLevel']);
  const hairRatings = deepInt(d, ['airConditioningHairRatings']);
  s.frontReqWindLevel = frontWind;
  s.airConditioningHairRatings = hairRatings;
  if (fromMqtt) {
    s.airStatus = (frontWind !== 0 || hairRatings > 0) ? 1 : 0;
  } else {
    s.airStatus = deepInt(d, ['airStatus']);
  }

  const drvWin = fromMqtt
    ? deepInt(d, ['diverWindowMQTT', 'diverWindow', 'driverWindow', 'leftFrontWindow'])
    : deepInt(d, ['diverWindow', 'driverWindow', 'leftFrontWindow', 'diverWindowMQTT']);
  const psgWin = fromMqtt
    ? deepInt(d, ['passengerWindowMQTT', 'passengerWindow'])
    : deepInt(d, ['passengerWindow', 'passengerWindowMQTT']);
  const lrWin = fromMqtt
    ? deepInt(d, ['leftRearWindowMQTT', 'leftRearWindow'])
    : deepInt(d, ['leftRearWindow', 'leftRearWindowMQTT']);
  const rrWin = fromMqtt
    ? deepInt(d, ['rightRearWindowMQTT', 'rightRearWindow'])
    : deepInt(d, ['rightRearWindow', 'rightRearWindowMQTT']);
  s.diverWindow = drvWin;
  s.passengerWindow = psgWin;
  s.leftRearWindow = lrWin;
  s.rightRearWindow = rrWin;

  const winDeg = (win: number, key: string): number => {
    if (!fromMqtt) {
      return deepDouble(d, [key]);
    }
    if (win === WINDOW_OPEN) {
      const pct = deepDouble(d, [key]) / 100.0;
      return Math.min(1.0, Math.max(0.0, pct));
    }
    return 0.0;
  };
  s.leftAnteriorWindowDegree = winDeg(drvWin, 'leftAnteriorWindowDegree');
  s.rightAnteriorWindowDegree = winDeg(psgWin, 'rightAnteriorWindowDegree');
  s.leftRearWindowDegree = winDeg(lrWin, 'leftRearWindowDegree');
  s.rightRearWindowDegree = winDeg(rrWin, 'rightRearWindowDegree');

  s.totalOdometer = deepStr(d, ['totalOdometer', 'odometer', 'totalOdo']);
  if (s.totalOdometer.length === 0) {
    s.totalOdometer = '—';
  }
  s.preSetChargeSoc = toIntOr(deepStr(d, ['preSetChargeSoc']), deepInt(d, ['preSetChargeSoc']));

  s.sunroof = deepInt(d, ['sunroof']);
  s.trunk = deepInt(d, ['trunk']);
  s.energyTrunk = deepInt(d, ['energytrunk', 'energyTrunk']);

  s.airNestedStatus = obj(d, 'air') !== null ? int(obj(d, 'air') as JsonObject, 'status') : 0;
  s.airConditioningSetTemperature = deepStr(d, ['airConditioningSetTemperature', 'airTemp']);
  if (s.airConditioningSetTemperature.length === 0) {
    s.airConditioningSetTemperature = obj(d, 'air') !== null ? str(obj(d, 'air') as JsonObject, ['temperature']) : '';
  }
  s.vehicleTemperature = deepStr(d, ['vehicleTemperature', 'insideTemp']);
  s.powerStatusFeedBack = deepInt(d, ['powerStatusFeedBack', 'BCM_PowerStatusFeedback']);
  s.vehicleSpeed = deepDouble(d, ['vehicleSpeed', 'speed']);
  s.accStatus = deepInt(d, ['accStatus']);
  s.airConditioningHairDirection = deepInt(d, ['airConditioningHairDirection']);
  s.frontDefrosterSwitch = deepInt(d, ['frontDefrosterSwitch', 'frontDefrostStatus']);
  s.rearDefrosterSwitch = deepInt(d, ['rearDefrosterSwitch']);
  s.airPurifierStatus = toIntOr(deepStr(d, ['airPurifierStatus']), PURIFIER_OFF);

  s.batteryChargeStatus = deepInt(d, ['batteryChargeStatus']);
  s.chargeStatus = deepInt(d, ['batteryChargeStatus', 'chargeStatus']);
  s.acChargeGunConnectionState = deepInt(
    d, ['acChargeGunConnectionState', 'chargeGunConnectionState', 'gunConnectionState']);
  s.dcChargeGunConnectionState = deepInt(d, ['dcDhargeGunConnectionState', 'dcChargeGunConnectionState']);
  s.engineStatus = deepInt(d, ['engineStatus']);

  s.lfSeat = deepInt(d, ['driverSeatHeatStatus', 'lfSeatStatus', 'lfSeat']);
  s.rfSeat = deepInt(d, ['passengerSeatHeatStatus', 'rfSeatStatus', 'rfSeat']);
  s.lfSeatVent = deepInt(d, ['driverSeatAirStatus', 'lfSeatAirStatus']);
  s.rfSeatVent = deepInt(d, ['passengerSeatAirStatus', 'rfSeatAirStatus']);

  const switchSts = deepInt(d, ['sentryModeSwitchSts']);
  const activeSts = deepInt(d, ['sentryModeActiveSts']);
  s.sentry = (activeSts === 1 || switchSts !== 0) ? 1 : 0;
  s.sentryFromCloud = hasAnyKey(d, ['sentryModeSwitchSts', 'sentryModeActiveSts', 'sentry',
    'sentryMode', 'sentinelMode', 'sentryStatus']);
  s.sentryLv = deepInt(d, ['SentryModeSensitivity', 'sentryLv', 'sentryLevel', 'sentinelLv'], 1);

  s.valley = deepInt(d, ['valley', 'reserveCharge']);
  s.acPlan = deepInt(d, ['acPlan', 'reserveAir']);
  s.chargeStartHm = hmOf(deepStr(d, ['chargeStarttime']));
  s.chargeStopHm = hmOf(deepStr(d, ['chargeStoptime']));
  s.chargeUntilFull = hmOf(deepStr(d, ['chargeStoptime'])).length === 0;
  s.chargeReserveOn = deepStr(d, ['chargeReservationStatus']) === '1' ||
    deepInt(d, ['chargeReservationStatus']) === 1;

  const kw = chargePowerKw(
    deepDouble(d, ['chargeVoltageVal']),
    deepDouble(d, ['chargeCurrentVal']),
    deepDouble(d, ['acPowerExternalVal']));
  s.chargePower = chargePowerLabel(kw);
  s.remainChargeTime = chargeRemainLabel(deepInt(d, ['chargDeltMins']));

  const hasFuel = s.remainedOilMile >= 0 || s.remainingFuel > 0 || s.fuelLeftover > 0;
  s.health = mapHealth(d, hasFuel);
  s.stale = false;
  s.syncedAt = nowHms();
  s.totalRangeMile = s.remainedPowerMile + (s.remainedOilMile > 0 ? s.remainedOilMile : 0);
  return s;
}

/** Overlay the location endpoint onto a snapshot (Kotlin `withLocation`). */
export function applyLocation(snapshot: VehicleSnapshot, loc: JsonObject): VehicleSnapshot {
  const data = unwrapData(loc);
  const address = deepStr(data, ['address', 'addr']);
  const gpsTime = deepStr(data, ['gpsTime']);
  if (address.length === 0 && gpsTime.length === 0) {
    return snapshot;
  }
  if (address.length > 0) {
    snapshot.address = address;
  }
  if (gpsTime.length > 0) {
    snapshot.gpsTime = gpsTime;
  }
  if ('validGps' in data || deepStr(data, ['validGps']).length > 0) {
    snapshot.validGps = deepInt(data, ['validGps']);
  }
  const lat = deepDouble(data, ['lat', 'latitude']);
  const lng = deepDouble(data, ['lng', 'longitude']);
  if (lat !== 0) {
    snapshot.lat = lat;
  }
  if (lng !== 0) {
    snapshot.lng = lng;
  }
  return snapshot;
}

export function applyBatteryTasks(
  snapshot: VehicleSnapshot,
  charged: JsonObject | null,
  heated: JsonObject | null,
  aired: JsonObject | null): VehicleSnapshot {
  if (charged !== null) {
    const task = dataList(charged).length > 0 ? dataList(charged)[0] : null;
    snapshot.chargeTasksSynced = true;
    if (task !== null) {
      mergeChargeTask(snapshot, task);
    } else {
      snapshot.chargeReserveOn = false;
      snapshot.chargeStartHm = '';
      snapshot.chargeStopHm = '';
      snapshot.chargeUntilFull = true;
      snapshot.valleyText = '';
    }
  } else {
    snapshot.chargeTasksSynced = false;
  }
  if (heated !== null) {
    const task = dataList(heated).length > 0 ? dataList(heated)[0] : null;
    snapshot.batteryHeatSynced = true;
    if (task !== null) {
      mergeHeatTask(snapshot, task);
    } else {
      snapshot.batteryHeatOn = false;
      snapshot.batteryHeatHm = '';
    }
  } else {
    snapshot.batteryHeatSynced = false;
  }
  if (aired !== null) {
    const task = dataList(aired).length > 0 ? dataList(aired)[0] : null;
    snapshot.acPlanSynced = true;
    if (task !== null) {
      mergeAirTask(snapshot, task);
    } else {
      snapshot.acPlan = 0;
      snapshot.acPlanText = '';
      snapshot.acPlanTaskId = '';
    }
  } else {
    snapshot.acPlanSynced = false;
  }
  return snapshot;
}

function mergeChargeTask(s: VehicleSnapshot, task: JsonObject): void {
  const start = hmOf(str(task, ['timeHour'])).length > 0 ? hmOf(str(task, ['timeHour'])) : hmOf(str(task, ['startTime']));
  const stop = hmOf(str(task, ['endTimeHour'])).length > 0 ? hmOf(str(task, ['endTimeHour'])) : hmOf(str(task, ['stopTime']));
  const untilFull = stop.length === 0;
  const windowText = untilFull
    ? (start.length > 0 ? start : '00:00') + '-充满结束'
    : (start.length > 0 ? start : '00:00') + '-' + stop;
  s.chargeReserveOn = isTrue(task, 'active');
  s.chargeStartHm = start;
  s.chargeStopHm = stop;
  s.chargeUntilFull = untilFull;
  s.chargeTaskId = pickStr(task, ['taskId', 'id']);
  const weeks = str(task, ['weeks']);
  s.chargeWeeks = weeks.length > 0 ? weeks : '1,2,3,4,5,6,7';
  s.valley = s.chargeReserveOn ? 1 : 0;
  s.valleyText = windowText;
}

function mergeAirTask(s: VehicleSnapshot, task: JsonObject): void {
  const hm = hmOf(str(task, ['timeHour']));
  const weeks = str(task, ['weeks']);
  const temp = parseValidAirTemperature(str(task, ['airTemperature'])).toString();
  const on = isTrue(task, 'active');
  s.acPlan = on ? 1 : 0;
  s.acPlanHm = hm;
  s.acPlanTemp = temp;
  s.acPlanTaskId = pickStr(task, ['taskId', 'id']);
  s.acPlanWeeks = weeks;
  s.acPlanText = hm.length === 0 ? '' : hm + ' · ' + weeksLabel(weeks) + ' · ' + temp + '°';
}

function mergeHeatTask(s: VehicleSnapshot, task: JsonObject): void {
  let hm = hmOf(str(task, ['timeHour']));
  if (hm.length === 0) {
    hm = hmOf(str(task, ['stopTime']));
  }
  s.batteryHeatOn = isTrue(task, 'active');
  s.batteryHeatHm = hm;
  s.batteryHeatTaskId = pickStr(task, ['taskId', 'id']);
}

function isTrue(o: JsonObject, key: string): boolean {
  const raw = str(o, [key]);
  return raw === 'true' || raw === '1';
}

function pickStr(o: JsonObject, keys: string[]): string {
  const v = str(o, keys);
  return v;
}

/** Matches Kotlin `parseValidAirTemperature` (null → 24 at call sites). */
export function parseValidAirTemperature(raw: string): number {
  let t = raw.trim();
  while (t.endsWith('°')) {
    t = t.substring(0, t.length - 1).trim();
  }
  if (t.length === 0) {
    return 0;
  }
  if (t.toUpperCase() === 'LO') {
    return 18;
  }
  if (t.toUpperCase() === 'HI') {
    return 32;
  }
  let clean = '';
  let dotSeen = false;
  for (let i = 0; i < t.length; i++) {
    const ch = t.charAt(i);
    const isDigit = ch >= '0' && ch <= '9';
    if (isDigit) {
      clean += ch;
    } else if (ch === '.' && !dotSeen) {
      dotSeen = true;
      clean += ch;
    } else if (ch === '-' && clean.length === 0) {
      clean += ch;
    }
  }
  const n0 = Number(clean);
  if (clean.length === 0 || isNaN(n0) || !isFinite(n0)) {
    return 0;
  }
  if (n0 === 254 || n0 === 255) {
    return 0;
  }
  let n = n0;
  if (n >= 150 && n <= 350) {
    n = n / 10.0;
  }
  if (n < 14 || n > 36) {
    return 0;
  }
  return Math.min(32, Math.max(18, Math.round(n)));
}

export function splitAirTemp(raw: string): string {
  const v = parseValidAirTemperature(raw);
  return (v > 0 ? v : 24).toString();
}

export function weeksLabel(weeks: string): string {
  const w = weeks.trim();
  if (w.length === 0) {
    return '一次';
  }
  if (w === '1,2,3,4,5') {
    return '工作日';
  }
  if (w === '1,2,3,4,5,6,7') {
    return '每天';
  }
  let out = '每周';
  for (let i = 0; i < w.length; i++) {
    switch (w.charAt(i)) {
      case '1': out += '一'; break;
      case '2': out += '二'; break;
      case '3': out += '三'; break;
      case '4': out += '四'; break;
      case '5': out += '五'; break;
      case '6': out += '六'; break;
      case '7': out += '日'; break;
      default: out += w.charAt(i); break;
    }
  }
  return out;
}

export function chargePowerKw(chargeVoltage: number, chargeCurrent: number, acExternal: number): number {
  const POWER_INVALID = 3276.7;
  if (acExternal > 0 && acExternal < POWER_INVALID) {
    return acExternal;
  }
  if (chargeVoltage > 0 && chargeCurrent > 0) {
    return chargeVoltage * chargeCurrent / 1000.0;
  }
  return 0.0;
}

export function chargePowerLabel(kw: number): string {
  if (kw <= 0) {
    return '';
  }
  const s = kw.toFixed(1);
  return s.endsWith('.0') ? s.substring(0, s.length - 2) : s;
}

export function chargeRemainLabel(minutes: number): string {
  const INVALID = 8191;
  if (minutes <= 0 || minutes >= INVALID) {
    return '';
  }
  if (minutes < 60) {
    return minutes.toString() + ' 分钟';
  }
  return Math.floor(minutes / 60).toString() + ' 小时 ' + (minutes % 60).toString() + ' 分';
}

/* ------------------------------------------------------------------------- */
/* Health                                                                    */
/* ------------------------------------------------------------------------- */

function mapHealth(d: JsonObject, hasFuel: boolean): VehicleHealth {
  const gbAlarm = decodeGbAlarm(deepStr(d, ['alarmData']));
  const gbExtremum = decodeGbExtremum(deepStr(d, ['maxMinValue']));
  const gbPack = decodeGbPackVoltage(deepStr(d, ['nevChargeSystemVoltageDtoList']));

  const merged = new Map<string, HealthFlag>();
  if (gbAlarm !== null) {
    for (let i = 0; i < gbAlarm.alarms.length; i++) {
      merged.set(gbAlarm.alarms[i].key, gbAlarm.alarms[i]);
    }
  }
  for (let i = 0; i < ALARM_FLAGS.length; i++) {
    const key = ALARM_FLAGS[i][0];
    const label = ALARM_FLAGS[i][1];
    const raw = deepStr(d, [key]);
    if (raw.length > 0) {
      merged.set(key, new HealthFlag(label, key, toIntOr(raw, deepInt(d, [key]))));
    }
  }
  const alarms: HealthFlag[] = [];
  merged.forEach((v: HealthFlag) => {
    alarms.push(v);
  });

  const faults: HealthFault[] = [];
  const faultGroups: string[][] = [
    ['动力电池', 'rechargeableStorageDevicesFaultCount', 'rechargeableStorageDevicesFaultCodes'],
    ['驱动电机', 'driveMotorFaultCount', 'driveMotorFaultCodes'],
    ['发动机', 'engineFaultCount', 'engineFaultCodes'],
    ['其他', 'otherFaultCount', 'otherFaultCodes']
  ];
  for (let i = 0; i < faultGroups.length; i++) {
    const label = faultGroups[i][0];
    const count = deepStr(d, [faultGroups[i][1]]);
    if (count.length > 0) {
      faults.push(new HealthFault(label, toIntOr(count, 0), deepStr(d, [faultGroups[i][2]])));
    }
  }
  if (faults.length === 0 && gbAlarm !== null) {
    for (let i = 0; i < gbAlarm.faults.length; i++) {
      faults.push(gbAlarm.faults[i]);
    }
  }

  const tyreDefs: string[][] = [
    ['左前', 'lfTyrePressure', 'lfPressureWarning'],
    ['右前', 'rfTyrePressure', 'rfPressureWarning'],
    ['左后', 'lrTyrePressure', 'lrPressureWarning'],
    ['右后', 'rrTyrePressure', 'rrPressureWarning']
  ];
  const tyres: TyreReading[] = [];
  for (let i = 0; i < tyreDefs.length; i++) {
    const kpa = deepStr(d, [tyreDefs[i][1]]);
    if (kpa.length > 0) {
      tyres.push(new TyreReading(tyreDefs[i][0], toIntOr(kpa, 0), deepInt(d, [tyreDefs[i][2]]) !== 0));
    }
  }

  const pack = new PackReading();
  const flatCellMax = deepDouble(d, ['maxVoltageBattery']);
  const flatCellMin = deepDouble(d, ['minVoltageBattery']);
  const flatTempMax = deepStr(d, ['maxTemperatureValue']);
  const flatTempMin = deepStr(d, ['minTemperatureValue']);
  const flatTotalVolt = deepDouble(d, ['totalVoltage']);
  const flatTotalCurr = deepStr(d, ['totalCurrent']);
  pack.cellMaxVolt = flatCellMax > 0 ? flatCellMax : (gbExtremum !== null ? gbExtremum.cellMaxVolt : 0);
  pack.cellMinVolt = flatCellMin > 0 ? flatCellMin : (gbExtremum !== null ? gbExtremum.cellMinVolt : 0);
  pack.tempMax = flatTempMax.length > 0 ? toIntOr(flatTempMax, 0) : (gbExtremum !== null ? gbExtremum.tempMax : 0);
  pack.tempMin = flatTempMin.length > 0 ? toIntOr(flatTempMin, 0) : (gbExtremum !== null ? gbExtremum.tempMin : 0);
  pack.insulationKohm = deepInt(d, ['insulateResistance']);
  pack.totalVolt = flatTotalVolt > 0 ? flatTotalVolt : (gbPack !== null ? gbPack[0] : 0);
  pack.totalCurrent = flatTotalCurr.length > 0 && !isNaN(parseNum(flatTotalCurr)) ?
    parseNum(flatTotalCurr) : (gbPack !== null ? gbPack[1] : 0);
  pack.auxVolt = deepDouble(d, ['batteryVoltage']);

  let engine: EngineReading | null = null;
  if (hasFuel) {
    const rawSpeed = readTenths(d, 'engineSpeed');
    const speed = rawSpeed !== null && rawSpeed >= 0 ? rawSpeed : 0;
    const running = deepInt(d, ['engineStatus']) === 1 || speed > 0;
    const runKm = readTenths(d, 'engineRunMileage');
    const waterTemp = readTenths(d, 'engineWaterTemp');
    const fuel100 = readTenths(d, 'fuelConsumption100km');
    const e = new EngineReading();
    e.running = running;
    e.rpm = Math.round(speed);
    e.runMileageKm = runKm !== null ? runKm : 0;
    e.waterTempC = waterTemp !== null ? waterTemp : 0;
    e.fuelPer100Km = fuel100 !== null ? fuel100 : 0;
    if (e.hasData) {
      engine = e;
    }
  }

  const levelRaw = deepStr(d, ['maxAlarmLevel']);
  const level = levelRaw.length > 0 ? toIntOr(levelRaw, -1) : (gbAlarm !== null ? gbAlarm.maxLevel : -1);

  const h = new VehicleHealth();
  h.synced = alarms.length > 0 || tyres.length > 0 || pack.hasData || engine !== null;
  h.maxAlarmLevel = level;
  h.alarms = alarms;
  h.faults = faults;
  h.tyres = tyres;
  h.pack = pack.hasData ? pack : null;
  h.engine = engine;
  h.maintainKm = deepInt(d, ['maintainMileageRemaind']);
  h.maintainDays = deepInt(d, ['leaveMaintainDay']);
  return h;
}

function decodeGbAlarm(b64: string): GbAlarmParsed | null {
  if (b64.length === 0) {
    return null;
  }
  let bytes: Uint8Array;
  try {
    bytes = base64ToBytes(b64);
  } catch (e) {
    return null;
  }
  if (bytes.length < 5) {
    return null;
  }
  const parsed = new GbAlarmParsed();
  parsed.maxLevel = bytes[0] & 0xFF;
  const bits = ((bytes[1] & 0xFF) << 24) | ((bytes[2] & 0xFF) << 16) |
    ((bytes[3] & 0xFF) << 8) | (bytes[4] & 0xFF);
  for (let i = 0; i < GB_ALARM_BITS.length; i++) {
    const def = GB_ALARM_BITS[i];
    parsed.alarms.push(new HealthFlag(def.label, def.key, (bits >>> def.bit) & 1));
  }
  const faultLabels = ['动力电池', '驱动电机', '发动机', '其他'];
  let pos = 5;
  for (let i = 0; i < faultLabels.length; i++) {
    if (pos >= bytes.length) {
      break;
    }
    const cnt = bytes[pos] & 0xFF;
    pos++;
    if (cnt >= 0xFE) {
      parsed.faults.push(new HealthFault(faultLabels[i], 0, ''));
      continue;
    }
    const codes: string[] = [];
    for (let k = 0; k < cnt; k++) {
      if (pos + 4 <= bytes.length) {
        const code = ((bytes[pos] & 0xFF) << 24) | ((bytes[pos + 1] & 0xFF) << 16) |
          ((bytes[pos + 2] & 0xFF) << 8) | (bytes[pos + 3] & 0xFF);
        codes.push(formatHex8(code));
        pos += 4;
      }
    }
    parsed.faults.push(new HealthFault(faultLabels[i], cnt, codes.join(', ')));
  }
  return parsed;
}

function decodeGbExtremum(b64: string): GbExtremumParsed | null {
  if (b64.length === 0) {
    return null;
  }
  let b: Uint8Array;
  try {
    b = base64ToBytes(b64);
  } catch (e) {
    return null;
  }
  if (b.length < 14) {
    return null;
  }
  const maxMv = u16(b, 2);
  const minMv = u16(b, 6);
  const maxT = b[10] & 0xFF;
  const minT = b[13] & 0xFF;
  const cellMax = (maxMv >= 1 && maxMv <= 0xFFFD) ? maxMv / 1000.0 : 0;
  const cellMin = (minMv >= 1 && minMv <= 0xFFFD) ? minMv / 1000.0 : 0;
  const tMax = maxT < 0xFE ? maxT - 40 : 0;
  const tMin = minT < 0xFE ? minT - 40 : 0;
  if (cellMax <= 0 && cellMin <= 0 && tMax === 0 && tMin === 0) {
    return null;
  }
  const out = new GbExtremumParsed();
  out.cellMaxVolt = cellMax;
  out.cellMinVolt = cellMin;
  out.tempMax = tMax;
  out.tempMin = tMin;
  return out;
}

function decodeGbPackVoltage(b64: string): number[] | null {
  if (b64.length === 0) {
    return null;
  }
  let b: Uint8Array;
  try {
    b = base64ToBytes(b64);
  } catch (e) {
    return null;
  }
  if (b.length < 6 || (b[0] & 0xFF) < 1) {
    return null;
  }
  const rawV = u16(b, 2);
  const rawI = u16(b, 4);
  const volt = (rawV >= 1 && rawV <= 0xFFFD) ? rawV / 10.0 : 0;
  const curr = (rawI <= 0xFFFD) ? (rawI - 10000) / 10.0 : 0;
  if (volt <= 0) {
    return null;
  }
  return [volt, curr];
}

/* ------------------------------------------------------------------------- */
/* Schedule argument builders                                                */
/* ------------------------------------------------------------------------- */

export const EVERY_DAY: string = '1,2,3,4,5,6,7';
export const WORK_DAYS: string = '1,2,3,4,5';

export function parseHm(raw: string): number[] {
  const hm = hmOf(raw).length > 0 ? hmOf(raw) : '00:00';
  const parts = hm.split(':');
  const h = Math.min(23, Math.max(0, toIntOr(parts[0], 0)));
  const m = Math.min(59, Math.max(0, toIntOr(parts.length > 1 ? parts[1] : '0', 0)));
  return [h, m];
}

function minutesOf(hm: string): number {
  const p = parseHm(hm);
  return p[0] * 60 + p[1];
}

function wallClock(hm: string, nextDay: boolean): string {
  const p = parseHm(hm);
  const d = new Date();
  if (nextDay) {
    d.setDate(d.getDate() + 1);
  }
  d.setHours(p[0], p[1], 0, 0);
  return d.getFullYear().toString() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()) + ' ' +
    pad2(d.getHours()) + ':' + pad2(d.getMinutes()) + ':00';
}

function heatIsPast(hm: string): boolean {
  const now = new Date();
  const cur = now.getHours() * 60 + now.getMinutes();
  const target = minutesOf(hm);
  return target < cur || target - cur <= 20;
}

export function reserveChargeArgs(s: VehicleSnapshot, enable: boolean, startHm: string, stopHm: string,
  untilFull: boolean): Map<string, string> {
  let start = hmOf(startHm);
  if (start.length === 0) {
    start = '00:00';
  }
  const stop = hmOf(stopHm);
  const out = new Map<string, string>();
  out.set('active', enable ? 'true' : 'false');
  out.set('chargeSoc', '100');
  out.set('taskId', s.chargeTaskId);
  out.set('timeHour', start);
  out.set('weeks', s.chargeWeeks.length > 0 ? s.chargeWeeks : EVERY_DAY);
  out.set('startTime', wallClock(start, false));
  if (!enable) {
    out.set('cancelReserveType', '18');
  }
  if (!untilFull && stop.length > 0) {
    out.set('stopTime', wallClock(stop, minutesOf(stop) <= minutesOf(start)));
  }
  return out;
}

export function batteryHeatArgs(s: VehicleSnapshot, enable: boolean, hm: string): Map<string, string> {
  const out = new Map<string, string>();
  if (!enable) {
    out.set('cancelReserveType', '39');
    out.set('taskId', s.batteryHeatTaskId);
    return out;
  }
  let time = hmOf(hm);
  if (time.length === 0) {
    time = '00:00';
  }
  out.set('active', 'true');
  out.set('taskId', s.batteryHeatTaskId);
  out.set('stopTime', wallClock(time, heatIsPast(time)));
  return out;
}

export function reserveAirArgs(s: VehicleSnapshot, hm: string, temp: string, weeks: string): Map<string, string> {
  const out = new Map<string, string>();
  out.set('taskId', s.acPlanTaskId);
  out.set('airTemperature', splitAirTemp(temp));
  out.set('airTempSupplement', '0');
  const h = hmOf(hm);
  out.set('timeHour', h.length > 0 ? h : '07:00');
  out.set('weeks', weeks.length > 0 ? weeks : EVERY_DAY);
  return out;
}

export function openAirArgs(s: VehicleSnapshot, extra: Map<string, string>): Map<string, string> {
  const defrost = extra.get('frontDefrostStatus');
  if (defrost !== undefined && defrost.length > 0) {
    const out = new Map<string, string>();
    out.set('frontDefrostStatus', defrost);
    return out;
  }
  let tempRaw = extra.get('temperature');
  if (tempRaw === undefined || tempRaw.length === 0) {
    tempRaw = s.resolvedAirTemp().toString();
  }
  const out = new Map<string, string>();
  extra.forEach((v: string, k: string) => {
    out.set(k, v);
  });
  out.set('temperature', splitAirTemp(tempRaw));
  out.set('airTempSupplement', '0');
  out.delete('windPower');
  out.delete('airModel');
  return out;
}

function readReportedSoc(d: JsonObject): number {
  const keys = ['socDsp', 'soc'];
  for (let i = 0; i < keys.length; i++) {
    const v = deepDouble(d, [keys[i]], NaN);
    if (isFinite(v) && v >= 0 && v <= 100) {
      return Math.trunc(v);
    }
  }
  return 0;
}

function readTenths(d: JsonObject, key: string): number | null {
  const v = deepDouble(d, [key], NaN);
  return isFinite(v) ? v / 10.0 : null;
}

export function cloneSnapshot(src: VehicleSnapshot): VehicleSnapshot {
  const d = new VehicleSnapshot();
  d.socDsp = src.socDsp;
  d.remainedPowerMile = src.remainedPowerMile;
  d.remainedOilMile = src.remainedOilMile;
  d.remainingFuel = src.remainingFuel;
  d.fuelLeftover = src.fuelLeftover;
  d.totalOdometer = src.totalOdometer;
  d.preSetChargeSoc = src.preSetChargeSoc;
  d.driverDoorLock = src.driverDoorLock;
  d.passengerDoorLock = src.passengerDoorLock;
  d.leftRearDoorLock = src.leftRearDoorLock;
  d.rightRearDoorLock = src.rightRearDoorLock;
  d.diverWindow = src.diverWindow;
  d.passengerWindow = src.passengerWindow;
  d.leftRearWindow = src.leftRearWindow;
  d.rightRearWindow = src.rightRearWindow;
  d.sunroof = src.sunroof;
  d.trunk = src.trunk;
  d.energyTrunk = src.energyTrunk;
  d.airStatus = src.airStatus;
  d.airNestedStatus = src.airNestedStatus;
  d.airConditioningSetTemperature = src.airConditioningSetTemperature;
  d.vehicleTemperature = src.vehicleTemperature;
  d.frontReqWindLevel = src.frontReqWindLevel;
  d.airConditioningHairRatings = src.airConditioningHairRatings;
  d.airConditioningHairDirection = src.airConditioningHairDirection;
  d.powerStatusFeedBack = src.powerStatusFeedBack;
  d.accStatus = src.accStatus;
  d.vehicleSpeed = src.vehicleSpeed;
  d.frontDefrosterSwitch = src.frontDefrosterSwitch;
  d.rearDefrosterSwitch = src.rearDefrosterSwitch;
  d.airPurifierStatus = src.airPurifierStatus;
  d.batteryChargeStatus = src.batteryChargeStatus;
  d.chargeStatus = src.chargeStatus;
  d.acChargeGunConnectionState = src.acChargeGunConnectionState;
  d.dcChargeGunConnectionState = src.dcChargeGunConnectionState;
  d.engineStatus = src.engineStatus;
  d.validGps = src.validGps;
  d.gpsTime = src.gpsTime;
  d.address = src.address;
  d.lat = src.lat;
  d.lng = src.lng;
  d.lfSeat = src.lfSeat;
  d.rfSeat = src.rfSeat;
  d.lfSeatVent = src.lfSeatVent;
  d.rfSeatVent = src.rfSeatVent;
  d.wheelHeat = src.wheelHeat;
  d.sentry = src.sentry;
  d.sentryFromCloud = src.sentryFromCloud;
  d.sentryLv = src.sentryLv;
  d.valley = src.valley;
  d.acPlan = src.acPlan;
  d.acPlanText = src.acPlanText;
  d.valleyText = src.valleyText;
  d.chargeReserveOn = src.chargeReserveOn;
  d.chargeStartHm = src.chargeStartHm;
  d.chargeStopHm = src.chargeStopHm;
  d.chargeUntilFull = src.chargeUntilFull;
  d.chargeTasksSynced = src.chargeTasksSynced;
  d.batteryHeatSynced = src.batteryHeatSynced;
  d.acPlanSynced = src.acPlanSynced;
  d.chargeTaskId = src.chargeTaskId;
  d.chargeWeeks = src.chargeWeeks;
  d.batteryHeatOn = src.batteryHeatOn;
  d.batteryHeatHm = src.batteryHeatHm;
  d.batteryHeatTaskId = src.batteryHeatTaskId;
  d.acPlanHm = src.acPlanHm;
  d.acPlanTemp = src.acPlanTemp;
  d.acPlanTaskId = src.acPlanTaskId;
  d.acPlanWeeks = src.acPlanWeeks;
  d.chargePower = src.chargePower;
  d.remainChargeTime = src.remainChargeTime;
  d.leftAnteriorWindowDegree = src.leftAnteriorWindowDegree;
  d.rightAnteriorWindowDegree = src.rightAnteriorWindowDegree;
  d.leftRearWindowDegree = src.leftRearWindowDegree;
  d.rightRearWindowDegree = src.rightRearWindowDegree;
  d.health = src.health;
  d.syncedAt = src.syncedAt;
  d.stale = src.stale;
  d.totalRangeMile = src.totalRangeMile;
  return d;
}

function setWindowsClosed(d: VehicleSnapshot): void {
  d.diverWindow = WINDOW_CLOSE;
  d.passengerWindow = WINDOW_CLOSE;
  d.leftRearWindow = WINDOW_CLOSE;
  d.rightRearWindow = WINDOW_CLOSE;
  d.leftAnteriorWindowDegree = 0;
  d.rightAnteriorWindowDegree = 0;
  d.leftRearWindowDegree = 0;
  d.rightRearWindowDegree = 0;
}

function setWindowsOpen(d: VehicleSnapshot): void {
  d.diverWindow = WINDOW_OPEN;
  d.passengerWindow = WINDOW_OPEN;
  d.leftRearWindow = WINDOW_OPEN;
  d.rightRearWindow = WINDOW_OPEN;
  d.leftAnteriorWindowDegree = 1;
  d.rightAnteriorWindowDegree = 1;
  d.leftRearWindowDegree = 1;
  d.rightRearWindowDegree = 1;
}

function parseSeatArg(args: Map<string, string>, official: string, shortKey: string): number | null {
  const raw = args.get(official) ?? args.get(shortKey);
  if (raw === undefined || raw.length === 0) {
    return null;
  }
  const n = parseNum(raw);
  return isNaN(n) ? null : Math.trunc(n);
}

function seatRaw(level: number): number {
  return level >= 1 && level <= 3 ? level : 6;
}

export function applyControl(snapshot: VehicleSnapshot, request: ControlRequest): VehicleSnapshot {
  const d = cloneSnapshot(snapshot);
  const p = request.args;
  const cmd = request.cmd.cloud;
  switch (cmd) {
    case 'LockDoor':
      d.driverDoorLock = DOOR_LOCKED;
      d.passengerDoorLock = DOOR_LOCKED;
      d.leftRearDoorLock = DOOR_LOCKED;
      d.rightRearDoorLock = DOOR_LOCKED;
      setWindowsClosed(d);
      break;
    case 'UnLockDoor':
      d.driverDoorLock = DOOR_UNLOCKED;
      d.passengerDoorLock = DOOR_UNLOCKED;
      d.leftRearDoorLock = DOOR_UNLOCKED;
      d.rightRearDoorLock = DOOR_UNLOCKED;
      break;
    case 'OpenWindow':
      setWindowsOpen(d);
      break;
    case 'CloseWindow':
      setWindowsClosed(d);
      break;
    case 'WindowSlit':
      d.diverWindow = 2;
      d.passengerWindow = 2;
      d.leftRearWindow = 2;
      d.rightRearWindow = 2;
      break;
    case 'OpenDormer':
      d.sunroof = 1;
      break;
    case 'CloseDormer':
      d.sunroof = 0;
      break;
    case 'OpenTrunk':
      d.trunk = 1;
      d.energyTrunk = 1;
      break;
    case 'CloseTrunk':
      d.trunk = 0;
      d.energyTrunk = 0;
      break;
    case 'OpenAir': {
      const defrost = p.get('frontDefrostStatus');
      if (defrost !== undefined && defrost.length > 0) {
        if (defrost === '2') {
          d.frontDefrosterSwitch = 1;
        } else if (defrost === '1') {
          d.frontDefrosterSwitch = 0;
        }
      } else {
        const temp = p.get('temperature');
        d.airStatus = 1;
        d.airNestedStatus = 1;
        d.airConditioningSetTemperature = temp !== undefined && temp.length > 0 ?
          temp : snapshot.resolvedAirTemp().toString();
      }
      break;
    }
    case 'CloseAir':
      d.airStatus = 0;
      d.airNestedStatus = 0;
      d.frontReqWindLevel = 0;
      d.airConditioningHairRatings = 0;
      break;
    case 'RearDefrostCtl': {
      const openOrClose = p.get('openOrClose');
      if (openOrClose === '1') {
        d.rearDefrosterSwitch = 1;
      } else if (openOrClose === '0') {
        d.rearDefrosterSwitch = 0;
      }
      break;
    }
    case 'OpenClosePurifier': {
      const raw = p.get('airPurifierStatus');
      if (raw !== undefined && !isNaN(parseNum(raw))) {
        d.airPurifierStatus = Math.trunc(parseNum(raw));
      }
      break;
    }
    case 'ReserveCycleOpenAir': {
      const hm = hmOf(p.get('timeHour') ?? '');
      const nextHm = hm.length > 0 ? hm : d.acPlanHm;
      const tempRaw = p.get('airTemperature') ?? '';
      const nextTemp = tempRaw.length > 0 ? tempRaw : d.acPlanTemp;
      const weeksRaw = p.get('weeks') ?? '';
      const nextWeeks = weeksRaw.length > 0 ? weeksRaw : d.acPlanWeeks;
      const taskIdRaw = p.get('taskId') ?? '';
      d.acPlan = 1;
      d.acPlanHm = nextHm;
      d.acPlanTemp = nextTemp;
      if (taskIdRaw.length > 0) {
        d.acPlanTaskId = taskIdRaw;
      }
      d.acPlanWeeks = nextWeeks;
      if (nextHm.length > 0) {
        d.acPlanText = nextHm + ' · ' + weeksLabel(nextWeeks) + ' · ' + nextTemp + '°';
      }
      break;
    }
    case 'CancelReserveCycleOpenAir':
      d.acPlan = 0;
      break;
    case 'SetChargeSoc': {
      const soc = p.get('preSetChargeSoc');
      if (soc !== undefined && !isNaN(parseNum(soc))) {
        d.preSetChargeSoc = Math.trunc(parseNum(soc));
      }
      break;
    }
    case 'ReserveCharge': {
      const start = hmOf(p.get('timeHour') ?? '');
      const hasStop = p.has('stopTime');
      const stop = hasStop ? hmOf(p.get('stopTime') ?? '') : '';
      d.chargeReserveOn = true;
      if (start.length > 0) {
        d.chargeStartHm = start;
      }
      d.chargeStopHm = stop;
      d.chargeUntilFull = !hasStop || stop.length === 0;
      const taskId = p.get('taskId');
      if (taskId !== undefined) {
        d.chargeTaskId = taskId;
      }
      break;
    }
    case 'CancelReserve':
      d.chargeReserveOn = false;
      break;
    case 'ReservationBatteryHeating': {
      const hm = hmOf(p.get('stopTime') ?? '');
      d.batteryHeatOn = true;
      if (hm.length > 0) {
        d.batteryHeatHm = hm;
      }
      const taskId = p.get('taskId');
      if (taskId !== undefined) {
        d.batteryHeatTaskId = taskId;
      }
      break;
    }
    case 'CancelReserveBatteryHeating':
      d.batteryHeatOn = false;
      break;
    case 'setSentryMode': {
      const sts = p.get('sendSentryModeSwitchSts') ?? p.get('sts');
      if (sts === '1') {
        d.sentry = 1;
      } else if (sts === '0') {
        d.sentry = 0;
      } else {
        d.sentry = d.sentry === 1 ? 0 : 1;
      }
      const lv = p.get('sendSentryModeSensitivity') ?? p.get('lv');
      if (lv !== undefined && !isNaN(parseNum(lv))) {
        d.sentryLv = Math.trunc(parseNum(lv));
      }
      break;
    }
    case 'SeatHeating': {
      const lf = parseSeatArg(p, 'lfSeatStatus', 'lf');
      const rf = parseSeatArg(p, 'rfSeatStatus', 'rf');
      if (lf !== null) {
        d.lfSeat = seatRaw(lf);
        if (lf > 0) {
          d.lfSeatVent = 6;
        }
      }
      if (rf !== null) {
        d.rfSeat = seatRaw(rf);
        if (rf > 0) {
          d.rfSeatVent = 6;
        }
      }
      break;
    }
    case 'SeatVentilation': {
      const lf = parseSeatArg(p, 'lfSeatStatus', 'lf');
      const rf = parseSeatArg(p, 'rfSeatStatus', 'rf');
      if (lf !== null) {
        d.lfSeatVent = seatRaw(lf);
        if (lf > 0) {
          d.lfSeat = 6;
        }
      }
      if (rf !== null) {
        d.rfSeatVent = seatRaw(rf);
        if (rf > 0) {
          d.rfSeat = 6;
        }
      }
      break;
    }
    case 'SteeringWheelHeating': {
      const official = p.get('steeringWheelHeating');
      const v = p.get('v');
      if (v !== undefined && !isNaN(parseNum(v))) {
        d.wheelHeat = Math.trunc(parseNum(v));
      } else if (official === '0') {
        d.wheelHeat = 1;
      } else if (official === '1') {
        d.wheelHeat = 0;
      } else {
        d.wheelHeat = d.wheelHeat === 1 ? 0 : 1;
      }
      break;
    }
    case 'startEngine':
      d.engineStatus = 1;
      break;
    case 'stopEngine':
      d.engineStatus = 0;
      break;
    default:
      break;
  }
  return d;
}
