/**
 * 二百三十五批：xlsxMini 手写 XLSX（破窗点立项——零依赖供应链方案）。
 * 字节级锁定：CRC32 已知向量；zip STORE 解析（EOCD→central directory→local header
 * 逐条校验签名/CRC/长度）；sheet XML inlineStr/数字/转义；多 sheet；RT 导出接线。
 */
import { describe, it, expect, beforeEach, vi } from 'vitest';
import { crc32, colLetter, zipStore, buildXlsx } from '../utils/xlsxMini';

describe('crc32 / colLetter（235 批）', () => {
  it('CRC32 已知向量', () => {
    expect(crc32(new TextEncoder().encode('123456789'))).toBe(0xCBF43926);
    expect(crc32(new Uint8Array(0))).toBe(0);
  });
  it('colLetter 列引用', () => {
    expect(colLetter(0)).toBe('A');
    expect(colLetter(25)).toBe('Z');
    expect(colLetter(26)).toBe('AA');
    expect(colLetter(27)).toBe('AB');
  });
});

/* ── minimal ZIP 解析（STORE 专用）：EOCD→central directory→local header 逐条校验 ── */
function parseZip(buf: Uint8Array) {
  const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
  let eocdAt = -1;
  for (let i = buf.length - 22; i >= 0; i--) {
    if (dv.getUint32(i, true) === 0x06054b50) { eocdAt = i; break; }
  }
  if (eocdAt < 0) throw new Error('EOCD not found');
  const count = dv.getUint16(eocdAt + 10, true);
  let off = dv.getUint32(eocdAt + 16, true);
  const entries: { name: string; crc: number; size: number; localOff: number }[] = [];
  for (let i = 0; i < count; i++) {
    expect(dv.getUint32(off, true)).toBe(0x02014b50);
    const crc = dv.getUint32(off + 16, true);
    const size = dv.getUint32(off + 24, true);
    const nameLen = dv.getUint16(off + 28, true);
    const localOff = dv.getUint32(off + 42, true);
    const name = new TextDecoder().decode(buf.subarray(off + 46, off + 46 + nameLen));
    entries.push({ name, crc, size, localOff });
    off += 46 + nameLen;
  }
  return entries.map(e => {
    expect(dv.getUint32(e.localOff, true)).toBe(0x04034b50);
    const nameLen = dv.getUint16(e.localOff + 26, true);
    const extraLen = dv.getUint16(e.localOff + 28, true);
    const dataStart = e.localOff + 30 + nameLen + extraLen;
    const data = buf.subarray(dataStart, dataStart + e.size);
    expect(crc32(data)).toBe(e.crc); // 数据完整性（重算 CRC 与 central 记录一致）
    return { name: e.name, text: new TextDecoder().decode(data) };
  });
}

describe('buildXlsx 字节级（235 批）', () => {
  it('zip 结构完整：5 part 清单、local header 校验、sheet XML 内容', () => {
    const buf = buildXlsx([
      { name: 'data', head: ['_id', 'name'], rows: [['a', 'banana'], ['b', 42]] },
      { name: 'meta', head: ['key', 'value'], rows: [['索引', 'idx1']] },
    ]);
    expect(String.fromCharCode(buf[0], buf[1])).toBe('PK');
    const entries = parseZip(buf);
    const names = entries.map(e => e.name);
    expect(names).toEqual([
      '[Content_Types].xml', '_rels/.rels', 'xl/workbook.xml', 'xl/_rels/workbook.xml.rels',
      'xl/worksheets/sheet1.xml', 'xl/worksheets/sheet2.xml',
    ]);
    const sheet1 = entries.find(e => e.name === 'xl/worksheets/sheet1.xml')!.text;
    /* inlineStr 字符串 + 数字格 + XML 转义 */
    expect(sheet1).toContain('t="inlineStr"');
    expect(sheet1).toContain('<v>42</v>');
    const sheet2 = entries.find(e => e.name === 'xl/worksheets/sheet2.xml')!.text;
    expect(sheet2).toContain('idx1');
  });

  it('特殊字符 XML 转义；sheet 名清洗（[]:*?/\ 替换，≤31 字符）', () => {
    const buf = buildXlsx([{ name: 'a<b>&c', head: ['v'], rows: [['<tag> & "q"']] }]);
    const sheet = parseZip(buf).find(e => e.name === 'xl/worksheets/sheet1.xml')!.text;
    expect(sheet).toContain('&lt;tag&gt; &amp; &quot;q&quot;');
    /* <>& 不在 sheet 名禁止清单（XML 转义后合法）；[]:*?/\ 才是禁止集 */
    const wb = parseZip(buf).find(e => e.name === 'xl/workbook.xml')!.text;
    expect(wb).toContain('name="a&lt;b&gt;&amp;c"');
    const buf2 = buildXlsx([{ name: 'a[b]:c*d?e\\f', head: ['v'], rows: [[1]] }]);
    const wb2 = parseZip(buf2).find(e => e.name === 'xl/workbook.xml')!.text;
    expect(wb2).toContain('name="a_b__c_d_e_f"');
  });

  it('XML 1.0 非法控制字符清洗（剥离 \\x00/\\x0b/\\x0c/\\x1b/\\uFFFE/\\uFFFF，保留 \\t/\\n/\\r）', () => {
    const ansi = '\x1b[31mERROR\x1b[0m';
    const ctrl = 'a\x00b\x01c\x08d\x0be\x0cf\x0eg\x1fh\uFFFEi\uFFFFj';
    const legalWs = 'keep\tcol\nline\rcr';
    const buf = buildXlsx([
      {
        name: 'log\x00sheet\x1b',
        head: ['h\x001', 'h\x1b2', 'ws'],
        rows: [[ansi, ctrl, legalWs]],
      },
    ]);
    const entries = parseZip(buf);
    const wb = entries.find(e => e.name === 'xl/workbook.xml')!.text;
    const sheet = entries.find(e => e.name === 'xl/worksheets/sheet1.xml')!.text;
    // eslint-disable-next-line no-control-regex
    const invalidXmlRe = /[\u0000-\u0008\u000B\u000C\u000E-\u001F\uFFFE\uFFFF]/;

    expect(wb).not.toMatch(invalidXmlRe);
    expect(sheet).not.toMatch(invalidXmlRe);
    expect(wb).toContain('name="logsheet"');
    expect(sheet).toContain('<t xml:space="preserve">h1</t>');
    expect(sheet).toContain('<t xml:space="preserve">h2</t>');
    expect(sheet).toContain('<t xml:space="preserve">[31mERROR[0m</t>');
    expect(sheet).toContain('<t xml:space="preserve">abcdefghij</t>');
    expect(sheet).toContain(`<t xml:space="preserve">${legalWs}</t>`);
  });

  it('ECMA-376 单格 32,767 字符上限与 UTF-16 代理对安全截断', () => {
    const extractTexts = (xml: string) =>
      Array.from(xml.matchAll(/<t xml:space="preserve">([\s\S]*?)<\/t>/g), m => m[1]);

    const exact = 'e'.repeat(32767);
    const overAscii = 'x'.repeat(33000);
    const splitEmoji = 'a'.repeat(32766) + '😀' + 'z'; // 第 32,767 码元为高代理 0xD83D
    const fitEmoji = 'a'.repeat(32765) + '😀' + 'z';   // 第 32,766-32,767 码元为完整代理对
    const ctrlBeforeMax = '\x00\x1b' + 'b'.repeat(32767);

    const buf = buildXlsx([
      {
        name: 'long',
        head: ['h'.repeat(33000)],
        rows: [[exact], [overAscii], [splitEmoji], [fitEmoji], [ctrlBeforeMax]],
      },
    ]);
    const sheet = parseZip(buf).find(e => e.name === 'xl/worksheets/sheet1.xml')!.text;
    const [headText, exactText, overText, splitText, fitText, ctrlText] = extractTexts(sheet);

    expect(headText.length).toBe(32767);
    expect(exactText).toBe(exact);
    expect(overText.length).toBe(32767);
    expect(overText).toBe('x'.repeat(32767));
    expect(splitText.length).toBe(32766);
    expect(splitText).toBe('a'.repeat(32766));
    expect(splitText).not.toContain('\uFFFD');
    const lastCode = splitText.charCodeAt(splitText.length - 1);
    expect(lastCode < 0xd800 || lastCode > 0xdbff).toBe(true);
    expect(fitText.length).toBe(32767);
    expect(fitText).toBe('a'.repeat(32765) + '😀');
    expect(ctrlText).toBe('b'.repeat(32767));
  });

  it('sheet 名规范化（去首尾单引号、截断后尾随单引号、代理对截断）与重名去重', () => {
    const extractSheetNames = (wbXml: string) =>
      Array.from(wbXml.matchAll(/<sheet name="([^"]*)"/g), m => m[1]);

    const buf1 = buildXlsx([
      { name: "'quoted'", head: ['v'], rows: [[1]] },
      { name: "'''multi'''", head: ['v'], rows: [[1]] },
      { name: "O'Brien", head: ['v'], rows: [[1]] },
      { name: "\x00'wrapped'\x1b", head: ['v'], rows: [[1]] },
      { name: "'''", head: ['v'], rows: [[1]] },
      { name: 'a'.repeat(30) + "'tail", head: ['v'], rows: [[1]] },
    ]);
    const names1 = extractSheetNames(parseZip(buf1).find(e => e.name === 'xl/workbook.xml')!.text);
    expect(names1).toEqual([
      'quoted',
      'multi',
      "O'Brien",
      'wrapped',
      'Sheet5',
      'a'.repeat(30),
    ]);
    for (const n of names1) {
      expect(n.length).toBeGreaterThan(0);
      expect(n.length).toBeLessThanOrEqual(31);
      expect(n.startsWith("'")).toBe(false);
      expect(n.endsWith("'")).toBe(false);
    }

    const buf2 = buildXlsx([
      { name: 'Data', head: ['v'], rows: [[1]] },
      { name: 'data', head: ['v'], rows: [[2]] },
      { name: 'DATA', head: ['v'], rows: [[3]] },
      { name: 'data_2', head: ['v'], rows: [[4]] },
      { name: 's'.repeat(31) + '1', head: ['v'], rows: [[5]] },
      { name: 's'.repeat(31) + '2', head: ['v'], rows: [[6]] },
      { name: 's'.repeat(31) + '3', head: ['v'], rows: [[7]] },
      { name: 'e'.repeat(28) + '😀x1', head: ['v'], rows: [[8]] },
      { name: 'e'.repeat(28) + '😀x2', head: ['v'], rows: [[9]] },
    ]);
    const wb2 = parseZip(buf2).find(e => e.name === 'xl/workbook.xml')!.text;
    const names2 = extractSheetNames(wb2);
    expect(names2[0]).toBe('Data');
    expect(names2[4]).toBe('s'.repeat(31));
    expect(names2[7]).toBe('e'.repeat(28) + '😀x');
    expect(names2[8]).toBe('e'.repeat(28) + '_2');
    expect(new Set(names2.map(n => n.toLowerCase())).size).toBe(names2.length);
    for (const n of names2) {
      expect(n.length).toBeGreaterThan(0);
      expect(n.length).toBeLessThanOrEqual(31);
      expect(n.startsWith("'")).toBe(false);
      expect(n.endsWith("'")).toBe(false);
      expect(n).not.toContain('\uFFFD');
      const tail = n.charCodeAt(n.length - 1);
      expect(tail < 0xd800 || tail > 0xdbff).toBe(true);
    }
  });
});
