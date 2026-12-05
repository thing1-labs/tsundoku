import {beforeEach, describe, expect, it} from 'vitest';

import {PlaceKeeper} from './place-keeper';

describe('PlaceKeeper', () => {
  let keeper: PlaceKeeper;
  const here = {cfi: 'here', fraction: 0.54};

  beforeEach(() => {
    keeper = new PlaceKeeper();
    keeper.located('page', 'here');
  });

  function jump(to: string) {
    keeper.located('navigation', to);
    keeper.jumped(here);
  }

  it('ignores the jump to the saved place when the book opens', () => {
    keeper.located('navigation', 'there');
    keeper.jumped(null);
    expect(keeper.holding).toBe(false);
    expect(keeper.back()).toBeNull();
  });

  it('holds the place after a jump until a page is turned', () => {
    jump('there');
    expect(keeper.holding).toBe(true);
    expect(keeper.back()).toEqual(here);

    keeper.located('snap', 'there'); // a tap
    expect(keeper.holding).toBe(true);

    keeper.located('page', 'there2');
    expect(keeper.holding).toBe(false);
    expect(keeper.back()).toEqual(here);
  });

  it('keeps the first place over several jumps', () => {
    jump('there');
    keeper.located('navigation', 'elsewhere');
    keeper.jumped({cfi: 'there', fraction: 0.1});
    expect(keeper.back()).toEqual(here);
  });

  it('goes back once, and going back is not a jump', () => {
    jump('there');
    expect(keeper.take()).toBe('here');
    keeper.located('navigation', 'here');
    keeper.jumped({cfi: 'there', fraction: 0.1});
    expect(keeper.holding).toBe(false);
    expect(keeper.back()).toBeNull();
    expect(keeper.take()).toBeNull();
  });

  it('takes the way back away after some pages', () => {
    jump('there');
    for (let i = 0; i < 5; i++) keeper.located('page', 'p' + i);
    expect(keeper.back()).toBeNull();
  });

  it('makes this the place on request', () => {
    jump('there');
    keeper.stay();
    expect(keeper.holding).toBe(false);
    expect(keeper.back()).toBeNull();
  });
});
