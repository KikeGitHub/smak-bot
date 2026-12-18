import { Inject, Injectable, InjectionToken, NgZone } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { catchError, map, Observable, of, throwError, timeout } from 'rxjs';
import { ChatWidgetRepositoryPort } from '../ports/chat-widget.repository.port';
import {
  BotResponseDTO,
  CampaignDTO,
  ChatStreamEvent,
  LocationPayload,
  OrderDTO,
  ProductDTO,
  RuleDTO,
  TenantDTO
} from '../models/chat.models';
import { environment } from '../../environments/environment';

export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => environment.apiBaseUrl
});

/**
 * Adaptador HTTP de Producción.
 * Conecta 100% directamente contra la API REST de Spring Boot y PostgreSQL.
 * Sin uso de localStorage ni datos mock.
 */
@Injectable()
export class ChatHttpAdapter implements ChatWidgetRepositoryPort {

  constructor(
    private readonly http: HttpClient,
    @Inject(API_BASE_URL) private readonly baseUrl: string,
    private readonly ngZone?: NgZone
  ) {}

  private runInZone(fn: () => void): void {
    if (this.ngZone) {
      this.runInZone(fn);
    } else {
      fn();
    }
  }

  private getHeaders(tenantId: string, sessionId?: string): HttpHeaders {
    let headers = new HttpHeaders({
      'Content-Type': 'application/json',
      'X-Tenant-ID': tenantId
    });
    if (sessionId) {
      headers = headers.set('X-Session-ID', sessionId);
    }
    return headers;
  }

  // ==========================================
  // CHAT WIDGET
  // ==========================================
  private static readonly CHAT_TIMEOUT_MS = 25000;
  private static readonly CHAT_STREAM_TIMEOUT_MS = 30000;

  sendMessageStream(tenantId: string, sessionId: string, message: string, location?: LocationPayload): Observable<ChatStreamEvent> {
    return new Observable<ChatStreamEvent>((subscriber) => {
      const abortController = new AbortController();
      const timeoutHandle = setTimeout(() => abortController.abort(), ChatHttpAdapter.CHAT_STREAM_TIMEOUT_MS);
      let receivedResponse = false;
      let completed = false;

      const body = {
        tenantId,
        sessionId,
        message,
        location: location ? {
          lat: location.lat,
          lng: location.lng,
          address: location.address
        } : null
      };

      const runFallback = () => {
        if (completed || receivedResponse) {
          return;
        }
        this.sendMessage(tenantId, sessionId, message, location).subscribe({
          next: (payload) => {
            receivedResponse = true;
            completed = true;
            this.runInZone(() => {
              subscriber.next({ type: 'response', payload });
              subscriber.next({ type: 'done' });
              subscriber.complete();
            });
          },
          error: (err) => {
            completed = true;
            this.runInZone(() => subscriber.error(err));
          }
        });
      };

      fetch(`${this.baseUrl}/api/v1/chat/message/stream`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Accept': 'text/event-stream',
          'X-Tenant-ID': tenantId,
          ...(sessionId ? { 'X-Session-ID': sessionId } : {})
        },
        body: JSON.stringify(body),
        signal: abortController.signal
      }).then(async (response) => {
        if (!response.ok || !response.body) {
          throw new Error(`SSE HTTP ${response.status}`);
        }
        const reader = response.body.getReader();
        const decoder = new TextDecoder('utf-8');
        let buffer = '';

        while (!completed) {
          const { done, value } = await reader.read();
          if (done) {
            break;
          }
          buffer += decoder.decode(value, { stream: true });
          const normalized = buffer.replace(/\r\n/g, '\n');
          const blocks = normalized.split('\n\n');
          buffer = blocks.pop() ?? '';

          for (const block of blocks) {
            if (!block.trim() || block.startsWith(':')) {
              continue;
            }
            let eventName = 'message';
            const dataLines: string[] = [];
            for (const line of block.split('\n')) {
              if (line.startsWith('event:')) {
                eventName = line.slice(6).trim();
              } else if (line.startsWith('data:')) {
                dataLines.push(line.slice(5).trim());
              }
            }
            const rawData = dataLines.join('\n');
            if (!rawData) {
              continue;
            }
            try {
              const parsed = JSON.parse(rawData);
              if (eventName === 'status') {
                this.runInZone(() => subscriber.next({
                  type: 'status',
                  stage: parsed.stage || 'analyzing',
                  label: parsed.label || 'Escribiendo...'
                }));
              } else if (eventName === 'response') {
                receivedResponse = true;
                this.runInZone(() => subscriber.next({
                  type: 'response',
                  payload: parsed as BotResponseDTO
                }));
              } else if (eventName === 'error') {
                if (!receivedResponse) {
                  throw new Error(parsed.message || 'SSE stream error');
                }
                this.runInZone(() => subscriber.next({
                  type: 'error',
                  message: parsed.message || 'Error en el servidor'
                }));
              } else if (eventName === 'done') {
                completed = true;
                this.runInZone(() => {
                  subscriber.next({ type: 'done' });
                  subscriber.complete();
                });
              }
            } catch (parseErr) {
              if (eventName === 'error' && !receivedResponse) {
                throw parseErr;
              }
            }
          }
        }

        clearTimeout(timeoutHandle);
        if (!receivedResponse && !completed) {
          runFallback();
        } else if (!completed) {
          completed = true;
          this.runInZone(() => subscriber.complete());
        }
      }).catch(() => {
        clearTimeout(timeoutHandle);
        if (!receivedResponse && !completed) {
          runFallback();
        }
      });

      return () => {
        completed = true;
        clearTimeout(timeoutHandle);
        abortController.abort();
      };
    });
  }

  sendMessage(tenantId: string, sessionId: string, message: string, location?: LocationPayload): Observable<BotResponseDTO> {
    const headers = this.getHeaders(tenantId, sessionId);
    const body = {
      tenantId,
      sessionId,
      message,
      location: location ? {
        lat: location.lat,
        lng: location.lng,
        address: location.address
      } : null
    };
    return this.http.post<BotResponseDTO>(`${this.baseUrl}/api/v1/chat/message`, body, { headers }).pipe(
      timeout(ChatHttpAdapter.CHAT_TIMEOUT_MS),
      catchError((err) => {
        console.error('Error o timeout enviando mensaje al chat:', err);
        return throwError(() => err);
      })
    );
  }

  trackOrder(tenantId: string, code: string): Observable<OrderDTO> {
    const headers = this.getHeaders(tenantId);
    return this.http.get<OrderDTO>(`${this.baseUrl}/api/v1/chat/tracking/${encodeURIComponent(code)}`, { headers }).pipe(
      timeout(ChatHttpAdapter.CHAT_TIMEOUT_MS),
      catchError((err) => {
        console.error('Error o timeout consultando rastreo:', err);
        return throwError(() => err);
      })
    );
  }

  resetSession(tenantId: string, sessionId: string): Observable<void> {
    const headers = this.getHeaders(tenantId, sessionId);
    return this.http.post<void>(`${this.baseUrl}/api/v1/chat/reset`, {}, { headers }).pipe(
      timeout(ChatHttpAdapter.CHAT_TIMEOUT_MS),
      catchError((err) => {
        console.error('Error o timeout reiniciando sesión:', err);
        return throwError(() => err);
      })
    );
  }

  // ==========================================
  // TENANTS (DESDE BD POSTGRESQL)
  // ==========================================
  getTenants(): Observable<TenantDTO[]> {
    return this.http.get<TenantDTO[]>(`${this.baseUrl}/api/v1/admin/tenants`);
  }

  // ==========================================
  // PRODUCTS
  // ==========================================
  listAdminProducts(tenantId: string): Observable<ProductDTO[]> {
    const headers = this.getHeaders(tenantId);
    return this.http.get<ProductDTO[]>(`${this.baseUrl}/api/v1/admin/products`, { headers });
  }

  saveProduct(tenantId: string, product: ProductDTO): Observable<ProductDTO> {
    const headers = this.getHeaders(tenantId);
    if (product.id && !product.id.startsWith('prod-')) {
      return this.http.put<ProductDTO>(`${this.baseUrl}/api/v1/admin/products/${product.id}`, product, { headers });
    }
    return this.http.post<ProductDTO>(`${this.baseUrl}/api/v1/admin/products`, product, { headers });
  }

  deleteProduct(tenantId: string, productId: string): Observable<void> {
    const headers = this.getHeaders(tenantId);
    return this.http.delete<void>(`${this.baseUrl}/api/v1/admin/products/${productId}`, { headers });
  }

  // ==========================================
  // RULES
  // ==========================================
  listAdminRules(tenantId: string): Observable<RuleDTO[]> {
    const headers = this.getHeaders(tenantId);
    return this.http.get<RuleDTO[]>(`${this.baseUrl}/api/v1/admin/rules`, { headers });
  }

  saveRule(tenantId: string, rule: RuleDTO): Observable<RuleDTO> {
    const headers = this.getHeaders(tenantId);
    return this.http.post<RuleDTO>(`${this.baseUrl}/api/v1/admin/rules`, rule, { headers });
  }

  toggleRule(tenantId: string, ruleId: string): Observable<void> {
    const headers = this.getHeaders(tenantId);
    return this.http.patch<void>(`${this.baseUrl}/api/v1/admin/rules/${ruleId}/toggle`, {}, { headers });
  }

  deleteRule(tenantId: string, ruleId: string): Observable<void> {
    const headers = this.getHeaders(tenantId);
    return this.http.delete<void>(`${this.baseUrl}/api/v1/admin/rules/${ruleId}`, { headers });
  }

  // ==========================================
  // SYNONYMS
  // ==========================================
  getAdminSynonyms(tenantId: string): Observable<{ [concept: string]: string[] }> {
    const headers = this.getHeaders(tenantId);
    return this.http.get<{ [concept: string]: string[] }>(`${this.baseUrl}/api/v1/admin/synonyms`, { headers });
  }

  saveSynonymGroup(tenantId: string, concept: string, words: string[]): Observable<void> {
    const headers = this.getHeaders(tenantId);
    const body = { concept, words };
    return this.http.post<void>(`${this.baseUrl}/api/v1/admin/synonyms`, body, { headers });
  }

  deleteSynonymGroup(tenantId: string, concept: string): Observable<void> {
    const headers = this.getHeaders(tenantId);
    return this.http.delete<void>(`${this.baseUrl}/api/v1/admin/synonyms/${encodeURIComponent(concept)}`, { headers });
  }

  // ==========================================
  // CAMPAIGNS
  // ==========================================
  listAdminCampaigns(tenantId: string): Observable<CampaignDTO[]> {
    const headers = this.getHeaders(tenantId);
    return this.http.get<CampaignDTO[]>(`${this.baseUrl}/api/v1/admin/campaigns`, { headers });
  }

  saveCampaign(tenantId: string, campaign: CampaignDTO): Observable<CampaignDTO> {
    const headers = this.getHeaders(tenantId);
    return this.http.post<CampaignDTO>(`${this.baseUrl}/api/v1/admin/campaigns`, campaign, { headers });
  }

  deleteCampaign(tenantId: string, campaignId: string): Observable<void> {
    const headers = this.getHeaders(tenantId);
    return this.http.delete<void>(`${this.baseUrl}/api/v1/admin/campaigns/${campaignId}`, { headers });
  }

  // ==========================================
  // ORDERS
  // ==========================================
  listAdminOrders(tenantId: string): Observable<OrderDTO[]> {
    const headers = this.getHeaders(tenantId);
    return this.http.get<OrderDTO[]>(`${this.baseUrl}/api/v1/admin/orders`, { headers });
  }

  updateOrderStatus(
    tenantId: string,
    orderId: string,
    status: string,
    trackingNumber?: string,
    carrier?: string,
    cancellationReason?: string,
    whatsappOnly?: boolean,
    shippingNotes?: string
  ): Observable<OrderDTO> {
    const headers = this.getHeaders(tenantId);
    const body: Record<string, unknown> = {
      status,
      trackingNumber: status === 'CANCELADO' ? undefined : trackingNumber,
      trackingCarrier: carrier || 'Cargo Expreso',
      cancellationReason,
      whatsappOnly,
      shippingNotes
    };
    return this.http.patch<OrderDTO>(`${this.baseUrl}/api/v1/admin/orders/${orderId}/status`, body, { headers });
  }

  seedDemoOrders(_tenantId: string): Observable<OrderDTO[]> {
    return of([]);
  }

  // ==========================================
  // VALIDACIÓN EN VIVO DEL ASISTENTE (CONSULTA REAL A BACKEND + POSTGRESQL)
  // ==========================================
  testSimulator(tenantId: string, query: string): Observable<{ detectedRule: string; detectedSku?: string; replyText: string }> {
    const sessionId = `admin-validator-${tenantId}`;
    return this.sendMessage(tenantId, sessionId, query).pipe(
      map((res) => ({
        detectedRule: res.step ? `Motor BD/IA (${res.step})` : 'Motor BD/IA',
        detectedSku: res.product?.sku,
        replyText: res.text
      }))
    );
  }

  resetDemoData(_tenantId: string): Observable<void> {
    return of(void 0);
  }
}
