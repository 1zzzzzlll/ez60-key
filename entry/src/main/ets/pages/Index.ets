/**
 * zoom. — EZ-60 HarmonyOS companion (phone)
 *
 * GPL-3.0 derivative of https://github.com/1zzzzzlll/ez60-key (Kotlin/Jetpack
 * Compose). This ArkTS rewrite keeps the original network / digital-key
 * behaviour; see README for the modification notice.
 *
 * 车辆远程控制存在风险，请在安全环境下使用，遵守交通法规。
 */

import { common, abilityAccessCtrl, bundleManager } from '@kit.AbilityKit';
import { promptAction } from '@kit.ArkUI';
import {
  ZoomApi, SessionStore, BleKeyManager, Session, VehicleSnapshot, MemberVehicle, CmdSpec, CMD,
  ControlRequest, ControlResult, Palette, paletteFor, THEME_IDS, THEME_NAMES, CONFIRM_PIN,
  reserveChargeArgs, batteryHeatArgs, reserveAirArgs, openAirArgs, weeksLabel, applyControl, hmOf,
  EVERY_DAY, WORK_DAYS, BLE_CONNECTED, BLE_NEARBY, BLE_SCANNING, BLE_IDLE, BLE_UNAVAILABLE,
  RkeOutcome, TyreReading, HealthFlag, HealthFault
} from 'zoomcore';

const SEAT_LEVELS: number[] = [0, 1, 2, 3];

function pad2(n: number): string {
  return n < 10 ? '0' + n.toString() : n.toString();
}

function maskPhone(phone: string): string {
  if (phone.length === 11) {
    return phone.substring(0, 3) + '****' + phone.substring(7);
  }
  return phone;
}

function tintColor(hex: string, alpha: string): string {
  if (hex.length === 7 && hex.charAt(0) === '#') {
    return '#' + alpha + hex.substring(1);
  }
  return hex;
}

function round1(n: number): string {
  return (Math.round(n * 10) / 10).toString();
}

class QuickAction {
  key: string;
  title: string;
  sub: string;
  hold: boolean;
  active: boolean;

  constructor(key: string, title: string, sub: string, hold: boolean, active: boolean) {
    this.key = key;
    this.title = title;
    this.sub = sub;
    this.hold = hold;
    this.active = active;
  }
}

class KV {
  label: string;
  value: string;
  tone: number;

  constructor(label: string, value: string, tone: number = 0) {
    this.label = label;
    this.value = value;
    this.tone = tone;
  }
}

@Entry
@Component
struct Index {
  private store: SessionStore | null = null;
  private api: ZoomApi | null = null;
  private ble: BleKeyManager | null = null;

  @State session: Session | null = null;
  @State snapshot: VehicleSnapshot = new VehicleSnapshot();
  @State pal: Palette = paletteFor('cyber', true);
  @State themeId: string = 'cyber';
  @State dark: boolean = true;

  @State tab: number = 0;
  @State phone: string = '';
  @State code: string = '';
  @State loginError: string = '';
  @State bindMessage: string = '';
  @State smsCountdown: number = 0;

  @State busy: boolean = false;
  @State busyLabel: string = '';
  @State refreshing: boolean = false;

  @State pinVisible: boolean = false;
  @State pinInput: string = '';
  @State pinError: string = '';
  @State pinTitle: string = '';
  @State pinSub: string = '';

  @State smsVisible: boolean = false;
  @State smsInput: string = '';
  @State smsError: string = '';
  @State smsSub: string = '';
  @State smsBusy: boolean = false;

  @State bleState: number = BLE_IDLE;
  @State bleKeyReady: boolean = false;
  @State bleMac: string = '';
  @State bleOffline: number = 50;
  @State bleError: string = '';

  @State acTemp: number = 24;
  @State chargeLimit: number = 80;
  @State reserveStart: string = '22:00';
  @State reserveStop: string = '06:00';
  @State untilFull: boolean = true;
  @State heatTime: string = '07:00';
  @State airPlanTime: string = '07:00';
  @State airPlanWeeks: string = EVERY_DAY;
  @State airPlanTemp: number = 24;
  @State editorsLoaded: boolean = false;

  @State showVehicles: boolean = false;
  @State vehicles: MemberVehicle[] = [];
  @State vehiclesLoading: boolean = false;
  @State vehiclesMessage: string = '';
  @State switching: boolean = false;

  private pendingCmd: CmdSpec | null = null;
  private pendingArgs: Map<string, string> = new Map<string, string>();
  private pendingPin: string = '';
  private smsType: string = '0';

  private pollTimer: number = -1;
  private smsTimer: number = -1;
  private refreshTimer: number = -1;

  /* --------------------------------------------------------------------- */
  /* lifecycle                                                             */
  /* --------------------------------------------------------------------- */

  private getAbilityContext(): common.UIAbilityContext {
    try {
      const host = this.getUIContext().getHostContext() as common.UIAbilityContext | undefined;
      if (host !== undefined) {
        return host;
      }
    } catch (e) {
      // fallback below
    }
    return AppStorage.get<common.UIAbilityContext>('abilityContext') as common.UIAbilityContext;
  }

  private hasBlePermission(): boolean {
    try {
      const info = bundleManager.getBundleInfoForSelfSync(
        bundleManager.BundleFlag.GET_BUNDLE_INFO_WITH_APPLICATION);
      const tokenId = info.appInfo.accessTokenId;
      const mgr = abilityAccessCtrl.createAtManager();
      return mgr.checkAccessTokenSync(tokenId, 'ohos.permission.ACCESS_BLUETOOTH') ===
        abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED;
    } catch (e) {
      return false;
    }
  }

  aboutToAppear(): void {
    const ctx = this.getAbilityContext();
    this.store = new SessionStore(ctx);
    this.api = new ZoomApi(this.store);
    this.ble = new BleKeyManager(this.api, this.store);
    const ble = this.ble;
    ble.onChange = () => {
      this.syncBleUi();
    };

    this.themeId = this.store.themeId();
    this.dark = this.store.darkMode();
    this.pal = paletteFor(this.themeId, this.dark);
    this.phone = this.store.lastMobile();

    const current = this.store.current();
    if (current !== null) {
      this.session = current;
      this.bootstrap();
    }
  }

  onPageShow(): void {
    const ble = this.ble;
    if (ble !== null) {
      ble.setForeground(true);
    }
    if (this.session !== null) {
      this.startPolling();
      if (this.hasCar()) {
        this.refresh(false, true);
      }
    }
  }

  onPageHide(): void {
    const ble = this.ble;
    if (ble !== null) {
      ble.setForeground(false);
    }
    this.stopPolling();
  }

  aboutToDisappear(): void {
    this.stopPolling();
    if (this.smsTimer >= 0) {
      clearInterval(this.smsTimer);
      this.smsTimer = -1;
    }
    if (this.refreshTimer >= 0) {
      clearTimeout(this.refreshTimer);
      this.refreshTimer = -1;
    }
    const ble = this.ble;
    if (ble !== null) {
      ble.destroy();
    }
  }

  /* --------------------------------------------------------------------- */
  /* session helpers                                                       */
  /* --------------------------------------------------------------------- */

  private hasCar(): boolean {
    const s = this.session;
    return s !== null && s.iovReady;
  }

  private carName(): string {
    const s = this.session;
    return s !== null ? s.displayName : '我的爱车';
  }

  private carSubtitle(): string {
    const s = this.session;
    if (s === null) {
      return '未登录';
    }
    let text = s.displaySeries;
    if (s.plate.length > 0) {
      text = text + ' · ' + s.plate;
    }
    return text;
  }

  private accountName(): string {
    const s = this.session;
    return s !== null ? s.accountName : '';
  }

  private accountMobile(): string {
    const s = this.session;
    return s !== null ? s.maskedMobile : '';
  }

  private currentVin(): string {
    const s = this.session;
    return s !== null ? s.vin : '';
  }

  private laserHint(): boolean {
    const s = this.session;
    return s !== null && s.useMqttCondition;
  }

  private toast(message: string): void {
    if (message.length === 0) {
      return;
    }
    try {
      promptAction.showToast({ message: message, duration: 2200 });
    } catch (e) {
      // ignore toast failures
    }
  }

  private syncBleUi(): void {
    const ble = this.ble;
    if (ble === null) {
      return;
    }
    this.bleState = ble.state;
    this.bleKeyReady = ble.keyReady;
    this.bleMac = ble.keyMac;
    this.bleOffline = ble.offlineLeft;
    this.bleError = ble.error;
  }

  private handleExpired(): void {
    const store = this.store;
    if (store === null || !store.expired) {
      return;
    }
    store.ackExpired();
    this.stopPolling();
    this.session = null;
    this.toast('登录已过期，请重新登录');
  }

  private stopPolling(): void {
    if (this.pollTimer >= 0) {
      clearInterval(this.pollTimer);
      this.pollTimer = -1;
    }
  }

  private startPolling(): void {
    this.stopPolling();
    this.pollTimer = setInterval(() => {
      if (this.session !== null && !this.busy) {
        this.refresh(false, true);
      }
    }, 30000);
  }

  private scheduleRefresh(delay: number): void {
    if (this.refreshTimer >= 0) {
      clearTimeout(this.refreshTimer);
    }
    this.refreshTimer = setTimeout(() => {
      this.refreshTimer = -1;
      this.refresh(false, true);
    }, delay);
  }

  /* --------------------------------------------------------------------- */
  /* auth                                                                  */
  /* --------------------------------------------------------------------- */

  private async sendLoginSms(): Promise<void> {
    const api = this.api;
    if (api === null || this.busy) {
      return;
    }
    const mobile = this.phone.trim();
    if (mobile.length !== 11) {
      this.loginError = '请输入 11 位手机号';
      return;
    }
    this.busy = true;
    this.busyLabel = '发送验证码';
    this.loginError = '';
    const res = await api.requestSms(mobile);
    this.busy = false;
    if (!res.ok) {
      this.loginError = res.message.length > 0 ? res.message : '验证码发送失败';
      return;
    }
    this.toast('验证码已发送');
    this.startSmsCountdown();
  }

  private startSmsCountdown(): void {
    if (this.smsTimer >= 0) {
      clearInterval(this.smsTimer);
    }
    this.smsCountdown = 60;
    this.smsTimer = setInterval(() => {
      if (this.smsCountdown <= 1) {
        this.smsCountdown = 0;
        if (this.smsTimer >= 0) {
          clearInterval(this.smsTimer);
          this.smsTimer = -1;
        }
      } else {
        this.smsCountdown = this.smsCountdown - 1;
      }
    }, 1000);
  }

  private async doLogin(): Promise<void> {
    const api = this.api;
    if (api === null || this.busy) {
      return;
    }
    const mobile = this.phone.trim();
    const sms = this.code.trim();
    if (mobile.length !== 11) {
      this.loginError = '请输入 11 位手机号';
      return;
    }
    if (sms.length !== 6) {
      this.loginError = '请输入 6 位短信验证码';
      return;
    }
    this.busy = true;
    this.busyLabel = '正在登录';
    this.loginError = '';
    const out = await api.login(mobile, sms);
    this.busy = false;
    if (!out.ok || out.session === null) {
      this.loginError = out.message.length > 0 ? out.message : '登录失败';
      return;
    }
    this.session = out.session;
    this.code = '';
    this.toast('登录成功');
    await this.bootstrap();
  }

  private async bootstrap(): Promise<void> {
    const api = this.api;
    const store = this.store;
    if (api === null || store === null) {
      return;
    }
    let current = store.current();
    if (current === null) {
      return;
    }
    if (!current.iovReady) {
      this.bindMessage = '';
      const bound = await api.completeBinding();
      if (bound.session !== null) {
        this.session = bound.session;
        current = bound.session;
      } else {
        this.bindMessage = bound.message;
      }
    }
    this.session = store.current();
    api.syncProfile().then(() => {
      const updated = store.current();
      if (updated !== null) {
        this.session = updated;
      }
    }).catch(() => {
      // ignore profile sync errors
    });
    this.syncBleUi();
    if (this.hasCar()) {
      await this.refresh(false, true);
      this.startPolling();
      const ble = this.ble;
      if (ble !== null) {
        ble.syncFromSession();
        this.syncBleUi();
        if (ble.keyReady && this.hasBlePermission()) {
          ble.probeNearby(false, true);
        }
      }
    } else {
      this.startPolling();
    }
    this.handleExpired();
  }

  private async retryBinding(): Promise<void> {
    const api = this.api;
    if (api === null || this.busy) {
      return;
    }
    this.busy = true;
    this.busyLabel = '重新绑定车辆';
    this.bindMessage = '';
    const out = await api.completeBinding();
    this.busy = false;
    if (out.session !== null) {
      this.session = out.session;
      this.toast('车辆已绑定');
      await this.refresh(false, true);
      this.startPolling();
    } else {
      this.bindMessage = out.message;
      this.toast(out.message);
    }
    this.handleExpired();
  }

  private async refresh(showToast: boolean, quiet: boolean): Promise<void> {
    const api = this.api;
    const store = this.store;
    if (api === null || store === null || this.refreshing) {
      return;
    }
    if (store.current() === null) {
      return;
    }
    this.refreshing = true;
    if (showToast) {
      this.toast('正在刷新车况');
    }
    try {
      const out = await api.refresh();
      if (out.ok && out.snapshot !== null) {
        this.snapshot = out.snapshot;
        this.applySnapshotToEditors(out.snapshot);
        const ble = this.ble;
        if (ble !== null) {
          ble.markOnline();
          ble.syncFromSession();
          this.syncBleUi();
          if (ble.keyReady && ble.state === BLE_IDLE && this.hasBlePermission()) {
            ble.probeNearby(false, false);
          }
        }
        return;
      }
      if (!quiet || showToast) {
        this.toast(out.message.length > 0 ? out.message : '车况刷新失败');
      }
    } catch (e) {
      if (!quiet || showToast) {
        this.toast('车况刷新异常');
      }
    } finally {
      this.refreshing = false;
      this.handleExpired();
    }
  }

  private applySnapshotToEditors(snap: VehicleSnapshot): void {
    if (snap.airOn) {
      this.acTemp = snap.resolvedAirTemp();
    } else if (!this.editorsLoaded) {
      this.acTemp = snap.resolvedAirTemp();
    }
    if (this.editorsLoaded) {
      return;
    }
    this.editorsLoaded = true;
    if (snap.chargeStartHm.length > 0) {
      this.reserveStart = snap.chargeStartHm;
    }
    if (snap.chargeStopHm.length > 0) {
      this.reserveStop = snap.chargeStopHm;
    }
    this.untilFull = snap.chargeUntilFull;
    if (snap.preSetChargeSoc > 0 && snap.preSetChargeSoc <= 100) {
      this.chargeLimit = snap.preSetChargeSoc;
    }
    if (snap.batteryHeatHm.length > 0) {
      this.heatTime = snap.batteryHeatHm;
    }
    if (snap.acPlanHm.length > 0) {
      this.airPlanTime = snap.acPlanHm;
    }
    if (snap.acPlanWeeks.length > 0) {
      this.airPlanWeeks = snap.acPlanWeeks;
    }
    const planTemp = parseInt(snap.acPlanTemp.length > 0 ? snap.acPlanTemp : '');
    if (!isNaN(planTemp) && planTemp >= 18 && planTemp <= 32) {
      this.airPlanTemp = planTemp;
    } else {
      this.airPlanTemp = this.acTemp;
    }
  }

  /* --------------------------------------------------------------------- */
  /* control dispatch                                                      */
  /* --------------------------------------------------------------------- */

  private dispatch(cmd: CmdSpec, args: Map<string, string> = new Map<string, string>(),
    pin: string = ''): void {
    this.runDispatch(cmd, args, pin);
  }

  private async runDispatch(cmd: CmdSpec, args: Map<string, string>, pin: string): Promise<void> {
    try {
      const api = this.api;
      const store = this.store;
      if (api === null || store === null) {
        return;
      }
      const session = store.current();
      if (session === null) {
        this.toast('请先登录');
        return;
      }
      if (this.busy) {
        this.toast('上一条指令还在执行');
        return;
      }
      if (cmd.level === CONFIRM_PIN && pin.length !== 6) {
        this.openPin(cmd, args, pin, '输入 6 位控车 PIN 码',
          cmd.label + ' · 请输入官方 App 设置的控车码', '');
        return;
      }
      let bleNote = '';
      const ble = this.ble;
      if (ble !== null && ble.canHandle(cmd)) {
        this.busy = true;
        this.busyLabel = '蓝牙执行中';
        const rke: RkeOutcome = await ble.sendRke(cmd);
        this.busy = false;
        this.syncBleUi();
        if (rke.ok) {
          this.snapshot = applyControl(this.snapshot, new ControlRequest(cmd, args, pin));
          this.toast(cmd.label + '（蓝牙）已执行');
          this.scheduleRefresh(1200);
          return;
        }
        bleNote = rke.message;
      }
      this.busy = true;
      this.busyLabel = bleNote.length > 0 ? '云端下发中（蓝牙失败）' : '云端下发中';
      const res = await api.execute(session, new ControlRequest(cmd, args, pin));
      this.busy = false;
      if (bleNote.length > 0 && !res.ok) {
        res.message = '蓝牙失败：' + bleNote + '；云端：' + res.message;
      }
      await this.handleControlResult(res, cmd, args, pin);
    } catch (e) {
      this.busy = false;
      this.toast('指令执行异常');
    }
  }

  private async handleControlResult(res: ControlResult, cmd: CmdSpec, args: Map<string, string>,
    pin: string): Promise<void> {
    if (res.ok) {
      this.snapshot = applyControl(this.snapshot, new ControlRequest(cmd, args, pin));
      this.toast(cmd.label + ' 已执行');
      this.scheduleRefresh(1500);
      return;
    }
    if (res.needsPin) {
      const title = res.wrongPin ? '控车 PIN 码错误' : '输入 6 位控车 PIN 码';
      const error = res.wrongPin ? '控车 PIN 码错误，请重新输入' : '';
      this.openPin(cmd, args, pin, title, cmd.label + ' · 请输入官方 App 设置的控车码', error);
      return;
    }
    if (res.needsSms) {
      const api = this.api;
      const store = this.store;
      const session = store !== null ? store.current() : null;
      this.pendingCmd = cmd;
      this.pendingArgs = args;
      this.pendingPin = pin;
      this.smsType = res.code === '1005' ? '1' : '0';
      this.smsInput = '';
      this.smsError = '';
      let phonePart = '';
      if (session !== null && session.mobile.length === 11) {
        phonePart = '已向 ' + maskPhone(session.mobile) + ' 发送短信，';
      }
      this.smsSub = phonePart + '请输入手机收到的 6 位短信验证码（不是控车 PIN 码）';
      this.smsVisible = true;
      if (api !== null && session !== null) {
        const sent = await api.sendRiskSms(session);
        if (!sent.ok) {
          this.smsError = sent.message;
        }
      }
      this.handleExpired();
      return;
    }
    this.toast(res.message.length > 0 ? res.message : (cmd.label + ' 执行失败'));
  }

  private openPin(cmd: CmdSpec, args: Map<string, string>, pin: string, title: string, sub: string,
    error: string): void {
    this.pendingCmd = cmd;
    this.pendingArgs = args;
    this.pendingPin = pin;
    this.pinInput = '';
    this.pinError = error;
    this.pinTitle = title;
    this.pinSub = sub;
    this.pinVisible = true;
  }

  private async submitPin(): Promise<void> {
    if (this.pinInput.length !== 6) {
      this.pinError = '请输入 6 位控车 PIN 码';
      return;
    }
    const cmd = this.pendingCmd;
    if (cmd === null) {
      this.pinVisible = false;
      return;
    }
    const args = this.pendingArgs;
    const pin = this.pinInput;
    this.pinVisible = false;
    this.pinInput = '';
    this.pinError = '';
    await this.runDispatch(cmd, args, pin);
  }

  private async submitSmsCode(): Promise<void> {
    const api = this.api;
    const store = this.store;
    if (api === null || store === null || this.smsBusy) {
      return;
    }
    const session = store.current();
    if (session === null) {
      this.smsVisible = false;
      return;
    }
    if (this.smsInput.length !== 6) {
      this.smsError = '请输入 6 位短信验证码';
      return;
    }
    this.smsBusy = true;
    const verify = await api.verifyRiskSms(session, this.smsInput, this.smsType);
    this.smsBusy = false;
    if (!verify.ok) {
      this.smsError = verify.message.length > 0 ? verify.message : '短信验证码错误或已过期';
      this.handleExpired();
      return;
    }
    this.smsVisible = false;
    this.smsInput = '';
    this.smsError = '';
    const cmd = this.pendingCmd;
    if (cmd === null) {
      return;
    }
    this.toast('短信验证通过，正在下发');
    await this.runDispatch(cmd, this.pendingArgs, this.pendingPin);
  }

  private async resendRiskSms(): Promise<void> {
    const api = this.api;
    const store = this.store;
    if (api === null || store === null || this.smsBusy) {
      return;
    }
    const session = store.current();
    if (session === null) {
      return;
    }
    this.smsBusy = true;
    const sent = await api.sendRiskSms(session);
    this.smsBusy = false;
    if (sent.ok) {
      this.toast('验证码已重新发送');
      this.smsError = '';
    } else {
      this.smsError = sent.message;
    }
    this.handleExpired();
  }

  /* --------------------------------------------------------------------- */
  /* quick actions                                                         */
  /* --------------------------------------------------------------------- */

  private openAirWithTemp(temp: number): void {
    const extra = new Map<string, string>();
    extra.set('temperature', temp.toString());
    this.dispatch(CMD.OpenAir, openAirArgs(this.snapshot, extra));
  }

  private toggleAir(): void {
    if (this.snapshot.airOn) {
      this.dispatch(CMD.CloseAir);
    } else {
      this.openAirWithTemp(this.acTemp);
    }
  }

  private toggleSentry(): void {
    const args = new Map<string, string>();
    args.set('sendSentryModeSwitchSts', this.snapshot.sentry === 1 ? '0' : '1');
    args.set('sendSentryModeSensitivity', this.snapshot.sentryLv.toString());
    this.dispatch(CMD.SetSentryMode, args);
  }

  private toggleFrontDefrost(): void {
    const args = new Map<string, string>();
    args.set('frontDefrostStatus', this.snapshot.frontDefrostOn ? '1' : '2');
    this.dispatch(CMD.OpenAir, args);
  }

  private toggleRearDefrost(): void {
    const args = new Map<string, string>();
    args.set('openOrClose', this.snapshot.rearDefrostOn ? '0' : '1');
    this.dispatch(CMD.RearDefrostCtl, args);
  }

  private togglePurifier(): void {
    const args = new Map<string, string>();
    args.set('airPurifierStatus', this.snapshot.purifierOn ? '1' : '0');
    this.dispatch(CMD.OpenClosePurifier, args);
  }

  private toggleWheelHeat(isOn: boolean): void {
    if (isOn === (this.snapshot.wheelHeat === 1)) {
      return;
    }
    const args = new Map<string, string>();
    args.set('steeringWheelHeating', isOn ? '0' : '1');
    this.dispatch(CMD.SteeringWheelHeating, args);
  }

  private setSeat(zone: string, vent: boolean, level: number): void {
    const args = new Map<string, string>();
    args.set(zone === 'lf' ? 'lfSeatStatus' : 'rfSeatStatus', level.toString());
    this.dispatch(vent ? CMD.SeatVentilation : CMD.SeatHeating, args);
  }

  private changeAcTemp(delta: number): void {
    let t = this.acTemp + delta;
    if (t < 18) {
      t = 18;
    }
    if (t > 32) {
      t = 32;
    }
    this.acTemp = t;
    this.airPlanTemp = t;
    if (this.snapshot.airOn) {
      this.openAirWithTemp(t);
    }
  }

  private runQuick(key: string): void {
    switch (key) {
      case 'lock':
        this.dispatch(CMD.LockDoor);
        break;
      case 'unlock':
        this.dispatch(CMD.UnLockDoor);
        break;
      case 'trunkOpen':
        this.dispatch(CMD.OpenTrunk);
        break;
      case 'trunkClose':
        this.dispatch(CMD.CloseTrunk);
        break;
      case 'windowClose':
        this.dispatch(CMD.CloseWindow);
        break;
      case 'windowOpen':
        this.dispatch(CMD.OpenWindow);
        break;
      case 'windowSlit':
        this.dispatch(CMD.WindowSlit);
        break;
      case 'dormerOpen':
        this.dispatch(CMD.OpenDormer);
        break;
      case 'dormerClose':
        this.dispatch(CMD.CloseDormer);
        break;
      case 'search':
        this.dispatch(CMD.RemoteSearchCar);
        break;
      case 'flash':
        this.dispatch(CMD.FlashLight);
        break;
      case 'whistle':
        this.dispatch(CMD.Whistle);
        break;
      case 'air':
        this.toggleAir();
        break;
      case 'sentry':
        this.toggleSentry();
        break;
      case 'engineStart':
        this.dispatch(CMD.StartEngine);
        break;
      case 'engineStop':
        this.dispatch(CMD.StopEngine);
        break;
      case 'chargeGun':
        this.dispatch(CMD.UnlockChargingGun);
        break;
      case 'keyDriving':
        this.dispatch(CMD.UnlockKeyDriving);
        break;
      case 'preWake':
        this.dispatch(CMD.RemotePreWake);
        break;
      case 'refresh':
        this.refresh(true, false);
        break;
    }
  }

  private tapTile(a: QuickAction): void {
    if (a.hold) {
      this.toast(a.title + '：请长按执行');
      return;
    }
    this.runQuick(a.key);
  }

  private holdTile(a: QuickAction): void {
    if (a.hold) {
      this.runQuick(a.key);
    }
  }

  /* --------------------------------------------------------------------- */
  /* action lists                                                          */
  /* --------------------------------------------------------------------- */

  private homeActions(): QuickAction[] {
    const s = this.snapshot;
    const list: QuickAction[] = [];
    list.push(new QuickAction('lock', '锁车', s.doorsLocked ? '已上锁' : '轻点落锁', false, s.doorsLocked));
    list.push(new QuickAction('unlock', '解锁', s.doorsLocked ? '轻点解锁' : '已解锁', false, !s.doorsLocked));
    list.push(new QuickAction('trunkOpen', '开尾门', '长按开启', true, s.trunkOpen));
    list.push(new QuickAction('search', '寻车', '闪灯鸣笛', false, false));
    list.push(new QuickAction('windowClose', '关车窗', '轻点关闭', false, s.windowsClosed));
    list.push(new QuickAction('air', s.airOn ? '关空调' : '开空调', s.airOn ? '轻点关闭' : '轻点开启',
      false, s.airOn));
    list.push(new QuickAction('sentry', '哨兵模式', s.sentry === 1 ? '已开启' : '已关闭', false, s.sentry === 1));
    list.push(new QuickAction('engineStart', '远程启动', '长按启动', true, s.engineStatus === 1));
    return list;
  }

  private doorActions(): QuickAction[] {
    const s = this.snapshot;
    const list: QuickAction[] = [];
    list.push(new QuickAction('lock', '锁车', '轻点落锁', false, s.doorsLocked));
    list.push(new QuickAction('unlock', '解锁', '轻点解锁', false, !s.doorsLocked));
    list.push(new QuickAction('windowClose', '关车窗', '轻点关闭', false, s.windowsClosed));
    list.push(new QuickAction('windowOpen', '开车窗', '长按开启', true, s.windowsOpen));
    list.push(new QuickAction('windowSlit', '车窗留缝', '长按执行', true, false));
    list.push(new QuickAction('dormerOpen', '开遮阳帘', '轻点打开', false, s.sunroofOpen));
    list.push(new QuickAction('dormerClose', '关遮阳帘', '轻点关闭', false, !s.sunroofOpen));
    list.push(new QuickAction('trunkOpen', '开尾门', '长按开启', true, s.trunkOpen));
    list.push(new QuickAction('trunkClose', '关尾门', '轻点关闭', false, !s.trunkOpen));
    return list;
  }

  private findActions(): QuickAction[] {
    const list: QuickAction[] = [];
    list.push(new QuickAction('search', '寻车', '闪灯鸣笛', false, false));
    list.push(new QuickAction('flash', '闪灯', '轻点闪烁', false, false));
    list.push(new QuickAction('whistle', '鸣笛', '轻点鸣笛', false, false));
    return list;
  }

  private moreActions(): QuickAction[] {
    const s = this.snapshot;
    const list: QuickAction[] = [];
    list.push(new QuickAction('chargeGun', '慢充枪解锁', '长按执行', true, false));
    list.push(new QuickAction('keyDriving', '无钥匙驾驶', '需控车 PIN', false, false));
    list.push(new QuickAction('engineStart', '远程启动', '长按启动', true, s.engineStatus === 1));
    list.push(new QuickAction('engineStop', '远程熄火', '轻点熄火', false, false));
    list.push(new QuickAction('preWake', '远程预唤醒', '轻点唤醒', false, false));
    return list;
  }

  /* --------------------------------------------------------------------- */
  /* schedules                                                             */
  /* --------------------------------------------------------------------- */

  private saveChargePlan(): void {
    if (hmOf(this.reserveStart).length === 0) {
      this.toast('请输入有效时间（如 22:00）');
      return;
    }
    if (!this.untilFull && hmOf(this.reserveStop).length === 0) {
      this.toast('请输入有效结束时间（如 06:00）');
      return;
    }
    this.dispatch(CMD.ReserveCharge,
      reserveChargeArgs(this.snapshot, true, this.reserveStart, this.reserveStop, this.untilFull));
  }

  private cancelChargePlan(): void {
    this.dispatch(CMD.CancelReserve,
      reserveChargeArgs(this.snapshot, false, this.reserveStart, this.reserveStop, this.untilFull));
  }

  private saveHeat(): void {
    if (hmOf(this.heatTime).length === 0) {
      this.toast('请输入有效时间（如 07:00）');
      return;
    }
    this.dispatch(CMD.ReservationBatteryHeating, batteryHeatArgs(this.snapshot, true, this.heatTime));
  }

  private cancelHeat(): void {
    this.dispatch(CMD.CancelReserveBatteryHeating, batteryHeatArgs(this.snapshot, false, this.heatTime));
  }

  private saveAirPlan(): void {
    if (hmOf(this.airPlanTime).length === 0) {
      this.toast('请输入有效时间（如 07:00）');
      return;
    }
    this.dispatch(CMD.ReserveCycleOpenAir,
      reserveAirArgs(this.snapshot, this.airPlanTime, this.airPlanTemp.toString(), this.airPlanWeeks));
  }

  private cancelAirPlan(): void {
    this.dispatch(CMD.CancelReserveCycleOpenAir,
      reserveAirArgs(this.snapshot, this.airPlanTime, this.airPlanTemp.toString(), this.airPlanWeeks));
  }

  private saveChargeLimit(): void {
    const args = new Map<string, string>();
    args.set('preSetChargeSoc', this.chargeLimit.toString());
    this.dispatch(CMD.SetChargeSoc, args);
  }

  /* --------------------------------------------------------------------- */
  /* digital key                                                           */
  /* --------------------------------------------------------------------- */

  private async ensureBlePermission(): Promise<boolean> {
    try {
      const mgr = abilityAccessCtrl.createAtManager();
      const result = await mgr.requestPermissionsFromUser(this.getAbilityContext(),
        ['ohos.permission.ACCESS_BLUETOOTH']);
      if (result.authResults.length === 0) {
        return false;
      }
      return result.authResults[0] === 0;
    } catch (e) {
      return false;
    }
  }

  private async downloadKey(): Promise<void> {
    const ble = this.ble;
    if (ble === null || this.busy) {
      return;
    }
    this.busy = true;
    this.busyLabel = '下载数字钥匙';
    try {
      const out = await ble.downloadKey(this.bleKeyReady);
      this.toast(out.ok ? '数字钥匙已就绪' : (out.message.length > 0 ? out.message : '钥匙下载失败'));
    } catch (e) {
      this.toast('钥匙下载异常');
    } finally {
      this.busy = false;
      this.syncBleUi();
      this.handleExpired();
    }
  }

  private async connectKey(): Promise<void> {
    const ble = this.ble;
    if (ble === null || this.busy) {
      return;
    }
    const granted = await this.ensureBlePermission();
    if (!granted) {
      this.toast('未授予蓝牙权限');
      return;
    }
    this.busy = true;
    this.busyLabel = '连接车辆蓝牙';
    try {
      const ok = await ble.connectKey();
      if (ok) {
        this.toast('蓝牙数字钥匙已连接');
      } else {
        const reason = ble.error.length > 0 ? ble.error : '未发现车辆蓝牙，请靠近车辆重试';
        this.toast(reason);
      }
    } catch (e) {
      this.toast('蓝牙连接异常');
    } finally {
      this.busy = false;
      this.syncBleUi();
      this.handleExpired();
    }
  }

  private disconnectKey(): void {
    const ble = this.ble;
    if (ble !== null) {
      ble.disconnect();
      this.syncBleUi();
      this.toast('已断开蓝牙钥匙');
    }
  }

  private bleStateText(): string {
    switch (this.bleState) {
      case BLE_SCANNING:
        return '正在扫描车辆蓝牙…';
      case BLE_NEARBY:
        return '发现车辆，正在鉴权…';
      case BLE_CONNECTED:
        return this.bleOffline > 0 ? '蓝牙控车就绪' : '蓝牙钥匙离线次数已用尽';
      case BLE_UNAVAILABLE:
        return '蓝牙不可用';
      default:
        return this.bleKeyReady ? '已下载钥匙，未连接' : '尚未下载数字钥匙';
    }
  }

  /* --------------------------------------------------------------------- */
  /* vehicles / appearance                                                 */
  /* --------------------------------------------------------------------- */

  private async openVehicleList(): Promise<void> {
    const api = this.api;
    if (api === null) {
      return;
    }
    this.showVehicles = true;
    this.vehiclesLoading = true;
    this.vehiclesMessage = '';
    const out = await api.fetchMemberVehicles();
    this.vehiclesLoading = false;
    this.vehicles = out.vehicles;
    if (!out.ok) {
      this.vehiclesMessage = out.message;
    }
    this.handleExpired();
  }

  private async switchTo(v: MemberVehicle): Promise<void> {
    const api = this.api;
    if (api === null || this.switching) {
      return;
    }
    if (v.vin.toUpperCase() === this.currentVin().toUpperCase() && this.hasCar()) {
      this.showVehicles = false;
      return;
    }
    this.switching = true;
    const out = await api.switchVehicle(v);
    this.switching = false;
    if (out.session !== null) {
      this.session = out.session;
      this.showVehicles = false;
      this.editorsLoaded = false;
      this.snapshot = new VehicleSnapshot();
      this.toast('已切换车辆');
      const ble = this.ble;
      if (ble !== null) {
        ble.syncFromSession();
        this.syncBleUi();
      }
      await this.refresh(false, true);
    } else {
      this.vehiclesMessage = out.message;
      this.toast(out.message);
    }
    this.handleExpired();
  }

  private setTheme(id: string): void {
    const store = this.store;
    this.themeId = id;
    this.pal = paletteFor(id, this.dark);
    if (store !== null) {
      store.setThemeId(id);
    }
  }

  private setDark(dark: boolean): void {
    if (dark === this.dark) {
      return;
    }
    const store = this.store;
    this.dark = dark;
    this.pal = paletteFor(this.themeId, dark);
    if (store !== null) {
      store.setDarkMode(dark);
    }
  }

  private performLogout(): void {
    const api = this.api;
    const store = this.store;
    const mobile = this.session !== null ? this.session.mobile : this.phone;
    if (api !== null) {
      api.logout();
    } else if (store !== null) {
      store.clear();
    }
    const ble = this.ble;
    if (ble !== null) {
      ble.disconnect();
    }
    this.stopPolling();
    this.session = null;
    this.snapshot = new VehicleSnapshot();
    this.editorsLoaded = false;
    this.pinVisible = false;
    this.smsVisible = false;
    this.showVehicles = false;
    this.tab = 0;
    this.phone = mobile;
    this.syncBleUi();
    this.toast('已退出登录');
  }

  private confirmLogout(): void {
    AlertDialog.show({
      title: '退出登录',
      message: '退出后需要重新登录才能远程控车，本机保存的数字钥匙材料会保留。',
      autoCancel: true,
      primaryButton: {
        value: '取消',
        action: () => {
        }
      },
      secondaryButton: {
        value: '退出登录',
        fontColor: this.pal.alert,
        action: () => {
          this.performLogout();
        }
      }
    });
  }

  /* --------------------------------------------------------------------- */
  /* UI                                                                    */
  /* --------------------------------------------------------------------- */

  build() {
    Stack() {
      if (this.session === null) {
        this.loginView()
      } else {
        this.mainView()
      }
      if (this.pinVisible) {
        this.pinOverlay()
      }
      if (this.smsVisible) {
        this.smsOverlay()
      }
      if (this.showVehicles) {
        this.vehicleSheet()
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.pal.bg)
  }

  /* ------------------------------- login ------------------------------- */

  @Builder
  loginView() {
    Stack() {
      Column()
        .width(260)
        .height(260)
        .borderRadius(130)
        .backgroundColor(tintColor(this.pal.live, '14'))
        .position({ x: '-30%', y: '-12%' })
        .hitTestBehavior(HitTestMode.None)
      Column()
        .width(200)
        .height(200)
        .borderRadius(100)
        .backgroundColor(tintColor(this.pal.accent2, '10'))
        .position({ x: '62%', y: '72%' })
        .hitTestBehavior(HitTestMode.None)
      Scroll() {
        Column({ space: 18 }) {
          Row({ space: 8 }) {
            Text('zoom').fontSize(38).fontWeight(FontWeight.Bold).fontColor(this.pal.text)
            Text('.').fontSize(38).fontWeight(FontWeight.Bold).fontColor(this.pal.live)
          }
          .width('100%')
          .justifyContent(FlexAlign.Start)

          Column({ space: 4 }) {
            Text('EZ-60 鸿蒙座舱伴侣').fontSize(15).fontColor(this.pal.text2)
            Text('远程车况 · 云端控车 · 蓝牙数字钥匙').fontSize(11).fontColor(this.pal.text3)
          }
          .width('100%')
          .alignItems(HorizontalAlign.Start)

          Column({ space: 12 }) {
            TextInput({ text: this.phone, placeholder: '手机号' })
              .type(InputType.Number)
              .maxLength(11)
              .height(46)
              .fontSize(15)
              .fontColor(this.pal.text)
              .placeholderColor(this.pal.text3)
              .caretColor(this.pal.live)
              .backgroundColor(this.pal.card2)
              .borderRadius(12)
              .onChange((value: string) => {
                this.phone = value;
              })
            Row({ space: 10 }) {
              TextInput({ text: this.code, placeholder: '短信验证码' })
                .type(InputType.Number)
                .maxLength(6)
                .layoutWeight(1)
                .height(46)
                .fontSize(15)
                .fontColor(this.pal.text)
                .placeholderColor(this.pal.text3)
                .caretColor(this.pal.live)
                .backgroundColor(this.pal.card2)
                .borderRadius(12)
                .onChange((value: string) => {
                  this.code = value;
                })
              Button(this.smsCountdown > 0 ? this.smsCountdown.toString() + ' s' : '获取验证码')
                .height(46)
                .fontSize(12)
                .fontColor(this.smsCountdown > 0 ? this.pal.text3 : this.pal.ink)
                .backgroundColor(this.pal.card2)
                .borderRadius(12)
                .enabled(this.smsCountdown === 0 && !this.busy)
                .onClick(() => {
                  this.sendLoginSms();
                })
            }
            .width('100%')

            if (this.loginError.length > 0) {
              Text(this.loginError)
                .fontSize(11)
                .fontColor(this.pal.alert)
                .width('100%')
            }

            Button(this.busy ? this.busyLabel + '…' : '登录')
              .height(48)
              .width('100%')
              .fontSize(15)
              .fontWeight(FontWeight.Medium)
              .fontColor(this.pal.onLive)
              .backgroundColor(this.pal.live)
              .borderRadius(14)
              .enabled(!this.busy)
              .onClick(() => {
                this.doLogin();
              })

            Text('登录即表示同意《用户协议》与《隐私政策》。本应用为第三方开源客户端，与长安马自达官方无关。')
              .fontSize(10)
              .fontColor(this.pal.text3)
              .lineHeight(15)
          }
          .width('100%')
          .padding(16)
          .backgroundColor(this.pal.card)
          .borderRadius(20)
          .border({ width: 1, color: this.pal.line })

          Row() {
            Text('GPL-3.0 · 基于 ez60-key 改造').fontSize(10).fontColor(this.pal.text3)
          }
          .width('100%')
          .justifyContent(FlexAlign.Center)
          .padding({ top: 8, bottom: 20 })
        }
        .width('100%')
        .padding({ left: 24, right: 24, top: 64 })
      }
      .width('100%')
      .height('100%')
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.pal.bg)
  }

  /* -------------------------------- main -------------------------------- */

  @Builder
  mainView() {
    Column() {
      this.headerBar()
      if (!this.hasCar()) {
        this.bindingBanner()
      }
      if (this.tab === 0) {
        this.homeTab()
      } else if (this.tab === 1) {
        this.controlTab()
      } else if (this.tab === 2) {
        this.climateTab()
      } else if (this.tab === 3) {
        this.healthTab()
      } else {
        this.meTab()
      }
      this.tabBar()
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.pal.bg)
  }

  @Builder
  headerBar() {
    Row() {
      Column({ space: 3 }) {
        Text(this.carName())
          .fontSize(20)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.pal.text)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Text(this.carSubtitle())
          .fontSize(11)
          .fontColor(this.pal.text2)
          .maxLines(1)
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)

      Column({ space: 3 }) {
        Row({ space: 6 }) {
          if (this.refreshing) {
            LoadingProgress().width(13).height(13).color(this.pal.live)
          } else {
            Circle().width(6).height(6).fill(this.snapshot.stale ? this.pal.attn : this.pal.positive)
          }
          Text(this.snapshot.stale ? '待同步' : '在线')
            .fontSize(10)
            .fontColor(this.snapshot.stale ? this.pal.attn : this.pal.positive)
          Text('刷新')
            .fontSize(11)
            .fontColor(this.pal.ink)
            .onClick(() => {
              this.refresh(true, false);
            })
        }
        Text(this.snapshot.stale ? '尚未同步车况' : this.snapshot.syncedAt)
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .alignItems(HorizontalAlign.End)
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 10 })
  }

  @Builder
  bindingBanner() {
    Row({ space: 8 }) {
      Column({ space: 2 }) {
        Text(this.bindMessage.length > 0 ? this.bindMessage : '账号尚未绑定车辆')
          .fontSize(11)
          .fontColor(this.pal.attn)
          .maxLines(2)
        Text('请确认已在官方 App 绑定 EZ-60，或稍后重试')
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
      Text('重新绑定')
        .fontSize(11)
        .fontColor(this.pal.ink)
        .onClick(() => {
          this.retryBinding();
        })
    }
    .width('100%')
    .padding({ left: 14, right: 14, top: 10, bottom: 10 })
    .backgroundColor(tintColor(this.pal.attn, '16'))
    .borderRadius(12)
    .margin({ left: 16, right: 16, bottom: 8 })
  }

  @Builder
  tabBar() {
    Column() {
      Divider().color(this.pal.line).strokeWidth(1)
      Row() {
        this.tabItem('首页', 0)
        this.tabItem('车控', 1)
        this.tabItem('空调', 2)
        this.tabItem('车况', 3)
        this.tabItem('我的', 4)
      }
      .width('100%')
      .height(56)
    }
    .width('100%')
    .backgroundColor(this.pal.bgTop)
  }

  @Builder
  tabItem(label: string, index: number) {
    Column({ space: 5 }) {
      Circle()
        .width(5)
        .height(5)
        .fill(this.tab === index ? this.pal.live : this.pal.bgTop)
      Text(label)
        .fontSize(12)
        .fontWeight(this.tab === index ? FontWeight.Medium : FontWeight.Regular)
        .fontColor(this.tab === index ? this.pal.text : this.pal.text3)
    }
    .layoutWeight(1)
    .height(56)
    .justifyContent(FlexAlign.Center)
    .onClick(() => {
      this.tab = index;
    })
  }

  /* ------------------------------- home -------------------------------- */

  @Builder
  homeTab() {
    Scroll() {
      Column({ space: 12 }) {
        this.heroCard()

        if (this.laserHint()) {
          Text('激光版车型使用 VDP 通道，当前版本暂不支持车况与云端控车')
            .fontSize(10)
            .fontColor(this.pal.attn)
            .width('100%')
            .padding(10)
            .backgroundColor(tintColor(this.pal.attn, '12'))
            .borderRadius(10)
        }

        Text('快捷控车')
          .fontSize(12)
          .fontColor(this.pal.text2)
          .width('100%')
          .margin({ top: 2 })
        this.tileGrid(this.homeActions(), '23.5%')

        this.stateCard()
        this.locationCard()
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 2, bottom: 24 })
    }
    .layoutWeight(1)
    .width('100%')
    .scrollBar(BarState.Off)
    .edgeEffect(EdgeEffect.Spring)
  }

  @Builder
  heroCard() {
    Column({ space: 14 }) {
      Row() {
        Column({ space: 3 }) {
          Text(this.carSubtitle())
            .fontSize(10)
            .fontColor(this.pal.text2)
          Text(this.snapshot.stale ? '等待车况数据' : ('更新于 ' + this.snapshot.syncedAt))
            .fontSize(9)
            .fontColor(this.pal.text3)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Row({ space: 5 }) {
          Circle()
            .width(6)
            .height(6)
            .fill(this.snapshot.doorsLocked ? this.pal.positive : this.pal.attn)
          Text(this.snapshot.doorsLocked ? '已锁车' : '未锁车')
            .fontSize(10)
            .fontColor(this.snapshot.doorsLocked ? this.pal.positive : this.pal.attn)
        }
      }
      .width('100%')

      Row() {
        Column({ space: 2 }) {
          Row() {
            Text(this.snapshot.socDsp.toString())
              .fontSize(54)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal.text)
            Text('%')
              .fontSize(18)
              .fontColor(this.pal.text2)
              .margin({ left: 2, bottom: 26 })
          }
          Text('剩余续航 ' + this.snapshot.rangeText + ' km')
            .fontSize(11)
            .fontColor(this.pal.text2)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)

        Column({ space: 4 }) {
          Text(this.snapshot.chargeLabel)
            .fontSize(12)
            .fontColor(this.pal.ink)
          Text(this.snapshot.chargePower.length > 0 ? this.snapshot.chargePower + ' kW' : '—')
            .fontSize(18)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text(this.snapshot.remainChargeTime.length > 0 ? this.snapshot.remainChargeTime : ' ')
            .fontSize(9)
            .fontColor(this.pal.text3)
        }
        .alignItems(HorizontalAlign.End)
      }
      .width('100%')

      Progress({ value: this.snapshot.socDsp, total: 100, type: ProgressType.Linear })
        .width('100%')
        .height(8)
        .color(this.pal.live)
        .backgroundColor(tintColor(this.pal.live, '22'))

      Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.Start }) {
        this.statusPill(this.snapshot.doorsLocked ? '车门已锁' : '车门未锁', this.snapshot.doorsLocked)
        this.statusPill(this.snapshot.windowsClosed ? '车窗已关' : '车窗未关', this.snapshot.windowsClosed)
        this.statusPill(this.snapshot.trunkOpen ? '尾门开启' : '尾门关闭', !this.snapshot.trunkOpen)
        this.statusPill(this.snapshot.airOn ? '空调开启' : '空调关闭', this.snapshot.airOn)
        this.statusPill(this.snapshot.sentry === 1 ? '哨兵开启' : '哨兵关闭', this.snapshot.sentry === 1)
        if (this.bleState === BLE_CONNECTED) {
          this.statusPill('蓝牙已连', true)
        }
        if (this.snapshot.hasFuel) {
          this.statusPill('燃油 ' + this.snapshot.remainedOilMile.toString() + ' km', true)
        }
      }
      .width('100%')
    }
    .width('100%')
    .padding(18)
    .backgroundColor(this.pal.card)
    .borderRadius(22)
    .linearGradient({
      angle: 140,
      colors: [[tintColor(this.pal.live, '2A'), 0.0], [this.pal.card, 0.55]]
    })
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  statusPill(label: string, on: boolean) {
    Row({ space: 4 }) {
      Circle()
        .width(5)
        .height(5)
        .fill(on ? this.pal.positive : this.pal.text3)
      Text(label)
        .fontSize(9)
        .fontColor(on ? this.pal.text : this.pal.text2)
    }
    .padding({ left: 8, right: 8, top: 5, bottom: 5 })
    .backgroundColor(on ? tintColor(this.pal.positive, '14') : this.pal.card2)
    .borderRadius(8)
    .margin({ right: 6, bottom: 6 })
  }

  @Builder
  tileGrid(actions: QuickAction[], widthPct: string) {
    Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.SpaceBetween }) {
      ForEach(actions, (a: QuickAction) => {
        this.actionTile(a, widthPct)
      }, (a: QuickAction) => a.key + '|' + a.title + '|' + a.sub + '|' + (a.active ? '1' : '0') +
        '|' + (a.hold ? '1' : '0') + '|' + this.themeId + '|' + (this.dark ? '1' : '0'))
    }
    .width('100%')
  }

  @Builder
  actionTile(a: QuickAction, widthPct: string) {
    Column({ space: 4 }) {
      Row() {
        Circle()
          .width(7)
          .height(7)
          .fill(a.active ? this.pal.live : this.pal.text3)
        Blank()
        if (a.hold) {
          Text('长按')
            .fontSize(8)
            .fontColor(this.pal.text3)
            .padding({ left: 5, right: 5, top: 2, bottom: 2 })
            .backgroundColor(this.pal.card2)
            .borderRadius(5)
        }
      }
      .width('100%')

      Text(a.title)
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .fontColor(this.pal.text)
        .maxLines(1)
      Text(a.sub)
        .fontSize(9)
        .fontColor(this.pal.text3)
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
    }
    .alignItems(HorizontalAlign.Start)
    .width(widthPct)
    .height(82)
    .padding(11)
    .margin({ bottom: 9 })
    .backgroundColor(a.active ? tintColor(this.pal.live, '18') : this.pal.card)
    .borderRadius(15)
    .border({ width: 1, color: a.active ? tintColor(this.pal.live, '55') : this.pal.line })
    .onClick(() => {
      this.tapTile(a);
    })
    .gesture(
      LongPressGesture({ repeat: false, duration: 900 })
        .onAction(() => {
          this.holdTile(a);
        })
    )
  }

  @Builder
  stateCard() {
    Column({ space: 10 }) {
      Text('车辆状态')
        .fontSize(12)
        .fontColor(this.pal.text2)
        .width('100%')
      this.kvRow('车门', this.snapshot.doorsLocked ? '已上锁' : '未上锁',
        this.snapshot.doorsLocked ? 1 : 2)
      this.kvRow('车窗', this.snapshot.windowsClosed ? '全部关闭' : '有车窗未关',
        this.snapshot.windowsClosed ? 1 : 2)
      this.kvRow('尾门', this.snapshot.trunkOpen ? '已开启' : '已关闭', this.snapshot.trunkOpen ? 2 : 0)
      this.kvRow('遮阳帘', this.snapshot.sunroofOpen ? '已打开' : '已关闭', 0)
      this.kvRow('空调', this.snapshot.airOn ?
        ('开启 · ' + this.snapshot.airTempText + '°C') : '已关闭', this.snapshot.airOn ? 1 : 0)
      this.kvRow('哨兵模式', this.snapshot.sentry === 1 ? '已开启' : '已关闭', this.snapshot.sentry === 1 ? 1 : 0)
      this.kvRow('总里程', this.snapshot.totalOdometer + ' km', 0)
      this.kvRow('剩余燃油', this.snapshot.hasFuel ?
        (this.snapshot.remainedOilMile.toString() + ' km') : '—', 0)
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  kvRow(label: string, value: string, tone: number) {
    Row() {
      Text(label)
        .fontSize(12)
        .fontColor(this.pal.text2)
      Blank()
      Text(value)
        .fontSize(12)
        .fontColor(tone === 1 ? this.pal.positive : (tone === 2 ? this.pal.attn : this.pal.text))
        .maxLines(1)
    }
    .width('100%')
    .padding({ top: 3, bottom: 3 })
  }

  @Builder
  locationCard() {
    Column({ space: 8 }) {
      Row() {
        Text('车辆位置')
          .fontSize(12)
          .fontColor(this.pal.text2)
        Blank()
        Text(this.snapshot.validGps === 1 ? 'GPS 有效' : 'GPS 未定位')
          .fontSize(9)
          .fontColor(this.snapshot.validGps === 1 ? this.pal.positive : this.pal.text3)
      }
      .width('100%')
      Text(this.snapshot.address)
        .fontSize(13)
        .fontColor(this.pal.text)
        .width('100%')
        .maxLines(2)
      Row() {
        Text(this.snapshot.hasFix ?
          (this.snapshot.lng.toFixed(6) + ', ' + this.snapshot.lat.toFixed(6)) : '坐标未同步')
          .fontSize(10)
          .fontColor(this.pal.text3)
        Blank()
        Text('定位时间 ' + this.snapshot.gpsTime)
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  /* ------------------------------ controls ----------------------------- */

  @Builder
  controlTab() {
    Scroll() {
      Column({ space: 12 }) {
        this.sectionTitle('车门 · 车窗')
        this.tileGrid(this.doorActions(), '31.5%')

        this.sectionTitle('寻车 · 警示')
        this.tileGrid(this.findActions(), '31.5%')

        this.sectionTitle('座椅 · 方向盘')
        this.seatCard()

        this.sectionTitle('更多')
        this.tileGrid(this.moreActions(), '31.5%')

        Text('长按 0.9 秒执行高风险指令；无钥匙驾驶需要 6 位控车 PIN。指令需车辆在线或处于近车蓝牙范围。')
          .fontSize(9)
          .fontColor(this.pal.text3)
          .lineHeight(14)
          .width('100%')
          .padding(12)
          .backgroundColor(this.pal.card)
          .borderRadius(12)
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 2, bottom: 24 })
    }
    .layoutWeight(1)
    .width('100%')
    .scrollBar(BarState.Off)
    .edgeEffect(EdgeEffect.Spring)
  }

  @Builder
  sectionTitle(text: string) {
    Text(text)
      .fontSize(12)
      .fontColor(this.pal.text2)
      .width('100%')
      .margin({ top: 4 })
  }

  @Builder
  seatCard() {
    Column({ space: 12 }) {
      this.seatHead('主驾加热', this.snapshot.lfSeatUi)
      this.seatLevels(this.snapshot.lfSeatUi, 'lf', false)
      Divider().color(this.pal.line)
      this.seatHead('主驾通风', this.snapshot.lfSeatVentUi)
      this.seatLevels(this.snapshot.lfSeatVentUi, 'lf', true)
      Divider().color(this.pal.line)
      this.seatHead('副驾加热', this.snapshot.rfSeatUi)
      this.seatLevels(this.snapshot.rfSeatUi, 'rf', false)
      Divider().color(this.pal.line)
      this.seatHead('副驾通风', this.snapshot.rfSeatVentUi)
      this.seatLevels(this.snapshot.rfSeatVentUi, 'rf', true)
      Divider().color(this.pal.line)
      Row() {
        Text('方向盘加热')
          .fontSize(12)
          .fontColor(this.pal.text)
          .layoutWeight(1)
        Toggle({ type: ToggleType.Switch, isOn: this.snapshot.wheelHeat === 1 })
          .selectedColor(this.pal.live)
          .onChange((isOn: boolean) => {
            this.toggleWheelHeat(isOn);
          })
      }
      .width('100%')
      Text('同一座椅的加热与通风互斥，开启一个会自动关闭另一个。')
        .fontSize(9)
        .fontColor(this.pal.text3)
        .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  seatHead(label: string, level: number) {
    Row() {
      Text(label)
        .fontSize(12)
        .fontColor(this.pal.text)
      Blank()
      Text(level > 0 ? level.toString() + ' 档' : '关闭')
        .fontSize(10)
        .fontColor(level > 0 ? this.pal.ink : this.pal.text3)
    }
    .width('100%')
  }

  @Builder
  seatLevels(current: number, zone: string, vent: boolean) {
    Row({ space: 8 }) {
      ForEach(SEAT_LEVELS, (level: number) => {
        Text(level === 0 ? '关' : (level.toString() + ' 档'))
          .fontSize(11)
          .textAlign(TextAlign.Center)
          .layoutWeight(1)
          .height(32)
          .fontColor(current === level ? this.pal.onLive : this.pal.text2)
          .backgroundColor(current === level ? this.pal.live : this.pal.card2)
          .borderRadius(9)
          .onClick(() => {
            this.setSeat(zone, vent, level);
          })
      }, (level: number) => zone + (vent ? 'v' : 'h') + level.toString() + '|' +
        (current === level ? '1' : '0') + '|' + this.themeId + '|' + (this.dark ? '1' : '0'))
    }
    .width('100%')
  }

  /* ------------------------------- climate ----------------------------- */

  @Builder
  climateTab() {
    Scroll() {
      Column({ space: 12 }) {
        this.acCard()

        this.sectionTitle('快速除霜 · 净化')
        Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.SpaceBetween }) {
          this.toggleTile('前除霜', this.snapshot.frontDefrostOn, '快速清除前风挡雾气', () => {
            this.toggleFrontDefrost();
          })
          this.toggleTile('后除霜', this.snapshot.rearDefrostOn, '加热后风挡与外后视镜', () => {
            this.toggleRearDefrost();
          })
          this.toggleTile('空气净化', this.snapshot.purifierOn, '座舱空气净化', () => {
            this.togglePurifier();
          })
        }
        .width('100%')

        this.sectionTitle('座椅 · 方向盘')
        this.seatCard()

        this.sectionTitle('预约空调')
        this.airPlanCard()

        Text('空调与座椅指令需要车辆在线；开空调会同步温度，关闭后再次开启将沿用设定温度。')
          .fontSize(9)
          .fontColor(this.pal.text3)
          .lineHeight(14)
          .width('100%')
          .padding(12)
          .backgroundColor(this.pal.card)
          .borderRadius(12)
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 2, bottom: 24 })
    }
    .layoutWeight(1)
    .width('100%')
    .scrollBar(BarState.Off)
    .edgeEffect(EdgeEffect.Spring)
  }

  @Builder
  acCard() {
    Column({ space: 14 }) {
      Row() {
        Column({ space: 3 }) {
          Text('座舱空调')
            .fontSize(14)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text(this.snapshot.airOn ? '运行中' : '已关闭')
            .fontSize(10)
            .fontColor(this.snapshot.airOn ? this.pal.positive : this.pal.text3)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Text(this.snapshot.airOn ? '关闭' : '开启')
          .fontSize(12)
          .fontColor(this.snapshot.airOn ? this.pal.alert : this.pal.onLive)
          .padding({ left: 16, right: 16, top: 8, bottom: 8 })
          .backgroundColor(this.snapshot.airOn ? tintColor(this.pal.alert, '1A') : this.pal.live)
          .borderRadius(10)
          .onClick(() => {
            this.toggleAir();
          })
      }
      .width('100%')

      Row({ space: 18 }) {
        Text('−')
          .fontSize(26)
          .fontColor(this.pal.text2)
          .width(44)
          .height(44)
          .textAlign(TextAlign.Center)
          .backgroundColor(this.pal.card2)
          .borderRadius(22)
          .onClick(() => {
            this.changeAcTemp(-1);
          })
        Column({ space: 2 }) {
          Row() {
            Text(this.acTemp.toString())
              .fontSize(44)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal.text)
            Text('°C')
              .fontSize(16)
              .fontColor(this.pal.text2)
              .margin({ left: 2, bottom: 20 })
          }
          Text(this.snapshot.vehicleTemperature.length > 0 ?
            ('车内 ' + this.snapshot.vehicleTemperature + '°C') : '温度设定 18 – 32 °C')
            .fontSize(9)
            .fontColor(this.pal.text3)
        }
        .layoutWeight(1)
        Text('+')
          .fontSize(24)
          .fontColor(this.pal.text2)
          .width(44)
          .height(44)
          .textAlign(TextAlign.Center)
          .backgroundColor(this.pal.card2)
          .borderRadius(22)
          .onClick(() => {
            this.changeAcTemp(1);
          })
      }
      .width('100%')
      .justifyContent(FlexAlign.Center)

      Row({ space: 8 }) {
        ForEach([18, 20, 22, 24, 26, 28], (temp: number) => {
          Text(temp.toString() + '°')
            .fontSize(11)
            .textAlign(TextAlign.Center)
            .layoutWeight(1)
            .height(32)
            .fontColor(this.acTemp === temp ? this.pal.onLive : this.pal.text2)
            .backgroundColor(this.acTemp === temp ? this.pal.live : this.pal.card2)
            .borderRadius(8)
            .onClick(() => {
              this.acTemp = temp;
              this.airPlanTemp = temp;
              if (this.snapshot.airOn) {
                this.openAirWithTemp(temp);
              }
            })
        }, (temp: number) => 't' + temp.toString() + '|' + (this.acTemp === temp ? '1' : '0') +
          '|' + this.themeId + '|' + (this.dark ? '1' : '0'))
      }
      .width('100%')

      Row({ space: 8 }) {
        Text(this.snapshot.frontDefrostOn ? '前除霜已开' : '前除霜')
          .fontSize(10)
          .fontColor(this.snapshot.frontDefrostOn ? this.pal.ink : this.pal.text2)
        Divider().vertical(true).height(12).color(this.pal.line)
        Text(this.snapshot.rearDefrostOn ? '后除霜已开' : '后除霜')
          .fontSize(10)
          .fontColor(this.snapshot.rearDefrostOn ? this.pal.ink : this.pal.text2)
        Divider().vertical(true).height(12).color(this.pal.line)
        Text(this.snapshot.purifierOn ? '净化中' : '净化')
          .fontSize(10)
          .fontColor(this.snapshot.purifierOn ? this.pal.ink : this.pal.text2)
        Blank()
        Text('风量 ' + this.snapshot.frontReqWindLevel.toString())
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(20)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  toggleTile(title: string, on: boolean, sub: string, action: () => void) {
    Column({ space: 3 }) {
      Row() {
        Circle().width(6).height(6).fill(on ? this.pal.live : this.pal.text3)
        Blank()
        Text(on ? '开' : '关')
          .fontSize(9)
          .fontColor(on ? this.pal.ink : this.pal.text3)
      }
      .width('100%')
      Text(title)
        .fontSize(13)
        .fontWeight(FontWeight.Medium)
        .fontColor(this.pal.text)
      Text(sub)
        .fontSize(9)
        .fontColor(this.pal.text3)
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
    }
    .alignItems(HorizontalAlign.Start)
    .width('31.5%')
    .height(80)
    .padding(11)
    .margin({ bottom: 9 })
    .backgroundColor(on ? tintColor(this.pal.live, '18') : this.pal.card)
    .borderRadius(14)
    .border({ width: 1, color: on ? tintColor(this.pal.live, '55') : this.pal.line })
    .onClick(() => {
      action();
    })
  }

  @Builder
  airPlanCard() {
    Column({ space: 12 }) {
      Row() {
        Text('预约空调')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text(this.snapshot.acPlanSynced ?
          (this.snapshot.acPlan === 1 ? '已启用' : '未启用') : '任务未同步')
          .fontSize(9)
          .fontColor(this.snapshot.acPlan === 1 ? this.pal.positive : this.pal.text3)
      }
      .width('100%')
      Row({ space: 8 }) {
        Text('时间')
          .fontSize(11)
          .fontColor(this.pal.text2)
          .width(36)
        TextInput({ text: this.airPlanTime, placeholder: 'HH:mm' })
          .width(84)
          .height(38)
          .fontSize(13)
          .textAlign(TextAlign.Center)
          .fontColor(this.pal.text)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onChange((value: string) => {
            this.airPlanTime = value;
          })
        Text('温度')
          .fontSize(11)
          .fontColor(this.pal.text2)
        Text(this.airPlanTemp.toString() + '°C')
          .fontSize(13)
          .fontColor(this.pal.ink)
          .width(48)
          .textAlign(TextAlign.Center)
        Text('−')
          .fontSize(18)
          .fontColor(this.pal.text2)
          .width(32)
          .height(32)
          .textAlign(TextAlign.Center)
          .backgroundColor(this.pal.card2)
          .borderRadius(16)
          .onClick(() => {
            if (this.airPlanTemp > 18) {
              this.airPlanTemp = this.airPlanTemp - 1;
            }
          })
        Text('+')
          .fontSize(18)
          .fontColor(this.pal.text2)
          .width(32)
          .height(32)
          .textAlign(TextAlign.Center)
          .backgroundColor(this.pal.card2)
          .borderRadius(16)
          .onClick(() => {
            if (this.airPlanTemp < 32) {
              this.airPlanTemp = this.airPlanTemp + 1;
            }
          })
      }
      .width('100%')
      Row({ space: 8 }) {
        Text('重复')
          .fontSize(11)
          .fontColor(this.pal.text2)
          .width(36)
        Text('每天')
          .fontSize(11)
          .fontColor(this.airPlanWeeks === EVERY_DAY ? this.pal.onLive : this.pal.text2)
          .padding({ left: 14, right: 14, top: 7, bottom: 7 })
          .backgroundColor(this.airPlanWeeks === EVERY_DAY ? this.pal.live : this.pal.card2)
          .borderRadius(9)
          .onClick(() => {
            this.airPlanWeeks = EVERY_DAY;
          })
        Text('工作日')
          .fontSize(11)
          .fontColor(this.airPlanWeeks === WORK_DAYS ? this.pal.onLive : this.pal.text2)
          .padding({ left: 14, right: 14, top: 7, bottom: 7 })
          .backgroundColor(this.airPlanWeeks === WORK_DAYS ? this.pal.live : this.pal.card2)
          .borderRadius(9)
          .onClick(() => {
            this.airPlanWeeks = WORK_DAYS;
          })
        Blank()
        Text(weeksLabel(this.airPlanWeeks))
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .width('100%')
      Row({ space: 10 }) {
        Button('保存预约')
          .layoutWeight(1)
          .height(38)
          .fontSize(12)
          .fontColor(this.pal.onLive)
          .backgroundColor(this.pal.live)
          .borderRadius(11)
          .onClick(() => {
            this.saveAirPlan();
          })
        Button('取消预约')
          .layoutWeight(1)
          .height(38)
          .fontSize(12)
          .fontColor(this.pal.text2)
          .backgroundColor(this.pal.card2)
          .borderRadius(11)
          .onClick(() => {
            this.cancelAirPlan();
          })
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  /* ------------------------------- health ------------------------------ */

  @Builder
  healthTab() {
    Scroll() {
      Column({ space: 12 }) {
        this.chargeCard()
        this.chargePlanCard()
        this.heatCard()
        this.tyreCard()
        this.vehicleHealthCard()
        this.healthFlagsCard()
        this.locationCard()
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 2, bottom: 24 })
    }
    .layoutWeight(1)
    .width('100%')
    .scrollBar(BarState.Off)
    .edgeEffect(EdgeEffect.Spring)
  }

  @Builder
  chargeCard() {
    Column({ space: 12 }) {
      Row() {
        Text('电池 · 充电')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text(this.snapshot.chargeLabel)
          .fontSize(10)
          .fontColor(this.snapshot.charging ? this.pal.positive : this.pal.text2)
      }
      .width('100%')
      Row() {
        Column({ space: 2 }) {
          Row() {
            Text(this.snapshot.socDsp.toString())
              .fontSize(36)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal.text)
            Text('%')
              .fontSize(13)
              .fontColor(this.pal.text2)
              .margin({ left: 2, bottom: 16 })
          }
          Text('剩余 ' + this.snapshot.rangeText + ' km')
            .fontSize(10)
            .fontColor(this.pal.text3)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Column({ space: 4 }) {
          Text(this.snapshot.chargePower.length > 0 ? this.snapshot.chargePower + ' kW' : '未在充电')
            .fontSize(14)
            .fontColor(this.pal.ink)
          Text(this.snapshot.remainChargeTime.length > 0 ? this.snapshot.remainChargeTime : ' ')
            .fontSize(9)
            .fontColor(this.pal.text3)
          Text(this.snapshot.gunConnected ? '充电枪已连接' : '充电枪未连接')
            .fontSize(9)
            .fontColor(this.pal.text3)
        }
        .alignItems(HorizontalAlign.End)
      }
      .width('100%')

      Divider().color(this.pal.line)
      Row() {
        Text('充电上限')
          .fontSize(12)
          .fontColor(this.pal.text2)
        Blank()
        Text(this.chargeLimit.toString() + '%')
          .fontSize(13)
          .fontColor(this.pal.ink)
      }
      .width('100%')
      Slider({ value: this.chargeLimit, min: 50, max: 100, step: 5 })
        .width('100%')
        .selectedColor(this.pal.live)
        .blockColor(this.pal.live)
        .onChange((value: number, mode: SliderChangeMode) => {
          this.chargeLimit = Math.round(value);
        })
      Button('保存充电上限')
        .width('100%')
        .height(36)
        .fontSize(12)
        .fontColor(this.pal.text)
        .backgroundColor(this.pal.card2)
        .borderRadius(10)
        .onClick(() => {
          this.saveChargeLimit();
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  chargePlanCard() {
    Column({ space: 12 }) {
      Row() {
        Text('预约充电')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text(this.snapshot.chargeTasksSynced ?
          (this.snapshot.chargeReserveOn ? '已启用' : '未启用') : '任务未同步')
          .fontSize(9)
          .fontColor(this.snapshot.chargeReserveOn ? this.pal.positive : this.pal.text3)
      }
      .width('100%')
      Row({ space: 8 }) {
        Text('开始')
          .fontSize(11)
          .fontColor(this.pal.text2)
          .width(36)
        TextInput({ text: this.reserveStart, placeholder: 'HH:mm' })
          .width(84)
          .height(38)
          .fontSize(13)
          .textAlign(TextAlign.Center)
          .fontColor(this.pal.text)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onChange((value: string) => {
            this.reserveStart = value;
          })
        Text('结束')
          .fontSize(11)
          .fontColor(this.pal.text2)
        TextInput({ text: this.reserveStop, placeholder: 'HH:mm' })
          .width(84)
          .height(38)
          .fontSize(13)
          .textAlign(TextAlign.Center)
          .fontColor(this.pal.text)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .enabled(!this.untilFull)
          .opacity(this.untilFull ? 0.45 : 1)
          .onChange((value: string) => {
            this.reserveStop = value;
          })
      }
      .width('100%')
      Row() {
        Column({ space: 2 }) {
          Text('一直充至满电')
            .fontSize(12)
            .fontColor(this.pal.text)
          Text('关闭后按结束时间停止充电')
            .fontSize(9)
            .fontColor(this.pal.text3)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Toggle({ type: ToggleType.Switch, isOn: this.untilFull })
          .selectedColor(this.pal.live)
          .onChange((isOn: boolean) => {
            this.untilFull = isOn;
          })
      }
      .width('100%')
      Row({ space: 10 }) {
        Button('保存预约')
          .layoutWeight(1)
          .height(38)
          .fontSize(12)
          .fontColor(this.pal.onLive)
          .backgroundColor(this.pal.live)
          .borderRadius(11)
          .onClick(() => {
            this.saveChargePlan();
          })
        Button('取消预约')
          .layoutWeight(1)
          .height(38)
          .fontSize(12)
          .fontColor(this.pal.text2)
          .backgroundColor(this.pal.card2)
          .borderRadius(11)
          .onClick(() => {
            this.cancelChargePlan();
          })
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  heatCard() {
    Column({ space: 12 }) {
      Row() {
        Text('电池预热')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text(this.snapshot.batteryHeatSynced ?
          (this.snapshot.batteryHeatOn ? '已启用' : '未启用') : '任务未同步')
          .fontSize(9)
          .fontColor(this.snapshot.batteryHeatOn ? this.pal.positive : this.pal.text3)
      }
      .width('100%')
      Row({ space: 8 }) {
        Text('出发时间')
          .fontSize(11)
          .fontColor(this.pal.text2)
        TextInput({ text: this.heatTime, placeholder: 'HH:mm' })
          .width(84)
          .height(38)
          .fontSize(13)
          .textAlign(TextAlign.Center)
          .fontColor(this.pal.text)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onChange((value: string) => {
            this.heatTime = value;
          })
        Blank()
        Text('低温出发前预热电池')
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .width('100%')
      Row({ space: 10 }) {
        Button('开启预热')
          .layoutWeight(1)
          .height(38)
          .fontSize(12)
          .fontColor(this.pal.onLive)
          .backgroundColor(this.pal.live)
          .borderRadius(11)
          .onClick(() => {
            this.saveHeat();
          })
        Button('取消预热')
          .layoutWeight(1)
          .height(38)
          .fontSize(12)
          .fontColor(this.pal.text2)
          .backgroundColor(this.pal.card2)
          .borderRadius(11)
          .onClick(() => {
            this.cancelHeat();
          })
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  tyreCard() {
    Column({ space: 10 }) {
      Row() {
        Text('轮胎气压')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        if (!this.snapshot.health.tyres.length) {
          Text('暂无数据')
            .fontSize(9)
            .fontColor(this.pal.text3)
        }
      }
      .width('100%')
      Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.SpaceBetween }) {
        ForEach(this.snapshot.health.tyres, (t: TyreReading, index: number) => {
          Column({ space: 4 }) {
            Text(t.label)
              .fontSize(10)
              .fontColor(this.pal.text2)
            Row() {
              Text(t.kpa.toString())
                .fontSize(22)
                .fontWeight(FontWeight.Medium)
                .fontColor(t.warning ? this.pal.alert : this.pal.text)
              Text(' kPa')
                .fontSize(9)
                .fontColor(this.pal.text3)
                .margin({ bottom: 4 })
            }
          }
          .alignItems(HorizontalAlign.Start)
          .width('48%')
          .padding(12)
          .margin({ bottom: 8 })
          .backgroundColor(this.pal.card2)
          .borderRadius(12)
        }, (t: TyreReading, index: number) => t.label + index.toString() + '|' + t.kpa.toString() +
          '|' + (t.warning ? '1' : '0') + '|' + this.themeId + '|' + (this.dark ? '1' : '0'))
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  vehicleHealthCard() {
    Column({ space: 10 }) {
      Row() {
        Text('车辆健康')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text(this.snapshot.healthKnown ?
          (this.snapshot.healthOk ? '全部正常' : '有告警') : '尚未同步')
          .fontSize(9)
          .fontColor(this.snapshot.healthKnown ?
            (this.snapshot.healthOk ? this.pal.positive : this.pal.alert) : this.pal.text3)
      }
      .width('100%')

      if (this.snapshot.health.pack !== null && this.snapshot.health.pack!.hasData) {
        this.kvRow('电芯最高电压',
          round1(this.snapshot.health.pack!.cellMaxVolt) + ' V', 0)
        this.kvRow('电芯最低电压',
          round1(this.snapshot.health.pack!.cellMinVolt) + ' V', 0)
        this.kvRow('电池最高温度',
          round1(this.snapshot.health.pack!.tempMax) + ' °C', 0)
        this.kvRow('电池最低温度',
          round1(this.snapshot.health.pack!.tempMin) + ' °C', 0)
        this.kvRow('绝缘电阻',
          round1(this.snapshot.health.pack!.insulationKohm) + ' kΩ', 0)
        this.kvRow('总电压 / 总电流',
          round1(this.snapshot.health.pack!.totalVolt) + ' V · ' +
            round1(this.snapshot.health.pack!.totalCurrent) + ' A', 0)
        this.kvRow('小电瓶电压',
          round1(this.snapshot.health.pack!.auxVolt) + ' V', 0)
      }
      if (this.snapshot.health.engine !== null && this.snapshot.health.engine!.hasData) {
        Divider().color(this.pal.line)
        this.kvRow('发动机', this.snapshot.health.engine!.running ? '运行中' : '已熄火',
          this.snapshot.health.engine!.running ? 1 : 0)
        this.kvRow('转速', Math.round(this.snapshot.health.engine!.rpm).toString() + ' rpm', 0)
        this.kvRow('水温', Math.round(this.snapshot.health.engine!.waterTempC).toString() + ' °C', 0)
        this.kvRow('油耗', round1(this.snapshot.health.engine!.fuelPer100Km) + ' L/100km', 0)
      }
      Divider().color(this.pal.line)
      this.kvRow('保养剩余里程',
        this.snapshot.health.maintainKm.toString() + ' km', 0)
      this.kvRow('保养剩余天数',
        this.snapshot.health.maintainDays.toString() + ' 天', 0)
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  healthFlagsCard() {
    Column({ space: 8 }) {
      Text('告警与故障')
        .fontSize(13)
        .fontColor(this.pal.text)
        .width('100%')
      if (this.snapshot.health.alarms.length === 0) {
        Text('暂无告警信息')
          .fontSize(10)
          .fontColor(this.pal.text3)
          .width('100%')
      }
      ForEach(this.snapshot.health.alarms, (flag: HealthFlag) => {
        Row({ space: 8 }) {
          Circle()
            .width(6)
            .height(6)
            .fill(flag.active ? this.pal.alert : this.pal.text3)
          Text(flag.label)
            .fontSize(11)
            .fontColor(flag.active ? this.pal.text : this.pal.text2)
            .layoutWeight(1)
          Text(flag.active ? '告警' : '正常')
            .fontSize(9)
            .fontColor(flag.active ? this.pal.alert : this.pal.text3)
        }
        .width('100%')
        .padding({ top: 4, bottom: 4 })
      }, (flag: HealthFlag) => flag.key + '|' + flag.raw.toString() + '|' + this.themeId + '|' +
        (this.dark ? '1' : '0'))
      if (this.snapshot.health.faults.length > 0) {
        Divider().color(this.pal.line)
        ForEach(this.snapshot.health.faults, (fault: HealthFault) => {
          Row({ space: 8 }) {
            Circle()
              .width(6)
              .height(6)
              .fill(fault.count > 0 ? this.pal.alert : this.pal.text3)
            Column({ space: 2 }) {
              Text(fault.label)
                .fontSize(11)
                .fontColor(this.pal.text)
              if (fault.codes.length > 0) {
                Text(fault.codes)
                  .fontSize(9)
                  .fontColor(this.pal.text3)
              }
            }
            .layoutWeight(1)
            .alignItems(HorizontalAlign.Start)
            Text(fault.count.toString() + ' 项')
              .fontSize(9)
              .fontColor(fault.count > 0 ? this.pal.alert : this.pal.text3)
          }
          .width('100%')
          .padding({ top: 4, bottom: 4 })
        }, (fault: HealthFault) => fault.label + '|' + fault.count.toString() + '|' + fault.codes +
          '|' + this.themeId + '|' + (this.dark ? '1' : '0'))
      }
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  /* --------------------------------- me -------------------------------- */

  @Builder
  meTab() {
    Scroll() {
      Column({ space: 12 }) {
        this.accountCard()
        this.vehicleCard()
        this.appearanceCard()
        this.bleCard()
        this.aboutCard()
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 2, bottom: 24 })
    }
    .layoutWeight(1)
    .width('100%')
    .scrollBar(BarState.Off)
    .edgeEffect(EdgeEffect.Spring)
  }

  @Builder
  accountCard() {
    Row({ space: 14 }) {
      Stack() {
        Circle()
          .width(52)
          .height(52)
          .fill(tintColor(this.pal.live, '2A'))
        Text(this.accountName().length > 0 ? this.accountName().substring(0, 1) : 'Z')
          .fontSize(22)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.pal.ink)
      }
      Column({ space: 3 }) {
        Text(this.accountName())
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor(this.pal.text)
        Text(this.accountMobile())
          .fontSize(11)
          .fontColor(this.pal.text2)
        Text(this.hasCar() ? '车控通道已就绪' : '尚未绑定车辆')
          .fontSize(9)
          .fontColor(this.hasCar() ? this.pal.positive : this.pal.attn)
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
      Text('退出')
        .fontSize(11)
        .fontColor(this.pal.alert)
        .padding({ left: 12, right: 12, top: 7, bottom: 7 })
        .backgroundColor(tintColor(this.pal.alert, '14'))
        .borderRadius(9)
        .onClick(() => {
          this.confirmLogout();
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  vehicleCard() {
    Column({ space: 10 }) {
      Row() {
        Text('当前车辆')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text('切换')
          .fontSize(11)
          .fontColor(this.pal.ink)
          .onClick(() => {
            this.openVehicleList();
          })
      }
      .width('100%')
      Row({ space: 12 }) {
        Column({ space: 3 }) {
          Text(this.carName())
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text(this.carSubtitle())
            .fontSize(10)
            .fontColor(this.pal.text2)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Text(this.hasCar() ? '已绑定' : '未绑定')
          .fontSize(9)
          .fontColor(this.hasCar() ? this.pal.positive : this.pal.attn)
      }
      .width('100%')
      if (!this.hasCar() && this.bindMessage.length > 0) {
        Text(this.bindMessage)
          .fontSize(10)
          .fontColor(this.pal.attn)
          .width('100%')
      }
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  appearanceCard() {
    Column({ space: 14 }) {
      Row() {
        Text('外观主题')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Row({ space: 6 }) {
          Text('深色')
            .fontSize(10)
            .fontColor(this.pal.text2)
          Toggle({ type: ToggleType.Switch, isOn: this.dark })
            .selectedColor(this.pal.live)
            .onChange((isOn: boolean) => {
              this.setDark(isOn);
            })
        }
      }
      .width('100%')
      Row() {
        ForEach(THEME_IDS, (id: string, index: number) => {
          Column({ space: 4 }) {
            Circle()
              .width(26)
              .height(26)
              .fill(paletteFor(id, this.dark).live)
              .border({
                width: this.themeId === id ? 2 : 0,
                color: this.pal.text
              })
            Text(THEME_NAMES[index])
              .fontSize(8)
              .fontColor(this.themeId === id ? this.pal.text : this.pal.text3)
          }
          .layoutWeight(1)
          .onClick(() => {
            this.setTheme(id);
          })
        }, (id: string) => id + '|' + (this.themeId === id ? '1' : '0') + '|' + (this.dark ? '1' : '0'))
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  bleCard() {
    Column({ space: 12 }) {
      Row() {
        Text('蓝牙数字钥匙')
          .fontSize(13)
          .fontColor(this.pal.text)
        Blank()
        Text(this.bleKeyReady ? '钥匙已就绪' : '未下载')
          .fontSize(9)
          .fontColor(this.bleKeyReady ? this.pal.positive : this.pal.text3)
      }
      .width('100%')
      Row({ space: 6 }) {
        Circle()
          .width(6)
          .height(6)
          .fill(this.bleState === BLE_CONNECTED ? this.pal.positive :
            (this.bleState === BLE_SCANNING || this.bleState === BLE_NEARBY ?
              this.pal.attn : this.pal.text3))
        Text(this.bleStateText())
          .fontSize(11)
          .fontColor(this.pal.text2)
        Blank()
        Text('离线次数 ' + this.bleOffline.toString() + '/50')
          .fontSize(9)
          .fontColor(this.pal.text3)
      }
      .width('100%')
      if (this.bleMac.length > 0) {
        this.kvRow('车辆蓝牙 MAC', this.bleMac, 0)
      }
      if (this.bleError.length > 0) {
        Text(this.bleError)
          .fontSize(9)
          .fontColor(this.pal.attn)
          .width('100%')
      }
      Row({ space: 8 }) {
        Button(this.bleKeyReady ? '更新钥匙' : '下载钥匙')
          .layoutWeight(1)
          .height(36)
          .fontSize(11)
          .fontColor(this.pal.text)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onClick(() => {
            this.downloadKey();
          })
        Button('连接车辆')
          .layoutWeight(1)
          .height(36)
          .fontSize(11)
          .fontColor(this.pal.onLive)
          .backgroundColor(this.pal.live)
          .borderRadius(10)
          .onClick(() => {
            this.connectKey();
          })
        Button('断开')
          .layoutWeight(0.7)
          .height(36)
          .fontSize(11)
          .fontColor(this.pal.text2)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onClick(() => {
            this.disconnectKey();
          })
      }
      .width('100%')
      Text('近车时优先走蓝牙控车，无需车辆联网；蓝牙鉴权完成后 3 秒内执行。离线次数联网后自动补满。')
        .fontSize(9)
        .fontColor(this.pal.text3)
        .lineHeight(14)
        .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  @Builder
  aboutCard() {
    Column({ space: 10 }) {
      Text('关于')
        .fontSize(13)
        .fontColor(this.pal.text)
        .width('100%')
      this.kvRow('版本', '1.0.0 · HarmonyOS NEXT', 0)
      this.kvRow('许可证', 'GPL-3.0', 0)
      this.kvRow('上游项目', 'github.com/1zzzzzlll/ez60-key', 0)
      Text('本应用为第三方开源客户端，与长安马自达官方无关。远程控车存在安全风险，请确认车辆处于安全环境，遵守交通法规；因使用本应用造成的任何损失由用户自行承担。激光版车型的 VDP 车况通道暂未实现。')
        .fontSize(9)
        .fontColor(this.pal.text3)
        .lineHeight(15)
        .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor(this.pal.card)
    .borderRadius(18)
    .border({ width: 1, color: this.pal.line })
  }

  /* ------------------------------ overlays ----------------------------- */

  @Builder
  pinOverlay() {
    Stack() {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#99000000')
      Column({ space: 12 }) {
        Text(this.pinTitle)
          .fontSize(17)
          .fontWeight(FontWeight.Medium)
          .fontColor(this.pal.text)
        Text(this.pinSub)
          .fontSize(10)
          .fontColor(this.pal.text2)
          .textAlign(TextAlign.Center)
        TextInput({ text: this.pinInput, placeholder: '••••••' })
          .type(InputType.NUMBER_PASSWORD)
          .maxLength(6)
          .height(48)
          .fontSize(22)
          .textAlign(TextAlign.Center)
          .fontColor(this.pal.text)
          .placeholderColor(this.pal.text3)
          .caretColor(this.pal.live)
          .backgroundColor(this.pal.card2)
          .borderRadius(12)
          .onChange((value: string) => {
            this.pinInput = value;
            this.pinError = '';
          })
        if (this.pinError.length > 0) {
          Text(this.pinError)
            .fontSize(10)
            .fontColor(this.pal.alert)
            .textAlign(TextAlign.Center)
        }
        Row({ space: 10 }) {
          Button('取消')
            .layoutWeight(1)
            .height(42)
            .fontSize(13)
            .fontColor(this.pal.text2)
            .backgroundColor(this.pal.card2)
            .borderRadius(11)
            .onClick(() => {
              this.pinVisible = false;
              this.pinInput = '';
              this.pinError = '';
            })
          Button('确认')
            .layoutWeight(1)
            .height(42)
            .fontSize(13)
            .fontColor(this.pal.onLive)
            .backgroundColor(this.pal.live)
            .borderRadius(11)
            .onClick(() => {
              this.submitPin();
            })
        }
        .width('100%')
      }
      .width('84%')
      .padding(20)
      .backgroundColor(this.pal.bgTop)
      .borderRadius(20)
      .border({ width: 1, color: this.pal.line })
    }
    .width('100%')
    .height('100%')
    .alignContent(Alignment.Center)
  }

  @Builder
  smsOverlay() {
    Stack() {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#99000000')
      Column({ space: 12 }) {
        Text(this.smsType === '1' ? '新设备短信验证' : '安全短信验证')
          .fontSize(17)
          .fontWeight(FontWeight.Medium)
          .fontColor(this.pal.text)
        Text(this.smsSub)
          .fontSize(10)
          .fontColor(this.pal.text2)
          .textAlign(TextAlign.Center)
          .lineHeight(15)
        TextInput({ text: this.smsInput, placeholder: '6 位短信验证码' })
          .type(InputType.Number)
          .maxLength(6)
          .height(48)
          .fontSize(22)
          .textAlign(TextAlign.Center)
          .fontColor(this.pal.text)
          .placeholderColor(this.pal.text3)
          .caretColor(this.pal.live)
          .backgroundColor(this.pal.card2)
          .borderRadius(12)
          .onChange((value: string) => {
            this.smsInput = value;
            this.smsError = '';
          })
        if (this.smsError.length > 0) {
          Text(this.smsError)
            .fontSize(10)
            .fontColor(this.pal.alert)
            .textAlign(TextAlign.Center)
        }
        Row({ space: 10 }) {
          Button('重新发送')
            .layoutWeight(1)
            .height(40)
            .fontSize(11)
            .fontColor(this.pal.text2)
            .backgroundColor(this.pal.card2)
            .borderRadius(10)
            .enabled(!this.smsBusy)
            .onClick(() => {
              this.resendRiskSms();
            })
          Button(this.smsBusy ? '验证中…' : '验证并下发')
            .layoutWeight(1.4)
            .height(40)
            .fontSize(12)
            .fontColor(this.pal.onLive)
            .backgroundColor(this.pal.live)
            .borderRadius(10)
            .enabled(!this.smsBusy)
            .onClick(() => {
              this.submitSmsCode();
            })
        }
        .width('100%')
        Button('取消')
          .width('100%')
          .height(36)
          .fontSize(11)
          .fontColor(this.pal.text3)
          .backgroundColor(Color.Transparent)
          .onClick(() => {
            this.smsVisible = false;
            this.smsInput = '';
            this.smsError = '';
          })
      }
      .width('84%')
      .padding(20)
      .backgroundColor(this.pal.bgTop)
      .borderRadius(20)
      .border({ width: 1, color: this.pal.line })
    }
    .width('100%')
    .height('100%')
    .alignContent(Alignment.Center)
  }

  @Builder
  vehicleSheet() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#88000000')
        .onClick(() => {
          this.showVehicles = false;
        })
      Column({ space: 12 }) {
        Row() {
          Text('选择车辆')
            .fontSize(16)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Blank()
          if (this.vehiclesLoading) {
            LoadingProgress().width(18).height(18).color(this.pal.live)
          } else {
            Text('关闭')
              .fontSize(11)
              .fontColor(this.pal.text2)
              .onClick(() => {
                this.showVehicles = false;
              })
          }
        }
        .width('100%')
        if (this.vehiclesMessage.length > 0) {
          Text(this.vehiclesMessage)
            .fontSize(10)
            .fontColor(this.pal.attn)
            .width('100%')
        }
        Scroll() {
          Column({ space: 8 }) {
            if (this.vehicles.length === 0 && !this.vehiclesLoading) {
              Text('没有可切换的车辆')
                .fontSize(11)
                .fontColor(this.pal.text3)
                .width('100%')
                .padding(12)
            }
            ForEach(this.vehicles, (v: MemberVehicle) => {
              Row({ space: 12 }) {
                Column({ space: 3 }) {
                  Text(v.displayTitle)
                    .fontSize(14)
                    .fontColor(this.pal.text)
                  Text(v.subtitle)
                    .fontSize(9)
                    .fontColor(this.pal.text3)
                }
                .layoutWeight(1)
                .alignItems(HorizontalAlign.Start)
                if (v.vin.toUpperCase() === this.currentVin().toUpperCase()) {
                  Text('当前')
                    .fontSize(9)
                    .fontColor(this.pal.ink)
                    .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                    .backgroundColor(tintColor(this.pal.live, '18'))
                    .borderRadius(7)
                } else if (!v.supportsControl) {
                  Text('仅查看')
                    .fontSize(9)
                    .fontColor(this.pal.text3)
                }
              }
              .width('100%')
              .padding(12)
              .backgroundColor(v.vin.toUpperCase() === this.currentVin().toUpperCase() ?
                tintColor(this.pal.live, '12') : this.pal.card)
              .borderRadius(12)
              .onClick(() => {
                this.switchTo(v);
              })
            }, (v: MemberVehicle) => v.vin + '|' +
              (v.vin.toUpperCase() === this.currentVin().toUpperCase() ? '1' : '0') +
              '|' + this.themeId + '|' + (this.dark ? '1' : '0'))
          }
          .width('100%')
        }
        .height(300)
        .scrollBar(BarState.Off)
      }
      .width('100%')
      .padding(18)
      .padding({ bottom: 28 })
      .backgroundColor(this.pal.bgTop)
      .borderRadius({ topLeft: 22, topRight: 22 })
    }
    .width('100%')
    .height('100%')
  }
}
