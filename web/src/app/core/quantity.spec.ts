import { formatQuantity, parseQuantity, quantityOfItem, quantityRule, quantityWithNoun } from './quantity';

describe('parseQuantity', () => {
  it('takes only whole numbers for pieces', () => {
    expect(parseQuantity(' 12 ', 0)).toBe(12);
    expect(parseQuantity('2147483647', 0)).toBe(2147483647);
    for (const bad of ['', '0', '1.5', '1.0', '-3', '+2', 'ten', '1e2', '2147483648']) {
      expect(parseQuantity(bad, 0), bad).toBeNull();
    }
  });

  it("takes a weight with no more decimals than the item's unit allows", () => {
    expect(parseQuantity('1.25', 2)).toBe(1.25);
    expect(parseQuantity('.5', 2)).toBe(0.5);
    expect(parseQuantity('3', 2)).toBe(3);
    expect(parseQuantity('3.', 2)).toBe(3);
    expect(parseQuantity('1.500', 1)).toBe(1.5);
    expect(parseQuantity('0.00001', 5)).toBe(0.00001);
    for (const bad of ['', '.', '0', '0.00', '1.255', '-1.25', '1,25', '1.2.3', '1e2', '1.25 lb']) {
      expect(parseQuantity(bad, 2), bad).toBeNull();
    }
  });

  it('keeps weights within what the API can store in steps', () => {
    expect(parseQuantity('21474836.47', 2)).toBe(21474836.47);
    expect(parseQuantity('21474836.48', 2)).toBeNull();
  });
});

describe('wording', () => {
  it('says what to type', () => {
    expect(quantityRule(0, null)).toBe('a whole number of at least 1');
    expect(quantityRule(0, 'bunch')).toBe('a whole number of bunch, at least 1');
    expect(quantityRule(1, 'kg')).toBe('an amount in kg above 0, with 1 decimal place');
    expect(quantityRule(2, 'lb')).toBe('an amount in lb above 0, with up to 2 decimal places');
  });

  it('shows pieces as before and weights with their unit', () => {
    expect(formatQuantity(3, null)).toBe('3');
    expect(formatQuantity(1.25, 'lb')).toBe('1.25 lb');
    expect(quantityOfItem(3, null, 'Injera pack')).toBe('3 × Injera pack');
    expect(quantityOfItem(1.25, 'lb', 'Ground beef')).toBe('1.25 lb of Ground beef');
    expect(quantityWithNoun(1, null)).toBe('1 unit');
    expect(quantityWithNoun(3, null)).toBe('3 units');
    expect(quantityWithNoun(1, 'lb')).toBe('1 lb');
  });
});
