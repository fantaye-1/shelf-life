import { actionDoneMessage, daysBetween, expiryFixedMessage, parseActionQuantity, parseNewExpiry } from './batch-actions';

describe('parseActionQuantity', () => {
  it('accepts a whole number up to what is left', () => {
    expect(parseActionQuantity(' 3 ', 5)).toEqual({ ok: true, quantity: 3 });
    expect(parseActionQuantity('5', 5)).toEqual({ ok: true, quantity: 5 });
  });

  it('rejects zero, blanks, decimals and signs', () => {
    for (const bad of ['', '0', '1.5', '-2', '+2', 'two', '1e2']) {
      expect(parseActionQuantity(bad, 5).ok, bad).toBe(false);
    }
  });

  it('rejects more than is left, naming how many are left', () => {
    expect(parseActionQuantity('6', 5)).toEqual({ ok: false, error: 'Only 5 left in this batch.' });
  });

  it('takes a weight for a batch kept in weight, up to what is left', () => {
    expect(parseActionQuantity('1.25', 2.25, 2, 'lb')).toEqual({ ok: true, quantity: 1.25 });
    expect(parseActionQuantity('2.25', 2.25, 2, 'lb')).toEqual({ ok: true, quantity: 2.25 });
    expect(parseActionQuantity('2.26', 2.25, 2, 'lb')).toEqual({ ok: false, error: 'Only 2.25 lb left in this batch.' });
    expect(parseActionQuantity('1.255', 2.25, 2, 'lb'))
      .toEqual({ ok: false, error: 'Enter how much, as an amount in lb above 0, with up to 2 decimal places.' });
  });
});

describe('actionDoneMessage', () => {
  it('confirms a sale', () => {
    expect(actionDoneMessage('sold', 'Injera pack', 2)).toBe('Recorded 2 × Injera pack sold.');
  });

  it('shows the dollar loss of waste', () => {
    expect(actionDoneMessage('wasted', 'Whole milk', 2, 822)).toBe('Recorded 2 × Whole milk thrown away: $8.22 lost.');
  });

  it('shows a weight with its unit', () => {
    expect(actionDoneMessage('sold', 'Ground beef', 1.25, null, 'lb')).toBe('Recorded 1.25 lb of Ground beef sold.');
    expect(actionDoneMessage('wasted', 'Ground beef', 0.75, 449, 'lb'))
      .toBe('Recorded 0.75 lb of Ground beef thrown away: $4.49 lost.');
  });

  it('says the loss is unknown rather than $0 when there is no cost', () => {
    expect(actionDoneMessage('wasted', 'Whole milk', 1, null)).toContain('loss is unknown');
  });

  it('confirms a markdown and a sold-out shelf', () => {
    expect(actionDoneMessage('markDown', 'Bread', 0)).toBe('Bread is marked down.');
    expect(actionDoneMessage('soldOut', 'Bread', 0)).toBe('Bread is sold out.');
  });
});

describe('parseNewExpiry', () => {
  it('takes a real date that differs from the current one', () => {
    expect(parseNewExpiry(' 2026-12-03 ', '2026-11-23')).toEqual({ ok: true, expiresOn: '2026-12-03' });
  });

  it('rejects blanks and dates that do not exist', () => {
    for (const bad of ['', '2026-02-30', '2026-13-01', '12/03/2026', '2026-1-5']) {
      expect(parseNewExpiry(bad, '2026-11-23'), bad)
        .toEqual({ ok: false, error: 'Enter the expiry date printed on the package.' });
    }
  });

  it('says so when the date is unchanged', () => {
    expect(parseNewExpiry('2026-11-23', '2026-11-23'))
      .toEqual({ ok: false, error: 'This batch already expires on 2026-11-23.' });
  });
});

describe('daysBetween', () => {
  it('counts calendar days, across months and the March clock change', () => {
    expect(daysBetween('2026-11-25', '2026-11-25')).toBe(0);
    expect(daysBetween('2026-11-25', '2026-12-02')).toBe(7);
    expect(daysBetween('2026-11-25', '2026-11-23')).toBe(-2);
    expect(daysBetween('2027-03-13', '2027-03-15')).toBe(2);
  });
});

describe('expiryFixedMessage', () => {
  it('confirms the new and old date', () => {
    expect(expiryFixedMessage('Whole milk 1 gal', '2026-11-23', '2026-12-02', '2026-11-25', 7))
      .toBe('Whole milk 1 gal now expires on 2026-12-02 (was 2026-11-23).');
  });

  it('explains when the batch leaves the list', () => {
    expect(expiryFixedMessage('Whole milk 1 gal', '2026-11-23', '2026-12-03', '2026-11-25', 7))
      .toBe('Whole milk 1 gal now expires on 2026-12-03 (was 2026-11-23). '
        + 'That is more than 7 days away, so it leaves this list for now.');
  });
});
