import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { StoreLocation } from '../core/api.models';
import { merchantInterceptor } from '../core/merchant.interceptor';
import { MerchantStore } from '../core/merchant.store';
import { DigestEmailsComponent } from './digest-emails.component';

const MERCHANT = '3f2b8c1e-5d4a-4e6f-9a7b-1c2d3e4f5a6b';
const OTHER_MERCHANT = '9e8d7c6b-5a49-4382-a716-151413121110';
const DAYTON: StoreLocation = {
  id: 'a1111111-1111-4111-8111-111111111111', name: 'Zmarket23 Dayton', timezone: 'America/New_York',
  squareLocationId: 'L1', digestEmail: null, createdAt: '2026-11-01T12:00:00Z',
};
const KETTERING: StoreLocation = {
  ...DAYTON, id: 'b2222222-2222-4222-8222-222222222222', name: 'Kettering', digestEmail: 'old@zmarket23.com',
};

describe('DigestEmailsComponent', () => {
  let backend: HttpTestingController;
  let fixture: ComponentFixture<DigestEmailsComponent>;
  let page: HTMLElement;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [DigestEmailsComponent],
      providers: [provideHttpClient(withInterceptors([merchantInterceptor])), provideHttpClientTesting()],
    });
    backend = TestBed.inject(HttpTestingController);
    TestBed.inject(MerchantStore).set(MERCHANT);
    fixture = TestBed.createComponent(DigestEmailsComponent);
    page = fixture.nativeElement;
    fixture.componentRef.setInput('merchantId', MERCHANT);
    fixture.detectChanges();
  });

  afterEach(() => {
    backend.verify();
    localStorage.clear();
  });

  const forms = () => Array.from(page.querySelectorAll('form'));
  const emailInput = (form: HTMLFormElement) => form.querySelector<HTMLInputElement>('input[name=digestEmail]')!;
  const text = (selector: string, root: ParentNode = page) => root.querySelector(selector)?.textContent?.trim() ?? null;

  function loadStores(locations: StoreLocation[]): void {
    const req = backend.expectOne('/api/locations');
    expect(req.request.headers.get('X-Merchant-Id')).toBe(MERCHANT);
    req.flush(locations);
    fixture.detectChanges();
  }

  function submit(form: HTMLFormElement, value: string): void {
    emailInput(form).value = value;
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  }

  it('lists each store with its current address', () => {
    expect(text('p:not(.hint)')).toBe('Loading stores…');
    loadStores([DAYTON, KETTERING]);
    expect(forms().map((f) => text('label', f))).toEqual(['Zmarket23 Dayton', 'Kettering']);
    expect(forms().map((f) => emailInput(f).value)).toEqual(['', 'old@zmarket23.com']);
  });

  it('says so when there are no stores, or the list fails', () => {
    loadStores([]);
    expect(text('p:not(.hint)')).toBe('This store id has no locations yet.');

    fixture.componentRef.setInput('merchantId', OTHER_MERCHANT);
    fixture.detectChanges();
    backend.expectOne('/api/locations').flush({ detail: 'Unknown store' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(text('[role=alert]')).toBe('Unknown store');
  });

  it('saves an address, keeping the name and time zone the server has now', () => {
    loadStores([DAYTON]);
    submit(forms()[0], '  owner@zmarket23.com ');
    expect(text('button', forms()[0])).toBe('Saving…');

    // Square renamed the store since the list loaded: the fresh name is sent back, not the old one.
    backend.expectOne(`/api/locations/${DAYTON.id}`).flush({ ...DAYTON, name: 'Zmarket23' });
    const put = backend.expectOne((r) => r.method === 'PUT' && r.url === `/api/locations/${DAYTON.id}`);
    expect(put.request.body).toEqual({ name: 'Zmarket23', timezone: 'America/New_York', digestEmail: 'owner@zmarket23.com' });
    expect(put.request.headers.get('X-Merchant-Id')).toBe(MERCHANT);
    put.flush({ ...DAYTON, name: 'Zmarket23', digestEmail: 'owner@zmarket23.com' });
    fixture.detectChanges();

    expect(text('[role=status]')).toBe('Saved. The morning email goes to owner@zmarket23.com.');
    expect(text('label', forms()[0])).toBe('Zmarket23');
    expect(emailInput(forms()[0]).value).toBe('owner@zmarket23.com');
    expect(text('button', forms()[0])).toBe('Save');
  });

  it('turns the email off when the address is cleared', () => {
    loadStores([KETTERING]);
    submit(forms()[0], '');
    backend.expectOne(`/api/locations/${KETTERING.id}`).flush(KETTERING);
    const put = backend.expectOne((r) => r.method === 'PUT');
    expect(put.request.body.digestEmail).toBeNull();
    put.flush({ ...KETTERING, digestEmail: null });
    fixture.detectChanges();
    expect(text('[role=status]')).toBe('Saved. The morning email is off for this store.');
  });

  it('checks the address before calling the server', () => {
    loadStores([DAYTON, KETTERING]);
    submit(forms()[1], 'owner@zmarket23');
    expect(text('[role=alert]', forms()[1])).toContain('Type one email address');
    expect(forms()[0].querySelector('[role=alert]')).toBeNull();
    // backend.verify() in afterEach proves nothing was sent.
  });

  it('shows a server error on that store only', () => {
    loadStores([DAYTON, KETTERING]);
    submit(forms()[0], 'owner@zmarket23.com');
    backend.expectOne(`/api/locations/${DAYTON.id}`).flush(DAYTON);
    backend.expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Not a valid email address: owner@zmarket23.com' }, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(text('[role=alert]', forms()[0])).toBe('Not a valid email address: owner@zmarket23.com');
    expect(forms()[1].querySelector('[role=alert]')).toBeNull();
    expect(text('button', forms()[0])).toBe('Save');
  });

  it('drops an answer that arrives after the store id changed', () => {
    loadStores([DAYTON]);
    submit(forms()[0], 'owner@zmarket23.com');
    const read = backend.expectOne(`/api/locations/${DAYTON.id}`);

    fixture.componentRef.setInput('merchantId', OTHER_MERCHANT);
    fixture.detectChanges();
    backend.expectOne('/api/locations').flush([KETTERING]);
    fixture.detectChanges();

    read.flush(DAYTON);
    backend.expectOne((r) => r.method === 'PUT').flush({ ...DAYTON, digestEmail: 'owner@zmarket23.com' });
    fixture.detectChanges();
    expect(forms().map((f) => text('label', f))).toEqual(['Kettering']);
    expect(page.querySelector('[role=status]')).toBeNull();
  });
});
