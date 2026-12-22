package com.grupix.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class CorsPropertiesTest {

    @Test
    void trimsAndDropsBlankOrigins() {
        CorsProperties props = new CorsProperties(List.of(" https://a.com ", "", "https://b.com"), null);
        assertThat(props.allowedOrigins()).containsExactly("https://a.com", "https://b.com");
    }

    @Test
    void rejectsWildcard() {
        assertThatThrownBy(() -> new CorsProperties(List.of("*"), null))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
