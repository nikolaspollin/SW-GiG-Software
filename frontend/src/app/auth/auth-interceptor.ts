import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth-service';

/** Sends the user back to the login screen when the server session has expired. */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
    const auth = inject(AuthService);
    const router = inject(Router);

    return next(request).pipe(
        catchError((error: unknown) => {
            // Auth endpoints report 401 themselves, e.g. for wrong passwords.
            // Guest requests carry their table token; a rejected token is not an expired staff session.
            if (
                error instanceof HttpErrorResponse &&
                error.status === 401 &&
                !request.url.startsWith('/api/auth/') &&
                !request.headers.has('Authorization')
            ) {
                auth.forget();
                void router.navigate(['/login'], { queryParams: { returnUrl: router.url } });
            }
            return throwError(() => error);
        }),
    );
};
