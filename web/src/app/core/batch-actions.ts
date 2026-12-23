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
