/**
 * HarmonyOS BLE digital-key gateway.
 *
 * Port of core/blekey (BleKeyGateway.kt + BleKeyLink.kt): the same scan
 * throttling, offline quota, RKE retry policy and GATT bring-up order
 * (connect → discover → MTU 503 → notifications → wait for car auth).
 *
 * HarmonyOS has no public CCCD descriptor write API; enabling notifications
 * through `setCharacteristicChangeNotification` performs the CCCD write in the
 * system stack, which is the equivalent of the Android link's descriptor step.
 */

import { ble, connection, access, constant } from '@kit.ConnectivityKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { CmdSpec } from './Models';
import { SessionStore } from './SessionStore';
import { ZoomApi, DkOutcome } from './Api';
import {
  DkAuthSession, DkKeyMaterial, DkReaction, EVENT_AUTH_FAIL, EVENT_AUTH_SUCCESS, EVENT_RKE_RESULT,
  RKE_OK, RKE_TIMEOUT
} from './BleProtocol';
import { secureRandom } from './CryptoService';

export const BLE_IDLE: number = 0;
export const BLE_SCANNING: number = 1;
export const BLE_NEARBY: number = 2;
export const BLE_CONNECTED: number = 3;
export const BLE_UNAVAILABLE: number = 4;

const SERVICE_UUID = '0000fff5-0000-1000-8000-00805f9b34fb';
const WRITE_UUID = '0000fffd-0000-1000-8000-00805f9b34fb';
const NOTIFY_UUID = '0000fffe-0000-1000-8000-00805f9b34fb';

const MTU_REQUEST = 503;
const CONNECT_TIMEOUT_MS = 20000;
const BOND_TIMEOUT_MS = 30000;
const RKE_TIMEOUT_MS = 3000;
const RKE_ATTEMPTS = 2;
const WRITE_GAP_MS = 100;
const REJECT_RESEND_MS = 500;
const RECONNECT_SETTLE_MS = 650;

const SCAN_BACKGROUND_MS = 6000;
const SCAN_FOREGROUND_MS = 3500;
const SCAN_URGENT_MS = 2500;
const SCAN_MANUAL_MS = 6000;
const SCAN_WINDOW_MS = 30500;
const MAX_SCANS_IN_WINDOW = 4;
const REPROBE_GAP_MS = 3000;
const REPROBE_SETTLE_MS = 400;
const PROBE_DEBOUNCE_MS = 1500;

const RKE_DISCONNECTED = 101;

export class RkeOutcome {
  ok: boolean = false;
  rejected: boolean = false;
  message: string = '';
  code: number = 0;
}

function rkeOk(): RkeOutcome {
  const r = new RkeOutcome();
  r.ok = true;
  return r;
}

function rkeRejected(message: string, code: number): RkeOutcome {
  const r = new RkeOutcome();
  r.rejected = true;
  r.message = message;
  r.code = code;
  return r;
}

function rkeErr(message: string, code: number = 0): RkeOutcome {
  const r = new RkeOutcome();
  r.message = message;
  r.code = code;
  return r;
}

function sleep(ms: number): Promise<void> {
  return new Promise<void>((resolve) => {
    setTimeout(() => {
      resolve();
    }, ms);
  });
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.length);
  copy.set(bytes);
  return copy.buffer;
}

function fromArrayBuffer(buffer: ArrayBuffer): Uint8Array {
  return new Uint8Array(buffer);
}

function sameAddress(a: string, b: string): boolean {
  return a.length > 0 && a.toUpperCase() === b.toUpperCase();
}

export class BleKeyManager {
  private api: ZoomApi;
  private store: SessionStore;

  private stateValue: number = BLE_IDLE;
  private keyMacValue: string = '';
  private resolvedDeviceId: string = '';
  private ready: boolean = false;
  private session: DkAuthSession | null = null;
  private device: ble.GattClientDevice | null = null;
  private writeChar: ble.BLECharacteristic | null = null;
  private notifyChar: ble.BLECharacteristic | null = null;
  private attempt: number = 0;
  private notifyOpened: boolean = false;
  private mtuRequested: boolean = false;
  private notifyFallbackTimer: number = -1;
  private authTimer: number = -1;
  private authResolve: ((ok: boolean) => void) | null = null;
  private authMessage: string = '';
  private rkeResolve: ((code: number) => void) | null = null;
  private lastError: string = '';
  private isForeground: boolean = true;
  private busy: boolean = false;
  private lastProbeAt: number = 0;
  private lastAutoProbeAt: number = 0;
  private btStateHandler: ((state: access.BluetoothState) => void) | null = null;

  private scanResolve: ((found: boolean) => void) | null = null;
  private scanHandler: ((results: ble.ScanResult[]) => void) | null = null;
  private scanTimer: number = -1;
  private recentScans: number[] = [];

  private writeQueue: Uint8Array[] = [];
  private writeIndex: number = 0;
  private draining: boolean = false;

  /** UI hook: called whenever state / quota / key MAC changes. */
  onChange: (() => void) | null = null;

  constructor(api: ZoomApi, store: SessionStore) {
    this.api = api;
    this.store = store;
    this.syncFromSession();
    this.btStateHandler = (state: access.BluetoothState) => {
      if (state === access.BluetoothState.STATE_OFF || state === access.BluetoothState.STATE_TURNING_OFF) {
        this.disconnect();
      } else if (state === access.BluetoothState.STATE_ON && this.keyMacValue.length > 0 && !this.busy) {
        this.probeNearby(this.isForeground, true);
      }
    };
    try {
      access.on('stateChange', this.btStateHandler);
    } catch (e) {
      this.btStateHandler = null;
    }
  }

  get state(): number {
    return this.stateValue;
  }

  get keyMac(): string {
    return this.keyMacValue;
  }

  get keyReady(): boolean {
    return this.keyMacValue.length > 0;
  }

  get offlineLeft(): number {
    return this.store.offlineCount();
  }

  get rkeReady(): boolean {
    return this.stateValue === BLE_CONNECTED && this.ready && this.offlineLeft > 0;
  }

  get error(): string {
    return this.lastError;
  }

  private notify(): void {
    if (this.onChange !== null) {
      this.onChange();
    }
  }

  private setState(value: number): void {
    if (this.stateValue !== value) {
      this.stateValue = value;
      this.notify();
    }
  }

  private remember(mac: string): void {
    this.keyMacValue = mac;
    this.notify();
  }

  syncFromSession(): void {
    const session = this.store.current();
    const mac = session !== null ? this.store.bleMac(session.carId) : '';
    if (!sameAddress(mac, this.keyMacValue)) {
      this.resolvedDeviceId = '';
    }
    this.keyMacValue = mac;
  }

  destroy(): void {
    if (this.btStateHandler !== null) {
      try {
        access.off('stateChange', this.btStateHandler);
      } catch (e) {
        // ignore
      }
      this.btStateHandler = null;
    }
    this.disconnect();
  }

  markOnline(): void {
    if (this.store.refillOffline()) {
      this.notify();
    }
  }

  setForeground(foreground: boolean): void {
    this.isForeground = foreground;
  }

  isBluetoothEnabled(): boolean {
    try {
      return access.getState() === access.BluetoothState.STATE_ON;
    } catch (e) {
      return false;
    }
  }

  canHandle(cmd: CmdSpec): boolean {
    return cmd.hasBle && this.keyReady && this.offlineLeft > 0 &&
      this.isBluetoothEnabled() &&
      (this.stateValue === BLE_NEARBY || this.stateValue === BLE_CONNECTED);
  }

  async downloadKey(force: boolean = false): Promise<DkOutcome> {
    const out = await this.api.downloadKey(force);
    if (out.ok) {
      this.remember(out.mac);
    }
    return out;
  }

  /** Manual connect: fetch key material, scan (6 s) and authenticate. */
  async connectKey(): Promise<boolean> {
    if (this.busy) {
      return false;
    }
    this.busy = true;
    try {
      const dl = await this.api.downloadKey();
      if (!dl.ok) {
        this.lastError = dl.message;
        return false;
      }
      this.remember(dl.mac);
      return await this.ensureLinked(dl.mac, true, SCAN_MANUAL_MS);
    } finally {
      this.busy = false;
    }
  }

  async probeNearby(urgent: boolean = false, force: boolean = false): Promise<void> {
    if (this.busy) {
      return;
    }
    const now = Date.now();
    if (!force && now - this.lastProbeAt < PROBE_DEBOUNCE_MS) {
      return;
    }
    this.lastProbeAt = now;
    this.busy = true;
    try {
      await this.probeLocked(urgent || this.isForeground);
    } finally {
      this.busy = false;
    }
  }

  private async probeLocked(urgent: boolean): Promise<void> {
    if (this.connectedTo(this.keyMacValue)) {
      this.setState(BLE_CONNECTED);
      return;
    }
    let mac = this.keyMacValue;
    if (mac.length === 0) {
      const dl = await this.api.downloadKey();
      if (!dl.ok) {
        this.setState(BLE_IDLE);
        return;
      }
      mac = dl.mac;
      this.remember(mac);
    }
    const timeout = urgent ? SCAN_FOREGROUND_MS : SCAN_BACKGROUND_MS;
    if (!(await this.scanForCar(mac, urgent, timeout))) {
      return;
    }
    await this.handshake(mac);
  }

  /** Scan once, then run the GATT handshake. Returns null on success. */
  private async ensureLinked(macHint: string, urgent: boolean, scanTimeoutMs: number = -1): Promise<boolean> {
    let mac = macHint.length > 0 ? macHint : this.keyMacValue;
    if (mac.length === 0) {
      const dl = await this.api.downloadKey();
      if (!dl.ok) {
        this.lastError = dl.message;
        return false;
      }
      mac = dl.mac;
      this.remember(mac);
    }
    if (this.connectedTo(mac)) {
      this.setState(BLE_CONNECTED);
      return true;
    }
    const timeout = scanTimeoutMs > 0 ? scanTimeoutMs : (urgent ? SCAN_URGENT_MS : SCAN_BACKGROUND_MS);
    if (!(await this.scanForCar(mac, urgent, timeout))) {
      return false;
    }
    return await this.handshake(mac);
  }

  private async scanForCar(mac: string, urgent: boolean, timeoutMs: number): Promise<boolean> {
    if (!this.isBluetoothEnabled()) {
      this.setState(BLE_IDLE);
      this.lastError = '蓝牙未开启';
      return false;
    }
    this.setState(BLE_SCANNING);
    const found = await this.scanMac(mac, timeoutMs, urgent);
    if (!found) {
      this.setState(BLE_IDLE);
      this.lastError = '附近没有车辆蓝牙';
      return false;
    }
    this.setState(BLE_NEARBY);
    return true;
  }

  private scanThrottleDelay(): number {
    const now = Date.now();
    const active: number[] = [];
    for (let i = 0; i < this.recentScans.length; i++) {
      const age = now - this.recentScans[i];
      if (age >= 0 && age < SCAN_WINDOW_MS) {
        active.push(this.recentScans[i]);
      }
    }
    if (active.length < MAX_SCANS_IN_WINDOW) {
      return 0;
    }
    let oldest = active[0];
    for (let i = 1; i < active.length; i++) {
      if (active[i] < oldest) {
        oldest = active[i];
      }
    }
    return Math.max(0, SCAN_WINDOW_MS - (now - oldest));
  }

  private adContainsServiceUuid16(data: ArrayBuffer, uuid16: number): boolean {
    const bytes = new Uint8Array(data);
    const lo = uuid16 & 0xFF;
    const hi = (uuid16 >>> 8) & 0xFF;
    let pos = 0;
    while (pos < bytes.length) {
      const len = bytes[pos] & 0xFF;
      if (len === 0 || pos + len >= bytes.length) {
        break;
      }
      const adType = bytes[pos + 1] & 0xFF;
      const start = pos + 2;
      const end = pos + 1 + len;
      if (adType === 0x02 || adType === 0x03) {
        for (let i = start; i + 1 < end; i += 2) {
          if (bytes[i] === lo && bytes[i + 1] === hi) {
            return true;
          }
        }
      } else if (adType === 0x06 || adType === 0x07) {
        // 128-bit UUID little-endian: 0000fff5-0000-1000-8000-00805f9b34fb -> bytes 12,13 = lo,hi
        for (let i = start; i + 15 < end; i += 16) {
          if (bytes[i + 12] === lo && bytes[i + 13] === hi) {
            return true;
          }
        }
      }
      pos = end;
    }
    return false;
  }

  private async scanMac(mac: string, timeoutMs: number, urgent: boolean): Promise<boolean> {
    if (mac.indexOf(':') < 0) {
      return false;
    }
    const half = Math.max(1200, Math.floor(timeoutMs / 2));
    const foundByMac = await this.runBleScan(mac, half, urgent, true);
    if (foundByMac) {
      return true;
    }
    // HarmonyOS NEXT privacy randomization may expose a virtual deviceId; fallback to service UUID scan.
    return await this.runBleScan(mac, Math.max(1200, timeoutMs - half), urgent, false);
  }

  private async runBleScan(mac: string, timeoutMs: number, urgent: boolean, byMacFilter: boolean): Promise<boolean> {
    const wait = this.scanThrottleDelay();
    if (wait > 0) {
      await sleep(wait);
    }
    const now = Date.now();
    const kept: number[] = [];
    for (let i = 0; i < this.recentScans.length; i++) {
      if (now - this.recentScans[i] < SCAN_WINDOW_MS) {
        kept.push(this.recentScans[i]);
      }
    }
    kept.push(now);
    this.recentScans = kept;

    return new Promise<boolean>((resolve) => {
      let settled = false;
      const finish = (found: boolean): void => {
        if (settled) {
          return;
        }
        settled = true;
        if (this.scanTimer >= 0) {
          clearTimeout(this.scanTimer);
          this.scanTimer = -1;
        }
        const handler = this.scanHandler;
        this.scanHandler = null;
        if (handler !== null) {
          try {
            ble.off('BLEDeviceFind', handler);
          } catch (e) {
            // ignore
          }
        }
        try {
          ble.stopBLEScan();
        } catch (e) {
          // ignore
        }
        this.scanResolve = null;
        resolve(found);
      };
      this.scanResolve = resolve;
      this.scanHandler = (results: ble.ScanResult[]) => {
        for (let i = 0; i < results.length; i++) {
          const item = results[i];
          if (sameAddress(item.deviceId, mac) ||
            (!byMacFilter && item.data !== undefined && item.data.byteLength > 0 &&
              this.adContainsServiceUuid16(item.data, 0xFFF5))) {
            this.resolvedDeviceId = item.deviceId;
            finish(true);
            return;
          }
        }
      };
      try {
        ble.on('BLEDeviceFind', this.scanHandler);
        const options: ble.ScanOptions = {
          dutyMode: urgent ? ble.ScanDuty.SCAN_MODE_LOW_LATENCY : ble.ScanDuty.SCAN_MODE_LOW_POWER
        };
        if (byMacFilter) {
          const filter: ble.ScanFilter = { deviceId: mac.toUpperCase() };
          ble.startBLEScan([filter], options);
        } else {
          try {
            const uuidFilter: ble.ScanFilter = { serviceUuid: SERVICE_UUID };
            ble.startBLEScan([uuidFilter], options);
          } catch (e) {
            ble.startBLEScan(null, options);
          }
        }
      } catch (e) {
        const err = e as BusinessError;
        this.lastError = err.message.length > 0 ? err.message : '蓝牙扫描失败';
        finish(false);
        return;
      }
      this.scanTimer = setTimeout(() => {
        finish(false);
      }, timeoutMs);
    });
  }

  private connectedTo(mac: string): boolean {
    return this.ready && this.isBluetoothEnabled() && this.device !== null &&
      this.session !== null && this.session.authed && sameAddress(mac, this.keyMacValue);
  }

  private async handshake(mac: string): Promise<boolean> {
    if (this.connectedTo(mac)) {
      this.setState(BLE_CONNECTED);
      return true;
    }
    const material = this.api.keyMaterial();
    if (material === null) {
      const session = this.store.current();
      if (session !== null) {
        this.store.clearBleDownload(session.carId);
      }
      this.lastError = '钥匙材料解密失败，请重新下载数字钥匙';
      this.setState(BLE_IDLE);
      return false;
    }
    const ok = await this.connectGatt(mac, material);
    if (ok) {
      this.setState(BLE_CONNECTED);
    } else {
      this.setState(BLE_IDLE);
    }
    return ok;
  }

  private async ensureBonded(targetId: string): Promise<void> {
    try {
      if (connection.getPairState(targetId) === connection.BondState.BOND_STATE_BONDED) {
        return;
      }
    } catch (e) {
      // ignore getPairState errors
    }
    await new Promise<void>((resolve) => {
      let done = false;
      let timer: number = -1;
      const finish = (): void => {
        if (done) {
          return;
        }
        done = true;
        if (timer >= 0) {
          clearTimeout(timer);
          timer = -1;
        }
        try {
          connection.off('bondStateChange', handler);
        } catch (e) {
          // ignore
        }
        resolve();
      };
      const handler = (data: connection.BondStateParam): void => {
        if (!sameAddress(data.deviceId, targetId)) {
          return;
        }
        if (data.state === connection.BondState.BOND_STATE_BONDED ||
          data.state === connection.BondState.BOND_STATE_INVALID) {
          finish();
        }
      };
      try {
        connection.on('bondStateChange', handler);
        timer = setTimeout(() => {
          finish();
        }, BOND_TIMEOUT_MS);
        connection.pairDevice(targetId).catch(() => {
          finish();
        });
      } catch (e) {
        finish();
      }
    });
  }

  private async connectGatt(mac: string, material: DkKeyMaterial): Promise<boolean> {
    this.closeInternal('replace');
    this.session = new DkAuthSession(material, secureRandom);
    this.ready = false;
    this.authMessage = '';
    const attempt = this.attempt;
    const targetId = this.resolvedDeviceId.length > 0 ? this.resolvedDeviceId : mac.toUpperCase();
    await this.ensureBonded(targetId);
    if (attempt !== this.attempt) {
      return false;
    }
    let device: ble.GattClientDevice;
    try {
      device = ble.createGattClientDevice(targetId);
    } catch (e) {
      this.lastError = '发起 GATT 连接失败';
      return false;
    }
    this.device = device;
    const done = new Promise<boolean>((resolve) => {
      this.authResolve = (ok: boolean) => {
        this.authResolve = null;
        if (this.authTimer >= 0) {
          clearTimeout(this.authTimer);
          this.authTimer = -1;
        }
        resolve(ok);
      };
      device.on('BLEConnectionStateChange', (state: ble.BLEConnectionChangeState) => {
        if (attempt !== this.attempt) {
          return;
        }
        if (state.state === constant.ProfileConnectionState.STATE_CONNECTED) {
          this.onGattConnected(device, attempt);
        } else if (state.state === constant.ProfileConnectionState.STATE_DISCONNECTED) {
          this.onGattDisconnected();
        }
      });
      device.on('BLEMtuChange', (mtu: number) => {
        if (attempt !== this.attempt) {
          return;
        }
        this.onMtuChanged(device, mtu);
      });
      device.on('BLECharacteristicChange', (characteristic: ble.BLECharacteristic) => {
        if (attempt !== this.attempt) {
          return;
        }
        this.consume(fromArrayBuffer(characteristic.characteristicValue));
      });
      try {
        device.connect();
      } catch (e) {
        const err = e as BusinessError;
        this.lastError = err.message.length > 0 ? err.message : '发起 GATT 连接失败';
        this.finishAuth(false, this.lastError);
      }
      this.authTimer = setTimeout(() => {
        this.lastError = '蓝牙钥匙握手超时';
        this.finishAuth(false, this.lastError);
      }, CONNECT_TIMEOUT_MS);
    });
    const ok = await done;
    this.authTimer = -1;
    if (!ok) {
      this.closeInternal('connect-failed');
    }
    return ok;
  }

  private async onGattConnected(device: ble.GattClientDevice, attempt: number): Promise<void> {
    let services: ble.GattService[] = [];
    try {
      services = await device.getServices();
    } catch (e) {
      this.lastError = 'GATT 服务发现失败';
      this.finishAuth(false, this.lastError);
      return;
    }
    if (attempt !== this.attempt) {
      return;
    }
    let service: ble.GattService | null = null;
    for (let i = 0; i < services.length; i++) {
      if (services[i].serviceUuid.toLowerCase() === SERVICE_UUID) {
        service = services[i];
        break;
      }
    }
    if (service === null) {
      this.lastError = '未找到数字钥匙 GATT 服务';
      this.finishAuth(false, this.lastError);
      return;
    }
    let write: ble.BLECharacteristic | null = null;
    let notify: ble.BLECharacteristic | null = null;
    for (let i = 0; i < service.characteristics.length; i++) {
      const uuid = service.characteristics[i].characteristicUuid.toLowerCase();
      if (uuid === WRITE_UUID) {
        write = service.characteristics[i];
      } else if (uuid === NOTIFY_UUID) {
        notify = service.characteristics[i];
      }
    }
    if (write === null || notify === null) {
      this.lastError = '数字钥匙读写特征缺失';
      this.finishAuth(false, this.lastError);
      return;
    }
    this.writeChar = write;
    this.notifyChar = notify;
    this.mtuRequested = true;
    try {
      device.setBLEMtuSize(MTU_REQUEST);
    } catch (e) {
      // MTU negotiation failure falls back to the default 20-byte payload.
    }
    // Some stacks do not emit BLEMtuChange; open notifications anyway.
    this.notifyFallbackTimer = setTimeout(() => {
      this.openNotification(device);
    }, 1200);
  }

  private onMtuChanged(device: ble.GattClientDevice, mtu: number): void {
    if (mtu > 23 && this.session !== null) {
      this.session.mtuSize = mtu - 3;
    }
    if (this.mtuRequested) {
      this.openNotification(device);
    }
  }

  private async openNotification(device: ble.GattClientDevice): Promise<void> {
    if (this.notifyOpened) {
      return;
    }
    const notify = this.notifyChar;
    if (notify === null) {
      return;
    }
    this.notifyOpened = true;
    if (this.notifyFallbackTimer >= 0) {
      clearTimeout(this.notifyFallbackTimer);
      this.notifyFallbackTimer = -1;
    }
    try {
      const props = notify.properties;
      if (props !== undefined && props.indicate === true && props.notify !== true) {
        await device.setCharacteristicChangeIndication(notify, true);
      } else {
        await device.setCharacteristicChangeNotification(notify, true);
      }
    } catch (e) {
      this.lastError = '数字钥匙通知开启失败';
      this.finishAuth(false, this.lastError);
    }
  }

  private onGattDisconnected(): void {
    this.ready = false;
    if (this.session !== null) {
      this.session.reset();
    }
    const rke = this.rkeResolve;
    if (rke !== null) {
      this.rkeResolve = null;
      rke(RKE_DISCONNECTED);
    }
    this.finishAuth(false, '蓝牙连接断开');
    this.closeInternal('disconnected');
  }

  private finishAuth(ok: boolean, message: string): void {
    this.authMessage = message;
    if (!ok) {
      this.lastError = message;
    }
    const resolve = this.authResolve;
    if (resolve !== null) {
      this.authResolve = null;
      if (this.authTimer >= 0) {
        clearTimeout(this.authTimer);
        this.authTimer = -1;
      }
      resolve(ok);
    }
  }

  private consume(value: Uint8Array): void {
    const session = this.session;
    if (session === null) {
      return;
    }
    let reaction: DkReaction = new DkReaction();
    try {
      reaction = session.onData(value);
    } catch (e) {
      return;
    }
    this.enqueue(reaction.writes);
    for (let i = 0; i < reaction.events.length; i++) {
      const event = reaction.events[i];
      if (event.kind === EVENT_AUTH_SUCCESS) {
        this.ready = true;
        this.setState(BLE_CONNECTED);
        this.finishAuth(true, '');
      } else if (event.kind === EVENT_AUTH_FAIL) {
        this.ready = false;
        this.finishAuth(false, event.reason.length > 0 ? event.reason : '蓝牙钥匙鉴权失败');
      } else if (event.kind === EVENT_RKE_RESULT) {
        const resolve = this.rkeResolve;
        if (resolve !== null) {
          this.rkeResolve = null;
          resolve(event.code);
        }
      }
    }
  }

  private enqueue(frames: Uint8Array[]): void {
    for (let i = 0; i < frames.length; i++) {
      this.writeQueue.push(frames[i]);
    }
    this.drain();
  }

  private async drain(): Promise<void> {
    if (this.draining) {
      return;
    }
    this.draining = true;
    while (this.writeIndex < this.writeQueue.length) {
      const frame = this.writeQueue[this.writeIndex];
      this.writeIndex++;
      await this.writeOnce(frame);
      await sleep(WRITE_GAP_MS);
    }
    this.writeQueue = [];
    this.writeIndex = 0;
    this.draining = false;
  }

  private async writeOnce(frame: Uint8Array): Promise<void> {
    const device = this.device;
    const characteristic = this.writeChar;
    if (device === null || characteristic === null) {
      return;
    }
    characteristic.characteristicValue = toArrayBuffer(frame);
    try {
      await device.writeCharacteristicValue(characteristic, ble.GattWriteType.WRITE);
    } catch (e) {
      // A failed write surfaces as the RKE timeout.
    }
  }

  async sendRke(cmd: CmdSpec): Promise<RkeOutcome> {
    if (!cmd.hasBle) {
      return rkeErr(cmd.label + '没有对应的蓝牙指令');
    }
    if (this.store.offlineCount() <= 0) {
      return rkeErr('蓝牙钥匙超过离线使用次数，请将手机联网后再使用');
    }
    if (!this.isBluetoothEnabled()) {
      return rkeErr('蓝牙未开启');
    }
    if (this.busy) {
      return rkeErr('蓝牙通道忙，请稍后重试');
    }
    this.busy = true;
    try {
      const first = await this.attemptRke(cmd);
      if (first.ok) {
        return first;
      }
      if (first.rejected) {
        // The link is healthy; just resend on the same connection without disconnecting.
        await sleep(REJECT_RESEND_MS);
        return await this.attemptRke(cmd);
      }
      this.closeInternal('rke-retry');
      await sleep(RECONNECT_SETTLE_MS);
      const second = await this.attemptRke(cmd);
      if (!second.ok) {
        this.closeInternal('rke-retry-fail');
      }
      return second;
    } finally {
      this.busy = false;
    }
  }

  private async attemptRke(cmd: CmdSpec): Promise<RkeOutcome> {
    if (!(await this.ensureLinked(this.keyMacValue, true, SCAN_URGENT_MS))) {
      return rkeErr(this.lastError.length > 0 ? this.lastError : '当前不在近车蓝牙范围');
    }
    const session = this.session;
    if (session === null || !session.authed) {
      return rkeErr('蓝牙钥匙未鉴权');
    }
    if (!this.ready) {
      return rkeErr('蓝牙连接断开', RKE_DISCONNECTED);
    }
    let lastCode = 0;
    for (let attempt = 0; attempt < RKE_ATTEMPTS; attempt++) {
      const code = await this.sendRkeOnce(cmd.bleCode);
      if (code === RKE_OK) {
        this.store.decrementOffline();
        this.notify();
        return rkeOk();
      }
      lastCode = code;
      if (code === RKE_DISCONNECTED) {
        return rkeErr('蓝牙连接断开', RKE_DISCONNECTED);
      }
      if (code !== RKE_TIMEOUT) {
        break;
      }
    }
    if (lastCode === RKE_TIMEOUT) {
      return rkeErr('蓝牙控车超时', RKE_TIMEOUT);
    }
    return rkeRejected('蓝牙控车失败（' + lastCode.toString() + '）', lastCode);
  }

  private sendRkeOnce(code: number): Promise<number> {
    return new Promise<number>((resolve) => {
      const session = this.session;
      if (session === null || !this.ready) {
        resolve(RKE_DISCONNECTED);
        return;
      }
      this.rkeResolve = (result: number) => {
        if (this.rkeTimer >= 0) {
          clearTimeout(this.rkeTimer);
          this.rkeTimer = -1;
        }
        resolve(result);
      };
      this.enqueue(session.rkeWrites(code));
      this.rkeTimer = setTimeout(() => {
        const pending = this.rkeResolve;
        this.rkeResolve = null;
        this.rkeTimer = -1;
        if (pending !== null) {
          pending(RKE_TIMEOUT);
        }
      }, RKE_TIMEOUT_MS);
    });
  }

  private rkeTimer: number = -1;

  disconnect(): void {
    this.closeInternal('requested');
    this.setState(BLE_IDLE);
  }

  private closeInternal(reason: string): void {
    this.attempt++;
    this.ready = false;
    if (this.session !== null) {
      this.session.reset();
    }
    const rke = this.rkeResolve;
    if (rke !== null) {
      this.rkeResolve = null;
      rke(RKE_DISCONNECTED);
    }
    if (this.rkeTimer >= 0) {
      clearTimeout(this.rkeTimer);
      this.rkeTimer = -1;
    }
    this.finishAuth(false, '蓝牙连接断开');
    if (this.notifyFallbackTimer >= 0) {
      clearTimeout(this.notifyFallbackTimer);
      this.notifyFallbackTimer = -1;
    }
    const device = this.device;
    this.device = null;
    this.writeChar = null;
    this.notifyChar = null;
    this.notifyOpened = false;
    this.mtuRequested = false;
    this.writeQueue = [];
    this.writeIndex = 0;
    if (device !== null) {
      try {
        device.off('BLEConnectionStateChange');
        device.off('BLEMtuChange');
        device.off('BLECharacteristicChange');
      } catch (e) {
        // ignore
      }
      try {
        device.disconnect();
      } catch (e) {
        // ignore
      }
      try {
        device.close();
      } catch (e) {
        // ignore
      }
    }
    if (this.stateValue === BLE_CONNECTED) {
      this.setState(BLE_IDLE);
      this.scheduleReprobe(reason);
    }
  }

  private scheduleReprobe(reason: string): void {
    const now = Date.now();
    if (now - this.lastAutoProbeAt < REPROBE_GAP_MS) {
      return;
    }
    this.lastAutoProbeAt = now;
    setTimeout(() => {
      if (!this.ready && this.keyMacValue.length > 0 && !this.busy) {
        this.probeNearby(this.isForeground, true);
      }
    }, REPROBE_SETTLE_MS);
  }
}
