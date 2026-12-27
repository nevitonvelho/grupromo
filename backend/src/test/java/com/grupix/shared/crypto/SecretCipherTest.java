package com.grupix.shared.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private final SecretCipher cipher = new SecretCipher(new CredentialsProperties("k".repeat(32)));

    @Test
    void roundTripsWithADifferentCiphertextEachTime() {
        String a = cipher.encrypt("segredo", "empresa:AMAZON");
        assertThat(a).doesNotContain("segredo").isNotEqualTo(cipher.encrypt("segredo", "empresa:AMAZON"));
        assertThat(cipher.decrypt(a, "empresa:AMAZON")).isEqualTo("segredo");
    }

    @Test
    void rejectsOtherContextOtherKeyAndTampering() {
        String a = cipher.encrypt("segredo", "empresa-1:AMAZON");
        assertThatThrownBy(() -> cipher.decrypt(a, "empresa-2:AMAZON")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretCipher(new CredentialsProperties("z".repeat(32)))
                .decrypt(a, "empresa-1:AMAZON")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v1:AAAA", "empresa-1:AMAZON")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesShortKeys() {
        assertThatThrownBy(() -> new CredentialsProperties("curta")).hasMessageContaining("CREDENTIALS_KEY");
    }
}
