import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

export interface TenantMetricDTO {
  tenantId: string;
  tenantName: string;
  businessType: string;
  currency: string;
  active: boolean;
  productCount: number;
  activeProductCount: number;
  userCount: number;
  orderCount: number;
  cancelledOrderCount: number;
  confirmedRevenue: number;
  chatSessionCount: number;
  whatsappConfigured: boolean;
  lastOrderAt?: string;
}

export interface GlobalMetricsDTO {
  totalTenants: number;
  activeTenants: number;
  suspendedTenants: number;
  totalUsers: number;
  activeUsers: number;
  totalProducts: number;
  totalOrders: number;
  totalConfirmedRevenue: number;
  totalChatSessions: number;
  whatsappConfiguredTenants: number;
  tenants: TenantMetricDTO[];
}

export interface TenantSummaryDTO {
  id: string;
  name: string;
  country?: string;
  currency?: string;
  phoneContact?: string;
  active: boolean;
  businessType?: string;
  botPersona?: string;
  scopePolicy?: string;
  orderPrefix?: string;
  productCount: number;
  activeProductCount: number;
  userCount: number;
  orderCount: number;
  chatSessionCount: number;
  whatsappConfigured: boolean;
  createdAt?: string;
  updatedAt?: string;
}

export interface UpsertTenantRequest {
  id: string;
  name: string;
  country?: string;
  currency?: string;
  phoneContact?: string;
  active?: boolean;
  businessType?: string;
  botPersona?: string;
  scopePolicy?: string;
  orderPrefix?: string;
  initialAdminUsername?: string;
  initialAdminPassword?: string;
  initialAdminFullName?: string;
}

export interface WhatsAppConfigViewDTO {
  tenantId: string;
  phoneNumberId: string;
  wabaId?: string;
  accessTokenMasked?: string;
  verifyToken: string;
  hasAppSecret: boolean;
  configured: boolean;
}

export interface WhatsAppConfigRequest {
  phoneNumberId: string;
  wabaId?: string;
  accessToken?: string;
  verifyToken: string;
  appSecret?: string;
}

export interface UserSummaryDTO {
  id: string;
  username: string;
  fullName: string;
  role: string;
  tenantId?: string;
  tenantName?: string;
  active: boolean;
  createdAt?: string;
  updatedAt?: string;
}

export interface CreateUserRequest {
  username: string;
  password: string;
  fullName: string;
  role: string;
  tenantId?: string | null;
  active?: boolean;
}

export interface UpdateUserRequest {
  fullName: string;
  role: string;
  tenantId?: string | null;
  active: boolean;
}

@Injectable({
  providedIn: 'root'
})
export class SuperAdminService {

  private readonly baseUrl: string;

  constructor(private readonly http: HttpClient) {
    this.baseUrl = environment.apiBaseUrl ?? 'http://localhost:8080';
  }

  getGlobalMetrics(): Observable<GlobalMetricsDTO> {
    return this.http.get<GlobalMetricsDTO>(`${this.baseUrl}/api/v1/admin/super/metrics`);
  }

  listTenants(): Observable<TenantSummaryDTO[]> {
    return this.http.get<TenantSummaryDTO[]>(`${this.baseUrl}/api/v1/admin/super/tenants`);
  }

  createTenant(req: UpsertTenantRequest): Observable<TenantSummaryDTO> {
    return this.http.post<TenantSummaryDTO>(`${this.baseUrl}/api/v1/admin/super/tenants`, req);
  }

  updateTenant(id: string, req: UpsertTenantRequest): Observable<TenantSummaryDTO> {
    return this.http.put<TenantSummaryDTO>(`${this.baseUrl}/api/v1/admin/super/tenants/${encodeURIComponent(id)}`, req);
  }

  toggleTenantStatus(id: string, active: boolean): Observable<TenantSummaryDTO> {
    return this.http.patch<TenantSummaryDTO>(
      `${this.baseUrl}/api/v1/admin/super/tenants/${encodeURIComponent(id)}/status`,
      { active }
    );
  }

  getTenantWhatsApp(id: string): Observable<WhatsAppConfigViewDTO> {
    return this.http.get<WhatsAppConfigViewDTO>(
      `${this.baseUrl}/api/v1/admin/super/tenants/${encodeURIComponent(id)}/whatsapp`
    );
  }

  saveTenantWhatsApp(id: string, req: WhatsAppConfigRequest): Observable<WhatsAppConfigViewDTO> {
    return this.http.put<WhatsAppConfigViewDTO>(
      `${this.baseUrl}/api/v1/admin/super/tenants/${encodeURIComponent(id)}/whatsapp`,
      req
    );
  }

  listUsers(tenantId?: string): Observable<UserSummaryDTO[]> {
    const query = tenantId ? `?tenantId=${encodeURIComponent(tenantId)}` : '';
    return this.http.get<UserSummaryDTO[]>(`${this.baseUrl}/api/v1/admin/super/users${query}`);
  }

  createUser(req: CreateUserRequest): Observable<UserSummaryDTO> {
    return this.http.post<UserSummaryDTO>(`${this.baseUrl}/api/v1/admin/super/users`, req);
  }

  updateUser(id: string, req: UpdateUserRequest): Observable<UserSummaryDTO> {
    return this.http.put<UserSummaryDTO>(`${this.baseUrl}/api/v1/admin/super/users/${id}`, req);
  }

  resetUserPassword(id: string, newPassword: string): Observable<{ message: string }> {
    return this.http.patch<{ message: string }>(
      `${this.baseUrl}/api/v1/admin/super/users/${id}/password`,
      { newPassword }
    );
  }

  toggleUserStatus(id: string, active: boolean): Observable<UserSummaryDTO> {
    return this.http.patch<UserSummaryDTO>(
      `${this.baseUrl}/api/v1/admin/super/users/${id}/status`,
      { active }
    );
  }

  deleteUser(id: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/api/v1/admin/super/users/${id}`);
  }
}
