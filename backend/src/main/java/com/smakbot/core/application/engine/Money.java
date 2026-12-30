package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.Tenant;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Pattern;

/** Formato monetario multi-tenant (HNL -> L.2,950 | MXN -> $720 MXN | USD -> $45 USD). */
public final class Money {

    private static final Pattern HNL_PRICE_PATTERN = Pattern.compile("L\\.\\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{3,6})(?:\\.([0-9]{2}))?");
    private static final Pattern MXN_PRICE_PATTERN = Pattern.compile("\\$\\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{2,6})(?:\\.([0-9]{2}))?(?:\\s*MXN)?");

    private Money() {
    }

    public static String format(BigDecimal amount) {
        DecimalFormat df = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US));
        return df.format(amount == null ? BigDecimal.ZERO : amount);
    }

    public static String lempiras(BigDecimal amount) {
        return "L." + format(amount);
    }

    public static String format(BigDecimal amount, String currencyCode) {
        String code = currencyCode != null ? currencyCode.trim().toUpperCase(Locale.ROOT) : "HNL";
        return switch (code) {
            case "MXN", "MX$", "$" -> "$" + format(amount) + " MXN";
            case "USD", "US$" -> "$" + format(amount) + " USD";
            default -> lempiras(amount);
        };
    }

    public static String format(BigDecimal amount, Tenant tenant) {
        return format(amount, tenant != null ? tenant.effectiveCurrencyCode() : "HNL");
    }

    public static Pattern priceMentionPattern(Tenant tenant) {
        String code = tenant != null ? tenant.effectiveCurrencyCode() : "HNL";
        if ("MXN".equalsIgnoreCase(code) || "USD".equalsIgnoreCase(code)) {
            return MXN_PRICE_PATTERN;
        }
        return HNL_PRICE_PATTERN;
    }
}
