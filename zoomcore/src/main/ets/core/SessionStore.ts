/**
 * Local persistence: session, device id, BLE digital-key material quota and
 * appearance. Backed by @ohos.data.preferences (app sandbox storage).
 */

import { common } from '@kit.AbilityKit';
import { preferences } from '@kit.ArkData';
import { md5Hex } from './Algorithms';
import { Session } from './Models';

const PREF_NAME = 'zoom_session';
const BLE_PREF_NAME = 'zoom_ble_key';

function randomHex(bytes: number): string {
  let s = '';
  for (let i = 0; i < bytes; i++) {
    const v = Math.floor(Math.random() * 256);
    const h = v.toString(16);
    s += h.length === 1 ? '0' + h : h;
  }
  return s;
}

export class SessionStore {
  private prefs: preferences.Preferences;
  private blePrefs: preferences.Preferences;
  private context: common.Context;
  private currentSession: Session | null = null;
  private expiredFlag: boolean = false;

  constructor(context: common.Context) {
    this.context = context;
    this.prefs = preferences.getPreferencesSync(context, { name: PREF_NAME });
    this.blePrefs = preferences.getPreferencesSync(context, { name: BLE_PREF_NAME });
    this.currentSession = this.readSession();
  }

  current(): Session | null {
    return this.currentSession;
  }

  get expired(): boolean {
    return this.expiredFlag;
  }

  ackExpired(): void {
    this.expiredFlag = false;
  }

  save(session: Session): void {
    const p = this.prefs;
    p.putSync('token', session.token);
    p.putSync('refresh', session.refreshToken);
    p.putSync('community', session.communityToken);
    p.putSync('mobile', session.mobile);
    p.putSync('community_user', session.communityUserId);
    p.putSync('member_id', session.memberId);
    p.putSync('iov_user', session.iovUserId);
    p.putSync('nickname', session.nickname);
    p.putSync('avatar', session.avatarUrl);
    p.putSync('car', session.carId);
    p.putSync('vin', session.vin);
    p.putSync('plate', session.plate);
    p.putSync('name', session.carName);
    p.putSync('series', session.seriesName);
    p.putSync('series_code', session.seriesCode);
    p.putSync('net_link_car', session.netLinkCar);
    p.putSync('features_json', session.featuresRaw);
    p.putSync('nev', session.isNev);
    this.persist(p);
    this.currentSession = session;
  }

  clear(): void {
    const device = this.deviceId();
    this.prefs.clearSync();
    this.prefs.putSync('device', device);
    this.persist(this.prefs);
    this.currentSession = null;
  }

  /** Server-side session invalidation: keep the phone number for the login form. */
  expire(): void {
    const mobile = this.currentSession !== null ? this.currentSession.mobile : '';
    this.expiredFlag = true;
    this.clear();
    if (mobile.length > 0) {
      this.prefs.putSync('last_mobile', mobile);
      this.persist(this.prefs);
    }
  }

  lastMobile(): string {
    return this.getString(this.prefs, 'last_mobile', '');
  }

  deviceId(): string {
    const stored = this.getString(this.prefs, 'device', '');
    if (stored.length > 0) {
      return stored;
    }
    const created = randomHex(16);
    this.prefs.putSync('device', created);
    this.persist(this.prefs);
    return created;
  }

  /** deviceId used by the digital-key service: MD5(rawDeviceId + "|net.neet.zoom"). */
  dkDeviceId(): string {
    return md5Hex(this.deviceId() + '|net.neet.zoom');
  }

  /* ------------------------------ appearance ----------------------------- */

  themeId(): string {
    return this.getString(this.prefs, 'theme_id', 'cyber');
  }

  setThemeId(id: string): void {
    this.prefs.putSync('theme_id', id);
    this.persist(this.prefs);
  }

  darkMode(): boolean {
    return this.getBool(this.prefs, 'dark_mode', true);
  }

  setDarkMode(dark: boolean): void {
    this.prefs.putSync('dark_mode', dark);
    this.persist(this.prefs);
  }

  /* ------------------------------ BLE keys ------------------------------- */

  private macKey(carId: string): string {
    return 'mac_' + carId;
  }

  bleMac(carId: string): string {
    if (carId.length === 0) {
      return '';
    }
    return this.getString(this.blePrefs, this.macKey(carId), '');
  }

  cardInfoEnc(carId: string): string {
    return carId.length === 0 ? '' : this.getString(this.blePrefs, 'card_' + carId, '');
  }

  dkeyEnc(carId: string): string {
    return carId.length === 0 ? '' : this.getString(this.blePrefs, 'dkey_' + carId, '');
  }

  hasKeyMaterial(carId: string): boolean {
    return this.cardInfoEnc(carId).length > 0 && this.dkeyEnc(carId).length > 0;
  }

  saveBleDownload(carId: string, mac: string, keyId: string, cardInfoEnc: string, dkeyEnc: string): void {
    if (carId.length === 0) {
      return;
    }
    const p = this.blePrefs;
    p.putSync(this.macKey(carId), mac);
    p.putSync('key_' + carId, keyId);
    p.putSync('card_' + carId, cardInfoEnc);
    p.putSync('dkey_' + carId, dkeyEnc);
    this.persist(p);
  }

  clearBleDownload(carId: string): void {
    if (carId.length === 0) {
      return;
    }
    const p = this.blePrefs;
    p.deleteSync(this.macKey(carId));
    p.deleteSync('key_' + carId);
    p.deleteSync('card_' + carId);
    p.deleteSync('dkey_' + carId);
    this.persist(p);
  }

  publicKeyId(userId: string, fingerprint: string): string {
    if (userId.length === 0 || fingerprint.length === 0) {
      return '';
    }
    const storedFp = this.getString(this.blePrefs, 'pkfp_' + userId, '');
    if (storedFp !== fingerprint) {
      return '';
    }
    return this.getString(this.blePrefs, 'pk_' + userId, '');
  }

  savePublicKeyId(userId: string, fingerprint: string, id: string): void {
    if (userId.length === 0 || fingerprint.length === 0 || id.length === 0) {
      return;
    }
    this.blePrefs.putSync('pk_' + userId, id);
    this.blePrefs.putSync('pkfp_' + userId, fingerprint);
    this.persist(this.blePrefs);
  }

  clearPublicKeyId(userId: string): void {
    if (userId.length === 0) {
      return;
    }
    this.blePrefs.deleteSync('pk_' + userId);
    this.blePrefs.deleteSync('pkfp_' + userId);
    this.persist(this.blePrefs);
  }

  /* Digital-key RSA key pair (PKCS#8 / SPKI, base64). */
  dkPrivateKeyB64(): string {
    return this.getString(this.blePrefs, 'dk_priv', '');
  }

  dkPublicKeyB64(): string {
    return this.getString(this.blePrefs, 'dk_pub', '');
  }

  saveDkKeyPair(privB64: string, pubB64: string): void {
    this.blePrefs.putSync('dk_priv', privB64);
    this.blePrefs.putSync('dk_pub', pubB64);
    this.persist(this.blePrefs);
  }

  /* Offline RKE quota: 50 uses, refilled whenever online. */
  offlineCount(): number {
    return this.getInt(this.blePrefs, 'offline_count', 50);
  }

  resetOffline(): void {
    this.blePrefs.putSync('offline_count', 50);
    this.persist(this.blePrefs);
  }

  refillOffline(): boolean {
    if (this.offlineCount() >= 50) {
      return false;
    }
    this.resetOffline();
    return true;
  }

  decrementOffline(): void {
    const left = this.offlineCount();
    if (left > 0) {
      this.blePrefs.putSync('offline_count', left - 1);
      this.persist(this.blePrefs);
    }
  }

  /* ------------------------------- helpers ------------------------------- */

  private persist(p: preferences.Preferences): void {
    p.flush().catch(() => {
      // ignore flush errors
    });
  }

  private readSession(): Session | null {
    const community = this.getString(this.prefs, 'community', '');
    const token = this.getString(this.prefs, 'token', '');
    if (community.length === 0) {
      if (token.length > 0) {
        this.prefs.deleteSync('token');
        this.prefs.deleteSync('refresh');
        this.prefs.deleteSync('car');
        this.persist(this.prefs);
      }
      return null;
    }
    const s = new Session();
    s.token = token;
    s.refreshToken = this.getString(this.prefs, 'refresh', '');
    s.communityToken = community;
    s.mobile = this.getString(this.prefs, 'mobile', '');
    s.communityUserId = this.getString(this.prefs, 'community_user', '');
    s.memberId = this.getString(this.prefs, 'member_id', '');
    s.iovUserId = this.getString(this.prefs, 'iov_user', '');
    s.nickname = this.getString(this.prefs, 'nickname', '');
    s.avatarUrl = this.getString(this.prefs, 'avatar', '');
    s.carId = this.getString(this.prefs, 'car', '');
    s.vin = this.getString(this.prefs, 'vin', '');
    s.plate = this.getString(this.prefs, 'plate', '');
    s.carName = this.getString(this.prefs, 'name', '');
    s.seriesName = this.getString(this.prefs, 'series', '');
    s.seriesCode = this.getString(this.prefs, 'series_code', '');
    s.netLinkCar = this.getInt(this.prefs, 'net_link_car', 1);
    s.featuresRaw = this.getString(this.prefs, 'features_json', '');
    s.isNev = this.getBool(this.prefs, 'nev', false);
    return s;
  }

  private getString(p: preferences.Preferences, key: string, def: string): string {
    const v = p.getSync(key, def);
    return typeof v === 'string' ? v as string : def;
  }

  private getBool(p: preferences.Preferences, key: string, def: boolean): boolean {
    const v = p.getSync(key, def);
    return typeof v === 'boolean' ? v as boolean : def;
  }

  private getInt(p: preferences.Preferences, key: string, def: number): number {
    const v = p.getSync(key, def);
    return typeof v === 'number' ? Math.trunc(v as number) : def;
  }
}
