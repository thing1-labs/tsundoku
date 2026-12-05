import {beforeEach, describe, expect, it} from 'vitest';

import {rememberDeepLink, takeDeepLink} from './deep-link';

describe('deep link', () => {
  beforeEach(() => sessionStorage.clear());

  it('is handed out once', () => {
    rememberDeepLink('/book/7?tab=notes');
    expect(takeDeepLink()).toBe('/book/7?tab=notes');
    expect(takeDeepLink()).toBeNull();
  });

  it('ignores the dashboard, nothing, and what is not a page of ours', () => {
    rememberDeepLink('/dashboard');
    rememberDeepLink(undefined);
    expect(takeDeepLink()).toBeNull();
    rememberDeepLink('//elsewhere.example');
    expect(takeDeepLink()).toBeNull();
  });
});
