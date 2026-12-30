import { isRealDate } from './batch-entry';
import { formatCents } from './format';
import { formatQuantity, parseQuantity, quantityOfItem, quantityRule } from './quantity';

/** What staff can do to a batch from the expiring list. */
export type BatchAction = 'sold' | 'wasted' | 'markDown' | 'soldOut';

export type QuantityResult = { ok: true; quantity: number } | { ok: false; error: string };

/**
 * Reads the "how many" box for selling or throwing away part of a batch: whole pieces, or a weight
 * with at most `decimals` places, up to what is left, so the clerk hears about a typo here instead
 * of from the server.
 */
export function parseActionQuantity(
  input: string,
  remaining: number,
  decimals = 0,
  unit: string | null = null,
): QuantityResult {
  const quantity = parseQuantity(input, decimals);
  if (quantity === null) {
    return { ok: false, error: `Enter ${decimals > 0 ? 'how much' : 'how many'}, as ${quantityRule(decimals, unit)}.` };
  }
  if (quantity > remaining) {
    return { ok: false, error: `Only ${formatQuantity(remaining, unit)} left in this batch.` };
  }
  return { ok: true, quantity };
}

/** One line confirming what was recorded. A wasted loss with no cost says so instead of showing $0. */
export function actionDoneMessage(
  action: BatchAction,
  itemName: string,
  quantity: number,
  lossCents: number | null = null,
  unit: string | null = null,
): string {
  const what = quantityOfItem(quantity, unit, itemName);
  switch (action) {
    case 'sold':
      return `Recorded ${what} sold.`;
    case 'wasted':
      return lossCents === null
        ? `Recorded ${what} thrown away (no unit cost, so the loss is unknown).`
        : `Recorded ${what} thrown away: ${formatCents(lossCents)} lost.`;
    case 'markDown':
      return `${itemName} is marked down.`;
    case 'soldOut':
      return `${itemName} is sold out.`;
  }
}

export type ExpiryResult = { ok: true; expiresOn: string } | { ok: false; error: string };

/**
 * Reads the new expiry date for fixing a mistyped one: a real yyyy-MM-dd date (what a date input
 * gives), different from the batch's current date so the clerk knows nothing would change.
 */
export function parseNewExpiry(input: string, current: string): ExpiryResult {
  const value = input.trim();
  if (!isRealDate(value)) {
    return { ok: false, error: 'Enter the expiry date printed on the package.' };
  }
  if (value === current) {
    return { ok: false, error: `This batch already expires on ${current}.` };
  }
  return { ok: true, expiresOn: value };
}

/** Whole days from one yyyy-MM-dd date to another (both store calendar dates, so no clock is involved). */
export function daysBetween(from: string, to: string): number {
  const utc = (date: string) => {
    const [y, m, d] = date.split('-').map(Number);
    return Date.UTC(y, m - 1, d);
  };
  return Math.round((utc(to) - utc(from)) / 86_400_000);
}

/**
 * Confirms a fixed expiry date. When the new date is past the list's look-ahead the batch drops off
 * the list, so the line says why instead of leaving the clerk looking for it.
 */
export function expiryFixedMessage(
  itemName: string,
  before: string,
  after: string,
  storeToday: string,
  withinDays: number,
): string {
  const line = `${itemName} now expires on ${after} (was ${before}).`;
  return daysBetween(storeToday, after) > withinDays
    ? `${line} That is more than ${withinDays} days away, so it leaves this list for now.`
    : line;
}
