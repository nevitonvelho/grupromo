package com.grupix.support;

import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.shared.mail.MailService;
import com.grupix.store.AmazonCreatorsClient;
import com.grupix.store.MercadoLivreClient;
import com.grupix.store.ShopeeAffiliateClient;
import com.grupix.store.StoreImageDownloader;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Teste de integração com PostgreSQL e Redis reais (Testcontainers).
 * Integrações externas (Evolution API, lojas, e-mail) são substituídas por mocks; todas as classes
 * compartilham o mesmo contexto e os mesmos containers.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@MockitoBean(types = {EvolutionApiClient.class, MailService.class, AmazonCreatorsClient.class,
        ShopeeAffiliateClient.class, MercadoLivreClient.class, StoreImageDownloader.class})
public @interface IntegrationTest {
}
