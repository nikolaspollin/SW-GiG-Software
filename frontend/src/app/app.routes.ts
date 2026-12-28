import type { Route } from '@angular/router';
import { roleGuard, signedInGuard } from './auth/auth-guard';

// Angular exposes Route.data on the active route snapshot.
// guestHeaderTitle is our own key for configuring the shared header.
type AppRoute = Route & { data?: { guestHeaderTitle?: string } };

export const routes: AppRoute[] = [
    { path: '', pathMatch: 'full', redirectTo: 'admin/menus' },
    {
        path: 'login',
        title: 'Anmelden | GIG',
        loadComponent: () => import('./auth/login-page').then((m) => m.LoginPage),
    },
    {
        path: 'no-access',
        title: 'Keine Berechtigung | GIG',
        loadComponent: () => import('./auth/no-access-page').then((m) => m.NoAccessPage),
    },
    {
        // Invited staff have no login yet, so this page has no guard.
        path: 'invitation',
        title: 'Einladung annehmen | GIG',
        loadComponent: () => import('./account/invitation-page').then((m) => m.InvitationPage),
    },
    {
        path: 'account',
        title: 'Mein Konto | GIG',
        canActivate: [roleGuard('MANAGER', 'SERVICE', 'KITCHEN', 'BAR')],
        loadComponent: () => import('./account/account-page').then((m) => m.AccountPage),
    },
    {
        path: 'admin/menus',
        title: 'Menüs verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./menus/menu-page').then((m) => m.MenuPage),
    },
    {
        path: 'admin/categories',
        title: 'Kategorien verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./categories/category-page').then((m) => m.CategoryPage),
    },
    {
        path: 'admin/products',
        title: 'Produkte verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./products/product-page').then((m) => m.ProductPage),
    },
    {
        path: 'admin/allergens',
        title: 'Allergene verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./allergens/allergen-page').then((m) => m.AllergenPage),
    },
    {
        path: 'admin/preparation-stations',
        title: 'Stationen verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () =>
            import('./preparation/preparation-stations-page').then(
                (m) => m.PreparationStationsPage,
            ),
    },
    {
        path: 'admin/staff',
        title: 'Personal verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./staff/staff-page').then((m) => m.StaffPage),
    },
    {
        path: 'admin/feedback',
        title: 'Feedback | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () =>
            import('./feedback/feedback-admin-page').then((m) => m.FeedbackAdminPage),
    },
    {
        path: 'admin/reports',
        title: 'Auswertungen | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./reports/report-page').then((m) => m.ReportPage),
    },
    {
        path: 'preparation-tickets',
        title: 'Aufträge | GIG',
        loadComponent: () =>
            import('./preparation/preparation-tickets-page').then((m) => m.PreparationTicketsPage),
    },
    {
        path: 'service/tables',
        title: 'Bestellaufnahme | GIG',
        canActivate: [roleGuard('SERVICE', 'MANAGER')],
        loadComponent: () => import('./service/table-list-page').then((m) => m.TableListPage),
    },
    {
        path: 'service/tables/:sessionId',
        title: 'Bestellentwurf | GIG',
        canActivate: [roleGuard('SERVICE', 'MANAGER')],
        loadComponent: () => import('./service/table-draft-page').then((m) => m.TableDraftPage),
    },
    {
        path: 'service/products',
        title: 'Produktverfügbarkeit | GIG',
        canActivate: [signedInGuard],
        loadComponent: () => import('./products/product-page').then((m) => m.ProductPage),
    },
    {
        path: 'service/amendments',
        title: 'Korrekturen | GIG',
        canActivate: [roleGuard('SERVICE', 'MANAGER')],
        loadComponent: () =>
            import('./service/amendment-list-page').then((m) => m.AmendmentListPage),
    },
    {
        path: 'service/follow-ups',
        title: 'Maßnahmen | GIG',
        canActivate: [roleGuard('SERVICE', 'MANAGER')],
        loadComponent: () => import('./feedback/follow-ups-page').then((m) => m.FollowUpsPage),
    },
    {
        path: 'service/clarifications',
        title: 'Rückfragen | GIG',
        canActivate: [roleGuard('SERVICE', 'MANAGER')],
        loadComponent: () =>
            import('./service/clarification-list-page').then((m) => m.ClarificationListPage),
    },
    {
        path: 'menu',
        title: 'Speisekarte | GIG',
        data: { guestHeaderTitle: 'Speisekarte' },
        loadComponent: () => import('./guest-menu/guest-menu-page').then((m) => m.GuestMenuPage),
    },
    {
        path: 'cart',
        title: 'Warenkorb | GIG',
        data: { guestHeaderTitle: 'Warenkorb' },
        loadComponent: () => import('./cart/cart-page').then((m) => m.CartPage),
    },
    {
        path: 'orders',
        title: 'Bestellungen | GIG',
        data: { guestHeaderTitle: 'Bestellungen' },
        loadComponent: () => import('./order/orders-page').then((m) => m.OrdersPage),
    },
    {
        path: 'orders/:orderId',
        title: 'Bestellung | GIG',
        data: { guestHeaderTitle: 'Bestellung' },
        loadComponent: () => import('./order/order-page').then((m) => m.OrderPage),
    },
    {
        path: 'feedback',
        title: 'Feedback | GIG',
        data: { guestHeaderTitle: 'Feedback' },
        loadComponent: () => import('./feedback/feedback-page').then((m) => m.FeedbackPage),
    },
    {
        path: 'admin/floor',
        title: 'Räume und Tische verwalten | GIG',
        canActivate: [roleGuard('MANAGER')],
        loadComponent: () => import('./floor/floor-page').then((m) => m.FloorPage),
    },
];
