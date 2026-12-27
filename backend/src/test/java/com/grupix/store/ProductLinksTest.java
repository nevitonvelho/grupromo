package com.grupix.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.grupix.offer.Marketplace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ProductLinksTest {

    @ParameterizedTest
    @CsvSource({
        "AMAZON, https://www.amazon.com.br/dp/b0abcdefgh?tag=x-20, AMAZON:B0ABCDEFGH",
        "AMAZON, https://www.amazon.com.br/Fone-JBL/dp/B0ABCDEFGH/ref=sr_1_1?keywords=fone, AMAZON:B0ABCDEFGH",
        "AMAZON, https://amazon.com.br/gp/product/B0ABCDEFGH, AMAZON:B0ABCDEFGH",
        "SHOPEE, https://shopee.com.br/product/123/456?sp_atk=1, SHOPEE:123:456",
        "SHOPEE, https://shopee.com.br/Fone-de-Ouvido-[Original]-i.123.456, SHOPEE:123:456",
        "SHOPEE, https://shopee.com.br/lojadofone/123/456, SHOPEE:123:456",
    })
    void recognizesProductPages(Marketplace store, String link, String key) {
        assertThat(ProductLinks.key(store, link)).contains(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://amazon.com.br.golpe.com/dp/B0ABCDEFGH", "https://www.amazon.com.br/s?k=fone",
        "https://amzn.to/abc", "https://shopee.com.br/product/123/456", "https://"})
    void rejectsOtherLinksForAmazon(String link) {
        assertThat(ProductLinks.key(Marketplace.AMAZON, link)).isEmpty();
    }

    @Test
    void imageDownloadsAreLimitedToTheStores() {
        assertThat(StoreImageDownloader.allowed("https://m.media-amazon.com/images/I/a.jpg")).isTrue();
        assertThat(StoreImageDownloader.allowed("https://down-br.img.susercontent.com/file/a")).isTrue();
        assertThat(StoreImageDownloader.allowed("http://m.media-amazon.com/images/I/a.jpg")).isFalse();
        assertThat(StoreImageDownloader.allowed("https://m.media-amazon.com.golpe.com/a.jpg")).isFalse();
        assertThat(StoreImageDownloader.allowed("https://m.media-amazon.com:8443/a.jpg")).isFalse();
        assertThat(StoreImageDownloader.allowed("https://169.254.169.254/latest")).isFalse();
        assertThat(StoreImageDownloader.allowed(null)).isFalse();
    }

    @Test
    void longTitlesAreCutAtAWord() {
        String cut = StoreIntegrationService.shorten("palavra ".repeat(40).strip());
        assertThat(cut).hasSizeLessThanOrEqualTo(160).endsWith("palavra…");
        assertThat(StoreIntegrationService.shorten("x".repeat(300))).hasSize(160);
        assertThat(StoreIntegrationService.shorten("Curto")).isEqualTo("Curto");
    }
}
