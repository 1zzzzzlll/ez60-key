/**
 * Self-contained crypto primitives used by the EZ-60 protocol ports.
 *
 * Everything here is synchronous and dependency free so the BLE digital-key
 * state machine can run frame by frame. Algorithms are verified against
 * NIST/OpenSSL test vectors in `tools/crypto-selftest.mjs`.
 */

export function concatBytes(parts: Uint8Array[]): Uint8Array {
  let total = 0;
  for (let i = 0; i < parts.length; i++) {
    total += parts[i].length;
  }
  const out = new Uint8Array(total);
  let off = 0;
  for (let i = 0; i < parts.length; i++) {
    out.set(parts[i], off);
    off += parts[i].length;
  }
  return out;
}

export function utf8Encode(text: string): Uint8Array {
  const out: number[] = [];
  for (let i = 0; i < text.length; i++) {
    let c = text.charCodeAt(i);
    if (c < 0x80) {
      out.push(c);
    } else if (c < 0x800) {
      out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f));
    } else if (c >= 0xd800 && c <= 0xdbff && i + 1 < text.length) {
      const c2 = text.charCodeAt(i + 1);
      const cp = 0x10000 + ((c - 0xd800) << 10) + (c2 - 0xdc00);
      out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 0x3f), 0x80 | ((cp >> 6) & 0x3f), 0x80 | (cp & 0x3f));
      i++;
    } else {
      out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
    }
  }
  return new Uint8Array(out);
}

export function toHex(bytes: Uint8Array): string {
  let s = '';
  for (let i = 0; i < bytes.length; i++) {
    const h = bytes[i].toString(16);
    s += h.length === 1 ? '0' + h : h;
  }
  return s;
}

export function fromHex(hex: string): Uint8Array {
  const clean = hex.replace(new RegExp('\\s', 'g'), '');
  if (clean.length % 2 !== 0) {
    throw new Error('hex length must be even');
  }
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.substring(i * 2, i * 2 + 2), 16);
  }
  return out;
}

/** Random bytes are injected so the pure algorithms stay testable. */
export type Rng = (length: number) => Uint8Array;

export function intBytes(value: number, size: number): Uint8Array {
  const out = new Uint8Array(size);
  let v = value >>> 0;
  for (let i = 0; i < size; i++) {
    out[size - 1 - i] = (v >>> (i * 8)) & 0xff;
  }
  if (size < 4) {
    const masked = new Uint8Array(size);
    for (let i = 0; i < size; i++) {
      masked[i] = out[size - 1 - i];
    }
    // keep big-endian order explicitly
    for (let i = 0; i < size; i++) {
      out[i] = (value >>> ((size - 1 - i) * 8)) & 0xff;
    }
  }
  return out;
}

export function longBytes(value: bigint, size: number): Uint8Array {
  const out = new Uint8Array(size);
  let v = value;
  for (let i = size - 1; i >= 0; i--) {
    out[i] = Number(v & 0xffn);
    v >>= 8n;
  }
  return out;
}

// ---------------------------------------------------------------------------
// MD5
// ---------------------------------------------------------------------------

const MD5_S: number[] = [
  7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
  5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
  4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
  6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21
];

const MD5_K: number[] = [
  0xd76aa478, 0xe8c7b756, 0x242070db, 0xc1bdceee, 0xf57c0faf, 0x4787c62a, 0xa8304613, 0xfd469501,
  0x698098d8, 0x8b44f7af, 0xffff5bb1, 0x895cd7be, 0x6b901122, 0xfd987193, 0xa679438e, 0x49b40821,
  0xf61e2562, 0xc040b340, 0x265e5a51, 0xe9b6c7aa, 0xd62f105d, 0x02441453, 0xd8a1e681, 0xe7d3fbc8,
  0x21e1cde6, 0xc33707d6, 0xf4d50d87, 0x455a14ed, 0xa9e3e905, 0xfcefa3f8, 0x676f02d9, 0x8d2a4c8a,
  0xfffa3942, 0x8771f681, 0x6d9d6122, 0xfde5380c, 0xa4beea44, 0x4bdecfa9, 0xf6bb4b60, 0xbebfbc70,
  0x289b7ec6, 0xeaa127fa, 0xd4ef3085, 0x04881d05, 0xd9d4d039, 0xe6db99e5, 0x1fa27cf8, 0xc4ac5665,
  0xf4292244, 0x432aff97, 0xab9423a7, 0xfc93a039, 0x655b59c3, 0x8f0ccc92, 0xffeff47d, 0x85845dd1,
  0x6fa87e4f, 0xfe2ce6e0, 0xa3014314, 0x4e0811a1, 0xf7537e82, 0xbd3af235, 0x2ad7d2bb, 0xeb86d391
];

function md5Rotl(x: number, c: number): number {
  return (x << c) | (x >>> (32 - c));
}

export function md5(data: Uint8Array): Uint8Array {
  const msgLen = data.length;
  const padLen = ((msgLen + 8) >> 6) * 64 + 64;
  const buf = new Uint8Array(padLen);
  buf.set(data);
  buf[msgLen] = 0x80;
  const bitLen = BigInt(msgLen) * 8n;
  for (let i = 0; i < 8; i++) {
    buf[padLen - 8 + i] = Number((bitLen >> BigInt(8 * i)) & 0xffn);
  }
  let a0 = 0x67452301;
  let b0 = 0xefcdab89;
  let c0 = 0x98badcfe;
  let d0 = 0x10325476;
  const m = new Int32Array(16);
  for (let off = 0; off < padLen; off += 64) {
    for (let i = 0; i < 16; i++) {
      m[i] = buf[off + i * 4] | (buf[off + i * 4 + 1] << 8) |
        (buf[off + i * 4 + 2] << 16) | (buf[off + i * 4 + 3] << 24);
    }
    let a = a0;
    let b = b0;
    let c = c0;
    let d = d0;
    for (let i = 0; i < 64; i++) {
      let f = 0;
      let g = 0;
      if (i < 16) {
        f = (b & c) | (~b & d);
        g = i;
      } else if (i < 32) {
        f = (d & b) | (~d & c);
        g = (5 * i + 1) % 16;
      } else if (i < 48) {
        f = b ^ c ^ d;
        g = (3 * i + 5) % 16;
      } else {
        f = c ^ (b | ~d);
        g = (7 * i) % 16;
      }
      const tmp = d;
      d = c;
      c = b;
      const sum = (a + f + MD5_K[i] + m[g]) | 0;
      b = (b + md5Rotl(sum, MD5_S[i])) | 0;
      a = tmp;
    }
    a0 = (a0 + a) | 0;
    b0 = (b0 + b) | 0;
    c0 = (c0 + c) | 0;
    d0 = (d0 + d) | 0;
  }
  const out = new Uint8Array(16);
  const words = [a0, b0, c0, d0];
  for (let i = 0; i < 4; i++) {
    out[i * 4] = words[i] & 0xff;
    out[i * 4 + 1] = (words[i] >>> 8) & 0xff;
    out[i * 4 + 2] = (words[i] >>> 16) & 0xff;
    out[i * 4 + 3] = (words[i] >>> 24) & 0xff;
  }
  return out;
}

export function md5Hex(text: string): string {
  return toHex(md5(utf8Encode(text)));
}

// ---------------------------------------------------------------------------
// SHA-256
// ---------------------------------------------------------------------------

const SHA256_K: number[] = [
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
];

function rotr(x: number, n: number): number {
  return (x >>> n) | (x << (32 - n));
}

export function sha256(data: Uint8Array): Uint8Array {
  const h = new Int32Array([
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
    0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19
  ]);
  const msgLen = data.length;
  const padLen = ((msgLen + 8) >> 6) * 64 + 64;
  const buf = new Uint8Array(padLen);
  buf.set(data);
  buf[msgLen] = 0x80;
  const bitLen = BigInt(msgLen) * 8n;
  for (let i = 0; i < 8; i++) {
    buf[padLen - 1 - i] = Number((bitLen >> BigInt(8 * i)) & 0xffn);
  }
  const w = new Int32Array(64);
  for (let off = 0; off < padLen; off += 64) {
    for (let i = 0; i < 16; i++) {
      w[i] = (buf[off + i * 4] << 24) | (buf[off + i * 4 + 1] << 16) |
        (buf[off + i * 4 + 2] << 8) | buf[off + i * 4 + 3];
    }
    for (let i = 16; i < 64; i++) {
      const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3);
      const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) | 0;
    }
    let a = h[0];
    let b = h[1];
    let c = h[2];
    let d = h[3];
    let e = h[4];
    let f = h[5];
    let g = h[6];
    let hh = h[7];
    for (let i = 0; i < 64; i++) {
      const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
      const ch = (e & f) ^ (~e & g);
      const temp1 = (hh + S1 + ch + SHA256_K[i] + w[i]) | 0;
      const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const temp2 = (S0 + maj) | 0;
      hh = g;
      g = f;
      f = e;
      e = (d + temp1) | 0;
      d = c;
      c = b;
      b = a;
      a = (temp1 + temp2) | 0;
    }
    h[0] = (h[0] + a) | 0;
    h[1] = (h[1] + b) | 0;
    h[2] = (h[2] + c) | 0;
    h[3] = (h[3] + d) | 0;
    h[4] = (h[4] + e) | 0;
    h[5] = (h[5] + f) | 0;
    h[6] = (h[6] + g) | 0;
    h[7] = (h[7] + hh) | 0;
  }
  const out = new Uint8Array(32);
  for (let i = 0; i < 8; i++) {
    out[i * 4] = (h[i] >>> 24) & 0xff;
    out[i * 4 + 1] = (h[i] >>> 16) & 0xff;
    out[i * 4 + 2] = (h[i] >>> 8) & 0xff;
    out[i * 4 + 3] = h[i] & 0xff;
  }
  return out;
}

export function sha256Hex(text: string): string {
  return toHex(sha256(utf8Encode(text)));
}

// ---------------------------------------------------------------------------
// AES-128 (CBC, NoPadding)
// ---------------------------------------------------------------------------

const AES_SBOX: number[] = [
  0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
  0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
  0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
  0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
  0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
  0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
  0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
  0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
  0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
  0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
  0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
  0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
  0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
  0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
  0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
  0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16
];

const AES_INV_SBOX: number[] = (() => {
  const inv = new Array<number>(256).fill(0);
  for (let i = 0; i < 256; i++) {
    inv[AES_SBOX[i]] = i;
  }
  return inv;
})();

const AES_RCON: number[] = [0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36];

function aesXtime(b: number): number {
  return ((b << 1) ^ ((b & 0x80) ? 0x1b : 0)) & 0xff;
}

function aesExpandKey(key: Uint8Array): Uint8Array {
  if (key.length !== 16) {
    throw new Error('AES-128 requires 16-byte key');
  }
  const w = new Uint8Array(176);
  w.set(key);
  for (let i = 16; i < 176; i += 4) {
    let t0 = w[i - 4];
    let t1 = w[i - 3];
    let t2 = w[i - 2];
    let t3 = w[i - 1];
    if (i % 16 === 0) {
      const tmp = t0;
      t0 = AES_SBOX[t1] ^ AES_RCON[i / 16];
      t1 = AES_SBOX[t2];
      t2 = AES_SBOX[t3];
      t3 = AES_SBOX[tmp];
    }
    w[i] = w[i - 16] ^ t0;
    w[i + 1] = w[i - 15] ^ t1;
    w[i + 2] = w[i - 14] ^ t2;
    w[i + 3] = w[i - 13] ^ t3;
  }
  return w;
}

function aesEncryptBlock(roundKeys: Uint8Array, input: Uint8Array): Uint8Array {
  const s = new Uint8Array(16);
  s.set(input);
  for (let i = 0; i < 16; i++) {
    s[i] ^= roundKeys[i];
  }
  for (let round = 1; round <= 10; round++) {
    for (let i = 0; i < 16; i++) {
      s[i] = AES_SBOX[s[i]];
    }
    // ShiftRows (state is column-major: s[c*4 + r])
    const t = new Uint8Array(s);
    for (let c = 0; c < 4; c++) {
      for (let r = 0; r < 4; r++) {
        s[c * 4 + r] = t[((c + r) % 4) * 4 + r];
      }
    }
    if (round !== 10) {
      for (let c = 0; c < 4; c++) {
        const a0 = s[c * 4];
        const a1 = s[c * 4 + 1];
        const a2 = s[c * 4 + 2];
        const a3 = s[c * 4 + 3];
        const x0 = aesXtime(a0);
        const x1 = aesXtime(a1);
        const x2 = aesXtime(a2);
        const x3 = aesXtime(a3);
        s[c * 4] = x0 ^ x1 ^ a1 ^ a2 ^ a3;
        s[c * 4 + 1] = a0 ^ x1 ^ x2 ^ a2 ^ a3;
        s[c * 4 + 2] = a0 ^ a1 ^ x2 ^ x3 ^ a3;
        s[c * 4 + 3] = x0 ^ a0 ^ a1 ^ a2 ^ x3;
      }
    }
    const off = round * 16;
    for (let i = 0; i < 16; i++) {
      s[i] ^= roundKeys[off + i];
    }
  }
  return s;
}

function aesInvShiftRows(s: Uint8Array): void {
  const t = new Uint8Array(s);
  for (let c = 0; c < 4; c++) {
    for (let r = 0; r < 4; r++) {
      s[c * 4 + r] = t[((c - r + 4) % 4) * 4 + r];
    }
  }
}

function aesInvMixColumns(s: Uint8Array): void {
  for (let c = 0; c < 4; c++) {
    const a0 = s[c * 4];
    const a1 = s[c * 4 + 1];
    const a2 = s[c * 4 + 2];
    const a3 = s[c * 4 + 3];
    s[c * 4] = aesMul(a0, 14) ^ aesMul(a1, 11) ^ aesMul(a2, 13) ^ aesMul(a3, 9);
    s[c * 4 + 1] = aesMul(a0, 9) ^ aesMul(a1, 14) ^ aesMul(a2, 11) ^ aesMul(a3, 13);
    s[c * 4 + 2] = aesMul(a0, 13) ^ aesMul(a1, 9) ^ aesMul(a2, 14) ^ aesMul(a3, 11);
    s[c * 4 + 3] = aesMul(a0, 11) ^ aesMul(a1, 13) ^ aesMul(a2, 9) ^ aesMul(a3, 14);
  }
}

function aesDecryptBlock(roundKeys: Uint8Array, input: Uint8Array): Uint8Array {
  const s = new Uint8Array(input);
  for (let i = 0; i < 16; i++) {
    s[i] ^= roundKeys[160 + i];
  }
  for (let round = 9; round >= 1; round--) {
    aesInvShiftRows(s);
    for (let i = 0; i < 16; i++) {
      s[i] = AES_INV_SBOX[s[i]];
    }
    const off = round * 16;
    for (let i = 0; i < 16; i++) {
      s[i] ^= roundKeys[off + i];
    }
    aesInvMixColumns(s);
  }
  aesInvShiftRows(s);
  for (let i = 0; i < 16; i++) {
    s[i] = AES_INV_SBOX[s[i]];
  }
  for (let i = 0; i < 16; i++) {
    s[i] ^= roundKeys[i];
  }
  return s;
}

function aesMul(a: number, b: number): number {
  let p = 0;
  let x = a;
  let y = b;
  for (let i = 0; i < 8; i++) {
    if (y & 1) {
      p ^= x;
    }
    const hi = x & 0x80;
    x = (x << 1) & 0xff;
    if (hi) {
      x ^= 0x1b;
    }
    y >>= 1;
  }
  return p & 0xff;
}

export function aesCbcEncrypt(key: Uint8Array, iv: Uint8Array, data: Uint8Array): Uint8Array {
  if (data.length % 16 !== 0) {
    throw new Error('AES-CBC data must be block aligned');
  }
  const rk = aesExpandKey(key);
  const out = new Uint8Array(data.length);
  let prev = new Uint8Array(iv);
  for (let off = 0; off < data.length; off += 16) {
    const block = new Uint8Array(16);
    for (let i = 0; i < 16; i++) {
      block[i] = data[off + i] ^ prev[i];
    }
    const enc = aesEncryptBlock(rk, block);
    out.set(enc, off);
    prev = enc;
  }
  return out;
}

export function aesCbcDecrypt(key: Uint8Array, iv: Uint8Array, data: Uint8Array): Uint8Array {
  if (data.length % 16 !== 0) {
    throw new Error('AES-CBC data must be block aligned');
  }
  const rk = aesExpandKey(key);
  const out = new Uint8Array(data.length);
  let prev = new Uint8Array(iv);
  for (let off = 0; off < data.length; off += 16) {
    const cur = data.slice(off, off + 16);
    const dec = aesDecryptBlock(rk, cur);
    for (let i = 0; i < 16; i++) {
      out[off + i] = dec[i] ^ prev[i];
    }
    prev = cur;
  }
  return out;
}

// ---------------------------------------------------------------------------
// RSA (BigInt)
// ---------------------------------------------------------------------------

export class RsaPublicKey {
  n: bigint;
  e: bigint;
  size: number;

  constructor(n: bigint, e: bigint) {
    this.n = n;
    this.e = e;
    this.size = Math.ceil(n.toString(2).length / 8);
  }
}

export class RsaPrivateKey extends RsaPublicKey {
  d: bigint;

  constructor(n: bigint, e: bigint, d: bigint) {
    super(n, e);
    this.d = d;
  }
}

export function bytesToBigInt(bytes: Uint8Array): bigint {
  let v = 0n;
  for (let i = 0; i < bytes.length; i++) {
    v = (v << 8n) | BigInt(bytes[i]);
  }
  return v;
}

export function bigIntToBytes(value: bigint, size: number): Uint8Array {
  const out = new Uint8Array(size);
  let v = value;
  for (let i = size - 1; i >= 0; i--) {
    out[i] = Number(v & 0xffn);
    v >>= 8n;
  }
  return out;
}

export function modPow(base: bigint, exp: bigint, mod: bigint): bigint {
  let result = 1n;
  let b = base % mod;
  let e = exp;
  while (e > 0n) {
    if ((e & 1n) === 1n) {
      result = (result * b) % mod;
    }
    e >>= 1n;
    b = (b * b) % mod;
  }
  return result;
}

/** EMSA-PKCS1-v1_5 block type 1 carrying the raw digest (Android NONEwithRSA). */
export function pkcs1SignDigest(digest: Uint8Array, key: RsaPrivateKey): Uint8Array {
  const k = key.size;
  if (digest.length + 11 > k) {
    throw new Error('digest too long for RSA key');
  }
  const em = new Uint8Array(k);
  em[0] = 0x00;
  em[1] = 0x01;
  const psLen = k - digest.length - 3;
  for (let i = 0; i < psLen; i++) {
    em[2 + i] = 0xff;
  }
  em[2 + psLen] = 0x00;
  em.set(digest, 3 + psLen);
  const m = bytesToBigInt(em);
  return bigIntToBytes(modPow(m, key.d, key.n), k);
}

/** RSAES-PKCS1-v1_5 encryption with random non-zero padding bytes. */
export function pkcs1Encrypt(plain: Uint8Array, key: RsaPublicKey, rng: Rng): Uint8Array {
  const k = key.size;
  const max = k - 11;
  const out = new Uint8Array(Math.ceil(plain.length / max) * k);
  let inOff = 0;
  let outOff = 0;
  while (inOff < plain.length) {
    const chunk = plain.slice(inOff, Math.min(inOff + max, plain.length));
    const em = new Uint8Array(k);
    em[0] = 0x00;
    em[1] = 0x02;
    let padPos = 2;
    const psLen = k - chunk.length - 3;
    while (padPos < 2 + psLen) {
      const r = rng(psLen - (padPos - 2) + 8);
      for (let j = 0; j < r.length && padPos < 2 + psLen; j++) {
        if (r[j] !== 0) {
          em[padPos++] = r[j];
        }
      }
    }
    em[2 + psLen] = 0x00;
    em.set(chunk, 3 + psLen);
    const c = bigIntToBytes(modPow(bytesToBigInt(em), key.e, key.n), k);
    out.set(c, outOff);
    outOff += k;
    inOff += max;
  }
  return out;
}

/** RSAES-PKCS1-v1_5 decryption; returns concatenated plaintext blocks. */
export function pkcs1Decrypt(cipher: Uint8Array, key: RsaPrivateKey): Uint8Array {
  const k = key.size;
  const parts: Uint8Array[] = [];
  for (let off = 0; off + k <= cipher.length; off += k) {
    const c = bytesToBigInt(cipher.slice(off, off + k));
    if (c >= key.n) {
      throw new Error('cipher block out of range');
    }
    const em = bigIntToBytes(modPow(c, key.d, key.n), k);
    if (em[0] !== 0x00 || em[1] !== 0x02) {
      throw new Error('bad PKCS1 padding');
    }
    let i = 2;
    while (i < em.length && em[i] !== 0) {
      i++;
    }
    if (i >= em.length) {
      throw new Error('bad PKCS1 padding separator');
    }
    parts.push(em.slice(i + 1));
  }
  return concatBytes(parts);
}

export function mgf1(seed: Uint8Array, length: number): Uint8Array {
  const out = new Uint8Array(length);
  let off = 0;
  let counter = 0;
  while (off < length) {
    const c = new Uint8Array(4);
    c[0] = (counter >>> 24) & 0xff;
    c[1] = (counter >>> 16) & 0xff;
    c[2] = (counter >>> 8) & 0xff;
    c[3] = counter & 0xff;
    const h = sha256(concatBytes([seed, c]));
    const take = Math.min(h.length, length - off);
    out.set(h.slice(0, take), off);
    off += take;
    counter++;
  }
  return out;
}

function xorBytes(a: Uint8Array, b: Uint8Array): Uint8Array {
  const out = new Uint8Array(a.length);
  for (let i = 0; i < a.length; i++) {
    out[i] = a[i] ^ b[i];
  }
  return out;
}

/** RSAES-OAEP encryption with SHA-256 and MGF1-SHA256 (empty label). */
export function oaepEncryptSha256(plain: Uint8Array, key: RsaPublicKey, rng: Rng): Uint8Array {
  const k = key.size;
  const hLen = 32;
  const max = k - 2 * hLen - 2;
  if (plain.length > max) {
    throw new Error('OAEP message too long');
  }
  const lHash = sha256(new Uint8Array(0));
  const ps = new Uint8Array(k - plain.length - 2 * hLen - 2);
  const db = concatBytes([lHash, ps, new Uint8Array([0x01]), plain]);
  const seed = rng(hLen);
  const dbMask = mgf1(seed, k - hLen - 1);
  const maskedDB = xorBytes(db, dbMask);
  const seedMask = mgf1(maskedDB, hLen);
  const maskedSeed = xorBytes(seed, seedMask);
  const em = concatBytes([new Uint8Array([0x00]), maskedSeed, maskedDB]);
  return bigIntToBytes(modPow(bytesToBigInt(em), key.e, key.n), k);
}

// ---------------------------------------------------------------------------
// DER / PEM parsing for RSA keys exported by cryptoFramework
// ---------------------------------------------------------------------------

class DerReader {
  data: Uint8Array;
  pos: number = 0;

  constructor(data: Uint8Array) {
    this.data = data;
  }

  private readLength(): number {
    let len = this.data[this.pos++];
    if (len & 0x80) {
      const count = len & 0x7f;
      len = 0;
      for (let i = 0; i < count; i++) {
        len = (len << 8) | this.data[this.pos++];
      }
    }
    return len;
  }

  readTagConent(expectedTag: number): Uint8Array {
    const tag = this.data[this.pos++];
    if (tag !== expectedTag) {
      throw new Error('DER tag mismatch: expected ' + expectedTag.toString(16) + ' got ' + tag.toString(16));
    }
    const len = this.readLength();
    const out = this.data.slice(this.pos, this.pos + len);
    this.pos += len;
    return out;
  }

  peekTag(): number {
    return this.data[this.pos];
  }

  /** Reads any TLV and returns content, regardless of tag. */
  readAny(): Uint8Array {
    this.pos++;
    const len = this.readLength();
    const out = this.data.slice(this.pos, this.pos + len);
    this.pos += len;
    return out;
  }

  skipAny(): void {
    this.pos++;
    const len = this.readLength();
    this.pos += len;
  }
}

function readDerInt(reader: DerReader): bigint {
  const raw = reader.readTagConent(0x02);
  return bytesToBigInt(raw);
}

/** Parses an unencrypted PKCS#8 (or PKCS#1) RSA private key (as exported by cryptoFramework). */
export function parsePkcs8RsaPrivateKey(der: Uint8Array): RsaPrivateKey {
  const top = new DerReader(der);
  const seq = top.readTagConent(0x30);
  const r = new DerReader(seq);
  r.readTagConent(0x02); // version
  const nextTag = r.peekTag();
  if (nextTag === 0x30) {
    // PKCS#8 PrivateKeyInfo: version, AlgorithmIdentifier(SEQUENCE), PrivateKey(OCTET STRING)
    r.readAny();
    const inner = new DerReader(r.readTagConent(0x04));
    const rsaSeq = inner.readTagConent(0x30);
    const k = new DerReader(rsaSeq);
    k.readTagConent(0x02); // version 0
    const n = readDerInt(k);
    const e = readDerInt(k);
    const d = readDerInt(k);
    return new RsaPrivateKey(n, e, d);
  }
  if (nextTag === 0x02) {
    // PKCS#1 RSAPrivateKey: version, modulus, publicExponent, privateExponent, ...
    const n = readDerInt(r);
    const e = readDerInt(r);
    const d = readDerInt(r);
    return new RsaPrivateKey(n, e, d);
  }
  throw new Error('Unsupported RSA private key DER tag: 0x' + nextTag.toString(16));
}

/** Parses an SPKI DER public key. */
export function parseSpkiRsaPublicKey(der: Uint8Array): RsaPublicKey {
  const top = new DerReader(der);
  const seq = top.readTagConent(0x30);
  const r = new DerReader(seq);
  r.readAny(); // algorithm identifier
  const bitString = r.readTagConent(0x03);
  if (bitString.length < 2 || bitString[0] !== 0) {
    throw new Error('bad SPKI BIT STRING');
  }
  const inner = new DerReader(bitString.slice(1));
  const rsaSeq = inner.readTagConent(0x30);
  const k = new DerReader(rsaSeq);
  const n = readDerInt(k);
  const e = readDerInt(k);
  return new RsaPublicKey(n, e);
}

export function pemToDer(pem: string): Uint8Array {
  const body = pem
    .replace(new RegExp('\\r', 'g'), '')
    .replace(new RegExp('\\n', 'g'), '')
    .replace('-----BEGIN PUBLIC KEY-----', '')
    .replace('-----END PUBLIC KEY-----', '')
    .replace(new RegExp(' ', 'g'), '');
  return base64ToBytes(body);
}

// Base64 that does not depend on a platform module; RFC 4648 with padding.
const B64_CHARS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';

export function bytesToBase64(bytes: Uint8Array): string {
  let out = '';
  let i = 0;
  for (; i + 2 < bytes.length; i += 3) {
    const v = (bytes[i] << 16) | (bytes[i + 1] << 8) | bytes[i + 2];
    out += B64_CHARS[(v >>> 18) & 63] + B64_CHARS[(v >>> 12) & 63] +
      B64_CHARS[(v >>> 6) & 63] + B64_CHARS[v & 63];
  }
  const remain = bytes.length - i;
  if (remain === 1) {
    const v = bytes[i] << 16;
    out += B64_CHARS[(v >>> 18) & 63] + B64_CHARS[(v >>> 12) & 63] + '==';
  } else if (remain === 2) {
    const v = (bytes[i] << 16) | (bytes[i + 1] << 8);
    out += B64_CHARS[(v >>> 18) & 63] + B64_CHARS[(v >>> 12) & 63] +
      B64_CHARS[(v >>> 6) & 63] + '=';
  }
  return out;
}

export function base64ToBytes(text: string): Uint8Array {
  const clean = text.replace(new RegExp('\\s', 'g'), '').replace(new RegExp('=', 'g'), '');
  const out: number[] = [];
  let buffer = 0;
  let bits = 0;
  for (let i = 0; i < clean.length; i++) {
    const idx = B64_CHARS.indexOf(clean[i]);
    if (idx < 0) {
      continue;
    }
    buffer = (buffer << 6) | idx;
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      out.push((buffer >> bits) & 0xff);
    }
  }
  return new Uint8Array(out);
}
