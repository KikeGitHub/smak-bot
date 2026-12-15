import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { AuthService } from '../services/auth.service';

export const jwtInterceptor: HttpInterceptorFn = (req, next) => {
  const authService = inject(AuthService);

  // Envía siempre la Cookie HttpOnly (SMAKBOT_SESSION) en solicitudes al backend
  const authReq = req.clone({
    withCredentials: true
  });

  return next(authReq).pipe(
    catchError((err: HttpErrorResponse) => {
      const isAuthProbe = req.url.includes('/api/v1/auth/login') || req.url.includes('/api/v1/auth/me');
      if (err.status === 401 && !isAuthProbe) {
        authService.logout(false);
      }
      return throwError(() => err);
    })
  );
};
