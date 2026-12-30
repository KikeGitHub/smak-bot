import { Component, Inject, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { environment } from '../../../environments/environment';
import { CHAT_WIDGET_REPOSITORY_PORT, ChatWidgetRepositoryPort } from '../../ports/chat-widget.repository.port';
import {
  CampaignDTO,
  CheckoutPromptDTO,
  OrderDTO,
  ProductDTO,
  RuleDTO,
  TenantDTO
} from '../../models/chat.models';

import { RouterModule } from '@angular/router';
import { Subscription } from 'rxjs';
import { AuthService, AuthUser } from '../../services/auth.service';
import { HandoffAlertEvent, HandoffAlertSseService } from '../../services/handoff-alert-sse.service';
import {
  MarketingAdminService,
  MarketingAttributionDTO,
  TenantMarketingConfigDTO,
  TenantUsageSummaryDTO
} from '../../services/marketing-admin.service';
import {
  GlobalMetricsDTO,
  SuperAdminService,
  TenantSummaryDTO,
  UpsertTenantRequest,
  UserSummaryDTO,
  WhatsAppConfigRequest,
  WhatsAppConfigViewDTO
} from '../../services/super-admin.service';

@Component({
  selector: 'app-admin-dashboard',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './admin-dashboard.component.html',
  styleUrls: ['./admin-dashboard.component.css']
})
export class AdminDashboardComponent implements OnInit, OnDestroy {

  // Tenant Activo (SMAK Muebles por defecto para Super Admin; fijado por JWT para Tenant Admin)
  tenantId: string = 'smak';
  tenants: TenantDTO[] = [
    { id: 'smak', name: 'SMAK Muebles', category: 'Muebles y hogar', initials: 'S', accent: '#0e7a62' }
  ];
  activeTenant: TenantDTO = this.tenants[0];

  // Navegación por Módulos (incluye consola exclusiva Super Admin)
  activeSection:
    | 'catalogo'
    | 'preguntas'
    | 'flujo-compra'
    | 'campanas'
    | 'sinonimos'
    | 'simulador'
    | 'pedidos'
    | 'marketing'
    | 'super-metrics'
    | 'super-tenants'
    | 'super-users' = 'catalogo';

  // MARKETING, ANALÍTICA UTM Y CONSUMO IA POR TENANT
  marketingConfig: TenantMarketingConfigDTO = {
    tenantId: 'smak',
    googleAnalyticsId: '',
    metaPixelId: '',
    googleAdsId: '',
    trackingEnabled: false,
    consentRequired: true
  };
  marketingAttributions: MarketingAttributionDTO[] = [];
  tenantUsage: TenantUsageSummaryDTO | null = null;
  savingMarketing = false;

  // FLUJO DE COMPRA EDITABLE POR TENANT
  checkoutPrompts: CheckoutPromptDTO[] = [];
  checkoutPromptGroupFilter: string = 'all';
  savingPromptKey: string | null = null;
  private ordersPollTimer: ReturnType<typeof setInterval> | null = null;

  // ==========================================
  // CONSOLA SUPER ADMIN SAAS (Métricas, Tenants, Usuarios)
  // ==========================================
  globalMetrics: GlobalMetricsDTO | null = null;
  superTenants: TenantSummaryDTO[] = [];
  superUsers: UserSummaryDTO[] = [];
  superLoading: boolean = false;
  superTenantSearch: string = '';
  superTenantStatusFilter: 'all' | 'active' | 'suspended' = 'all';
  superUserSearch: string = '';
  superUserTenantFilter: string = 'all';

  // MODAL: Crear / Editar Tenant
  isTenantModalOpen: boolean = false;
  isEditingTenant: boolean = false;
  tenantForm: UpsertTenantRequest = this.getEmptyTenantForm();
  tenantFormError: string = '';

  // MODAL: Configurar WhatsApp por Tenant
  isWhatsAppModalOpen: boolean = false;
  waModalTenantId: string = '';
  waModalTenantName: string = '';
  waCurrentView: WhatsAppConfigViewDTO | null = null;
  waForm: WhatsAppConfigRequest = { phoneNumberId: '', wabaId: '', accessToken: '', verifyToken: '', appSecret: '' };
  waFormError: string = '';

  // MODAL: Crear / Editar Usuario
  isUserModalOpen: boolean = false;
  isEditingUser: boolean = false;
  editingUserId: string | null = null;
  userForm = {
    username: '',
    password: '',
    fullName: '',
    role: 'ROLE_TENANT_ADMIN',
    tenantId: 'smak',
    active: true
  };
  userFormError: string = '';

  // MODAL: Restablecer contraseña de usuario (Super Admin)
  isResetPwdModalOpen: boolean = false;
  resetPwdUser: UserSummaryDTO | null = null;
  resetPwdValue: string = '';
  resetPwdError: string = '';

  // MODAL: Cambiar mi propia contraseña (Todos los usuarios)
  isChangeMyPwdModalOpen: boolean = false;
  myCurrentPwd: string = '';
  myNewPwd: string = '';
  myConfirmPwd: string = '';
  myPwdError: string = '';

  // Datos del Negocio
  products: ProductDTO[] = [];
  rules: RuleDTO[] = [];
  synonyms: { [concept: string]: string[] } = {};
  campaigns: CampaignDTO[] = [];
  orders: OrderDTO[] = [];
  loading: boolean = false;

  // Filtro de Reglas
  ruleCategoryFilter: string = 'all';

  // ==========================================
  // TABLA Y PAGINACIÓN: PRODUCTOS (15, 30, 50)
  // ==========================================
  productSearchQuery: string = '';
  productStatusFilter: 'all' | 'active' | 'inactive' = 'all';
  productStockFilter: 'all' | 'in_stock' | 'out_of_stock' = 'all';
  productPageSize: number = 15;
  productCurrentPage: number = 1;

  // ==========================================
  // TABLA Y PAGINACIÓN: CAMPAÑAS (15, 30, 50)
  // ==========================================
  campaignSearchQuery: string = '';
  campaignPlatformFilter: string = 'all';
  campaignPageSize: number = 15;
  campaignCurrentPage: number = 1;

  // ==========================================
  // TABLA Y PAGINACIÓN: PEDIDOS (15, 30, 50)
  // ==========================================
  orderSearchQuery: string = '';
  orderStatusFilter: string = 'all';
  orderPageSize: number = 15;
  orderCurrentPage: number = 1;

  // Notificaciones Toast
  noticeMsg: string = '';
  noticeVisible: boolean = false;
  private noticeTimer: any = null;

  // Generador de Enlaces wa.me
  selectedSmartLinkSku: string = '';
  smartLinkPhone: string = '50498008559';
  smartLinkOutput: string = '';

  // Probador en Vivo (Simulator Sandbox)
  testerInput: string = '';
  testerResult: { rule: string; sku?: string; text: string } | null = null;
  isTesting: boolean = false;

  // MODAL: Producto
  isProductModalOpen: boolean = false;
  productModalTitle: string = 'Agregar Nuevo Producto';
  editingProduct: ProductDTO = this.getEmptyProduct();
  productMediaTab: 'catalog' | 'real_photos' | 'real_video' = 'catalog';
  prodKeywordsText: string = '';
  prodImagesText: string = '';
  prodRealImagesText: string = '';
  prodRealVideoUrl: string = '';
  isDraggingFile: boolean = false;
  isDraggingRealFile: boolean = false;
  isDraggingVideoFile: boolean = false;
  isUploadingImages: boolean = false;
  isUploadingRealImages: boolean = false;
  isUploadingVideo: boolean = false;
  uploadStatusMessage: string = '';
  realUploadStatusMessage: string = '';
  videoUploadStatusMessage: string = '';
  videoUploadError: string = '';

  // MODAL: Regla
  isRuleModalOpen: boolean = false;
  ruleModalTitle: string = 'Crear Nueva Pregunta / Regla';
  editingRule: RuleDTO = this.getEmptyRule();
  rulePhrasesText: string = '';

  // MODAL: Sinónimo
  isSynonymModalOpen: boolean = false;
  newSynConcept: string = '';
  newSynWords: string = '';

  // MODAL: Campaña
  isCampaignModalOpen: boolean = false;
  editingCampaign: CampaignDTO = this.getEmptyCampaign();

  // MODAL: Despacho CAEX
  isDispatchModalOpen: boolean = false;
  selectedOrder: OrderDTO | null = null;
  newTrackingNumber: string = '';
  newCarrier: string = 'Cargo Expreso';
  newStatus: string = 'PENDIENTE';
  newCancellationReason: string = '';
  newWhatsappOnly: boolean = false;
  newShippingNotes: string = '';
  dispatchPreviewMessage: string = '';

  // MODAL: Auditoría
  isAuditModalOpen: boolean = false;
  selectedAuditOrder: OrderDTO | null = null;

  currentUser: AuthUser | null = null;

  // ALERTAS DE HANDOFF HUMANO EN TIEMPO REAL (SSE)
  handoffAlerts: HandoffAlertEvent[] = [];
  handoffSseConnected: boolean = false;
  resumingSessionId: string | null = null;
  private handoffSubs: Subscription[] = [];

  constructor(
    @Inject(CHAT_WIDGET_REPOSITORY_PORT) private readonly chatRepo: ChatWidgetRepositoryPort,
    public readonly authService: AuthService,
    private readonly superAdminService: SuperAdminService,
    private readonly handoffSseService: HandoffAlertSseService,
    private readonly marketingAdminService: MarketingAdminService,
    private readonly http: HttpClient
  ) {}

  ngOnInit(): void {
    this.currentUser = this.authService.currentUserValue;

    // Si el usuario es un administrador de tenant específico, fijar su tenant asignado
    if (this.currentUser && !this.authService.isSuperAdmin() && this.currentUser.tenantId) {
      this.tenantId = this.currentUser.tenantId;
    }

    this.loadTenants();
    this.loadAllData();
    this.initHandoffSse();

    // Si es Super Admin, precargar consola global SaaS
    if (this.authService.isSuperAdmin()) {
      this.loadSuperAdminData();
    }
  }

  ngOnDestroy(): void {
    this.stopOrdersAutoRefresh();
    this.handoffSubs.forEach(s => s.unsubscribe());
    this.handoffSubs = [];
    this.handoffSseService.disconnect();
  }

  private initHandoffSse(): void {
    this.handoffSubs.push(
      this.handoffSseService.alerts$.subscribe(alerts => {
        this.handoffAlerts = alerts;
      }),
      this.handoffSseService.connected$.subscribe(connected => {
        this.handoffSseConnected = connected;
      }),
      this.handoffSseService.incomingAlert$.subscribe(alert => {
        this.notify(`Escalamiento comercial: ${alert.customerName} (${alert.reason})`);
      })
    );
    this.handoffSseService.connect(this.tenantId);
  }

  resumeBotFromAlert(alert: HandoffAlertEvent): void {
    this.resumingSessionId = alert.sessionId;
    this.handoffSseService.resumeBot(this.tenantId, alert.sessionId).subscribe({
      next: () => {
        this.resumingSessionId = null;
        this.notify(`Control devuelto al bot para ${alert.customerName}.`);
      },
      error: () => {
        this.resumingSessionId = null;
        this.notify('No se pudo devolver el control al bot. Intenta de nuevo.');
      }
    });
  }

  dismissHandoffAlert(sessionId: string): void {
    this.handoffSseService.dismissAlert(sessionId);
  }

  private startOrdersAutoRefresh(): void {
    this.stopOrdersAutoRefresh();
    this.ordersPollTimer = setInterval(() => {
      if (this.activeSection !== 'pedidos' || this.isDispatchModalOpen || this.isAuditModalOpen) {
        return;
      }
      const prevCount = this.orders.length;
      this.chatRepo.listAdminOrders(this.tenantId).subscribe({
        next: (data) => {
          const fresh = data || [];
          if (fresh.length > prevCount && prevCount > 0) {
            this.notify(`📦 Llegaron ${fresh.length - prevCount} pedido(s) nuevo(s).`);
          }
          this.orders = fresh;
        }
      });
    }, 15000);
  }

  private stopOrdersAutoRefresh(): void {
    if (this.ordersPollTimer) {
      clearInterval(this.ordersPollTimer);
      this.ordersPollTimer = null;
    }
  }

  logout(): void {
    this.authService.logout();
  }

  loadTenants(): void {
    this.chatRepo.getTenants().subscribe({
      next: (tList) => {
        if (tList && tList.length) {
          this.tenants = tList;
          const current = this.tenants.find(t => t.id === this.tenantId);
          if (current) this.activeTenant = current;
        }
      }
    });
  }

  loadAllData(): void {
    this.loading = true;
    this.productCurrentPage = 1;
    this.campaignCurrentPage = 1;
    this.orderCurrentPage = 1;

    // Productos
    this.chatRepo.listAdminProducts(this.tenantId).subscribe({
      next: (data) => {
        this.products = data || [];
        if (!this.selectedSmartLinkSku && this.products.length > 0) {
          this.selectedSmartLinkSku = this.products[0].sku;
          this.updateSmartLink();
        }
        this.loading = false;
      },
      error: () => { this.loading = false; }
    });

    // Reglas
    this.chatRepo.listAdminRules(this.tenantId).subscribe({
      next: (data) => { this.rules = data || []; }
    });

    // Sinónimos
    this.chatRepo.getAdminSynonyms(this.tenantId).subscribe({
      next: (data) => { this.synonyms = data || {}; }
    });

    // Campañas
    this.chatRepo.listAdminCampaigns(this.tenantId).subscribe({
      next: (data) => { this.campaigns = data || []; }
    });

    // Pedidos
    this.chatRepo.listAdminOrders(this.tenantId).subscribe({
      next: (data) => { this.orders = data || []; }
    });

    // Flujo de compra editable
    this.loadCheckoutPrompts();
  }

  loadCheckoutPrompts(): void {
    const headers = new HttpHeaders({ 'X-Tenant-ID': this.tenantId });
    this.http.get<CheckoutPromptDTO[]>(`${environment.apiBaseUrl}/api/v1/admin/checkout-prompts`, { headers }).subscribe({
      next: (data) => { this.checkoutPrompts = data || []; },
      error: () => { this.checkoutPrompts = []; }
    });
  }

  get checkoutPromptGroups(): string[] {
    const groups: string[] = [];
    for (const p of this.checkoutPrompts) {
      const g = p.group || 'General';
      if (!groups.includes(g)) groups.push(g);
    }
    return groups;
  }

  get filteredCheckoutPrompts(): CheckoutPromptDTO[] {
    if (this.checkoutPromptGroupFilter === 'all') {
      return this.checkoutPrompts;
    }
    return this.checkoutPrompts.filter(p => (p.group || 'General') === this.checkoutPromptGroupFilter);
  }

  insertPromptVariable(p: CheckoutPromptDTO, variable: string): void {
    const current = p.promptText || '';
    const sep = current.length > 0 && !current.endsWith(' ') && !current.endsWith('\n') ? ' ' : '';
    p.promptText = `${current}${sep}${variable}`;
  }

  saveCheckoutPrompt(p: CheckoutPromptDTO): void {
    if (!p || !p.stepKey) return;
    this.savingPromptKey = p.stepKey;
    const headers = new HttpHeaders({ 'X-Tenant-ID': this.tenantId });
    this.http.put<CheckoutPromptDTO>(
      `${environment.apiBaseUrl}/api/v1/admin/checkout-prompts/${p.stepKey}`,
      { promptText: p.promptText },
      { headers }
    ).subscribe({
      next: (updated) => {
        const idx = this.checkoutPrompts.findIndex(x => x.stepKey === p.stepKey);
        if (idx >= 0) this.checkoutPrompts[idx] = updated;
        this.savingPromptKey = null;
        this.notify(`Mensaje "${p.label}" guardado en BD.`);
      },
      error: (err) => {
        this.savingPromptKey = null;
        this.notify(err?.error?.message || 'No se pudo guardar el mensaje del flujo.');
      }
    });
  }

  resetCheckoutPrompt(p: CheckoutPromptDTO): void {
    if (!p || !p.stepKey) return;
    this.savingPromptKey = p.stepKey;
    const headers = new HttpHeaders({ 'X-Tenant-ID': this.tenantId });
    this.http.post<CheckoutPromptDTO>(
      `${environment.apiBaseUrl}/api/v1/admin/checkout-prompts/${p.stepKey}/reset`,
      {},
      { headers }
    ).subscribe({
      next: (restored) => {
        const idx = this.checkoutPrompts.findIndex(x => x.stepKey === p.stepKey);
        if (idx >= 0) this.checkoutPrompts[idx] = restored;
        this.savingPromptKey = null;
        this.notify(`Mensaje "${p.label}" restaurado al valor predeterminado.`);
      },
      error: () => {
        this.savingPromptKey = null;
        this.notify('No se pudo restaurar el mensaje.');
      }
    });
  }

  onTenantChange(newTenantId: string): void {
    this.tenantId = newTenantId;
    const found = this.tenants.find(t => t.id === newTenantId);
    if (found) this.activeTenant = found;
    this.selectedSmartLinkSku = '';
    this.testerResult = null;
    this.loadAllData();
    this.handoffSseService.connect(newTenantId);
    this.notify(`Comercio cambiado a ${this.activeTenant.name}`);
  }

  setSection(
    section:
      | 'catalogo'
      | 'preguntas'
      | 'flujo-compra'
      | 'campanas'
      | 'sinonimos'
      | 'simulador'
      | 'pedidos'
      | 'marketing'
      | 'super-metrics'
      | 'super-tenants'
      | 'super-users'
  ): void {
    if (section.startsWith('super-') && !this.authService.isSuperAdmin()) {
      return;
    }
    this.activeSection = section;
    if (section === 'pedidos') {
      this.startOrdersAutoRefresh();
    } else {
      this.stopOrdersAutoRefresh();
    }
    if (section === 'flujo-compra') {
      this.loadCheckoutPrompts();
    }
    if (section === 'marketing') {
      this.loadMarketingData();
    }
    if (section.startsWith('super-')) {
      this.loadSuperAdminData();
    }
  }

  loadMarketingData(): void {
    this.marketingAdminService.getConfig(this.tenantId).subscribe({
      next: (cfg) => { this.marketingConfig = cfg; },
      error: () => {}
    });
    this.marketingAdminService.listAttributions(this.tenantId).subscribe({
      next: (rows) => { this.marketingAttributions = rows || []; },
      error: () => { this.marketingAttributions = []; }
    });
    this.marketingAdminService.getUsage(this.tenantId).subscribe({
      next: (usage) => { this.tenantUsage = usage; },
      error: () => { this.tenantUsage = null; }
    });
  }

  saveMarketingConfig(): void {
    this.savingMarketing = true;
    this.marketingAdminService.saveConfig(this.tenantId, this.marketingConfig).subscribe({
      next: (saved) => {
        this.marketingConfig = saved;
        this.savingMarketing = false;
        this.notify('Configuración de Marketing y Analítica guardada.');
      },
      error: () => {
        this.savingMarketing = false;
        this.notify('No se pudo guardar la configuración de Marketing.');
      }
    });
  }

  notify(msg: string): void {
    this.noticeMsg = msg;
    this.noticeVisible = true;
    if (this.noticeTimer) clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => {
      this.noticeVisible = false;
    }, 3500);
  }

  // ==========================================
  // PRODUCTOS: ALTA, MODIFICACIÓN, ACTIVACIÓN, ELIMINACIÓN
  // ==========================================
  getEmptyProduct(): ProductDTO {
    return {
      sku: '',
      name: '',
      description: '',
      regularPrice: 0,
      salePrice: 0,
      stock: 0,
      dimensions: '',
      weightLimit: '',
      colors: '',
      category: 'Sillas y Bancos',
      keywords: [],
      images: [],
      realImages: [],
      realVideoUrl: '',
      active: true
    };
  }

  openNewProductModal(): void {
    this.productModalTitle = 'Agregar Producto al Catálogo';
    this.editingProduct = this.getEmptyProduct();
    this.productMediaTab = 'catalog';
    this.prodKeywordsText = '';
    this.prodImagesText = '';
    this.prodRealImagesText = '';
    this.prodRealVideoUrl = '';
    this.videoUploadError = '';
    this.isProductModalOpen = true;
  }

  openEditProductModal(p: ProductDTO): void {
    this.productModalTitle = `Editar Producto: ${p.sku}`;
    this.editingProduct = { ...p };
    this.productMediaTab = 'catalog';
    this.prodKeywordsText = (p.keywords || []).join(', ');
    this.prodImagesText = (p.images || []).join('\n');
    this.prodRealImagesText = (p.realImages || []).slice(0, 3).join('\n');
    this.prodRealVideoUrl = p.realVideoUrl || '';
    this.videoUploadError = '';
    this.isProductModalOpen = true;
  }

  closeProductModal(): void {
    this.isProductModalOpen = false;
  }

  saveProductForm(): void {
    if (!this.editingProduct.sku || !this.editingProduct.name) {
      alert('Por favor ingrese el SKU y el nombre del producto.');
      return;
    }

    const keywords = this.prodKeywordsText
      .split(',')
      .map(k => k.trim())
      .filter(Boolean);

    const images = this.prodImagesText
      .split('\n')
      .map(img => img.trim())
      .filter(Boolean);

    const realImages = this.prodRealImagesText
      .split('\n')
      .map(img => img.trim())
      .filter(Boolean)
      .slice(0, 3);

    const toSave: ProductDTO = {
      ...this.editingProduct,
      sku: this.editingProduct.sku.trim().toUpperCase(),
      description: (this.editingProduct.description || '').trim(),
      keywords,
      images: images.length ? images : (this.editingProduct.images || []),
      realImages,
      realVideoUrl: this.prodRealVideoUrl.trim() || undefined
    };

    this.chatRepo.saveProduct(this.tenantId, toSave).subscribe({
      next: (saved) => {
        this.closeProductModal();
        this.loadAllData();
        this.notify(`Producto ${saved.sku} guardado exitosamente.`);
      }
    });
  }

  // ==========================================
  // CARGA DE IMÁGENES (FILE SYSTEM, PREVIEW Y DATA-URL)
  // ==========================================
  get productImagesList(): string[] {
    if (!this.prodImagesText) return [];
    return this.prodImagesText
      .split('\n')
      .map(url => url.trim())
      .filter(Boolean);
  }

  onImageFilesSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) return;
    this.readAndAppendImageFiles(Array.from(input.files));
    input.value = '';
  }

  onFileDrop(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingFile = false;
    if (event.dataTransfer && event.dataTransfer.files && event.dataTransfer.files.length > 0) {
      this.readAndAppendImageFiles(Array.from(event.dataTransfer.files));
    }
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingFile = true;
  }

  onDragLeave(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingFile = false;
  }

  private readAndAppendImageFiles(files: File[]): void {
    const imageFiles = files.filter(f => f.type.startsWith('image/'));
    if (imageFiles.length === 0) {
      alert('Por favor selecciona archivos de imagen válidos (PNG, JPG, WEBP, GIF, etc.)');
      return;
    }

    const currentUrls = [...this.productImagesList];
    if (currentUrls.length >= 5) {
      this.notify('Este producto ya cuenta con el máximo de 5 imágenes permitidas.');
      return;
    }

    const availableSlots = 5 - currentUrls.length;
    const filesToUpload = imageFiles.slice(0, availableSlots);
    if (imageFiles.length > availableSlots) {
      this.notify(`Solo se procesarán ${availableSlots} imagen(es) para respetar el límite de 5 fotos por producto.`);
    }

    this.isUploadingImages = true;
    this.uploadStatusMessage = `Subiendo ${filesToUpload.length} imagen(es) a Cloudinary (/smak/products)...`;

    const baseUrl = environment.apiBaseUrl || '';
    const uploadEndpoint = `${baseUrl}/api/v1/images/upload`;

    let completed = 0;
    filesToUpload.forEach((file, idx) => {
      const formData = new FormData();
      formData.append('file', file);
      formData.append('sku', this.editingProduct.sku || 'prod');
      formData.append('index', String(currentUrls.length + idx));
      formData.append('folder', 'products');

      this.http.post<any>(uploadEndpoint, formData).subscribe({
        next: (res) => {
          completed++;
          if (res && res.url) {
            currentUrls.push(res.url);
            this.prodImagesText = currentUrls.join('\n');
          }
          if (completed === filesToUpload.length) {
            this.isUploadingImages = false;
            this.uploadStatusMessage = '';
            this.notify(`${filesToUpload.length} imagen(es) subida(s) a Cloudinary (/smak/products).`);
          }
        },
        error: (err) => {
          console.warn('Error al subir a Cloudinary, guardando como respaldo local:', err);
          const reader = new FileReader();
          reader.onload = (e) => {
            completed++;
            if (e.target?.result) {
              currentUrls.push(e.target.result as string);
              this.prodImagesText = currentUrls.join('\n');
            }
            if (completed === filesToUpload.length) {
              this.isUploadingImages = false;
              this.uploadStatusMessage = '';
              this.notify('Imagen(es) cargada(s) en modo contingencia local.');
            }
          };
          reader.readAsDataURL(file);
        }
      });
    });
  }

  removeProductImage(index: number): void {
    const currentUrls = [...this.productImagesList];
    if (index >= 0 && index < currentUrls.length) {
      currentUrls.splice(index, 1);
      this.prodImagesText = currentUrls.join('\n');
      this.notify('Imagen eliminada de la lista.');
    }
  }

  clearAllProductImages(): void {
    if (confirm('¿Deseas quitar todas las imágenes de catálogo vinculadas a este producto?')) {
      this.prodImagesText = '';
    }
  }

  // ==========================================
  // FOTOS REALES DEL PRODUCTO (MÁX. 3 -> CLOUDINARY /{tenant}/products/real)
  // ==========================================
  get productRealImagesList(): string[] {
    if (!this.prodRealImagesText) return [];
    return this.prodRealImagesText
      .split('\n')
      .map(url => url.trim())
      .filter(Boolean)
      .slice(0, 3);
  }

  onRealImageFilesSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) return;
    this.uploadRealPhotoFiles(Array.from(input.files));
    input.value = '';
  }

  onRealFileDrop(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingRealFile = false;
    if (event.dataTransfer?.files?.length) {
      this.uploadRealPhotoFiles(Array.from(event.dataTransfer.files));
    }
  }

  onRealDragOver(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingRealFile = true;
  }

  onRealDragLeave(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingRealFile = false;
  }

  private uploadRealPhotoFiles(files: File[]): void {
    const imageFiles = files.filter(f => f.type.startsWith('image/'));
    if (imageFiles.length === 0) {
      this.notify('Selecciona archivos de imagen válidos (JPG, PNG, WEBP).');
      return;
    }

    const currentUrls = [...this.productRealImagesList];
    if (currentUrls.length >= 3) {
      this.notify('Límite alcanzado: máximo 3 fotos reales por producto.');
      return;
    }

    const availableSlots = 3 - currentUrls.length;
    const filesToUpload = imageFiles.slice(0, availableSlots);
    const sku = (this.editingProduct.sku || 'prod').trim().toUpperCase();
    const baseUrl = environment.apiBaseUrl || '';
    const endpoint = `${baseUrl}/api/v1/images/upload-real`;

    this.isUploadingRealImages = true;
    this.realUploadStatusMessage = `Subiendo ${filesToUpload.length} foto(s) real(es) a Cloudinary...`;

    let completed = 0;
    filesToUpload.forEach((file, offset) => {
      const slotIndex = currentUrls.length + offset;
      const formData = new FormData();
      formData.append('file', file);
      formData.append('sku', sku);
      formData.append('index', String(slotIndex));

      this.http.post<{ url: string }>(endpoint, formData, {
        headers: { 'X-Tenant-ID': this.tenantId }
      }).subscribe({
        next: (res) => {
          completed++;
          if (res?.url) {
            currentUrls.push(res.url);
            this.prodRealImagesText = currentUrls.slice(0, 3).join('\n');
          }
          if (completed === filesToUpload.length) {
            this.isUploadingRealImages = false;
            this.realUploadStatusMessage = '';
            this.notify(`${filesToUpload.length} foto(s) real(es) subida(s) a Cloudinary.`);
          }
        },
        error: () => {
          completed++;
          if (completed === filesToUpload.length) {
            this.isUploadingRealImages = false;
            this.realUploadStatusMessage = '';
            this.notify('Error subiendo foto real a Cloudinary.');
          }
        }
      });
    });
  }

  removeRealProductImage(index: number): void {
    const list = [...this.productRealImagesList];
    if (index >= 0 && index < list.length) {
      list.splice(index, 1);
      this.prodRealImagesText = list.join('\n');
      this.notify('Foto real eliminada.');
    }
  }

  clearAllRealProductImages(): void {
    if (confirm('¿Quitar todas las fotos reales de este producto?')) {
      this.prodRealImagesText = '';
    }
  }

  // ==========================================
  // VIDEO REAL DEL PRODUCTO (MÁX. 1, <= 16 MB -> CLOUDINARY /{tenant}/products/videos)
  // ==========================================
  onVideoFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) return;
    this.uploadRealVideoFile(input.files[0]);
    input.value = '';
  }

  onVideoFileDrop(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingVideoFile = false;
    if (event.dataTransfer?.files?.length) {
      this.uploadRealVideoFile(event.dataTransfer.files[0]);
    }
  }

  onVideoDragOver(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingVideoFile = true;
  }

  onVideoDragLeave(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingVideoFile = false;
  }

  private uploadRealVideoFile(file: File): void {
    this.videoUploadError = '';
    const maxBytes = 16 * 1024 * 1024;
    if (file.size > maxBytes) {
      this.videoUploadError = 'El video supera el límite de 16 MB compatible con WhatsApp Cloud API.';
      return;
    }
    const lowerName = file.name.toLowerCase();
    const isVideo = file.type.startsWith('video/')
      || lowerName.endsWith('.mp4') || lowerName.endsWith('.mov') || lowerName.endsWith('.webm');
    if (!isVideo) {
      this.videoUploadError = 'Formato no válido. Selecciona un archivo MP4, MOV o WEBM.';
      return;
    }

    const sku = (this.editingProduct.sku || 'prod').trim().toUpperCase();
    const baseUrl = environment.apiBaseUrl || '';
    const endpoint = `${baseUrl}/api/v1/images/upload-video`;

    const formData = new FormData();
    formData.append('file', file);
    formData.append('sku', sku);

    this.isUploadingVideo = true;
    this.videoUploadStatusMessage = 'Subiendo y optimizando video MP4 (H.264/AAC) en Cloudinary...';

    this.http.post<{ url: string }>(endpoint, formData, {
      headers: { 'X-Tenant-ID': this.tenantId }
    }).subscribe({
      next: (res) => {
        this.isUploadingVideo = false;
        this.videoUploadStatusMessage = '';
        if (res?.url) {
          this.prodRealVideoUrl = res.url;
          this.notify('Video real subido y optimizado en Cloudinary.');
        }
      },
      error: (err) => {
        this.isUploadingVideo = false;
        this.videoUploadStatusMessage = '';
        this.videoUploadError = err?.error?.error || 'Error subiendo video a Cloudinary.';
      }
    });
  }

  removeRealProductVideo(): void {
    if (confirm('¿Eliminar el video real vinculado a este producto?')) {
      this.prodRealVideoUrl = '';
      this.notify('Video real removido del producto.');
    }
  }

  toggleProductActive(p: ProductDTO): void {
    const updated: ProductDTO = { ...p, active: !p.active };
    this.chatRepo.saveProduct(this.tenantId, updated).subscribe({
      next: () => {
        p.active = updated.active;
        this.notify(`Producto ${p.sku} ${p.active ? 'activado' : 'desactivado'}.`);
      }
    });
  }

  deleteProduct(p: ProductDTO): void {
    if (confirm(`¿Estás seguro de eliminar el producto ${p.sku} (${p.name}) del catálogo?`)) {
      this.chatRepo.deleteProduct(this.tenantId, p.id || p.sku).subscribe({
        next: () => {
          this.loadAllData();
          this.notify(`Producto ${p.sku} eliminado.`);
        }
      });
    }
  }

  // Getters y Métodos de Paginación de Productos (15, 30, 50)
  get filteredProducts(): ProductDTO[] {
    let list = this.products || [];

    if (this.productStatusFilter === 'active') {
      list = list.filter(p => p.active !== false);
    } else if (this.productStatusFilter === 'inactive') {
      list = list.filter(p => p.active === false);
    }

    if (this.productStockFilter === 'in_stock') {
      list = list.filter(p => (p.stock || 0) > 0);
    } else if (this.productStockFilter === 'out_of_stock') {
      list = list.filter(p => !p.stock || p.stock === 0);
    }

    if (this.productSearchQuery.trim()) {
      const q = this.productSearchQuery.toLowerCase().trim();
      list = list.filter(p =>
        (p.name && p.name.toLowerCase().includes(q)) ||
        (p.sku && p.sku.toLowerCase().includes(q)) ||
        (p.category && p.category.toLowerCase().includes(q)) ||
        (p.colors && p.colors.toLowerCase().includes(q)) ||
        (p.keywords && p.keywords.some(k => k.toLowerCase().includes(q)))
      );
    }
    return list;
  }

  get totalProductPages(): number {
    return Math.max(1, Math.ceil(this.filteredProducts.length / this.productPageSize));
  }

  get pagedProducts(): ProductDTO[] {
    if (this.productCurrentPage > this.totalProductPages) {
      this.productCurrentPage = this.totalProductPages;
    }
    const start = (this.productCurrentPage - 1) * this.productPageSize;
    return this.filteredProducts.slice(start, start + this.productPageSize);
  }

  get productPaginationInfo(): { start: number; end: number; total: number } {
    const total = this.filteredProducts.length;
    if (total === 0) return { start: 0, end: 0, total: 0 };
    const start = (this.productCurrentPage - 1) * this.productPageSize + 1;
    const end = Math.min(start + this.productPageSize - 1, total);
    return { start, end, total };
  }

  goToProductPage(page: number): void {
    if (page >= 1 && page <= this.totalProductPages) {
      this.productCurrentPage = page;
    }
  }

  setProductPageSize(size: any): void {
    this.productPageSize = Number(size);
    this.productCurrentPage = 1;
  }

  onProductFilterChange(): void {
    this.productCurrentPage = 1;
  }

  // ==========================================
  // PREGUNTAS Y REGLAS (Q&A / REGLAS DEL BOT)
  // ==========================================
  getEmptyRule(): RuleDTO {
    return {
      name: '',
      category: 'Inventario',
      type: 'static',
      enabled: true,
      trainingPhrases: [],
      response: '',
      responseInStock: '',
      responseOutOfStock: '',
      responseNotFound: ''
    };
  }

  get filteredRules(): RuleDTO[] {
    if (this.ruleCategoryFilter === 'all') return this.rules;
    return this.rules.filter(r => r.category === this.ruleCategoryFilter);
  }

  setRuleCategoryFilter(cat: string): void {
    this.ruleCategoryFilter = cat;
  }

  openNewRuleModal(): void {
    this.ruleModalTitle = 'Crear Pregunta / Regla Automatizada';
    this.editingRule = this.getEmptyRule();
    this.rulePhrasesText = '';
    this.isRuleModalOpen = true;
  }

  openEditRuleModal(rule: RuleDTO): void {
    this.ruleModalTitle = `Editar Regla: ${rule.name}`;
    this.editingRule = { ...rule };
    this.rulePhrasesText = (rule.trainingPhrases || []).join('\n');
    this.isRuleModalOpen = true;
  }

  closeRuleModal(): void {
    this.isRuleModalOpen = false;
  }

  saveRuleForm(): void {
    if (!this.editingRule.name) {
      alert('Ingrese un nombre descriptivo para la regla.');
      return;
    }

    const phrases = this.rulePhrasesText
      .split(/[\n,]/)
      .map(p => p.trim())
      .filter(Boolean);

    const toSave: RuleDTO = {
      ...this.editingRule,
      trainingPhrases: phrases
    };

    this.chatRepo.saveRule(this.tenantId, toSave).subscribe({
      next: () => {
        this.closeRuleModal();
        this.loadAllData();
        this.notify(`Regla "${toSave.name}" guardada con éxito.`);
      }
    });
  }

  toggleRule(rule: RuleDTO): void {
    if (rule.id) {
      this.chatRepo.toggleRule(this.tenantId, rule.id).subscribe({
        next: () => {
          rule.enabled = !rule.enabled;
          this.notify(`Regla "${rule.name}" ${rule.enabled ? 'activada' : 'desactivada'}.`);
        }
      });
    }
  }

  deleteRule(rule: RuleDTO): void {
    if (confirm(`¿Eliminar la regla "${rule.name}" del bot?`)) {
      if (rule.id) {
        this.chatRepo.deleteRule(this.tenantId, rule.id).subscribe({
          next: () => {
            this.loadAllData();
            this.notify(`Regla "${rule.name}" eliminada.`);
          }
        });
      }
    }
  }

  // ==========================================
  // SINÓNIMOS (DICCIONARIO DINÁMICO)
  // ==========================================
  get synonymKeys(): string[] {
    return Object.keys(this.synonyms || {});
  }

  openNewSynonymModal(): void {
    this.newSynConcept = '';
    this.newSynWords = '';
    this.isSynonymModalOpen = true;
  }

  closeSynonymModal(): void {
    this.isSynonymModalOpen = false;
  }

  saveSynonymGroupForm(): void {
    const concept = this.newSynConcept.trim().toLowerCase();
    const words = this.newSynWords.split(',').map(w => w.trim()).filter(Boolean);
    if (!concept || !words.length) {
      alert('Ingrese el concepto y al menos una palabra sinónima.');
      return;
    }

    this.chatRepo.saveSynonymGroup(this.tenantId, concept, words).subscribe({
      next: () => {
        this.closeSynonymModal();
        this.loadAllData();
        this.notify(`Grupo "${concept}" registrado con ${words.length} sinónimos.`);
      }
    });
  }

  addWordToConcept(concept: string, inputEl: HTMLInputElement): void {
    const word = inputEl.value.trim().toLowerCase();
    if (!word) return;

    const currentWords = this.synonyms[concept] || [];
    if (!currentWords.includes(word)) {
      const updated = [...currentWords, word];
      this.chatRepo.saveSynonymGroup(this.tenantId, concept, updated).subscribe({
        next: () => {
          inputEl.value = '';
          this.synonyms[concept] = updated;
          this.notify(`Sinónimo "${word}" agregado a "${concept}".`);
        }
      });
    }
  }

  removeWordFromConcept(concept: string, word: string): void {
    const currentWords = this.synonyms[concept] || [];
    const updated = currentWords.filter(w => w !== word);
    this.chatRepo.saveSynonymGroup(this.tenantId, concept, updated).subscribe({
      next: () => {
        this.synonyms[concept] = updated;
        this.notify(`Sinónimo eliminado.`);
      }
    });
  }

  deleteSynonymGroup(concept: string): void {
    if (confirm(`¿Eliminar todo el grupo de sinónimos "${concept}"?`)) {
      this.chatRepo.deleteSynonymGroup(this.tenantId, concept).subscribe({
        next: () => {
          this.loadAllData();
          this.notify(`Grupo de sinónimos "${concept}" eliminado.`);
        }
      });
    }
  }

  // ==========================================
  // REDES Y CAMPAÑAS
  // ==========================================
  getEmptyCampaign(): CampaignDTO {
    return {
      platform: 'facebook',
      channel: 'Facebook Ads (CTWA)',
      sku: this.products[0]?.sku || 'SKM-955-CA-NE',
      headline: '',
      url: '',
      description: ''
    };
  }

  openNewCampaignModal(): void {
    this.editingCampaign = this.getEmptyCampaign();
    this.isCampaignModalOpen = true;
  }

  closeCampaignModal(): void {
    this.isCampaignModalOpen = false;
  }

  saveCampaignForm(): void {
    if (!this.editingCampaign.headline || !this.editingCampaign.url) {
      alert('Ingrese el titular y la URL o ID del anuncio.');
      return;
    }

    const urlOrId = this.editingCampaign.url.trim();
    const fbShareMatch = urlOrId.match(/facebook\.com\/share\/p\/([a-zA-Z0-9_\-]+)/i);
    const sourceId = (fbShareMatch && fbShareMatch[1]) ? fbShareMatch[1] : (urlOrId.startsWith('http') ? urlOrId.replace(/^https?:\/\/[^\/]+\//, '') : urlOrId);

    const toSave: CampaignDTO = {
      ...this.editingCampaign,
      sourceId
    };

    this.chatRepo.saveCampaign(this.tenantId, toSave).subscribe({
      next: () => {
        this.closeCampaignModal();
        this.loadAllData();
        this.notify('Campaña vinculada al SKU exitosamente.');
      }
    });
  }

  deleteCampaign(camp: CampaignDTO): void {
    if (confirm(`¿Eliminar el enlace de campaña "${camp.headline}"?`)) {
      if (camp.id) {
        this.chatRepo.deleteCampaign(this.tenantId, camp.id).subscribe({
          next: () => {
            this.loadAllData();
            this.notify('Campaña eliminada.');
          }
        });
      }
    }
  }

  getProductNameForSku(sku: string): string {
    const prod = this.products.find(p => p.sku === sku);
    return prod ? prod.name : 'Producto no encontrado';
  }

  updateSmartLink(): void {
    const sku = this.selectedSmartLinkSku || this.products[0]?.sku || 'SKM-955-CA-NE';
    const msg = `Hola, me interesa el producto [SKU: ${sku}]`;
    this.smartLinkOutput = `https://wa.me/${this.smartLinkPhone}?text=${encodeURIComponent(msg)}`;
  }

  async copySmartLink(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.smartLinkOutput);
      this.notify('¡Enlace wa.me copiado al portapapeles!');
    } catch {
      this.notify('Enlace copiado.');
    }
  }

  async copySkuLink(sku: string): Promise<void> {
    const msg = `Hola, me interesa el producto [SKU: ${sku}]`;
    const link = `https://wa.me/${this.smartLinkPhone}?text=${encodeURIComponent(msg)}`;
    try {
      await navigator.clipboard.writeText(link);
      this.notify(`¡Enlace wa.me copiado para SKU ${sku}!`);
    } catch {
      this.notify(`Enlace copiado para SKU ${sku}.`);
    }
  }

  // Getters y Métodos de Paginación de Campañas (15, 30, 50)
  get filteredCampaigns(): CampaignDTO[] {
    let list = this.campaigns || [];
    if (this.campaignPlatformFilter !== 'all') {
      list = list.filter(c => (c.channel || c.platform || '').toLowerCase().includes(this.campaignPlatformFilter.toLowerCase()));
    }
    if (this.campaignSearchQuery.trim()) {
      const q = this.campaignSearchQuery.toLowerCase().trim();
      list = list.filter(c =>
        (c.headline && c.headline.toLowerCase().includes(q)) ||
        (c.sku && c.sku.toLowerCase().includes(q)) ||
        (c.sourceId && c.sourceId.toLowerCase().includes(q)) ||
        (c.url && c.url.toLowerCase().includes(q)) ||
        (c.description && c.description.toLowerCase().includes(q))
      );
    }
    return list;
  }

  get totalCampaignPages(): number {
    return Math.max(1, Math.ceil(this.filteredCampaigns.length / this.campaignPageSize));
  }

  get pagedCampaigns(): CampaignDTO[] {
    if (this.campaignCurrentPage > this.totalCampaignPages) {
      this.campaignCurrentPage = this.totalCampaignPages;
    }
    const start = (this.campaignCurrentPage - 1) * this.campaignPageSize;
    return this.filteredCampaigns.slice(start, start + this.campaignPageSize);
  }

  get campaignPaginationInfo(): { start: number; end: number; total: number } {
    const total = this.filteredCampaigns.length;
    if (total === 0) return { start: 0, end: 0, total: 0 };
    const start = (this.campaignCurrentPage - 1) * this.campaignPageSize + 1;
    const end = Math.min(start + this.campaignPageSize - 1, total);
    return { start, end, total };
  }

  goToCampaignPage(page: number): void {
    if (page >= 1 && page <= this.totalCampaignPages) {
      this.campaignCurrentPage = page;
    }
  }

  setCampaignPageSize(size: any): void {
    this.campaignPageSize = Number(size);
    this.campaignCurrentPage = 1;
  }

  onCampaignFilterChange(): void {
    this.campaignCurrentPage = 1;
  }

  // ==========================================
  // PROBADOR EN VIVO (SIMULATOR SANDBOX)
  // ==========================================
  runSimulator(): void {
    const query = this.testerInput.trim();
    if (!query) return;

    this.isTesting = true;
    this.chatRepo.testSimulator(this.tenantId, query).subscribe({
      next: (res) => {
        this.testerResult = {
          rule: res.detectedRule,
          sku: res.detectedSku,
          text: res.replyText
        };
        this.isTesting = false;
      },
      error: () => {
        this.isTesting = false;
      }
    });
  }

  // ==========================================
  // PEDIDOS CONFIRMADOS DESDE EL CHAT
  // ==========================================
  openDispatchModal(order: OrderDTO): void {
    this.selectedOrder = order;
    // B1: La guía inicia vacía si no ha sido asignada manualmente
    this.newTrackingNumber = order.trackingNumber || '';
    // B4: Empresa de envíos fija en Cargo Expreso
    this.newCarrier = 'Cargo Expreso';
    // B2: Abrir con el estado actual (Pendiente de despacho por defecto)
    this.newStatus = order.status || 'PENDIENTE';
    this.newCancellationReason = order.cancellationReason || '';
    // B5: Observación de solo llamadas por WhatsApp
    this.newWhatsappOnly = !!order.whatsappOnly;
    this.newShippingNotes = order.shippingNotes || (order.whatsappOnly ? 'Solo recibe llamadas por WhatsApp' : '');
    this.updateDispatchPreviewMessage();
    this.isDispatchModalOpen = true;
  }

  onWhatsappOnlyToggle(): void {
    if (this.newWhatsappOnly && !this.newShippingNotes.trim()) {
      this.newShippingNotes = 'Solo recibe llamadas por WhatsApp';
    } else if (!this.newWhatsappOnly && this.newShippingNotes.trim() === 'Solo recibe llamadas por WhatsApp') {
      this.newShippingNotes = '';
    }
    this.updateDispatchPreviewMessage();
  }

  updateDispatchPreviewMessage(): void {
    if (!this.selectedOrder) return;
    const guideText = this.newTrackingNumber.trim() || '(Pendiente de asignar)';
    const notesLine = this.newShippingNotes.trim() ? `\nObservación de guía: ${this.newShippingNotes.trim()}` : '';
    const configured = this.checkoutPrompts.find(p => p.stepKey === 'DISPATCH_NOTIFICATION')?.promptText;
    const template = configured || (
      'Hola {nombre}, tu pedido {orden} ha sido despachado por Cargo Expreso.\n' +
      'Número de guía: {guia}.{observacion}\n' +
      'Puedes consultar el estado de tu envío con nosotros en cualquier momento.'
    );
    this.dispatchPreviewMessage = template
      .replace(/\{nombre\}/g, this.selectedOrder.customerName || '')
      .replace(/\{orden\}/g, this.selectedOrder.orderNumber || '')
      .replace(/\{guia\}/g, guideText)
      .replace(/\{observacion\}/g, notesLine);
  }

  get isDispatchSaveDisabled(): boolean {
    if (this.newStatus === 'CANCELADO') {
      return !this.newCancellationReason || this.newCancellationReason.trim().length < 4;
    }
    if (this.newStatus === 'EN_CAMINO') {
      return !this.newTrackingNumber || !this.newTrackingNumber.trim();
    }
    return false;
  }

  closeDispatchModal(): void {
    this.isDispatchModalOpen = false;
    this.selectedOrder = null;
    this.newCancellationReason = '';
    this.newWhatsappOnly = false;
    this.newShippingNotes = '';
  }

  saveDispatch(): void {
    if (!this.selectedOrder || !this.selectedOrder.id) return;

    if (this.newStatus === 'CANCELADO' && (!this.newCancellationReason || this.newCancellationReason.trim().length < 4)) {
      this.notify('Debes indicar el motivo de cancelación (mínimo 4 caracteres).');
      return;
    }

    // B3: Obligar número de guía al marcar como Despachado (EN_CAMINO)
    if (this.newStatus === 'EN_CAMINO' && (!this.newTrackingNumber || !this.newTrackingNumber.trim())) {
      this.notify('Debes ingresar el número de guía de Cargo Expreso para marcar el pedido como Despachado.');
      return;
    }

    this.chatRepo.updateOrderStatus(
      this.tenantId,
      this.selectedOrder.id,
      this.newStatus,
      this.newStatus === 'CANCELADO' ? undefined : this.newTrackingNumber.trim(),
      'Cargo Expreso',
      this.newStatus === 'CANCELADO' ? this.newCancellationReason.trim() : undefined,
      this.newWhatsappOnly,
      this.newShippingNotes.trim()
    ).subscribe({
      next: () => {
        const msg = this.newStatus === 'CANCELADO'
          ? 'Pedido cancelado y motivo guardado en BD.'
          : 'Estado, guía y observaciones del pedido actualizados en BD.';
        this.closeDispatchModal();
        this.loadAllData();
        this.notify(msg);
      },
      error: (err) => {
        this.notify(err?.error?.message || 'No se pudo actualizar el pedido.');
      }
    });
  }

  openAuditModal(order: OrderDTO): void {
    this.selectedAuditOrder = order;
    this.isAuditModalOpen = true;
  }

  closeAuditModal(): void {
    this.isAuditModalOpen = false;
    this.selectedAuditOrder = null;
  }

  // ==========================================
  // TABLA Y PAGINACIÓN: PEDIDOS (15, 30, 50)
  // ==========================================
  get filteredOrders(): OrderDTO[] {
    let list = this.orders || [];
    if (this.orderStatusFilter !== 'all') {
      list = list.filter(o => o.status === this.orderStatusFilter);
    }
    if (this.orderSearchQuery.trim()) {
      const q = this.orderSearchQuery.toLowerCase().trim();
      list = list.filter(o =>
        (o.orderNumber && o.orderNumber.toLowerCase().includes(q)) ||
        (o.customerName && o.customerName.toLowerCase().includes(q)) ||
        (o.recipientName && o.recipientName.toLowerCase().includes(q)) ||
        (o.customerPhone && o.customerPhone.toLowerCase().includes(q)) ||
        (o.productSku && o.productSku.toLowerCase().includes(q)) ||
        (o.productName && o.productName.toLowerCase().includes(q)) ||
        (o.deliveryAddress && o.deliveryAddress.toLowerCase().includes(q)) ||
        (o.cancellationReason && o.cancellationReason.toLowerCase().includes(q)) ||
        (o.trackingNumber && o.trackingNumber.toLowerCase().includes(q))
      );
    }
    return list;
  }

  get totalOrderPages(): number {
    return Math.max(1, Math.ceil(this.filteredOrders.length / this.orderPageSize));
  }

  get pagedOrders(): OrderDTO[] {
    if (this.orderCurrentPage > this.totalOrderPages) {
      this.orderCurrentPage = this.totalOrderPages;
    }
    const start = (this.orderCurrentPage - 1) * this.orderPageSize;
    return this.filteredOrders.slice(start, start + this.orderPageSize);
  }

  get orderPaginationInfo(): { start: number; end: number; total: number } {
    const total = this.filteredOrders.length;
    if (total === 0) return { start: 0, end: 0, total: 0 };
    const start = (this.orderCurrentPage - 1) * this.orderPageSize + 1;
    const end = Math.min(start + this.orderPageSize - 1, total);
    return { start, end, total };
  }

  goToOrderPage(page: number): void {
    if (page >= 1 && page <= this.totalOrderPages) {
      this.orderCurrentPage = page;
    }
  }

  setOrderPageSize(size: any): void {
    this.orderPageSize = Number(size);
    this.orderCurrentPage = 1;
  }

  onOrderFilterChange(): void {
    this.orderCurrentPage = 1;
  }

  // ==========================================
  // HELPER COMÚN DE PÁGINAS NUMÉRICAS
  // ==========================================
  getPageNumbers(currentPage: number, totalPages: number): number[] {
    if (totalPages <= 1) return [1];
    const pages: number[] = [];
    const maxButtons = 5;
    let start = Math.max(1, currentPage - Math.floor(maxButtons / 2));
    let end = start + maxButtons - 1;
    if (end > totalPages) {
      end = totalPages;
      start = Math.max(1, end - maxButtons + 1);
    }
    for (let i = start; i <= end; i++) {
      pages.push(i);
    }
    return pages;
  }

  // ==========================================
  // CONSOLA SUPER ADMIN SAAS
  // ==========================================
  loadSuperAdminData(): void {
    if (!this.authService.isSuperAdmin()) return;
    this.superLoading = true;
    this.superAdminService.getGlobalMetrics().subscribe({
      next: (m) => {
        this.globalMetrics = m;
        this.superLoading = false;
      },
      error: () => { this.superLoading = false; }
    });
    this.superAdminService.listTenants().subscribe({
      next: (list) => { this.superTenants = list || []; }
    });
    this.superAdminService.listUsers().subscribe({
      next: (users) => { this.superUsers = users || []; }
    });
  }

  get filteredSuperTenants(): TenantSummaryDTO[] {
    let list = this.superTenants;
    if (this.superTenantStatusFilter === 'active') {
      list = list.filter(t => t.active);
    } else if (this.superTenantStatusFilter === 'suspended') {
      list = list.filter(t => !t.active);
    }
    const q = this.superTenantSearch.trim().toLowerCase();
    if (q) {
      list = list.filter(t =>
        t.id.toLowerCase().includes(q) ||
        t.name.toLowerCase().includes(q) ||
        (t.businessType || '').toLowerCase().includes(q)
      );
    }
    return list;
  }

  get filteredSuperUsers(): UserSummaryDTO[] {
    let list = this.superUsers;
    if (this.superUserTenantFilter !== 'all') {
      if (this.superUserTenantFilter === 'GLOBAL') {
        list = list.filter(u => u.role === 'ROLE_SUPER_ADMIN');
      } else {
        list = list.filter(u => u.tenantId === this.superUserTenantFilter);
      }
    }
    const q = this.superUserSearch.trim().toLowerCase();
    if (q) {
      list = list.filter(u =>
        u.username.toLowerCase().includes(q) ||
        u.fullName.toLowerCase().includes(q) ||
        (u.tenantName || '').toLowerCase().includes(q)
      );
    }
    return list;
  }

  manageTenantWorkspace(tenantId: string): void {
    this.onTenantChange(tenantId);
    this.activeSection = 'catalogo';
  }

  // --- TENANTS CRUD ---
  getEmptyTenantForm(): UpsertTenantRequest {
    return {
      id: '',
      name: '',
      country: 'HN',
      currency: 'L.',
      phoneContact: '',
      active: true,
      businessType: '',
      botPersona: '',
      scopePolicy: '',
      orderPrefix: '',
      initialAdminUsername: '',
      initialAdminPassword: '',
      initialAdminFullName: ''
    };
  }

  openNewTenantModal(): void {
    this.isEditingTenant = false;
    this.tenantForm = this.getEmptyTenantForm();
    this.tenantFormError = '';
    this.isTenantModalOpen = true;
  }

  openEditTenantModal(t: TenantSummaryDTO): void {
    this.isEditingTenant = true;
    this.tenantForm = {
      id: t.id,
      name: t.name,
      country: t.country || 'HN',
      currency: t.currency || 'L.',
      phoneContact: t.phoneContact || '',
      active: t.active,
      businessType: t.businessType || '',
      botPersona: t.botPersona || '',
      scopePolicy: t.scopePolicy || '',
      orderPrefix: t.orderPrefix || ''
    };
    this.tenantFormError = '';
    this.isTenantModalOpen = true;
  }

  closeTenantModal(): void {
    this.isTenantModalOpen = false;
  }

  saveTenant(): void {
    this.tenantFormError = '';
    if (!this.tenantForm.id?.trim() || !this.tenantForm.name?.trim()) {
      this.tenantFormError = 'El ID (slug) y el nombre del comercio son obligatorios.';
      return;
    }

    const obs = this.isEditingTenant
      ? this.superAdminService.updateTenant(this.tenantForm.id, this.tenantForm)
      : this.superAdminService.createTenant(this.tenantForm);

    obs.subscribe({
      next: () => {
        this.isTenantModalOpen = false;
        this.loadSuperAdminData();
        this.loadTenants();
        this.notify(this.isEditingTenant ? 'Comercio actualizado en PostgreSQL.' : 'Nuevo comercio dado de alta exitosamente.');
      },
      error: (err) => {
        this.tenantFormError = err?.error?.message || err?.error?.error || 'Error guardando el comercio.';
      }
    });
  }

  toggleTenantActive(t: TenantSummaryDTO): void {
    const nextState = !t.active;
    const actionLabel = nextState ? 'activar' : 'suspender (pausará su bot y acceso)';
    if (!confirm(`¿Seguro que deseas ${actionLabel} al comercio "${t.name}"?`)) return;

    this.superAdminService.toggleTenantStatus(t.id, nextState).subscribe({
      next: () => {
        this.loadSuperAdminData();
        this.loadTenants();
        this.notify(`Comercio "${t.name}" ${nextState ? 'activado' : 'suspendido'}.`);
      },
      error: (err) => this.notify(err?.error?.message || 'Error cambiando estado del comercio.')
    });
  }

  // --- WHATSAPP CONFIG POR TENANT ---
  openWhatsAppModal(t: TenantSummaryDTO): void {
    this.waModalTenantId = t.id;
    this.waModalTenantName = t.name;
    this.waFormError = '';
    this.waCurrentView = null;
    this.waForm = { phoneNumberId: '', wabaId: '', accessToken: '', verifyToken: '', appSecret: '' };
    this.isWhatsAppModalOpen = true;

    this.superAdminService.getTenantWhatsApp(t.id).subscribe({
      next: (view) => {
        this.waCurrentView = view;
        this.waForm = {
          phoneNumberId: view.phoneNumberId || '',
          wabaId: view.wabaId || '',
          accessToken: '',
          verifyToken: view.verifyToken || '',
          appSecret: ''
        };
      }
    });
  }

  closeWhatsAppModal(): void {
    this.isWhatsAppModalOpen = false;
  }

  saveWhatsAppConfig(): void {
    this.waFormError = '';
    this.superAdminService.saveTenantWhatsApp(this.waModalTenantId, this.waForm).subscribe({
      next: () => {
        this.isWhatsAppModalOpen = false;
        this.loadSuperAdminData();
        this.notify(`Canal WhatsApp actualizado para ${this.waModalTenantName}.`);
      },
      error: (err) => {
        this.waFormError = err?.error?.message || err?.error?.error || 'Error guardando configuración WhatsApp.';
      }
    });
  }

  // --- USUARIOS CRUD ---
  openNewUserModal(): void {
    this.isEditingUser = false;
    this.editingUserId = null;
    this.userForm = {
      username: '',
      password: '',
      fullName: '',
      role: 'ROLE_TENANT_ADMIN',
      tenantId: this.superTenants[0]?.id || this.tenantId || 'smak',
      active: true
    };
    this.userFormError = '';
    this.isUserModalOpen = true;
  }

  openEditUserModal(u: UserSummaryDTO): void {
    this.isEditingUser = true;
    this.editingUserId = u.id;
    this.userForm = {
      username: u.username,
      password: '',
      fullName: u.fullName,
      role: u.role,
      tenantId: u.tenantId || (this.superTenants[0]?.id || 'smak'),
      active: u.active
    };
    this.userFormError = '';
    this.isUserModalOpen = true;
  }

  closeUserModal(): void {
    this.isUserModalOpen = false;
  }

  saveUser(): void {
    this.userFormError = '';
    if (!this.userForm.fullName.trim()) {
      this.userFormError = 'El nombre completo es obligatorio.';
      return;
    }

    const assignedTenant = this.userForm.role === 'ROLE_SUPER_ADMIN' ? null : this.userForm.tenantId;

    if (this.isEditingUser && this.editingUserId) {
      this.superAdminService.updateUser(this.editingUserId, {
        fullName: this.userForm.fullName.trim(),
        role: this.userForm.role,
        tenantId: assignedTenant,
        active: this.userForm.active
      }).subscribe({
        next: () => {
          this.isUserModalOpen = false;
          this.loadSuperAdminData();
          this.notify('Usuario actualizado correctamente.');
        },
        error: (err) => {
          this.userFormError = err?.error?.message || err?.error?.error || 'Error actualizando usuario.';
        }
      });
    } else {
      if (!this.userForm.username.trim() || this.userForm.password.trim().length < 8) {
        this.userFormError = 'El username es obligatorio y la contraseña debe tener al menos 8 caracteres.';
        return;
      }
      this.superAdminService.createUser({
        username: this.userForm.username.trim(),
        password: this.userForm.password.trim(),
        fullName: this.userForm.fullName.trim(),
        role: this.userForm.role,
        tenantId: assignedTenant,
        active: this.userForm.active
      }).subscribe({
        next: () => {
          this.isUserModalOpen = false;
          this.loadSuperAdminData();
          this.notify('Usuario creado y encriptado con BCrypt en PostgreSQL.');
        },
        error: (err) => {
          this.userFormError = err?.error?.message || err?.error?.error || 'Error creando usuario.';
        }
      });
    }
  }

  toggleUserActive(u: UserSummaryDTO): void {
    this.superAdminService.toggleUserStatus(u.id, !u.active).subscribe({
      next: () => {
        this.loadSuperAdminData();
        this.notify(`Usuario "${u.username}" ${!u.active ? 'activado' : 'desactivado'}.`);
      },
      error: (err) => this.notify(err?.error?.message || 'No se pudo cambiar el estado del usuario.')
    });
  }

  deleteUser(u: UserSummaryDTO): void {
    if (!confirm(`¿Eliminar permanentemente al usuario "${u.username}" (${u.fullName})?`)) return;
    this.superAdminService.deleteUser(u.id).subscribe({
      next: () => {
        this.loadSuperAdminData();
        this.notify(`Usuario "${u.username}" eliminado.`);
      },
      error: (err) => this.notify(err?.error?.message || 'No se pudo eliminar el usuario.')
    });
  }

  // --- RESET PASSWORD (SUPER ADMIN) ---
  openResetPwdModal(u: UserSummaryDTO): void {
    this.resetPwdUser = u;
    this.resetPwdValue = '';
    this.resetPwdError = '';
    this.isResetPwdModalOpen = true;
  }

  closeResetPwdModal(): void {
    this.isResetPwdModalOpen = false;
  }

  submitResetPwd(): void {
    this.resetPwdError = '';
    if (!this.resetPwdUser || this.resetPwdValue.trim().length < 8) {
      this.resetPwdError = 'La nueva contraseña debe tener al menos 8 caracteres.';
      return;
    }
    this.superAdminService.resetUserPassword(this.resetPwdUser.id, this.resetPwdValue.trim()).subscribe({
      next: (res) => {
        this.isResetPwdModalOpen = false;
        this.notify(res.message || 'Contraseña restablecida.');
      },
      error: (err) => {
        this.resetPwdError = err?.error?.message || err?.error?.error || 'Error restableciendo contraseña.';
      }
    });
  }

  // --- CAMBIAR MI CONTRASEÑA (CUALQUIER USUARIO AUTENTICADO) ---
  openChangeMyPwdModal(): void {
    this.myCurrentPwd = '';
    this.myNewPwd = '';
    this.myConfirmPwd = '';
    this.myPwdError = '';
    this.isChangeMyPwdModalOpen = true;
  }

  closeChangeMyPwdModal(): void {
    this.isChangeMyPwdModalOpen = false;
  }

  submitChangeMyPwd(): void {
    this.myPwdError = '';
    if (!this.myCurrentPwd || this.myNewPwd.trim().length < 8) {
      this.myPwdError = 'La contraseña nueva debe tener al menos 8 caracteres.';
      return;
    }
    if (this.myNewPwd !== this.myConfirmPwd) {
      this.myPwdError = 'Las nuevas contraseñas no coinciden.';
      return;
    }
    this.authService.changePassword(this.myCurrentPwd, this.myNewPwd.trim()).subscribe({
      next: (res) => {
        this.isChangeMyPwdModalOpen = false;
        this.notify(res.message || 'Contraseña actualizada correctamente.');
      },
      error: (err) => {
        this.myPwdError = typeof err === 'string' ? err : 'No se pudo actualizar la contraseña.';
      }
    });
  }
}
