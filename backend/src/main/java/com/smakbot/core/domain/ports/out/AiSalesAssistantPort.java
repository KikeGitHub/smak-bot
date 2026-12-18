package com.smakbot.core.domain.ports.out;

import com.smakbot.core.domain.model.ChatSession;
import com.smakbot.core.domain.model.CheckoutStep;
import com.smakbot.core.domain.model.IncomingMessage;
import com.smakbot.core.domain.model.Order;
import com.smakbot.core.domain.model.Product;
import com.smakbot.core.domain.model.Tenant;

import java.util.List;

/**
 * Puerto de salida para el motor conversacional de IA (OpenAI gpt-4.1-mini).
 * Evalúa la intención del mensaje, el historial de la sesión, el catálogo real, el scope del tenant y el estado del pedido.
 */
public interface AiSalesAssistantPort {

    /**
     * Clasificación semántica de la intención real del cliente en el turno actual.
     * Evita interpretar preguntas, reclamos o charla como si fueran datos de entrega o nombre.
     */
    enum MessageIntent {
        PURCHASE_INTENT,
        PROVIDE_CHECKOUT_DATA,
        FAQ_QUESTION,
        COMPLAINT_OR_CLARIFICATION,
        IDENTITY_OR_CHITCHAT,
        OUT_OF_SCOPE
    }

    record RuleContext(
            String name,
            String category,
            List<String> trainingPhrases,
            String response,
            String responseInStock,
            String responseOutOfStock,
            String responseNotFound
    ) {
        public RuleContext(String name, String category, String response) {
            this(name, category, List.of(), response, null, null, null);
        }
    }

    record CampaignContext(String platform, String url, String headline, String sku) {}

    record DraftUpdate(
            String productSku,
            Integer quantity,
            String customerName,
            String deliveryAddress,
            Boolean agencyPickup,
            String customerPhone,
            Boolean requiresInvoice,
            String rtn,
            String businessName
    ) {}

    record AssistantDecision(
            String replyText,
            CheckoutStep nextStep,
            String selectedSku,
            boolean sendProductPhotos,
            boolean sendAllPhotos,
            boolean cancelCheckout,
            boolean confirmOrderNow,
            DraftUpdate draftUpdate,
            MessageIntent messageIntent
    ) {
        public AssistantDecision(
                String replyText,
                CheckoutStep nextStep,
                String selectedSku,
                boolean sendProductPhotos,
                boolean sendAllPhotos,
                boolean cancelCheckout,
                boolean confirmOrderNow,
                DraftUpdate draftUpdate
        ) {
            this(replyText, nextStep, selectedSku, sendProductPhotos, sendAllPhotos, cancelCheckout, confirmOrderNow, draftUpdate, null);
        }

        public AssistantDecision(
                String replyText,
                CheckoutStep nextStep,
                String selectedSku,
                boolean sendProductPhotos,
                boolean cancelCheckout,
                boolean confirmOrderNow,
                DraftUpdate draftUpdate
        ) {
            this(replyText, nextStep, selectedSku, sendProductPhotos, false, cancelCheckout, confirmOrderNow, draftUpdate, null);
        }

        public boolean isNonDataIntent() {
            return messageIntent == MessageIntent.FAQ_QUESTION
                    || messageIntent == MessageIntent.COMPLAINT_OR_CLARIFICATION
                    || messageIntent == MessageIntent.IDENTITY_OR_CHITCHAT
                    || messageIntent == MessageIntent.OUT_OF_SCOPE;
        }
    }

    AssistantDecision generateReply(
            Tenant tenant,
            List<Product> catalog,
            List<RuleContext> rules,
            List<CampaignContext> campaigns,
            List<Order> customerOrders,
            ChatSession session,
            IncomingMessage incomingMessage
    );
}
