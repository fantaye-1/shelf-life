/** Shapes returned by the ShelfLife API. Money is always integer cents. */

export interface StoreLocation {
  id: string;
  name: string;
  timezone: string;
  squareLocationId: string | null;
  digestEmail: string | null;
  createdAt: string;
}

/** Body of PUT /api/locations/{id}. A null or blank digestEmail turns the morning email off. */
export interface LocationUpdate {
  name: string;
  timezone: string;
  digestEmail: string | null;
}

export type ExpiryWindow = 'EXPIRED' | 'TODAY' | 'NEXT_3_DAYS' | 'NEXT_7_DAYS' | 'LATER';

export type BatchStatus = 'ACTIVE' | 'MARKED_DOWN' | 'SOLD_OUT' | 'WASTED';

export interface ExpiringBatch {
  batchId: string;
  itemId: string;
  itemName: string;
  sku: string | null;
  /** The store's calendar date, ISO yyyy-MM-dd. */
  expiresOn: string;
  daysUntilExpiry: number;
  window: ExpiryWindow;
  /** Pieces, or a weight in `measureUnit`. */
  quantityRemaining: number;
  /** The item's unit, like "lb", when it is sold by weight; null for pieces. */
  measureUnit: string | null;
  /** Decimal places this batch's quantities can have; 0 means whole numbers only. */
  quantityScale: number;
  unitCostCents: number | null;
  valueAtRiskCents: number | null;
  status: BatchStatus;
}

export interface ExpiringReport {
  locationId: string;
  locationName: string;
  storeToday: string;
  withinDays: number;
  counts: Record<ExpiryWindow, number>;
  knownValueAtRiskCents: number;
  batchesWithUnknownCost: number;
  batches: ExpiringBatch[];
}

export interface Item {
  id: string;
  name: string;
  sku: string | null;
  gtin: string | null;
  squareVariationId: string | null;
  /** Square's unit, like "lb", when the item is sold by weight; null for pieces. */
  measureUnit: string | null;
  /** Decimal places the unit allows; null for pieces. */
  measurePrecision: number | null;
  createdAt: string;
}

export interface NewItem {
  name: string;
  sku: string | null;
  gtin: string | null;
}

/** Body for logging a batch. `expiresOn` is the date printed on the package, yyyy-MM-dd. */
export interface NewBatch {
  itemId: string;
  locationId: string;
  expiresOn: string;
  quantity: number;
  unitCostCents: number | null;
}

export interface Batch {
  id: string;
  itemId: string;
  locationId: string;
  expiresOn: string;
  daysUntilExpiry: number;
  expired: boolean;
  quantityReceived: number;
  quantityRemaining: number;
  unitCostCents: number | null;
  status: BatchStatus;
  createdAt: string;
}

/** What happened to a batch, as kept in its history. */
export type BatchHistoryAction =
  | 'LOGGED' | 'SOLD' | 'MARKED_DOWN' | 'SOLD_OUT' | 'WASTED' | 'EXPIRY_CORRECTED' | 'RETURNED';

/** Who made a change: someone in the app, the Square sync, or ShelfLife's own schedule. */
export type BatchHistorySource = 'APP' | 'SQUARE' | 'AUTO';

/**
 * One entry of a batch's history, oldest first from the API. `quantity` is the units moved (null for
 * a markdown or a date fix); the two dates are set only for `EXPIRY_CORRECTED`.
 */
export interface BatchHistoryEvent {
  action: BatchHistoryAction;
  quantity: number | null;
  expiresOnBefore: string | null;
  expiresOnAfter: string | null;
  recordedAt: string;
  source: BatchHistorySource;
}

/** One waste record. `lossCents` is null when the batch had no unit cost (unknown, not zero). */
export interface WasteRecord {
  id: string;
  batchId: string;
  quantity: number;
  lossCents: number | null;
  recordedAt: string;
}

/** Answer to throwing units away: the new waste record and the batch as it is now. */
export interface WasteRecorded {
  waste: WasteRecord;
  batch: Batch;
}

/** Waste in one calendar month at the store. `unitsWasted` is pieces only, never weights. `month` is yyyy-MM in the store's own time zone. */
export interface WasteMonth {
  month: string;
  unitsWasted: number;
  knownLossCents: number;
  entriesWithUnknownLoss: number;
}

/** One item's waste over the report window. `itemName` is null only if the item is gone. */
export interface WasteTopItem {
  itemId: string;
  itemName: string | null;
  sku: string | null;
  /** Pieces only: 0 for an item sold by weight. */
  unitsWasted: number;
  /** In the item's own unit: pieces, or a weight in `measureUnit` (null for pieces). */
  quantityWasted: number;
  measureUnit: string | null;
  knownLossCents: number;
  entriesWithUnknownLoss: number;
}

/** Waste at one store over the last few months. Entries without a cost are counted, never priced as $0. */
export interface WasteReport {
  locationId: string;
  locationName: string;
  firstMonth: string;
  lastMonth: string;
  /** Every month in the window, oldest first, including months with no waste. */
  months: WasteMonth[];
  unitsWasted: number;
  knownLossCents: number;
  entriesWithUnknownLoss: number;
  topItems: WasteTopItem[];
}
