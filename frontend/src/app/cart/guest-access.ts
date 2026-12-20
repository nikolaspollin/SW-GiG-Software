// The table's QR code opens the cart with #access=<token>. The token is kept in sessionStorage,
// so it is forgotten when the browser tab is closed.
export const GUEST_ACCESS_KEY = 'gig.guest-access';

export function readGuestAccess(): string {
    return sessionStorage.getItem(GUEST_ACCESS_KEY) ?? '';
}

export function withGuestToken(token: string) {
    return { headers: { Authorization: `Bearer ${token}` } };
}
