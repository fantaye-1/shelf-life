/** Same light shape check as the API (`Location.changeDigestEmail`): the address is proven when mail arrives. */
const EMAIL = /^[^@\s]{1,64}@[^@\s]+\.[^@\s]+$/;
const MAX_LENGTH = 254;

export type DigestEmailInput =
  | { ok: true; email: string | null }
  | { ok: false; message: string };

/**
 * Reads what the owner typed for a store's morning email. Blank turns the email off (null);
 * anything else must look like one address.
 */
export function parseDigestEmail(text: string): DigestEmailInput {
  const email = text.trim();
  if (!email) {
    return { ok: true, email: null };
  }
  if (email.length > MAX_LENGTH || !EMAIL.test(email)) {
    return { ok: false, message: 'Type one email address, like owner@example.com, or leave it blank to turn the email off.' };
  }
  return { ok: true, email };
}

/** The line shown after saving. */
export function digestSavedMessage(email: string | null): string {
  return email ? `Saved. The morning email goes to ${email}.` : 'Saved. The morning email is off for this store.';
}
