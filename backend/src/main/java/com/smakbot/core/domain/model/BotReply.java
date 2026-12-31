package com.smakbot.core.domain.model;

import java.util.List;

/**
 * Respuesta del motor conversacional, agnóstica de canal.
 */
public record BotReply(
        String text,
        CheckoutStep step,
        Product product,
        List<String> images,
        List<String> imageCaptions,
        String videoUrl,
        CheckoutDraft orderDraft,
        Order confirmedOrder,
        GeoLocation location,
        boolean human
) {
    public BotReply {
        images = images == null ? List.of() : List.copyOf(images);
        imageCaptions = imageCaptions == null ? List.of() : List.copyOf(imageCaptions);
        videoUrl = (videoUrl != null && !videoUrl.isBlank()) ? videoUrl.trim() : null;
    }

    /** Constructor retrocompatible sin imageCaptions. */
    public BotReply(
            String text,
            CheckoutStep step,
            Product product,
            List<String> images,
            String videoUrl,
            CheckoutDraft orderDraft,
            Order confirmedOrder,
            GeoLocation location,
            boolean human
    ) {
        this(text, step, product, images, List.of(), videoUrl, orderDraft, confirmedOrder, location, human);
    }

    /** Constructor retrocompatible sin videoUrl ni imageCaptions. */
    public BotReply(
            String text,
            CheckoutStep step,
            Product product,
            List<String> images,
            CheckoutDraft orderDraft,
            Order confirmedOrder,
            GeoLocation location,
            boolean human
    ) {
        this(text, step, product, images, List.of(), null, orderDraft, confirmedOrder, location, human);
    }

    public static Builder text(String text) {
        return new Builder(text);
    }

    public static final class Builder {
        private final String text;
        private Product product;
        private List<String> images = List.of();
        private List<String> imageCaptions = List.of();
        private String videoUrl;
        private CheckoutDraft orderDraft;
        private Order confirmedOrder;
        private GeoLocation location;
        private boolean human;

        private Builder(String text) { this.text = text; }

        public Builder product(Product p) { this.product = p; return this; }
        public Builder images(List<String> i) { this.images = i; return this; }
        public Builder imageCaptions(List<String> c) { this.imageCaptions = c; return this; }
        public Builder videoUrl(String v) { this.videoUrl = v; return this; }
        public Builder orderDraft(CheckoutDraft d) { this.orderDraft = d; return this; }
        public Builder confirmedOrder(Order o) { this.confirmedOrder = o; return this; }
        public Builder location(GeoLocation l) { this.location = l; return this; }
        public Builder human(boolean h) { this.human = h; return this; }

        public BotReply build(CheckoutStep step) {
            return new BotReply(text, step, product, images, imageCaptions, videoUrl, orderDraft, confirmedOrder, location, human);
        }
    }
}
