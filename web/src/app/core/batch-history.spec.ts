import { BatchHistoryEvent } from './api.models';
import { describeBatchEvent, formatEventTime } from './batch-history';

function event(overrides: Partial<BatchHistoryEvent>): BatchHistoryEvent {
  return {
    action: 'LOGGED', quantity: null, expiresOnBefore: null, expiresOnAfter: null,
    recordedAt: '2026-11-25T20:05:00Z', source: 'APP', ...overrides,
  };
}

describe('describeBatchEvent', () => {
  it('words changes made in the app', () => {
    expect(describeBatchEvent(event({ action: 'LOGGED', quantity: 12 }))).toBe('Logged 12 units');
    expect(describeBatchEvent(event({ action: 'SOLD', quantity: 1 }))).toBe('Sold 1 unit');
    expect(describeBatchEvent(event({ action: 'MARKED_DOWN' }))).toBe('Marked down');
    expect(describeBatchEvent(event({ action: 'WASTED', quantity: 2 }))).toBe('Thrown away: 2 units');
    expect(describeBatchEvent(event({ action: 'SOLD_OUT', quantity: 3 })))
      .toBe('Shelf empty: sold out (3 units were left)');
    expect(describeBatchEvent(event({ action: 'SOLD_OUT', quantity: 0 }))).toBe('Shelf empty: sold out');
    expect(describeBatchEvent(event({
      action: 'EXPIRY_CORRECTED', expiresOnBefore: '2026-11-20', expiresOnAfter: '2026-11-22',
    }))).toBe('Expiry date changed from 2026-11-20 to 2026-11-22');
  });

  it('shows weights in the unit of the item', () => {
    expect(describeBatchEvent(event({ action: 'LOGGED', quantity: 3.5 }), 'lb')).toBe('Logged 3.5 lb');
    expect(describeBatchEvent(event({ action: 'SOLD_OUT', quantity: 1.5 }), 'lb'))
      .toBe('Shelf empty: sold out (1.5 lb was left)');
  });

  it('says when Square or the morning pull made the change', () => {
    expect(describeBatchEvent(event({ action: 'SOLD', quantity: 4, source: 'SQUARE' }))).toBe('Sold 4 units in Square');
    expect(describeBatchEvent(event({ action: 'RETURNED', quantity: 1, source: 'SQUARE' })))
      .toBe('Customer returned 1 unit in Square');
    expect(describeBatchEvent(event({ action: 'LOGGED', quantity: 6, source: 'SQUARE' })))
      .toBe('Started from a Square expiration date: 6 units');
    expect(describeBatchEvent(event({ action: 'WASTED', quantity: 5, source: 'AUTO' })))
      .toBe('Pulled as expired: 5 units thrown away');
  });
});

describe('formatEventTime', () => {
  it("uses the store's time zone, not the browser's", () => {
    expect(formatEventTime('2026-11-25T20:05:00Z', 'America/New_York')).toBe('Nov 25, 3:05 PM');
    expect(formatEventTime('2026-11-26T03:30:00Z', 'America/New_York')).toBe('Nov 25, 10:30 PM');
    expect(formatEventTime('2026-11-26T03:30:00Z', 'Africa/Addis_Ababa')).toBe('Nov 26, 6:30 AM');
  });

  it('still shows something for an unknown zone or a bad time', () => {
    expect(formatEventTime('2026-11-25T20:05:00Z', 'Not/AZone')).toContain('Nov 2');
    expect(formatEventTime('soon', 'America/New_York')).toBe('soon');
  });
});
