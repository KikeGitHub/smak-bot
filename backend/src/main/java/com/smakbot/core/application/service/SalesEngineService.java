package com.smakbot.core.application.service;

import com.smakbot.core.application.engine.GoogleMapsUrlResolver;
import com.smakbot.core.application.engine.HondurasDeliveryPolicy;
import com.smakbot.core.application.engine.HondurasOrderValidator;
import com.smakbot.core.application.engine.Money;
import com.smakbot.core.application.engine.TenantStrategyResolver;
import com.smakbot.core.domain.exception.ResourceNotFoundException;
import com.smakbot.core.domain.model.*;
import com.smakbot.core.domain.ports.in.ProcessMessageUseCase;
import com.smakbot.core.domain.ports.out.*;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.AssistantDecision;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.CampaignContext;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.DraftUpdate;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.MessageIntent;
import com.smakbot.core.domain.ports.out.AiSalesAssistantPort.RuleContext;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataBotRuleRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataCampaignRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataSynonymRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Orquestador comercial central impulsado por IA (gpt-4o-mini) con validación determinista
 * paso a paso para Honduras, inventario en tiempo real, trazabilidad/cancelación con motivo
 * y consulta estricta desde PostgreSQL.
 */
@Service
public class SalesEngineService implements ProcessMessageUseCase {

    private static final Logger log = LoggerFactory.getLogger(SalesEngineService.class);

    private static final Set<String> RESET_COMMANDS = Set.of(
            "reiniciar", "reinicia", "renicia", "reniciar", "reset", "menu", "inicio", "empezar de nuevo", "volver a empezar", "reinicio"
    );

    private static final Pattern ORDER_OR_TRACKING_CODE = Pattern.compile(
            "\\b([A-Z]{2,6}-ORD-\\d+|CAEX-[A-Z0-9-]+)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern STANDALONE_QTY_DIGITS = Pattern.compile("(?:^|\\s)(\\d{1,3})(?=\\s|$)");

    private final TenantRepositoryPort tenantRepo;
    private final ProductRepositoryPort productRepo;
    private final OrderRepositoryPort orderRepo;
    private final ChatSessionRepositoryPort sessionRepo;
    private final AiSalesAssistantPort aiAssistant;
    private final SpringDataBotRuleRepository botRuleRepo;
    private final SpringDataCampaignRepository campaignRepo;
    private final SpringDataSynonymRepository synonymRepo;
    private final CheckoutPromptService checkoutPromptService;
    private PlatformTransactionManager transactionManager;
    private HumanHandoffNotifierService humanHandoffNotifier;
    private TenantStrategyResolver strategyResolver = TenantStrategyResolver.defaultResolver();

    @Autowired(required = false)
    public void setStrategyResolver(TenantStrategyResolver strategyResolver) {
        if (strategyResolver != null) {
            this.strategyResolver = strategyResolver;
        }
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    @Autowired(required = false)
    public void setHumanHandoffNotifier(HumanHandoffNotifierService humanHandoffNotifier) {
        this.humanHandoffNotifier = humanHandoffNotifier;
    }

    @Autowired
    public SalesEngineService(
            TenantRepositoryPort tenantRepo,
            ProductRepositoryPort productRepo,
            OrderRepositoryPort orderRepo,
            ChatSessionRepositoryPort sessionRepo,
            AiSalesAssistantPort aiAssistant,
            SpringDataBotRuleRepository botRuleRepo,
            SpringDataCampaignRepository campaignRepo,
            SpringDataSynonymRepository synonymRepo,
            CheckoutPromptService checkoutPromptService
    ) {
        this.tenantRepo = tenantRepo;
        this.productRepo = productRepo;
        this.orderRepo = orderRepo;
        this.sessionRepo = sessionRepo;
        this.aiAssistant = aiAssistant;
        this.botRuleRepo = botRuleRepo;
        this.campaignRepo = campaignRepo;
        this.synonymRepo = synonymRepo;
        this.checkoutPromptService = checkoutPromptService;
    }

    /** Constructor alternativo para pruebas unitarias sin repositorios JPA opcionales. */
    public SalesEngineService(
            TenantRepositoryPort tenantRepo,
            ProductRepositoryPort productRepo,
            OrderRepositoryPort orderRepo,
            ChatSessionRepositoryPort sessionRepo,
            AiSalesAssistantPort aiAssistant
    ) {
        this(tenantRepo, productRepo, orderRepo, sessionRepo, aiAssistant, null, null, null, null);
    }

    @Override
    @Transactional
    public BotReply process(IncomingMessage msg) {
        TurnProgressPublisher.emit("analyzing", "Analizando tu consulta...");
        String tenantId = msg.tenantId();
        Tenant tenant = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant no encontrado: " + tenantId));

        if (!tenant.active()) {
            return BotReply.text("Este asistente comercial se encuentra temporalmente inactivo. Por favor intenta más tarde.")
                    .build(CheckoutStep.IDLE);
        }

        TenantCommercialPolicyPort policy = strategyResolver.policyFor(tenant);
        TenantOrderValidatorPort validator = strategyResolver.validatorFor(tenant);

        List<Product> catalog = productRepo.findActiveByTenant(tenantId);
        String sessionId = msg.sessionId();
        ChatSession session = sessionRepo.findById(sessionId)
                .orElseGet(() -> new ChatSession(sessionId, tenantId, msg.channel()));

        session.setLastInteraction(OffsetDateTime.now());
        healPollutedCheckoutDraft(session, catalog);
        CheckoutDraft initialDraftSnapshot = session.getCheckout();
        CheckoutStep prevStep = session.getStep() != null ? session.getStep() : CheckoutStep.IDLE;

        String rawText = msg.text() != null ? msg.text().trim() : "";
        String normText = normalizeCommand(rawText);

        // Resolución automática de enlaces de Google Maps (maps.app.goo.gl, goo.gl/maps, etc.) a ubicación GPS y dirección
        GeoLocation effectiveLocation = msg.location();
        if (effectiveLocation == null && GoogleMapsUrlResolver.containsGoogleMapsUrl(rawText)) {
            effectiveLocation = GoogleMapsUrlResolver.resolve(rawText).orElse(null);
        }
        IncomingMessage effectiveMsg = (effectiveLocation != null && msg.location() == null)
                ? new IncomingMessage(msg.tenantId(), msg.channel(), msg.customerId(), msg.text(), effectiveLocation, msg.clientIp())
                : msg;

        // 1. Comandos globales deterministas de reinicio / menú
        if (RESET_COMMANDS.contains(normText)) {
            session.reset();
            clearHandoffIfPresent(tenantId, sessionId);
            BotReply welcome = buildWelcomeReply(tenant, catalog, true);
            session.addTurn("user", rawText);
            session.addTurn("assistant", welcome.text());
            sessionRepo.save(session);
            return welcome;
        }

        // 2. Si estaba esperando motivo de cancelación de pedido (CANCEL_REASON)
        if (prevStep == CheckoutStep.CANCEL_REASON) {
            return handlePendingCancellationReason(tenantId, msg, session, catalog, rawText, normText);
        }

        // 3. Solicitud explícita de cancelación de pedido registrado (o en paso CONFIRM con datos completos)
        Optional<BotReply> cancellationStart = tryStartOrderCancellation(tenantId, msg, session, prevStep, rawText, normText);
        if (cancellationStart.isPresent()) {
            session.addTurn("user", rawText);
            session.addTurn("assistant", cancellationStart.get().text());
            sessionRepo.save(session);
            return cancellationStart.get();
        }

        // 4. Cancelación simple / desistimiento explícito del checkout en curso ("ya no quiero", "dejalo asi", "mejor no")
        boolean wantsAlternativeModel = containsAny(normText,
                "otro", "otra", "otros", "otras", "modelo", "modelos", "catalogo",
                "ver ", "mostrar", "muestrame", "cambia", "cambiar");
        boolean explicitAbandon = session.inCheckout() && prevStep != CheckoutStep.CONFIRM
                && !wantsAlternativeModel
                && containsAny(normText, "ya no quiero", "ya no lo quiero", "ya no deseo",
                "ya no voy a comprar", "dejalo asi", "olvidalo", "mejor no", "no gracias ya no");
        if (explicitAbandon || (!session.inCheckout() && ("cancelar".equals(normText) || "cancelar pedido".equals(normText) || "cancelar orden".equals(normText)))) {
            session.setCheckout(null);
            session.setStep(CheckoutStep.IDLE);
            if (!explicitAbandon) {
                session.reset();
            }
            String cancelReply = explicitAbandon
                    ? "Entendido, cancelamos el pedido en curso sin problema. Si deseas ver otro modelo o retomar más adelante, escríbeme con confianza."
                    : "Entendido, he reiniciado tu conversación. Si deseas consultar algún producto, ver el catálogo o hacer un pedido, escríbeme con confianza.";
            session.addTurn("user", rawText);
            session.addTurn("assistant", cancelReply);
            sessionRepo.save(session);
            return BotReply.text(cancelReply).build(CheckoutStep.IDLE);
        }

        // 5. Si estaba en modo HUMANO y el usuario retoma el chat, reactivar bot
        if (session.isHuman()) {
            session.setStep(CheckoutStep.IDLE);
            session.setFallbackCount(0);
        }

        // 5b. Manejo determinista del botón "Modificar" / edición de datos desde CONFIRM sin perder el borrador
        Optional<BotReply> modifyReply = tryHandleOrderModification(tenantId, session, prevStep, catalog, rawText, normText, effectiveLocation);
        if (modifyReply.isPresent()) {
            BotReply mod = modifyReply.get();
            String modText = mod.text();
            if (mod.step() == CheckoutStep.HUMAN) {
                Integer qty = extractFirstPositiveInt(rawText);
                triggerHandoffNotification(tenantId, effectiveMsg, session, initialDraftSnapshot,
                        mod.product(), "Mayoreo (>= 5 piezas / >= 2 sets)", qty);
                modText = appendHandoffContactIfMissing(modText, tenantId, tenant, mod.product(), qty, true);
                mod = BotReply.text(modText).product(mod.product()).human(true).build(CheckoutStep.HUMAN);
            }
            session.addTurn("user", rawText);
            session.addTurn("assistant", modText);
            sessionRepo.save(session);
            return mod;
        }

        // 6. Cargar reglas, sinónimos, campañas y órdenes reales DEL CLIENTE desde BD PostgreSQL
        List<RuleContext> activeRules = loadActiveRules(tenantId);
        List<CampaignContext> activeCampaigns = loadActiveCampaigns(tenantId);
        List<Order> customerOrders = loadRelevantOrdersForCustomer(tenantId, session, msg, rawText);

        // 6.0. Saludo puro desde IDLE -> usar plantilla homologada GREETING de BD (Flujo de Compra)
        if (prevStep == CheckoutStep.IDLE && isPureGreeting(normText)) {
            String greet = renderCheckoutPrompt(tenantId, CheckoutPromptService.GREETING,
                    Map.of("negocio", tenant.name() != null ? tenant.name() : ""),
                    "Hola, ¿en qué puedo ayudarte?");
            greet = HondurasDeliveryPolicy.sanitizeCustomerReply(greet);
            session.addTurn("user", rawText);
            session.addTurn("assistant", greet);
            sessionRepo.save(session);
            return BotReply.text(greet).build(CheckoutStep.IDLE);
        }

        // 6a. Capa BD-Primero: detectar fuente/campaña y expandir texto con diccionario de sinónimos de BD
        Optional<Product> campaignProd = matchCampaignProduct(rawText, normText, activeCampaigns, catalog);
        if (campaignProd.isPresent()) {
            session.setSelectedSku(campaignProd.get().sku());
            session.addOfferedSku(campaignProd.get().sku());
        }
        String expandedNormText = expandWithDbSynonyms(normText, activeRules);

        boolean mediaRequestBeforeRules = isRealPhotosQuery(normText) || isVideoQuery(normText)
                || isRealPhotosFollowUp(normText, session, catalog) || isRealVideoFollowUp(normText, session, catalog);

        // 6b. Capa BD-Primero: si coincide con una Pregunta/Regla exacta en BD (bot_rules), responder homologado sin pasar por GPT
        // y si hay checkout activo, continuar sin cortar la captura de nombre/dirección/teléfono.
        Optional<BotReply> dbRuleReply = mediaRequestBeforeRules
                ? Optional.empty()
                : tryMatchDbFaqRule(
                        tenantId, session, prevStep, catalog, activeRules, rawText, normText, expandedNormText, effectiveLocation
                );
        if (dbRuleReply.isPresent()) {
            session.addTurn("user", rawText);
            session.addTurn("assistant", dbRuleReply.get().text());
            sessionRepo.save(session);
            return dbRuleReply.get();
        }

        // 6c. Capa BD-Primero: intención pura de cantidad ("quiero 3", "quiero 3 piezas", "dame 2") -> respuesta 100% homologada
        // usando checkout_prompts de BD y conservando todos los datos ya capturados.
        Optional<BotReply> pureQtyReply = tryHandlePureQuantityIntent(
                tenant, session, prevStep, catalog, rawText, normText, expandedNormText
        );
        if (pureQtyReply.isPresent()) {
            BotReply qtyReply = pureQtyReply.get();
            String qtyText = qtyReply.text();
            if (qtyReply.step() == CheckoutStep.HUMAN) {
                Integer qty = extractFirstPositiveInt(rawText);
                triggerHandoffNotification(tenantId, effectiveMsg, session, initialDraftSnapshot,
                        qtyReply.product(), "Mayoreo (>= 5 piezas / >= 2 sets)", qty);
                qtyText = appendHandoffContactIfMissing(qtyText, tenantId, tenant, qtyReply.product(), qty, true);
                qtyReply = BotReply.text(qtyText).product(qtyReply.product()).human(true).build(CheckoutStep.HUMAN);
            }
            session.addTurn("user", rawText);
            session.addTurn("assistant", qtyText);
            sessionRepo.save(session);
            return qtyReply;
        }

        // 7. Si no hubo match determinista en BD, invocar GPT (gpt-4.1-mini) para respuesta coherente grounded en BD
        AssistantDecision decision = aiAssistant.generateReply(
                tenant,
                catalog,
                activeRules,
                activeCampaigns,
                customerOrders,
                session,
                effectiveMsg
        );

        // 8. Sincronizar SKU seleccionado y categoría en la sesión
        boolean preserveProductForMedia = isRealPhotosQuery(normText)
                || isVideoQuery(normText)
                || isRealPhotosFollowUp(normText, session, catalog)
                || isRealVideoFollowUp(normText, session, catalog)
                || isPhotoQuery(normText);
        Product selectedProduct;
        if (decision.cancelCheckout() && !preserveProductForMedia
                && (decision.selectedSku() == null || decision.selectedSku().isBlank())) {
            selectedProduct = null;
            session.setSelectedSku(null);
        } else {
            Product explicitVisionProduct = resolveExplicitVisionSku(rawText, catalog).orElse(null);
            Product distinctiveNamedProduct = matchDistinctiveProductFromCatalog(
                    normalizeCommand(extractCustomerMessagePart(rawText)), catalog).orElse(null);
            selectedProduct = resolveProductBySku(decision.selectedSku(), catalog)
                    .orElse(explicitVisionProduct);
            // Si el cliente nombró explícitamente otro modelo del catálogo (ej. "de la miles", "la wynn gris")
            // y el LLM dejó el SKU anterior de la sesión, priorizar el modelo recién nombrado por el cliente.
            if (distinctiveNamedProduct != null
                    && (selectedProduct == null
                        || (selectedProduct.sku().equalsIgnoreCase(session.getSelectedSku())
                            && !distinctiveNamedProduct.sku().equalsIgnoreCase(selectedProduct.sku())))) {
                selectedProduct = distinctiveNamedProduct;
            }
            if (selectedProduct == null) {
                selectedProduct = resolveProductBySku(session.getSelectedSku(), catalog).orElse(null);
            }
            if (explicitVisionProduct != null && (decision.selectedSku() == null || decision.selectedSku().isBlank())) {
                selectedProduct = explicitVisionProduct;
            }
            if (selectedProduct == null && session.getCheckout() != null) {
                selectedProduct = resolveProductBySku(session.getCheckout().productSku, catalog).orElse(null);
            }
            if (selectedProduct == null) {
                selectedProduct = matchProductFromCatalog(normText, catalog).orElse(null);
            }
            if (selectedProduct == null && decision.replyText() != null) {
                selectedProduct = matchProductFromCatalog(normalizeCommand(decision.replyText()), catalog).orElse(null);
            }
            if (selectedProduct == null && session.getOfferedSkus() != null && !session.getOfferedSkus().isEmpty()) {
                for (int i = session.getOfferedSkus().size() - 1; i >= 0; i--) {
                    String lastSku = session.getOfferedSkus().get(i);
                    Optional<Product> p = resolveProductBySku(lastSku, catalog);
                    if (p.isPresent()) {
                        selectedProduct = p.get();
                        break;
                    }
                }
            }
            if (selectedProduct == null && session.getHistory() != null && !session.getHistory().isEmpty()) {
                for (int i = session.getHistory().size() - 1; i >= 0; i--) {
                    ConversationTurn turn = session.getHistory().get(i);
                    if (turn.content() != null) {
                        Optional<Product> p = matchProductFromCatalog(normalizeCommand(turn.content()), catalog);
                        if (p.isPresent()) {
                            selectedProduct = p.get();
                            break;
                        }
                    }
                }
            }
            if (selectedProduct != null) {
                session.setSelectedSku(selectedProduct.sku());
                session.addOfferedSku(selectedProduct.sku());
                if (selectedProduct.category() != null) {
                    session.setActiveCategory(selectedProduct.category());
                }
            }
        }

        // 8b. Separación estricta Exploración (IDLE) vs Checkout (NAME):
        // Si aún NO se ha capturado ningún dato personal del cliente (nombre, dirección, teléfono, RTN)
        // y el turno es de exploración de catálogo, comparación de opciones o solicitud/selección de fotos/video,
        // mantener o regresar la sesión a IDLE sin acosar al cliente pidiendo su nombre completo en cada turno.
        boolean pureExplorationWithoutPersonalData = !hasCapturedAnyPersonalCheckoutData(session.getCheckout())
                && isCatalogOrMediaExplorationWithoutPurchase(rawText, normText, session, catalog);

        // 9. Sincronizar borrador y aplicar VALIDACIÓN SECUENCIAL ESTRICTA HONDURAS
        boolean effectiveCancelCheckout = decision.cancelCheckout()
                || decision.messageIntent() == MessageIntent.CANCEL_CHECKOUT
                || pureExplorationWithoutPersonalData;
        CheckoutStep nextStep = decision.nextStep() != null ? decision.nextStep() : CheckoutStep.IDLE;
        if (effectiveCancelCheckout) {
            session.setCheckout(null);
            if (nextStep.isCheckout()) {
                nextStep = CheckoutStep.IDLE;
            }
        }

        String replyText = decision.replyText() != null ? decision.replyText() : "";
        if (pureExplorationWithoutPersonalData) {
            replyText = stripPrematureAskNamePrompt(replyText);
        }
        boolean wholesaleInquiryHandled = false;
        Integer directInquiredQty = hasExplicitQuantityInMessage(rawText) ? parseQuantityFromText(rawText) : null;
        Product freshForWholesaleInquiry = selectedProduct != null
                ? resolveFreshProductFromDb(tenantId, selectedProduct.sku(), selectedProduct)
                : null;
        if (directInquiredQty != null && freshForWholesaleInquiry != null) {
            int directLimit = HondurasDeliveryPolicy.humanHandoverThreshold(freshForWholesaleInquiry, catalog);
            if (directInquiredQty >= directLimit && isWholesaleInquiryOnly(rawText, normText)) {
                wholesaleInquiryHandled = true;
                if (freshForWholesaleInquiry.stock() <= 0) {
                    nextStep = CheckoutStep.IDLE;
                    session.setCheckout(null);
                    session.setStep(CheckoutStep.IDLE);
                    replyText = "El modelo " + freshForWholesaleInquiry.name() + " se encuentra temporalmente agotado. ¿Te gustaría que te muestre otro modelo similar disponible?";
                } else if (directInquiredQty > freshForWholesaleInquiry.stock()) {
                    nextStep = (prevStep.isCheckout() && session.getCheckout() != null) ? prevStep : CheckoutStep.IDLE;
                    session.setStep(nextStep);
                    replyText = "De momento no contamos con " + directInquiredQty + " unidades en stock; solo nos quedan " + freshForWholesaleInquiry.stock()
                            + (freshForWholesaleInquiry.stock() == 1 ? " unidad disponible" : " unidades disponibles")
                            + " de " + freshForWholesaleInquiry.name() + ". ¿Te gustaría apartar "
                            + (freshForWholesaleInquiry.stock() == 1 ? "esa unidad?" : "las " + freshForWholesaleInquiry.stock() + " disponibles?");
                } else {
                    if (session.getCheckout() != null && session.getCheckout().quantity >= directLimit) {
                        session.getCheckout().quantity = 1;
                        session.getCheckout().quantityConfirmed = false;
                        session.getCheckout().quantityLabel = "1 unidad";
                        session.getCheckout().recalculate();
                    }
                    nextStep = (prevStep.isCheckout() && session.getCheckout() != null) ? prevStep : CheckoutStep.IDLE;
                    session.setStep(nextStep);
                    replyText = buildWholesaleInquiryReply(freshForWholesaleInquiry, directInquiredQty, directLimit, tenant,
                            nextStep == CheckoutStep.NAME && !hasCapturedAnyPersonalCheckoutData(session.getCheckout()));
                }
            }
        }
        if (!wholesaleInquiryHandled && nextStep == CheckoutStep.HUMAN) {
            boolean isExplicitHuman = containsAny(normText, "asesor", "asesora", "humano", "humana", "hablar con alguien", "con una persona", "persona real");
            Integer parsedMsgQty = parseQuantityFromText(rawText);
            int candidateQty = (decision.draftUpdate() != null && decision.draftUpdate().quantity() != null)
                    ? decision.draftUpdate().quantity()
                    : (parsedMsgQty != null ? parsedMsgQty : (session.getCheckout() != null ? session.getCheckout().quantity : 1));
            Product freshSelected = selectedProduct != null
                    ? resolveFreshProductFromDb(tenantId, selectedProduct.sku(), selectedProduct)
                    : null;
            int handoverLimit = HondurasDeliveryPolicy.humanHandoverThreshold(freshSelected != null ? freshSelected : selectedProduct, catalog);

            if (!isExplicitHuman && freshSelected != null && (freshSelected.stock() <= 0 || candidateQty > freshSelected.stock())) {
                // Validar stock real ANTES de escalar a mayoreo
                if (freshSelected.stock() <= 0) {
                    nextStep = CheckoutStep.IDLE;
                    session.setCheckout(null);
                    session.setStep(CheckoutStep.IDLE);
                    replyText = "El modelo " + freshSelected.name() + " se encuentra temporalmente agotado. ¿Te gustaría que te muestre otro modelo similar disponible?";
                } else {
                    nextStep = prevStep.isCheckout() ? prevStep : CheckoutStep.IDLE;
                    session.setStep(nextStep);
                    replyText = "De momento no contamos con " + candidateQty + " unidades en stock; solo nos quedan " + freshSelected.stock()
                            + (freshSelected.stock() == 1 ? " unidad disponible" : " unidades disponibles")
                            + " de " + freshSelected.name() + ". ¿Te gustaría apartar "
                            + (freshSelected.stock() == 1 ? "esa unidad?" : "las " + freshSelected.stock() + " disponibles?");
                }
            } else if (!isExplicitHuman && selectedProduct != null && candidateQty < handoverLimit) {
                // No trasladar: precio fijo primero y luego política (1 a 4 piezas individuales o 1 SET)
                nextStep = prevStep.isCheckout() ? prevStep : CheckoutStep.NAME;
                session.setStep(nextStep);
                String priceLead = "El precio de " + selectedProduct.name() + " es "
                        + Money.lempiras(selectedProduct.salePrice()) + ". ";
                replyText = priceLead + "Los precios publicados en nuestro catálogo son fijos y finales; no realizamos rebajas ni descuentos adicionales. Todos cuentan con envío gratis en Honduras vía Cargo Expreso y pago contra entrega.\n\n"
                        + "¿Deseas ordenar? Por favor compárteme tu nombre completo (nombre y apellido) para apartar tu pedido:";
            } else if (!isExplicitHuman && (freshSelected != null || selectedProduct != null)
                    && candidateQty >= handoverLimit && isWholesaleInquiryOnly(rawText, normText)) {
                // Consulta informativa sobre 5+ piezas ("tienes 5 piezas? Cuanto?") != pedido de mayoreo confirmado:
                // informar stock real, precio unitario y opción de especialista de mayoreo SIN bloquear en HUMAN ni alterar la cantidad del borrador.
                Product targetProd = freshSelected != null ? freshSelected : selectedProduct;
                wholesaleInquiryHandled = true;
                if (session.getCheckout() != null && session.getCheckout().quantity >= handoverLimit) {
                    session.getCheckout().quantity = 1;
                    session.getCheckout().quantityConfirmed = false;
                    session.getCheckout().quantityLabel = "1 unidad";
                    session.getCheckout().recalculate();
                }
                nextStep = (prevStep.isCheckout() && session.getCheckout() != null) ? prevStep : CheckoutStep.IDLE;
                session.setStep(nextStep);
                replyText = buildWholesaleInquiryReply(targetProd, candidateQty, handoverLimit, tenant,
                        nextStep == CheckoutStep.NAME && !hasCapturedAnyPersonalCheckoutData(session.getCheckout()));
            } else {
                session.handoverToHuman();
                if (!isExplicitHuman && selectedProduct != null
                        && (replyText.isBlank()
                                || replyText.contains("?")
                                || replyText.toLowerCase().contains("límite")
                                || replyText.toLowerCase().contains("limite"))) {
                    int qty = candidateQty >= handoverLimit ? candidateQty : handoverLimit;
                    replyText = HondurasDeliveryPolicy.buildHumanHandoverForQuantityReply(selectedProduct, qty);
                }
            }
        } else {
            session.setStep(nextStep);
        }

        String validationError = null;
        boolean aiNonDataIntent = decision.isNonDataIntent();
        if (!prevStep.isCheckout()
                && (decision.messageIntent() == MessageIntent.IDENTITY_OR_CHITCHAT
                || decision.messageIntent() == MessageIntent.OUT_OF_SCOPE)) {
            session.setCheckout(null);
            session.setStep(CheckoutStep.IDLE);
            nextStep = CheckoutStep.IDLE;
        }
        boolean customerRequestedInvoiceNow = HondurasOrderValidator.explicitInvoiceRequested(rawText);
        if (!wholesaleInquiryHandled && !effectiveCancelCheckout && (!decision.confirmOrderNow() || customerRequestedInvoiceNow)) {
            if (session.inCheckout() || decision.draftUpdate() != null || customerRequestedInvoiceNow) {
                TurnProgressPublisher.emit("validating_order", "Validando disponibilidad y preparando tu resumen...");
            }
            DraftUpdate safeDraftUpdate = decision.draftUpdate();
            if (safeDraftUpdate != null && safeDraftUpdate.quantity() != null
                    && isWholesaleInquiryOnly(rawText, normText)) {
                safeDraftUpdate = new DraftUpdate(
                        safeDraftUpdate.productSku(),
                        null,
                        safeDraftUpdate.customerName(),
                        safeDraftUpdate.deliveryAddress(),
                        safeDraftUpdate.agencyPickup(),
                        safeDraftUpdate.customerPhone(),
                        safeDraftUpdate.requiresInvoice(),
                        safeDraftUpdate.rtn(),
                        safeDraftUpdate.businessName(),
                        safeDraftUpdate.selectedColor()
                );
            }
            validationError = applyDraftUpdatesAndValidate(
                    session, prevStep, safeDraftUpdate, selectedProduct, catalog, tenant, rawText, effectiveLocation,
                    aiNonDataIntent || wholesaleInquiryHandled || isWholesaleInquiryOnly(rawText, normText)
            );
        }

        // Autocompletar dirección si envió ubicación GPS nativa o enlace Google Maps durante checkout
        if (effectiveLocation != null && effectiveLocation.lat() != null && session.getCheckout() != null
                && !HondurasOrderValidator.isValidHondurasAddress(session.getCheckout().address, null)) {
            session.getCheckout().address = effectiveLocation.resolvedAddress();
            session.getCheckout().location = effectiveLocation;
        }

        // Blindaje de confirmación: solo permitir confirmación final formal si el usuario ya vio el resumen (prevStep == CONFIRM)
        boolean isExplicitConfirmationWord = containsAny(normText, "confirmar", "confirmo", "confirmado", "confirmacion", "btn_confirm", "confirm_order");
        boolean allowConfirmNow = !customerRequestedInvoiceNow
                && prevStep == CheckoutStep.CONFIRM
                && (isExplicitConfirmationWord || (decision.confirmOrderNow() && isAffirmative(normText)));

        // Guardrail supremo sobre estado del checkout: límites de cantidad, stock, entrega y pasos Honduras
        if (!wholesaleInquiryHandled && !effectiveCancelCheckout && nextStep != CheckoutStep.HUMAN
                && (session.inCheckout() || allowConfirmNow || session.getCheckout() != null)) {
            CheckoutDraft draft = session.getCheckout();
            if (allowConfirmNow && draft == null) {
                draft = ensureDraftForConfirmation(session, prevStep, decision.draftUpdate(), selectedProduct, catalog, tenant, rawText, effectiveLocation);
            }
            if (draft != null) {
                Product cachedDraftProd = resolveProductBySku(draft.productSku, catalog).orElse(selectedProduct);
                Product prodForDraft = resolveFreshProductFromDb(tenantId, draft.productSku, cachedDraftProd);
                int handoverLimit = HondurasDeliveryPolicy.humanHandoverThreshold(prodForDraft, catalog);

                // 1. Validar inventario en tiempo real directo desde PostgreSQL (nunca decidir compra con caché Redis)
                if (prodForDraft != null && (draft.quantity > prodForDraft.stock() || prodForDraft.stock() <= 0)) {
                    allowConfirmNow = false;
                    if (prodForDraft.stock() <= 0) {
                        replyText = "El modelo " + prodForDraft.name()
                                + " se encuentra temporalmente agotado. ¿Te gustaría que te muestre otro modelo similar disponible?";
                        session.setStep(CheckoutStep.IDLE);
                        session.setCheckout(null);
                        nextStep = CheckoutStep.IDLE;
                    } else {
                        replyText = "De momento solo nos quedan " + prodForDraft.stock()
                                + (prodForDraft.stock() == 1 ? " unidad disponible" : " unidades disponibles")
                                + " de " + prodForDraft.name() + ".\n\n¿Te apartamos "
                                + (prodForDraft.stock() == 1 ? "esa unidad disponible" : "las " + prodForDraft.stock() + " disponibles")
                                + " o prefieres ver otro modelo?";
                        draft.quantity = prodForDraft.stock();
                        draft.quantityConfirmed = false;
                        draft.quantityLabel = prodForDraft.stock() + (prodForDraft.stock() == 1 ? " unidad" : " unidades");
                        draft.recalculate();
                        session.setStep(CheckoutStep.QUANTITY);
                        nextStep = CheckoutStep.QUANTITY;
                    }
                } else if (prodForDraft != null && draft.quantityConfirmed && draft.quantity >= handoverLimit) {
                    // 2. Regla comercial: > 2 unidades en general (o >= 5 en línea Set/Tolix) -> trasladar a asesor humano
                    allowConfirmNow = false;
                    session.setSelectedSku(prodForDraft.sku());
                    session.setCheckout(null);
                    session.handoverToHuman();
                    nextStep = CheckoutStep.HUMAN;
                    replyText = HondurasDeliveryPolicy.buildHumanHandoverForQuantityReply(prodForDraft, draft.quantity);
                } else {
                    CheckoutStep requiredStep = computeNextPendingStep(draft, prodForDraft);
                    boolean askedSaturday = HondurasDeliveryPolicy.mentionsSaturday(normText);
                    boolean askedSpecificDate = HondurasDeliveryPolicy.mentionsSpecificDate(normText);
                    boolean isQuestion = aiNonDataIntent
                            || isCheckoutQuestion(rawText, normText, prevStep, effectiveLocation);

                    if (requiredStep != CheckoutStep.CONFIRM) {
                        // Nunca permitir confirmar ni saltar por encima del campo pendiente/inválido
                        allowConfirmNow = false;
                        boolean skippedAhead = stepOrder(nextStep) > stepOrder(requiredStep);
                        boolean rejectedCurrent = (validationError != null);

                        if (rejectedCurrent && !isQuestion) {
                            session.setStep(requiredStep);
                            nextStep = requiredStep;
                            replyText = validationError;
                        } else if (skippedAhead || (nextStep == CheckoutStep.IDLE && session.inCheckout())
                                || nextStep == CheckoutStep.REQUIRES_INVOICE) {
                            session.setStep(requiredStep);
                            nextStep = requiredStep;
                            if (!isQuestion) {
                                replyText = buildPromptForStep(tenantId, requiredStep, draft);
                            } else {
                                // Limpiar cualquier petición prematura de dirección/teléfono cuando aún falta el nombre
                                if (requiredStep == CheckoutStep.NAME) {
                                    replyText = replyText.replaceAll("(?im)\\n*[^\\n]*(?:ind[ií]came|comp[aá]rteme|env[ií]ame)[^\\n]*(?:direcci[oó]n|tel[eé]fono)[^\\n]*\\.?$", "").trim();
                                }
                                if (!replyAlreadyAsksForStep(replyText, requiredStep)) {
                                    replyText = replyText + "\n\n" + buildPromptForStep(tenantId, requiredStep, draft);
                                }
                            }
                        } else {
                            session.setStep(requiredStep);
                            nextStep = requiredStep;
                            // Homologación de flujo de compra: al avanzar limpiamente de un paso a otro (NAME->ADDRESS, ADDRESS->PHONE, etc.),
                            // usar la plantilla editable de BD (checkout_prompts) para que las respuestas sean siempre coherentes y homologadas.
                            if (!isQuestion && prevStep != requiredStep && prevStep != CheckoutStep.IDLE
                                    && (requiredStep == CheckoutStep.QUANTITY || requiredStep == CheckoutStep.ADDRESS || requiredStep == CheckoutStep.PHONE)) {
                                replyText = buildPromptForStep(tenantId, requiredStep, draft);
                            } else if (isQuestion && !replyAlreadyAsksForStep(replyText, requiredStep)) {
                                // Si GPT respondió una duda abierta o queja durante el checkout, reanudar el paso pendiente sin cortar la captura
                                replyText = replyText + "\n\n" + buildPromptForStep(tenantId, requiredStep, draft);
                            }
                        }

                        // A1: En el primer mensaje de intención de compra (IDLE -> NAME), confirmar siempre producto + precio + envío gratis
                        if (prevStep == CheckoutStep.IDLE && requiredStep == CheckoutStep.NAME && prodForDraft != null && !isQuestion) {
                            String priceFormatted = Money.lempiras(prodForDraft.salePrice());
                            String plainPrice = prodForDraft.salePrice().stripTrailingZeros().toPlainString();
                            boolean hasPrice = replyText.contains(priceFormatted) || replyText.replace(",", "").contains(plainPrice);
                            if (!hasPrice || replyText.toLowerCase(Locale.ROOT).contains("para registrar tu guía")) {
                                String startIntro = renderCheckoutPrompt(tenantId, CheckoutPromptService.START_PURCHASE,
                                        Map.of("producto", prodForDraft.name(), "precio", priceFormatted),
                                        "Con gusto, tenemos disponible " + prodForDraft.name() + " a " + priceFormatted
                                                + " (precio fijo con envío gratis en Honduras y pago contra entrega).");
                                replyText = startIntro + "\n\n" + buildPromptForStep(tenantId, CheckoutStep.NAME, draft);
                            }
                        }

                        // Si venía de ADDRESS y avanzó a PHONE (ej. con enlace Google Maps o pin GPS)
                        if (prevStep == CheckoutStep.ADDRESS && requiredStep == CheckoutStep.PHONE) {
                            String replyLower = replyText.toLowerCase(Locale.ROOT);
                            if (replyText.isBlank() || replyLower.contains("enlace") || replyLower.contains("dirección completa")
                                    || replyLower.contains("detalles de tu dirección") || !replyLower.contains("teléfono")) {
                                String phonePrompt = buildPromptForStep(tenantId, CheckoutStep.PHONE, draft)
                                        .replaceFirst("(?iu)^direcci[oó]n\\s+registrada\\.?\\s*", "");
                                replyText = "Excelente, dirección registrada: " + draft.address + ".\n\n" + phonePrompt;
                            }
                        }

                        if (HondurasDeliveryPolicy.mentionsWarrantyOrDamage(normText) || HondurasDeliveryPolicy.mentionsAssemblyOrManual(normText)) {
                            if (!replyText.contains("3306-2631")) {
                                replyText = HondurasDeliveryPolicy.buildWarrantyAndAssemblyReply()
                                        + "\n\n" + buildPromptForStep(tenantId, requiredStep, draft);
                            }
                        } else if (askedSaturday && !replyText.toLowerCase(Locale.ROOT).contains("pareja")) {
                            replyText = HondurasDeliveryPolicy.buildSaturdayReply(
                                    (draft.address != null && !draft.address.isBlank()) ? draft.address : rawText)
                                    + "\n\n" + buildPromptForStep(tenantId, requiredStep, draft);
                        } else if (askedSpecificDate && !askedSaturday && !replyText.contains("100%")) {
                            replyText = HondurasDeliveryPolicy.buildSpecificDateReply(
                                    (draft.address != null && !draft.address.isBlank()) ? draft.address : rawText)
                                    + "\n\n" + buildPromptForStep(tenantId, requiredStep, draft);
                        }
                    } else if (!allowConfirmNow) {
                        boolean justEnteredConfirm = prevStep != CheckoutStep.CONFIRM;
                        session.setStep(CheckoutStep.CONFIRM);
                        nextStep = CheckoutStep.CONFIRM;
                        if (askedSaturday) {
                            replyText = HondurasDeliveryPolicy.buildSaturdayReply(draft.address)
                                    + "\n\n" + buildConciseOrderSummary(tenantId, draft);
                        } else if (askedSpecificDate) {
                            replyText = HondurasDeliveryPolicy.buildSpecificDateReply(draft.address)
                                    + "\n\n" + buildConciseOrderSummary(tenantId, draft);
                        } else if (justEnteredConfirm) {
                            replyText = buildConciseOrderSummary(tenantId, draft);
                        } else if (isQuestion && !replyText.isBlank()) {
                            String replyLowerConfirm = replyText.toLowerCase(Locale.ROOT);
                            boolean asksAnotherField = replyLowerConfirm.contains("nombre completo")
                                    || replyLowerConfirm.contains("dirección")
                                    || replyLowerConfirm.contains("número telefónico");
                            if (!replyLowerConfirm.contains("confirm") && !asksAnotherField) {
                                replyText = replyText.trim() + "\n\nEscribe Confirmar si deseas registrar tu pedido.";
                            }
                        } else if (!replyText.toLowerCase(Locale.ROOT).contains("confirm")) {
                            replyText = buildConciseOrderSummary(tenantId, draft);
                        }
                    }
                }
            }
        }

        // 10. Confirmación formal e inserción en BD con descuento atómico transaccional de inventario
        Order confirmedOrder = null;
        if (allowConfirmNow) {
            CheckoutDraft draft = session.getCheckout();
            if (draft != null && computeNextPendingStep(draft, selectedProduct) == CheckoutStep.CONFIRM) {
                Product cachedCandidate = resolveProductBySku(draft.productSku, catalog).orElse(selectedProduct);
                List<OrderStockItem> orderStockItems = resolveOrderStockItemsFromDb(tenantId, draft, cachedCandidate);
                Product currentProd = !orderStockItems.isEmpty()
                        ? orderStockItems.get(0).product()
                        : resolveFreshProductFromDb(tenantId, draft.productSku, cachedCandidate);

                int handoverLimit = policy.wholesaleThreshold(tenant, currentProd, catalog);
                if (currentProd == null || currentProd.stock() <= 0) {
                    String modelName = currentProd != null ? currentProd.name() : (draft.productName != null ? draft.productName : "ese producto");
                    replyText = buildSoldOutOnConfirmationReply(modelName, currentProd != null ? currentProd : cachedCandidate, catalog);
                    session.setStep(CheckoutStep.IDLE);
                    session.setCheckout(null);
                    nextStep = CheckoutStep.IDLE;
                } else if (draft.quantity > currentProd.stock()) {
                    replyText = "De momento solo nos quedan " + currentProd.stock()
                            + (currentProd.stock() == 1 ? " unidad disponible" : " unidades disponibles")
                            + " de " + currentProd.name() + ".\n\n¿Confirmamos tu orden por "
                            + (currentProd.stock() == 1 ? "esa unidad" : "las " + currentProd.stock() + " unidades disponibles") + "?";
                    draft.quantity = currentProd.stock();
                    draft.quantityLabel = currentProd.stock() + (currentProd.stock() == 1 ? " unidad" : " unidades");
                    draft.recalculate();
                    session.setStep(CheckoutStep.CONFIRM);
                    nextStep = CheckoutStep.CONFIRM;
                } else if (draft.scheduledDeliveryDate != null
                        && tenant.maxDailyOrders() != null && tenant.maxDailyOrders() > 0
                        && orderRepo.countActiveByScheduledDate(tenantId, draft.scheduledDeliveryDate) >= tenant.maxDailyOrders()) {
                    replyText = "Lo sentimos, ya alcanzamos nuestra capacidad máxima de pedidos para el "
                            + draft.scheduledDeliveryDate
                            + ". Por favor indícanos otra fecha de entrega disponible para apartar tu pedido.";
                    draft.scheduledDeliveryDate = null;
                    session.setStep(CheckoutStep.CONFIRM);
                    nextStep = CheckoutStep.CONFIRM;
                } else if (draft.quantity >= handoverLimit) {
                    session.setSelectedSku(currentProd.sku());
                    session.setCheckout(null);
                    session.handoverToHuman();
                    nextStep = CheckoutStep.HUMAN;
                    replyText = HondurasDeliveryPolicy.buildHumanHandoverForQuantityReply(currentProd, draft.quantity);
                } else {
                    TurnProgressPublisher.emit("validating_order", "Validando disponibilidad y preparando tu resumen...");
                    try {
                        if (draft.depositAmount == null || draft.depositAmount.signum() == 0) {
                            draft.depositAmount = policy.calculateDeposit(tenant, draft.total);
                        }
                        confirmedOrder = confirmOrderWithAtomicStock(tenantId, tenant, draft, msg, orderStockItems);
                        OrderStatus initialStatus = policy.initialOrderStatus(tenant);
                        if (initialStatus != OrderStatus.PENDIENTE || (tenant.defaultCarrier() != null && !tenant.defaultCarrier().equals(confirmedOrder.trackingCarrier()))) {
                            confirmedOrder = confirmedOrder.withStatusUpdate(initialStatus, null, tenant.defaultCarrier(), null, "SISTEMA");
                            confirmedOrder = orderRepo.save(confirmedOrder);
                        }
                        session.completeCheckout(confirmedOrder.orderNumber());
                        nextStep = CheckoutStep.IDLE;

                        String finalWindow = policy.estimateDeliveryWindow(tenant, confirmedOrder.deliveryAddress());
                        String finalWaNote = confirmedOrder.whatsappOnly() ? " (Solo llamadas por WhatsApp)" : "";
                        String waCloseLink = policy.buildPostOrderWhatsAppLink(tenant, confirmedOrder);
                        if (!policy.enforceHondurasOnlyRules(tenant)) {
                            StringBuilder mxFinal = new StringBuilder();
                            mxFinal.append("Muchas gracias, ").append(draft.effectiveRecipient())
                                    .append(". Tu pedido ").append(confirmedOrder.orderNumber())
                                    .append(" ha quedado registrado.\n\n")
                                    .append("- Producto: ").append(draft.effectiveQuantityLabel()).append(" de ").append(draft.productName).append("\n")
                                    .append("- Total: ").append(policy.formatMoney(tenant, confirmedOrder.total()));
                            if (confirmedOrder.shippingCost() != null && confirmedOrder.shippingCost().signum() > 0) {
                                mxFinal.append(" (incluye envío ").append(policy.formatMoney(tenant, confirmedOrder.shippingCost())).append(")");
                            }
                            mxFinal.append("\n");
                            if (confirmedOrder.depositAmount() != null && confirmedOrder.depositAmount().signum() > 0) {
                                mxFinal.append("- Anticipo requerido (").append(tenant.depositPercent()).append("%): ")
                                        .append(policy.formatMoney(tenant, confirmedOrder.depositAmount())).append("\n");
                            }
                            mxFinal.append("- Dirección / Entrega: ").append(confirmedOrder.deliveryAddress()).append("\n")
                                    .append("- Teléfono: ").append(confirmedOrder.customerPhone()).append("\n");
                            if (waCloseLink != null) {
                                mxFinal.append("\nPara confirmar tu anticipo y apartar tu fecha por WhatsApp, haz clic aquí: ").append(waCloseLink);
                            }
                            replyText = mxFinal.toString();
                        } else {
                            String defaultFinal = HondurasDeliveryPolicy.buildFinalOrderConfirmation(
                                    draft.effectiveRecipient(),
                                    confirmedOrder.orderNumber(),
                                    draft.effectiveQuantityLabel(),
                                    draft.productName,
                                    confirmedOrder.total(),
                                    confirmedOrder.deliveryAddress(),
                                    confirmedOrder.customerPhone()
                            );
                            replyText = renderCheckoutPrompt(tenantId, CheckoutPromptService.FINAL_CONFIRMATION,
                                    Map.of(
                                            "nombre", draft.effectiveRecipient(),
                                            "orden", confirmedOrder.orderNumber(),
                                            "cantidad", draft.effectiveQuantityLabel(),
                                            "producto", draft.productName != null ? draft.productName : "",
                                            "total", policy.formatMoney(tenant, confirmedOrder.total()),
                                            "direccion", confirmedOrder.deliveryAddress() != null ? confirmedOrder.deliveryAddress() : "",
                                            "telefono", confirmedOrder.customerPhone() != null ? confirmedOrder.customerPhone() : "",
                                            "nota_whatsapp", finalWaNote,
                                            "ventana", finalWindow
                                    ),
                                    defaultFinal);
                        }
                    } catch (InsufficientStockException soldOutEx) {
                        confirmedOrder = null;
                        session.setStep(CheckoutStep.IDLE);
                        session.setCheckout(null);
                        nextStep = CheckoutStep.IDLE;
                        replyText = buildSoldOutOnConfirmationReply(
                                soldOutEx.getProductName(),
                                currentProd,
                                catalog
                        );
                    }
                }
            }
        }

        // 10b. Guardrail determinista: Garantías, piezas dañadas/rotas/faltantes y dudas de armado -> Moisés
        if ((HondurasDeliveryPolicy.mentionsWarrantyOrDamage(normText) || HondurasDeliveryPolicy.mentionsAssemblyOrManual(normText))
                && !session.inCheckout() && !replyText.contains("3306-2631")) {
            replyText = HondurasDeliveryPolicy.buildWarrantyAndAssemblyReply();
            nextStep = CheckoutStep.IDLE;
            session.setStep(CheckoutStep.IDLE);
        }

        // 10c. Guardrail determinista: Consultas de descuento/rebaja para pedidos <= 4 piezas de no-SET
        if (containsAny(normText, "mejoras precio", "mejora precio", "mejorar precio", "descuento", "rebaja", "rebajas", "descuentos", "por mayor", "mayoreo", "lo menos", "ultimo precio")
                && (session.getCheckout() == null || session.getCheckout().quantity < HondurasDeliveryPolicy.humanHandoverThreshold(selectedProduct, catalog))) {
            if (replyText.toLowerCase().contains("mayoreo") || replyText.toLowerCase().contains("especialista")) {
                String priceLead = selectedProduct != null
                        ? "El precio de " + selectedProduct.name() + " es " + Money.lempiras(selectedProduct.salePrice()) + ". "
                        : "";
                replyText = priceLead + "Los precios publicados en nuestro catálogo son fijos y finales; no realizamos rebajas ni descuentos adicionales. Todos nuestros modelos cuentan con envío gratis en Honduras vía Cargo Expreso y pago contra entrega.";
                if (session.inCheckout()) {
                    replyText += "\n\n" + buildPromptForStep(nextStep, session.getCheckout());
                }
            }
        }

        // 10d. Guardrail determinista: Cotización explícita por N unidades ("cuanto por 2", "cuanto por 2 sillas", etc.)
        if (selectedProduct != null && isMultiUnitPriceQuery(normText, rawText)) {
            Integer quotedQty = parseQuantityFromText(rawText);
            if (quotedQty != null && quotedQty >= 2) {
                Product freshQuoted = resolveFreshProductFromDb(tenantId, selectedProduct.sku(), selectedProduct);
                if (freshQuoted != null) {
                    selectedProduct = freshQuoted;
                }
                int handoverLimit = HondurasDeliveryPolicy.humanHandoverThreshold(selectedProduct, catalog);
                if (selectedProduct.stock() <= 0) {
                    session.setCheckout(null);
                    session.setStep(CheckoutStep.IDLE);
                    nextStep = CheckoutStep.IDLE;
                    replyText = "El modelo " + selectedProduct.name() + " se encuentra temporalmente agotado. ¿Te gustaría que te muestre otro modelo similar disponible?";
                } else if (quotedQty > selectedProduct.stock()) {
                    nextStep = prevStep.isCheckout() ? prevStep : CheckoutStep.IDLE;
                    session.setStep(nextStep);
                    replyText = "De momento no contamos con " + quotedQty + " unidades en stock; solo nos quedan " + selectedProduct.stock()
                            + (selectedProduct.stock() == 1 ? " unidad disponible" : " unidades disponibles")
                            + " de " + selectedProduct.name() + ". ¿Te gustaría apartar "
                            + (selectedProduct.stock() == 1 ? "esa unidad?" : "las " + selectedProduct.stock() + " disponibles?");
                } else if (quotedQty >= handoverLimit) {
                    if (isWholesaleInquiryOnly(rawText, normText)) {
                        wholesaleInquiryHandled = true;
                        nextStep = (prevStep.isCheckout() && session.getCheckout() != null) ? prevStep : CheckoutStep.IDLE;
                        session.setStep(nextStep);
                        replyText = buildWholesaleInquiryReply(selectedProduct, quotedQty, handoverLimit, tenant,
                                nextStep == CheckoutStep.NAME && !hasCapturedAnyPersonalCheckoutData(session.getCheckout()));
                    } else {
                        session.setSelectedSku(selectedProduct.sku());
                        session.setCheckout(null);
                        session.handoverToHuman();
                        nextStep = CheckoutStep.HUMAN;
                        replyText = HondurasDeliveryPolicy.buildHumanHandoverForQuantityReply(selectedProduct, quotedQty);
                    }
                } else {
                    BigDecimal totalQuote = selectedProduct.salePrice().multiply(BigDecimal.valueOf(quotedQty));
                    String formattedTotal = Money.lempiras(totalQuote);
                    String formattedUnit = Money.lempiras(selectedProduct.salePrice());
                    if (session.getCheckout() != null) {
                        session.getCheckout().quantity = quotedQty;
                        session.getCheckout().quantityConfirmed = true;
                        session.getCheckout().quantityLabel = quotedQty + " unidades";
                        session.getCheckout().recalculate();
                    }
                    // Si el LLM no mostró el total exacto o respondió pidiendo la guía/nombre sin cotizar, responder con la cotización exacta
                    String plainTotalDigits = totalQuote.stripTrailingZeros().toPlainString();
                    boolean alreadyHasTotal = replyText.contains(formattedTotal) || replyText.replace(",", "").contains(plainTotalDigits);
                    if (!alreadyHasTotal || replyText.toLowerCase(Locale.ROOT).contains("para registrar tu guía")) {
                        replyText = "Por " + quotedQty + " unidades de " + selectedProduct.name()
                                + " el total es de " + formattedTotal + " (" + formattedUnit
                                + " cada una, precio fijo con envío gratis en Honduras vía Cargo Expreso y pago contra entrega).";
                        if (session.inCheckout() && session.getCheckout() != null) {
                            replyText += "\n\n" + buildPromptForStep(nextStep, session.getCheckout());
                        } else {
                            replyText += "\n\n¿Deseas que te las apartemos? Solo indícame tu nombre completo.";
                        }
                    }
                }
            }
        }

        // Sanitización según política del tenant (Honduras vs México/otros verticales)
        replyText = policy.sanitizeReply(tenant, replyText);
        if (nextStep == CheckoutStep.IDLE && !session.inCheckout()) {
            replyText = stripPrematureAskNamePrompt(replyText);
        }

        // No mencionar "para pedidos de 1 a 4 unidades / hasta 4 piezas" en respuestas normales de SMAK/HN
        if (policy.enforceHondurasOnlyRules(tenant) && replyText != null && !replyText.isBlank()) {
            Integer askedQty = parseQuantityFromText(rawText);
            boolean askedMoreThan4OrWholesale = (askedQty != null && askedQty > 4)
                    || containsAny(normText, "mayoreo", "por mayor", "mayorista");
            if (!askedMoreThan4OrWholesale && nextStep != CheckoutStep.HUMAN) {
                replyText = replyText
                        .replaceAll("(?iu)\\s+para\\s+pedidos\\s+de\\s+(?:hasta|1\\s+a)\\s+4\\s+(?:unidades|piezas|productos)(?:\\s+individuales)?", "")
                        .replaceAll("(?iu)\\s+de\\s+1\\s+a\\s+4\\s+(?:unidades|piezas|productos)(?:\\s+individuales)?", "")
                        .replaceAll("(?iu)\\s+en\\s+pedidos\\s+de\\s+(?:hasta|1\\s+a)\\s+4\\s+(?:unidades|piezas|productos)(?:\\s+individuales)?", "")
                        .replaceAll("(?iu)\\s+hasta\\s+4\\s+(?:unidades|piezas|productos)(?:\\s+individuales)?", "");
            }
        }

        // Consultar directamente la ficha fresca en PostgreSQL para validar precio real, fotos reales y video real actualizados
        if (selectedProduct != null) {
            selectedProduct = resolveFreshProductFromDb(tenantId, selectedProduct.sku(), selectedProduct);
            replyText = guardReplyPricesAgainstDb(tenant, replyText, selectedProduct, catalog, session.getCheckout());
        }

        // 11. Selección estricta de imágenes de catálogo (por default), fotos reales y video real (SOLO bajo solicitud del cliente)
        boolean clientAskedForRealVideo = isVideoQuery(normText)
                || isRealVideoFollowUp(normText, session, catalog);
        boolean clientAskedForRealPhotos = isRealPhotosQuery(normText)
                || isRealPhotosFollowUp(normText, session, catalog);
        // Candado duro de coherencia Texto <-> Imagen: si el texto del asistente afirma compartir fotos reales
        // (sin estar preguntando "¿de cuál modelo?"), forzar adjunto de realImages desde BD (nunca flyers de catálogo).
        String replyNormForMedia = normalizeCommand(replyText);
        boolean botClaimsSharingRealPhotos = containsAny(replyNormForMedia,
                "tengo fotos reales", "tenemos fotos reales",
                "comparto las fotos reales", "comparto la foto real", "comparto fotos reales",
                "aqui tienes las fotos reales", "aqui tienes la foto real", "aqui estan las fotos reales",
                "muestro las fotos reales", "muestro la foto real", "envio las fotos reales")
                && !containsAny(replyNormForMedia,
                        "no contamos con fotos reales", "no tenemos fotos reales", "no hay fotos reales",
                        "de cual", "de que mueble", "de que modelo", "cual modelo", "cual silla", "cual te gustaria");
        if (botClaimsSharingRealPhotos) {
            clientAskedForRealPhotos = true;
        }
        boolean clientAskedForPhotos = isPhotoQuery(normText);
        // Si el cliente preguntó por una familia/varias opciones pidiendo FOTOS REALES (ej. "ver fotos reales de sillas", "fotos reales de todas las sillas"),
        // NO debemos entrar al caso "¿de cuál?" con fotos de catálogo; enviamos directamente SOLO las fotos reales disponibles con el nombre de cada modelo.
        boolean isMultiRealPhotosRequest = clientAskedForRealPhotos && isMultiProductRealPhotosRequest(normText, rawText, catalog);
        boolean genericWhichRealPhotoQuestion = !isMultiRealPhotosRequest
                && containsAny(normText, "de alguna", "de algun", "de cuales", "de esas", "de todas", "en alguna")
                && matchDistinctiveProductFromCatalog(normText, catalog).isEmpty()
                && containsAny(replyNormForMedia, "cual te", "de cual", "cual modelo", "que modelo", "cual prefieres", "ver primero");
        if (genericWhichRealPhotoQuestion) {
            clientAskedForRealPhotos = false;
            clientAskedForPhotos = false;
        }
        boolean botMentionsSendingPhoto = !genericWhichRealPhotoQuestion && !isMultiRealPhotosRequest && containsPhotoSendPhrase(replyText);

        // Limpiar ofertas proactivas no solicitadas de fotos reales o video cuando el cliente no las pidió
        if (!clientAskedForRealPhotos && !clientAskedForRealVideo && !genericWhichRealPhotoQuestion && replyText != null) {
            replyText = stripUnsolicitedRealMediaOffer(replyText);
        }

        boolean hasCatalogImages = selectedProduct != null && selectedProduct.images() != null && !selectedProduct.images().isEmpty();
        boolean hasRealImages = selectedProduct != null && selectedProduct.hasRealImages();
        boolean hasRealVideo = selectedProduct != null && selectedProduct.hasRealVideo();

        List<String> imagesToSend = Collections.emptyList();
        List<String> imageCaptionsToSend = Collections.emptyList();
        String videoToSend = null;
        String prodLabel = selectedProduct != null ? selectedProduct.name() : "este modelo";

        if (selectedProduct == null && (clientAskedForRealPhotos || clientAskedForRealVideo) && !isMultiRealPhotosRequest) {
            String lowerNoProd = replyText.toLowerCase();
            if (!lowerNoProd.contains("que producto") && !lowerNoProd.contains("qué producto")
                    && !lowerNoProd.contains("que modelo") && !lowerNoProd.contains("qué modelo")
                    && !lowerNoProd.contains("cual mueble") && !lowerNoProd.contains("cuál mueble")) {
                replyText = "¿De qué mueble o modelo te gustaría ver "
                        + (clientAskedForRealVideo ? "el video real" : "fotos reales")
                        + "? Indícame el nombre del producto y reviso enseguida.";
            }
        }

        // 12a. Video real solicitado explícitamente (o por seguimiento)
        if (clientAskedForRealVideo && selectedProduct != null) {
            if (hasRealVideo) {
                videoToSend = selectedProduct.realVideoUrl();
                String lowerVid = replyText.toLowerCase();
                if (lowerVid.contains("no contamos con video") || lowerVid.contains("no tenemos video")
                        || lowerVid.contains("no hay video") || lowerVid.contains("sin video")) {
                    replyText = "Con gusto te comparto el video real de " + prodLabel + ".";
                } else if (!lowerVid.contains("video")) {
                    replyText = "Con gusto te comparto el video real de " + prodLabel + ".\n\n" + replyText;
                }
            } else {
                String noVideoNotice = "De momento no contamos con video disponible de " + prodLabel + ".";
                String lowerVid = replyText.toLowerCase();
                if (!lowerVid.contains("no contamos con video") && !lowerVid.contains("no tenemos video")) {
                    replyText = noVideoNotice
                            + (!clientAskedForRealPhotos
                                ? (hasRealImages ? " Te comparto nuestras fotos reales del producto."
                                    : (hasCatalogImages ? " Te comparto una foto de catálogo del producto." : ""))
                                : "");
                }
                if (hasRealImages && !clientAskedForRealPhotos) {
                    imagesToSend = selectedProduct.firstRealImages(3);
                } else if (!hasRealImages && hasCatalogImages && !clientAskedForRealPhotos) {
                    imagesToSend = selectedProduct.firstImages(1);
                }
            }
        }

        // 12a-bis. Fotos reales de múltiples modelos de una familia ("ver fotos reales de sillas", "fotos reales de todas las sillas")
        // Regla estricta: enviar ÚNICAMENTE los modelos que SÍ tienen fotos reales en BD, con su foto real y su nombre.
        if (isMultiRealPhotosRequest) {
            List<Product> realFamilyMatches = findInStockProductsWithRealImagesForFamily(tenantId, normText, catalog, selectedProduct, session);
            if (!realFamilyMatches.isEmpty()) {
                List<String> realUrls = new ArrayList<>();
                List<String> realCaptions = new ArrayList<>();
                StringBuilder listText = new StringBuilder("Con gusto te comparto las fotos reales de nuestras opciones disponibles");
                String fam = detectFamilyFromText(normText);
                if (fam != null) {
                    listText.append(" en ").append(fam).append("s");
                }
                listText.append(":\n\n");
                for (Product rp : realFamilyMatches) {
                    if (!rp.hasRealImages()) continue;
                    realUrls.add(rp.firstRealImages(1).get(0));
                    String priceStr = rp.salePrice() != null ? " - " + Money.lempiras(rp.salePrice()) : "";
                    realCaptions.add(rp.name() + priceStr + " (Foto real)");
                    listText.append("- ").append(rp.name()).append(priceStr).append("\n");
                    if (realUrls.size() >= 6) break;
                }
                listText.append("\n¿Cuál modelo te gustaría cotizar o apartar?");
                imagesToSend = realUrls;
                imageCaptionsToSend = realCaptions;
                replyText = listText.toString();
            } else {
                imagesToSend = Collections.emptyList();
                imageCaptionsToSend = Collections.emptyList();
                replyText = "De momento no contamos con fotos reales cargadas para esos modelos. ¿Te gustaría que te muestre las fotos de catálogo oficial?";
            }
        } else if (clientAskedForRealPhotos && selectedProduct != null) {
            if (hasRealImages) {
                imagesToSend = selectedProduct.firstRealImages(3);
                String realConfirm = "Con gusto te comparto " + (imagesToSend.size() > 1 ? "las fotos reales" : "la foto real")
                        + " de " + prodLabel + ".";
                String lowerReply = replyText.toLowerCase();
                boolean falseNegative = lowerReply.contains("no contamos con fotos reales")
                        || lowerReply.contains("no tenemos fotos reales")
                        || lowerReply.contains("no hay fotos reales")
                        || lowerReply.contains("no contamos con fotos")
                        || lowerReply.contains("no tenemos fotos")
                        || lowerReply.contains("no hay fotos");
                if (clientAskedForRealVideo && !hasRealVideo) {
                    replyText = replyText + "\n\n" + realConfirm;
                } else if (falseNegative) {
                    replyText = realConfirm;
                } else if (!lowerReply.contains("real")) {
                    replyText = session.inCheckout() ? (realConfirm + "\n\n" + replyText) : realConfirm;
                } else {
                    boolean asksColorInsteadOfSharing = replyText.contains("?")
                            && containsAny(lowerReply, "te gustaría ver", "te gustaria ver", "cual prefieres", "cuál prefieres");
                    boolean teaserWithoutShare = lowerReply.contains("disponibles")
                            && !lowerReply.contains("comparto")
                            && !lowerReply.contains("aqui tienes")
                            && !lowerReply.contains("aquí tienes");
                    if (asksColorInsteadOfSharing) {
                        replyText = realConfirm + " Si deseas ver la foto real en otro color disponible, indícamelo y con gusto te la envío.";
                    } else if (teaserWithoutShare) {
                        replyText = realConfirm;
                    } else {
                        replyText = replyText
                                .replaceAll("(?i)\\s*Si\\s+(?:deseas|quieres)\\s+ver\\s+(?:la\\s+)?fotos?\\s+reales?[^.?!\\n]*[.?!]?", "")
                                .replaceAll("(?i)\\s*Tenemos \\d+ fotos? reales? disponibles? para que las veas\\.?", "")
                                .trim();
                        if (replyText.isBlank() || !replyText.toLowerCase().contains("real")) {
                            replyText = realConfirm;
                        }
                    }
                }
            } else {
                String noRealNotice = "De momento no contamos con fotos reales adicionales de " + prodLabel + ".";
                String lowerNoReal = replyText.toLowerCase();
                boolean mentionsNoReal = lowerNoReal.contains("no contamos con fotos reales")
                        || lowerNoReal.contains("no tenemos fotos reales")
                        || lowerNoReal.contains("no hay fotos reales");
                if (hasCatalogImages) {
                    imagesToSend = selectedProduct.firstImages(1);
                    if (!mentionsNoReal) {
                        String fallbackCatalog = noRealNotice + " Te comparto la imagen de nuestro catálogo oficial.";
                        replyText = (clientAskedForRealVideo && !hasRealVideo)
                                ? (replyText + "\n\n" + fallbackCatalog)
                                : fallbackCatalog;
                    }
                } else {
                    imagesToSend = Collections.emptyList();
                    if (!lowerNoReal.contains("no contamos con fotos") && !lowerNoReal.contains("no tenemos fotos")) {
                        replyText = noRealNotice;
                    }
                }
            }
        } else if (!clientAskedForRealVideo && !clientAskedForRealPhotos && isMultiProductPhotosQuery(normText, session)) {
            List<Product> multiMatches = findInStockProductsForMultiPhotoQuery(normText, catalog, selectedProduct, session);
            List<String> multiImgs = new ArrayList<>();
            for (Product mp : multiMatches) {
                if (mp.images() != null && !mp.images().isEmpty()) {
                    multiImgs.add(mp.images().get(0));
                }
                if (multiImgs.size() >= 5) break;
            }
            if (!multiImgs.isEmpty()) {
                imagesToSend = multiImgs;
            } else if (hasCatalogImages) {
                imagesToSend = selectedProduct.firstImages(1);
            }
        } else if (!clientAskedForRealVideo && selectedProduct != null) {
            // 12c. Fotos de catálogo normales (comportamiento ADR-007)
            if (clientAskedForPhotos || botMentionsSendingPhoto) {
                if (!hasCatalogImages) {
                    String noPhotosNotice = "De momento no contamos con fotos disponibles de " + prodLabel + ".";
                    if (botMentionsSendingPhoto) {
                        replyText = replyText.replaceAll("(?i)(?:aqu[ií]\\s+tienes\\s+la\\s+foto|te\\s+comparto\\s+la\\s+foto|aqu[ií]\\s+est[aá]n\\s+las\\s+fotos|aqu[ií]\\s+te\\s+muestro\\s+la\\s+foto)\\s*(?:de\\s+[^.,!\\n]+)?", noPhotosNotice);
                    } else if (!replyText.toLowerCase().contains("no contamos con fotos") && !replyText.toLowerCase().contains("no hay fotos")) {
                        replyText = noPhotosNotice + "\n\n" + replyText;
                    }
                } else {
                    if (replyText.toLowerCase().contains("no contamos con fotos") || replyText.toLowerCase().contains("no hay fotos")) {
                        replyText = replyText.replaceAll("(?i)(?:de momento )?no contamos con fotos disponibles de [^.,!\\n]+(?:,\\s*pero viene con sus especificaciones de f[aá]brica garantizadas)?\\.?", "Con gusto te comparto la foto de " + prodLabel + ".");
                    }
                }
            }

            if (hasCatalogImages) {
                boolean userAskedMorePhotos = isMorePhotosQuery(normText);
                boolean clientSentProductAdImage = rawText.startsWith("Quiero el producto con SKU ")
                        || (rawText.startsWith("Quiero comprar ") && rawText.contains("Mensaje del cliente:"));
                if (decision.sendAllPhotos() || userAskedMorePhotos) {
                    imagesToSend = selectedProduct.firstImages(5);
                } else if (clientAskedForPhotos || botMentionsSendingPhoto
                        || (decision.sendProductPhotos() && !clientSentProductAdImage)) {
                    imagesToSend = selectedProduct.firstImages(1);
                }
            }
        }

        if (nextStep == CheckoutStep.HUMAN || session.isHuman()) {
            boolean isExplicitHuman = containsAny(normText, "asesor", "asesora", "humano", "humana",
                    "hablar con alguien", "con una persona", "persona real", "operador");
            String handoffReason = isExplicitHuman
                    ? "Solicitud de asesor humano"
                    : "Mayoreo (>= 5 piezas / >= 2 sets)";
            Integer reqQty = (decision.draftUpdate() != null && decision.draftUpdate().quantity() != null)
                    ? decision.draftUpdate().quantity()
                    : extractFirstPositiveInt(rawText);
            triggerHandoffNotification(tenantId, effectiveMsg, session, initialDraftSnapshot,
                    selectedProduct, handoffReason, reqQty);
            replyText = appendHandoffContactIfMissing(replyText, tenantId, tenant, selectedProduct, reqQty, !isExplicitHuman);
        }

        // Sanitización final de formato después de construir textos multimedia (evita preguntas pegadas a viñetas)
        replyText = HondurasDeliveryPolicy.sanitizeCustomerReply(replyText);

        // 13. Registrar turno en historial conversacional (16 turnos) ya con el texto definitivo de multimedia y handoff
        String userTurnText = !rawText.isBlank()
                ? rawText
                : (effectiveLocation != null ? "[Ubicación GPS: " + effectiveLocation.resolvedAddress() + "]" : "");
        session.addTurn("user", userTurnText);
        session.addTurn("assistant", replyText);
        sessionRepo.save(session);

        return BotReply.text(replyText)
                .product(selectedProduct)
                .images(imagesToSend)
                .imageCaptions(imageCaptionsToSend)
                .videoUrl(videoToSend)
                .orderDraft(session.getCheckout())
                .confirmedOrder(confirmedOrder)
                .location(effectiveLocation)
                .human(session.isHuman())
                .build(nextStep);
    }

    private String appendHandoffContactIfMissing(
            String currentReply,
            String tenantId,
            Tenant tenant,
            Product product,
            Integer requestedQty,
            boolean isWholesale) {
        if (humanHandoffNotifier == null || currentReply == null || currentReply.contains("wa.me/")) {
            return currentReply;
        }
        String suffix = humanHandoffNotifier.buildCustomerDirectContactSuffix(
                tenantId, tenant, product, requestedQty, isWholesale);
        return suffix.isBlank() ? currentReply : currentReply.trim() + suffix;
    }

    private void triggerHandoffNotification(
            String tenantId,
            IncomingMessage msg,
            ChatSession session,
            CheckoutDraft draftSnapshot,
            Product product,
            String reason,
            Integer requestedQty) {
        if (humanHandoffNotifier == null) {
            return;
        }
        humanHandoffNotifier.notifyHandoff(tenantId, msg, session, draftSnapshot, product, reason, requestedQty);
    }

    private void clearHandoffIfPresent(String tenantId, String sessionId) {
        if (humanHandoffNotifier != null) {
            humanHandoffNotifier.clearHandoffNotification(tenantId, sessionId);
        }
    }

    private boolean isMultiProductPhotosQuery(String normText, ChatSession session) {
        if (normText == null || normText.isBlank()) return false;
        boolean mentionsPhoto = containsAny(normText, "foto", "fotos", "imagen", "imagenes", "verlas", "verlos", "muestrame", "ensename");
        if (!mentionsPhoto) return false;
        // Si menciona un modelo único específico (ej. "foto de la silla wynn gris"), NO es consulta multi-producto
        boolean namesSpecificModel = containsAny(normText, "wynn", "miles", "gamer", "nobby", "ezri", "tolix", "nido", "diablo");
        if (namesSpecificModel) return false;
        if (containsAny(normText,
                "sillas", "mesas", "grifos", "bancos", "escritorios", "estanterias",
                "todos los modelos", "otros modelos", "todas las opciones", "todas las que",
                "las que tengas", "las que tienes", "que tienes disponibles", "que tengas disponibles",
                "fotos de todas", "fotos de todos", "foto de todas", "foto de todos",
                "de esas", "de esos", "de ellas", "de ellos", "esas opciones", "esos modelos")) {
            return true;
        }
        String lastBotNorm = findLastAssistantNormalizedTurn(session);
        return containsAny(normText, "esas", "esos", "ellas", "todas")
                && containsAny(lastBotNorm, "opciones", "modelos", "sillas", "disponibles");
    }

    private List<Product> findInStockProductsForMultiPhotoQuery(
            String normText,
            List<Product> catalog,
            Product selectedProduct,
            ChatSession session) {
        if (catalog == null || catalog.isEmpty()) return List.of();
        String targetFamily = detectFamilyFromText(normText);
        if (targetFamily == null) {
            targetFamily = detectFamilyFromText(findLastAssistantNormalizedTurn(session));
        }

        List<Product> result = new ArrayList<>();
        for (Product p : catalog) {
            if (!p.active() || !p.inStock() || p.images() == null || p.images().isEmpty()) continue;
            String nameNorm = normalizeCommand(p.name());
            String hay = normalizeCommand(p.name() + " " + p.category() + " " + String.join(" ", p.keywords()));
            if (targetFamily != null) {
                if ("silla".equals(targetFamily)) {
                    if (nameNorm.contains("ruedas") && !normText.contains("rueda")) continue;
                    if (nameNorm.contains("sillon") && !nameNorm.contains("ejecutiv") && !normText.contains("sillon")) continue;
                    if ((nameNorm.contains("banco") || nameNorm.contains("taburete")) && !normText.contains("banco")) continue;
                    if (!nameNorm.contains("silla") && !nameNorm.contains("ejecutiv")) continue;
                } else if (!hay.contains(targetFamily)) {
                    continue;
                }
                result.add(p);
            } else if (selectedProduct != null && selectedProduct.category() != null
                    && selectedProduct.category().equalsIgnoreCase(p.category())) {
                result.add(p);
            }
        }
        return result;
    }

    private String detectFamilyFromText(String norm) {
        if (norm == null || norm.isBlank()) return null;
        if (containsAny(norm, "silla", "sillas")) return "silla";
        if (containsAny(norm, "mesa", "mesas")) return "mesa";
        if (containsAny(norm, "grifo", "grifos")) return "grifo";
        if (containsAny(norm, "banco", "bancos")) return "banco";
        if (containsAny(norm, "escritorio", "escritorios")) return "escritorio";
        if (containsAny(norm, "estanteria", "estanterias", "estante")) return "estanteria";
        return null;
    }

    private Optional<Product> resolveExplicitVisionSku(String rawText, List<Product> catalog) {
        if (rawText == null || rawText.isBlank() || catalog == null || catalog.isEmpty()) {
            return Optional.empty();
        }
        Matcher m = Pattern.compile("(?i)Quiero el producto con SKU\\s+([A-Za-z0-9\\-]+)").matcher(rawText);
        if (m.find()) {
            return resolveProductBySku(m.group(1), catalog);
        }
        return Optional.empty();
    }

    /**
     * Guardia determinista anti-alucinación de precios:
     * Verifica que cualquier precio "L.X,XXX" emitido por el LLM coincida con el precio real en BD
     * del producto seleccionado (unitario o múltiplo por cantidad) o de otro producto real mencionado.
     * Si el LLM inventó un precio (ej. L.2,500 cuando en BD cuesta L.2,099), lo corrige automáticamente.
     */
    String guardReplyPricesAgainstDb(String replyText, Product selectedProduct, List<Product> catalog, CheckoutDraft draft) {
        return guardReplyPricesAgainstDb(null, replyText, selectedProduct, catalog, draft);
    }

    String guardReplyPricesAgainstDb(Tenant tenant, String replyText, Product selectedProduct, List<Product> catalog, CheckoutDraft draft) {
        if (replyText == null || replyText.isBlank() || selectedProduct == null || selectedProduct.salePrice() == null) {
            return replyText;
        }
        TenantCommercialPolicyPort policy = strategyResolver.policyFor(tenant);
        Set<Long> allowedPrices = new LinkedHashSet<>();
        long unitPrice = selectedProduct.salePrice().setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        allowedPrices.add(unitPrice);
        if (selectedProduct.regularPrice() != null) {
            allowedPrices.add(selectedProduct.regularPrice().setScale(0, java.math.RoundingMode.HALF_UP).longValue());
        }
        for (int q = 2; q <= 10; q++) {
            allowedPrices.add(unitPrice * q);
        }
        if (tenant != null && tenant.deliveryZones() != null) {
            for (DeliveryZone z : tenant.deliveryZones()) {
                long ship = z.shippingCost().setScale(0, java.math.RoundingMode.HALF_UP).longValue();
                allowedPrices.add(ship);
                allowedPrices.add(unitPrice + ship);
            }
            if (tenant.depositPercent() > 0) {
                allowedPrices.add(policy.calculateDeposit(tenant, selectedProduct.salePrice())
                        .setScale(0, java.math.RoundingMode.HALF_UP).longValue());
            }
        }
        if (draft != null) {
            if (draft.unitPrice != null) {
                allowedPrices.add(draft.unitPrice.setScale(0, java.math.RoundingMode.HALF_UP).longValue());
            }
            if (draft.total != null) {
                allowedPrices.add(draft.total.setScale(0, java.math.RoundingMode.HALF_UP).longValue());
            }
            if (draft.shippingCost != null) {
                allowedPrices.add(draft.shippingCost.setScale(0, java.math.RoundingMode.HALF_UP).longValue());
            }
            if (draft.depositAmount != null) {
                allowedPrices.add(draft.depositAmount.setScale(0, java.math.RoundingMode.HALF_UP).longValue());
            }
        }
        if (catalog != null) {
            String normReply = normalizeCommand(replyText);
            for (Product p : catalog) {
                if (!p.active() || p.salePrice() == null) continue;
                String pNameNorm = normalizeCommand(p.name());
                boolean mentioned = !pNameNorm.isBlank() && (normReply.contains(pNameNorm)
                        || Arrays.stream(pNameNorm.split("\\s+"))
                                .filter(tok -> tok.length() >= 5 && !tok.equals("silla") && !tok.equals("negro") && !tok.equals("madera") && !tok.equals("hierro"))
                                .anyMatch(normReply::contains));
                if (mentioned) {
                    long pSale = p.salePrice().setScale(0, java.math.RoundingMode.HALF_UP).longValue();
                    allowedPrices.add(pSale);
                    if (p.regularPrice() != null) {
                        allowedPrices.add(p.regularPrice().setScale(0, java.math.RoundingMode.HALF_UP).longValue());
                    }
                }
            }
        }

        Pattern pricePattern = policy.priceMentionPattern(tenant);
        Matcher matcher = pricePattern.matcher(replyText);
        StringBuffer sb = new StringBuffer();
        boolean replacedAny = false;
        String correctFormatted = policy.formatMoney(tenant, selectedProduct.salePrice());
        while (matcher.find()) {
            String digitsOnly = matcher.group(1).replace(",", "");
            long mentionedValue;
            try {
                mentionedValue = Long.parseLong(digitsOnly);
            } catch (NumberFormatException ex) {
                continue;
            }
            if (!allowedPrices.contains(mentionedValue)) {
                log.warn("Guardia anti-alucinación de precio [SKU={}]: reemplazado '{}' por '{}' en respuesta del asistente.",
                        selectedProduct.sku(), matcher.group(0), correctFormatted);
                matcher.appendReplacement(sb, Matcher.quoteReplacement(correctFormatted));
                replacedAny = true;
            }
        }
        if (!replacedAny) {
            return replyText;
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private Integer extractFirstPositiveInt(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher m = Pattern.compile("\\b(\\d{1,3})\\b").matcher(text);
        if (m.find()) {
            try {
                int val = Integer.parseInt(m.group(1));
                return val > 0 ? val : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    @Override
    @Transactional
    public void resetSession(IncomingMessage identity) {
        String sessionId = identity.sessionId();
        sessionRepo.findById(sessionId).ifPresent(s -> {
            s.reset();
            sessionRepo.save(s);
        });
        clearHandoffIfPresent(identity.tenantId(), sessionId);
    }

    // =========================================================================
    // FLUJO DETERMINISTA DE CANCELACIÓN DE PEDIDOS CON MOTIVO EN BD
    // =========================================================================
    private Optional<BotReply> tryStartOrderCancellation(
            String tenantId,
            IncomingMessage msg,
            ChatSession session,
            CheckoutStep prevStep,
            String rawText,
            String normText
    ) {
        boolean explicitOrderCancel = containsAny(normText,
                "cancelar mi pedido", "cancelar el pedido", "cancela mi pedido", "quiero cancelar mi pedido",
                "cancelar mi orden", "cancelar la orden", "cancela mi orden", "quiero cancelar mi orden",
                "anular pedido", "anular mi pedido", "cancelar pedido");
        boolean plainCancel = "cancelar".equals(normText) || "cancela".equals(normText);

        if (!explicitOrderCancel && !(plainCancel && prevStep == CheckoutStep.CONFIRM)) {
            return Optional.empty();
        }

        // A. Buscar si existe una orden confirmada activa en PostgreSQL para cancelar
        Order activeDbOrder = findCancellableOrderInDb(tenantId, session, msg, rawText).orElse(null);
        if (activeDbOrder != null) {
            session.setPendingCancelOrderNumber(activeDbOrder.orderNumber());
            session.setStep(CheckoutStep.CANCEL_REASON);
            String prompt = renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_CANCEL_REASON,
                    Map.of("orden", activeDbOrder.orderNumber(), "producto", activeDbOrder.productName() != null ? activeDbOrder.productName() : ""),
                    "Con gusto te ayudo a cancelar tu pedido " + activeDbOrder.orderNumber()
                            + " (" + activeDbOrder.productName() + ").\n\n"
                            + "Por favor indícame brevemente el motivo de la cancelación para registrarlo en nuestro sistema:");
            return Optional.of(BotReply.text(prompt).build(CheckoutStep.CANCEL_REASON));
        }

        // B. Si está en CONFIRM con todos los datos validados (incluyendo teléfono) y cancela en ese punto
        CheckoutDraft draft = session.getCheckout();
        if (prevStep == CheckoutStep.CONFIRM && draft != null && HondurasOrderValidator.isValidHondurasPhone(draft.phone)) {
            session.setPendingCancelOrderNumber(draft.orderNumber);
            session.setStep(CheckoutStep.CANCEL_REASON);
            String prompt = "Entendido, podemos cancelar tu pedido " + draft.orderNumber
                    + " (" + draft.productName + ").\n\n"
                    + "¿Me compartes brevemente el motivo de la cancelación para dejarlo registrado?";
            return Optional.of(BotReply.text(prompt).build(CheckoutStep.CANCEL_REASON));
        }

        return Optional.empty();
    }

    private BotReply handlePendingCancellationReason(
            String tenantId,
            IncomingMessage msg,
            ChatSession session,
            List<Product> catalog,
            String rawText,
            String normText
    ) {
        String targetNum = session.getPendingCancelOrderNumber();
        if (containsAny(normText, "no cancelar", "mejor no", "mantener", "no lo canceles", "seguir con el pedido")) {
            session.setPendingCancelOrderNumber(null);
            session.setStep(CheckoutStep.IDLE);
            String keepReply = "Perfecto. Mantenemos activo tu pedido " + (targetNum != null ? targetNum : "") + ". ¿En qué más puedo ayudarte?";
            session.addTurn("user", rawText);
            session.addTurn("assistant", keepReply);
            sessionRepo.save(session);
            return BotReply.text(keepReply).build(CheckoutStep.IDLE);
        }

        if (!HondurasOrderValidator.isValidCancellationReason(rawText)) {
            String retry = "Para registrar la cancelación en nuestro sistema, por favor indícame el motivo (ejemplo: \"Ya no lo voy a necesitar\" o \"Me equivoqué de modelo\"):";
            session.addTurn("user", rawText);
            session.addTurn("assistant", retry);
            sessionRepo.save(session);
            return BotReply.text(retry).build(CheckoutStep.CANCEL_REASON);
        }

        String reason = rawText.trim();
        Optional<Order> existingOpt = (targetNum != null && !targetNum.isBlank())
                ? orderRepo.findByNumberOrTracking(tenantId, targetNum)
                : Optional.empty();

        Order cancelledOrder;
        if (existingOpt.isPresent()) {
            Order existing = existingOpt.get();
            OrderStatus prevStatus = existing.status();
            cancelledOrder = existing.withStatusUpdate(
                    OrderStatus.CANCELADO,
                    null,
                    null,
                    reason,
                    "CLIENTE (" + (msg.channel() != null ? msg.channel().name() : "WEB") + ")"
            );
            cancelledOrder = orderRepo.save(cancelledOrder);

            // Reponer stock atómicamente en PostgreSQL si la orden aún no estaba cancelada ni entregada
            if (prevStatus != OrderStatus.CANCELADO && prevStatus != OrderStatus.ENTREGADO) {
                restoreOrderStockAtomically(tenantId, existing.productSku(), existing.quantity());
            }
        } else if (session.getCheckout() != null && HondurasOrderValidator.isValidHondurasPhone(session.getCheckout().phone)) {
            Order draftCancel = Order.cancelledFromDraft(
                    tenantId,
                    session.getCheckout(),
                    msg.channel() != null ? msg.channel().name() : "WEB",
                    msg.customerId(),
                    msg.clientIp(),
                    reason
            );
            cancelledOrder = orderRepo.save(draftCancel);
        } else {
            cancelledOrder = null;
        }

        String orderLabel = cancelledOrder != null ? cancelledOrder.orderNumber() : (targetNum != null ? targetNum : "");
        session.setPendingCancelOrderNumber(null);
        session.setCheckout(null);
        session.setStep(CheckoutStep.IDLE);

        String doneReply = "Tu pedido " + orderLabel + " ha quedado cancelado y registramos tu motivo (" + reason + "). "
                + "Cuando gustes ordenar nuevamente, aquí estoy para atenderte.";
        session.addTurn("user", rawText);
        session.addTurn("assistant", doneReply);
        sessionRepo.save(session);

        return BotReply.text(doneReply)
                .confirmedOrder(cancelledOrder)
                .build(CheckoutStep.IDLE);
    }

    private Optional<Order> findCancellableOrderInDb(
            String tenantId,
            ChatSession session,
            IncomingMessage msg,
            String rawText
    ) {
        List<Order> candidates = loadRelevantOrdersForCustomer(tenantId, session, msg, rawText);
        return candidates.stream()
                .filter(o -> o.status() == OrderStatus.PENDIENTE || o.status() == OrderStatus.EN_CAMINO)
                .findFirst();
    }

    // =========================================================================
    // VALIDACIÓN Y SINCRONIZACIÓN ESTRICTA DEL CHECKOUT HONDURAS
    // =========================================================================
    private String applyDraftUpdatesAndValidate(
            ChatSession session,
            CheckoutStep prevStep,
            DraftUpdate update,
            Product selectedProduct,
            List<Product> catalog,
            Tenant tenant,
            String rawText,
            GeoLocation location
    ) {
        return applyDraftUpdatesAndValidate(
                session, prevStep, update, selectedProduct, catalog, tenant, rawText, location, false
        );
    }

    private String applyDraftUpdatesAndValidate(
            ChatSession session,
            CheckoutStep prevStep,
            DraftUpdate update,
            Product selectedProduct,
            List<Product> catalog,
            Tenant tenant,
            String rawText,
            GeoLocation location,
            boolean aiNonDataIntent
    ) {
        if (session.getStep() == CheckoutStep.IDLE && update == null) {
            session.setCheckout(null);
            return null;
        }

        if (session.getStep() == CheckoutStep.IDLE && update != null
                && update.productSku() == null && update.customerName() == null && update.deliveryAddress() == null) {
            session.setCheckout(null);
            return null;
        }

        if (session.getStep() == CheckoutStep.IDLE && aiNonDataIntent && !hasExplicitQuantityInMessage(rawText)) {
            session.setCheckout(null);
            return null;
        }

        Product targetProduct = selectedProduct;
        if (update != null && update.productSku() != null && !update.productSku().isBlank()) {
            targetProduct = resolveProductBySku(update.productSku(), catalog).orElse(selectedProduct);
        }

        CheckoutDraft draft = session.getCheckout();
        if (draft == null && targetProduct != null && session.getStep().isCheckout()) {
            boolean explicitQty = !aiNonDataIntent && hasExplicitQuantityInMessage(rawText);
            Integer parsedQty = parseQuantityFromText(rawText);
            int initialQty = (!aiNonDataIntent && update != null && update.quantity() != null && update.quantity() > 0 && explicitQty)
                    ? update.quantity()
                    : (explicitQty && parsedQty != null ? parsedQty : 1);
            draft = CheckoutDraft.start(targetProduct, initialQty, generateOrderNumber(tenant), explicitQty);
            session.setCheckout(draft);
        }

        if (draft == null) {
            return null;
        }

        boolean productSwitched = targetProduct != null && !targetProduct.sku().equalsIgnoreCase(draft.productSku);
        if (productSwitched) {
            draft.applyProduct(targetProduct);
        }

        // Factura con RTN solo si el cliente la solicita explícitamente
        final CheckoutDraft currentDraft = draft;
        if (HondurasOrderValidator.explicitInvoiceRequested(rawText)) {
            currentDraft.requiresInvoice = true;
            currentDraft.invoiceAnswered = true;
            HondurasOrderValidator.normalizeAndValidateRtn(rawText).ifPresent(r -> currentDraft.rtn = r);
        }

        // A7: Detectar en cualquier turno si el cliente indicó que su número solo recibe llamadas por WhatsApp
        if (HondurasOrderValidator.isWhatsappOnlyMention(rawText)) {
            currentDraft.whatsappOnly = true;
        }

        // Variante/color opcional elegido por el cliente
        if (update != null && update.selectedColor() != null && !update.selectedColor().isBlank()) {
            String cleanColor = update.selectedColor().trim();
            if (cleanColor.length() <= 60 && !cleanColor.contains("?") && !cleanColor.contains("¿")) {
                currentDraft.selectedColor = cleanColor;
            }
        }

        boolean isQuestion = aiNonDataIntent || isCheckoutQuestion(rawText, normalizeCommand(rawText), prevStep, location);

        // A2 (Slot-filling): extraer datos adicionales válidos presentes en el mismo turno sin sobrescribir datos previos
        if (rawText != null && !rawText.isBlank()) {
            if (!isQuestion) {
                if (prevStep != CheckoutStep.ADDRESS && prevStep != CheckoutStep.PHONE
                        && hasExplicitQuantityInMessage(rawText)
                        && !isWholesaleInquiryOnly(rawText, normalizeCommand(rawText))) {
                    Integer multiQty = parseQuantityFromText(rawText);
                    if (multiQty != null && multiQty > 0) {
                        currentDraft.quantity = multiQty;
                        currentDraft.quantityConfirmed = true;
                        currentDraft.quantityLabel = multiQty + (multiQty == 1 ? " unidad" : " unidades");
                        currentDraft.recalculate();
                    }
                }
                if ((currentDraft.phone == null || currentDraft.phone.isBlank()) && prevStep != CheckoutStep.INVOICE_RTN) {
                    HondurasOrderValidator.normalizeAndValidatePhone(rawText).ifPresent(p -> currentDraft.phone = p);
                }
                if ((currentDraft.address == null || currentDraft.address.isBlank()) && prevStep != CheckoutStep.ADDRESS) {
                    if (update != null && update.deliveryAddress() != null
                            && HondurasOrderValidator.isValidHondurasAddress(update.deliveryAddress(), location)) {
                        currentDraft.address = update.deliveryAddress().trim();
                        currentDraft.agencyPickup = HondurasOrderValidator.isAgencyAddress(currentDraft.address);
                    } else {
                        HondurasOrderValidator.extractCityHint(rawText).ifPresent(city -> currentDraft.addressHint = city);
                    }
                }
                if ((currentDraft.name == null || currentDraft.name.isBlank()) && prevStep != CheckoutStep.NAME
                        && update != null && HondurasOrderValidator.isValidFullName(update.customerName())) {
                    currentDraft.name = HondurasOrderValidator.extractCleanFullName(update.customerName());
                    currentDraft.recipientName = currentDraft.name;
                }
            } else {
                // Turno mixto (dato válido + pregunta en el mismo mensaje, ej. "Soy Juan Pérez, ¿tienen en negro?"):
                // guardar silenciosamente solo datos inequívocamente presentes en el mensaje sin lanzar validationError
                String normRaw = normalizeCommand(rawText);
                if (currentDraft.name == null || currentDraft.name.isBlank()) {
                    String nameCandidate = (update != null && update.customerName() != null && !update.customerName().isBlank())
                            ? update.customerName() : rawText;
                    if (HondurasOrderValidator.isValidFullName(nameCandidate)) {
                        String cleanName = HondurasOrderValidator.extractCleanFullName(nameCandidate);
                        if (containsAllNameTokens(normRaw, cleanName)) {
                            currentDraft.name = cleanName;
                            currentDraft.recipientName = cleanName;
                        }
                    }
                }
                if ((currentDraft.phone == null || currentDraft.phone.isBlank()) && prevStep != CheckoutStep.INVOICE_RTN) {
                    HondurasOrderValidator.normalizeAndValidatePhone(rawText).ifPresent(p -> currentDraft.phone = p);
                }
                if ((currentDraft.address == null || currentDraft.address.isBlank())
                        && update != null && update.deliveryAddress() != null
                        && HondurasOrderValidator.isValidHondurasAddress(update.deliveryAddress(), location)
                        && !update.deliveryAddress().contains("?")
                        && containsAllNameTokens(normRaw, update.deliveryAddress())) {
                    currentDraft.address = update.deliveryAddress().trim();
                    currentDraft.agencyPickup = HondurasOrderValidator.isAgencyAddress(currentDraft.address);
                }
                if (prevStep != CheckoutStep.ADDRESS && prevStep != CheckoutStep.PHONE
                        && hasExplicitQuantityInMessage(rawText)
                        && !isWholesaleInquiryOnly(rawText, normalizeCommand(rawText))) {
                    Integer multiQty = parseQuantityFromText(rawText);
                    if (multiQty != null && multiQty > 0) {
                        currentDraft.quantity = multiQty;
                        currentDraft.quantityConfirmed = true;
                        currentDraft.quantityLabel = multiQty + (multiQty == 1 ? " unidad" : " unidades");
                        currentDraft.recalculate();
                    }
                }
            }
        }

        String validationError = null;

        // 1. Validar entrada directa del turno actual según el paso previo (protege contra errores del LLM)
        // Si el cliente cambió de producto en este turno (productSwitched), no interpretar la frase de cambio como dirección/nombre/teléfono
        if (!isQuestion && !productSwitched && rawText != null && !rawText.isBlank()) {
            switch (prevStep) {
                case NAME -> {
                    String candidateName = (update != null && update.customerName() != null && !update.customerName().isBlank())
                            ? update.customerName() : rawText;
                    if (HondurasOrderValidator.isValidFullName(candidateName)) {
                        draft.name = HondurasOrderValidator.extractCleanFullName(candidateName);
                        draft.recipientName = draft.name;
                    } else if (HondurasOrderValidator.isValidFullName(rawText)) {
                        draft.name = HondurasOrderValidator.extractCleanFullName(rawText);
                        draft.recipientName = draft.name;
                    } else if (HondurasOrderValidator.extractCityHint(rawText).isPresent()) {
                        String cityHint = HondurasOrderValidator.extractCityHint(rawText).get();
                        draft.addressHint = cityHint;
                        validationError = "Anotamos que la entrega será en " + cityHint + ".\n\n"
                                + buildPromptForStep(tenant.id(), CheckoutStep.NAME, draft);
                    } else if (hasExplicitQuantityInMessage(rawText)) {
                        Integer qtyUpdate = parseQuantityFromText(rawText);
                        if (qtyUpdate != null && qtyUpdate > 0) {
                            draft.quantity = qtyUpdate;
                            draft.quantityConfirmed = true;
                            draft.quantityLabel = qtyUpdate + (qtyUpdate == 1 ? " unidad" : " unidades");
                            draft.recalculate();
                            validationError = "Perfecto, anotamos " + draft.quantityLabel + " de " + draft.productName
                                    + " (total " + Money.lempiras(draft.total) + " con envío gratis).\n\n"
                                    + buildPromptForStep(tenant.id(), CheckoutStep.NAME, draft);
                        } else {
                            validationError = renderCheckoutPrompt(tenant.id(), CheckoutPromptService.INVALID_NAME,
                                    Map.of("producto", draft.productName != null ? draft.productName : ""),
                                    "Para registrar tu pedido necesito tu nombre completo (nombre y al menos un apellido, por ejemplo: Carlos Mendoza):");
                        }
                    } else {
                        validationError = renderCheckoutPrompt(tenant.id(), CheckoutPromptService.INVALID_NAME,
                                Map.of("producto", draft.productName != null ? draft.productName : ""),
                                "Para registrar tu pedido necesito tu nombre completo (nombre y al menos un apellido, por ejemplo: Carlos Mendoza):");
                    }
                }
                case QUANTITY -> {
                    boolean explicitQty = hasExplicitQuantityInMessage(rawText);
                    Integer parsedQty = parseQuantityFromText(rawText);
                    Integer qtyVal = explicitQty
                            ? ((parsedQty != null && parsedQty > 0)
                                ? parsedQty
                                : (update != null && update.quantity() != null && update.quantity() > 0 ? update.quantity() : null))
                            : null;
                    if (qtyVal != null && qtyVal > 0) {
                        draft.quantity = qtyVal;
                        draft.quantityConfirmed = true;
                        draft.quantityLabel = qtyVal + (qtyVal == 1 ? " unidad" : " unidades");
                        draft.recalculate();
                    } else {
                        validationError = "Por favor indícanos en número cuántas unidades de " + draft.productName + " deseas ordenar (ejemplo: 1 o 2):";
                    }
                }
                case ADDRESS -> {
                    TenantCommercialPolicyPort addrPolicy = strategyResolver.policyFor(tenant);
                    TenantOrderValidatorPort addrValidator = strategyResolver.validatorFor(tenant);
                    if (location != null && location.lat() != null && location.lng() != null) {
                        draft.address = location.resolvedAddress();
                        draft.location = location;
                    } else if (GoogleMapsUrlResolver.containsGoogleMapsUrl(rawText)) {
                        Optional<GeoLocation> resolved = GoogleMapsUrlResolver.resolve(rawText);
                        if (resolved.isPresent()) {
                            draft.address = resolved.get().resolvedAddress();
                            draft.location = resolved.get();
                        } else {
                            draft.address = rawText.trim();
                        }
                    } else {
                        String candidateAddr = (update != null && update.deliveryAddress() != null
                                && addrValidator.isValidDeliveryAddress(tenant, update.deliveryAddress(), location))
                                ? update.deliveryAddress()
                                : rawText;
                        String trimmedCandidate = candidateAddr != null ? candidateAddr.trim() : "";
                        String combinedWithHint = trimmedCandidate;
                        // Solo combinar con addressHint si trimmedCandidate NO es ya una dirección completa válida
                        if (!addrValidator.isValidDeliveryAddress(tenant, trimmedCandidate, location)
                                && draft.addressHint != null && !draft.addressHint.isBlank()
                                && !trimmedCandidate.isBlank()
                                && !normalizeCommand(trimmedCandidate).contains(normalizeCommand(draft.addressHint))) {
                            if (addrValidator.hasConfiguredLocation(tenant, trimmedCandidate)
                                    && !addrValidator.hasConfiguredLocation(tenant, draft.addressHint)) {
                                combinedWithHint = draft.addressHint.trim() + ", " + trimmedCandidate;
                            } else {
                                combinedWithHint = trimmedCandidate + ", " + draft.addressHint.trim();
                            }
                        }

                        if (addrValidator.isValidDeliveryAddress(tenant, combinedWithHint, location)) {
                            draft.address = combinedWithHint;
                            draft.addressHint = null;
                            draft.agencyPickup = HondurasOrderValidator.isAgencyAddress(combinedWithHint);
                            Optional<DeliveryZone> matchedZone = addrPolicy.matchDeliveryZone(tenant, combinedWithHint);
                            if (matchedZone.isPresent()) {
                                draft.shippingCost = matchedZone.get().shippingCost();
                                draft.recalculate();
                                draft.depositAmount = addrPolicy.calculateDeposit(tenant, draft.total);
                            }
                        } else if (addrValidator.isPartialStreetReference(tenant, trimmedCandidate)) {
                            draft.addressHint = trimmedCandidate;
                            validationError = addrPolicy.enforceHondurasOnlyRules(tenant)
                                    ? "Anotamos tu referencia (" + trimmedCandidate + "). ¿En qué ciudad o municipio de Honduras es la entrega?"
                                    : "Anotamos tu calle/referencia (" + trimmedCandidate + "). ¿En qué colonia y código postal es la entrega (o prefieres recoger en sucursal)?";
                        } else if (addrValidator.hasConfiguredLocation(tenant, trimmedCandidate)) {
                            draft.addressHint = trimmedCandidate;
                            validationError = addrPolicy.enforceHondurasOnlyRules(tenant)
                                    ? "Anotamos la ciudad (" + trimmedCandidate + "). Por favor indícanos tu colonia, barrio o referencias de entrega (o el nombre de la Agencia Cargo Expreso):"
                                    : "Anotamos tu zona (" + trimmedCandidate + "). Por favor compártenos tu calle, número y referencias de entrega:";
                        } else {
                            validationError = buildPromptForStep(tenant.id(), CheckoutStep.ADDRESS, draft);
                        }
                    }
                }
                case PHONE -> {
                    TenantOrderValidatorPort phoneValidator = strategyResolver.validatorFor(tenant);
                    String candidatePhone = (update != null && update.customerPhone() != null
                            && phoneValidator.normalizeAndValidatePhone(tenant, update.customerPhone()).isPresent())
                            ? update.customerPhone() : rawText;
                    Optional<String> validPhone = phoneValidator.normalizeAndValidatePhone(tenant, candidatePhone);
                    if (validPhone.isEmpty()) {
                        validPhone = phoneValidator.normalizeAndValidatePhone(tenant, rawText);
                    }
                    if (validPhone.isPresent()) {
                        draft.phone = validPhone.get();
                    } else {
                        validationError = renderCheckoutPrompt(tenant.id(), CheckoutPromptService.INVALID_PHONE,
                                Map.of("nombre", draft.name != null ? draft.name : ""),
                                "Por favor indícanos un número telefónico válido para que Cargo Expreso pueda contactarte. Si solo recibe llamadas por WhatsApp, avísanos para indicarlo en la guía:");
                    }
                }
                case REQUIRES_INVOICE -> {
                    Optional<Boolean> invOpt = HondurasOrderValidator.parseInvoiceDecision(rawText);
                    if (invOpt.isPresent()) {
                        draft.invoiceAnswered = true;
                        draft.requiresInvoice = invOpt.get();
                        if (!draft.requiresInvoice) {
                            draft.rtn = "Consumidor Final (Sin RTN)";
                            draft.businessName = null;
                        }
                    } else {
                        validationError = "Si requieres factura con RTN indícanos tu número de RTN de 14 dígitos; si no, escribe Confirmar para finalizar.";
                    }
                }
                case INVOICE_RTN -> {
                    String candidateRtn = (update != null && update.rtn() != null && HondurasOrderValidator.isValidHondurasRtn(update.rtn()))
                            ? update.rtn() : rawText;
                    Optional<String> validRtn = HondurasOrderValidator.normalizeAndValidateRtn(candidateRtn);
                    if (validRtn.isEmpty()) {
                        validRtn = HondurasOrderValidator.normalizeAndValidateRtn(rawText);
                    }
                    if (validRtn.isPresent()) {
                        draft.invoiceAnswered = true;
                        draft.requiresInvoice = true;
                        draft.rtn = validRtn.get();
                    } else {
                        validationError = "El RTN en Honduras debe tener exactamente 14 dígitos numéricos (ejemplo: 08011990123456). ¿Me lo compartes completo?";
                    }
                }
                case INVOICE_BUSINESS_NAME -> {
                    String candidateBiz = (update != null && update.businessName() != null && HondurasOrderValidator.isValidBusinessName(update.businessName()))
                            ? update.businessName() : rawText;
                    if (HondurasOrderValidator.isValidBusinessName(candidateBiz)) {
                        draft.businessName = HondurasOrderValidator.extractCleanBusinessName(candidateBiz);
                    } else if (HondurasOrderValidator.isValidBusinessName(rawText)) {
                        draft.businessName = HondurasOrderValidator.extractCleanBusinessName(rawText);
                    } else {
                        validationError = "Por favor compárteme el Nombre o Razón Social completo para tu factura con RTN:";
                    }
                }
                default -> {
                    // Al iniciar compra desde IDLE (prevStep == IDLE): solo aceptar campos explícitos si son válidos
                    boolean explicitQty = hasExplicitQuantityInMessage(rawText);
                    Integer parsedQty = parseQuantityFromText(rawText);
                    if (explicitQty && parsedQty != null && parsedQty > 0) {
                        draft.quantity = parsedQty;
                        draft.quantityConfirmed = true;
                        draft.quantityLabel = draft.quantity + (draft.quantity == 1 ? " unidad" : " unidades");
                        draft.recalculate();
                    }
                    if (update != null) {
                        if (update.quantity() != null && update.quantity() > 0 && !(explicitQty && parsedQty != null)) {
                            draft.quantity = update.quantity();
                            if (explicitQty) {
                                draft.quantityConfirmed = true;
                                draft.quantityLabel = draft.quantity + (draft.quantity == 1 ? " unidad" : " unidades");
                            }
                            draft.recalculate();
                        }
                        if (HondurasOrderValidator.isValidFullName(update.customerName())) {
                            draft.name = HondurasOrderValidator.extractCleanFullName(update.customerName());
                            draft.recipientName = draft.name;
                        }
                        if (HondurasOrderValidator.isValidHondurasAddress(update.deliveryAddress(), location)) {
                            draft.address = update.deliveryAddress().trim();
                            draft.agencyPickup = HondurasOrderValidator.isAgencyAddress(draft.address);
                        }
                        Optional<String> validPhone = HondurasOrderValidator.normalizeAndValidatePhone(update.customerPhone());
                        if (validPhone.isPresent()) {
                            draft.phone = validPhone.get();
                        }
                    }
                }
            }
        }

        // Blindaje financiero: precios fijos siempre desde catálogo real en BD (sin descuentos ni rebajas)
        final CheckoutDraft finalDraft = draft;
        resolveProductBySku(finalDraft.productSku, catalog).ifPresent(dbProd -> {
            finalDraft.unitPrice = dbProd.salePrice();
            finalDraft.recalculate();
        });

        return validationError;
    }

    /** Verifica que todos los tokens relevantes (>= 2 chars) de un dato extraído realmente estén presentes en el mensaje del cliente. */
    private boolean containsAllNameTokens(String normRaw, String candidate) {
        if (normRaw == null || normRaw.isBlank() || candidate == null || candidate.isBlank()) {
            return false;
        }
        String normCandidate = normalizeCommand(candidate);
        String[] tokens = normCandidate.split("\\s+");
        int checked = 0;
        for (String t : tokens) {
            if (t.length() < 2) {
                continue;
            }
            if (!normRaw.contains(t)) {
                return false;
            }
            checked++;
        }
        return checked >= 2;
    }

    private void healPollutedCheckoutDraft(ChatSession session, List<Product> catalog) {
        CheckoutDraft draft = session.getCheckout();
        if (draft == null) {
            return;
        }
        boolean modified = false;
        if (draft.name != null && !draft.name.isBlank() && !HondurasOrderValidator.isValidFullName(draft.name)) {
            draft.name = null;
            draft.recipientName = null;
            modified = true;
        }
        if (draft.address != null && !draft.address.isBlank()
                && !HondurasOrderValidator.isValidHondurasAddress(draft.address, draft.location)) {
            draft.address = null;
            draft.location = null;
            draft.agencyPickup = false;
            modified = true;
        }
        if (draft.phone != null && !draft.phone.isBlank() && !HondurasOrderValidator.isValidHondurasPhone(draft.phone)) {
            draft.phone = null;
            modified = true;
        }
        if (draft.requiresInvoice && draft.rtn != null && !draft.rtn.isBlank()
                && !"Consumidor Final (Sin RTN)".equalsIgnoreCase(draft.rtn)
                && !HondurasOrderValidator.isValidHondurasRtn(draft.rtn)) {
            draft.rtn = null;
            modified = true;
        }
        if (modified && session.getStep() != null && session.getStep().isCheckout()) {
            Product prod = resolveProductBySku(draft.productSku, catalog).orElse(null);
            CheckoutStep cleanStep = computeNextPendingStep(draft, prod);
            if (stepOrder(session.getStep()) > stepOrder(cleanStep)
                    || (session.getStep() == CheckoutStep.CONFIRM && cleanStep != CheckoutStep.CONFIRM)) {
                session.setStep(cleanStep);
            }
        }
    }

    private boolean replyAlreadyAsksForStep(String replyText, CheckoutStep requiredStep) {
        if (replyText == null || replyText.isBlank()) {
            return false;
        }
        String lower = replyText.toLowerCase(Locale.ROOT);
        if (!lower.contains("?")) {
            return false;
        }
        return switch (requiredStep) {
            case NAME -> lower.contains("nombre");
            case QUANTITY -> lower.contains("cuántas") || lower.contains("cuantas") || lower.contains("unidades");
            case ADDRESS -> lower.contains("dirección") || lower.contains("direccion") || lower.contains("enviamos");
            case PHONE -> lower.contains("teléfono") || lower.contains("telefono") || lower.contains("número") || lower.contains("numero");
            case INVOICE_RTN -> lower.contains("rtn");
            case INVOICE_BUSINESS_NAME -> lower.contains("razón social") || lower.contains("razon social");
            default -> true;
        };
    }

    private CheckoutDraft ensureDraftForConfirmation(
            ChatSession session,
            CheckoutStep prevStep,
            DraftUpdate update,
            Product selectedProduct,
            List<Product> catalog,
            Tenant tenant,
            String rawText,
            GeoLocation location
    ) {
        CheckoutDraft draft = session.getCheckout();
        if (draft == null) {
            Product prod = selectedProduct;
            if (update != null && update.productSku() != null) {
                prod = resolveProductBySku(update.productSku(), catalog).orElse(selectedProduct);
            }
            if (prod == null) {
                return null;
            }
            int qty = (update != null && update.quantity() != null && update.quantity() > 0) ? update.quantity() : 1;
            draft = CheckoutDraft.start(prod, qty, generateOrderNumber(tenant), hasExplicitQuantityInMessage(rawText));
            session.setCheckout(draft);
        }
        if (update != null) {
            applyDraftUpdatesAndValidate(session, prevStep, update, selectedProduct, catalog, tenant, rawText, location);
        }
        return session.getCheckout();
    }

    private CheckoutStep computeNextPendingStep(CheckoutDraft d, Product currentProd) {
        if (!HondurasOrderValidator.isValidFullName(d.name)) {
            return CheckoutStep.NAME;
        }
        if (!d.quantityConfirmed || d.quantity <= 0 || (currentProd != null && d.quantity > currentProd.stock())) {
            return CheckoutStep.QUANTITY;
        }
        if (!HondurasOrderValidator.isValidHondurasAddress(d.address, d.location)) {
            return CheckoutStep.ADDRESS;
        }
        if (!HondurasOrderValidator.isValidHondurasPhone(d.phone)) {
            return CheckoutStep.PHONE;
        }
        // Solo pedir datos de factura RTN si el cliente la solicitó por iniciativa propia
        if (d.requiresInvoice) {
            if (!HondurasOrderValidator.isValidHondurasRtn(d.rtn)) {
                return CheckoutStep.INVOICE_RTN;
            }
            if (!HondurasOrderValidator.isValidBusinessName(d.businessName)) {
                return CheckoutStep.INVOICE_BUSINESS_NAME;
            }
        }
        return CheckoutStep.CONFIRM;
    }

    private int stepOrder(CheckoutStep s) {
        if (s == null) return 0;
        return switch (s) {
            case IDLE -> 0;
            case NAME -> 1;
            case QUANTITY -> 2;
            case ADDRESS -> 3;
            case PHONE -> 4;
            case REQUIRES_INVOICE -> 5;
            case INVOICE_RTN -> 6;
            case INVOICE_BUSINESS_NAME -> 7;
            case CONFIRM -> 8;
            case CANCEL_REASON, HUMAN -> 9;
        };
    }

    private String buildPromptForStep(CheckoutStep step, CheckoutDraft d) {
        return buildPromptForStep(null, step, d);
    }

    private String buildPromptForStep(String tenantId, CheckoutStep step, CheckoutDraft d) {
        Map<String, String> vars = Map.of(
                "producto", d.productName != null ? d.productName : "",
                "precio", Money.lempiras(d.unitPrice),
                "total", Money.lempiras(d.total),
                "nombre", d.name != null ? d.name : "",
                "direccion", d.address != null ? d.address : ""
        );
        return switch (step) {
            case NAME -> renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_NAME, vars,
                    "Para apartar tu " + d.productName + ", ¿cuál es tu nombre completo (nombre y apellido)?");
            case QUANTITY -> renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_QUANTITY, vars,
                    "Gracias, " + d.name + ". ¿Cuántas unidades de " + d.productName + " deseas ordenar? (Ejemplo: 1, 2):");
            case ADDRESS -> renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_ADDRESS, vars,
                    "Anotado. ¿A dónde te lo enviamos? Escríbenos tu dirección como se la explicarías al repartidor, incluyendo tu ciudad o municipio (o el nombre de la Agencia Cargo Expreso si prefieres recogerlo):");
            case PHONE -> renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_PHONE, vars,
                    "Dirección registrada. ¿A qué número telefónico te contactará Cargo Expreso? Si ese número solo recibe llamadas por WhatsApp, avísanos para dejarlo indicado en tu guía.");
            case INVOICE_RTN -> renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_RTN, vars,
                    "Por favor indícanos tu número de RTN de Honduras (14 dígitos numéricos, ejemplo: 08011990123456):");
            case INVOICE_BUSINESS_NAME -> renderCheckoutPrompt(tenantId, CheckoutPromptService.ASK_BUSINESS_NAME,
                    Map.of("rtn", d.rtn != null ? d.rtn : "", "nombre", d.name != null ? d.name : ""),
                    "RTN registrado (" + d.rtn + "). ¿Cuál es el Nombre o Razón Social de la empresa para la factura?");
            case CONFIRM -> buildConciseOrderSummary(tenantId, d);
            default -> "Hola, ¿en qué puedo ayudarte?";
        };
    }

    private String renderCheckoutPrompt(String tenantId, String stepKey, Map<String, String> vars, String fallback) {
        if (checkoutPromptService != null && tenantId != null) {
            String rendered = checkoutPromptService.render(tenantId, stepKey, vars);
            if (rendered != null && !rendered.isBlank()) {
                return rendered;
            }
        }
        return fallback;
    }

    private String buildConciseOrderSummary(CheckoutDraft d) {
        return buildConciseOrderSummary(null, d);
    }

    private String buildConciseOrderSummary(String tenantId, CheckoutDraft d) {
        String window = HondurasDeliveryPolicy.estimateDeliveryWindow(d.address);
        String waNote = d.whatsappOnly ? " (Solo llamadas por WhatsApp)" : "";
        String invLine = d.requiresInvoice
                ? "\n- Factura RTN: " + d.rtn + (d.businessName != null && !d.businessName.isBlank() ? " (" + d.businessName + ")" : "")
                : "";
        Map<String, String> vars = Map.of(
                "producto", d.effectiveProductLabel(),
                "cantidad", d.effectiveQuantityLabel(),
                "total", Money.lempiras(d.total),
                "nombre", d.name != null ? d.name : "",
                "telefono", d.phone != null ? d.phone : "",
                "nota_whatsapp", waNote,
                "ventana", window,
                "direccion", d.address != null ? d.address : "",
                "factura", invLine
        );
        if (checkoutPromptService != null && tenantId != null) {
            String rendered = checkoutPromptService.render(tenantId, CheckoutPromptService.CONFIRM_SUMMARY, vars);
            if (rendered != null && !rendered.isBlank()) {
                return rendered;
            }
        }
        return "Resumen de tu pedido listo para confirmar:\n"
                + "- Producto: " + d.effectiveProductLabel() + " (" + d.effectiveQuantityLabel() + ")\n"
                + "- Total: " + Money.lempiras(d.total) + " (Envío gratis)\n"
                + "- Cliente: " + d.name + " | Tel: " + d.phone + waNote + "\n"
                + "- Entrega estimada (" + window + "): " + d.address
                + invLine + "\n\n"
                + "Escribe Confirmar para registrar tu pedido.";
    }

    /**
     * A5 + A4: Maneja el flujo determinista de Modificar datos desde CONFIRM sin perder el borrador.
     */
    private Optional<BotReply> tryHandleOrderModification(
            String tenantId,
            ChatSession session,
            CheckoutStep prevStep,
            List<Product> catalog,
            String rawText,
            String normText,
            GeoLocation location
    ) {
        CheckoutDraft draft = session.getCheckout();
        if (draft == null || prevStep != CheckoutStep.CONFIRM) {
            return Optional.empty();
        }

        // Si solo avisó "solo llamadas por WhatsApp" mientras ve el resumen, actualizar observación y re-mostrar resumen
        if (HondurasOrderValidator.isWhatsappOnlyMention(rawText) && !draft.whatsappOnly
                && !containsAny(normText, "confirmar", "confirmo")) {
            draft.whatsappOnly = true;
            String reply = "Perfecto, dejamos anotado en tu guía que el número solo recibe llamadas por WhatsApp.\n\n"
                    + buildConciseOrderSummary(tenantId, draft);
            return Optional.of(BotReply.text(reply).orderDraft(draft).build(CheckoutStep.CONFIRM));
        }

        boolean wantsModifyGeneric = "modificar".equals(normText)
                || "modificar datos".equals(normText)
                || "cambiar datos".equals(normText)
                || "editar".equals(normText)
                || "editar datos".equals(normText)
                || "btn_modify".equals(normText);

        if (wantsModifyGeneric) {
            draft.pendingEdit = "ASK";
            String ask = renderCheckoutPrompt(tenantId, CheckoutPromptService.MODIFY_PROMPT,
                    Map.of("nombre", draft.name != null ? draft.name : "", "producto", draft.productName != null ? draft.productName : ""),
                    "Con gusto actualizamos tu pedido. ¿Qué dato deseas cambiar? Puedes indicarme Nombre, Cantidad, Dirección o Teléfono (por ejemplo: \"Cambiar dirección a...\" o \"Quiero 2 unidades\"):");
            return Optional.of(BotReply.text(ask).orderDraft(draft).build(CheckoutStep.CONFIRM));
        }

        boolean inModifyChoice = "ASK".equals(draft.pendingEdit)
                || normText.startsWith("modificar ")
                || normText.startsWith("cambiar ")
                || normText.startsWith("cambia ")
                || normText.startsWith("corregir ")
                || normText.startsWith("corrige ")
                || normText.startsWith("actualizar ")
                || normText.startsWith("actualiza ")
                || ((normText.contains("telefono") || normText.contains("celular") || normText.contains("numero"))
                        && HondurasOrderValidator.normalizeAndValidatePhone(rawText).isPresent());

        if (!inModifyChoice) {
            return Optional.empty();
        }

        // 1. Modificar dirección
        if (containsAny(normText, "direccion", "entrega", "envio", "domicilio", "agencia")) {
            draft.pendingEdit = null;
            String cleaned = rawText.replaceAll("(?i)^(?:modificar|cambiar|corregir)?\\s*(?:la\\s+|mi\\s+)?(?:direcci[oó]n|entrega|env[ií]o)\\s*(?:a|por|:)?\\s*", "").trim();
            if (HondurasOrderValidator.isValidHondurasAddress(cleaned, location)) {
                draft.address = cleaned;
                draft.agencyPickup = HondurasOrderValidator.isAgencyAddress(cleaned);
                return Optional.of(BotReply.text("Listo, actualizamos tu dirección.\n\n" + buildConciseOrderSummary(tenantId, draft))
                        .orderDraft(draft).build(CheckoutStep.CONFIRM));
            }
            draft.address = "";
            session.setStep(CheckoutStep.ADDRESS);
            return Optional.of(BotReply.text(buildPromptForStep(tenantId, CheckoutStep.ADDRESS, draft))
                    .orderDraft(draft).build(CheckoutStep.ADDRESS));
        }

        // 2. Modificar nombre
        if (containsAny(normText, "nombre", "cliente", "destinatario")) {
            draft.pendingEdit = null;
            String cleaned = rawText.replaceAll("(?i)^(?:modificar|cambiar|corregir)?\\s*(?:el\\s+|mi\\s+)?(?:nombre|cliente|destinatario)\\s*(?:a|por|:)?\\s*", "").trim();
            if (HondurasOrderValidator.isValidFullName(cleaned)) {
                draft.name = HondurasOrderValidator.extractCleanFullName(cleaned);
                draft.recipientName = draft.name;
                return Optional.of(BotReply.text("Listo, actualizamos el nombre a " + draft.name + ".\n\n" + buildConciseOrderSummary(tenantId, draft))
                        .orderDraft(draft).build(CheckoutStep.CONFIRM));
            }
            draft.name = "";
            draft.recipientName = "";
            session.setStep(CheckoutStep.NAME);
            return Optional.of(BotReply.text(buildPromptForStep(tenantId, CheckoutStep.NAME, draft))
                    .orderDraft(draft).build(CheckoutStep.NAME));
        }

        // 3. Modificar teléfono
        if (containsAny(normText, "telefono", "celular", "numero", "whatsapp")) {
            draft.pendingEdit = null;
            if (HondurasOrderValidator.isWhatsappOnlyMention(rawText)) {
                draft.whatsappOnly = true;
            }
            Optional<String> newPhone = HondurasOrderValidator.normalizeAndValidatePhone(rawText);
            if (newPhone.isPresent()) {
                draft.phone = newPhone.get();
                return Optional.of(BotReply.text("Listo, actualizamos tu teléfono a " + draft.phone + ".\n\n" + buildConciseOrderSummary(tenantId, draft))
                        .orderDraft(draft).build(CheckoutStep.CONFIRM));
            }
            draft.phone = "";
            session.setStep(CheckoutStep.PHONE);
            return Optional.of(BotReply.text(buildPromptForStep(tenantId, CheckoutStep.PHONE, draft))
                    .orderDraft(draft).build(CheckoutStep.PHONE));
        }

        // 4. Modificar cantidad
        if (containsAny(normText, "cantidad", "unidades", "piezas", "unidad", "pieza") || hasExplicitQuantityInMessage(rawText)) {
            draft.pendingEdit = null;
            Integer newQty = parseQuantityFromText(rawText);
            if (newQty != null && newQty > 0) {
                Product prod = resolveProductBySku(draft.productSku, catalog).orElse(null);
                int limit = HondurasDeliveryPolicy.humanHandoverThreshold(prod, catalog);
                if (prod != null && newQty >= limit) {
                    session.setCheckout(null);
                    session.handoverToHuman();
                    return Optional.of(BotReply.text(HondurasDeliveryPolicy.buildHumanHandoverForQuantityReply(prod, newQty))
                            .human(true).build(CheckoutStep.HUMAN));
                }
                draft.quantity = newQty;
                draft.quantityConfirmed = true;
                draft.quantityLabel = newQty + (newQty == 1 ? " unidad" : " unidades");
                draft.recalculate();
                return Optional.of(BotReply.text("Listo, actualizamos la cantidad a " + draft.quantityLabel + ".\n\n" + buildConciseOrderSummary(tenantId, draft))
                        .orderDraft(draft).build(CheckoutStep.CONFIRM));
            }
            draft.quantityConfirmed = false;
            session.setStep(CheckoutStep.QUANTITY);
            return Optional.of(BotReply.text(buildPromptForStep(tenantId, CheckoutStep.QUANTITY, draft))
                    .orderDraft(draft).build(CheckoutStep.QUANTITY));
        }

        return Optional.empty();
    }

    // =========================================================================
    // CAPA BD-PRIMERO: CAMPAÑAS, SINÓNIMOS, REGLAS FAQ Y CANTIDAD HOMOLOGADA
    // =========================================================================

    private Optional<Product> matchCampaignProduct(
            String rawText,
            String normText,
            List<CampaignContext> campaigns,
            List<Product> catalog
    ) {
        if (campaigns == null || campaigns.isEmpty() || (rawText == null || rawText.isBlank())) {
            return Optional.empty();
        }
        String rawLower = rawText.toLowerCase(Locale.ROOT);
        for (CampaignContext c : campaigns) {
            boolean matched = false;
            if (c.url() != null && !c.url().isBlank() && rawLower.contains(c.url().trim().toLowerCase(Locale.ROOT))) {
                matched = true;
            } else if (c.headline() != null && c.headline().trim().length() >= 8) {
                String normHeadline = normalizeCommand(c.headline());
                if (!normHeadline.isBlank() && normText.contains(normHeadline)) {
                    matched = true;
                }
            }
            if (matched && c.sku() != null && !c.sku().isBlank()) {
                Optional<Product> p = resolveProductBySku(c.sku(), catalog);
                if (p.isPresent()) return p;
            }
        }
        return Optional.empty();
    }

    private String expandWithDbSynonyms(String normText, List<RuleContext> activeRules) {
        if (normText == null || normText.isBlank() || activeRules == null || activeRules.isEmpty()) {
            return normText != null ? normText : "";
        }
        StringBuilder expanded = new StringBuilder(normText);
        String padded = " " + normText + " ";
        for (RuleContext r : activeRules) {
            if (!"Sinónimos y Términos Equivalentes".equals(r.category()) || r.trainingPhrases() == null) {
                continue;
            }
            String normConcept = normalizeCommand(r.name());
            for (String word : r.trainingPhrases()) {
                String nw = normalizeCommand(word);
                if (!nw.isBlank() && padded.contains(" " + nw + " ")) {
                    if (!normConcept.isBlank() && !padded.contains(" " + normConcept + " ")) {
                        expanded.append(" ").append(normConcept);
                    }
                }
            }
        }
        return expanded.toString().trim();
    }

    private static final Set<String> FAQ_STOPWORDS = Set.of(
            "el", "la", "los", "las", "un", "una", "unos", "unas",
            "de", "del", "en", "con", "por", "para", "a", "al",
            "y", "o", "u", "que", "si", "no", "me", "te", "se", "lo", "le",
            "es", "son", "esta", "estan", "hay", "tu", "su", "mi", "yo", "ya",
            "oye", "hola", "oiga", "buenas", "disculpa", "pregunte", "pregunta", "eso"
    );

    private static final Set<String> DISTINCTIVE_FAQ_TOKENS = Set.of(
            "forza", "dhl", "fedex", "servientrega", "paqueteria",
            "roatan", "utila", "guanaja", "islas",
            "banpais", "ficohsa", "bac", "atlantida", "occidente", "rtn",
            "ia", "bot", "robot", "chatbot", "maquina", "whatsapp"
    );

    private Optional<BotReply> tryMatchDbFaqRule(
            String tenantId,
            ChatSession session,
            CheckoutStep prevStep,
            List<Product> catalog,
            List<RuleContext> activeRules,
            String rawText,
            String normText,
            String expandedNormText,
            GeoLocation location
    ) {
        if (activeRules == null || activeRules.isEmpty() || normText == null || normText.isBlank()) {
            return Optional.empty();
        }
        // No interceptar como FAQ si el cliente está respondiendo un dato válido del paso actual
        if (prevStep == CheckoutStep.NAME && HondurasOrderValidator.isValidFullName(rawText)) return Optional.empty();
        if (prevStep == CheckoutStep.ADDRESS && HondurasOrderValidator.isValidHondurasAddress(rawText, location)) return Optional.empty();
        if (prevStep == CheckoutStep.PHONE && HondurasOrderValidator.isValidHondurasPhone(rawText)) return Optional.empty();
        if (prevStep == CheckoutStep.CONFIRM && containsAny(normText, "confirmar", "confirmo", "modificar", "cambiar")) return Optional.empty();
        if (isPhotoQuery(normText) || isRealPhotosQuery(normText) || isVideoQuery(normText)) return Optional.empty();
        if (isMultiUnitPriceQuery(normText, rawText)) return Optional.empty();

        String faqNorm = normalizeFaqText(normText);
        String expandedFaqNorm = normalizeFaqText(expandedNormText);
        Set<String> queryTokens = extractFaqTokens(expandedFaqNorm);

        RuleContext bestRule = null;
        int bestScore = 0;

        for (RuleContext rule : activeRules) {
            if ("Sinónimos y Términos Equivalentes".equals(rule.category())
                    || "Flujo de Compra (Referencia Oficial)".equals(rule.category())) continue;
            if (rule.trainingPhrases() == null || rule.trainingPhrases().isEmpty()) continue;

            for (String phrase : rule.trainingPhrases()) {
                String np = normalizeFaqText(normalizeCommand(phrase));
                if (np.length() < 3) continue;

                int score = 0;
                if (faqNorm.equals(np) || expandedFaqNorm.equals(np)) {
                    score = 200 + np.length();
                } else if (faqNorm.contains(np) || expandedFaqNorm.contains(np)) {
                    if (np.length() >= 6 || np.contains(" ")) {
                        score = 120 + np.length();
                    }
                }

                if (score == 0 && !queryTokens.isEmpty()) {
                    Set<String> phraseTokens = extractFaqTokens(np);
                    if (!phraseTokens.isEmpty()) {
                        int matched = 0;
                        boolean distinctiveMatched = false;
                        for (String pt : phraseTokens) {
                            if (queryTokens.contains(pt)) {
                                matched++;
                                if (DISTINCTIVE_FAQ_TOKENS.contains(pt)) {
                                    distinctiveMatched = true;
                                }
                            }
                        }
                        if (matched == phraseTokens.size() && (matched >= 2 || distinctiveMatched)) {
                            score = 130 + matched * 15;
                        } else if (matched >= 1 && distinctiveMatched && phraseTokens.size() <= 4) {
                            score = 80 + matched * 20;
                        }
                    }
                }

                if (score > bestScore) {
                    bestScore = score;
                    bestRule = rule;
                }
            }
        }

        if (bestRule == null || bestScore < 95) {
            return Optional.empty();
        }

        boolean isIdentityRule = "Atención".equalsIgnoreCase(bestRule.category())
                || (bestRule.name() != null && bestRule.name().toLowerCase(Locale.ROOT).contains("identidad"));

        Product currentProd = isIdentityRule ? null : resolveProductBySku(session.getSelectedSku(), catalog).orElse(null);
        if (currentProd == null && !isIdentityRule && session.getCheckout() != null) {
            currentProd = resolveProductBySku(session.getCheckout().productSku, catalog).orElse(null);
        }
        if (currentProd == null && !isIdentityRule) {
            currentProd = matchProductFromCatalog(expandedNormText, catalog).orElse(null);
        }
        String baseReply = bestRule.response();
        if (baseReply == null || baseReply.isBlank()) {
            if (currentProd != null) {
                baseReply = currentProd.inStock() ? bestRule.responseInStock() : bestRule.responseOutOfStock();
            } else {
                baseReply = bestRule.responseInStock();
            }
        }
        if (baseReply == null || baseReply.isBlank()) {
            return Optional.empty();
        }

        // Regla Precio-Primero: en consultas de "cuanto es lo menos" / descuento / rebaja,
        // siempre lanzar primero el precio real del producto desde BD y después la política de precio fijo.
        boolean isPriceDiscountRule = "Precios".equalsIgnoreCase(bestRule.category())
                || (bestRule.name() != null && (bestRule.name().toLowerCase(Locale.ROOT).contains("mejor precio")
                || bestRule.name().toLowerCase(Locale.ROOT).contains("descuento")));
        if (isPriceDiscountRule && currentProd != null) {
            String formattedPrice = Money.lempiras(currentProd.salePrice());
            if (!baseReply.contains(formattedPrice)) {
                baseReply = "El precio de " + currentProd.name() + " es " + formattedPrice + ". " + baseReply;
            }
        }

        String finalReply = HondurasDeliveryPolicy.sanitizeCustomerReply(baseReply);
        boolean isRepeatedClarification = containsAny(normText,
                "pregunte", "te pregunte", "ya te dije", "no me contestaste", "eso no pregunte", "no respondiste");
        if (isRepeatedClarification && !finalReply.toLowerCase(Locale.ROOT).startsWith("disculpa")) {
            finalReply = "Disculpa la confusión. " + finalReply;
        }
        CheckoutStep stepToKeep = prevStep;

        // Nunca cortar el flujo de compra: si hay borrador activo, continuar pidiendo el dato pendiente
        if (session.inCheckout() && session.getCheckout() != null) {
            CheckoutDraft draft = session.getCheckout();
            Product prodForDraft = resolveProductBySku(draft.productSku, catalog).orElse(currentProd);
            CheckoutStep required = computeNextPendingStep(draft, prodForDraft);
            session.setStep(required);
            stepToKeep = required;
            if (required == CheckoutStep.CONFIRM && prevStep == CheckoutStep.CONFIRM) {
                finalReply = finalReply + "\n\nSi deseas continuar con tu pedido, escribe Confirmar (o dime si quieres modificar algún dato).";
            } else {
                finalReply = finalReply + "\n\n" + buildPromptForStep(tenantId, required, draft);
            }
        }

        if (isIdentityRule && !session.inCheckout()) {
            return Optional.of(BotReply.text(finalReply).build(stepToKeep));
        }

        return Optional.of(BotReply.text(finalReply)
                .product(currentProd)
                .orderDraft(session.getCheckout())
                .build(stepToKeep));
    }

    private String normalizeFaqText(String norm) {
        if (norm == null || norm.isBlank()) {
            return "";
        }
        return norm
                .replaceAll("\\bfor[sz]a\\b", "forza")
                .replaceAll("\\bforssa\\b", "forza")
                .replaceAll("\\bkiero\\b", "quiero")
                .replaceAll("\\bpresio\\b", "precio")
                .replaceAll("\\bmand[ae]n\\b", "envian")
                .replaceAll("\\bxq\\b", "porque")
                .replaceAll("\\bq\\b", "que")
                .replaceAll("\\bpa\\b", "para")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private Set<String> extractFaqTokens(String text) {
        Set<String> tokens = new HashSet<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }
        for (String t : text.split("\\s+")) {
            if (t.isBlank() || FAQ_STOPWORDS.contains(t)) {
                continue;
            }
            if (t.length() >= 3 || DISTINCTIVE_FAQ_TOKENS.contains(t)) {
                tokens.add(t);
            }
        }
        return tokens;
    }

    private Optional<BotReply> tryHandlePureQuantityIntent(
            Tenant tenant,
            ChatSession session,
            CheckoutStep prevStep,
            List<Product> catalog,
            String rawText,
            String normText,
            String expandedNormText
    ) {
        if (rawText == null || rawText.isBlank()) return Optional.empty();
        if (rawText.contains("?") || rawText.contains("¿")) return Optional.empty();
        if (isPhotoQuery(normText) || isRealPhotosQuery(normText) || isVideoQuery(normText)) return Optional.empty();
        if (isCheckoutQuestion(rawText, normText, prevStep, null)) return Optional.empty();
        if (looksLikeAddressText(rawText)) return Optional.empty();
        if (HondurasOrderValidator.isValidFullName(rawText)) return Optional.empty();
        if (HondurasOrderValidator.isValidHondurasPhone(rawText)) return Optional.empty();
        if (prevStep == CheckoutStep.PHONE || prevStep == CheckoutStep.INVOICE_RTN || prevStep == CheckoutStep.INVOICE_BUSINESS_NAME) {
            return Optional.empty();
        }

        // Detectar frases de intención de cantidad ("quiero 3", "quiero 3 piezas", "dame 2", "serian 3", "3 unidades")
        boolean hasQtyPhrase = containsAny(normText, "quiero", "kiero", "dame", "necesito", "serian", "ponme", "mandame", "llevo")
                || normText.matches("^\\d{1,2}(\\s+(piezas?|unidades?|sillas?|sets?))?$")
                || normText.matches("^(uno|una|dos|tres|cuatro|cinco|seis|siete|ocho)(\\s+(piezas?|unidades?|sillas?|sets?))?$");
        if (!hasQtyPhrase || !hasExplicitQuantityInMessage(rawText)) {
            return Optional.empty();
        }

        Integer qty = parseQuantityFromText(rawText);
        if (qty == null || qty <= 0) {
            return Optional.empty();
        }

        // Resolver producto: primero del mensaje (con sinónimos), luego del borrador o de la sesión
        Product prod = matchProductFromCatalog(expandedNormText, catalog)
                .orElseGet(() -> {
                    if (session.getCheckout() != null) {
                        return resolveProductBySku(session.getCheckout().productSku, catalog).orElse(null);
                    }
                    return resolveProductBySku(session.getSelectedSku(), catalog).orElse(null);
                });
        if (prod == null) {
            return Optional.empty();
        }

        session.setSelectedSku(prod.sku());
        session.addOfferedSku(prod.sku());

        // 1. Validar stock en tiempo real directo desde PostgreSQL (sin depender de caché Redis)
        Product freshProd = resolveFreshProductFromDb(tenant.id(), prod.sku(), prod);
        if (freshProd == null || freshProd.stock() <= 0) {
            Product ref = freshProd != null ? freshProd : prod;
            String outMsg = "El modelo " + ref.name() + " se encuentra temporalmente agotado. ¿Te gustaría que te muestre otro modelo similar disponible?";
            session.setCheckout(null);
            session.setStep(CheckoutStep.IDLE);
            return Optional.of(BotReply.text(outMsg).product(ref).build(CheckoutStep.IDLE));
        }
        prod = freshProd;

        // 2. Validar stock suficiente ANTES de escalar a mayoreo (nunca aceptar 3 si solo hay 2 en stock)
        if (qty > prod.stock()) {
            String lowStockMsg = "De momento no contamos con " + qty + " unidades en stock; solo nos quedan " + prod.stock()
                    + (prod.stock() == 1 ? " unidad disponible" : " unidades disponibles")
                    + " de " + prod.name() + ". ¿Te gustaría apartar "
                    + (prod.stock() == 1 ? "esa unidad?" : "las " + prod.stock() + " disponibles?");
            return Optional.of(BotReply.text(lowStockMsg).product(prod).orderDraft(session.getCheckout()).build(prevStep));
        }

        // 3. Validar regla de especialista de mayoreo (SET >= 2, individuales >= 5) solo si hay stock suficiente
        int handoverLimit = HondurasDeliveryPolicy.humanHandoverThreshold(prod, catalog);
        if (qty >= handoverLimit) {
            session.setCheckout(null);
            session.handoverToHuman();
            String qtyLbl = qty + (qty == 1 ? " unidad" : " unidades");
            String handoverMsg = renderCheckoutPrompt(tenant.id(), CheckoutPromptService.WHOLESALE_HANDOVER,
                    Map.of("cantidad", qtyLbl, "producto", prod.name()),
                    HondurasDeliveryPolicy.buildHumanHandoverForQuantityReply(prod, qty));
            return Optional.of(BotReply.text(handoverMsg).product(prod).human(true).build(CheckoutStep.HUMAN));
        }

        // 3. Crear o actualizar borrador SIN PERDER ningún dato previo (nombre, dirección, teléfono, whatsappOnly)
        CheckoutDraft draft = session.getCheckout();
        if (draft == null) {
            draft = CheckoutDraft.start(prod, qty, generateOrderNumber(tenant), true);
            session.setCheckout(draft);
        } else {
            if (!prod.sku().equalsIgnoreCase(draft.productSku)) {
                draft.applyProduct(prod);
            }
            draft.quantity = qty;
            draft.quantityConfirmed = true;
            draft.quantityLabel = qty + (qty == 1 ? " unidad" : " unidades");
            draft.recalculate();
        }

        CheckoutStep nextRequired = computeNextPendingStep(draft, prod);
        session.setStep(nextRequired);

        String qtyHeader = renderCheckoutPrompt(tenant.id(), CheckoutPromptService.MULTI_UNIT_QUOTE,
                Map.of(
                        "cantidad", draft.quantityLabel,
                        "producto", prod.name(),
                        "total", Money.lempiras(draft.total),
                        "precio", Money.lempiras(prod.salePrice())
                ),
                "Perfecto, anotamos " + draft.quantityLabel + " de " + prod.name()
                        + " (total " + Money.lempiras(draft.total) + " con envío gratis y pago contra entrega).");
        String reply = qtyHeader + "\n\n" + buildPromptForStep(tenant.id(), nextRequired, draft);

        return Optional.of(BotReply.text(HondurasDeliveryPolicy.sanitizeCustomerReply(reply))
                .product(prod)
                .orderDraft(draft)
                .build(nextRequired));
    }

    // =========================================================================
    // CONSULTAS ESTRICTAS DESDE POSTGRESQL (SKU, REGLAS, SINÓNIMOS, ÓRDENES)
    // =========================================================================
    private Optional<Product> resolveProductBySku(String sku, List<Product> catalog) {
        if (sku == null || sku.isBlank()) {
            return Optional.empty();
        }
        String cleanSku = sku.trim();
        Optional<Product> exact = catalog.stream()
                .filter(p -> p.sku().equalsIgnoreCase(cleanSku))
                .findFirst();
        if (exact.isPresent()) {
            return exact;
        }
        return catalog.stream()
                .filter(p -> p.keywords() != null && p.keywords().stream()
                        .anyMatch(kw -> kw != null && kw.equalsIgnoreCase(cleanSku)))
                .findFirst();
    }

    private Product resolveFreshProductFromDb(String tenantId, String compositeSku, Product fallback) {
        if (compositeSku != null && !compositeSku.isBlank()) {
            String primarySku = compositeSku.split("\\s*\\+\\s*")[0].trim();
            if (!primarySku.isEmpty()) {
                Optional<Product> fresh = productRepo.findFreshBySku(tenantId, primarySku);
                if (fresh.isPresent()) {
                    return fresh.get();
                }
            }
        }
        if (fallback != null && fallback.id() != null) {
            Optional<Product> freshById = productRepo.findById(fallback.id());
            if (freshById.isPresent()) {
                return freshById.get();
            }
        }
        if (fallback != null && fallback.sku() != null && !fallback.sku().isBlank()) {
            Optional<Product> freshByFallbackSku = productRepo.findFreshBySku(tenantId, fallback.sku());
            if (freshByFallbackSku.isPresent()) {
                return freshByFallbackSku.get();
            }
        }
        return null;
    }

    private List<OrderStockItem> resolveOrderStockItemsFromDb(String tenantId, CheckoutDraft draft, Product selectedFallback) {
        List<OrderStockItem> items = new ArrayList<>();
        String rawSku = draft != null ? draft.productSku : null;
        if (rawSku == null || rawSku.isBlank()) {
            Product single = resolveFreshProductFromDb(tenantId, null, selectedFallback);
            if (single != null) {
                items.add(new OrderStockItem(single, draft != null ? Math.max(1, draft.quantity) : 1));
            }
            return items;
        }
        String[] skuParts = rawSku.split("\\s*\\+\\s*");
        for (int i = 0; i < skuParts.length; i++) {
            String cleanPart = skuParts[i].trim();
            if (cleanPart.isEmpty()) {
                continue;
            }
            int qty = (i == 0 && draft != null) ? Math.max(1, draft.quantity) : 1;
            Product fallback = (i == 0) ? selectedFallback : null;
            Product fresh = resolveFreshProductFromDb(tenantId, cleanPart, fallback);
            items.add(new OrderStockItem(fresh, qty));
        }
        return items;
    }

    private Order confirmOrderWithAtomicStock(
            String tenantId,
            Tenant tenant,
            CheckoutDraft draft,
            IncomingMessage msg,
            List<OrderStockItem> items
    ) {
        if (items == null || items.isEmpty()) {
            throw new InsufficientStockException(draft.productName != null ? draft.productName : "el producto");
        }
        if (transactionManager != null) {
            TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
            txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            Order created = txTemplate.execute(status -> executeAtomicOrderAndStock(tenantId, tenant, draft, msg, items, null));
            if (created == null) {
                throw new InsufficientStockException(draft.productName != null ? draft.productName : "el producto");
            }
            return created;
        }
        List<OrderStockItem> decrementedInFallback = new ArrayList<>();
        try {
            return executeAtomicOrderAndStock(tenantId, tenant, draft, msg, items, decrementedInFallback);
        } catch (InsufficientStockException ex) {
            for (OrderStockItem prev : decrementedInFallback) {
                if (prev.product() != null && prev.product().id() != null) {
                    productRepo.restoreStock(tenantId, prev.product().id(), prev.quantity());
                }
            }
            throw ex;
        }
    }

    private Order executeAtomicOrderAndStock(
            String tenantId,
            Tenant tenant,
            CheckoutDraft draft,
            IncomingMessage msg,
            List<OrderStockItem> items,
            List<OrderStockItem> decrementedTracker
    ) {
        for (OrderStockItem item : items) {
            Product prod = item.product();
            if (prod == null || prod.id() == null) {
                throw new InsufficientStockException(draft.productName != null ? draft.productName : "el producto");
            }
            boolean decremented = productRepo.tryDecrementStock(tenantId, prod.id(), item.quantity());
            if (!decremented) {
                throw new InsufficientStockException(prod.name());
            }
            if (decrementedTracker != null) {
                decrementedTracker.add(item);
            }
        }

        if (!draft.requiresInvoice && (draft.rtn == null || draft.rtn.isBlank())) {
            draft.rtn = "Consumidor Final (Sin RTN)";
        }
        if (draft.orderNumber == null || draft.orderNumber.isBlank() || orderRepo.existsByOrderNumber(draft.orderNumber)) {
            draft.orderNumber = generateOrderNumber(tenant);
        }
        Order orderToSave = Order.fromDraft(
                tenantId,
                draft,
                msg.channel() != null ? msg.channel().name() : "WEB",
                msg.customerId(),
                msg.clientIp()
        );
        return orderRepo.save(orderToSave);
    }

    private void restoreOrderStockAtomically(String tenantId, String compositeSku, int primaryQuantity) {
        if (compositeSku == null || compositeSku.isBlank()) {
            return;
        }
        String[] skuParts = compositeSku.split("\\s*\\+\\s*");
        for (int i = 0; i < skuParts.length; i++) {
            String cleanPart = skuParts[i].trim();
            if (cleanPart.isEmpty()) {
                continue;
            }
            int qty = (i == 0) ? Math.max(1, primaryQuantity) : 1;
            productRepo.findFreshBySku(tenantId, cleanPart)
                    .ifPresent(prod -> productRepo.restoreStock(tenantId, prod.id(), qty));
        }
    }

    private String buildSoldOutOnConfirmationReply(String soldOutName, Product referenceProd, List<Product> catalog) {
        String nameLabel = (soldOutName != null && !soldOutName.isBlank()) ? soldOutName : "este producto";
        StringBuilder sb = new StringBuilder();
        sb.append("Disculpa la molestia, el modelo ").append(nameLabel)
                .append(" se acaba de agotar en nuestra sala de ventas antes de confirmar tu orden, por lo que no se realizó ningún registro.");

        List<Product> alternatives = new ArrayList<>();
        if (catalog != null && !catalog.isEmpty()) {
            String targetCategory = referenceProd != null && referenceProd.category() != null
                    ? referenceProd.category().trim() : null;
            for (Product candidate : catalog) {
                if (!candidate.active() || candidate.stock() <= 0) {
                    continue;
                }
                if (referenceProd != null && candidate.sku().equalsIgnoreCase(referenceProd.sku())) {
                    continue;
                }
                if (targetCategory == null || (candidate.category() != null
                        && candidate.category().equalsIgnoreCase(targetCategory))) {
                    alternatives.add(candidate);
                    if (alternatives.size() >= 3) {
                        break;
                    }
                }
            }
        }

        if (!alternatives.isEmpty()) {
            sb.append(" Con gusto te muestro alternativas similares disponibles ahora mismo:\n");
            for (Product alt : alternatives) {
                sb.append("- ").append(alt.name()).append(" a ").append(Money.lempiras(alt.salePrice())).append("\n");
            }
            sb.append("\n¿Te gustaría consultar alguno de estos modelos o verificar cuándo reingresa?");
        } else {
            sb.append(" Con gusto puedo verificar nueva disponibilidad o ayudarte con otro modelo de nuestro catálogo. ¿Qué te gustaría consultar?");
        }
        return HondurasDeliveryPolicy.sanitizeCustomerReply(sb.toString());
    }

    private record OrderStockItem(Product product, int quantity) {}

    private static final class InsufficientStockException extends RuntimeException {
        private final String productName;

        InsufficientStockException(String productName) {
            super("Stock insuficiente para " + productName);
            this.productName = productName;
        }

        String getProductName() {
            return productName;
        }
    }

    private List<RuleContext> loadActiveRules(String tenantId) {
        List<RuleContext> result = new ArrayList<>();
        if (botRuleRepo != null) {
            try {
                var ruleEntities = botRuleRepo.findByTenantIdOrderByCreatedAtAsc(tenantId);
                if (ruleEntities.isEmpty() && !"smak".equalsIgnoreCase(tenantId)) {
                    ruleEntities = botRuleRepo.findByTenantIdOrderByCreatedAtAsc("smak");
                }
                ruleEntities.stream()
                        .filter(r -> Boolean.TRUE.equals(r.getEnabled()))
                        .forEach(r -> {
                            String resp = r.getResponse();
                            if (resp == null || resp.isBlank()) {
                                resp = r.getResponseInStock();
                            }
                            if ((resp != null && !resp.isBlank()) || r.getResponseInStock() != null) {
                                result.add(new RuleContext(
                                        r.getName(),
                                        r.getCategory(),
                                        r.getTrainingPhrases() != null ? r.getTrainingPhrases() : List.of(),
                                        resp,
                                        r.getResponseInStock(),
                                        r.getResponseOutOfStock(),
                                        r.getResponseNotFound()
                                ));
                            }
                        });
            } catch (Exception ignored) {
            }
        }
        if (synonymRepo != null) {
            try {
                var synEntities = synonymRepo.findByTenantIdOrderByConceptAsc(tenantId);
                if (synEntities.isEmpty() && !"smak".equalsIgnoreCase(tenantId)) {
                    synEntities = synonymRepo.findByTenantIdOrderByConceptAsc("smak");
                }
                synEntities.forEach(s -> {
                    if (s.getWords() != null && !s.getWords().isEmpty()) {
                        result.add(new RuleContext(
                                s.getConcept(),
                                "Sinónimos y Términos Equivalentes",
                                s.getWords(),
                                "Términos o sinónimos usados por clientes: " + String.join(", ", s.getWords()),
                                null, null, null
                        ));
                    }
                });
            } catch (Exception ignored) {
            }
        }
        // Inyectar las plantillas oficiales del Flujo de Compra (checkout_prompts) como referencia para GPT
        if (checkoutPromptService != null) {
            try {
                for (CheckoutPromptService.CheckoutPromptView p : checkoutPromptService.listForTenant(tenantId)) {
                    result.add(new RuleContext(
                            "Flujo [" + p.stepKey() + "]: " + p.label(),
                            "Flujo de Compra (Referencia Oficial)",
                            List.of(p.stepKey()),
                            p.promptText(),
                            null, null, null
                    ));
                }
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private boolean isPureGreeting(String normText) {
        if (normText == null || normText.isBlank()) return false;
        return Set.of("hola", "buenas", "buenos dias", "buenas tardes", "buenas noches",
                "hola buenas", "hola buenos dias", "hola buenas tardes", "hola buenas noches",
                "buen dia", "que tal", "saludos").contains(normText);
    }

    private List<CampaignContext> loadActiveCampaigns(String tenantId) {
        if (campaignRepo == null) {
            return Collections.emptyList();
        }
        try {
            var campEntities = campaignRepo.findByTenantIdOrderByCreatedAtAsc(tenantId);
            if (campEntities.isEmpty() && !"smak".equalsIgnoreCase(tenantId)) {
                campEntities = campaignRepo.findByTenantIdOrderByCreatedAtAsc("smak");
            }
            return campEntities.stream()
                    .map(c -> new CampaignContext(c.getPlatform(), c.getUrl(), c.getHeadline(), c.getSku()))
                    .toList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /**
     * Consulta en PostgreSQL únicamente las órdenes pertenecientes al cliente actual
     * o al código exacto de pedido/guía solicitado en el mensaje.
     */
    private List<Order> loadRelevantOrdersForCustomer(
            String tenantId,
            ChatSession session,
            IncomingMessage msg,
            String rawText
    ) {
        Map<String, Order> uniqueByNumber = new LinkedHashMap<>();
        try {
            // 1. Código explícito de orden o guía mencionado en el mensaje
            if (rawText != null && !rawText.isBlank()) {
                Matcher m = ORDER_OR_TRACKING_CODE.matcher(rawText);
                while (m.find()) {
                    String code = m.group(1);
                    orderRepo.findByNumberOrTracking(tenantId, code)
                            .ifPresent(o -> uniqueByNumber.put(o.orderNumber(), o));
                }
            }

            // 2. Última orden generada en esta sesión
            if (session.getLastOrderNumber() != null && !session.getLastOrderNumber().isBlank()) {
                orderRepo.findByNumberOrTracking(tenantId, session.getLastOrderNumber())
                        .ifPresent(o -> uniqueByNumber.put(o.orderNumber(), o));
            }

            // 3. Órdenes del mismo cliente (por source_session_id o últimos 8 dígitos del teléfono WA)
            String waPhone = (msg.channel() == Channel.WHATSAPP) ? msg.customerId() : "";
            List<Order> owned = orderRepo.findRecentForCustomer(tenantId, msg.customerId(), waPhone);
            if (owned != null) {
                for (Order o : owned) {
                    uniqueByNumber.putIfAbsent(o.orderNumber(), o);
                    if (uniqueByNumber.size() >= 5) break;
                }
            }
        } catch (Exception ignored) {
        }
        return new ArrayList<>(uniqueByNumber.values());
    }

    private BotReply buildWelcomeReply(Tenant tenant, List<Product> catalog, boolean isReset) {
        // Priorizar sillas, escritorios y muebles variados de BD en lugar de un único tipo
        List<Product> inStock = catalog.stream().filter(Product::inStock).toList();
        List<Product> featured = new ArrayList<>();
        inStock.stream().filter(p -> p.name().toLowerCase(Locale.ROOT).contains("silla") && !p.name().toLowerCase(Locale.ROOT).contains("ruedas")).limit(2).forEach(featured::add);
        inStock.stream().filter(p -> p.name().toLowerCase(Locale.ROOT).contains("escritorio") || p.name().toLowerCase(Locale.ROOT).contains("mesa")).limit(1).forEach(featured::add);
        for (Product p : inStock) {
            if (featured.size() >= 4) break;
            if (featured.stream().noneMatch(f -> f.sku().equals(p.sku()))) {
                featured.add(p);
            }
        }

        StringBuilder catalogSummary = new StringBuilder();
        for (Product p : featured) {
            catalogSummary.append("- ").append(p.name()).append(" — ")
                    .append(Money.lempiras(p.salePrice())).append("\n");
        }

        String header = isReset
                ? "Conversación reiniciada. Bienvenido nuevamente a " + tenant.name() + ". Con mucho gusto te atiendo.\n\n"
                : "Hola, bienvenido a " + tenant.name() + ". Con mucho gusto te atiendo.\n\n";

        String text = header
                + "Te comparto algunos de nuestros modelos destacados:\n"
                + (catalogSummary.length() > 0 ? catalogSummary.toString() : "- Sillas ergonómicas, gamers y muebles para el hogar.\n")
                + "\nTodos cuentan con envío gratis en Honduras vía Cargo Expreso y pago contra entrega.\n\n"
                + "¿Qué modelo buscas o te gustaría cotizar?";
        return BotReply.text(HondurasDeliveryPolicy.sanitizeCustomerReply(text)).build(CheckoutStep.IDLE);
    }

    private String generateOrderNumber(Tenant tenant) {
        String prefix = tenant.effectiveOrderPrefix();
        long nextNum = 1001 + orderRepo.countByTenant(tenant.id());
        String candidate = String.format("%s-%04d", prefix, nextNum);
        while (orderRepo.existsByOrderNumber(candidate)) {
            nextNum++;
            candidate = String.format("%s-%04d", prefix, nextNum);
        }
        return candidate;
    }

    private static final Pattern PLUS_CODE_PATTERN = Pattern.compile("\\b[A-Z0-9]{4}\\+[A-Z0-9]{2,4}\\b");

    private boolean looksLikeAddressText(String rawText) {
        if (rawText == null || rawText.isBlank()) return false;
        if (PLUS_CODE_PATTERN.matcher(rawText).find()) return true;
        String norm = " " + normalizeCommand(rawText) + " ";
        return containsAny(norm, " calle ", " ave ", " avenida ", " colonia ", " col ", " barrio ", " residencial ",
                " edificio ", " bloque ", " boulevard ", " blvd ", " pasaje ", " cuadra ", " codigo postal ",
                " puerto cortes ", " san pedro sula ", " tegucigalpa ", " la ceiba ", " choloma ", " comayagua ");
    }

    private static final Pattern NON_QTY_UNIT_AFTER_NUMBER = Pattern.compile(
            "(?i)\\b(\\d{1,3})\\s*(calle|ave\\.?|avenida|piso|nivel|bloque|casa|cuadra|km|cm|mm|kg|lbs?|pulgadas?|d[ií]as?|semanas?|horas?|minutos?|segundos?|meses?|a[nñ]os?|grados?|°)\\b"
    );

    private static final Pattern EXPLICIT_ONE_WORD_PATTERN = Pattern.compile(
            "(?:^\\s*(?:uno|una|un)\\s*$|\\buno\\b|\\b(?:quiero|dame|necesito|manda|mandame|ponme|llevo|solo|solamente)\\s+un[ao]?\\b(?!\\s+(?:pregunta|duda|consulta|ia|bot|robot|foto|imagen|info|rebaja|descuento|entrega|respuesta|favor))|\\bun[ao]?\\s+(?:unidad|pieza|silla|mesa|escritorio|hamaca|mueble|set|combo|solo|sola)\\b)"
    );

    private static final Pattern WORD_DOS = Pattern.compile("\\bdos\\b");
    private static final Pattern WORD_TRES = Pattern.compile("\\btres\\b");
    private static final Pattern WORD_CUATRO = Pattern.compile("\\bcuatro\\b");
    private static final Pattern WORD_CINCO = Pattern.compile("\\bcinco\\b");
    private static final Pattern WORD_SEIS = Pattern.compile("\\bseis\\b");
    private static final Pattern WORD_SIETE = Pattern.compile("\\bsiete\\b");
    private static final Pattern WORD_OCHO = Pattern.compile("\\bocho\\b");

    private boolean hasExplicitQuantityInMessage(String rawText) {
        if (rawText == null || rawText.isBlank()) return false;
        if (looksLikeAddressText(rawText)) return false;
        String cleaned = NON_QTY_UNIT_AFTER_NUMBER.matcher(rawText).replaceAll(" ");
        cleaned = cleaned.replaceAll("(?i)\\b(quiero|kiero|dame|necesito|ponme|llevo|serian)(\\d{1,2})\\b", "$1 $2");
        if (STANDALONE_QTY_DIGITS.matcher(cleaned).find()) return true;
        String norm = normalizeCommand(cleaned);
        return WORD_DOS.matcher(norm).find()
                || WORD_TRES.matcher(norm).find()
                || WORD_CUATRO.matcher(norm).find()
                || WORD_CINCO.matcher(norm).find()
                || WORD_SEIS.matcher(norm).find()
                || WORD_SIETE.matcher(norm).find()
                || WORD_OCHO.matcher(norm).find()
                || EXPLICIT_ONE_WORD_PATTERN.matcher(norm).find();
    }

    private Integer parseQuantityFromText(String rawText) {
        if (rawText == null || rawText.isBlank()) return null;
        if (looksLikeAddressText(rawText)) return null;
        String cleaned = NON_QTY_UNIT_AFTER_NUMBER.matcher(rawText).replaceAll(" ");
        cleaned = cleaned.replaceAll("(?i)\\b(quiero|kiero|dame|necesito|ponme|llevo|serian)(\\d{1,2})\\b", "$1 $2");
        Matcher m = STANDALONE_QTY_DIGITS.matcher(cleaned);
        if (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                if (v > 0 && v <= 100) return v;
            } catch (NumberFormatException ignored) {
            }
        }
        String norm = normalizeCommand(cleaned);
        if (EXPLICIT_ONE_WORD_PATTERN.matcher(norm).find()) return 1;
        if (WORD_DOS.matcher(norm).find()) return 2;
        if (WORD_TRES.matcher(norm).find()) return 3;
        if (WORD_CUATRO.matcher(norm).find()) return 4;
        if (WORD_CINCO.matcher(norm).find()) return 5;
        if (WORD_SEIS.matcher(norm).find()) return 6;
        if (WORD_SIETE.matcher(norm).find()) return 7;
        if (WORD_OCHO.matcher(norm).find()) return 8;
        return null;
    }

    private boolean isCheckoutQuestion(String raw, String norm, CheckoutStep prevStep, GeoLocation location) {
        if (raw != null && (raw.contains("?") || raw.contains("¿"))) return true;
        // Si ya cumplió el dato esperado para el paso actual (ej. envió dirección completa + mencionó sábado),
        // permitir guardar el dato en lugar de bloquear el paso como pregunta pura.
        if (prevStep == CheckoutStep.ADDRESS && HondurasOrderValidator.isValidHondurasAddress(raw, location)) {
            return false;
        }
        if (prevStep == CheckoutStep.PHONE && HondurasOrderValidator.isValidHondurasPhone(raw)) {
            return false;
        }
        if (HondurasDeliveryPolicy.mentionsWarrantyOrDamage(norm) || HondurasDeliveryPolicy.mentionsAssemblyOrManual(norm)) {
            return true;
        }
        if (HondurasOrderValidator.containsQuestionKeyword(norm)) {
            return true;
        }
        return containsAny(norm, "precio", "cuesta", "cuestan", "vale", "valen", "cuanto", "cuantos", "cuantas",
                "a como", "en cuanto", "salen", "saldria", "saldrian", "seria por", "serian por", "total por",
                "cotizar", "cotizacion", "color", "colores", "medida", "medidas", "dimensiones", "tamano",
                "mide", "peso", "soporta", "material", "calidad", "foto", "fotos", "imagen", "imagenes",
                "real", "reales", "video", "videos", "videito", "clip", "garantia", "envio", "horario", "horarios",
                "roatan", "utila", "guanaja", "isla", "islas", "transferencia", "tarjeta", "otro modelo", "otros modelos", "catalogo",
                "sabado", "sabados", "fecha", "cuando llega", "cuanto tarda", "armado", "instructivo", "manual",
                "descuento", "rebaja", "mejor precio", "mejoras precio", "mejora precio", "rebajas", "descuentos", "lo menos", "ultimo precio",
                "mayoreo", "por mayor", "disponible", "disponibles", "stock", "existencia", "tienen", "tienes",
                "como funciona", "como pago", "como es", "donde estan", "ubicacion", "tienda", "sucursal",
                "forza", "forsa", "dhl", "fedex", "servientrega", "paqueteria",
                "entregas con", "entregas por", "envias con", "envias por", "envios con", "envios por",
                "trabajan con", "manejan", "realizan envios", "hacen envios",
                "pregunte", "te pregunte", "ya te dije", "no me contestaste", "no respondiste",
                "eres ia", "eres una ia", "eres bot", "eres un bot", "eres robot", "eres humano", "eres persona",
                "inteligencia artificial");
    }

    private boolean isMultiUnitPriceQuery(String norm, String raw) {
        if (norm == null || norm.isBlank() || !hasExplicitQuantityInMessage(raw)) {
            return false;
        }
        return containsAny(norm,
                "cuanto por", "cuanto seria por", "cuanto serian por", "cuanto salen", "cuanto valen",
                "cuanto cuestan", "precio por", "precio de", "a como salen", "a como me salen",
                "en cuanto salen", "en cuanto me salen", "en cuanto quedan", "cuanto me salen",
                "total por", "cuanto es por", "cuanto son");
    }

    private static final Pattern REAL_PHOTO_PATTERN = Pattern.compile(
            "(?:\\b(?:foto|fotos|imagen|imagenes|imajenes|imajen|fotografia|fotografias|pic|pics)\\b[^\\n]{0,35}\\b(?:real|reales|realidad|fisic[ao]s?|bodega|persona|verdad|estudio|caser[ao]s?|tienda|almacen|original(?:es)?|filtro|tal\\s+cual)\\b)"
                    + "|(?:\\b(?:real|reales|fisic[ao]s?)\\b[^\\n]{0,20}\\b(?:foto|fotos|imagen|imagenes|imajenes|imajen|fotografia|fotografias)\\b)"
    );

    private boolean isPhotoQuery(String norm) {
        if (norm == null || norm.isBlank()) return false;
        return containsAny(norm,
                "foto", "fotos", "imagen", "imagenes", "imajenes", "imajen",
                "galeria", "verlo", "verla", "verlas", "verlos",
                "muestralas", "mandalas", "mandamelas", "envialas", "enviamelas",
                "fotografia", "fotografias");
    }

    private boolean isRealPhotosQuery(String norm) {
        if (norm == null || norm.isBlank()) return false;
        if (REAL_PHOTO_PATTERN.matcher(norm).find()) {
            return true;
        }
        return containsAny(norm,
                "fotos reales", "foto real", "imagenes reales", "imagen real",
                "imajenes reales", "imajen real",
                "fotos fisicas", "foto fisica", "en fisico", "en persona",
                "como se ve real", "como luce real", "fotos de bodega",
                "fotos del producto real", "foto de producto real", "imagen de producto real",
                "fotografias reales", "fotografia real", "fotos verdaderas", "fotos sin editar");
    }

    private boolean isMediaFollowUpAck(String norm) {
        if (norm == null || norm.isBlank()) return false;
        return containsAny(norm,
                "verlas", "verlos", "verlo", "verla", "quiero ver", "puedo ver",
                "muestrame", "muestralas", "muestramelas", "muestramelo", "muestralo",
                "mandame", "mandalas", "mandamelas", "mandalo", "mandamelo",
                "envia", "envialas", "enviamelas", "envialo", "enviamelo",
                "pasame", "pasalas", "pasamelas", "pasalo", "pasamelo")
                || norm.equals("si") || norm.equals("claro") || norm.equals("dale")
                || norm.equals("por favor") || norm.equals("porfa") || norm.equals("ok") || norm.equals("va");
    }

    private String findLastAssistantNormalizedTurn(ChatSession session) {
        if (session == null || session.getHistory() == null || session.getHistory().isEmpty()) {
            return "";
        }
        List<ConversationTurn> history = session.getHistory();
        for (int i = history.size() - 1; i >= 0; i--) {
            ConversationTurn turn = history.get(i);
            if (turn != null && "assistant".equalsIgnoreCase(turn.role()) && turn.content() != null) {
                return normalizeCommand(turn.content());
            }
        }
        return "";
    }

    private String findLastUserNormalizedTurn(ChatSession session) {
        if (session == null || session.getHistory() == null || session.getHistory().isEmpty()) {
            return "";
        }
        List<ConversationTurn> history = session.getHistory();
        for (int i = history.size() - 1; i >= 0; i--) {
            ConversationTurn turn = history.get(i);
            if (turn != null && "user".equalsIgnoreCase(turn.role()) && turn.content() != null) {
                return normalizeCommand(turn.content());
            }
        }
        return "";
    }

    private boolean isModelSelectionFollowUp(String norm, List<Product> catalog) {
        if (norm == null || norm.isBlank()) return false;
        if (containsAny(norm, "no", "ninguna", "ninguno", "cancelar", "ya no")) return false;
        if (hasExplicitPurchaseVerb(norm, norm)) return false;
        if (HondurasOrderValidator.isValidHondurasPhone(norm)
                || HondurasOrderValidator.isValidHondurasAddress(norm, null)) {
            return false;
        }
        if (matchDistinctiveProductFromCatalog(norm, catalog).isPresent()) {
            return true;
        }
        return norm.length() <= 45 && containsAny(norm,
                "de la ", "del ", "la ", "el ", "esa", "ese", "esta", "este",
                "primera", "segunda", "tercera", "gris", "cafe", "negra", "negro", "plateado",
                "miles", "wynn", "gamer", "ezri", "nobby", "tolix", "nido", "diablo");
    }

    private boolean isRealPhotosFollowUp(String norm, ChatSession session, List<Product> catalog) {
        if (norm == null || norm.isBlank()) return false;
        String lastBotNorm = findLastAssistantNormalizedTurn(session);
        String lastUserNorm = findLastUserNormalizedTurn(session);
        boolean botAskedOrMentionedPhotos = containsAny(lastBotNorm, "foto", "fotos", "imagen", "imagenes", "real");
        boolean lastBotOfferedRealPhotos = containsAny(lastBotNorm, "fotos reales", "foto real", "imagenes reales", "imagen real", "en fisico")
                && !containsAny(lastBotNorm, "no contamos con fotos reales", "no tenemos fotos reales", "no hay fotos reales");
        boolean prevUserAskedRealAndBotAskedWhich = isRealPhotosQuery(lastUserNorm)
                && containsAny(lastBotNorm, "cual", "que modelo", "que mueble", "que producto", "gustaria ver", "quieres ver");

        boolean insistsOnReal = (botAskedOrMentionedPhotos || (session != null && session.getSelectedSku() != null))
                && (containsAny(norm, "pero real", "pero reales", "las reales", "los reales", "en real", "de verdad")
                        || norm.equals("real") || norm.equals("reales"));
        if (insistsOnReal) {
            return true;
        }
        boolean realContextActive = lastBotOfferedRealPhotos || prevUserAskedRealAndBotAskedWhich;
        return realContextActive && (isMediaFollowUpAck(norm) || isModelSelectionFollowUp(norm, catalog));
    }

    private boolean isRealVideoFollowUp(String norm, ChatSession session, List<Product> catalog) {
        if (norm == null || norm.isBlank()) return false;
        String lastBotNorm = findLastAssistantNormalizedTurn(session);
        String lastUserNorm = findLastUserNormalizedTurn(session);
        boolean lastBotOfferedVideo = lastBotNorm.contains("video")
                && !containsAny(lastBotNorm, "no contamos con video", "no tenemos video", "no hay video");
        boolean prevUserAskedVideoAndBotAskedWhich = isVideoQuery(lastUserNorm)
                && containsAny(lastBotNorm, "cual", "que modelo", "que mueble", "que producto", "gustaria ver", "quieres ver");
        return (lastBotOfferedVideo || prevUserAskedVideoAndBotAskedWhich)
                && (isMediaFollowUpAck(norm) || isModelSelectionFollowUp(norm, catalog));
    }

    private static final Set<String> GENERIC_CATALOG_WORDS = Set.of(
            "silla", "sillas", "sillon", "mesa", "mesas", "banco", "bancos", "taburete",
            "smak", "mueble", "muebles", "estilo", "apoya", "pies", "respaldo", "estructura",
            "color", "negro", "negra", "blanco", "blanca", "gris", "cafe", "plateado",
            "madera", "hierro", "acero", "inoxidable", "mate", "plegable", "ajustable",
            "giratoria", "reclinable", "premium", "ergonomica", "ejecutiva", "office",
            "altura", "capacidad", "resistente", "confort", "acabado", "simil", "marmol"
    );

    private Optional<Product> matchDistinctiveProductFromCatalog(String customerNorm, List<Product> catalog) {
        if (customerNorm == null || customerNorm.isBlank() || catalog == null || catalog.isEmpty()) {
            return Optional.empty();
        }
        String padded = " " + customerNorm + " ";
        Product best = null;
        int bestScore = 0;
        for (Product p : catalog) {
            if (!p.active()) continue;
            int score = 0;
            boolean hasDistinctiveHit = false;
            String pSku = normalizeCommand(p.sku());
            String pName = normalizeCommand(p.name());
            String pColors = normalizeCommand(p.colors());
            if (!pSku.isBlank() && padded.contains(" " + pSku + " ")) {
                score += 120;
                hasDistinctiveHit = true;
            }
            for (String token : pName.split("\\s+")) {
                if (token.length() < 4) continue;
                if (padded.contains(" " + token + " ")) {
                    if (!GENERIC_CATALOG_WORDS.contains(token)) {
                        score += 40;
                        hasDistinctiveHit = true;
                    } else {
                        score += 8;
                    }
                }
            }
            if (!pColors.isBlank()) {
                for (String cTok : List.of("gris", "cafe", "plateado", "rosa", "blanco")) {
                    if (padded.contains(" " + cTok + " ") && (pName.contains(cTok) || pColors.contains(cTok))) {
                        score += 25;
                    }
                }
            }
            if (!hasDistinctiveHit) {
                continue;
            }
            if (score > bestScore || (score == bestScore && best != null && p.name().length() < best.name().length())) {
                bestScore = score;
                best = p;
            }
        }
        return bestScore >= 40 ? Optional.of(best) : Optional.empty();
    }

    private String extractCustomerMessagePart(String rawText) {
        if (rawText == null) return "";
        int idx = rawText.indexOf("Mensaje del cliente:");
        if (idx >= 0) {
            return rawText.substring(idx + "Mensaje del cliente:".length()).trim();
        }
        return rawText.trim();
    }

    private boolean hasCapturedAnyPersonalCheckoutData(CheckoutDraft draft) {
        if (draft == null) return false;
        return HondurasOrderValidator.isValidFullName(draft.name)
                || (draft.address != null && !draft.address.isBlank())
                || (draft.phone != null && !draft.phone.isBlank())
                || (draft.rtn != null && !draft.rtn.isBlank());
    }

    private boolean hasExplicitPurchaseVerb(String rawText, String normText) {
        String custRaw = extractCustomerMessagePart(rawText);
        String custNorm = normalizeCommand(custRaw);
        if (custNorm.isBlank()) {
            return rawText != null && (rawText.startsWith("Quiero el producto con SKU ") || rawText.startsWith("Quiero comprar "));
        }
        if (containsAny(custNorm,
                "quiero comprar", "kiero comprar", "quiero pedir", "quiero ordenar", "quiero apartar",
                "apartame", "apartar", "ordenar", "hacer pedido", "hacer el pedido",
                "lo quiero", "la quiero", "los quiero", "las quiero",
                "me lo llevo", "me la llevo", "me llevo",
                "comprarla", "comprarlo", "pedirla", "pedirlo",
                "mandame una", "mandame 1", "dame una", "dame 1")) {
            return true;
        }
        return containsAny(custNorm, "quiero", "kiero", "dame", "mandame", "necesito", "ponme", "llevo")
                && !containsAny(custNorm,
                        "quiero ver", "quiero saber", "quiero preguntar", "quiero consultar",
                        "quiero fotos", "quiero foto", "quiero video", "quiero informacion",
                        "quiero info", "quiero opciones", "no quiero", "ya no quiero");
    }

    private boolean isCatalogOrMediaExplorationWithoutPurchase(
            String rawText,
            String normText,
            ChatSession session,
            List<Product> catalog) {
        String custRaw = extractCustomerMessagePart(rawText);
        String custNorm = normalizeCommand(custRaw);
        if (custNorm.isBlank()) return false;
        if (hasExplicitPurchaseVerb(rawText, normText)) return false;
        if (HondurasOrderValidator.isValidFullName(custRaw)) return false;
        if (hasExplicitQuantityInMessage(custRaw) && !isWholesaleInquiryOnly(custRaw, custNorm)) return false;

        if (isPhotoQuery(custNorm)
                || isRealPhotosQuery(custNorm)
                || isVideoQuery(custNorm)
                || isRealPhotosFollowUp(custNorm, session, catalog)
                || isRealVideoFollowUp(custNorm, session, catalog)
                || isMultiProductPhotosQuery(custNorm, session)) {
            return true;
        }

        if (containsAny(custNorm,
                "otra opcion", "otras opciones", "otro modelo", "otros modelos",
                "otras sillas", "otra silla", "otras mesas", "otra mesa",
                "que sillas", "que modelos", "que opciones", "mas opciones", "mas modelos",
                "catalogo", "ver opciones", "que otros", "que otras", "alguna otra", "algun otro",
                "tienes otras", "tienes otros", "tienen otras", "tienen otros",
                "que colores", "otros colores", "otro color", "mas colores")) {
            return true;
        }

        String lastBotNorm = findLastAssistantNormalizedTurn(session);
        boolean botAskedModelChoice = containsAny(lastBotNorm,
                "cual te", "cual modelo", "de cual", "que modelo", "cual prefieres", "cual silla", "te comparto");
        return botAskedModelChoice && isModelSelectionFollowUp(custNorm, catalog);
    }

    private String stripPrematureAskNamePrompt(String text) {
        if (text == null || text.isBlank()) return text;
        String cleaned = text
                .replaceAll("(?im)\\n*\\s*Para\\s+(?:apartar|registrar|continuar\\s+con)\\s+[^?\\n]*nombre\\s+completo[^?\\n]*\\?\\s*$", "")
                .replaceAll("(?im)\\n*\\s*¿?(?:Me\\s+compartes|Podr[ií]as\\s+indicarme|Ind[ií]came|Comp[aá]rteme|Cu[aá]l\\s+es)\\s+tu\\s+nombre\\s+completo[^?\\n]*\\?\\s*$", "")
                .trim();
        return cleaned.isBlank() ? text : cleaned;
    }

    private boolean isWholesaleInquiryOnly(String rawText, String normText) {
        if (rawText == null || normText == null) return false;
        String custRaw = extractCustomerMessagePart(rawText);
        String custNorm = normalizeCommand(custRaw);
        if (custNorm.isBlank()) return false;
        boolean asksToConnectOrFirmOrder = containsAny(custNorm,
                "comunicame", "conectame", "pasame con", "contactame", "hablar con",
                "quiero comprar", "kiero comprar", "quiero pedir", "quiero ordenar", "apartame",
                "hacer el pedido", "confirmar 5", "si quiero", "si dame");
        if (asksToConnectOrFirmOrder && !custRaw.contains("?") && !custRaw.contains("¿")
                && !containsAny(custNorm, "cuanto", "precio", "tienes", "tienen", "hay")) {
            return false;
        }
        boolean isQuestionOrAvailabilityOrPrice = custRaw.contains("?") || custRaw.contains("¿")
                || containsAny(custNorm,
                        "tienes", "tienen", "hay", "tendras", "tendran", "cuentas con", "cuentan con",
                        "cuanto", "precio", "a como", "en cuanto", "cotizar", "cotizacion", "disponible", "stock");
        boolean hasFirmOrderVerb = containsAny(custNorm,
                "quiero", "kiero", "dame", "mandame", "necesito", "llevo", "apartame", "ponme", "comunicame", "conectame");
        return isQuestionOrAvailabilityOrPrice && !hasFirmOrderVerb;
    }

    private String buildWholesaleInquiryReply(
            Product product,
            int inquiredQty,
            int handoverLimit,
            Tenant tenant,
            boolean resumeNameForSingleOrder) {
        String prodName = product != null ? product.name() : "este modelo";
        boolean isSet = HondurasDeliveryPolicy.isSetProduct(product);
        String unitWord = isSet ? (inquiredQty == 1 ? "set" : "sets") : (inquiredQty == 1 ? "unidad" : "unidades");
        String unitPrice = product != null && product.salePrice() != null ? Money.lempiras(product.salePrice()) : "";
        String phoneDisplay = (humanHandoffNotifier != null && tenant != null)
                ? humanHandoffNotifier.resolveDirectSalesPhone(tenant.id(), tenant)
                : "";
        if (phoneDisplay.isBlank()) {
            phoneDisplay = (tenant != null && tenant.phoneContact() != null && !tenant.phoneContact().isBlank())
                    ? tenant.phoneContact().trim()
                    : "+504 3306-2631";
        }
        String phoneDigits = phoneDisplay.replaceAll("\\D", "");
        String waLink = phoneDigits.isEmpty() ? "" : "https://wa.me/" + phoneDigits;
        String limitText = isSet ? "2 sets o más" : handoverLimit + " unidades o más";
        String maxDirectText = isSet ? "1 set" : "de 1 a " + (handoverLimit - 1) + " unidades";

        StringBuilder sb = new StringBuilder();
        sb.append("Sí, contamos con stock disponible para ").append(inquiredQty).append(" ").append(unitWord)
                .append(" de ").append(prodName).append(". ");
        if (!unitPrice.isEmpty()) {
            sb.append("El precio unitario de catálogo es ").append(unitPrice)
                    .append(" (con envío gratis en Honduras por Cargo Expreso y pago contra entrega). ");
        }
        sb.append("Para pedidos de ").append(limitText)
                .append(" te atiende directamente nuestro especialista de mayoreo");
        if (!waLink.isEmpty()) {
            sb.append(" en ").append(waLink).append(" (").append(phoneDisplay).append(")");
        }
        sb.append(".\n\n");
        sb.append("Si deseas pedir las ").append(inquiredQty).append(" ").append(unitWord)
                .append(", escríbeme \"Quiero ").append(inquiredQty).append("\" para comunicarte con mayoreo; ");
        if (resumeNameForSingleOrder) {
            sb.append("o si prefieres ordenar ").append(maxDirectText)
                    .append(" aquí mismo, compárteme tu nombre completo (nombre y apellido) para continuar.");
        } else {
            sb.append("o si prefieres ordenar ").append(maxDirectText)
                    .append(" por este chat, indícame cuántas deseas apartar.");
        }
        return sb.toString();
    }

    private String stripUnsolicitedRealMediaOffer(String text) {
        String cleaned = text
                .replaceAll("(?i)\\s*¿[^¿?\\n]*(?:fotos?\\s+reales?|im[aá]genes?\\s+reales?|video\\s+real|video\\s+del\\s+producto)[^¿?\\n]*\\?", "")
                .replaceAll("(?i)\\s*Si\\s+(?:deseas|quieres)\\s+ver\\s+(?:la\\s+|una\\s+)?fotos?\\s+reales?[^.?!\\n]*[.?!]?", "")
                .replaceAll("[ \\t]{2,}", " ")
                .trim();
        return cleaned.isBlank() ? text : cleaned;
    }

    private boolean isMultiProductRealPhotosRequest(String normText, String rawText, List<Product> catalog) {
        if (normText == null || normText.isBlank()) return false;
        String custNorm = normalizeCommand(extractCustomerMessagePart(rawText));
        if (matchDistinctiveProductFromCatalog(custNorm, catalog).isPresent()) {
            return false;
        }
        return containsAny(custNorm,
                "sillas", "mesas", "grifos", "bancos", "escritorios", "estanterias",
                "todas", "todos", "de alguna", "de algun", "de cuales", "de esas", "de esos", "otros modelos", "otras opciones");
    }

    private List<Product> findInStockProductsWithRealImagesForFamily(
            String tenantId,
            String normText,
            List<Product> catalog,
            Product selectedProduct,
            ChatSession session) {
        if (catalog == null || catalog.isEmpty()) return List.of();
        String targetFamily = detectFamilyFromText(normText);
        if (targetFamily == null) {
            targetFamily = detectFamilyFromText(findLastAssistantNormalizedTurn(session));
        }

        List<Product> result = new ArrayList<>();
        for (Product cached : catalog) {
            if (!cached.active()) continue;
            Product p = resolveFreshProductFromDb(tenantId, cached.sku(), cached);
            if (p == null || !p.active() || !p.inStock() || !p.hasRealImages()) continue;
            String nameNorm = normalizeCommand(p.name());
            String hay = normalizeCommand(p.name() + " " + p.category() + " " + String.join(" ", p.keywords()));
            if (targetFamily != null) {
                if ("silla".equals(targetFamily)) {
                    if (nameNorm.contains("ruedas") && !normText.contains("rueda")) continue;
                    if (nameNorm.contains("sillon") && !nameNorm.contains("ejecutiv") && !normText.contains("sillon")) continue;
                    if ((nameNorm.contains("banco") || nameNorm.contains("taburete")) && !normText.contains("banco")) continue;
                    if (!nameNorm.contains("silla") && !nameNorm.contains("ejecutiv")) continue;
                } else if (!hay.contains(targetFamily)) {
                    continue;
                }
                result.add(p);
            } else {
                result.add(p);
            }
        }
        return result;
    }

    private boolean containsPhotoSendPhrase(String replyText) {
        if (replyText == null || replyText.isBlank()) return false;
        String lower = replyText.toLowerCase();
        return lower.contains("aqui tienes la foto")
                || lower.contains("aquí tienes la foto")
                || lower.contains("te comparto la foto")
                || lower.contains("aqui estan las fotos")
                || lower.contains("aquí están las fotos")
                || lower.contains("aqui te muestro la foto")
                || lower.contains("aquí te muestro la foto");
    }

    private boolean isVideoQuery(String norm) {
        if (norm == null || norm.isBlank()) return false;
        return containsAny(norm,
                "video", "videos", "videito", "clip", "grabacion", "grabaciones", "reel", "reels");
    }

    private boolean isMorePhotosQuery(String norm) {
        if (norm == null || norm.isBlank()) return false;
        return norm.contains("mas foto") || norm.contains("más foto")
                || norm.contains("mas fotos") || norm.contains("más fotos")
                || norm.contains("otras fotos") || norm.contains("otra foto")
                || norm.contains("galeria") || norm.contains("galería")
                || norm.contains("ver fotos") || norm.contains("todas las fotos")
                || norm.contains("mas imagenes") || norm.contains("más imagenes")
                || norm.contains("mande fotos") || norm.contains("manda fotos")
                || norm.contains("mandame fotos") || norm.contains("enviar fotos");
    }

    private Optional<Product> matchProductFromCatalog(String norm, List<Product> catalog) {
        if (norm == null || norm.isBlank() || catalog == null || catalog.isEmpty()) {
            return Optional.empty();
        }
        Product best = null;
        int bestScore = 0;
        for (Product p : catalog) {
            int score = 0;
            String pSku = normalizeCommand(p.sku());
            String pName = normalizeCommand(p.name());
            if (!pSku.isBlank() && norm.contains(pSku)) {
                score += 100;
            }
            for (String token : pName.split("\\s+")) {
                if (token.length() >= 4 && norm.contains(token)) {
                    score += 15;
                }
            }
            if (p.keywords() != null) {
                for (String kw : p.keywords()) {
                    String nkw = normalizeCommand(kw);
                    if (!nkw.isBlank() && norm.contains(nkw)) {
                        score += 25;
                    }
                }
            }
            if ((norm.contains("set ") || norm.contains("sets ") || norm.contains(" set")) && (pSku.contains("set") || pName.startsWith("set ") || pName.contains(" set "))) {
                score += 35;
            }
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return bestScore >= 15 ? Optional.of(best) : Optional.empty();
    }

    private String normalizeCommand(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String noAccents = Normalizer.normalize(raw.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return noAccents.replaceAll("[^a-z0-9\\s]", " ").replaceAll("\\s+", " ").trim();
    }

    private static boolean containsAny(String text, String... terms) {
        for (String t : terms) {
            if (text.contains(t)) return true;
        }
        return false;
    }

    private static boolean isAffirmative(String norm) {
        if (norm == null) return false;
        return containsAny(norm, "si", "dale", "listo", "claro", "correcto", "de acuerdo", "proceder", "ok", "okay", "confirmo", "confirmar");
    }
}
