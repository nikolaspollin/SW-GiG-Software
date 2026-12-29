import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { App } from './app';
import type { CurrentStaff } from './auth/auth-models';
import { AuthService } from './auth/auth-service';

@Component({ template: '' })
class RoutedPageStub {}

/** Checks the shared application shell. */
describe('App', () => {
  const currentUser = signal<CurrentStaff | null>(null);

  /** Resets test state and providers. */
  beforeEach(async () => {
    currentUser.set(null);
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([
          {
            path: 'cart',
            component: RoutedPageStub,
            data: { guestHeaderTitle: 'Warenkorb' },
          },
          {
            path: 'menu',
            component: RoutedPageStub,
            data: { guestHeaderTitle: 'Speisekarte' },
          },
          {
            path: 'guest-example',
            component: RoutedPageStub,
            data: { guestHeaderTitle: 'Gästeseite' },
          },
          { path: 'admin/menus', component: RoutedPageStub },
        ]),
        { provide: AuthService, useValue: { currentUser, hasAnyRole: () => true } },
      ],
    }).compileComponents();
  });

  /** Should create the app. */
  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  /** Renders the navigation and routed content outlet. */
  it('renders the navigation and routed content outlet', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('header a')?.textContent).toBe('GIG');
    expect(compiled.querySelector('router-outlet')).not.toBeNull();
  });

  /** Uses route data for guest pages and shows the administration link after sign-in. */
  it('configures the guest header from route data', async () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const router = TestBed.inject(Router);
    const header = (fixture.nativeElement as HTMLElement).querySelector('header')!;

    await router.navigateByUrl('/cart');
    fixture.detectChanges();

    expect(header.textContent).toContain('Warenkorb');
    expect(header.querySelector('a.brand')?.getAttribute('href')).toBe('/menu');
    expect(header.querySelector('a[href="/admin/menus"]')).toBeNull();

    currentUser.set({ id: 'kitchen', name: 'Küche', email: 'k@example.com', roles: ['KITCHEN'] });
    fixture.detectChanges();
    expect(header.querySelector('a.admin-link')?.getAttribute('href')).toBe('/preparation-tickets');

    currentUser.set({
      id: 'manager',
      name: 'Manager',
      email: 'manager@example.com',
      roles: ['MANAGER'],
    });
    fixture.detectChanges();

    const administrationLinks = header.querySelectorAll('a[href="/admin/menus"]');
    expect(administrationLinks).toHaveLength(1);
    expect(administrationLinks[0].textContent?.trim()).toBe('Verwaltung');
    expect(header.querySelector('nav, .account')).toBeNull();

    await router.navigateByUrl('/menu');
    fixture.detectChanges();

    expect(header.textContent).toContain('Speisekarte');
    expect(header.querySelector('a[href="/admin/menus"]')?.textContent?.trim()).toBe('Verwaltung');

    // A guest route only needs header metadata to use the same presentation.
    await router.navigateByUrl('/guest-example');
    fixture.detectChanges();

    expect(header.textContent).toContain('Gästeseite');
    expect(header.querySelector('a.brand')?.getAttribute('href')).toBe('/menu');
    expect(header.querySelector('a[href="/admin/menus"]')?.textContent?.trim()).toBe('Verwaltung');
    expect(header.querySelector('nav, .account')).toBeNull();

    // A route without guest header metadata shows the administration navigation.
    await router.navigateByUrl('/admin/menus');
    fixture.detectChanges();

    expect(header.querySelector('nav[aria-label="Verwaltung"]')).not.toBeNull();
    expect(header.querySelector('.account')?.textContent).toContain('Manager');
  });
});
