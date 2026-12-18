import { Injectable, NgZone, OnDestroy } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { BehaviorSubject, Observable, Subject } from 'rxjs';
import { tap } from 'rxjs/operators';
import { environment } from '../../environments/environment';

export interface HandoffAlertEvent {
  tenantId: string;
  sessionId: string;
  channel: string;
  customerName: string;
  customerPhone: string;
  customerAddress: string;
  reason: string;
  summary: string;
  productName: string;
  quantity: number;
  estimatedTotal: string;
  recentMessages: string[];
  whatsappDirectLink: string | null;
  timestamp: string;
}

/**
 * Cliente SSE (Server-Sent Events) para alertas de Handoff Humano en tiempo real.
 * Usa fetch() con credentials: 'include' (Cookie HttpOnly JWT) + header X-Tenant-ID
 * y reconexión automática con backoff exponencial (1s -> 30s).
 */
@Injectable({
  providedIn: 'root'
})
export class HandoffAlertSseService implements OnDestroy {

  private readonly baseUrl: string;
  private abortController: AbortController | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private currentTenantId: string = '';
  private reconnectAttempt: number = 0;
  private stopped: boolean = true;

  private readonly alertsSubject = new BehaviorSubject<HandoffAlertEvent[]>([]);
  public readonly alerts$ = this.alertsSubject.asObservable();

  private readonly incomingAlertSubject = new Subject<HandoffAlertEvent>();
  public readonly incomingAlert$ = this.incomingAlertSubject.asObservable();

  private readonly connectedSubject = new BehaviorSubject<boolean>(false);
  public readonly connected$ = this.connectedSubject.asObservable();

  constructor(
    private readonly http: HttpClient,
    private readonly ngZone: NgZone
  ) {
    this.baseUrl = environment.apiBaseUrl ?? 'http://localhost:8080';
  }

  connect(tenantId: string): void {
    const cleanTenant = (tenantId || 'smak').trim();
    if (!this.stopped && this.currentTenantId === cleanTenant) {
      return;
    }
    this.disconnect();
    this.currentTenantId = cleanTenant;
    this.stopped = false;
    this.reconnectAttempt = 0;
    this.alertsSubject.next([]);
    this.openStream();
  }

  disconnect(): void {
    this.stopped = true;
    this.connectedSubject.next(false);
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    if (this.abortController) {
      this.abortController.abort();
      this.abortController = null;
    }
  }

  dismissAlert(sessionId: string): void {
    const remaining = this.alertsSubject.value.filter(a => a.sessionId !== sessionId);
    this.alertsSubject.next(remaining);
  }

  resumeBot(tenantId: string, sessionId: string): Observable<{ status: string; sessionId: string }> {
    const headers = new HttpHeaders({ 'X-Tenant-ID': tenantId });
    const url = `${this.baseUrl}/api/v1/admin/handoff/${encodeURIComponent(sessionId)}/resume-bot`;
    return this.http.post<{ status: string; sessionId: string }>(url, {}, {
      headers,
      withCredentials: true
    }).pipe(
      tap(() => this.dismissAlert(sessionId))
    );
  }

  ngOnDestroy(): void {
    this.disconnect();
  }

  private openStream(): void {
    if (this.stopped) {
      return;
    }
    this.abortController = new AbortController();
    const signal = this.abortController.signal;
    const url = `${this.baseUrl}/api/v1/admin/handoff/stream`;

    fetch(url, {
      method: 'GET',
      credentials: 'include',
      headers: {
        'Accept': 'text/event-stream',
        'X-Tenant-ID': this.currentTenantId
      },
      signal
    }).then(async (response) => {
      if (!response.ok || !response.body) {
        if (response.status === 401 || response.status === 403) {
          this.ngZone.run(() => this.connectedSubject.next(false));
          return;
        }
        throw new Error(`SSE HTTP ${response.status}`);
      }

      this.reconnectAttempt = 0;
      this.ngZone.run(() => this.connectedSubject.next(true));

      const reader = response.body.getReader();
      const decoder = new TextDecoder('utf-8');
      let buffer = '';

      while (!this.stopped) {
        const { done, value } = await reader.read();
        if (done) {
          break;
        }
        buffer += decoder.decode(value, { stream: true });
        buffer = this.processSseBuffer(buffer);
      }

      if (!this.stopped) {
        this.scheduleReconnect();
      }
    }).catch(() => {
      if (!this.stopped) {
        this.ngZone.run(() => this.connectedSubject.next(false));
        this.scheduleReconnect();
      }
    });
  }

  private processSseBuffer(buffer: string): string {
    const normalized = buffer.replace(/\r\n/g, '\n');
    const blocks = normalized.split('\n\n');
    const remainder = blocks.pop() ?? '';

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
      if (eventName === 'handoff_alert' && dataLines.length > 0) {
        try {
          const parsed = JSON.parse(dataLines.join('\n')) as HandoffAlertEvent;
          this.ngZone.run(() => {
            const current = this.alertsSubject.value.filter(a => a.sessionId !== parsed.sessionId);
            this.alertsSubject.next([parsed, ...current].slice(0, 10));
            this.incomingAlertSubject.next(parsed);
          });
        } catch {
          // Ignorar payload malformado
        }
      }
    }
    return remainder;
  }

  private scheduleReconnect(): void {
    if (this.stopped) {
      return;
    }
    const delayMs = Math.min(30000, 1000 * Math.pow(2, this.reconnectAttempt));
    this.reconnectAttempt++;
    this.reconnectTimer = setTimeout(() => this.openStream(), delayMs);
  }
}
