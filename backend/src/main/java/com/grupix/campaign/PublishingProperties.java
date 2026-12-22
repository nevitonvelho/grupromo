package com.grupix.campaign;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Limites anti-spam e parâmetros de envio (grupix.publishing.*). Valores conservadores por padrão
 * para reduzir o risco de o WhatsApp restringir os números.
 *
 * @param minInterval       menor intervalo permitido entre mensagens de um mesmo número
 * @param jitterRatio       acréscimo aleatório sobre o intervalo (0,5 = até +50%)
 * @param maxPerHour        mensagens por número por hora
 * @param maxPerDay         mensagens por número por dia (fuso {@code zone})
 * @param repeatGuard       a mesma oferta não é publicada de novo no mesmo grupo dentro deste prazo
 * @param maxAttempts       tentativas por publicação em falhas temporárias
 * @param retryBase         espera antes da 2ª tentativa (multiplicada por 4 a cada nova tentativa)
 * @param processingTimeout publicação "em envio" há mais que isto é encerrada como falha (sem reenviar)
 * @param consumers         threads que consomem a fila (0 = desligado)
 * @param zone              fuso das janelas de horário e do limite diário
 */
@ConfigurationProperties("grupix.publishing")
public record PublishingProperties(
        @DefaultValue("45s") Duration minInterval,
        @DefaultValue("0.5") double jitterRatio,
        @DefaultValue("30") int maxPerHour,
        @DefaultValue("200") int maxPerDay,
        @DefaultValue("12h") Duration repeatGuard,
        @DefaultValue("4") int maxAttempts,
        @DefaultValue("60s") Duration retryBase,
        @DefaultValue("5m") Duration processingTimeout,
        @DefaultValue("2") int consumers,
        @DefaultValue("America/Sao_Paulo") ZoneId zone) {
}
