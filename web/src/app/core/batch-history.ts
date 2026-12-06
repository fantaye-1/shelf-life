import { BatchHistoryEvent } from './api.models';

function units(quantity: number | null): string {
  const n = quantity ?? 0;
  return `${n} ${n === 1 ? 'unit' : 'units'}`;
}

/**
 * One plain line for an entry in a batch's history, saying what happened and, when it wasn't
 * someone in the app, who did it (the Square sync or ShelfLife's own morning pull).
 */
export function describeBatchEvent(event: BatchHistoryEvent): string {
  const square = event.source === 'SQUARE';
  switch (event.action) {
    case 'LOGGED':
      return square
        ? `Started from a Square expiration date: ${units(event.quantity)}`
        : `Logged ${units(event.quantity)}`;
    case 'SOLD':
      return square ? `Sold ${units(event.quantity)} in Square` : `Sold ${units(event.quantity)}`;
    case 'RETURNED':
      return `Customer returned ${units(event.quantity)} in Square`;
    case 'MARKED_DOWN':
      return 'Marked down';
    case 'SOLD_OUT':
      return event.quantity ? `Shelf empty: sold out (${units(event.quantity)} were left)` : 'Shelf empty: sold out';
    case 'WASTED':
      return event.source === 'AUTO'
        ? `Pulled as expired: ${units(event.quantity)} thrown away`
        : `Thrown away: ${units(event.quantity)}`;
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
