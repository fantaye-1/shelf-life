import { Component, ElementRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { Item, NewBatch, StoreLocation } from '../core/api.models';
import {
  barcodeDigits, isValidGtin, sameDayBatch, sameDayBatchWarning, searchItems, storeToday, validateBatchEntry,
} from '../core/batch-entry';
import { CentsPipe } from '../core/format';
import { quantityOfItem } from '../core/quantity';
import { MerchantStore } from '../core/merchant.store';
import { ShelfApi, errorMessage } from '../core/shelf-api.service';

interface LoggedBatch {
  /** The amount and the item, like "12 × Injera pack" or "3.5 lb of Ground beef". */
  what: string;
  measureUnit: string | null;
  expiresOn: string;
  unitCostCents: number | null;
}

/** Phone-first screen for logging a delivery: pick or scan an item, then expiry date and quantity. */
@Component({
  selector: 'sl-batch-entry',
  imports: [RouterLink, CentsPipe],
  templateUrl: './batch-entry.component.html',
  styleUrl: './batch-entry.component.css',
})
export class BatchEntryComponent implements OnInit {
  private readonly api = inject(ShelfApi);
  protected readonly merchant = inject(MerchantStore);
  private readonly searchBox = viewChild<ElementRef<HTMLInputElement>>('searchInput');

  readonly locations = signal<StoreLocation[]>([]);
  readonly items = signal<Item[]>([]);
  readonly loaded = signal(false);
  readonly locationId = signal<string | null>(null);

  readonly query = signal('');
  readonly barcodeMatches = signal<Item[] | null>(null);
  readonly selectedItem = signal<Item | null>(null);

  readonly expiresOn = signal('');
  readonly quantity = signal('');
  readonly unitCost = signal('');

  readonly saving = signal(false);
  readonly errors = signal<string[]>([]);
  readonly lastLogged = signal<LoggedBatch | null>(null);

  /** A batch like this one was already logged today: the warning, for this item, store and date only. */
  private readonly sameDay = signal<{ key: string; message: string } | null>(null);

  /** Only the newest barcode lookup may update the list. */
  private lookupSeq = 0;

  readonly barcode = computed(() => barcodeDigits(this.query()));
  readonly barcodeInvalid = computed(() => {
    const code = this.barcode();
    return code !== null && !isValidGtin(code);
  });

  readonly results = computed<Item[]>(() => {
    if (this.barcode() !== null) {
      return this.barcodeMatches() ?? [];
    }
    return this.query().trim() === '' ? [] : searchItems(this.items(), this.query());
  });

  /** The picked item's unit, like "lb", when it is sold by weight; null for pieces. */
  readonly unit = computed(() => this.selectedItem()?.measureUnit ?? null);
  readonly takesDecimals = computed(() => (this.selectedItem()?.measurePrecision ?? 0) > 0);

  readonly location = computed(() => this.locations().find((l) => l.id === this.locationId()) ?? null);

  /** A past date is allowed (stock found already expired) but is called out before saving. */
  readonly alreadyExpired = computed(() => {
    const loc = this.location();
    const date = this.expiresOn();
    return loc !== null && /^\d{4}-\d{2}-\d{2}$/.test(date) && date < storeToday(loc.timezone);
  });

  private readonly entryKey = computed(
    () => `${this.selectedItem()?.id ?? ''}|${this.locationId() ?? ''}|${this.expiresOn()}`,
  );

  /** Shown while the item, store and date still match the batch that was already logged today. */
  readonly sameDayWarning = computed(() => {
    const warning = this.sameDay();
    return warning !== null && warning.key === this.entryKey() ? warning.message : null;
  });

  ngOnInit(): void {
    if (!this.merchant.merchantId()) {
      return;
    }
    forkJoin({ locations: this.api.locations(), items: this.api.items() }).subscribe({
      next: ({ locations, items }) => {
        this.locations.set(locations);
        this.items.set(items);
        this.locationId.set(locations[0]?.id ?? null);
        this.loaded.set(true);
      },
      error: (err) => this.errors.set([errorMessage(err)]),
    });
  }

  selectLocation(id: string): void {
    this.locationId.set(id);
  }

  search(value: string): void {
    this.query.set(value);
    this.selectedItem.set(null);
    this.barcodeMatches.set(null);
    const code = barcodeDigits(value);
    if (code === null || !isValidGtin(code)) {
      return;
    }
    const seq = ++this.lookupSeq;
    this.api.itemsByBarcode(code).subscribe({
      next: (matches) => {
        if (seq !== this.lookupSeq) {
          return;
        }
        this.barcodeMatches.set(matches);
        if (matches.length === 1) {
          // A scan that finds exactly one item goes straight to the date and quantity.
          this.choose(matches[0]);
        }
      },
      error: (err) => {
        if (seq === this.lookupSeq) {
          this.barcodeMatches.set([]);
          this.errors.set([errorMessage(err)]);
        }
      },
    });
  }

  choose(item: Item): void {
    this.selectedItem.set(item);
    this.errors.set([]);
  }

  changeItem(): void {
    this.selectedItem.set(null);
    this.focusSearch();
  }

  /** Adds the searched name (or scanned barcode) as a new item and picks it. */
  addItem(name: string): void {
    const trimmed = name.trim();
    if (!trimmed) {
      this.errors.set(['Give the new item a name.']);
      return;
    }
    const code = this.barcode();
    this.saving.set(true);
    this.api.createItem({ name: trimmed, sku: null, gtin: code }).subscribe({
      next: (item) => {
        this.items.update((items) => [...items, item]);
        this.saving.set(false);
        this.choose(item);
      },
      error: (err) => {
        this.saving.set(false);
        this.errors.set([errorMessage(err)]);
      },
    });
  }

  /**
   * Checks the form, then whether the same item with the same date was already logged at this store
   * today; if so it warns first, and `logAnyway` (the warning's button) logs it as another box.
   */
  submit(logAnyway = false): void {
    if (this.saving()) {
      return;
    }
    const item = this.selectedItem();
    const result = validateBatchEntry({
      itemId: item?.id ?? null,
      locationId: this.locationId(),
      expiresOn: this.expiresOn(),
      quantity: this.quantity(),
      unitCost: this.unitCost(),
      measureUnit: item?.measureUnit,
      measurePrecision: item?.measurePrecision,
    });
    if (!result.ok) {
      this.errors.set(result.errors);
      return;
    }
    this.saving.set(true);
    this.errors.set([]);
    if (logAnyway && this.sameDayWarning() !== null) {
      this.save(result.batch, item!);
      return;
    }
    const key = this.entryKey();
    const timezone = this.location()?.timezone ?? 'UTC';
    this.api.openBatches(result.batch.locationId).subscribe({
      next: (open) => {
        let earlier = null;
        try {
          earlier = sameDayBatch(open, result.batch.itemId, result.batch.locationId, result.batch.expiresOn, timezone);
        } catch {
          // An unknown store time zone: skip the check rather than block the delivery.
        }
        if (earlier === null) {
          this.save(result.batch, item!);
          return;
        }
        this.saving.set(false);
        this.sameDay.set({ key, message: sameDayBatchWarning(earlier, item!.name, item!.measureUnit, timezone) });
      },
      // The check only helps; it never stops a delivery from being logged.
      error: () => this.save(result.batch, item!),
    });
  }

  private save(newBatch: NewBatch, item: Item): void {
    this.api.logBatch(newBatch).subscribe({
      next: (batch) => {
        this.saving.set(false);
        this.sameDay.set(null);
        this.lastLogged.set({
          what: quantityOfItem(batch.quantityReceived, item.measureUnit, item.name),
          measureUnit: item.measureUnit,
          expiresOn: batch.expiresOn,
          unitCostCents: batch.unitCostCents,
        });
        // Ready for the next box from the same delivery: keep the store, clear the rest.
        this.query.set('');
        this.barcodeMatches.set(null);
        this.selectedItem.set(null);
        this.expiresOn.set('');
        this.quantity.set('');
        this.unitCost.set('');
        this.focusSearch();
      },
      error: (err) => {
        this.saving.set(false);
        this.errors.set([errorMessage(err)]);
      },
    });
  }

  private focusSearch(): void {
    queueMicrotask(() => this.searchBox()?.nativeElement.focus());
  }
}
