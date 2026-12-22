package com.grupix.campaign.worker;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

/**
 * Componente que só roda no papel "worker" (ou "all", o padrão para desenvolvimento).
 * O container {@code backend} roda com {@code GRUPIX_ROLE=api} e o {@code worker} com
 * {@code GRUPIX_ROLE=worker}: mesmo JAR, processos separados (decisão D3).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@ConditionalOnExpression("'${grupix.role:all}' != 'api'")
public @interface WorkerRole {
}
