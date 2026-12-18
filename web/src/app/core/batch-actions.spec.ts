import { actionDoneMessage, parseActionQuantity } from './batch-actions';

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
