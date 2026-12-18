/** Largest number of smallest steps (pieces, or 0.01 lb) the API keeps in one batch (a Java int). */
export const MAX_STEPS = 2_147_483_647;

/**
 * Reads a typed amount: a whole number of pieces when `decimals` is 0, or a weight like "1.25" or
 * ".5" with at most that many decimal places. Null when it isn't one, is zero, or is too large.
 */
export function parseQuantity(input: string, decimals: number): number | null {
  const match = /^(\d*)(?:\.(\d*))?$/.exec(input.trim());
  if (!match || (match[1] === '' && !match[2]) || (match[2] !== undefined && decimals === 0)) {
    return null;
  }
  // Trailing zeros carry no precision: "1.500" is fine for an item kept to 0.1.
  const fraction = (match[2] ?? '').replace(/0+$/, '');
  if (fraction.length > decimals) {
    return null;
  }
  // Counted in whole steps, the way the API stores it, so the limits are exact.
  const steps = Number(match[1] + fraction.padEnd(decimals, '0'));
  if (steps < 1 || steps > MAX_STEPS) {
    return null;
  }
  return Number(`${match[1] || '0'}.${fraction || '0'}`);
}

/** What a typed amount must look like, to end a sentence: "a whole number of at least 1". */
export function quantityRule(decimals: number, unit: string | null): string {
  if (decimals === 0) {
    return unit === null ? 'a whole number of at least 1' : `a whole number of ${unit}, at least 1`;
  }
  const places = decimals === 1 ? '1 decimal place' : `up to ${decimals} decimal places`;
  return `an amount${unit === null ? '' : ` in ${unit}`} above 0, with ${places}`;
}

/** An amount on its own: "3" pieces, or "1.25 lb". */
export function formatQuantity(quantity: number, unit: string | null): string {
  return unit === null ? String(quantity) : `${quantity} ${unit}`;
}

/** An amount of an item: "3 × Injera pack", or "1.25 lb of Ground beef". */
export function quantityOfItem(quantity: number, unit: string | null, itemName: string): string {
  return unit === null ? `${quantity} × ${itemName}` : `${quantity} ${unit} of ${itemName}`;
}

/** An amount with its noun: "1 unit", "3 units", or "1.25 lb". */
export function quantityWithNoun(quantity: number, unit: string | null): string {
  return unit === null ? `${quantity} ${quantity === 1 ? 'unit' : 'units'}` : `${quantity} ${unit}`;
}
