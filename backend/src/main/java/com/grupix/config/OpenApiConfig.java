package com.grupix.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Metadados do OpenAPI. A UI só é servida quando SWAGGER_ENABLED=true. */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI grupixOpenApi() {
        return new OpenAPI()
            .info(new Info()
                .title("Grupromo API")
                .version("v1")
                .description("API do Grupromo — automação de publicações em grupos do WhatsApp."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
