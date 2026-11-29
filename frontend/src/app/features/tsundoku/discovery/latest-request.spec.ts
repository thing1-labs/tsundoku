import {describe, expect, it} from 'vitest';
import {LatestRequest} from './latest-request';

describe('LatestRequest', () => {
  it('only the most recent request is current', () => {
    const latest = new LatestRequest();
    const first = latest.begin();
    expect(first()).toBe(true);
    const second = latest.begin();
    expect(first()).toBe(false);
    expect(second()).toBe(true);
  });

  it('a slow first answer arriving after a fast second one is dropped', async () => {
    const latest = new LatestRequest();
    let shown = '';
    const load = async (name: string, ms: number) => {
      const current = latest.begin();
      await new Promise(r => setTimeout(r, ms));
      if (current()) shown = name;
    };
    await Promise.all([load('first author', 30), load('second author', 5)]);
    expect(shown).toBe('second author');
  });
});
