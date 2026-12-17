package com.grupix.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Tarefas periódicas (ex.: limpeza de imagens sem uso). Desligadas nos testes. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "grupix.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}
