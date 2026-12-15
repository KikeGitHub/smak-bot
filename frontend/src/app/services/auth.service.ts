import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, throwError } from 'rxjs';
import { catchError, tap } from 'rxjs/operators';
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

@Injectable({
  providedIn: 'root'
})
export class AuthService {

  private readonly TOKEN_KEY = 'smakbot_jwt_token';
  private readonly USER_KEY = 'smakbot_jwt_user';
  private readonly baseUrl: string;

  private currentUserSubject = new BehaviorSubject<AuthUser | null>(this.getStoredUser());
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

  public getToken(): string | null {
    if (typeof localStorage === 'undefined') return null;
    return localStorage.getItem(this.TOKEN_KEY);
  }

  public isAuthenticated(): boolean {
    const token = this.getToken();
    return !!token && !this.isTokenExpired(token);
  }

  public isSuperAdmin(): boolean {
    const user = this.currentUserValue;
    return user?.role === 'ROLE_SUPER_ADMIN' || user?.role === 'SUPER_ADMIN';
  }

  public getTenantId(): string {
    return this.currentUserValue?.tenantId || 'smak';
  }

  login(credentials: LoginRequest): Observable<AuthResponse> {
    const url = `${this.baseUrl}/api/v1/auth/login`;
    return this.http.post<AuthResponse>(url, credentials).pipe(
      tap((res) => this.handleAuthSuccess(res)),
      catchError((err) => {
        const msg = err?.error?.error || err?.error?.message || 'Credenciales incorrectas o servicio no disponible.';
        return throwError(() => msg);
      })
    );
  }

  changePassword(currentPassword: string, newPassword: string): Observable<{ message: string }> {
    const url = `${this.baseUrl}/api/v1/auth/change-password`;
    return this.http.post<{ message: string }>(url, { currentPassword, newPassword }).pipe(
      catchError((err) => {
        const msg = err?.error?.error || err?.error?.message || 'No se pudo cambiar la contraseña.';
        return throwError(() => msg);
      })
    );
  }

  logout(notifyBackend: boolean = true): void {
    const token = this.getToken();
    if (notifyBackend && token) {
      this.http.post(`${this.baseUrl}/api/v1/auth/logout`, {}).subscribe({
        next: () => this.clearSession(),
        error: () => this.clearSession()
      });
    } else {
      this.clearSession();
    }
  }

  private clearSession(): void {
    if (typeof localStorage !== 'undefined') {
      localStorage.removeItem(this.TOKEN_KEY);
      localStorage.removeItem(this.USER_KEY);
      localStorage.removeItem('smakbot_admin_logged');
    }
    this.currentUserSubject.next(null);
    this.router.navigate(['/login']);
  }

  private handleAuthSuccess(res: AuthResponse): void {
    const user: AuthUser = {
      username: res.username,
      fullName: res.fullName,
      role: res.role,
      tenantId: res.tenantId || 'smak'
    };

    if (typeof localStorage !== 'undefined') {
      localStorage.setItem(this.TOKEN_KEY, res.token);
      localStorage.setItem(this.USER_KEY, JSON.stringify(user));
      localStorage.setItem('smakbot_admin_logged', 'true');
    }

    this.currentUserSubject.next(user);
  }

  private getStoredUser(): AuthUser | null {
    if (typeof localStorage === 'undefined') return null;
    const raw = localStorage.getItem(this.USER_KEY);
    if (!raw) return null;
    try {
      return JSON.parse(raw);
    } catch {
      return null;
    }
  }

  private isTokenExpired(token: string): boolean {
    try {
      const parts = token.split('.');
      if (parts.length !== 3) return true;
      const payload = JSON.parse(atob(parts[1]));
      if (!payload.exp) return false;
      return payload.exp * 1000 < Date.now();
    } catch {
      return true;
    }
  }
}
