import { Injectable } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

export interface TenantMarketingConfigDTO {
  tenantId: string;
  googleAnalyticsId?: string | null;
  metaPixelId?: string | null;
  googleAdsId?: string | null;
  trackingEnabled: boolean;
  consentRequired: boolean;
  updatedAt?: string;
}

export interface MarketingAttributionDTO {
  id: string;
  tenantId: string;
  sessionId: string;
  utmSource?: string;
  utmMedium?: string;
  utmCampaign?: string;
  utmContent?: string;
  utmTerm?: string;
  landingPage?: string;
  fbclid?: string;
  gclid?: string;
  createdAt?: string;
}

export interface TenantMonthlyUsageRowDTO {
  yearMonth: string;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
  conversationsCount: number;
  whatsappMessagesCount: number;
  updatedAt?: string;
}

export interface TenantUsageSummaryDTO {
  tenantId: string;
  planTier: string;
  monthlyTokenLimit?: number | null;
  currentYearMonth: string;
  history: TenantMonthlyUsageRowDTO[];
}

@Injectable({ providedIn: 'root' })
export class MarketingAdminService {
  private readonly apiBase = `${environment.apiBaseUrl}/api/v1/admin/marketing`;

  constructor(private readonly http: HttpClient) {}

  private headers(tenantId: string): HttpHeaders {
    return new HttpHeaders({ 'X-Tenant-ID': tenantId });
  }

  getConfig(tenantId: string): Observable<TenantMarketingConfigDTO> {
    return this.http.get<TenantMarketingConfigDTO>(`${this.apiBase}/config`, { headers: this.headers(tenantId) });
  }

  saveConfig(tenantId: string, payload: Partial<TenantMarketingConfigDTO>): Observable<TenantMarketingConfigDTO> {
    return this.http.put<TenantMarketingConfigDTO>(`${this.apiBase}/config`, payload, { headers: this.headers(tenantId) });
  }

  listAttributions(tenantId: string): Observable<MarketingAttributionDTO[]> {
    return this.http.get<MarketingAttributionDTO[]>(`${this.apiBase}/attributions`, { headers: this.headers(tenantId) });
  }

  getUsage(tenantId: string): Observable<TenantUsageSummaryDTO> {
    return this.http.get<TenantUsageSummaryDTO>(`${this.apiBase}/usage`, { headers: this.headers(tenantId) });
  }
}
