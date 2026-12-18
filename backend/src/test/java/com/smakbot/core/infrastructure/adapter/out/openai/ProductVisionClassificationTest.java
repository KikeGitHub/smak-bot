package com.smakbot.core.infrastructure.adapter.out.openai;

import com.smakbot.core.domain.ports.out.ProductVisionPort.ImageType;
import com.smakbot.core.domain.ports.out.ProductVisionPort.ProductVisionResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProductVisionClassificationTest {

    @Test
    @DisplayName("isNonProductImage() identifica correctamente CHAT_SCREENSHOT, PAYMENT_RECEIPT y OTHER sin producto")
    void testIsNonProductImageFlagsScreenshotsAndReceipts() {
        ProductVisionResult screenshot = new ProductVisionResult(
                null, null, null, "Captura de pantalla de WhatsApp", ImageType.CHAT_SCREENSHOT
        );
        assertTrue(screenshot.isNonProductImage());
        assertFalse(screenshot.hasSku());
        assertFalse(screenshot.hasProduct());

        ProductVisionResult receipt = new ProductVisionResult(
                null, null, null, "Comprobante de transferencia", ImageType.PAYMENT_RECEIPT
        );
        assertTrue(receipt.isNonProductImage());

        ProductVisionResult other = new ProductVisionResult(
                null, null, null, "Imagen borrosa", ImageType.OTHER
        );
        assertTrue(other.isNonProductImage());
    }

    @Test
    @DisplayName("Constructor retrocompatible de 4 argumentos asigna PRODUCT si detectó producto/SKU y OTHER si no")
    void testFourArgConstructorDefaultsImageTypeCleanly() {
        ProductVisionResult withProduct = new ProductVisionResult(
                "SMK-001", "Silla Gamer Smak", 3990.0, "Silla gamer negra"
        );
        assertEquals(ImageType.PRODUCT, withProduct.imageType());
        assertFalse(withProduct.isNonProductImage());

        ProductVisionResult empty = new ProductVisionResult(
                null, null, null, "Texto"
        );
        assertEquals(ImageType.OTHER, empty.imageType());
        assertTrue(empty.isNonProductImage());
    }
}
