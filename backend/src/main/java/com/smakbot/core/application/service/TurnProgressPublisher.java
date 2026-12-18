package com.smakbot.core.application.service;

import java.util.function.Supplier;

/**
 * Publicador de estados de progreso por turno conversacional (SSE).
 * Por defecto usa una implementación NoOp para WhatsApp y el endpoint síncrono,
 * y permite propagar un publicador respaldado por SseEmitter vía ThreadLocal con limpieza garantizada.
 */
@FunctionalInterface
public interface TurnProgressPublisher {

    TurnProgressPublisher NO_OP = (stage, label) -> {};

    void publishStatus(String stage, String label);

    final class Context {
        private static final ThreadLocal<TurnProgressPublisher> CURRENT = new ThreadLocal<>();

        private Context() {
        }

        public static TurnProgressPublisher current() {
            TurnProgressPublisher pub = CURRENT.get();
            return pub != null ? pub : NO_OP;
        }

        public static void emit(String stage, String label) {
            current().publishStatus(stage, label);
        }

        public static <T> T runWith(TurnProgressPublisher publisher, Supplier<T> action) {
            TurnProgressPublisher previous = CURRENT.get();
            CURRENT.set(publisher != null ? publisher : NO_OP);
            try {
                return action.get();
            } finally {
                if (previous != null) {
                    CURRENT.set(previous);
                } else {
                    CURRENT.remove();
                }
            }
        }
    }

    static void emit(String stage, String label) {
        Context.emit(stage, label);
    }

    static <T> T runWith(TurnProgressPublisher publisher, Supplier<T> action) {
        return Context.runWith(publisher, action);
    }
}
