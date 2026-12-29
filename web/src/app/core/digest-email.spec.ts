import { digestSavedMessage, parseDigestEmail } from './digest-email';

describe('parseDigestEmail', () => {
  it('trims an address', () => {
    expect(parseDigestEmail('  owner@zmarket23.com ')).toEqual({ ok: true, email: 'owner@zmarket23.com' });
  });

  it('treats blank as turning the email off', () => {
    expect(parseDigestEmail('')).toEqual({ ok: true, email: null });
    expect(parseDigestEmail('   ')).toEqual({ ok: true, email: null });
  });

  it('refuses what the API would refuse', () => {
    for (const bad of ['owner', 'owner@', '@zmarket23.com', 'owner@zmarket23', 'a b@x.com', 'a@b@c.com',
      'one@x.com, two@x.com', `${'a'.repeat(65)}@x.com`, `a@${'b'.repeat(250)}.com`]) {
      expect(parseDigestEmail(bad).ok, bad).toBe(false);
    }
  });

  it('explains how to fix a bad address', () => {
    const result = parseDigestEmail('owner');
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.message).toContain('leave it blank');
    }
  });
});

describe('digestSavedMessage', () => {
  it('names the address, or says the email is off', () => {
    expect(digestSavedMessage('owner@zmarket23.com')).toBe('Saved. The morning email goes to owner@zmarket23.com.');
    expect(digestSavedMessage(null)).toBe('Saved. The morning email is off for this store.');
  });
});
