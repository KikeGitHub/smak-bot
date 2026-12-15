package com.smakbot.core.domain.ports.out;

public interface ImageStoragePort {

    record ImageResult(
            String url,
            String publicId,
            String format,
            Integer width,
            Integer height,
            Long bytes,
            String storage
    ) {}

    /**
     * Sube una imagen de catálogo de producto a Cloudinary (carpeta {base}/products) con optimización 800x800 auto.
     */
    ImageResult uploadProductImage(byte[] imageBytes, String originalFilename, String sku, int index);

    /**
     * Sube una foto real de producto a Cloudinary (carpeta {tenant}/products/real, índice 0..2, máx. 3).
     */
    ImageResult uploadRealProductImage(byte[] imageBytes, String originalFilename, String tenantId, String sku, int index);

    /**
     * Sube un video real de producto a Cloudinary (carpeta {tenant}/products/videos, resource_type=video, MP4 H.264/AAC).
     */
    ImageResult uploadProductVideo(byte[] videoBytes, String originalFilename, String tenantId, String sku);

    /**
     * Sube una imagen genérica especificando subcarpeta bajo /smak.
     */
    ImageResult uploadImage(byte[] imageBytes, String originalFilename, String subfolder, String customName);

    /**
     * Recupera un archivo local si fue guardado en el fallback local.
     */
    byte[] loadLocalFile(String filename);

    /**
     * Resuelve el tipo MIME para servir archivos locales.
     */
    String determineMimeType(String filename);
}
