import { Routes } from '@angular/router';

export const routes: Routes = [
    { path: '', pathMatch: 'full', redirectTo: 'admin/menus' },
    {
        path: 'admin/menus',
        title: 'Menüs verwalten | GIG',
        loadComponent: () => import('./menus/menu-page').then((m) => m.MenuPage),
    },
    {
        path: 'admin/categories',
        title: 'Kategorien verwalten | GIG',
        loadComponent: () => import('./categories/category-page').then((m) => m.CategoryPage),
    },
    {
        path: 'admin/products',
        title: 'Produkte verwalten | GIG',
        loadComponent: () => import('./products/product-page').then((m) => m.ProductPage),
    },
    {
        path: 'admin/preparation-stations',
        title: 'Stationen verwalten | GIG',
        loadComponent: () =>
            import('./preparation/preparation-stations-page').then((m) => m.PreparationStationsPage),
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
        loadComponent: () => import('./service/table-list-page').then((m) => m.TableListPage),
    },
    {
        path: 'service/tables/:sessionId',
        title: 'Bestellentwurf | GIG',
        loadComponent: () => import('./service/table-draft-page').then((m) => m.TableDraftPage),
    },
    {
        path: 'service/amendments',
        title: 'Korrekturen | GIG',
        loadComponent: () =>
            import('./service/amendment-list-page').then((m) => m.AmendmentListPage),
    },
    {
        path: 'cart',
        title: 'Warenkorb | GIG',
        loadComponent: () => import('./cart/cart-page').then((m) => m.CartPage),
    },
    {
        path: 'orders',
        title: 'Bestellungen | GIG',
        loadComponent: () => import('./order/orders-page').then((m) => m.OrdersPage),
    },
    {
        path: 'orders/:orderId',
        title: 'Bestellung | GIG',
        loadComponent: () => import('./order/order-page').then((m) => m.OrderPage),
    },
];
