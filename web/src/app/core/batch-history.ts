import { BatchHistoryEvent } from './api.models';
import { quantityWithNoun } from './quantity';

/**
 * One plain line for an entry in a batch's history, saying what happened and, when it wasn't
 * someone in the app, who did it (the Square sync or ShelfLife's own morning pull).
 * `unit` is the item's unit, like "lb", for a batch kept in weight.
 */
export function describeBatchEvent(event: BatchHistoryEvent, unit: string | null = null): string {
  const amount = quantityWithNoun(event.quantity ?? 0, unit);
  const square = event.source === 'SQUARE';
  switch (event.action) {
    case 'LOGGED':
      return square
        ? `Started from a Square expiration date: ${amount}`
        : `Logged ${amount}`;
    case 'SOLD':
      return square ? `Sold ${amount} in Square` : `Sold ${amount}`;
    case 'RETURNED':
      return `Customer returned ${amount} in Square`;
    case 'MARKED_DOWN':
      return 'Marked down';
    case 'SOLD_OUT':
      return event.quantity
        ? `Shelf empty: sold out (${amount} ${unit === null ? 'were' : 'was'} left)`
        : 'Shelf empty: sold out';
    case 'WASTED':
      return event.source === 'AUTO'
        ? `Pulled as expired: ${amount} thrown away`
        : `Thrown away: ${amount}`;
    case 'EXPIRY_CORRECTED':
      return `Expiry date changed from ${event.expiresOnBefore} to ${event.expiresOnAfter}`;
    default:
      return String(event.action);
  }
}

/**
 * When an entry happened, on the store's own clock (not the phone's), e.g. "Nov 25, 3:05 PM".
 * Falls back to the browser's zone if the store's zone is missing or unknown.
 */
export function formatEventTime(iso: string, timeZone: string | null | undefined): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  const options: Intl.DateTimeFormatOptions = { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' };
  try {
    return new Intl.DateTimeFormat('en-US', { ...options, timeZone: timeZone || undefined }).format(date);
  } catch {
    return new Intl.DateTimeFormat('en-US', options).format(date);
  }
}
