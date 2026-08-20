package com.schoolsaavy.platform.access;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Requires the caller's school to hold an active subscription to a module.
 *
 * <p>Replaces the source's {@code if (!$this->checkModuleAccess('fee-management'))
 * { return $this->moduleAccessDenied(); }} preamble, which is repeated verbatim at
 * the top of every guarded handler — 40 times in the fee controller alone. Stating
 * it once on the class means a new endpoint cannot be added <em>without</em> the
 * gate, which is the failure mode the repetition invites.
 *
 * <p>Applied to a class it covers every handler in it; on a method it narrows or
 * overrides that. Enforced by {@link ModuleAccessInterceptor}.
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface RequireModule {

    /**
     * The module slug, as it appears in {@code modules.slug} — e.g.
     * {@code "fee-management"}.
     */
    String value();
}
