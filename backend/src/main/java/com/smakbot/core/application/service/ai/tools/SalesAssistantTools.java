package com.smakbot.core.application.service.ai.tools;

import com.smakbot.core.application.engine.HondurasDeliveryPolicy;
import com.smakbot.core.application.engine.Money;
import com.smakbot.core.application.engine.TenantStrategyResolver;
import com.smakbot.core.application.service.TurnProgressPublisher;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.OrderStatus;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.OrderRepositoryPort;
import com.smakbot.core.domain.ports.out.TenantCommercialPolicyPort;
import com.smakbot.core.domain.ports.out.TenantRepositoryPort;
import org.springframework.beans.factory.annotation.Autowired;
import com.smakbot.core.infrastructure.persistence.entity.BotRuleEntity;
import com.smakbot.core.infrastructure.persistence.entity.ProductEntity;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataBotRuleRepository;
import com.smakbot.core.infrastructure.persistence.repository.SpringDataProductRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Herramientas de solo lectura (OpenAI Function / Tool Calling) con aislamiento multi-tenant estricto.
 * Todas las consultas se ejecutan bajo demanda directamente contra PostgreSQL (sin prompt stuffing ni caché obsoleta).
 */
@Component
public class SalesAssistantTools {

    private static final int MAX_CATALOG_RESULTS = 8;
    private static final int MAX_POLICY_RULES = 4;
    private static final int MAX_TRACKED_ORDERS = 5;

    private static final Map<String, List<String>> TOPIC_SYNONYMS = Map.ofEntries(
            Map.entry("envios", List.of("envio", "envios", "entrega", "entregas", "cargo expreso", "caex", "forza", "paqueteria", "domicilio", "agencia", "dias habiles", "sabado", "cobertura", "tiempo")),
            Map.entry("pagos", List.of("pago", "pagos", "contra entrega", "efectivo", "transferencia", "banco", "bancos", "bac", "banpais", "atlantida", "ficohsa", "cuenta", "cuentas", "deposito", "tarjeta")),
            Map.entry("garantia", List.of("garantia", "garantias", "danado", "roto", "rota", "faltante", "armado", "armar", "instructivo", "manual", "moises", "reclamo", "devolucion", "cambio")),
            Map.entry("islas", List.of("isla", "islas", "roatan", "utila", "guanaja", "bahia", "islas de la bahia", "la ceiba", "puerto")),
            Map.entry("mayoreo", List.of("mayoreo", "mayorista", "descuento", "descuentos", "rebaja", "precio fijo", "volumen", "set", "especialista")),
            Map.entry("extrafinanciamiento", List.of("extrafinanciamiento", "cuotas", "credito", "financiamiento", "meses", "plazos", "tarjeta de credito")),
            Map.entry("horarios", List.of("horario", "horarios", "hora", "abierto", "atienden", "ubicacion", "tienda", "bodega", "direccion", "visitar")),
            Map.entry("factura", List.of("factura", "facturacion", "rtn", "cai", "razon social", "impuesto", "isv"))
    );

    private final SpringDataProductRepository productRepository;
    private final SpringDataBotRuleRepository botRuleRepository;
    private final OrderRepositoryPort orderRepository;
    private final TenantRepositoryPort tenantRepository;
    private TenantStrategyResolver strategyResolver = TenantStrategyResolver.defaultResolver();

    @Autowired(required = false)
    public void setStrategyResolver(TenantStrategyResolver strategyResolver) {
        if (strategyResolver != null) {
            this.strategyResolver = strategyResolver;
        }
    }

    public SalesAssistantTools(
            SpringDataProductRepository productRepository,
            SpringDataBotRuleRepository botRuleRepository,
            OrderRepositoryPort orderRepository,
            TenantRepositoryPort tenantRepository) {
        this.productRepository = productRepository;
        this.botRuleRepository = botRuleRepository;
        this.orderRepository = orderRepository;
        this.tenantRepository = tenantRepository;
    }

    /**
     * Tool: search_catalog
     * Busca productos activos en PostgreSQL por coincidencia de nombre, descripción, categoría o palabras clave (máx. 6).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> searchCatalog(String tenantId, String query, String category) {
        TurnProgressPublisher.emit("searching_catalog", "Consultando inventario y precios en tiempo real...");
        String safeTenant = requireTenantId(tenantId);
        String cleanQuery = sanitizeParam(query);
        String cleanCategory = sanitizeParam(category);

        List<ProductEntity> matches = new ArrayList<>(productRepository.searchActiveForAssistant(
                safeTenant,
                cleanQuery,
                cleanCategory,
                PageRequest.of(0, MAX_CATALOG_RESULTS)
        ));

        // Complementar siempre con ranking por tokens + sinónimos cuando haya query o categoría,
        // priorizando productos con stock > 0 para no omitir modelos disponibles (ej. las 5 sillas de oficina/gamer)
        if (!cleanQuery.isEmpty() || !cleanCategory.isEmpty()) {
            List<ProductEntity> activeTenantProducts = productRepository.findByTenantIdAndActiveTrue(safeTenant);
            List<ProductEntity> tokenRanked = rankByNormalizedTokens(activeTenantProducts, cleanQuery, cleanCategory);
            Map<String, ProductEntity> merged = new LinkedHashMap<>();
            // 1. Primero los productos relevantes del ranking con stock > 0 (ya filtrados de sillones/ruedas/bancos si buscaron sillas de oficina)
            for (ProductEntity p : tokenRanked) {
                if (p.getStock() > 0) merged.putIfAbsent(p.getSku(), p);
            }
            // 2. Complementar con SQL directo si aplica (respetando exclusión de sillón/ruedas en búsquedas de sillas de oficina)
            String normQ = normalize(cleanQuery);
            String combinedNorm = (normQ + " " + normalize(cleanCategory)).trim();
            boolean officeChairQuery = combinedNorm.contains("oficina") || combinedNorm.contains("ejecutiv") || combinedNorm.contains("silla");
            for (ProductEntity p : matches) {
                if (officeChairQuery && isExcludedFromOfficeChairSearch(normalize(p.getName()), combinedNorm)) {
                    continue;
                }
                if (p.getStock() > 0) merged.putIfAbsent(p.getSku(), p);
            }
            for (ProductEntity p : tokenRanked) {
                merged.putIfAbsent(p.getSku(), p);
            }
            matches = merged.values().stream().limit(MAX_CATALOG_RESULTS).toList();
        } else {
            matches.sort(Comparator.comparingInt((ProductEntity p) -> p.getStock() > 0 ? 0 : 1)
                    .thenComparingInt(p -> -p.getStock()));
        }

        Tenant tenant = tenantRepository != null ? tenantRepository.findById(safeTenant).orElse(null) : null;
        TenantCommercialPolicyPort policy = strategyResolver.policyFor(tenant);
        List<Product> domainMatches = matches.stream().map(this::toDomainProduct).toList();
        List<Map<String, Object>> items = new ArrayList<>();
        for (Product product : domainMatches) {
            items.add(toCatalogSummary(tenant, policy, product, domainMatches));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", safeTenant);
        result.put("query", cleanQuery);
        result.put("category", cleanCategory);
        result.put("totalReturned", items.size());
        result.put("products", items);
        if (items.isEmpty()) {
            result.put("note", "No se encontraron productos activos que coincidan con esa búsqueda.");
        }
        return result;
    }

    /**
     * Tool: get_product_details
     * Obtiene ficha completa y stock real directo desde PostgreSQL (sin caché de Redis).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getProductDetails(String tenantId, String sku) {
        TurnProgressPublisher.emit("searching_catalog", "Consultando inventario y precios en tiempo real...");
        String safeTenant = requireTenantId(tenantId);
        String cleanSku = sanitizeParam(sku);
        if (cleanSku.isEmpty()) {
            return Map.of("found", false, "message", "Debe indicar un SKU válido.");
        }

        Optional<ProductEntity> entityOpt = productRepository.findByTenantIdAndSkuIgnoreCase(safeTenant, cleanSku)
                .filter(ProductEntity::isActive);

        if (entityOpt.isEmpty()) {
            return Map.of(
                    "found", false,
                    "sku", cleanSku,
                    "message", "No se encontró un producto activo con ese SKU en el catálogo de este comercio."
            );
        }

        Tenant tenant = tenantRepository != null ? tenantRepository.findById(safeTenant).orElse(null) : null;
        TenantCommercialPolicyPort policy = strategyResolver.policyFor(tenant);
        Product product = toDomainProduct(entityOpt.get());
        boolean isSet = policy.enforceHondurasOnlyRules(tenant)
                && HondurasDeliveryPolicy.isSetOrDualIndividualProduct(product, List.of(product));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("sku", product.sku());
        result.put("name", product.name());
        result.put("description", product.description() != null ? product.description() : "");
        result.put("price", policy.formatMoney(tenant, product.salePrice()));
        result.put("stock", product.stock());
        result.put("inStock", product.inStock());
        result.put("dimensions", policy.formatDimensions(tenant, product.dimensions()));
        result.put("weightLimit", policy.formatWeight(tenant, product.weightLimit()));
        result.put("colors", product.colors() != null ? product.colors() : "Único");
        result.put("category", product.category() != null ? product.category() : "General");
        if (product.verticalAttributes() != null && !product.verticalAttributes().isEmpty()) {
            result.put("verticalAttributes", product.verticalAttributes());
        }
        if (policy.enforceHondurasOnlyRules(tenant)) {
            result.put("wholesaleRule", isSet
                    ? "Línea SET: mayoreo a partir de 2 unidades (solo mencionar si pide 2+ sets)."
                    : "No mencionar '1 a 4 piezas' ni 'hasta 4' en cotizaciones normales; solo activar mayoreo si pide 5 o más piezas.");
        }
        result.put("catalogPhotosCount", product.images().size());
        result.put("hasCatalogPhotos", !product.images().isEmpty());
        result.put("realPhotosCount", product.realImages().size());
        result.put("hasRealPhotos", product.hasRealImages());
        result.put("hasRealVideo", product.hasRealVideo());
        return result;
    }

    /**
     * Tool: get_policy_rule
     * Consulta en bot_rules únicamente las reglas relevantes al tópico solicitado para el tenant activo.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getPolicyRule(String tenantId, String topic) {
        TurnProgressPublisher.emit("checking_policy", "Verificando cobertura y políticas de envío...");
        String safeTenant = requireTenantId(tenantId);
        String cleanTopic = sanitizeParam(topic);
        String normTopic = normalize(cleanTopic);

        List<BotRuleEntity> enabledRules = botRuleRepository.findByTenantIdAndEnabledTrueOrderByCreatedAtAsc(safeTenant);
        List<String> expandedTerms = resolveTopicTerms(normTopic);

        List<ScoredRule> scored = new ArrayList<>();
        for (BotRuleEntity rule : enabledRules) {
            int score = scoreRuleForTopic(rule, normTopic, expandedTerms, false);
            if (score > 0) {
                scored.add(new ScoredRule(rule, score));
            }
        }
        if (scored.isEmpty()) {
            for (BotRuleEntity rule : enabledRules) {
                int score = scoreRuleForTopic(rule, normTopic, expandedTerms, true);
                if (score > 0) {
                    scored.add(new ScoredRule(rule, score));
                }
            }
        }
        scored.sort(Comparator.comparingInt(ScoredRule::score).reversed());

        List<Map<String, Object>> matchedRules = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_POLICY_RULES, scored.size()); i++) {
            BotRuleEntity r = scored.get(i).rule();
            String resp = r.getResponse() != null ? HondurasDeliveryPolicy.sanitizeCustomerReply(r.getResponse()) : "";
            if (resp.isBlank()) {
                continue;
            }
            Map<String, Object> ruleMap = new LinkedHashMap<>();
            ruleMap.put("name", r.getName());
            ruleMap.put("category", r.getCategory());
            ruleMap.put("response", resp);
            matchedRules.add(ruleMap);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", safeTenant);
        result.put("topic", cleanTopic);
        result.put("rulesFound", matchedRules.size());
        result.put("rules", matchedRules);

        if (matchedRules.isEmpty()) {
            Optional<Tenant> tenantOpt = tenantRepository.findById(safeTenant);
            tenantOpt.map(Tenant::scopePolicy)
                    .filter(s -> s != null && !s.isBlank())
                    .ifPresent(policy -> result.put("scopePolicy", HondurasDeliveryPolicy.sanitizeCustomerReply(policy)));
            result.put("note", "No hay una regla específica adicional para ese tema; usa únicamente la política general y nunca inventes condiciones.");
        }
        return result;
    }

    /**
     * Tool: track_order
     * Consulta estado actual del pedido o guía CAEX estrictamente dentro del tenant activo.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> trackOrder(
            String tenantId,
            String orderOrTrackingCode,
            String sessionId,
            String customerPhone) {
        TurnProgressPublisher.emit("tracking_order", "Rastreando estado de tu pedido...");
        String safeTenant = requireTenantId(tenantId);
        String cleanCode = sanitizeParam(orderOrTrackingCode);

        if (!cleanCode.isEmpty()) {
            Optional<Order> found = orderRepository.findByNumberOrTracking(safeTenant, cleanCode);
            if (found.isPresent()) {
                return Map.of(
                        "found", true,
                        "orders", List.of(toTrackingView(found.get()))
                );
            }
            return Map.of(
                    "found", false,
                    "code", cleanCode,
                    "message", "No se encontró ningún pedido ni guía con ese código en este comercio."
            );
        }

        String phoneDigits = customerPhone != null ? customerPhone.replaceAll("\\D", "") : "";
        String safeSession = sessionId != null ? sessionId.trim() : "";
        if (safeSession.isEmpty() && phoneDigits.length() < 8) {
            return Map.of(
                    "found", false,
                    "message", "Solicita al cliente su número de pedido (ej. SMAK-ORD-1001) o código de guía CAEX para rastrearlo."
            );
        }

        List<Order> recent = orderRepository.findRecentForCustomer(safeTenant, safeSession, phoneDigits);
        if (recent == null || recent.isEmpty()) {
            return Map.of(
                    "found", false,
                    "message", "No se encontraron pedidos recientes asociados a este cliente."
            );
        }

        List<Map<String, Object>> views = recent.stream()
                .limit(MAX_TRACKED_ORDERS)
                .map(this::toTrackingView)
                .toList();
        return Map.of("found", true, "orders", views);
    }

    private Map<String, Object> toCatalogSummary(Tenant tenant, TenantCommercialPolicyPort policy, Product product, List<Product> scopeCatalog) {
        boolean hnRules = policy.enforceHondurasOnlyRules(tenant);
        boolean isSet = hnRules && HondurasDeliveryPolicy.isSetOrDualIndividualProduct(product, scopeCatalog);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("sku", product.sku());
        item.put("name", product.name());
        item.put("price", policy.formatMoney(tenant, product.salePrice()));
        item.put("stock", product.stock());
        item.put("inStock", product.inStock());
        item.put("dimensions", policy.formatDimensions(tenant, product.dimensions()));
        item.put("colors", product.colors() != null ? product.colors() : "Único");
        item.put("weightLimit", policy.formatWeight(tenant, product.weightLimit()));
        item.put("category", product.category() != null ? product.category() : "General");
        if (product.description() != null && !product.description().isBlank()) {
            String d = product.description().replaceAll("\\s+", " ").trim();
            item.put("description", d.length() > 400 ? d.substring(0, 400) + "..." : d);
        }
        if (product.verticalAttributes() != null && !product.verticalAttributes().isEmpty()) {
            item.put("verticalAttributes", product.verticalAttributes());
        }
        if (hnRules) {
            item.put("wholesaleRule", isSet ? "SET: mayoreo desde 2 uds" : "Individual: mayoreo >=5");
        }
        item.put("hasCatalogPhotos", !product.images().isEmpty());
        item.put("hasRealPhotos", product.hasRealImages());
        item.put("hasRealVideo", product.hasRealVideo());
        return item;
    }

    private Map<String, Object> toTrackingView(Order order) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderNumber", order.orderNumber());
        view.put("status", order.status() != null
                ? HondurasDeliveryPolicy.sanitizeCustomerReply(order.status().label())
                : "En proceso");
        view.put("productName", order.productName());
        view.put("quantity", order.quantity());
        view.put("total", Money.lempiras(order.total()));
        view.put("trackingNumber", order.trackingNumber() != null && !order.trackingNumber().isBlank()
                ? order.trackingNumber()
                : "En preparación para despacho en bodega");
        view.put("trackingCarrier", order.trackingCarrier() != null && !order.trackingCarrier().isBlank()
                ? order.trackingCarrier()
                : "Cargo Expreso");
        if (order.status() == OrderStatus.CANCELADO && order.cancellationReason() != null) {
            view.put("cancellationReason", order.cancellationReason());
        }
        return view;
    }

    private List<ProductEntity> rankByNormalizedTokens(
            List<ProductEntity> candidates,
            String query,
            String category) {
        String normQuery = normalize(query);
        String normCategory = normalize(category);
        List<String> baseTokens = extractSearchTokens(normQuery);
        List<String> tokens = new ArrayList<>(baseTokens);
        // Expansión de sinónimos de oficina / sillas para que "sillas de oficina" encuentre todas las sillas ejecutivas/ergonómicas/gamer
        boolean mentionsOffice = baseTokens.stream().anyMatch(t -> t.equals("oficina") || t.equals("office") || t.equals("ejecutiva") || t.equals("trabajo"));
        if (mentionsOffice) {
            for (String syn : List.of("ejecutiva", "ergonomica", "gamer", "wynn", "miles", "silla")) {
                if (!tokens.contains(syn)) tokens.add(syn);
            }
        }

        List<ScoredProduct> scored = new ArrayList<>();
        for (ProductEntity entity : candidates) {
            String hayName = normalize(entity.getName());
            String hayDesc = normalize(entity.getDescription());
            String hayCat = normalize(entity.getCategory());
            String hayColors = normalize(entity.getColors());
            String haySku = normalize(entity.getSku());
            String hayKeywords = entity.getKeywords() == null
                    ? ""
                    : normalize(String.join(" ", entity.getKeywords()));

            if (!normCategory.isEmpty() && !hayCat.contains(normCategory) && !hayName.contains(normCategory)
                    && !hayKeywords.contains(normCategory)) {
                continue;
            }
            // Excluir sillones reclinables, bancos/taburetes y sillas de ruedas cuando buscan sillas de oficina/ejecutivas/hogar
            String combinedQueryNorm = (normQuery + " " + normCategory).trim();
            if (isExcludedFromOfficeChairSearch(hayName, combinedQueryNorm)) {
                continue;
            }

            int score = 0;
            if (!normQuery.isEmpty()) {
                if (haySku.equals(normQuery)) score += 100;
                if (hayName.contains(normQuery)) score += 40;
                if (hayKeywords.contains(normQuery)) score += 30;
                for (String token : tokens) {
                    String stem = stemSpanish(token);
                    if (hayName.contains(token) || (!stem.isEmpty() && hayName.contains(stem))) score += 15;
                    if (hayKeywords.contains(token) || (!stem.isEmpty() && hayKeywords.contains(stem))) score += 12;
                    if (hayCat.contains(token) || (!stem.isEmpty() && hayCat.contains(stem))) score += 8;
                    if (hayDesc.contains(token) || (!stem.isEmpty() && hayDesc.contains(stem))) score += 5;
                    if (hayColors.contains(token)) score += 4;
                }
            } else if (!normCategory.isEmpty()) {
                score = 10;
            }

            if (score > 0) {
                scored.add(new ScoredProduct(entity, score));
            }
        }

        // Priorizar siempre productos CON STOCK > 0 por encima de agotados
        scored.sort(Comparator.comparingInt((ScoredProduct sp) -> sp.entity().getStock() > 0 ? 0 : 1)
                .thenComparing(Comparator.comparingInt(ScoredProduct::score).reversed())
                .thenComparingInt(sp -> -sp.entity().getStock()));

        return scored.stream()
                .limit(MAX_CATALOG_RESULTS)
                .map(ScoredProduct::entity)
                .toList();
    }

    private boolean isExcludedFromOfficeChairSearch(String normProductName, String normQuery) {
        if (normProductName == null || normQuery == null) return false;
        if (normProductName.contains("ruedas") && !normQuery.contains("rueda")) {
            return true;
        }
        boolean asksChairsOrOffice = normQuery.contains("silla") || normQuery.contains("oficina") || normQuery.contains("ejecutiv");
        if (!asksChairsOrOffice) {
            return false;
        }
        if (normProductName.contains("sillon") && !normProductName.contains("ejecutiv") && !normQuery.contains("sillon")) {
            return true;
        }
        if ((normProductName.contains("banco") || normProductName.contains("taburete"))
                && !normQuery.contains("banco") && !normQuery.contains("taburete") && !normQuery.contains("tolix")) {
            return true;
        }
        return false;
    }

    private List<String> resolveTopicTerms(String normTopic) {
        List<String> terms = new ArrayList<>();
        if (!normTopic.isEmpty()) {
            terms.add(normTopic);
            terms.addAll(extractSearchTokens(normTopic));
            for (Map.Entry<String, List<String>> entry : TOPIC_SYNONYMS.entrySet()) {
                if (normTopic.contains(entry.getKey())
                        || entry.getValue().stream().anyMatch(normTopic::contains)) {
                    terms.add(entry.getKey());
                    terms.addAll(entry.getValue());
                }
            }
        }
        return terms.stream().distinct().toList();
    }

    private int scoreRuleForTopic(BotRuleEntity rule, String normTopic, List<String> terms, boolean includeResponseBody) {
        String name = normalize(rule.getName());
        String category = normalize(rule.getCategory());
        String response = includeResponseBody ? normalize(rule.getResponse()) : "";
        String phrases = rule.getTrainingPhrases() == null
                ? ""
                : normalize(String.join(" ", rule.getTrainingPhrases()));

        int score = 0;
        if (!normTopic.isEmpty()) {
            if (name.contains(normTopic)) score += 30;
            if (category.contains(normTopic)) score += 25;
            if (phrases.contains(normTopic)) score += 20;
        }
        for (String term : terms) {
            if (term.length() < 3) continue;
            if (name.contains(term)) score += 12;
            if (category.contains(term)) score += 10;
            if (phrases.contains(term)) score += 8;
            if (includeResponseBody && response.contains(term)) score += 3;
        }
        return score;
    }

    private Product toDomainProduct(ProductEntity e) {
        return new Product(
                e.getId(),
                e.getTenantId(),
                e.getSku(),
                e.getName(),
                e.getDescription(),
                e.getRegularPrice(),
                e.getSalePrice(),
                e.getStock(),
                e.getDimensions(),
                e.getWeightLimit(),
                e.getColors(),
                e.getCategory(),
                e.getKeywords() != null ? e.getKeywords() : List.of(),
                e.getImages() != null ? e.getImages() : List.of(),
                e.getRealImages() != null ? e.getRealImages() : List.of(),
                e.getRealVideoUrl(),
                e.isActive()
        );
    }

    private String requireTenantId(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId es obligatorio para ejecutar consultas del asistente.");
        }
        return tenantId.trim();
    }

    private String sanitizeParam(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("\\s+", " ");
    }

    private String normalize(String text) {
        if (text == null || text.isBlank()) return "";
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replaceAll("[^a-z0-9\\s-]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private List<String> extractSearchTokens(String norm) {
        if (norm == null || norm.isBlank()) return List.of();
        List<String> tokens = new ArrayList<>();
        for (String t : norm.split("\\s+")) {
            if (t.length() >= 3 && !isStopWord(t)) {
                tokens.add(t);
            }
        }
        return tokens;
    }

    private String stemSpanish(String token) {
        if (token.length() > 4 && token.endsWith("es")) {
            return token.substring(0, token.length() - 2);
        }
        if (token.length() > 3 && token.endsWith("s")) {
            return token.substring(0, token.length() - 1);
        }
        return token;
    }

    private boolean isStopWord(String word) {
        return word.equals("para") || word.equals("con") || word.equals("sin") || word.equals("por")
                || word.equals("que") || word.equals("los") || word.equals("las") || word.equals("una")
                || word.equals("uno") || word.equals("del") || word.equals("tiene") || word.equals("tienen")
                || word.equals("quiero") || word.equals("busco") || word.equals("precio") || word.equals("cuesta");
    }

    private record ScoredProduct(ProductEntity entity, int score) {}
    private record ScoredRule(BotRuleEntity rule, int score) {}
}
