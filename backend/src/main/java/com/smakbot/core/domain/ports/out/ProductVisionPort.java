package com.smakbot.core.domain.ports.out;

/**
 * Puerto de salida para análisis e identificación visual de productos en imágenes (promocionales, catálogos, comprobantes o capturas).
 */
public interface ProductVisionPort {

    enum ImageType {
        PRODUCT,
        PAYMENT_RECEIPT,
        CHAT_SCREENSHOT,
        OTHER
    }

    ProductVisionResult analyzeImage(String tenantId, byte[] imageBytes, String mimeType, String caption);

    default ProductVisionResult analyzeImage(byte[] imageBytes, String mimeType, String caption) {
        return analyzeImage("unknown", imageBytes, mimeType, caption);
    }

    record ProductVisionResult(
            String sku,
            String productName,
            Double detectedPrice,
            String summary,
            ImageType imageType
    ) {
        /** Constructor retrocompatible para llamadas existentes sin imageType. */
        public ProductVisionResult(String sku, String productName, Double detectedPrice, String summary) {
            this(sku, productName, detectedPrice, summary,
                    ((sku != null && !sku.isBlank()) || (productName != null && !productName.isBlank()))
                            ? ImageType.PRODUCT
                            : ImageType.OTHER);
        }

        public boolean hasSku() {
            return sku != null && !sku.isBlank();
        }

        public boolean hasProduct() {
            return (productName != null && !productName.isBlank()) || hasSku();
        }

        public boolean isNonProductImage() {
            return imageType == ImageType.CHAT_SCREENSHOT
                    || imageType == ImageType.PAYMENT_RECEIPT
                    || (imageType == ImageType.OTHER && !hasProduct());
        }
    }
}
