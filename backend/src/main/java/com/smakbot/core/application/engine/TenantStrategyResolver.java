package com.smakbot.core.application.engine;

import com.smakbot.core.domain.model.Tenant;
import com.smakbot.core.domain.ports.out.TenantCommercialPolicyPort;
import com.smakbot.core.domain.ports.out.TenantOrderValidatorPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Resuelve en tiempo de ejecución las estrategias de política comercial y validación
 * correspondientes al tenant activo, garantizando fallback seguro a Honduras/SMAK.
 */
@Component
public class TenantStrategyResolver {

    private final List<TenantCommercialPolicyPort> policies;
    private final List<TenantOrderValidatorPort> validators;
    private final HondurasSmakCommercialPolicy defaultPolicy;
    private final HondurasOrderValidatorAdapter defaultValidator;

    @Autowired
    public TenantStrategyResolver(
            List<TenantCommercialPolicyPort> policies,
            List<TenantOrderValidatorPort> validators,
            HondurasSmakCommercialPolicy defaultPolicy,
            HondurasOrderValidatorAdapter defaultValidator) {
        this.policies = policies != null ? policies : List.of();
        this.validators = validators != null ? validators : List.of();
        this.defaultPolicy = defaultPolicy != null ? defaultPolicy : new HondurasSmakCommercialPolicy();
        this.defaultValidator = defaultValidator != null ? defaultValidator : new HondurasOrderValidatorAdapter();
    }

    /** Constructor por defecto conveniente para pruebas unitarias sin Spring Context. */
    public static TenantStrategyResolver defaultResolver() {
        HondurasSmakCommercialPolicy hnPolicy = new HondurasSmakCommercialPolicy();
        MexicoScheduledCommercialPolicy mxPolicy = new MexicoScheduledCommercialPolicy();
        HondurasOrderValidatorAdapter hnVal = new HondurasOrderValidatorAdapter();
        MexicoOrderValidatorAdapter mxVal = new MexicoOrderValidatorAdapter(mxPolicy);
        return new TenantStrategyResolver(
                List.of(mxPolicy, hnPolicy),
                List.of(mxVal, hnVal),
                hnPolicy,
                hnVal
        );
    }

    public TenantCommercialPolicyPort policyFor(Tenant tenant) {
        for (TenantCommercialPolicyPort p : policies) {
            if (p != defaultPolicy && p.supports(tenant)) {
                return p;
            }
        }
        return defaultPolicy;
    }

    public TenantOrderValidatorPort validatorFor(Tenant tenant) {
        for (TenantOrderValidatorPort v : validators) {
            if (v != defaultValidator && v.supports(tenant)) {
                return v;
            }
        }
        return defaultValidator;
    }
}
