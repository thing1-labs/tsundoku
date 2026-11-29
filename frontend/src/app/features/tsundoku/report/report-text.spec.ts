import {describe, expect, it} from 'vitest';
import {redact, withoutBookNames} from './report-text';

describe('report text (hl-67n.41)', () => {
  it('hides tokens, keys, passwords, emails, addresses and query strings', () => {
    const jwt = 'eyJhbGciOiJIUzI1NiJ9' + '.eyJzdWIiOiJjbGF1ZGUifQ' + '.c2lnbmF0dXJl';
    const out = redact(`GET /api/v1/media/book/2/cover?token=${jwt}\nBearer abcdefgh12345678\napikey=s3cr3tvalue x\nreader@example.org at 192.168.1.20`);
    expect(out).not.toContain('eyJ');
    expect(out).not.toContain('abcdefgh12345678');
    expect(out).not.toContain('s3cr3tvalue');
    expect(out).toContain('[email] at 192.168.x.x');
    expect(out).toContain('/cover?[query hidden]');
  });

  it('takes out quoted titles and library paths unless book names are included', () => {
    const line = "WARN MatchRefresh: ignoring GoodReads result 'Believe Me' for /books/calibre/Eddie Izzard/Believe Me.epub";
    expect(withoutBookNames(line)).toBe('WARN MatchRefresh: ignoring GoodReads result [title] for /books/[path]');
    expect(withoutBookNames('archive: /books/calibre/Corey J. White/Killing Gravity (107)/x.epub | IOException: bad'))
      .toBe('archive: /books/[path]| IOException: bad');
    expect(withoutBookNames('GET /api/v1/books/116 -> 500')).toBe('GET /api/v1/books/116 -> 500');
  });
});
