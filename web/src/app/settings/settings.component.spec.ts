import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SettingsComponent } from './settings.component';

const ID = '3f2b8c1e-5d4a-4e6f-9a7b-1c2d3e4f5a6b';

describe('SettingsComponent', () => {
  let fixture: ComponentFixture<SettingsComponent>;
  let page: HTMLElement;

  const input = () => page.querySelector<HTMLInputElement>('input[name=merchantId]')!;
  const status = () => page.querySelector('[role=status]')?.textContent?.trim() ?? null;
  const forgetButton = () =>
    Array.from(page.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Forget') ?? null;

  function save(value: string): void {
    input().value = value;
    page.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  }

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [SettingsComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    fixture = TestBed.createComponent(SettingsComponent);
    page = fixture.nativeElement;
    fixture.detectChanges();
  });

  afterEach(() => localStorage.clear());

  it('starts empty, with no Forget button', () => {
    expect(input().value).toBe('');
    expect(forgetButton()).toBeNull();
    expect(status()).toBeNull();
  });

  it('says so when the text is not a store id, and saves nothing', () => {
    save('zmarket23');
    expect(status()).toBe("That doesn't look like a store id.");
    expect(localStorage.getItem('shelflife.merchantId')).toBeNull();
    expect(forgetButton()).toBeNull();
  });

  it('updates the screen after every save and forget', () => {
    save('zmarket23');
    save(ID);
    expect(status()).toBe('Saved.');
    expect(input().value).toBe(ID);
    expect(forgetButton()).not.toBeNull();

    forgetButton()!.click();
    fixture.detectChanges();
    expect(status()).toBe('Forgotten.');
    expect(input().value).toBe('');
    expect(forgetButton()).toBeNull();
  });

  it('shows the morning email section only once a store id is saved', () => {
    expect(page.querySelector('sl-digest-emails')).toBeNull();
    save(ID);
    expect(page.querySelector('sl-digest-emails')).not.toBeNull();
    forgetButton()!.click();
    fixture.detectChanges();
    expect(page.querySelector('sl-digest-emails')).toBeNull();
  });
});
