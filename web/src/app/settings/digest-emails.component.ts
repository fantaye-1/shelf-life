import { Component, Input, inject, signal } from '@angular/core';
import { switchMap } from 'rxjs';
import { StoreLocation } from '../core/api.models';
import { digestSavedMessage, parseDigestEmail } from '../core/digest-email';
import { ShelfApi, errorMessage } from '../core/shelf-api.service';

interface Row {
  location: StoreLocation;
  saving: boolean;
  message: string | null;
  error: string | null;
}

/** Who gets each store's morning expiry email, so the owner never has to call the API by hand. */
@Component({
  selector: 'sl-digest-emails',
  template: `
    <h2>Morning email</h2>
    <p class="hint">
      Each morning ShelfLife emails what is about to expire at a store, on days when something is.
      Leave the address blank to turn it off. The server's email settings must be filled in for it to send.
    </p>
    @if (loadError()) {
      <p role="alert">{{ loadError() }}</p>
    } @else if (!loaded()) {
      <p>Loading stores…</p>
    } @else if (rows().length === 0) {
      <p>This store id has no locations yet.</p>
    }
    @for (row of rows(); track row.location.id) {
      <form class="store" (submit)="save(row.location.id, email.value); $event.preventDefault()">
        <label>
          {{ row.location.name }}
          <input #email type="email" name="digestEmail" [value]="row.location.digestEmail ?? ''"
                 autocomplete="email" placeholder="owner@example.com" [disabled]="row.saving">
        </label>
        <div class="actions">
          <button type="submit" [disabled]="row.saving">{{ row.saving ? 'Saving…' : 'Save' }}</button>
        </div>
        @if (row.error) {
          <p role="alert">{{ row.error }}</p>
        } @else if (row.message) {
          <p role="status">{{ row.message }}</p>
        }
      </form>
    }
  `,
  styles: `
    .hint { margin-top: 0; }
    .store { display: flex; flex-direction: column; gap: 8px; max-width: 28rem; margin-bottom: 16px; }
    label { display: flex; flex-direction: column; gap: 4px; }
    .actions { display: flex; gap: 8px; }
  `,
})
export class DigestEmailsComponent {
  private readonly api = inject(ShelfApi);

  readonly rows = signal<Row[]>([]);
  readonly loaded = signal(false);
  readonly loadError = signal<string | null>(null);

  /** Bumped on every reload, so answers meant for another store id are dropped. */
  private generation = 0;

  /** The store id the list belongs to; a new one reloads the list. */
  @Input({ required: true })
  set merchantId(_id: string) {
    this.load();
  }

  load(): void {
    const generation = ++this.generation;
    this.rows.set([]);
    this.loaded.set(false);
    this.loadError.set(null);
    this.api.locations().subscribe({
      next: (locations) => {
        if (generation !== this.generation) {
          return;
        }
        this.rows.set(locations.map((location) => ({ location, saving: false, message: null, error: null })));
        this.loaded.set(true);
      },
      error: (err) => {
        if (generation === this.generation) {
          this.loadError.set(errorMessage(err));
        }
      },
    });
  }

  save(locationId: string, text: string): void {
    const input = parseDigestEmail(text);
    if (!input.ok) {
      this.update(locationId, { error: input.message, message: null });
      return;
    }
    const generation = this.generation;
    this.update(locationId, { saving: true, error: null, message: null });
    // Read the store again just before replacing it, so a name or time zone the Square sync changed
    // since the list loaded is kept rather than overwritten with the old one.
    this.api.location(locationId).pipe(
      switchMap((current) => this.api.replaceLocation(locationId, {
        name: current.name,
        timezone: current.timezone,
        digestEmail: input.email,
      })),
    ).subscribe({
      next: (saved) => {
        if (generation === this.generation) {
          this.update(locationId, { location: saved, saving: false, message: digestSavedMessage(saved.digestEmail) });
        }
      },
      error: (err) => {
        if (generation === this.generation) {
          this.update(locationId, { saving: false, error: errorMessage(err) });
        }
      },
    });
  }

  private update(locationId: string, change: Partial<Row>): void {
    this.rows.update((rows) => rows.map((row) => (row.location.id === locationId ? { ...row, ...change } : row)));
  }
}
