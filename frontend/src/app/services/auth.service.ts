import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { catchError, map, tap } from 'rxjs/operators';
import { Router } from '@angular/router';
import { environment } from '../../environments/environment';

export interface LoginRequest {
  username: string;
  password: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  username: string;
  fullName: string;
  role: string;
  tenantId: string;
  expiresIn: number;
}

export interface AuthUser {
  username: string;
  fullName: string;
  role: string;
  tenantId: string;
}

/**
 * Servicio de Autenticación de Producción (Zero localStorage / Zero sessionStorage).
 * El JWT vive exclusivamente en una Cookie HttpOnly emitida por Spring Boot (SMAKBOT_SESSION)
 * y el perfil autenticado se mantiene únicamente en memoria RAM (BehaviorSubject).
 */
@Injectable({
  providedIn: 'root'
})
export class AuthService {

  private readonly baseUrl: string;
  private currentUserSubject = new BehaviorSubject<AuthUser | null>(null);
  public currentUser$ = this.currentUserSubject.asObservable();

  constructor(
    private readonly http: HttpClient,
    private readonly router: Router
  ) {
    this.baseUrl = environment.apiBaseUrl ?? 'http://localhost:8080';
  }

  public get currentUserValue(): AuthUser | null {
    return this.currentUserSubject.value;
  }

  public isAuthenticated(): boolean {
    return this.currentUserSubject.value !== null;
  }

  public isSuperAdmin(): boolean {
    const user = this.currentUserValue;
    return user?.role === 'ROLE_SUPER_ADMIN' || user?.role === 'SUPER_ADMIN';
  }

  public getTenantId(): string {
    return this.currentUserValue?.tenantId || 'smak';
  }

  /**
   * Verifica la sesión vigente contra el backend usando la Cookie HttpOnly.
   * Permite restaurar el usuario en memoria tras recargar la página sin usar localStorage.
   */
  checkSession(): Observable<boolean> {
    if (this.currentUserSubject.value) {
      return of(true);
    }
    return this.http.get<AuthUser & { authenticated?: boolean }>(`${this.baseUrl}/api/v1/auth/me`, { withCredentials: true }).pipe(
      tap((user) => {
        if (user && user.authenticated !== false && user.username) {
          this.currentUserSubject.next({
            username: user.username,
            fullName: user.fullName || user.username,
            role: user.role,
            tenantId: user.tenantId || 'smak'
          });
        } else {
          this.currentUserSubject.next(null);
        }
      }),
      map((user) => !!user && user.authenticated !== false && !!user.username),
      catchError(() => {
        this.currentUserSubject.next(null);
        return of(false);
      })
    );
  }

  login(credentials: LoginRequest): Observable<AuthResponse> {
    const url = `${this.baseUrl}/api/v1/auth/login`;
    return this.http.post<AuthResponse>(url, credentials, { withCredentials: true }).pipe(
      tap((res) => {
        this.currentUserSubject.next({
          username: res.username,
          fullName: res.fullName,
          role: res.role,
          tenantId: res.tenantId || 'smak'
        });
      }),
      catchError((err) => {
        const msg = err?.error?.error || err?.error?.message || 'Credenciales incorrectas o servicio no disponible.';
        return throwError(() => msg);
      })
    );
  }

  changePassword(currentPassword: string, newPassword: string): Observable<{ message: string }> {
    const url = `${this.baseUrl}/api/v1/auth/change-password`;
    return this.http.post<{ message: string }>(url, { currentPassword, newPassword }, { withCredentials: true }).pipe(
      catchError((err) => {
        const msg = err?.error?.error || err?.error?.message || 'No se pudo cambiar la contraseña.';
        return throwError(() => msg);
      })
    );
  }

  logout(notifyBackend: boolean = true): void {
    if (notifyBackend) {
      this.http.post(`${this.baseUrl}/api/v1/auth/logout`, {}, { withCredentials: true }).subscribe({
        next: () => this.clearMemoryAndRedirect(),
        error: () => this.clearMemoryAndRedirect()
      });
    } else {
      this.clearMemoryAndRedirect();
    }
  }

  private clearMemoryAndRedirect(): void {
    this.currentUserSubject.next(null);
    this.router.navigate(['/login']);
  }
}
