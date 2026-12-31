import { Batch, Item } from './api.models';
import {
  barcodeDigits, isValidGtin, parseDollarsToCents, sameDayBatch, sameDayBatchWarning, searchItems, storeClockTime,
  storeToday, validateBatchEntry,
} from './batch-entry';

function item(name: string, sku: string | null = null): Item {
  return { id: name, name, sku, gtin: null, squareVariationId: null, measureUnit: null, measurePrecision: null, createdAt: '2026-11-01T00:00:00Z' };
}

describe('parseDollarsToCents', () => {
  it('reads common ways of typing a price as exact cents', () => {
    expect(parseDollarsToCents('3')).toBe(300);
    expect(parseDollarsToCents('3.5')).toBe(350);
    expect(parseDollarsToCents('$2.49')).toBe(249);
    expect(parseDollarsToCents(' 0.07 ')).toBe(7);
    expect(parseDollarsToCents('.99')).toBe(99);
    expect(parseDollarsToCents('1,299.00')).toBe(129900);
    expect(parseDollarsToCents('4.10')).toBe(410);
    expect(parseDollarsToCents('0')).toBe(0);
  });

  it('treats blank as no cost given', () => {
    expect(parseDollarsToCents('')).toBeNull();
    expect(parseDollarsToCents('   ')).toBeNull();
  });

  it('rejects anything that is not a price', () => {
    for (const bad of ['abc', '-1', '1.234', '1.2.3', '.', '$', '1e3', '12345678']) {
      expect(parseDollarsToCents(bad), bad).toBeUndefined();
    }
  });
});

describe('barcodes', () => {
  it('pulls the digits out of a scanned or typed code', () => {
    expect(barcodeDigits('0 12345 67890 5')).toBe('012345678905');
    expect(barcodeDigits('4006381-333931')).toBe('4006381333931');
    expect(barcodeDigits('milk')).toBeNull();
    expect(barcodeDigits('1234567')).toBeNull();
    expect(barcodeDigits('123456789012345')).toBeNull();
  });

  it('checks the GTIN check digit', () => {
    expect(isValidGtin('012345678905')).toBe(true); // UPC-A
    expect(isValidGtin('4006381333931')).toBe(true); // EAN-13
    expect(isValidGtin('96385074')).toBe(true); // EAN-8
    expect(isValidGtin('10012345678902')).toBe(true); // GTIN-14
    expect(isValidGtin('012345678904')).toBe(false);
    expect(isValidGtin('1234567890')).toBe(false); // 10 digits is no GTIN
  });
});

describe('storeToday', () => {
  it("uses the store's own calendar day", () => {
    const lateEvening = new Date('2026-11-26T03:30:00Z'); // 10:30 PM on Nov 25 in Dayton
    expect(storeToday('America/New_York', lateEvening)).toBe('2026-11-25');
    expect(storeToday('UTC', lateEvening)).toBe('2026-11-26');
  });
});

describe('searchItems', () => {
  const items = [item('Whole milk 1 gal', 'MLK-1'), item('Chocolate milk'), item('Injera pack', 'INJ-1'), item('Milk bread')];

  it('matches name or SKU, names starting with the text first', () => {
    expect(searchItems(items, 'milk').map((i) => i.name)).toEqual(['Milk bread', 'Chocolate milk', 'Whole milk 1 gal']);
    expect(searchItems(items, 'inj-').map((i) => i.name)).toEqual(['Injera pack']);
    expect(searchItems(items, 'rice')).toEqual([]);
  });

  it('caps the list', () => {
    expect(searchItems(items, '', 2).length).toBe(2);
  });
});

describe('validateBatchEntry', () => {
  const good = { itemId: 'i1', locationId: 'l1', expiresOn: '2026-12-01', quantity: '12', unitCost: '2.49' };

  it('builds the API body with integer cents', () => {
    expect(validateBatchEntry(good)).toEqual({
      ok: true,
      batch: { itemId: 'i1', locationId: 'l1', expiresOn: '2026-12-01', quantity: 12, unitCostCents: 249 },
    });
  });

  it('sends a blank cost as unknown, not zero', () => {
    const result = validateBatchEntry({ ...good, unitCost: '' });
    expect(result.ok && result.batch.unitCostCents).toBeNull();
  });

  it('lists every problem at once', () => {
    const result = validateBatchEntry({ itemId: null, locationId: null, expiresOn: '2026-02-30', quantity: '0', unitCost: 'x' });
    expect(result.ok).toBe(false);
    expect(result.ok ? [] : result.errors).toEqual([
      'Pick a store.',
      'Pick an item.',
      'Enter the expiry date printed on the package.',
      'Quantity must be a whole number of at least 1.',
      'Unit cost must be a dollar amount like 2.49, or left blank.',
    ]);
  });

  it('takes a weight for an item sold by weight', () => {
    const beef = { ...good, measureUnit: 'lb', measurePrecision: 2 };
    const result = validateBatchEntry({ ...beef, quantity: '3.5' });
    expect(result.ok && result.batch.quantity).toBe(3.5);
    const tooFine = validateBatchEntry({ ...beef, quantity: '3.555' });
    expect(tooFine.ok ? [] : tooFine.errors)
      .toEqual(['Quantity must be an amount in lb above 0, with up to 2 decimal places.']);
  });

  it('rejects fractional, negative and oversized quantities', () => {
    for (const quantity of ['1.5', '-3', '', 'ten', '2147483648']) {
      expect(validateBatchEntry({ ...good, quantity }).ok, quantity).toBe(false);
    }
  });
});

describe('sameDayBatch', () => {
  const NY = 'America/New_York';
  // 8 PM in Dayton on Dec 30 is already Dec 31 in UTC.
  const NOW = new Date('2026-12-31T01:00:00Z');

  function logged(createdAt: string, overrides: Partial<Batch> = {}): Batch {
    return {
      id: createdAt, itemId: 'milk', locationId: 'dayton', expiresOn: '2027-01-08', daysUntilExpiry: 9,
      expired: false, quantityReceived: 12, quantityRemaining: 12, unitCostCents: null, status: 'ACTIVE',
      createdAt, ...overrides,
    };
  }

  it("finds the same item and date logged earlier on the store's own day", () => {
    const morning = logged('2026-12-30T14:14:00Z');
    expect(sameDayBatch([morning], 'milk', 'dayton', '2027-01-08', NY, NOW)).toBe(morning);
  });

  it('picks the newest when there are several', () => {
    const first = logged('2026-12-30T14:14:00Z');
    const second = logged('2026-12-30T20:02:00Z');
    expect(sameDayBatch([second, first], 'milk', 'dayton', '2027-01-08', NY, NOW)).toBe(second);
    expect(sameDayBatch([first, second], 'milk', 'dayton', '2027-01-08', NY, NOW)).toBe(second);
  });

  it("ignores yesterday at the store even when it is the same day in UTC", () => {
    // 11:30 PM on Dec 29 in Dayton is already Dec 30 in UTC, the same UTC day as the check.
    const lateYesterday = logged('2026-12-30T04:30:00Z');
    expect(sameDayBatch([lateYesterday], 'milk', 'dayton', '2027-01-08', NY, new Date('2026-12-30T15:00:00Z'))).toBeNull();
  });

  it('ignores another item, another date, another store and unreadable times', () => {
    const batches = [
      logged('2026-12-30T14:14:00Z', { itemId: 'injera' }),
      logged('2026-12-30T14:15:00Z', { expiresOn: '2027-01-09' }),
      logged('2026-12-30T14:16:00Z', { locationId: 'kettering' }),
      logged('not a time'),
    ];
    expect(sameDayBatch(batches, 'milk', 'dayton', '2027-01-08', NY, NOW)).toBeNull();
  });
});

describe('sameDayBatchWarning', () => {
  it("says when it was logged on the store's clock and how much is left", () => {
    const earlier: Batch = {
      id: 'b', itemId: 'milk', locationId: 'dayton', expiresOn: '2027-01-08', daysUntilExpiry: 9, expired: false,
      quantityReceived: 12, quantityRemaining: 10, unitCostCents: null, status: 'ACTIVE', createdAt: '2026-12-30T14:14:00Z',
    };
    expect(sameDayBatchWarning(earlier, 'Whole milk 1 gal', null, 'America/New_York')).toBe(
      'Whole milk 1 gal expiring 2027-01-08 was already logged here today at 9:14 AM (12 logged, 10 left). '
      + 'If this is another box, tap Log anyway.',
    );
    expect(sameDayBatchWarning({ ...earlier, quantityReceived: 3.5, quantityRemaining: 3.5 }, 'Ground beef', 'lb', 'America/New_York'))
      .toContain('(3.5 lb logged, 3.5 lb left)');
  });

  it("falls back to the browser's clock for an unknown time zone", () => {
    expect(storeClockTime('2026-12-30T14:14:00Z', 'Not/AZone')).toMatch(/^\d{1,2}:14\s?[AP]M$/);
  });
});
