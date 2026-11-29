import {describe, expect, it} from 'vitest';
import {crc32, zip} from './report-zip';

/** Reads the archive back the way an unzip tool does: end record, central directory, local headers. */
function unzip(bytes: Uint8Array): Record<string, string> {
  const v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const end = bytes.length - 22;
  expect(v.getUint32(end, true)).toBe(0x06054b50);
  const count = v.getUint16(end + 10, true);
  let at = v.getUint32(end + 16, true);
  const out: Record<string, string> = {};
  const dec = new TextDecoder();
  for (let i = 0; i < count; i++) {
    expect(v.getUint32(at, true)).toBe(0x02014b50);
    const size = v.getUint32(at + 24, true);
    const nameLen = v.getUint16(at + 28, true);
    const local = v.getUint32(at + 42, true);
    const name = dec.decode(bytes.subarray(at + 46, at + 46 + nameLen));
    expect(v.getUint32(local, true)).toBe(0x04034b50);
    const dataAt = local + 30 + v.getUint16(local + 26, true);
    const data = bytes.subarray(dataAt, dataAt + size);
    expect(crc32(data)).toBe(v.getUint32(at + 16, true));
    out[name] = dec.decode(data);
    at += 46 + nameLen;
  }
  return out;
}

describe('report zip (hl-67n.41)', () => {
  it('computes the standard CRC-32', () => {
    expect(crc32(new TextEncoder().encode('123456789'))).toBe(0xcbf43926);
  });

  it('writes an archive whose files read back unchanged', () => {
    const enc = new TextEncoder();
    const files = unzip(zip([
      {name: 'report.txt', data: enc.encode('Tsundoku problem report\nwhat happened')},
      {name: 'screenshot-1.png', data: enc.encode('not really a png')},
    ]));
    expect(files).toEqual({'report.txt': 'Tsundoku problem report\nwhat happened', 'screenshot-1.png': 'not really a png'});
  });
});
