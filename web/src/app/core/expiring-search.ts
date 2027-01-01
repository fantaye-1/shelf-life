import { ExpiringBatch } from './api.models';

/**
 * Lowercases, drops accents ("Café" finds "cafe") and splits into words, so what staff type on a
 * phone matches the item name however it was capitalized or accented in Square.
 */
export function searchWords(text: string): string[] {
  return text
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .split(/\s+/)
    .filter((word) => word.length > 0);
}

/**
 * True when every word typed appears somewhere in the batch's item name or SKU, in any order
 * ("milk gal" finds "Whole milk 1 gal"). A blank search matches every batch.
 */
export function matchesSearch(batch: Pick<ExpiringBatch, 'itemName' | 'sku'>, query: string): boolean {
  const words = searchWords(query);
  if (words.length === 0) {
    return true;
  }
  const haystack = searchWords(`${batch.itemName} ${batch.sku ?? ''}`).join(' ');
  return words.every((word) => haystack.includes(word));
}

/** The line above a searched list, such as "2 of 14 batches match "milk"". */
export function searchSummary(matching: number, total: number, query: string): string {
  const shown = query.trim();
  if (matching === 0) {
    return `No batch matches "${shown}".`;
  }
  return `${matching} of ${total} ${total === 1 ? 'batch matches' : 'batches match'} "${shown}".`;
}
