import { HttpClient, HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Batch, BatchHistoryEvent, ExpiringReport, Item, LocationUpdate, NewBatch, NewItem, StoreLocation, WasteRecorded, WasteReport } from './api.models';

/** Thin typed client for the ShelfLife REST API (same origin; `ng serve` proxies /api to :8080). */
@Injectable({ providedIn: 'root' })
export class ShelfApi {
  private readonly http = inject(HttpClient);

  locations(): Observable<StoreLocation[]> {
    return this.http.get<StoreLocation[]>('/api/locations');
  }

  location(id: string): Observable<StoreLocation> {
    return this.http.get<StoreLocation>(`/api/locations/${encodeURIComponent(id)}`);
  }

  /** Replaces a store's name, time zone and morning email (the API's PUT keeps the Square link). */
  replaceLocation(id: string, body: LocationUpdate): Observable<StoreLocation> {
    return this.http.put<StoreLocation>(`/api/locations/${encodeURIComponent(id)}`, body);
  }

  expiring(locationId: string, withinDays: number): Observable<ExpiringReport> {
    return this.http.get<ExpiringReport>('/api/expiring', {
      params: { locationId, withinDays: String(withinDays) },
    });
  }

  items(): Observable<Item[]> {
    return this.http.get<Item[]>('/api/items');
  }

  itemsByBarcode(gtin: string): Observable<Item[]> {
    return this.http.get<Item[]>('/api/items', { params: { gtin } });
  }

  createItem(item: NewItem): Observable<Item> {
    return this.http.post<Item>('/api/items', item);
  }

  /** Open batches (active or marked down) at one store, soonest expiry first. */
  openBatches(locationId: string): Observable<Batch[]> {
    return this.http.get<Batch[]>('/api/batches', { params: { locationId } });
  }

  logBatch(batch: NewBatch): Observable<Batch> {
    return this.http.post<Batch>('/api/batches', batch);
  }

  recordSale(batchId: string, quantity: number): Observable<Batch> {
    return this.http.post<Batch>(`/api/batches/${encodeURIComponent(batchId)}/sales`, { quantity });
  }

  recordWaste(batchId: string, quantity: number): Observable<WasteRecorded> {
    return this.http.post<WasteRecorded>(`/api/batches/${encodeURIComponent(batchId)}/waste`, { quantity });
  }

  markDown(batchId: string): Observable<Batch> {
    return this.http.post<Batch>(`/api/batches/${encodeURIComponent(batchId)}/mark-down`, null);
  }

  /** Fixes a mistyped expiry date (yyyy-MM-dd on the store's calendar); the change goes in the batch's history. */
  correctExpiry(batchId: string, expiresOn: string): Observable<Batch> {
    return this.http.put<Batch>(`/api/batches/${encodeURIComponent(batchId)}/expires-on`, { expiresOn });
  }

  /** Everything that happened to a batch, oldest first. */
  batchHistory(batchId: string): Observable<BatchHistoryEvent[]> {
    return this.http.get<BatchHistoryEvent[]>(`/api/batches/${encodeURIComponent(batchId)}/history`);
  }

  wasteReport(locationId: string, months: number): Observable<WasteReport> {
    return this.http.get<WasteReport>('/api/waste/report', {
      params: { locationId, months: String(months) },
    });
  }

  /** The same store and months as the waste report, one row per thing thrown away, as CSV text. */
  wasteExport(locationId: string, months: number): Observable<HttpResponse<string>> {
    return this.http.get('/api/waste/export', {
      params: { locationId, months: String(months) },
      observe: 'response',
      responseType: 'text',
    });
  }

  markSoldOut(batchId: string): Observable<Batch> {
    return this.http.post<Batch>(`/api/batches/${encodeURIComponent(batchId)}/sold-out`, null);
  }
}

/** A short message a store owner can act on, using the API's problem+json detail when there is one. */
export function errorMessage(err: unknown): string {
  if (err instanceof HttpErrorResponse) {
    if (err.status === 0) {
      return "Can't reach the ShelfLife server. Check the connection and try again.";
    }
    const body = typeof err.error === 'string' ? parseJson(err.error) : err.error;
    const detail = (body as { detail?: unknown } | null)?.detail;
    if (typeof detail === 'string' && detail.trim()) {
      return detail;
    }
    return `The server answered with an error (${err.status}).`;
  }
  return 'Something went wrong.';
}

/** A text answer (such as a CSV download's error) may still hold problem+json. */
function parseJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}
