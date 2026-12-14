/**
 * Minimal JSON helpers with the same "deep lookup" semantics as the
 * original Android client (core/network/json/IovJson.kt).
 */

export type JsonObject = Record<string, Object>;

export function parseJson(text: string): JsonObject | null {
  if (text.length === 0) {
    return null;
  }
  try {
    const v: Object = JSON.parse(text) as Object;
    if (v === null || typeof v !== 'object' || Array.isArray(v)) {
      return null;
    }
    return v as JsonObject;
  } catch (e) {
    return null;
  }
}

export function asObject(v: Object | null | undefined): JsonObject | null {
  if (v === null || v === undefined) {
    return null;
  }
  if (typeof v === 'object' && !Array.isArray(v)) {
    return v as JsonObject;
  }
  return null;
}

export function asArray(v: Object | null | undefined): Object[] {
  if (v !== null && v !== undefined && Array.isArray(v)) {
    return v as Object[];
  }
  return [];
}

function primitiveText(v: Object | null | undefined): string {
  if (v === null || v === undefined) {
    return '';
  }
  const t = typeof v;
  if (t === 'string') {
    return v as string;
  }
  if (t === 'number') {
    return (v as number).toString();
  }
  if (t === 'boolean') {
    return (v as boolean) ? 'true' : 'false';
  }
  return '';
}

/** Kotlin `str(vararg)`: first existing key, primitive content or JSON text. */
export function str(obj: JsonObject, keys: string[]): string {
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    if (!(k in obj)) {
      continue;
    }
    const v: Object = obj[k];
    if (v === null || v === undefined) {
      continue;
    }
    if (typeof v === 'object') {
      return JSON.stringify(v);
    }
    return primitiveText(v);
  }
  return '';
}

export function obj(objIn: JsonObject, key: string): JsonObject | null {
  if (!(key in objIn)) {
    return null;
  }
  return asObject(objIn[key]);
}

export function intVal(raw: string, def: number): number {
  if (raw.length === 0) {
    return def;
  }
  if (raw === 'true') {
    return 1;
  }
  if (raw === 'false') {
    return 0;
  }
  const n = Number(raw);
  if (!isNaN(n) && isFinite(n)) {
    return Math.trunc(n);
  }
  return def;
}

export function int(objIn: JsonObject, key: string, def: number = 0): number {
  if (!(key in objIn)) {
    return def;
  }
  return intVal(primitiveText(objIn[key]), def);
}

export function bool(objIn: JsonObject, key: string): boolean {
  const p = primitiveText(objIn[key]);
  return p === 'true' || p === '1';
}

/** Recursive search over nested objects, preserving key priority order. */
export function deepStr(objIn: JsonObject, keys: string[]): string {
  for (let i = 0; i < keys.length; i++) {
    const direct = str(objIn, [keys[i]]);
    if (direct.length > 0) {
      return direct;
    }
  }
  const vals = Object.values(objIn);
  for (let i = 0; i < vals.length; i++) {
    const nested = asObject(vals[i]);
    if (nested !== null) {
      const found = deepStr(nested, keys);
      if (found.length > 0) {
        return found;
      }
    }
  }
  return '';
}

export function deepInt(objIn: JsonObject, keys: string[], def: number = 0): number {
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    if (k in objIn) {
      const raw = primitiveText(objIn[k]);
      if (raw.length > 0) {
        const n = intVal(raw, Number.MIN_SAFE_INTEGER);
        if (n !== Number.MIN_SAFE_INTEGER) {
          return n;
        }
      }
    }
  }
  const vals = Object.values(objIn);
  for (let i = 0; i < vals.length; i++) {
    const nested = asObject(vals[i]);
    if (nested !== null) {
      const found = deepInt(nested, keys, Number.MIN_SAFE_INTEGER);
      if (found !== Number.MIN_SAFE_INTEGER) {
        return found;
      }
    }
  }
  return def;
}

export function deepDouble(objIn: JsonObject, keys: string[], def: number = 0): number {
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    if (k in objIn) {
      const raw = primitiveText(objIn[k]);
      const n = Number(raw);
      if (raw.length > 0 && !isNaN(n) && isFinite(n)) {
        return n;
      }
    }
  }
  const vals = Object.values(objIn);
  for (let i = 0; i < vals.length; i++) {
    const nested = asObject(vals[i]);
    if (nested !== null) {
      const found = deepDouble(nested, keys, NaN);
      if (!isNaN(found)) {
        return found;
      }
    }
  }
  return def;
}

export function deepBool(objIn: JsonObject, keys: string[]): boolean {
  const raw = deepStr(objIn, keys);
  return raw === 'true' || raw === '1';
}

/** `strAny` in Kotlin: key, or first non-empty nested field among address/addr/name/value/text. */
export function strAny(objIn: JsonObject, keys: string[]): string {
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    const s = str(objIn, [k]);
    if (s.length > 0) {
      return s;
    }
    const nested = obj(objIn, k);
    if (nested !== null) {
      const v = str(nested, ['address', 'addr', 'name', 'value', 'text']);
      if (v.length > 0) {
        return v;
      }
    }
  }
  return '';
}

export function hasAnyKey(objIn: JsonObject, keys: string[]): boolean {
  for (let i = 0; i < keys.length; i++) {
    if (keys[i] in objIn) {
      return true;
    }
  }
  return false;
}

/** Unwraps root.data (object, or a JSON string containing an object). */
export function unwrapData(root: JsonObject): JsonObject {
  if (!('data' in root)) {
    return root;
  }
  const data: Object = root['data'];
  const o = asObject(data);
  if (o !== null) {
    return o;
  }
  const text = primitiveText(data).trim();
  if (text.startsWith('{')) {
    const parsed = parseJson(text);
    if (parsed !== null) {
      return parsed;
    }
  }
  return root;
}

/** Unwraps data and flattens common carCondition wrappers. */
export function unwrapDeep(root: JsonObject): JsonObject {
  let cur = unwrapData(root);
  const wrappers = ['carCondition', 'carData', 'condition', 'detail', 'carInfo'];
  for (let i = 0; i < wrappers.length; i++) {
    const nested = obj(cur, wrappers[i]);
    if (nested !== null) {
      const merged: JsonObject = {};
      const curKeys = Object.keys(cur);
      for (let k = 0; k < curKeys.length; k++) {
        merged[curKeys[k]] = cur[curKeys[k]];
      }
      const nKeys = Object.keys(nested);
      for (let k = 0; k < nKeys.length; k++) {
        merged[nKeys[k]] = nested[nKeys[k]];
      }
      cur = merged;
    }
  }
  return cur;
}

function namedList(objIn: JsonObject): JsonObject[] | null {
  const keys = ['list', 'records', 'rows', 'items'];
  for (let i = 0; i < keys.length; i++) {
    if (!(keys[i] in objIn)) {
      continue;
    }
    const arr = asArray(objIn[keys[i]]);
    const out: JsonObject[] = [];
    for (let j = 0; j < arr.length; j++) {
      const o = asObject(arr[j]);
      if (o !== null) {
        out.push(o);
      }
    }
    return out;
  }
  return null;
}

/** `dataList()` in Kotlin: root.data as array / named list / single object / JSON string. */
export function dataList(root: JsonObject): JsonObject[] {
  if (!('data' in root)) {
    return [];
  }
  const data: Object = root['data'];
  if (Array.isArray(data)) {
    const arr = data as Object[];
    const out: JsonObject[] = [];
    for (let i = 0; i < arr.length; i++) {
      const o = asObject(arr[i]);
      if (o !== null) {
        out.push(o);
      }
    }
    return out;
  }
  const o = asObject(data);
  if (o !== null) {
    const list = namedList(o);
    return list !== null ? list : [o];
  }
  const text = primitiveText(data).trim();
  if (text.startsWith('[')) {
    try {
      const arr = JSON.parse(text) as Object[];
      const out: JsonObject[] = [];
      for (let i = 0; i < arr.length; i++) {
        const item = asObject(arr[i]);
        if (item !== null) {
          out.push(item);
        }
      }
      return out;
    } catch (e) {
      return [];
    }
  }
  if (text.startsWith('{')) {
    const parsed = parseJson(text);
    return parsed !== null ? [parsed] : [];
  }
  return [];
}

export function objs(objIn: JsonObject, key: string): JsonObject[] {
  if (!(key in objIn)) {
    return [];
  }
  const v: Object = objIn[key];
  const single = asObject(v);
  if (single !== null) {
    return [single];
  }
  const arr = asArray(v);
  const out: JsonObject[] = [];
  for (let i = 0; i < arr.length; i++) {
    const o = asObject(arr[i]);
    if (o !== null) {
      out.push(o);
    }
  }
  return out;
}

export function dataText(root: JsonObject): string {
  if (!('data' in root)) {
    return '';
  }
  const data: Object = root['data'];
  const o = asObject(data);
  if (o !== null) {
    return str(o, ['publicKeyId', 'id', 'publicKey']);
  }
  return primitiveText(data);
}

export function isOk(root: JsonObject): boolean {
  const code = str(root, ['code', 'status_code', 'resultCode']);
  const success = primitiveText(root['success']);
  return code === '0' || success === 'true' || success === 'True';
}

export function isCommunityOk(root: JsonObject): boolean {
  const code = str(root, ['code', 'status_code', 'resultCode']);
  const success = primitiveText(root['ok']);
  const success2 = primitiveText(root['success']);
  return code === '200' || success === 'true' || success === 'True' ||
    success2 === 'true' || success2 === 'True';
}

export function errorMessage(root: JsonObject): string {
  const msg = str(root, ['msg', 'message', 'errorMsg']);
  return msg.length > 0 ? msg : '请求失败';
}

/** Parses "HH:mm" out of any time-ish string; empty when not found. */
export function hmOf(raw: string): string {
  const s = raw.trim();
  if (s.length === 0) {
    return '';
  }
  const m = /(\d{1,2}):(\d{2})/.exec(s);
  if (m !== null) {
    const h = m[1].length === 1 ? '0' + m[1] : m[1];
    return h + ':' + m[2];
  }
  return '';
}

export function nowHms(): string {
  const d = new Date();
  const hh = d.getHours() < 10 ? '0' + d.getHours().toString() : d.getHours().toString();
  const mm = d.getMinutes() < 10 ? '0' + d.getMinutes().toString() : d.getMinutes().toString();
  const ss = d.getSeconds() < 10 ? '0' + d.getSeconds().toString() : d.getSeconds().toString();
  return hh + ':' + mm + ':' + ss;
}

export function escapeJson(raw: string): string {
  let out = '';
  for (let i = 0; i < raw.length; i++) {
    const c = raw.charAt(i);
    switch (c) {
      case '\\':
        out += '\\\\';
        break;
      case '"':
        out += '\\"';
        break;
      case '\n':
        out += '\\n';
        break;
      case '\r':
        out += '\\r';
        break;
      case '\t':
        out += '\\t';
        break;
      default:
        out += c;
        break;
    }
  }
  return out;
}

/** Compact JSON matching Kotlin's DkCrypto.compactJson (Gson-style escaping). */
export function compactJson(params: Map<string, string>): string {
  const keys: string[] = [];
  params.forEach((v: string, k: string) => {
    keys.push(k);
  });
  keys.sort();
  let out = '{';
  for (let i = 0; i < keys.length; i++) {
    if (i > 0) {
      out += ',';
    }
    out += '"' + gsonEscape(keys[i]) + '":"' + gsonEscape(params.get(keys[i]) ?? '') + '"';
  }
  return out + '}';
}

function gsonEscape(raw: string): string {
  let out = '';
  for (let i = 0; i < raw.length; i++) {
    const c = raw.charAt(i);
    switch (c) {
      case '\\':
        out += '\\\\';
        break;
      case '"':
        out += '\\"';
        break;
      case '\n':
        out += '\\n';
        break;
      case '\r':
        out += '\\r';
        break;
      case '\t':
        out += '\\t';
        break;
      case '<':
        out += '\\u003c';
        break;
      case '>':
        out += '\\u003e';
        break;
      case '&':
        out += '\\u0026';
        break;
      case '=':
        out += '\\u003d';
        break;
      case '\'':
        out += '\\u0027';
        break;
      default:
        out += c;
        break;
    }
  }
  return out;
}

export function encodeForm(params: Map<string, string>): string {
  let out = '';
  let first = true;
  params.forEach((v: string, k: string) => {
    if (!first) {
      out += '&';
    }
    first = false;
    out += encodeURIComponent(k) + '=' + encodeURIComponent(v);
  });
  return out;
}

export function encodeQuery(params: Map<string, string>): string {
  return encodeForm(params);
}
