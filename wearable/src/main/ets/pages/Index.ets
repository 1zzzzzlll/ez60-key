/**
 * zoom. — EZ-60 HarmonyOS companion (watch)
 *
 * GPL-3.0 derivative of https://github.com/1zzzzzlll/ez60-key. Watch edition is
 * cloud-control only: log in on the watch itself. See README for limitations.
 *
 * 车辆远程控制存在风险，请在安全环境下使用，遵守交通法规。
 */

import { common } from '@kit.AbilityKit';
import { promptAction } from '@kit.ArkUI';
import {
  ZoomApi, SessionStore, Session, VehicleSnapshot, MemberVehicle, CmdSpec, CMD, ControlRequest,
  ControlResult, Palette, paletteFor, CONFIRM_PIN, openAirArgs, applyControl, TyreReading
} from 'zoomcore';

function tintColor(hex: string, alpha: string): string {
  if (hex.length === 7 && hex.charAt(0) === '#') {
    return '#' + alpha + hex.substring(1);
  }
  return hex;
}

function maskPhone(phone: string): string {
  if (phone.length === 11) {
    return phone.substring(0, 3) + '****' + phone.substring(7);
  }
  return phone;
}

class WatchTile {
  key: string;
  title: string;
  active: boolean;
  confirm: boolean;

  constructor(key: string, title: string, active: boolean, confirm: boolean) {
    this.key = key;
    this.title = title;
    this.active = active;
    this.confirm = confirm;
  }
}

@Entry
@Component
struct Index {
  private store: SessionStore | null = null;
  private api: ZoomApi | null = null;

  @State session: Session | null = null;
  @State snapshot: VehicleSnapshot = new VehicleSnapshot();
  @State pal: Palette = paletteFor('cyber', true);

  @State screen: number = 0;
  @State phone: string = '';
  @State code: string = '';
  @State loginError: string = '';
  @State smsCountdown: number = 0;

  @State busy: boolean = false;
  @State busyLabel: string = '';
  @State refreshing: boolean = false;

  @State confirmVisible: boolean = false;
  @State confirmTitle: string = '';
  @State confirmKey: string = '';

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

  @State showVehicles: boolean = false;
  @State vehicles: MemberVehicle[] = [];
  @State vehiclesLoading: boolean = false;
  @State vehiclesMessage: string = '';

  private pendingCmd: CmdSpec | null = null;
  private pendingArgs: Map<string, string> = new Map<string, string>();
  private pendingPin: string = '';
  private smsType: string = '0';

  private pollTimer: number = -1;
  private smsTimer: number = -1;
  private refreshTimer: number = -1;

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

  aboutToAppear(): void {
    const ctx = this.getAbilityContext();
    this.store = new SessionStore(ctx);
    this.api = new ZoomApi(this.store);
    this.pal = paletteFor(this.store.themeId(), true);
    this.phone = this.store.lastMobile();
    const current = this.store.current();
    if (current !== null) {
      this.session = current;
      this.bootstrap();
    }
  }

  onPageShow(): void {
    if (this.session !== null) {
      this.startPolling();
      if (this.hasCar()) {
        this.refresh(false, true);
      }
    }
  }

  onPageHide(): void {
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
  }

  /* ------------------------------ helpers ------------------------------ */

  private toast(message: string): void {
    if (message.length === 0) {
      return;
    }
    try {
      promptAction.showToast({ message: message, duration: 1800 });
    } catch (e) {
      // ignore
    }
  }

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
      return '';
    }
    let text = s.displaySeries;
    if (s.plate.length > 0) {
      text = text + ' · ' + s.plate;
    }
    return text;
  }

  private accountMobile(): string {
    const s = this.session;
    return s !== null ? s.maskedMobile : '';
  }

  private laserHint(): boolean {
    const s = this.session;
    return s !== null && s.useMqttCondition;
  }

  private currentVin(): string {
    const s = this.session;
    return s !== null ? s.vin : '';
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
    }, 60000);
  }

  private handleExpired(): void {
    const store = this.store;
    if (store === null || !store.expired) {
      return;
    }
    store.ackExpired();
    this.stopPolling();
    this.session = null;
    this.toast('登录已过期');
  }

  /* -------------------------------- auth ------------------------------- */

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

  private async sendLoginSms(): Promise<void> {
    const api = this.api;
    if (api === null || this.busy) {
      return;
    }
    if (this.phone.trim().length !== 11) {
      this.loginError = '请输入 11 位手机号';
      return;
    }
    this.busy = true;
    this.busyLabel = '发送中';
    this.loginError = '';
    const res = await api.requestSms(this.phone.trim());
    this.busy = false;
    if (!res.ok) {
      this.loginError = res.message.length > 0 ? res.message : '发送失败';
      return;
    }
    this.toast('验证码已发送');
    this.startSmsCountdown();
  }

  private async doLogin(): Promise<void> {
    const api = this.api;
    if (api === null || this.busy) {
      return;
    }
    if (this.phone.trim().length !== 11) {
      this.loginError = '请输入 11 位手机号';
      return;
    }
    if (this.code.trim().length !== 6) {
      this.loginError = '请输入 6 位验证码';
      return;
    }
    this.busy = true;
    this.busyLabel = '登录中';
    this.loginError = '';
    const out = await api.login(this.phone.trim(), this.code.trim());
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
      const bound = await api.completeBinding();
      if (bound.session !== null) {
        this.session = bound.session;
      } else {
        this.toast(bound.message.length > 0 ? bound.message : '未绑定车辆');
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
    await this.refresh(false, true);
    this.startPolling();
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
      this.toast('正在刷新');
    }
    try {
      const out = await api.refresh();
      if (out.ok && out.snapshot !== null) {
        this.snapshot = out.snapshot;
        return;
      }
      if (!quiet || showToast) {
        this.toast(out.message.length > 0 ? out.message : '刷新失败');
      }
    } catch (e) {
      if (!quiet || showToast) {
        this.toast('刷新异常');
      }
    } finally {
      this.refreshing = false;
      this.handleExpired();
    }
  }

  /* ------------------------------ dispatch ----------------------------- */

  private openConfirm(key: string, title: string): void {
    this.confirmKey = key;
    this.confirmTitle = title;
    this.confirmVisible = true;
  }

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
        this.toast('指令执行中');
        return;
      }
      if (cmd.level === CONFIRM_PIN && pin.length !== 6) {
        this.openPin(cmd, args, pin, '输入控车 PIN', '请输入 6 位控车码', '');
        return;
      }
      this.busy = true;
      this.busyLabel = cmd.label + '下发中';
      const res = await api.execute(session, new ControlRequest(cmd, args, pin));
      this.busy = false;
      await this.handleResult(res, cmd, args, pin);
    } catch (e) {
      this.busy = false;
      this.toast('指令异常');
    }
  }

  private async handleResult(res: ControlResult, cmd: CmdSpec, args: Map<string, string>,
    pin: string): Promise<void> {
    if (res.ok) {
      this.snapshot = applyControl(this.snapshot, new ControlRequest(cmd, args, pin));
      this.toast(cmd.label + ' 已执行');
      if (this.refreshTimer >= 0) {
        clearTimeout(this.refreshTimer);
      }
      this.refreshTimer = setTimeout(() => {
        this.refreshTimer = -1;
        this.refresh(false, true);
      }, 1500);
      return;
    }
    if (res.needsPin) {
      this.openPin(cmd, args, pin, res.wrongPin ? 'PIN 码错误' : '输入控车 PIN',
        cmd.label + ' · 6 位控车码', res.wrongPin ? 'PIN 码错误，请重新输入' : '');
      return;
    }
    if (res.needsSms) {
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
        phonePart = '已发送至 ' + maskPhone(session.mobile) + '，';
      }
      this.smsSub = phonePart + '输入短信验证码（非 PIN）';
      this.smsVisible = true;
      const api = this.api;
      if (api !== null && session !== null) {
        const sent = await api.sendRiskSms(session);
        if (!sent.ok) {
          this.smsError = sent.message;
        }
      }
      this.handleExpired();
      return;
    }
    this.toast(res.message.length > 0 ? res.message : '指令失败');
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
      this.pinError = '请输入 6 位';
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
    await this.runDispatch(cmd, args, pin);
  }

  private async submitSms(): Promise<void> {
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
      this.smsError = '请输入 6 位验证码';
      return;
    }
    this.smsBusy = true;
    const verify = await api.verifyRiskSms(session, this.smsInput, this.smsType);
    this.smsBusy = false;
    if (!verify.ok) {
      this.smsError = verify.message.length > 0 ? verify.message : '验证失败';
      this.handleExpired();
      return;
    }
    this.smsVisible = false;
    this.smsInput = '';
    const cmd = this.pendingCmd;
    if (cmd === null) {
      return;
    }
    this.toast('验证通过，正在下发');
    await this.runDispatch(cmd, this.pendingArgs, this.pendingPin);
  }

  private async resendSms(): Promise<void> {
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
      this.toast('已重新发送');
      this.smsError = '';
    } else {
      this.smsError = sent.message;
    }
    this.handleExpired();
  }

  private toggleAir(): void {
    if (this.snapshot.airOn) {
      this.dispatch(CMD.CloseAir);
    } else {
      const extra = new Map<string, string>();
      extra.set('temperature', this.snapshot.resolvedAirTemp().toString());
      this.dispatch(CMD.OpenAir, openAirArgs(this.snapshot, extra));
    }
  }

  private runTile(key: string): void {
    switch (key) {
      case 'lock':
        this.dispatch(CMD.LockDoor);
        break;
      case 'unlock':
        this.dispatch(CMD.UnLockDoor);
        break;
      case 'trunk':
        this.dispatch(CMD.OpenTrunk);
        break;
      case 'window':
        this.dispatch(CMD.CloseWindow);
        break;
      case 'air':
        this.toggleAir();
        break;
      case 'search':
        this.dispatch(CMD.RemoteSearchCar);
        break;
      case 'refresh':
        this.refresh(true, false);
        break;
    }
  }

  private tiles(): WatchTile[] {
    const s = this.snapshot;
    const list: WatchTile[] = [];
    list.push(new WatchTile('lock', s.doorsLocked ? '已锁' : '锁车', s.doorsLocked, false));
    list.push(new WatchTile('unlock', '解锁', !s.doorsLocked, false));
    list.push(new WatchTile('trunk', '开尾门', s.trunkOpen, true));
    list.push(new WatchTile('window', '关车窗', s.windowsClosed, false));
    list.push(new WatchTile('air', s.airOn ? '关空调' : '开空调', s.airOn, false));
    list.push(new WatchTile('search', '寻车', false, false));
    return list;
  }

  /* ------------------------------ vehicles ----------------------------- */

  private async openVehicles(): Promise<void> {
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
    if (api === null || this.busy) {
      return;
    }
    this.busy = true;
    this.busyLabel = '切换车辆';
    const out = await api.switchVehicle(v);
    this.busy = false;
    if (out.session !== null) {
      this.session = out.session;
      this.showVehicles = false;
      this.snapshot = new VehicleSnapshot();
      this.toast('已切换');
      await this.refresh(false, true);
    } else {
      this.vehiclesMessage = out.message;
      this.toast(out.message);
    }
    this.handleExpired();
  }

  private performLogout(): void {
    const api = this.api;
    const mobile = this.session !== null ? this.session.mobile : this.phone;
    if (api !== null) {
      api.logout();
    }
    this.stopPolling();
    this.session = null;
    this.snapshot = new VehicleSnapshot();
    this.screen = 0;
    this.phone = mobile;
    this.toast('已退出');
  }

  /* --------------------------------- UI -------------------------------- */

  build() {
    Stack() {
      if (this.session === null) {
        this.loginView()
      } else if (this.screen === 0) {
        this.mainView()
      } else if (this.screen === 1) {
        this.statusView()
      } else {
        this.meView()
      }
      if (this.confirmVisible) {
        this.confirmOverlay()
      }
      if (this.pinVisible) {
        this.pinOverlay()
      }
      if (this.smsVisible) {
        this.smsOverlay()
      }
      if (this.showVehicles) {
        this.vehicleOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.pal.bg)
  }

  @Builder
  loginView() {
    Scroll() {
      Column({ space: 10 }) {
        Row({ space: 4 }) {
          Text('zoom').fontSize(24).fontWeight(FontWeight.Bold).fontColor(this.pal.text)
          Text('.').fontSize(24).fontWeight(FontWeight.Bold).fontColor(this.pal.live)
        }
        .justifyContent(FlexAlign.Center)
        Text('EZ-60 手表端')
          .fontSize(12)
          .fontColor(this.pal.text2)
        TextInput({ text: this.phone, placeholder: '手机号' })
          .type(InputType.Number)
          .maxLength(11)
          .height(38)
          .fontSize(13)
          .fontColor(this.pal.text)
          .placeholderColor(this.pal.text3)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onChange((value: string) => {
            this.phone = value;
          })
        TextInput({ text: this.code, placeholder: '短信验证码' })
          .type(InputType.Number)
          .maxLength(6)
          .height(38)
          .fontSize(13)
          .fontColor(this.pal.text)
          .placeholderColor(this.pal.text3)
          .backgroundColor(this.pal.card2)
          .borderRadius(10)
          .onChange((value: string) => {
            this.code = value;
          })
        if (this.loginError.length > 0) {
          Text(this.loginError)
            .fontSize(11)
            .fontColor(this.pal.alert)
            .width('100%')
            .textAlign(TextAlign.Center)
            .maxLines(2)
        }
        Row({ space: 8 }) {
          Button(this.smsCountdown > 0 ? this.smsCountdown.toString() + 's' : '验证码')
            .layoutWeight(1)
            .height(36)
            .fontSize(12)
            .fontColor(this.smsCountdown > 0 ? this.pal.text3 : this.pal.ink)
            .backgroundColor(this.pal.card2)
            .borderRadius(10)
            .enabled(this.smsCountdown === 0 && !this.busy)
            .onClick(() => {
              this.sendLoginSms();
            })
          Button(this.busy ? '登录中…' : '登录')
            .layoutWeight(1)
            .height(36)
            .fontSize(12)
            .fontColor(this.pal.onLive)
            .backgroundColor(this.pal.live)
            .borderRadius(10)
            .enabled(!this.busy)
            .onClick(() => {
              this.doLogin();
            })
        }
        .width('100%')
        Text('手表端独立登录 · 仅支持云端控车')
          .fontSize(11)
          .fontColor(this.pal.text3)
          .textAlign(TextAlign.Center)
      }
      .width('100%')
      .alignItems(HorizontalAlign.Center)
      .padding({ left: 26, right: 26, top: 34, bottom: 44 })
    }
    .width('100%')
    .height('100%')
    .scrollBar(BarState.Off)
    .backgroundColor(this.pal.bg)
  }

  @Builder
  mainView() {
    Scroll() {
      Column({ space: 10 }) {
        Column({ space: 3 }) {
          Text(this.carName())
            .fontSize(14)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
          Row({ space: 8 }) {
            Text(this.snapshot.doorsLocked ? '已锁车' : '未锁车')
              .fontSize(11)
              .fontColor(this.snapshot.doorsLocked ? this.pal.positive : this.pal.attn)
            Text('·')
              .fontSize(11)
              .fontColor(this.pal.text3)
            Text(this.snapshot.stale ? '待同步' : this.snapshot.syncedAt)
              .fontSize(11)
              .fontColor(this.pal.text3)
          }
          .justifyContent(FlexAlign.Center)
        }
        .width('100%')
        .alignItems(HorizontalAlign.Center)

        if (this.laserHint()) {
          Text('激光版暂不支持 VDP 通道')
            .fontSize(11)
            .fontColor(this.pal.attn)
            .textAlign(TextAlign.Center)
            .width('100%')
            .padding({ left: 10, right: 10, top: 6, bottom: 6 })
            .backgroundColor(tintColor(this.pal.attn, '18'))
            .borderRadius(10)
        }

        Stack() {
          Progress({ value: this.snapshot.socDsp, total: 100, type: ProgressType.Ring })
            .width(104)
            .height(104)
            .color(this.pal.live)
            .backgroundColor(tintColor(this.pal.live, '20'))
            .style({ strokeWidth: 9 })
          Column({ space: 0 }) {
            Row() {
              Text(this.snapshot.socDsp.toString())
                .fontSize(28)
                .fontWeight(FontWeight.Bold)
                .fontColor(this.pal.text)
              Text('%')
                .fontSize(11)
                .fontColor(this.pal.text2)
                .margin({ bottom: 12 })
            }
            Text(this.snapshot.rangeText + ' km')
              .fontSize(11)
              .fontColor(this.pal.text2)
          }
        }

        Row({ space: 8 }) {
          Text(this.snapshot.chargeLabel)
            .fontSize(11)
            .fontColor(this.snapshot.charging ? this.pal.positive : this.pal.text3)
          Text('·')
            .fontSize(11)
            .fontColor(this.pal.text3)
          Text(this.snapshot.airOn ? ('空调 ' + this.snapshot.airTempText + '°') : '空调关')
            .fontSize(11)
            .fontColor(this.snapshot.airOn ? this.pal.ink : this.pal.text3)
        }
        .justifyContent(FlexAlign.Center)

        Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.SpaceBetween }) {
          ForEach(this.tiles(), (t: WatchTile) => {
            Column({ space: 2 }) {
              Text(t.title)
                .fontSize(13)
                .fontWeight(FontWeight.Medium)
                .fontColor(this.pal.text)
                .maxLines(1)
              Text(t.confirm ? '点击确认' : (t.active ? '已开启' : '点击执行'))
                .fontSize(11)
                .fontColor(this.pal.text3)
                .maxLines(1)
            }
            .width('48%')
            .height(48)
            .justifyContent(FlexAlign.Center)
            .margin({ bottom: 8 })
            .backgroundColor(t.active ? tintColor(this.pal.live, '18') : this.pal.card)
            .borderRadius(14)
            .border({ width: 1, color: t.active ? tintColor(this.pal.live, '55') : this.pal.line })
            .onClick(() => {
              if (t.confirm) {
                this.openConfirm(t.key, t.title);
              } else {
                this.runTile(t.key);
              }
            })
          }, (t: WatchTile) => t.key + '|' + t.title + '|' + (t.active ? '1' : '0') + '|' + (t.confirm ? '1' : '0'))
        }
        .width('100%')

        Button(this.refreshing ? '刷新中…' : '刷新车况')
          .width('100%')
          .height(36)
          .fontSize(12)
          .fontColor(this.pal.onLive)
          .backgroundColor(this.pal.live)
          .borderRadius(12)
          .enabled(!this.refreshing)
          .onClick(() => {
            this.refresh(true, false);
          })

        Row({ space: 8 }) {
          Button('车况')
            .layoutWeight(1)
            .height(34)
            .fontSize(12)
            .fontColor(this.pal.text2)
            .backgroundColor(this.pal.card2)
            .borderRadius(11)
            .onClick(() => {
              this.screen = 1;
            })
          Button('我的')
            .layoutWeight(1)
            .height(34)
            .fontSize(12)
            .fontColor(this.pal.text2)
            .backgroundColor(this.pal.card2)
            .borderRadius(11)
            .onClick(() => {
              this.screen = 2;
            })
        }
        .width('100%')
      }
      .width('100%')
      .alignItems(HorizontalAlign.Center)
      .padding({ left: 22, right: 22, top: 30, bottom: 44 })
    }
    .width('100%')
    .height('100%')
    .scrollBar(BarState.Off)
    .backgroundColor(this.pal.bg)
  }

  @Builder
  statusView() {
    Scroll() {
      Column({ space: 8 }) {
        Row() {
          Text('车况')
            .fontSize(14)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Blank()
          Text('返回')
            .fontSize(12)
            .fontColor(this.pal.ink)
            .onClick(() => {
              this.screen = 0;
            })
        }
        .width('100%')

        this.statusRow('电量', this.snapshot.socDsp.toString() + ' %')
        this.statusRow('续航', this.snapshot.rangeText + ' km')
        this.statusRow('车门', this.snapshot.doorsLocked ? '已锁' : '未锁')
        this.statusRow('车窗', this.snapshot.windowsClosed ? '已关' : '未关')
        this.statusRow('尾门', this.snapshot.trunkOpen ? '已开' : '已关')
        this.statusRow('充电', this.snapshot.chargeLabel +
          (this.snapshot.chargePower.length > 0 ? ' · ' + this.snapshot.chargePower + ' kW' : ''))
        this.statusRow('空调', this.snapshot.airOn ? ('开 · ' + this.snapshot.airTempText + '°') : '关')
        this.statusRow('哨兵', this.snapshot.sentry === 1 ? '开启' : '关闭')
        if (this.snapshot.health.tyres.length > 0) {
          Divider().color(this.pal.line)
          ForEach(this.snapshot.health.tyres, (t: TyreReading) => {
            this.statusRow(t.label, t.kpa.toString() + ' kPa')
          }, (t: TyreReading) => t.label + '|' + t.kpa.toString())
        }
        Divider().color(this.pal.line)
        Text(this.snapshot.address)
          .fontSize(11)
          .fontColor(this.pal.text3)
          .width('100%')
          .maxLines(3)
        Button('立即刷新')
          .width('100%')
          .height(36)
          .fontSize(12)
          .fontColor(this.pal.onLive)
          .backgroundColor(this.pal.live)
          .borderRadius(12)
          .onClick(() => {
            this.refresh(true, false);
          })
      }
      .width('100%')
      .padding({ left: 22, right: 22, top: 30, bottom: 44 })
    }
    .width('100%')
    .height('100%')
    .scrollBar(BarState.Off)
  }

  @Builder
  statusRow(label: string, value: string) {
    Row() {
      Text(label)
        .fontSize(12)
        .fontColor(this.pal.text2)
      Blank()
      Text(value)
        .fontSize(12)
        .fontColor(this.pal.text)
        .maxLines(1)
    }
    .width('100%')
    .padding({ top: 3, bottom: 3 })
  }

  @Builder
  meView() {
    Scroll() {
      Column({ space: 10 }) {
        Row() {
          Text('我的')
            .fontSize(14)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Blank()
          Text('返回')
            .fontSize(12)
            .fontColor(this.pal.ink)
            .onClick(() => {
              this.screen = 0;
            })
        }
        .width('100%')
        Column({ space: 3 }) {
          Text(this.carName())
            .fontSize(13)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text(this.carSubtitle())
            .fontSize(11)
            .fontColor(this.pal.text2)
          Text(this.accountMobile())
            .fontSize(11)
            .fontColor(this.pal.text3)
        }
        .width('100%')
        .padding(12)
        .backgroundColor(this.pal.card)
        .borderRadius(12)
        .alignItems(HorizontalAlign.Start)
        Button('切换车辆')
          .width('100%')
          .height(36)
          .fontSize(12)
          .fontColor(this.pal.text)
          .backgroundColor(this.pal.card2)
          .borderRadius(12)
          .onClick(() => {
            this.openVehicles();
          })
        Button('退出登录')
          .width('100%')
          .height(36)
          .fontSize(12)
          .fontColor(this.pal.alert)
          .backgroundColor(tintColor(this.pal.alert, '14'))
          .borderRadius(12)
          .onClick(() => {
            this.performLogout();
          })
        Text('zoom. 1.0.0 · GPL-3.0\n第三方开源客户端，与官方无关。\n手表端仅支持云端控车。')
          .fontSize(11)
          .fontColor(this.pal.text3)
          .lineHeight(15)
          .textAlign(TextAlign.Center)
          .width('100%')
      }
      .width('100%')
      .padding({ left: 22, right: 22, top: 30, bottom: 44 })
    }
    .width('100%')
    .height('100%')
    .scrollBar(BarState.Off)
  }

  /* ------------------------------ overlays ----------------------------- */

  @Builder
  confirmOverlay() {
    Stack() {
      Column().width('100%').height('100%').backgroundColor('#CC000000')
      Scroll() {
        Column({ space: 10 }) {
          Text(this.confirmTitle)
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text('该操作存在风险，确认执行？')
            .fontSize(11)
            .fontColor(this.pal.text2)
            .textAlign(TextAlign.Center)
          Row({ space: 8 }) {
            Button('取消')
              .layoutWeight(1)
              .height(36)
              .fontSize(12)
              .fontColor(this.pal.text2)
              .backgroundColor(this.pal.card2)
              .borderRadius(10)
              .onClick(() => {
                this.confirmVisible = false;
              })
            Button('执行')
              .layoutWeight(1)
              .height(36)
              .fontSize(12)
              .fontColor(this.pal.onLive)
              .backgroundColor(this.pal.live)
              .borderRadius(10)
              .onClick(() => {
                this.confirmVisible = false;
                this.runTile(this.confirmKey);
              })
          }
          .width('100%')
        }
        .width('100%')
        .padding({ left: 26, right: 26, top: 44, bottom: 44 })
        .alignItems(HorizontalAlign.Center)
      }
      .width('100%')
      .height('100%')
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .alignContent(Alignment.Center)
  }

  @Builder
  pinOverlay() {
    Stack() {
      Column().width('100%').height('100%').backgroundColor('#CC000000')
      Scroll() {
        Column({ space: 10 }) {
          Text(this.pinTitle)
            .fontSize(14)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text(this.pinSub)
            .fontSize(11)
            .fontColor(this.pal.text2)
            .textAlign(TextAlign.Center)
          TextInput({ text: this.pinInput, placeholder: '••••••' })
            .type(InputType.NUMBER_PASSWORD)
            .maxLength(6)
            .height(38)
            .fontSize(16)
            .textAlign(TextAlign.Center)
            .fontColor(this.pal.text)
            .backgroundColor(this.pal.card2)
            .borderRadius(10)
            .onChange((value: string) => {
              this.pinInput = value;
              this.pinError = '';
            })
          if (this.pinError.length > 0) {
            Text(this.pinError)
              .fontSize(11)
              .fontColor(this.pal.alert)
              .textAlign(TextAlign.Center)
          }
          Row({ space: 8 }) {
            Button('取消')
              .layoutWeight(1)
              .height(34)
              .fontSize(12)
              .fontColor(this.pal.text2)
              .backgroundColor(this.pal.card2)
              .borderRadius(10)
              .onClick(() => {
                this.pinVisible = false;
                this.pinInput = '';
              })
            Button('确认')
              .layoutWeight(1)
              .height(34)
              .fontSize(12)
              .fontColor(this.pal.onLive)
              .backgroundColor(this.pal.live)
              .borderRadius(10)
              .onClick(() => {
                this.submitPin();
              })
          }
          .width('100%')
        }
        .width('100%')
        .padding({ left: 26, right: 26, top: 34, bottom: 44 })
        .alignItems(HorizontalAlign.Center)
      }
      .width('100%')
      .height('100%')
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .alignContent(Alignment.Center)
  }

  @Builder
  smsOverlay() {
    Stack() {
      Column().width('100%').height('100%').backgroundColor('#CC000000')
      Scroll() {
        Column({ space: 9 }) {
          Text(this.smsType === '1' ? '新设备验证' : '安全短信验证')
            .fontSize(14)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal.text)
          Text(this.smsSub)
            .fontSize(11)
            .fontColor(this.pal.text2)
            .textAlign(TextAlign.Center)
            .maxLines(3)
          TextInput({ text: this.smsInput, placeholder: '短信验证码' })
            .type(InputType.Number)
            .maxLength(6)
            .height(38)
            .fontSize(15)
            .textAlign(TextAlign.Center)
            .fontColor(this.pal.text)
            .backgroundColor(this.pal.card2)
            .borderRadius(10)
            .onChange((value: string) => {
              this.smsInput = value;
              this.smsError = '';
            })
          if (this.smsError.length > 0) {
            Text(this.smsError)
              .fontSize(11)
              .fontColor(this.pal.alert)
              .textAlign(TextAlign.Center)
              .maxLines(2)
          }
          Row({ space: 8 }) {
            Button('重发')
              .layoutWeight(1)
              .height(34)
              .fontSize(12)
              .fontColor(this.pal.text2)
              .backgroundColor(this.pal.card2)
              .borderRadius(10)
              .enabled(!this.smsBusy)
              .onClick(() => {
                this.resendSms();
              })
            Button('验证')
              .layoutWeight(1)
              .height(34)
              .fontSize(12)
              .fontColor(this.pal.onLive)
              .backgroundColor(this.pal.live)
              .borderRadius(10)
              .enabled(!this.smsBusy)
              .onClick(() => {
                this.submitSms();
              })
          }
          .width('100%')
          Button('取消')
            .width('100%')
            .height(30)
            .fontSize(11)
            .fontColor(this.pal.text3)
            .backgroundColor(Color.Transparent)
            .onClick(() => {
              this.smsVisible = false;
              this.smsInput = '';
            })
        }
        .width('100%')
        .padding({ left: 26, right: 26, top: 34, bottom: 44 })
        .alignItems(HorizontalAlign.Center)
      }
      .width('100%')
      .height('100%')
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .alignContent(Alignment.Center)
  }

  @Builder
  vehicleOverlay() {
    Stack() {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#CC000000')
      Scroll() {
        Column({ space: 8 }) {
          Row() {
            Text('选择车辆')
              .fontSize(14)
              .fontWeight(FontWeight.Medium)
              .fontColor(this.pal.text)
            Blank()
            Text('关闭')
              .fontSize(12)
              .fontColor(this.pal.ink)
              .onClick(() => {
                this.showVehicles = false;
              })
          }
          .width('100%')
          if (this.vehiclesMessage.length > 0) {
            Text(this.vehiclesMessage)
              .fontSize(11)
              .fontColor(this.pal.attn)
              .width('100%')
          }
          if (this.vehiclesLoading) {
            LoadingProgress().width(18).height(18).color(this.pal.live)
          }
          if (this.vehicles.length === 0 && !this.vehiclesLoading) {
            Text('没有可切换的车辆')
              .fontSize(11)
              .fontColor(this.pal.text3)
              .width('100%')
          }
          ForEach(this.vehicles, (v: MemberVehicle) => {
            Row() {
              Column({ space: 2 }) {
                Text(v.displayTitle)
                  .fontSize(12)
                  .fontColor(this.pal.text)
                Text(v.subtitle)
                  .fontSize(11)
                  .fontColor(this.pal.text3)
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Start)
              if (v.vin.toUpperCase() === this.currentVin().toUpperCase()) {
                Text('当前')
                  .fontSize(11)
                  .fontColor(this.pal.ink)
              }
            }
            .width('100%')
            .padding(10)
            .backgroundColor(this.pal.card)
            .borderRadius(10)
            .onClick(() => {
              this.switchTo(v);
            })
          }, (v: MemberVehicle) => v.vin + '|' +
            (v.vin.toUpperCase() === this.currentVin().toUpperCase() ? '1' : '0'))
        }
        .width('100%')
        .padding({ left: 24, right: 24, top: 34, bottom: 44 })
      }
      .width('100%')
      .height('100%')
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
  }
}
