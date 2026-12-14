/**
 * Network layer: Changan IOV gateway + Mazda community gateway.
 *
 * Ported 1:1 from the Android client (core/network, core/auth, core/control,
 * core/blekey cloud part). All crypto runs through Algorithms.ts; only RSA key
 * generation and secure randomness use @ohos.security.cryptoFramework.
 */

import { http } from '@kit.NetworkKit';
import { md5Hex, sha256, utf8Encode } from './Algorithms';
import {
  compactJson, encodeForm, encodeQuery, errorMessage, escapeJson, hasAnyKey, isCommunityOk, isOk,
  JsonObject, obj, objs, parseJson, str, unwrapData, unwrapDeep, asArray, asObject
} from './Json';
import { CONFIRM_PIN, ControlRequest, MemberVehicle, Session, VehicleSnapshot } from './Models';
import { applyBatteryTasks, applyLocation, mapCondition } from './Vehicle';
import { SessionStore } from './SessionStore';
import {
  decryptPkcs1Hex, ensureDkKeyPair, oaepEncryptBase64, pkcs1EncryptBase64, secureRandom,
  signRawDigestBase64
} from './CryptoService';
import { DkKeyMaterial } from './BleProtocol';

export const HOST_IOV = 'https://m.iov.changan.com.cn';
export const HOST_COMMUNITY = 'https://appapi.changan-mazda.com.cn';
export const VCS_APP_ID = 'chang-ma';
const COMMUNITY_CLIENT_ID = 'app';
const COMMUNITY_CLIENT_SECRET = 'app';
const COMMUNITY_SALT =
  'PmBabqXi8dUgYOh7cR1TGCpWiLvcKMQKbs4kEMhbqUWInsv1uh4W+PkNQTVs1P4yhCJubzUw2OG5TjvjyMQIDAQAB';
const DK_APP_ID = 'com.cma.yuemaxk';

const ENCRYPT_KEYS: string[] = ['wifiPassword', 'appId', 'random', 'timestamp'];
const LOCAL_ONLY_KEYS: string[] = ['sts', 'lv', 'lf', 'rf', 'v'];

const ACK_WAIT_MS = 36000;
const SLOW_ACK_WAIT_MS = 75000;

/* ------------------------------------------------------------------------- */
/* Small result types                                                        */
/* ------------------------------------------------------------------------- */

export class ApiOutcome {
  ok: boolean = false;
  root: JsonObject | null = null;
  message: string = '';
  code: string = '';
}

function apiOk(root: JsonObject): ApiOutcome {
  const out = new ApiOutcome();
  out.ok = true;
  out.root = root;
  return out;
}

function apiErr(message: string, code: string = ''): ApiOutcome {
  const out = new ApiOutcome();
  out.message = message;
  out.code = code;
  return out;
}

export class LoginOutcome {
  session: Session | null = null;
  message: string = '';
  code: string = '';

  get ok(): boolean {
    return this.session !== null;
  }
}

export class StringOutcome {
  value: string = '';
  message: string = '';
  code: string = '';
  ok: boolean = false;
}

function stringOk(value: string): StringOutcome {
  const out = new StringOutcome();
  out.value = value;
  out.ok = true;
  return out;
}

function stringErr(message: string, code: string = ''): StringOutcome {
  const out = new StringOutcome();
  out.message = message;
  out.code = code;
  return out;
}

export class SessionOutcome {
  session: Session | null = null;
  message: string = '';
  code: string = '';

  get ok(): boolean {
    return this.session !== null;
  }
}

export class VehiclesOutcome {
  vehicles: MemberVehicle[] = [];
  message: string = '';
  code: string = '';
  ok: boolean = false;
}

export class SnapshotOutcome {
  snapshot: VehicleSnapshot | null = null;
  message: string = '';
  code: string = '';

  get ok(): boolean {
    return this.snapshot !== null;
  }
}

export class DkOutcome {
  mac: string = '';
  message: string = '';

  get ok(): boolean {
    return this.mac.length > 0;
  }
}

/** Outcome of a cloud control command, ready for the UI. */
export class ControlResult {
  ok: boolean = false;
  message: string = '';
  code: string = '';
  needsPin: boolean = false;
  wrongPin: boolean = false;
  needsSms: boolean = false;
  busy: boolean = false;
}

function controlOk(): ControlResult {
  const r = new ControlResult();
  r.ok = true;
  return r;
}

function controlErr(message: string, code: string = ''): ControlResult {
  const r = new ControlResult();
  r.message = message;
  r.code = code;
  r.busy = code === '4000';
  return r;
}

class TaskIdOutcome {
  taskId: string = '';
  error: ControlResult | null = null;
}

export class CarsOutcome {
  cars: BoundCar[] = [];
  message: string = '';
  code: string = '';
  ok: boolean = false;
}

export class BoundCar {
  carId: string = '';
  vin: string = '';
  plate: string = '';
  carName: string = '';
  seriesName: string = '';
}

class TokenInfo {
  accessToken: string = '';
  refreshToken: string = '';
  communityUserId: string = '';
}

class Tasks {
  charged: JsonObject | null = null;
  heated: JsonObject | null = null;
  aired: JsonObject | null = null;
}

/* ------------------------------------------------------------------------- */
/* HTTP plumbing                                                             */
/* ------------------------------------------------------------------------- */

class HttpText {
  status: number = 0;
  text: string = '';
  error: string = '';
}

function hasCjk(raw: string): boolean {
  for (let i = 0; i < raw.length; i++) {
    const c = raw.charCodeAt(i);
    if (c >= 0x4e00 && c <= 0x9fff) {
      return true;
    }
  }
  return false;
}

/** Maps transport errors to the same human-readable texts as the Android app. */
function friendlyNetworkError(raw: string): string {
  const s = raw.trim();
  if (s.length === 0) {
    return '网络错误，请稍后重试';
  }
  if (hasCjk(s)) {
    return s;
  }
  const lower = s.toLowerCase();
  if (lower.indexOf('unable to resolve') >= 0 || lower.indexOf('no address associated') >= 0 ||
    lower.indexOf('unknownhost') >= 0) {
    return '车控服务暂时连不上，请检查网络后重试';
  }
  if (lower.indexOf('failed to connect') >= 0 || lower.indexOf('connection refused') >= 0 ||
    lower.indexOf('econnrefused') >= 0 || lower.indexOf('connection timed out') >= 0) {
    return '连不上车控服务';
  }
  if (lower.indexOf('timed out') >= 0 || lower === 'timeout' || lower.indexOf('etimedout') >= 0 ||
    lower.indexOf('read timed out') >= 0 || lower.indexOf('connect timed out') >= 0 ||
    lower.indexOf('handshake timed out') >= 0) {
    return '网络超时，请稍后重试';
  }
  if (lower.indexOf('ssl') >= 0 || lower.indexOf('certificate') >= 0 ||
    lower.indexOf('trust anchor') >= 0 || lower.indexOf('chain validation') >= 0 ||
    lower.indexOf('cleartext') >= 0) {
    return '安全连接失败';
  }
  if (lower.indexOf('connection reset') >= 0 || lower.indexOf('econnreset') >= 0 ||
    lower.indexOf('broken pipe') >= 0 || lower.indexOf('epipe') >= 0 ||
    lower.indexOf('connection abort') >= 0 || lower.indexOf('econnaborted') >= 0 ||
    lower.indexOf('socket closed') >= 0 || lower.indexOf('socket is closed') >= 0) {
    return '网络连接中断';
  }
  if (lower.indexOf('network is unreachable') >= 0 || lower.indexOf('enetunreach') >= 0 ||
    lower.indexOf('no route to host') >= 0 || lower.indexOf('ehostunreach') >= 0) {
    return '当前网络不可用';
  }
  if (lower.indexOf('unexpected end of stream') >= 0 || lower.indexOf('stream was reset') >= 0) {
    return '网络中断';
  }
  if (lower === 'canceled' || lower === 'cancelled') {
    return '已取消';
  }
  if (lower.indexOf('http 5') === 0 || lower.indexOf('internal server error') >= 0 ||
    lower.indexOf('bad gateway') >= 0 || lower.indexOf('service unavailable') >= 0) {
    return '服务暂时不可用';
  }
  if (lower.indexOf('http 4') === 0 || lower.indexOf('unauthorized') >= 0 ||
    lower.indexOf('forbidden') >= 0 || lower.indexOf('not found') >= 0 ||
    lower.indexOf('bad request') >= 0) {
    return '请求失败';
  }
  if (lower.indexOf('invalid token') >= 0 || lower.indexOf('token expired') >= 0) {
    return '登录已过期，请重新登录';
  }
  return '网络错误，请稍后重试';
}

async function doHttp(
  url: string,
  method: http.RequestMethod,
  headers: Record<string, string>,
  body: string): Promise<HttpText> {
  const out = new HttpText();
  const request = http.createHttp();
  try {
    const options: http.HttpRequestOptions = {
      method: method,
      header: headers,
      expectDataType: http.HttpDataType.STRING,
      connectTimeout: 20000,
      readTimeout: 30000,
      usingCache: false
    };
    if (body.length > 0) {
      options.extraData = body;
    }
    const response = await request.request(url, options);
    out.status = response.responseCode as number;
    if (typeof response.result === 'string') {
      out.text = response.result as string;
    } else {
      out.text = JSON.stringify(response.result);
    }
  } catch (e) {
    const err = e as Error;
    out.error = friendlyNetworkError(err.message);
  } finally {
    request.destroy();
  }
  return out;
}

/* ------------------------------------------------------------------------- */
/* Helpers                                                                   */
/* ------------------------------------------------------------------------- */

function digits(raw: string): string {
  let out = '';
  for (let i = 0; i < raw.length; i++) {
    const c = raw.charAt(i);
    if (c >= '0' && c <= '9') {
      out += c;
    }
  }
  return out;
}

function boolVal(o: JsonObject, keys: string[]): boolean {
  const raw = str(o, keys);
  return raw === 'true' || raw === 'True' || raw === '1';
}

function bearer(token: string): string {
  const raw = token.trim();
  if (raw.length === 0) {
    return '';
  }
  if (raw.toLowerCase().indexOf('bearer ') === 0) {
    return raw;
  }
  return 'Bearer ' + raw;
}

const NONCE_CHARS = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
const UPPER_HEX = '0123456789ABCDEF';

function randomNonce(length: number): string {
  const bytes = secureRandom(length);
  let out = '';
  for (let i = 0; i < length; i++) {
    out += NONCE_CHARS.charAt(bytes[i] % NONCE_CHARS.length);
  }
  return out;
}

function randomUpperHex(length: number): string {
  const bytes = secureRandom(length);
  let out = '';
  for (let i = 0; i < length; i++) {
    out += UPPER_HEX.charAt(bytes[i] % 16);
  }
  return out;
}

function cloneSession(src: Session): Session {
  const d = new Session();
  d.token = src.token;
  d.refreshToken = src.refreshToken;
  d.communityToken = src.communityToken;
  d.mobile = src.mobile;
  d.communityUserId = src.communityUserId;
  d.memberId = src.memberId;
  d.iovUserId = src.iovUserId;
  d.nickname = src.nickname;
  d.avatarUrl = src.avatarUrl;
  d.carId = src.carId;
  d.vin = src.vin;
  d.plate = src.plate;
  d.carName = src.carName;
  d.seriesName = src.seriesName;
  d.seriesCode = src.seriesCode;
  d.netLinkCar = src.netLinkCar;
  d.isNev = src.isNev;
  d.featuresRaw = src.featuresRaw;
  return d;
}

function jsonBody(pairs: string[][]): string {
  let out = '{';
  for (let i = 0; i < pairs.length; i++) {
    if (i > 0) {
      out += ',';
    }
    out += '"' + escapeJson(pairs[i][0]) + '":"' + escapeJson(pairs[i][1]) + '"';
  }
  return out + '}';
}

function parseLocalDateTimeMs(text: string): number {
  const m = new RegExp('^(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})').exec(text.trim());
  if (m === null) {
    return 0;
  }
  const year = Number(m[1]);
  const month = Number(m[2]);
  const day = Number(m[3]);
  const hour = Number(m[4]);
  const minute = Number(m[5]);
  const second = Number(m[6]);
  return new Date(year, month - 1, day, hour, minute, second).getTime();
}

function unwrapStringKey(root: JsonObject, keys: string[]): string {
  const data = unwrapData(root);
  const value = str(data, keys);
  if (value.length > 0) {
    return value;
  }
  const raw = root['data'];
  if (typeof raw === 'string') {
    return raw as string;
  }
  return '';
}

function sleep(ms: number): Promise<void> {
  return new Promise<void>((resolve) => {
    setTimeout(() => {
      resolve();
    }, ms);
  });
}

/* ------------------------------------------------------------------------- */
/* API client                                                                */
/* ------------------------------------------------------------------------- */

export class ZoomApi {
  private store: SessionStore;

  constructor(store: SessionStore) {
    this.store = store;
  }

  /* ----------------------------- transports ----------------------------- */

  private communityHeaders(): Record<string, string> {
    const headers: Record<string, string> = {};
    const session = this.store.current();
    headers['Content-Type'] = 'application/json; charset=utf-8';
    const auth = session !== null ? bearer(session.communityToken) : '';
    if (auth.length > 0) {
      headers['Authorization'] = auth;
    }
    headers['client_id'] = COMMUNITY_CLIENT_ID;
    headers['client_secret'] = COMMUNITY_CLIENT_SECRET;
    const nonce = randomNonce(16);
    const signTime = Date.now().toString();
    headers['X-Nonce'] = nonce;
    headers['X-Sign-time'] = signTime;
    headers['X-Signature'] = md5Hex(signTime + nonce + COMMUNITY_SALT);
    return headers;
  }

  private async communityCall(method: string, path: string, json: string): Promise<ApiOutcome> {
    const session = this.store.current();
    const token = session !== null ? session.communityToken.trim() : '';
    const res = await doHttp(
      HOST_COMMUNITY + path,
      method === 'GET' ? http.RequestMethod.GET : http.RequestMethod.POST,
      this.communityHeaders(),
      json);
    if (res.error.length > 0) {
      return apiErr(res.error);
    }
    if (res.status === 401 || res.status === 403) {
      if (token.length > 0) {
        this.store.expire();
      }
      return apiErr('登录已过期，请重新登录', '401');
    }
    const root = parseJson(res.text);
    if (root === null) {
      return apiErr('响应不是 JSON');
    }
    const code = str(root, ['code', 'status_code', 'resultCode']);
    if (token.length > 0 && (code === '401' || code === '403')) {
      this.store.expire();
      return apiErr('登录已过期，请重新登录', code);
    }
    if (!isCommunityOk(root)) {
      return apiErr(errorMessage(root), code);
    }
    return apiOk(root);
  }

  private async iovSend(
    isGet: boolean,
    path: string,
    params: Map<string, string>,
    allowCodes: string[],
    retried: boolean): Promise<ApiOutcome> {
    const headers: Record<string, string> = {};
    if (path.indexOf('/api/dk/') < 0) {
      headers['vcs-app-id'] = VCS_APP_ID;
    }
    let url = HOST_IOV + path;
    let body = '';
    if (isGet) {
      const query = encodeQuery(params);
      if (query.length > 0) {
        url += '?' + query;
      }
    } else {
      headers['Content-Type'] = 'application/x-www-form-urlencoded; charset=utf-8';
      body = encodeForm(params);
    }
    const res = await doHttp(
      url,
      isGet ? http.RequestMethod.GET : http.RequestMethod.POST,
      headers,
      body);
    if (res.error.length > 0) {
      return apiErr(res.error);
    }
    const root = parseJson(res.text);
    if (root === null) {
      if (res.status === 401 || res.status === 403) {
        this.store.expire();
        return apiErr('登录已过期，请重新登录', res.status.toString());
      }
      return apiErr('响应不是 JSON');
    }
    const code = str(root, ['code', 'status_code', 'resultCode']);
    const failed = !isOk(root) && allowCodes.indexOf(code) < 0 &&
      (hasAnyKey(root, ['code']) || hasAnyKey(root, ['success']));
    if (!failed) {
      return apiOk(root);
    }
    if (!retried && (code === '2' || code === '46000') && !this.pathHasToken(path)) {
      const fresh = await this.refreshIovToken();
      if (fresh.length > 0) {
        const next = new Map<string, string>();
        params.forEach((v: string, k: string) => {
          next.set(k, k === 'token' ? fresh : v);
        });
        return this.iovSend(isGet, path, next, allowCodes, true);
      }
    }
    if (code === '1009') {
      this.store.expire();
      return apiErr('登录已过期，请重新登录', code);
    }
    return apiErr(errorMessage(root), code);
  }

  private pathHasToken(path: string): boolean {
    return path.indexOf('/token') >= 0 || path.indexOf('/mmsToken') >= 0;
  }

  private async refreshIovToken(): Promise<string> {
    const session = this.store.current();
    if (session === null) {
      return '';
    }
    const vin = session.vin.trim();
    const auth = bearer(session.communityToken);
    if (vin.length === 0 || auth.length === 0) {
      return '';
    }
    const res = await doHttp(
      HOST_COMMUNITY + '/api-auth/oauth/user/mmsToken',
      http.RequestMethod.POST,
      this.communityHeaders(),
      jsonBody([['vin', vin]]));
    if (res.error.length > 0) {
      return '';
    }
    if (res.status === 401 || res.status === 403) {
      this.store.expire();
      return '';
    }
    const root = parseJson(res.text);
    if (root === null) {
      return '';
    }
    const code = str(root, ['code']);
    if (code === '401' || code === '403') {
      this.store.expire();
      return '';
    }
    if (!isCommunityOk(root)) {
      return '';
    }
    const data = unwrapData(root);
    const fresh = str(data, ['access_token', 'accessToken', 'token']);
    if (fresh.length === 0) {
      return '';
    }
    session.token = fresh;
    this.store.save(session);
    return fresh;
  }

  async iovGet(path: string, params: Map<string, string>, allowCodes: string[] = []): Promise<ApiOutcome> {
    return this.iovSend(true, path, params, allowCodes, false);
  }

  async iovPostForm(path: string, params: Map<string, string>): Promise<ApiOutcome> {
    return this.iovSend(false, path, params, [], false);
  }

  /* ------------------------------- auth -------------------------------- */

  async requestSms(mobile: string): Promise<ApiOutcome> {
    const phone = digits(mobile);
    if (phone.length !== 11) {
      return apiErr('请输入 11 位手机号');
    }
    return this.communityCall(
      'POST',
      '/api-sms/sms/sendVerificationCode',
      jsonBody([['phone', phone], ['type', 'temp01']]));
  }

  async login(mobile: string, code: string): Promise<LoginOutcome> {
    const phone = digits(mobile);
    const sms = digits(code);
    const out = new LoginOutcome();
    if (phone.length !== 11) {
      out.message = '请输入 11 位手机号';
      return out;
    }
    if (sms.length !== 6) {
      out.message = '请输入 6 位短信验证码';
      return out;
    }
    const res = await this.communityCall(
      'POST',
      '/api-auth/oauth/sms/token',
      jsonBody([
        ['mobile', phone],
        ['inviteCode', ''],
        ['type', '2'],
        ['validateCode', sms],
        ['registrationId', '']
      ]));
    if (!res.ok || res.root === null) {
      out.message = res.message;
      out.code = res.code;
      return out;
    }
    const tokens = parseCommunityTokens(res.root);
    if (tokens === null) {
      out.message = '登录未返回社区 token';
      return out;
    }
    let session = new Session();
    session.refreshToken = tokens.refreshToken;
    session.communityToken = tokens.accessToken;
    session.mobile = phone;
    session.communityUserId = tokens.communityUserId;
    this.store.save(session);

    session = await this.applyProfile(session);
    this.store.save(session);

    if (session.vin.length > 0 && session.token.length === 0) {
      const mms = await this.exchangeMms(session.vin);
      if (mms.ok) {
        session.token = mms.value;
        this.store.save(session);
      }
    }

    const bound = await this.completeBinding();
    if (bound.session !== null) {
      out.session = bound.session;
      return out;
    }
    const cur = this.store.current();
    out.session = cur !== null ? cur : session;
    return out;
  }

  /** Fill nickname / avatar / member id from the community profile. */
  private async applyProfile(session: Session): Promise<Session> {
    const res = await this.communityCall('GET', '/api-auth/oauth/current/user', '');
    if (!res.ok || res.root === null) {
      return session;
    }
    const profile = unwrapData(res.root);
    const phone = str(profile, ['phone', 'mobile']);
    if (phone.length > 0) {
      session.mobile = phone;
    }
    if (session.vin.length === 0) {
      session.vin = firstVin(profile);
    }
    if (session.plate.length === 0) {
      session.plate = firstPlate(profile);
    }
    let communityUser = str(profile, ['id', 'userId', 'memberId']);
    if (communityUser.length > 0) {
      session.communityUserId = communityUser;
    }
    let memberId = str(profile, ['memberId']);
    if (memberId.length === 0) {
      const mms = obj(profile, 'mmsInfo');
      if (mms !== null) {
        memberId = str(mms, ['memberId']);
      }
    }
    if (memberId.length > 0) {
      session.memberId = memberId;
    }
    let nickname = str(profile, ['nickname', 'wxNickname']);
    if (nickname.length === 0) {
      nickname = extendedNickname(profile);
    }
    if (nickname.length > 0) {
      session.nickname = nickname;
    }
    const avatar = absoluteUrl(str(profile, ['headImgUrl', 'photoUrl']));
    if (avatar.length > 0) {
      session.avatarUrl = avatar;
    }
    return session;
  }

  async syncProfile(): Promise<void> {
    const cur = this.store.current();
    if (cur === null || cur.communityToken.length === 0) {
      return;
    }
    if (cur.nickname.length > 0 && cur.avatarUrl.length > 0 && cur.memberId.length > 0) {
      return;
    }
    const filled = await this.applyProfile(cloneSession(cur));
    this.store.save(filled);
  }

  async completeBinding(): Promise<SessionOutcome> {
    let cur = this.store.current();
    if (cur === null) {
      return sessionErr('未登录');
    }
    if (cur.vin.length === 0) {
      cur = await this.applyProfile(cur);
      this.store.save(cur);
    }
    let primaryMessage = '';
    let primaryCode = '';
    if (cur.vin.length > 0) {
      if (cur.token.length === 0) {
        const mms = await this.exchangeMms(cur.vin);
        if (!mms.ok) {
          return sessionErr(mms.message, mms.code);
        }
        cur.token = mms.value;
        this.store.save(cur);
      }
      const cars = await this.fetchCars(cur.token);
      if (cars.ok && cars.cars.length > 0) {
        const car = cars.cars[0];
        cur.carId = car.carId;
        cur.vin = car.vin.length > 0 ? car.vin : cur.vin;
        cur.plate = car.plate.length > 0 ? car.plate : cur.plate;
        cur.carName = car.carName.length > 0 ? car.carName : cur.carName;
        cur.seriesName = car.seriesName.length > 0 ? car.seriesName : cur.seriesName;
        cur.isNev = false;
        this.store.save(cur);
      }
      const detail = await this.loadByVin(cur);
      if (detail.ok && detail.session !== null) {
        this.store.save(detail.session);
        return detail;
      }
      if (cur.carId.length > 0) {
        return sessionOk(cur);
      }
      primaryMessage = detail.message;
      primaryCode = detail.code;
    }

    const vehicles = await this.fetchMemberVehicles();
    for (let i = 0; i < vehicles.vehicles.length; i++) {
      const v = vehicles.vehicles[i];
      if (v.vin.toLowerCase() === cur.vin.toLowerCase()) {
        continue;
      }
      const switched = await this.bindCandidate(cur, v);
      if (switched.ok && switched.session !== null) {
        this.store.save(switched.session);
        return switched;
      }
    }
    if (primaryMessage.length > 0) {
      return sessionErr(primaryMessage, primaryCode);
    }
    return sessionErr('账号资料里没有可用车辆');
  }

  async fetchMemberVehicles(): Promise<VehiclesOutcome> {
    const out = new VehiclesOutcome();
    const cur = this.store.current();
    if (cur === null) {
      out.message = '未登录';
      return out;
    }
    if (cur.communityToken.length === 0) {
      out.message = '未登录社区账号';
      return out;
    }
    const byVin = new Map<string, MemberVehicle>();
    const listRes = await this.communityCall('GET', '/api-user/carManager/memberVehicle', '');
    const listFailed = !listRes.ok;
    if (listRes.ok && listRes.root !== null) {
      const parsed = parseMemberVehicles(listRes.root);
      for (let i = 0; i < parsed.length; i++) {
        byVin.set(parsed[i].vin.toUpperCase(), parsed[i]);
      }
    }
    const profileRes = await this.communityCall('GET', '/api-auth/oauth/current/user', '');
    if (profileRes.ok && profileRes.root !== null) {
      const profile = unwrapData(profileRes.root);
      const relations = readRelations(profile);
      for (let i = 0; i < relations.length; i++) {
        const rel = relations[i];
        const vin = str(rel, ['vin']).trim();
        if (vin.length === 0) {
          continue;
        }
        const key = vin.toUpperCase();
        if (!byVin.has(key)) {
          const mv = new MemberVehicle();
          mv.vin = vin;
          mv.seriesName = str(rel, ['seriesName', 'series']);
          mv.modelName = str(rel, ['modelName']);
          mv.series = str(rel, ['series']);
          mv.plate = str(rel, ['licensePlateNumber', 'plateNo', 'plate']);
          mv.isDefault = boolVal(rel, ['isDefault']);
          byVin.set(key, mv);
        }
      }
      const topVin = str(profile, ['vin']).trim();
      if (topVin.length > 0 && !byVin.has(topVin.toUpperCase())) {
        const mv = new MemberVehicle();
        mv.vin = topVin;
        mv.seriesName = cur.seriesName;
        mv.plate = cur.plate;
        mv.isDefault = true;
        byVin.set(topVin.toUpperCase(), mv);
      }
    }
    if (byVin.size === 0 && listFailed) {
      out.message = listRes.message;
      out.code = listRes.code;
      return out;
    }
    const sorted: MemberVehicle[] = [];
    byVin.forEach((v: MemberVehicle) => {
      sorted.push(v);
    });
    sorted.sort((a: MemberVehicle, b: MemberVehicle) => {
      if (a.supportsControl !== b.supportsControl) {
        return a.supportsControl ? -1 : 1;
      }
      if (a.isDefault !== b.isDefault) {
        return a.isDefault ? -1 : 1;
      }
      return 0;
    });
    out.vehicles = sorted;
    out.ok = true;
    return out;
  }

  async switchVehicle(vehicle: MemberVehicle): Promise<SessionOutcome> {
    const cur = this.store.current();
    if (cur === null) {
      return sessionErr('未登录');
    }
    const bound = await this.bindCandidate(cur, vehicle);
    if (bound.ok && bound.session !== null) {
      this.store.save(bound.session);
      return bound;
    }
    const message = bound.code === '6' ? '该车辆暂不支持远程车况与控车' : bound.message;
    return sessionErr(message, bound.code);
  }

  private async bindCandidate(base: Session, vehicle: MemberVehicle): Promise<SessionOutcome> {
    const mms = await this.exchangeMms(vehicle.vin);
    if (!mms.ok) {
      return sessionErr(mms.message, mms.code);
    }
    const candidate = cloneSession(base);
    candidate.token = mms.value;
    candidate.vin = vehicle.vin;
    candidate.carId = '';
    candidate.iovUserId = '';
    candidate.plate = vehicle.plate;
    candidate.carName = '';
    candidate.seriesName = vehicle.displayTitle;
    candidate.seriesCode = '';
    candidate.featuresRaw = '';
    candidate.isNev = false;
    const detail = await this.loadByVin(candidate);
    if (!detail.ok || detail.session === null) {
      return detail;
    }
    const d = detail.session;
    if (d.plate.length === 0) {
      d.plate = vehicle.plate;
    }
    if (d.seriesName.length === 0) {
      d.seriesName = vehicle.displayTitle;
    }
    return detail;
  }

  async fetchCars(token: string): Promise<CarsOutcome> {
    const q = new Map<string, string>();
    q.set('token', token);
    q.set('type', '0');
    const res = await this.iovGet('/app-third/api/user/cars', q);
    const out = new CarsOutcome();
    if (!res.ok || res.root === null) {
      out.message = res.message;
      out.code = res.code;
      return out;
    }
    out.cars = parseCars(res.root);
    out.ok = true;
    return out;
  }

  async logout(): Promise<void> {
    this.store.clear();
  }

  private async exchangeMms(vin: string): Promise<StringOutcome> {
    const res = await this.communityCall(
      'POST',
      '/api-auth/oauth/user/mmsToken',
      jsonBody([['vin', vin]]));
    if (!res.ok || res.root === null) {
      return stringErr(res.message, res.code);
    }
    const data = unwrapData(res.root);
    const token = str(data, ['access_token', 'accessToken', 'token']);
    if (token.length === 0) {
      return stringErr('未返回车控 token');
    }
    return stringOk(token);
  }

  private async loadByVin(session: Session): Promise<SessionOutcome> {
    if (session.vin.length === 0 || session.token.length === 0) {
      return sessionErr('缺少 VIN 或车控票');
    }
    const q = new Map<string, string>();
    q.set('token', session.token);
    q.set('vin', session.vin);
    q.set('type', '5');
    const res = await this.iovGet('/app-third/api/v2/car/get-detail-by-vin', q, ['1', '6']);
    if (!res.ok || res.root === null) {
      return sessionErr(res.message, res.code);
    }
    const root = res.root;
    const code = str(root, ['code']);
    const data = unwrapData(root);
    const carId = str(data, ['carId']);
    if (carId.length === 0) {
      const message = str(root, ['msg', 'message']);
      return sessionErr(message.length > 0 ? message : '未获取到车辆 ID', code);
    }
    const out = cloneSession(session);
    out.carId = carId;
    const iovUser = str(data, ['userId']);
    if (iovUser.length > 0) {
      out.iovUserId = iovUser;
    }
    out.plate = str(data, ['plateNumber']);
    const carName = str(data, ['carName']);
    if (carName.length > 0) {
      out.carName = carName;
    }
    const seriesName = str(data, ['seriesName']);
    if (seriesName.length > 0) {
      out.seriesName = seriesName;
    }
    const seriesCode = str(data, ['seriesCode']);
    if (seriesCode.length > 0) {
      out.seriesCode = seriesCode;
    }
    out.netLinkCar = parseNetLink(str(data, ['netLinkCar']));
    out.isNev = false;
    const features = featuresRaw(data);
    if (features.length > 0) {
      out.featuresRaw = features;
    }
    return sessionOk(out);
  }

  /* ----------------------------- vehicle ------------------------------- */

  async refresh(tasksOnly: boolean = false): Promise<SnapshotOutcome> {
    const session = this.store.current();
    if (session === null) {
      return snapshotErr('未登录');
    }
    if (session.token.length === 0 || session.carId.length === 0) {
      return snapshotErr('未绑定车辆');
    }
    if (session.useMqttCondition) {
      return snapshotErr('激光版车型使用 VDP 通道，当前版本暂不支持');
    }
    const locationP = this.fetchLocation(session);
    const tasksP = this.fetchTasks(session);
    let snapshot: VehicleSnapshot | null = null;
    if (!tasksOnly) {
      const q = new Map<string, string>();
      q.set('carId', session.carId);
      q.set('token', session.token);
      q.set('keys', '*');
      q.set('isNev', '0');
      const dataRes = await this.iovPostForm('/app-third/api/car/data', q);
      if (!dataRes.ok || dataRes.root === null) {
        await locationP;
        await tasksP;
        if (dataRes.code === '1' && session.iovReady) {
          return snapshotErr('车辆暂无车况信息（激光版通道暂不支持）', dataRes.code);
        }
        return snapshotErr(dataRes.message, dataRes.code);
      }
      snapshot = mapCondition(dataRes.root, false);
      const loc = await locationP;
      if (loc.ok && loc.root !== null) {
        applyLocation(snapshot, loc.root);
      }
    } else {
      await locationP;
    }
    const tasks = await tasksP;
    if (snapshot === null) {
      const cur = this.store.current();
      if (cur === null) {
        return snapshotErr('未登录');
      }
    }
    const base = snapshot !== null ? snapshot : new VehicleSnapshot();
    applyBatteryTasks(base, tasks.charged, tasks.heated, tasks.aired);
    const out = new SnapshotOutcome();
    out.snapshot = base;
    return out;
  }

  private async fetchLocation(session: Session): Promise<ApiOutcome> {
    const q = new Map<string, string>();
    q.set('token', session.token);
    q.set('carId', session.carId);
    q.set('mapType', 'GCJ02');
    return this.iovGet('/app-third/api/car/location', q);
  }

  private activeToken(fallback: string): string {
    const cur = this.store.current();
    return cur !== null && cur.token.length > 0 ? cur.token : fallback;
  }

  private async fetchTasks(session: Session): Promise<Tasks> {
    const makeQuery = (): Map<string, string> => {
      const q = new Map<string, string>();
      q.set('token', session.token);
      q.set('carId', session.carId);
      q.set('isNev', '0');
      return q;
    };
    const chargedP = this.iovGet('/app-third/api/control/charge-tasks', makeQuery());
    const heatedP = this.iovGet('/app-third/api/control/battery-heating-tasks', makeQuery());
    const airedP = this.iovGet('/app-third/api/control/air-tasks', makeQuery(), ['1']);
    const out = new Tasks();
    const charged = await chargedP;
    if (charged.ok && charged.root !== null) {
      out.charged = charged.root;
    }
    const heated = await heatedP;
    if (heated.ok && heated.root !== null) {
      out.heated = heated.root;
    }
    const aired = await airedP;
    if (aired.ok && aired.root !== null) {
      out.aired = aired.root;
    }
    return out;
  }

  /* ------------------------------ control ------------------------------ */

  async execute(session: Session, request: ControlRequest): Promise<ControlResult> {
    if (session.token.length === 0 || session.carId.length === 0) {
      return controlErr('未绑定车辆，无法下发');
    }
    const pin = digits(request.pin);
    if (request.cmd.level === CONFIRM_PIN && pin.length !== 6) {
      const r = controlErr('需要控车 PIN');
      r.needsPin = true;
      return r;
    }
    if (session.useMqttCondition) {
      return controlErr('当前车型走 VDP 通道，暂不支持该指令');
    }
    const sent = await this.sendV4(session, request, pin);
    if (sent.error !== null) {
      return sent.error;
    }
    return this.pollResult(session, sent.taskId, request);
  }

  private async createPinVerifyCode(session: Session): Promise<StringOutcome> {
    const q = new Map<string, string>();
    q.set('token', this.activeToken(session.token));
    q.set('carId', session.carId);
    const res = await this.iovPostForm('/app-third/api/control/createPinVerifyCode', q);
    if (!res.ok || res.root === null) {
      return stringErr(res.message, res.code);
    }
    return stringOk(unwrapStringKey(res.root, ['pinVerifyCode', 'verifyCode', 'data']));
  }

  private async fetchSecurityKey(session: Session, withMobile: boolean): Promise<StringOutcome> {
    const q = new Map<string, string>();
    q.set('token', this.activeToken(session.token));
    q.set('carId', session.carId);
    if (withMobile) {
      q.set('mobile', session.mobile);
    }
    const res = await this.iovGet('/app-third/api/v2/security/key', q);
    if (!res.ok || res.root === null) {
      return stringErr(res.message, res.code);
    }
    const pub = unwrapStringKey(res.root, ['publicKey', 'pubKey']);
    if (pub.length === 0) {
      return stringErr('未拿到控车公钥');
    }
    return stringOk(pub);
  }

  private async sendV4(session: Session, request: ControlRequest, pin: string): Promise<TaskIdOutcome> {
    const out = new TaskIdOutcome();
    const hadPin = pin.length === 6;
    const verify = await this.createPinVerifyCode(session);
    if (!verify.ok) {
      out.error = mapControlError(verify.message, verify.code, hadPin);
      return out;
    }
    const key = await this.fetchSecurityKey(session, true);
    if (!key.ok) {
      out.error = mapControlError(key.message, key.code, hadPin);
      return out;
    }
    const pairs: string[][] = [];
    pairs.push(['cmd', request.cmd.cloud]);
    pairs.push(['type', request.cmd.cloud]);
    pairs.push(['pin', pin]);
    pairs.push(['deviceId', this.store.deviceId()]);
    if (verify.value.length > 0) {
      pairs.push(['pinVerifyCode', verify.value]);
    }
    for (let i = 0; i < ENCRYPT_KEYS.length; i++) {
      const k = ENCRYPT_KEYS[i];
      if (request.args.has(k)) {
        pairs.push([k, request.args.get(k) ?? '']);
      }
    }
    const payload = jsonBody(pairs);
    let encrypted = '';
    try {
      encrypted = oaepEncryptBase64(payload, key.value);
    } catch (e) {
      out.error = controlErr('PIN 加密失败');
      return out;
    }
    const fields = new Map<string, string>();
    fields.set('s', encrypted);
    fields.set('carId', session.carId);
    fields.set('token', this.activeToken(session.token));
    fields.set('isNev', '0');
    request.args.forEach((v: string, k: string) => {
      if (ENCRYPT_KEYS.indexOf(k) < 0 && LOCAL_ONLY_KEYS.indexOf(k) < 0 && !fields.has(k)) {
        fields.set(k, v);
      }
    });
    const res = await this.iovPostForm('/app-third/api/v4/control/execute', fields);
    if (!res.ok || res.root === null) {
      out.error = mapControlError(res.message, res.code, hadPin);
      return out;
    }
    const data = unwrapData(res.root);
    out.taskId = str(data, ['taskId', 'id', 'controlId']);
    if (out.taskId.length === 0) {
      out.error = controlErr('服务未返回任务号');
    }
    return out;
  }

  private async pollResult(session: Session, taskId: string, request: ControlRequest): Promise<ControlResult> {
    const waitMs = isDormer(request) ? SLOW_ACK_WAIT_MS : ACK_WAIT_MS;
    const started = Date.now();
    while (Date.now() - started < waitMs) {
      await sleep(800);
      const q = new Map<string, string>();
      q.set('token', this.activeToken(session.token));
      q.set('carId', session.carId);
      q.set('id', taskId);
      const res = await this.iovPostForm('/app-third/api/control-result/get-control-result', q);
      if (!res.ok || res.root === null) {
        continue;
      }
      const data = unwrapDeep(res.root);
      const handle = strAny(data, ['handleStatus']);
      let msg = strAny(data, ['handleStatusDesc', 'msg', 'message', 'errorMsg', 'resultMsg']);
      if (msg.length === 0) {
        msg = str(res.root, ['msg', 'message']);
      }
      const done = ackOutcome(handle, msg);
      if (done !== null) {
        return done;
      }
    }
    return controlErr('车辆可能未联网或休眠');
  }

  async sendRiskSms(session: Session): Promise<ControlResult> {
    if (session.token.length === 0 || session.carId.length === 0) {
      return controlErr('未绑定车辆');
    }
    if (session.mobile.length === 0) {
      return controlErr('没有手机号，无法发验证码');
    }
    const q = new Map<string, string>();
    q.set('token', this.activeToken(session.token));
    q.set('carId', session.carId);
    q.set('mobile', session.mobile);
    const res = await this.iovPostForm('/app-third/api/code/sms', q);
    if (!res.ok) {
      return controlErr(res.message, res.code);
    }
    return controlOk();
  }

  async verifyRiskSms(session: Session, code: string, type: string): Promise<ControlResult> {
    const sms = digits(code);
    if (sms.length !== 6) {
      return controlErr('请输入 6 位短信验证码');
    }
    const key = await this.fetchSecurityKey(session, true);
    if (!key.ok) {
      return controlErr(key.message, key.code);
    }
    let device = '';
    try {
      device = oaepEncryptBase64(this.store.deviceId(), key.value);
    } catch (e) {
      return controlErr('设备号加密失败');
    }
    const fields = new Map<string, string>();
    fields.set('token', this.activeToken(session.token));
    fields.set('carId', session.carId);
    fields.set('verifyCode', sms);
    fields.set('deviceId', device);
    fields.set('type', type);
    const res = await this.iovPostForm('/app-third/api/v4/control/auth', fields);
    if (!res.ok) {
      return controlErr(res.message, res.code);
    }
    return controlOk();
  }

  /* --------------------------- digital key ----------------------------- */

  /** Downloads the DK key material once (or forces re-download) and returns the car BLE MAC. */
  async downloadKey(force: boolean = false): Promise<DkOutcome> {
    const out = new DkOutcome();
    const session = this.store.current();
    if (session === null) {
      out.message = '未登录';
      return out;
    }
    if (!session.iovReady) {
      out.message = '未绑定车辆，无法下载数字钥匙';
      return out;
    }
    const carId = session.carId;
    const cached = this.store.bleMac(carId);
    if (!force && cached.length > 0 && this.store.hasKeyMaterial(carId)) {
      out.mac = cached;
      return out;
    }
    const keyPair = ensureDkKeyPair(this.store);
    if (keyPair === null) {
      out.message = '数字钥匙密钥生成失败';
      return out;
    }
    const server = await this.fetchSecurityKeyRaw(this.activeToken(session.token), carId);
    if (!server.ok) {
      out.message = server.message;
      return out;
    }
    const userId = session.iovUserId;
    const register = await this.registerOrReuse(this.activeToken(session.token), userId, server.value);
    if (!register.ok) {
      out.message = register.message;
      return out;
    }
    let publicKeyId = register.value;
    const record = await this.shareRecordId(this.activeToken(session.token), userId, carId, server.value);
    if (!record.ok) {
      out.message = record.message;
      return out;
    }
    if (record.value.length === 0) {
      out.message = '云端没有可下载的数字钥匙记录';
      return out;
    }
    const recordId = record.value;
    let download = await this.postDk(
      '/app-third/api/dk/key/download-share-key',
      this.activeToken(session.token),
      server.value,
      this.shareArgs(userId, publicKeyId, recordId));
    if (!download.ok && (download.message.indexOf('验签') >= 0 ||
      download.message.indexOf('签名不正确') >= 0)) {
      this.store.clearPublicKeyId(userId);
      const again = await this.registerOrReuse(this.activeToken(session.token), userId, server.value);
      if (!again.ok) {
        out.message = again.message;
        return out;
      }
      publicKeyId = again.value;
      download = await this.postDk(
        '/app-third/api/dk/key/download-share-key',
        this.activeToken(session.token),
        server.value,
        this.shareArgs(userId, publicKeyId, recordId));
    }
    if (!download.ok || download.root === null) {
      out.message = download.message;
      return out;
    }
    const data = unwrapData(download.root);
    let mac = str(data, ['bleMac', 'mac', 'macAddress', 'bluetoothMac']);
    if (mac.length === 0) {
      mac = deepString(data, ['bleMac', 'mac', 'macAddress']);
    }
    if (mac.length === 0) {
      out.message = '下载成功但未返回蓝牙 MAC';
      return out;
    }
    this.store.saveBleDownload(
      carId,
      mac,
      str(data, ['keyId']),
      str(data, ['cardInfoEnc']),
      str(data, ['dkeyEnc']));
    this.store.resetOffline();
    out.mac = mac;
    return out;
  }

  /** Decrypts the stored key material into BLE protocol inputs. */
  keyMaterial(): DkKeyMaterial | null {
    const session = this.store.current();
    if (session === null || session.carId.length === 0) {
      return null;
    }
    const priv = this.store.dkPrivateKeyB64();
    const cardInfo = decryptPkcs1Hex(this.store.cardInfoEnc(session.carId), priv);
    const dKey = decryptPkcs1Hex(this.store.dkeyEnc(session.carId), priv);
    if (cardInfo === null || dKey === null) {
      return null;
    }
    if (cardInfo.length < 16 || dKey.length !== 16) {
      return null;
    }
    const material = new DkKeyMaterial();
    material.cardSeidHex = this.store.dkDeviceId();
    material.cardId = cardInfo.slice(0, 16);
    material.cardInfo = cardInfo;
    material.dKey = dKey;
    return material.valid() ? material : null;
  }

  private shareArgs(userId: string, publicKeyId: string, recordId: string): Map<string, string> {
    const params = new Map<string, string>();
    params.set('userId', userId);
    params.set('publicKeyId', publicKeyId);
    params.set('recordId', recordId);
    params.set('protocolType', '1');
    return params;
  }

  private async fetchSecurityKeyRaw(token: string, carId: string): Promise<StringOutcome> {
    const q = new Map<string, string>();
    q.set('token', token);
    q.set('carId', carId);
    const res = await this.iovGet('/app-third/api/v2/security/key', q);
    if (!res.ok || res.root === null) {
      return stringErr(res.message, res.code);
    }
    const pub = unwrapStringKey(res.root, ['publicKey', 'pubKey']);
    if (pub.length === 0) {
      return stringErr('未拿到数字钥匙服务端公钥');
    }
    return stringOk(pub);
  }

  private async registerOrReuse(token: string, userId: string, serverKey: string): Promise<StringOutcome> {
    const keyPair = ensureDkKeyPair(this.store);
    if (keyPair === null) {
      return stringErr('数字钥匙密钥生成失败');
    }
    const existing = this.store.publicKeyId(userId, keyPair.fingerprint);
    if (existing.length > 0) {
      return stringOk(existing);
    }
    const params = new Map<string, string>();
    params.set('appId', DK_APP_ID);
    params.set('userId', userId);
    params.set('publicKey', keyPair.publicKeyB64);
    params.set('algorithm', 'RSA');
    params.set('deviceId', this.store.dkDeviceId());
    const res = await this.postDk('/app-third/api/dk/key/register', token, serverKey, params);
    if (!res.ok || res.root === null) {
      return stringErr(res.message, res.code);
    }
    const id = unwrapStringKey(res.root, ['publicKeyId', 'id']);
    if (id.length === 0) {
      return stringErr('注册公钥未返回 publicKeyId');
    }
    this.store.savePublicKeyId(userId, keyPair.fingerprint, id);
    return stringOk(id);
  }

  private async shareRecordId(
    token: string,
    userId: string,
    carId: string,
    serverKey: string): Promise<StringOutcome> {
    const shareParams = new Map<string, string>();
    shareParams.set('appId', DK_APP_ID);
    shareParams.set('carId', carId);
    const share = await this.postDk('/app-third/api/dk/key/get-share-record', token, serverKey, shareParams);
    if (share.ok && share.root !== null) {
      const infos = objs(unwrapData(share.root), 'unDownloadInfos');
      const picked = pickShareRecordId(infos, userId);
      if (picked.length > 0) {
        return stringOk(picked);
      }
    }
    const queryParams = new Map<string, string>();
    queryParams.set('carId', carId);
    queryParams.set('appId', DK_APP_ID);
    queryParams.set('deviceId', this.store.dkDeviceId());
    queryParams.set('userId', userId);
    const query = await this.postDk('/app-third/api/dk/key/query-key', token, serverKey, queryParams);
    if (!query.ok || query.root === null) {
      return stringErr(query.message, query.code);
    }
    const keys = objs(unwrapData(query.root), 'keys');
    for (let i = 0; i < keys.length; i++) {
      const recordId = str(keys[i], ['recordId']);
      if (recordId.length > 0) {
        return stringOk(recordId);
      }
    }
    return stringOk('');
  }

  private async postDk(
    path: string,
    token: string,
    serverKey: string,
    params: Map<string, string>): Promise<ApiOutcome> {
    const tree = new Map<string, string>();
    params.forEach((v: string, k: string) => {
      tree.set(k, v);
    });
    tree.set('nonce', randomUpperHex(16));
    const keys: string[] = [];
    tree.forEach((v: string, k: string) => {
      keys.push(k);
    });
    keys.sort();
    let concat = '';
    for (let i = 0; i < keys.length; i++) {
      concat += tree.get(keys[i]) ?? '';
    }
    const digest = sha256(utf8Encode(concat));
    const signature = signRawDigestBase64(digest, this.store.dkPrivateKeyB64());
    if (signature.length === 0) {
      return apiErr('数字钥匙签名失败');
    }
    tree.set('privateKeySign', signature);
    const json = compactJson(tree);
    let encrypted = '';
    try {
      encrypted = pkcs1EncryptBase64(json, serverKey);
    } catch (e) {
      return apiErr('数字钥匙报文加密失败');
    }
    const fields = new Map<string, string>();
    fields.set('token', token);
    fields.set('s', encrypted);
    return this.iovPostForm(path, fields);
  }
}

/* ------------------------------------------------------------------------- */
/* Parsing helpers                                                           */
/* ------------------------------------------------------------------------- */

function sessionOk(session: Session): SessionOutcome {
  const out = new SessionOutcome();
  out.session = session;
  return out;
}

function sessionErr(message: string, code: string = ''): SessionOutcome {
  const out = new SessionOutcome();
  out.message = message;
  out.code = code;
  return out;
}

function snapshotErr(message: string, code: string = ''): SnapshotOutcome {
  const out = new SnapshotOutcome();
  out.message = message;
  out.code = code;
  return out;
}

function parseNetLink(raw: string): number {
  if (raw.length === 0) {
    return 1;
  }
  const n = Number(raw);
  return isNaN(n) ? 1 : Math.trunc(n);
}

function featuresRaw(data: JsonObject): string {
  if (!('json' in data)) {
    return '';
  }
  const v = data['json'];
  if (v === null || v === undefined) {
    return '';
  }
  if (typeof v === 'string') {
    return v as string;
  }
  if (typeof v === 'object') {
    return JSON.stringify(v);
  }
  return '';
}

function extendedNickname(profile: JsonObject): string {
  const raw = str(profile, ['extendedAttributes']);
  if (raw.length === 0) {
    return '';
  }
  const m = new RegExp('"nickName"\\s*:\\s*"([^"]*)"').exec(raw);
  if (m === null) {
    return '';
  }
  return m[1];
}

function absoluteUrl(raw: string): string {
  const u = raw.trim();
  if (u.length === 0) {
    return '';
  }
  if (u.toLowerCase().indexOf('http://') === 0 || u.toLowerCase().indexOf('https://') === 0) {
    return u;
  }
  return HOST_COMMUNITY + '/' + (u.charAt(0) === '/' ? u.substring(1) : u);
}

function readRelations(profile: JsonObject): JsonObject[] {
  if (!('vehicleUserRelations' in profile)) {
    return [];
  }
  const arr = asArray(profile['vehicleUserRelations']);
  const out: JsonObject[] = [];
  for (let i = 0; i < arr.length; i++) {
    const o = asObject(arr[i]);
    if (o !== null) {
      out.push(o);
    }
  }
  return out;
}

function firstVin(profile: JsonObject): string {
  const rels = readRelations(profile);
  for (let i = 0; i < rels.length; i++) {
    if (boolVal(rels[i], ['isDefault'])) {
      const vin = str(rels[i], ['vin']);
      if (vin.length > 0) {
        return vin;
      }
    }
  }
  const top = str(profile, ['vin']);
  if (top.length > 0) {
    return top;
  }
  for (let i = 0; i < rels.length; i++) {
    const vin = str(rels[i], ['vin']);
    if (vin.length > 0) {
      return vin;
    }
  }
  return '';
}

function firstPlate(profile: JsonObject): string {
  const rels = readRelations(profile);
  for (let i = 0; i < rels.length; i++) {
    const plate = str(rels[i], ['licensePlateNumber', 'plateNo', 'plate']);
    if (plate.length > 0) {
      return plate;
    }
  }
  return '';
}

function parseCommunityTokens(root: JsonObject): TokenInfo | null {
  const data = unwrapData(root);
  const access = str(data, ['access_token', 'accessToken', 'token']);
  if (access.length === 0) {
    return null;
  }
  const tokens = new TokenInfo();
  tokens.accessToken = access;
  tokens.refreshToken = str(data, ['refresh_token', 'refreshToken']);
  tokens.communityUserId = str(data, ['openid', 'userId']);
  return tokens;
}

function vehicleList(root: JsonObject): JsonObject[] {
  if (!('data' in root)) {
    return [];
  }
  const data = root['data'];
  if (Array.isArray(data)) {
    return objectsOf(data as Object[]);
  }
  const o = asObject(data);
  if (o === null) {
    return [];
  }
  const keys = ['list', 'records', 'data'];
  for (let i = 0; i < keys.length; i++) {
    if (keys[i] in o) {
      return objectsOf(asArray(o[keys[i]]));
    }
  }
  return [];
}

function objectsOf(arr: Object[]): JsonObject[] {
  const out: JsonObject[] = [];
  for (let i = 0; i < arr.length; i++) {
    const o = asObject(arr[i]);
    if (o !== null) {
      out.push(o);
    }
  }
  return out;
}

function parseMemberVehicles(root: JsonObject): MemberVehicle[] {
  const list = vehicleList(root);
  const out: MemberVehicle[] = [];
  for (let i = 0; i < list.length; i++) {
    const o = list[i];
    const vin = str(o, ['vin']).trim();
    if (vin.length === 0) {
      continue;
    }
    const mv = new MemberVehicle();
    mv.vin = vin;
    mv.seriesName = str(o, ['seriesName']);
    mv.modelName = str(o, ['modelName']);
    mv.series = str(o, ['series']);
    mv.plate = str(o, ['plateNo', 'plateNumber', 'licensePlateNumber']);
    mv.isDefault = boolVal(o, ['isDefault']);
    mv.isOwner = boolVal(o, ['is90AOwner']);
    mv.isAuthorized = boolVal(o, ['is90AAuthorize']);
    out.push(mv);
  }
  return out;
}

function parseCars(root: JsonObject): BoundCar[] {
  const out: BoundCar[] = [];
  if (!('data' in root)) {
    return out;
  }
  const data = root['data'];
  const direct = asObject(data);
  if (direct !== null && str(direct, ['carId', 'id']).length > 0 &&
    !('list' in direct) && !('records' in direct) && !('cars' in direct) && !('carList' in direct)) {
    const car = boundCar(direct);
    if (car !== null) {
      out.push(car);
    }
    return out;
  }
  let list: JsonObject[] = [];
  if (Array.isArray(data)) {
    list = objectsOf(data as Object[]);
  } else if (direct !== null) {
    const keys = ['list', 'records', 'cars', 'carList'];
    for (let i = 0; i < keys.length; i++) {
      if (keys[i] in direct) {
        list = objectsOf(asArray(direct[keys[i]]));
        break;
      }
    }
  }
  for (let i = 0; i < list.length; i++) {
    const car = boundCar(list[i]);
    if (car !== null) {
      out.push(car);
    }
  }
  return out;
}

function boundCar(o: JsonObject): BoundCar | null {
  const id = str(o, ['carId', 'id']);
  if (id.length === 0) {
    return null;
  }
  const car = new BoundCar();
  car.carId = id;
  car.vin = str(o, ['vin']);
  car.plate = str(o, ['plateNumber', 'carPlate', 'plate']);
  car.carName = str(o, ['carName']);
  car.seriesName = str(o, ['seriesName']);
  return car;
}

function pickShareRecordId(infos: JsonObject[], userId: string): string {
  if (infos.length === 0) {
    return '';
  }
  const now = Date.now();
  const mine: JsonObject[] = [];
  for (let i = 0; i < infos.length; i++) {
    if (str(infos[i], ['sharerUserId']) === userId) {
      mine.push(infos[i]);
    }
  }
  const pool = mine.length > 0 ? mine : infos;
  const fresh: JsonObject[] = [];
  const valid: JsonObject[] = [];
  for (let i = 0; i < pool.length; i++) {
    const row = pool[i];
    const status = str(row, ['status']);
    const statusOk = status.length === 0 || status === '0' || status === '1';
    const end = str(row, ['endTime']);
    let timeOk = false;
    if (statusOk && end.length > 0) {
      const ms = parseLocalDateTimeMs(end);
      timeOk = ms > 0 && ms >= now;
    }
    if (!timeOk) {
      continue;
    }
    valid.push(row);
    if (status === '0') {
      fresh.push(row);
    }
  }
  const chosen = fresh.length > 0 ? fresh : (valid.length > 0 ? valid : pool);
  let best: JsonObject | null = null;
  let bestStart = '';
  for (let i = 0; i < chosen.length; i++) {
    const start = str(chosen[i], ['startTime']);
    if (best === null || start > bestStart) {
      best = chosen[i];
      bestStart = start;
    }
  }
  if (best === null) {
    return '';
  }
  return str(best, ['recordId']);
}

function deepString(root: JsonObject, keys: string[]): string {
  const direct = str(root, keys);
  if (direct.length > 0) {
    return direct;
  }
  const values = Object.values(root);
  for (let i = 0; i < values.length; i++) {
    const nested = asObject(values[i]);
    if (nested !== null) {
      const found = deepString(nested, keys);
      if (found.length > 0) {
        return found;
      }
    }
  }
  return '';
}

function strAny(o: JsonObject, keys: string[]): string {
  return str(o, keys);
}

function isDormer(request: ControlRequest): boolean {
  return request.cmd.cloud === 'OpenDormer' || request.cmd.cloud === 'CloseDormer';
}

function needsPinMessage(message: string): boolean {
  const m = message.toLowerCase();
  return m.indexOf('pin') >= 0 || message.indexOf('鉴权') >= 0 ||
    message.indexOf('控车码') >= 0 || message.indexOf('密码') >= 0;
}

function mapControlError(message: string, code: string, hadPin: boolean): ControlResult {
  if (code === '1004' || code === '1005') {
    const r = controlErr('需要短信验证', code);
    r.needsSms = true;
    return r;
  }
  if (code === '3' || needsPinMessage(message)) {
    const r = controlErr('需要控车 PIN', hadPin ? 'PIN_WRONG' : code);
    r.needsPin = true;
    r.wrongPin = hadPin;
    return r;
  }
  if (code === '5') {
    return controlErr('尚未设置控车 PIN，请先在官方 App 里设置', code);
  }
  if (message.indexOf('短信') >= 0) {
    const r = controlErr('需要短信验证', '1004');
    r.needsSms = true;
    return r;
  }
  return controlErr(message, code);
}

function ackOutcome(handle: string, msg: string): ControlResult | null {
  const h = handle.toLowerCase();
  if (h === 'completed' || h === 'success' || h === 'ok') {
    return controlOk();
  }
  if (h === 'runfailure' || h === 'failure' || h === 'fail' || h === 'failed') {
    if (msg.indexOf('已处于') >= 0 && msg.indexOf('目标状态') >= 0) {
      return controlOk();
    }
    return controlErr(msg.length > 0 ? msg : '车辆拒绝');
  }
  if (h === 'timeout') {
    return controlErr(msg.length > 0 ? msg : '车辆未在规定时间内执行该指令');
  }
  return null;
}
