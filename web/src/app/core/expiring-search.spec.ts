import { matchesSearch, searchSummary, searchWords } from './expiring-search';

describe('expiring search', () => {
  const milk = { itemName: 'Whole milk 1 gal', sku: null };
  const cafe = { itemName: 'Café Bustelo', sku: 'CB-10' };

  it('splits into lowercase words without accents', () => {
    expect(searchWords('  Café   BUSTELO ')).toEqual(['cafe', 'bustelo']);
    expect(searchWords('   ')).toEqual([]);
  });

  it('matches every batch when the search is blank', () => {
    expect(matchesSearch(milk, '')).toBe(true);
    expect(matchesSearch(milk, '   ')).toBe(true);
  });

  it('finds part of a name in any case', () => {
    expect(matchesSearch(milk, 'MILK')).toBe(true);
    expect(matchesSearch(milk, 'mil')).toBe(true);
    expect(matchesSearch(milk, 'bread')).toBe(false);
  });

  it('needs every word, in any order', () => {
    expect(matchesSearch(milk, 'gal milk')).toBe(true);
    expect(matchesSearch(milk, 'milk skim')).toBe(false);
  });

  it('ignores accents on either side', () => {
    expect(matchesSearch(cafe, 'cafe')).toBe(true);
    expect(matchesSearch({ itemName: 'Cafe Bustelo', sku: null }, 'café')).toBe(true);
  });

  it('finds the SKU', () => {
    expect(matchesSearch(cafe, 'cb-10')).toBe(true);
    expect(matchesSearch(cafe, 'bustelo cb')).toBe(true);
    expect(matchesSearch(milk, 'null')).toBe(false);
  });

  it('says how many batches match', () => {
    expect(searchSummary(2, 14, ' milk ')).toBe('2 of 14 batches match "milk".');
    expect(searchSummary(1, 1, 'milk')).toBe('1 of 1 batch matches "milk".');
    expect(searchSummary(0, 14, 'bread')).toBe('No batch matches "bread".');
  });
});
