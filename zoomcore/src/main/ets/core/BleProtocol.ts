/**
 * Digital-key BLE framing and on-car authentication/RKE state machine,
 * ported from the Android client (BleFrame.kt / DkAuthSession.kt).
 */

import { Rng, aesCbcDecrypt, aesCbcEncrypt, concatBytes as concatArray, sha256, toHex } from './Algorithms';

export function concatBytes(...parts: Uint8Array[]): Uint8Array {
  return concatArray(parts);
}

export const SOF: number = 0x5A;
export const DIRECTION_REQUEST: number = 0x10;
export const DIRECTION_RESPONSE: number = 0x00;
export const ENCRYPT_NO: number = 0x00;
export const ENCRYPT_YES: number = 0x08;

export const SUBPACKAGE_ALL: number = 0;
export const SUBPACKAGE_START: number = 1;
export const SUBPACKAGE_CENTER: number = 2;
export const SUBPACKAGE_END: number = 3;

export const MSG_AUTH: number = 1;
export const MSG_COMMAND: number = 2;
export const MSG_NOTIFICATION: number = 3;

export function intBytes(value: number, size: number): Uint8Array {
  const out = new Uint8Array(size);
  let v = value;
  for (let i = 0; i < size; i++) {
    out[size - 1 - i] = v & 0xFF;
    v = Math.floor(v / 256);
  }
  return out;
}

export function longBytes(value: number, size: number): Uint8Array {
  const out = new Uint8Array(size);
  let v = value;
  for (let i = 0; i < size; i++) {
    out[size - 1 - i] = v % 256;
    v = Math.floor(v / 256);
  }
  return out;
}

export function toInt(bytes: Uint8Array): number {
  let v = 0;
  for (let i = 0; i < bytes.length; i++) {
    v = (v * 256) + bytes[i];
  }
  return v;
}

/** Byte-swapped CRC16-CCITT variant; do not replace with standard XMODEM. */
export function crc16(data: Uint8Array): number {
  let crc = 0xFFFF;
  for (let i = 0; i < data.length; i++) {
    let x = (data[i] & 0xFF) ^ (((crc << 8) | (crc >>> 8)) & 0xFFFF);
    x = x ^ ((x & 0xFF) >>> 4);
    x = x ^ ((x << 12) & 0xFFFF);
    crc = x ^ (((x & 0xFF) << 5) & 0xFFFF);
    crc = crc & 0xFFFF;
  }
  return crc & 0xFFFF;
}

/** TLV: len<127 single byte, <=255 `81 LL`, longer `80` + value + `0000`. */
export function tlv(type: Uint8Array, value: Uint8Array): Uint8Array {
  const len = value.length;
  if (len < 127) {
    return concatBytes(type, new Uint8Array([len]), value);
  }
  if (len <= 255) {
    return concatBytes(type, new Uint8Array([0x81, len]), value);
  }
  return concatBytes(type, new Uint8Array([0x80]), value, new Uint8Array([0, 0]));
}

export function tlvHex(typeHex: string, value: Uint8Array): Uint8Array {
  return tlv(fromHex(typeHex), value);
}

export function status(code: number): Uint8Array {
  return tlv(fromHex('00'), intBytes(code, 1));
}

function fromHex(raw: string): Uint8Array {
  const clean = raw.replace(/\s/g, '');
  if (clean.length % 2 !== 0) {
    throw new Error('hex 长度必须是偶数: ' + raw);
  }
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) {
    const hi = parseInt(clean.substring(i * 2, i * 2 + 1), 16);
    const lo = parseInt(clean.substring(i * 2 + 1, i * 2 + 2), 16);
    out[i] = (hi << 4) | lo;
  }
  return out;
}

export function bytes(hex: string): Uint8Array {
  return fromHex(hex);
}

export function hex(data: Uint8Array): string {
  return toHex(data);
}

export class TlvPair {
  value: Uint8Array = new Uint8Array(0);
  rest: Uint8Array = new Uint8Array(0);
}

export function parseTlv(typeHex: string, data: Uint8Array): TlvPair {
  const type = fromHex(typeHex);
  if (data.length <= type.length) {
    throw new Error('TLV 太短');
  }
  for (let i = 0; i < type.length; i++) {
    if (data[i] !== type[i]) {
      throw new Error('TLV 类型不符，期望 ' + typeHex);
    }
  }
  const first = data[type.length] & 0xFF;
  let lenSize = 1;
  let len = 0;
  if (first === 0x81) {
    lenSize = 2;
    len = data[type.length + 1] & 0xFF;
  } else if (first === 0x80) {
    let i = type.length + 1;
    let count = 0;
    while (i + 1 < data.length && !(data[i] === 0 && data[i + 1] === 0)) {
      count++;
      i++;
    }
    const start = type.length + 1;
    const pair = new TlvPair();
    pair.value = data.slice(start, start + count);
    pair.rest = data.slice(Math.min(start + count + 2, data.length));
    return pair;
  } else if (first >= 0x80) {
    throw new Error('TLV 长度非法: ' + first);
  } else {
    len = first;
  }
  const start = type.length + lenSize;
  const end = start + len;
  if (end > data.length) {
    throw new Error('TLV 长度越界');
  }
  const pair = new TlvPair();
  pair.value = data.slice(start, end);
  pair.rest = data.slice(end);
  return pair;
}

/** ISO 7816 padding: 0x80 then zeros to a 16-byte boundary. */
export function padForAes(data: Uint8Array): Uint8Array {
  const withMark = concatBytes(data, new Uint8Array([0x80]));
  const pad = 16 - (withMark.length % 16);
  if (pad === 16) {
    return withMark;
  }
  return concatBytes(withMark, new Uint8Array(pad));
}

function headerBytes(bodySize: number, direction: number, encrypt: number, response: number,
  subpackage: number, fsn: number): Uint8Array {
  return concatBytes(
    new Uint8Array([SOF]),
    intBytes(bodySize + 2, 2),
    intBytes(direction | encrypt | response | subpackage, 1),
    intBytes(fsn, 1));
}

export function singleFrame(body: Uint8Array, direction: number, encrypt: number, subpackage: number,
  fsn: number): Uint8Array {
  const head = headerBytes(body.length, direction, encrypt, 0, subpackage, fsn);
  const crc = intBytes(crc16(concatBytes(head, body)), 2);
  return concatBytes(head, body, crc);
}

export function splitFrames(body: Uint8Array, direction: number, encrypt: number, mtuSize: number): Uint8Array[] {
  if (body.length + 5 + 2 <= mtuSize) {
    return [singleFrame(body, direction, encrypt, SUBPACKAGE_ALL, 0)];
  }
  const chunk = Math.max(1, mtuSize - 5 - 2);
  const count = Math.ceil(body.length / chunk);
  const out: Uint8Array[] = [];
  for (let i = 0; i < count; i++) {
    let flag = SUBPACKAGE_CENTER;
    if (i === 0) {
      flag = SUBPACKAGE_START;
    } else if (i === count - 1) {
      flag = SUBPACKAGE_END;
    }
    out.push(singleFrame(body.slice(i * chunk, Math.min((i + 1) * chunk, body.length)), direction, encrypt, flag, i));
  }
  return out;
}

export class BleHead {
  direction: number = 0;
  encrypt: number = 0;
  response: number = 0;
  subpackage: number = 0;
  fsn: number = 0;
  header: Uint8Array = new Uint8Array(0);
  body: Uint8Array = new Uint8Array(0);
  checkSum: Uint8Array = new Uint8Array(0);

  crcOk(): boolean {
    const calc = intBytes(crc16(concatBytes(this.header, this.body)), 2);
    if (calc.length !== this.checkSum.length) {
      return false;
    }
    for (let i = 0; i < calc.length; i++) {
      if (calc[i] !== this.checkSum[i]) {
        return false;
      }
    }
    return true;
  }
}

export function parseHead(data: Uint8Array): BleHead | null {
  if (data.length < 9 || data[0] !== SOF) {
    return null;
  }
  const declared = toInt(data.slice(1, 3));
  const flags = data[3] & 0xFF;
  const bodyEnd = declared - 2 + 5;
  if (bodyEnd > data.length || bodyEnd < 5) {
    return null;
  }
  const h = new BleHead();
  h.direction = flags & 0x10;
  h.encrypt = flags & 0x08;
  h.response = flags & 0x04;
  h.subpackage = flags & 0x03;
  h.fsn = data[4] & 0xFF;
  h.header = data.slice(0, 5);
  h.body = data.slice(5, bodyEnd);
  h.checkSum = data.slice(bodyEnd);
  return h;
}

/* ------------------------------------------------------------------------- */
/* Key material and events                                                   */
/* ------------------------------------------------------------------------- */

export class DkKeyMaterial {
  cardSeidHex: string = '';
  cardId: Uint8Array = new Uint8Array(0);
  cardInfo: Uint8Array = new Uint8Array(0);
  dKey: Uint8Array = new Uint8Array(0);

  valid(): boolean {
    return this.cardSeidHex.length > 0 && this.cardId.length === 16 &&
      this.cardInfo.length > 0 && this.dKey.length === 16;
  }
}

export const EVENT_AUTH_SUCCESS: number = 0;
export const EVENT_AUTH_FAIL: number = 1;
export const EVENT_RKE_RESULT: number = 2;

export class DkEvent {
  kind: number;
  reason: string = '';
  code: number = 0;

  constructor(kind: number, reason: string = '', code: number = 0) {
    this.kind = kind;
    this.reason = reason;
    this.code = code;
  }
}

export class DkReaction {
  writes: Uint8Array[] = [];
  events: DkEvent[] = [];
}

const STATE_UNDEFINED = 0;
const STATE_GPD_SENT = 2;
const STATE_AUTH_SENT = 3;
const STATE_SUCCESS = 4;

const STATUS_MESSAGE_ID = 2;
const STATUS_COMMAND_ID = 3;
const STATUS_TYPE = 6;
const STATUS_DATA = 7;
const STATUS_NO_SECURE_CHANNEL = 8;
const STATUS_CRC_ERROR = 19;
const STATUS_SUBPACKAGE_ERROR = 20;

const STATUS_OK_SW = '9000';
const RKE_REQUEST = '61';

export const RKE_OK: number = 1;
export const RKE_SECOC_ERROR: number = 104;
export const RKE_PARSE_ERROR: number = 106;
export const RKE_TIMEOUT: number = 107;

function tlvOf(type: string, value: Uint8Array): Uint8Array {
  return tlv(fromHex(type), value);
}

/** On-car initiated auth handshake + RKE send/receive state machine. */
export class DkAuthSession {
  private material: DkKeyMaterial;
  private rng: Rng;
  mtuSize: number = 20;

  private multi: Uint8Array[] = [];
  private state: number = STATE_UNDEFINED;
  private readerRnd: Uint8Array | null = null;
  private cardRnd: Uint8Array | null = null;
  private sessionKey: Uint8Array | null = null;
  private sessionIv: Uint8Array | null = null;
  private cardAtc: number = 0;
  private rkeCounter: number = 0;

  constructor(material: DkKeyMaterial, rng: Rng) {
    this.material = material;
    this.rng = rng;
  }

  get authed(): boolean {
    return this.state === STATE_SUCCESS;
  }

  reset(): void {
    this.state = STATE_UNDEFINED;
    this.cardAtc = 0;
    this.multi = [];
  }

  rkeWrites(code: number): Uint8Array[] {
    this.rkeCounter += 1;
    const payload = tlvOf(RKE_REQUEST, concatBytes(
      tlvOf('01', intBytes(this.rkeCounter, 4)),
      tlvOf('02', longBytes(code, 4))));
    const body = concatBytes(new Uint8Array([MSG_COMMAND, 3]), payload);
    return this.encryptedWrites(body);
  }

  onData(raw: Uint8Array): DkReaction {
    const reaction = new DkReaction();
    const head = parseHead(raw);
    if (head === null) {
      return reaction;
    }
    if (!head.crcOk()) {
      this.multi = [];
      reaction.writes = this.plainWrites(1, 1, status(STATUS_CRC_ERROR));
      return reaction;
    }
    if (head.subpackage === SUBPACKAGE_START || head.subpackage === SUBPACKAGE_CENTER) {
      if (head.subpackage > this.multi.length) {
        this.multi.push(head.body);
      } else {
        this.multi.splice(head.fsn, 0, head.body);
      }
      return reaction;
    }
    let body = head.body;
    if (head.subpackage === SUBPACKAGE_END) {
      if (head.fsn !== this.multi.length) {
        this.multi = [];
        reaction.writes = this.plainWrites(1, 1, status(STATUS_SUBPACKAGE_ERROR));
        return reaction;
      }
      this.multi.push(body);
      body = concatBytes(...this.multi);
      this.multi = [];
    }
    if (head.encrypt === ENCRYPT_YES) {
      if (this.state !== STATE_AUTH_SENT && this.state !== STATE_SUCCESS) {
        this.multi = [];
        reaction.writes = this.plainWrites(1, 1, status(STATUS_NO_SECURE_CHANNEL));
        return reaction;
      }
      try {
        body = this.decrypt(body);
      } catch (e) {
        return reaction;
      }
    }
    if (body.length < 2) {
      return reaction;
    }
    const messageId = body[0] & 0xFF;
    const commandId = body[1] & 0xFF;
    const payload = body.slice(2);
    switch (messageId) {
      case MSG_AUTH:
        return this.handleAuth(head.direction, messageId, commandId, payload);
      case MSG_COMMAND:
        return this.handleCommand(head.direction, payload);
      case MSG_NOTIFICATION:
        return this.handleNotification(messageId, commandId, payload);
      default:
        reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_MESSAGE_ID));
        return reaction;
    }
  }

  private handleAuth(direction: number, messageId: number, commandId: number, payload: Uint8Array): DkReaction {
    const reaction = new DkReaction();
    if (direction === DIRECTION_RESPONSE) {
      return reaction;
    }
    if (commandId !== 1) {
      reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_COMMAND_ID));
      return reaction;
    }
    if (payload.length < 2 || (payload[0] & 0xFF) !== 1) {
      reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_TYPE));
      return reaction;
    }
    const len = payload[1] & 0xFF;
    if (payload.length < len + 2) {
      reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_DATA));
      return reaction;
    }
    const apdu = payload.slice(2, len + 2);
    if (this.state === STATE_UNDEFINED) {
      try {
        const reply = this.gpdReply(apdu);
        this.state = STATE_GPD_SENT;
        reaction.writes = this.plainWrites(messageId, commandId, reply);
      } catch (e) {
        this.state = STATE_UNDEFINED;
        reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_DATA));
        reaction.events = [new DkEvent(EVENT_AUTH_FAIL, '钥匙鉴权失败（GPD）')];
      }
      return reaction;
    }
    if (this.state === STATE_GPD_SENT) {
      try {
        const reply = this.authReply(apdu);
        this.state = STATE_AUTH_SENT;
        reaction.writes = this.plainWrites(messageId, commandId, reply);
      } catch (e) {
        this.state = STATE_UNDEFINED;
        reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_DATA));
        reaction.events = [new DkEvent(EVENT_AUTH_FAIL, '钥匙鉴权失败（AUTH）')];
      }
      return reaction;
    }
    return reaction;
  }

  private gpdReply(apdu: Uint8Array): Uint8Array {
    const value = this.apduValue(apdu, fromHex('80CA0000'));
    const readerId = parseTlv('9F1E', value);
    const rndPair = parseTlv('9F37', readerId.rest);
    const rnd = rndPair.value;
    const keyParam = parseTlv('9F0C', rndPair.rest).value;
    this.readerRnd = rnd;

    const myRnd = this.rng(8);
    this.cardRnd = myRnd;

    const derived = aesCbcEncrypt(
      this.material.dKey, keyParam,
      padForAes(concatBytes(rnd, myRnd, keyParam)));
    const key = derived.slice(Math.max(0, derived.length - 16));
    this.sessionKey = key;
    this.sessionIv = concatBytes(rnd, myRnd);

    this.cardAtc += 1;
    const encrypted = aesCbcEncrypt(
      key, this.sessionIv,
      padForAes(concatBytes(
        tlvOf('9F36', intBytes(this.cardAtc, 4)),
        tlvOf('9F37', rnd))));
    const gpd = tlvOf('77', concatBytes(
      tlvOf('5A', fromHex(this.material.cardSeidHex)),
      tlvOf('9F3B', this.material.cardId),
      tlvOf('9F3E', myRnd),
      tlvOf('9F05', this.material.cardInfo),
      tlvOf('73', encrypted)));
    return this.responsePayload(concatBytes(gpd, fromHex(STATUS_OK_SW)));
  }

  private authReply(apdu: Uint8Array): Uint8Array {
    const value = this.apduValue(apdu, fromHex('80800000'));
    const key = this.sessionKey;
    const iv = this.sessionIv;
    const rnd = this.readerRnd;
    if (key === null || iv === null || rnd === null) {
      throw new Error('会话密钥缺失');
    }
    const cardAuth = parseTlv('77', value).value;
    const plain = aesCbcDecrypt(key, iv, cardAuth);
    const atcPair = parseTlv('9F36', plain);
    const atcExpected = intBytes(this.cardAtc, 4);
    if (!bytesEqual(atcPair.value, atcExpected)) {
      throw new Error('ATC 不符');
    }
    const echoPair = parseTlv('9F3E', atcPair.rest);
    if (this.cardRnd === null || !bytesEqual(echoPair.value, this.cardRnd)) {
      throw new Error('cardRnd 不符');
    }
    const digest = sha256(tlvOf('9F37', rnd));
    const encrypted = aesCbcEncrypt(key, iv, padForAes(digest));
    return this.responsePayload(concatBytes(tlvOf('77', encrypted), fromHex(STATUS_OK_SW)));
  }

  private apduValue(apdu: Uint8Array, type: Uint8Array): Uint8Array {
    if (apdu.length <= type.length) {
      throw new Error('APDU 太短');
    }
    for (let i = 0; i < type.length; i++) {
      if (apdu[i] !== type[i]) {
        throw new Error('APDU 类型不符');
      }
    }
    const lc = apdu[type.length] & 0xFF;
    const start = type.length + 1;
    if (start + lc > apdu.length) {
      throw new Error('APDU 长度越界');
    }
    return apdu.slice(start, start + lc);
  }

  private responsePayload(data: Uint8Array): Uint8Array {
    return concatBytes(status(0), tlvOf('01', data));
  }

  private handleNotification(messageId: number, commandId: number, payload: Uint8Array): DkReaction {
    const reaction = new DkReaction();
    if (payload.length === 0) {
      return reaction;
    }
    const typeHex = (payload[0] & 0xFF).toString(16).toUpperCase();
    const typeNorm = typeHex.length === 1 ? '0' + typeHex : typeHex;
    if (commandId === 3) {
      reaction.writes = this.encryptedWrites(this.bodyOf(3, 3, status(0)));
      return reaction;
    }
    if (commandId !== 2) {
      reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_COMMAND_ID));
      return reaction;
    }
    if (typeNorm !== '02') {
      return reaction;
    }
    try {
      const value = parseTlv('02', payload).value;
      if ((value[0] & 0xFF) !== 0) {
        this.state = STATE_UNDEFINED;
        const reasonCode = value.length > 1 ? (value[1] & 0xFF) : 0;
        let reason = '安全通道建立失败';
        if (reasonCode === 4) {
          reason = '钥匙已过期';
        } else if (reasonCode === 7) {
          reason = '钥匙已被加入黑名单';
        }
        reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_NO_SECURE_CHANNEL));
        reaction.events = [new DkEvent(EVENT_AUTH_FAIL, reason)];
      } else {
        this.state = STATE_SUCCESS;
        reaction.writes = this.encryptedWrites(this.bodyOf(messageId, commandId, status(0)));
        reaction.events = [new DkEvent(EVENT_AUTH_SUCCESS)];
      }
    } catch (e) {
      reaction.writes = this.plainWrites(messageId, commandId, status(STATUS_DATA));
      reaction.events = [new DkEvent(EVENT_AUTH_FAIL, '安全通道数据解析失败')];
    }
    return reaction;
  }

  private handleCommand(direction: number, payload: Uint8Array): DkReaction {
    const reaction = new DkReaction();
    if (direction !== DIRECTION_RESPONSE) {
      return reaction;
    }
    if (payload.length < 4 || (payload[3] & 0xFF) !== 1) {
      return reaction;
    }
    try {
      const afterStatus = parseTlv('00', payload).rest;
      const data = parseTlv('01', afterStatus).value;
      if (data.length === 0 || data[0] !== 0x71) {
        return reaction;
      }
      const rkeInner = parseTlv('71', data).value;
      const afterCounter = parseTlv('01', rkeInner).rest;
      const afterCode = parseTlv('02', afterCounter).rest;
      const feedback = parseTlv('03', afterCode).value;
      let code = 0;
      if ((feedback[0] & 0xFF) !== 6) {
        code = feedback.length > 3 ? (feedback[3] & 0xFF) : 0;
      } else {
        const secocErr = feedback.length > 6 ? (feedback[6] & 0xFF) : 0;
        if (secocErr !== 0) {
          code = RKE_SECOC_ERROR;
        } else {
          return reaction;
        }
      }
      reaction.events = [new DkEvent(EVENT_RKE_RESULT, '', code)];
    } catch (e) {
      reaction.events = [new DkEvent(EVENT_RKE_RESULT, '', RKE_PARSE_ERROR)];
    }
    return reaction;
  }

  private bodyOf(messageId: number, commandId: number, payload: Uint8Array): Uint8Array {
    return concatBytes(new Uint8Array([messageId, commandId]), payload);
  }

  private plainWrites(messageId: number, commandId: number, payload: Uint8Array): Uint8Array[] {
    return splitFrames(this.bodyOf(messageId, commandId, payload), DIRECTION_RESPONSE, ENCRYPT_NO, this.mtuSize);
  }

  private encryptedWrites(body: Uint8Array): Uint8Array[] {
    const key = this.sessionKey;
    const iv = this.sessionIv;
    if (key === null || iv === null) {
      return [];
    }
    const direction = (body[0] & 0xFF) === MSG_COMMAND ? DIRECTION_REQUEST : DIRECTION_RESPONSE;
    const cipher = aesCbcEncrypt(key, iv, padForAes(body));
    return splitFrames(cipher, direction, ENCRYPT_YES, this.mtuSize);
  }

  private decrypt(data: Uint8Array): Uint8Array {
    const key = this.sessionKey;
    const iv = this.sessionIv;
    if (key === null || iv === null) {
      throw new Error('安全通道未建立');
    }
    return aesCbcDecrypt(key, iv, data);
  }
}

export function bytesEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) {
    return false;
  }
  for (let i = 0; i < a.length; i++) {
    if (a[i] !== b[i]) {
      return false;
    }
  }
  return true;
}

/* RKE control codes (32-bit), independent from cloud cmd strings. */
export const RKE_CODES: Map<string, number> = new Map<string, number>([
  ['unlockCar', 16908544],
  ['lockCar', 16908800],
  ['openTrunk', 16843008],
  ['closeTrunk', 16843264],
  ['downWindow', 16974848],
  ['raiseWindow', 16974592],
  ['searchCar', 17039616],
  ['openTail', 17236224],
  ['closeTail', 17236480],
  ['startEngine', 17105152],
  ['stopEngine', 17105408]
]);

export function rkeCodeOf(ble: string): number {
  const v = RKE_CODES.get(ble);
  return v === undefined ? 0 : v;
}
