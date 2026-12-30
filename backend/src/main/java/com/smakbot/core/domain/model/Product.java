package com.smakbot.core.domain.model;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Producto del catálogo de un tenant (incluye fotos de catálogo, fotos reales máx. 3, video real máx. 1 y atributos por vertical). */
public record Product(
        UUID id,
        String tenantId,
        String sku,
        String name,
        String description,
        BigDecimal regularPrice,
        BigDecimal salePrice,
        int stock,
        String dimensions,
        String weightLimit,
        String colors,
        String category,
        List<String> keywords,
        List<String> images,
        List<String> realImages,
        String realVideoUrl,
        boolean active,
        Map<String, Object> verticalAttributes
) {
    public Product {
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        images = images == null ? List.of() : List.copyOf(images);
        if (realImages == null) {
            realImages = List.of();
        } else {
            List<String> cleaned = realImages.stream()
                    .filter(u -> u != null && !u.isBlank())
                    .map(String::trim)
                    .limit(3)
                    .toList();
            realImages = List.copyOf(cleaned);
        }
        realVideoUrl = (realVideoUrl != null && !realVideoUrl.isBlank()) ? realVideoUrl.trim() : null;
        salePrice = salePrice == null ? BigDecimal.ZERO : salePrice;
        verticalAttributes = verticalAttributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(verticalAttributes));
    }

    /** Constructor retrocompatible sin verticalAttributes. */
    public Product(
            UUID id, String tenantId, String sku, String name, String description,
            BigDecimal regularPrice, BigDecimal salePrice, int stock, String dimensions,
            String weightLimit, String colors, String category, List<String> keywords,
            List<String> images, List<String> realImages, String realVideoUrl, boolean active
    ) {
        this(id, tenantId, sku, name, description, regularPrice, salePrice, stock,
                dimensions, weightLimit, colors, category, keywords, images, realImages,
                realVideoUrl, active, Map.of());
    }

    /** Constructor retrocompatible sin fotos/video reales. */
    public Product(
            UUID id,
            String tenantId,
            String sku,
            String name,
            String description,
            BigDecimal regularPrice,
            BigDecimal salePrice,
            int stock,
            String dimensions,
            String weightLimit,
            String colors,
            String category,
            List<String> keywords,
            List<String> images,
            boolean active
    ) {
        this(id, tenantId, sku, name, description, regularPrice, salePrice, stock,
                dimensions, weightLimit, colors, category, keywords, images, List.of(), null, active);
    }

    public boolean inStock() {
        return stock > 0;
    }

    public boolean hasRealImages() {
        return realImages != null && !realImages.isEmpty();
    }

    public boolean hasRealVideo() {
        return realVideoUrl != null && !realVideoUrl.isBlank();
    }

    /** Precio regular; si no existe se estima +15% como en el Oráculo. */
    public BigDecimal effectiveRegularPrice() {
        if (regularPrice != null && regularPrice.signum() > 0) {
            return regularPrice;
        }
        return salePrice.multiply(BigDecimal.valueOf(1.15)).setScale(0, java.math.RoundingMode.HALF_UP);
    }

    /** Clave de familia (primeros 2 segmentos del SKU, ej. SKM-956) para agrupar variantes de color. */
    public String familyKey() {
        if (sku == null) return "";
        String[] parts = sku.split("-");
        return parts.length >= 2 ? parts[0] + "-" + parts[1] : sku;
    }

    public List<String> firstImages(int n) {
        return images.subList(0, Math.min(n, images.size()));
    }

    public List<String> firstRealImages(int n) {
        return realImages.subList(0, Math.min(n, realImages.size()));
    }

    public Product withStock(int newStock) {
        return new Product(id, tenantId, sku, name, description, regularPrice, salePrice,
                Math.max(0, newStock), dimensions, weightLimit, colors, category, keywords, images,
                realImages, realVideoUrl, active, verticalAttributes);
    }
}
