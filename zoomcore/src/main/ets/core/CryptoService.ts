/**
 * Crypto glue: secure randomness via @ohos.security.cryptoFramework and the
 * protocol crypto from Algorithms.ts (pure synchronous implementations).
 */

import { cryptoFramework } from '@kit.CryptoArchitectureKit';
import {
  RsaPrivateKey, RsaPublicKey, base64ToBytes, bytesToBase64, concatBytes, md5, oaepEncryptSha256,
  parsePkcs8RsaPrivateKey, parseSpkiRsaPublicKey, pkcs1Decrypt, pkcs1Encrypt, pkcs1SignDigest,
  utf8Encode
} from './Algorithms';
import { SessionStore } from './SessionStore';

export class DkKeyPairData {
  privateKeyB64: string = '';
  publicKeyB64: string = '';
  fingerprint: string = '';

  get valid(): boolean {
    return this.privateKeyB64.length > 0 && this.publicKeyB64.length > 0;
  }
}

/** Secure random bytes with a Math.random fallback (never used for auth keys). */
export function secureRandom(len: number): Uint8Array {
  try {
    const random = cryptoFramework.createRandom();
    const blob = random.generateRandomSync(len);
    if (blob.data.length === len) {
      return blob.data;
    }
  } catch (e) {
    // fall through
  }
  const out = new Uint8Array(len);
  for (let i = 0; i < len; i++) {
    out[i] = Math.floor(Math.random() * 256);
  }
  return out;
}

export function fingerprintOfPublicKey(spkiDer: Uint8Array): string {
  const digest = md5(spkiDer);
  let s = '';
  for (let i = 0; i < digest.length; i++) {
    const h = digest[i].toString(16);
    s += h.length === 1 ? '0' + h : h;
  }
  return s.substring(8, 24);
}

/** Generate an RSA-2048 key pair, returned as PKCS#8 / SPKI DER in base64. */
export function generateRsaKeyPair(): DkKeyPairData | null {
  try {
    const generator = cryptoFramework.createAsyKeyGenerator('RSA2048');
    const pair = generator.generateKeyPairSync();
    const priv = pair.priKey.getEncoded();
    const pub = pair.pubKey.getEncoded();
    const data = new DkKeyPairData();
    data.privateKeyB64 = bytesToBase64(priv.data);
    data.publicKeyB64 = bytesToBase64(pub.data);
    data.fingerprint = fingerprintOfPublicKey(pub.data);
    return data.valid ? data : null;
  } catch (e) {
    return null;
  }
}

/** Reuse the persisted key pair or create and persist a new one. */
export function ensureDkKeyPair(store: SessionStore): DkKeyPairData | null {
  let priv = store.dkPrivateKeyB64();
  let pub = store.dkPublicKeyB64();
  if (priv.length > 0 && pub.length > 0) {
    const existing = new DkKeyPairData();
    existing.privateKeyB64 = priv;
    existing.publicKeyB64 = pub;
    try {
      existing.fingerprint = fingerprintOfPublicKey(base64ToBytes(pub));
    } catch (e) {
      existing.fingerprint = '';
    }
    if (existing.fingerprint.length > 0) {
      return existing;
    }
  }
  const created = generateRsaKeyPair();
  if (created === null) {
    return null;
  }
  store.saveDkKeyPair(created.privateKeyB64, created.publicKeyB64);
  return created;
}

function parseServerPublicKey(pemOrBase64: string): RsaPublicKey {
  const clean = pemOrBase64
    .replace(new RegExp('\r', 'g'), '')
    .replace(new RegExp('\n', 'g'), '')
    .replace('-----BEGIN PUBLIC KEY-----', '')
    .replace('-----END PUBLIC KEY-----', '')
    .replace(new RegExp(' ', 'g'), '')
    .trim();
  return parseSpkiRsaPublicKey(base64ToBytes(clean));
}

/** `RSA/ECB/OAEPWithSHA256AndMGF1Padding` equivalent, no label. */
export function oaepEncryptBase64(plain: string, serverPublicKey: string): string {
  const key = parseServerPublicKey(serverPublicKey);
  const cipher = oaepEncryptSha256(utf8Encode(plain), key, secureRandom);
  return bytesToBase64(cipher);
}

/** `RSA/None/PKCS1Padding` with 2048-bit chunking. */
export function pkcs1EncryptBase64(plain: string, serverPublicKey: string): string {
  const key = parseServerPublicKey(serverPublicKey);
  const input = utf8Encode(plain);
  const block = key.size - 11;
  if (block <= 0) {
    throw new Error('服务端公钥无效');
  }
  const chunks: Uint8Array[] = [];
  let offset = 0;
  while (offset < input.length) {
    const len = Math.min(block, input.length - offset);
    chunks.push(pkcs1Encrypt(input.slice(offset, offset + len), key, secureRandom));
    offset += len;
  }
  return bytesToBase64(concatBytes(chunks));
}

/** Raw digest RSA signature (Android `NONEwithRSA`), base64. */
export function signRawDigestBase64(digest: Uint8Array, privateKeyB64: string): string {
  const priv = parsePkcs8RsaPrivateKey(base64ToBytes(privateKeyB64));
  return bytesToBase64(pkcs1SignDigest(digest, priv));
}

/** Decrypt hex-encoded RSA/PKCS1 ciphertext in 256-byte chunks. */
export function decryptPkcs1Hex(hexText: string, privateKeyB64: string): Uint8Array | null {
  if (hexText.length === 0 || privateKeyB64.length === 0) {
    return null;
  }
  try {
    const priv = parsePkcs8RsaPrivateKey(base64ToBytes(privateKeyB64));
    const input = hexToBytes(hexText);
    const chunks: Uint8Array[] = [];
    let offset = 0;
    while (offset < input.length) {
      const len = Math.min(256, input.length - offset);
      chunks.push(pkcs1Decrypt(input.slice(offset, offset + len), priv));
      offset += len;
    }
    return concatBytes(chunks);
  } catch (e) {
    return null;
  }
}

function hexToBytes(raw: string): Uint8Array {
  const clean = raw.trim();
  const out = new Uint8Array(Math.floor(clean.length / 2));
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.substring(i * 2, i * 2 + 2), 16);
  }
  return out;
}
