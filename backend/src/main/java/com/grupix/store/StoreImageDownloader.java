package com.grupix.store;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Baixa a foto do produto. Só acessa os servidores de imagem das lojas, por HTTPS e sem seguir
 * redirecionamentos (evita SSRF), e lê no máximo {@link #MAX_BYTES}.
 */
@Component
public class StoreImageDownloader {

    private static final Logger log = LoggerFactory.getLogger(StoreImageDownloader.class);
    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final List<String> HOSTS = List.of(
            "media-amazon.com", "ssl-images-amazon.com", "susercontent.com", "cf.shopee.com.br", "http2.mlstatic.com");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();

    /** Conteúdo da imagem, ou vazio se não for possível obtê-la. */
    public Optional<byte[]> download(String url) {
        if (!allowed(url)) {
            return Optional.empty();
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6))
                .header("Accept", "image/jpeg,image/png").GET().build();
        try {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) {
                    return Optional.empty();
                }
                byte[] bytes = in.readNBytes(MAX_BYTES + 1);
                return bytes.length == 0 || bytes.length > MAX_BYTES ? Optional.empty() : Optional.of(bytes);
            }
        } catch (IOException ex) {
            log.warn("Imagem da loja indisponível: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    static boolean allowed(String url) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getUserInfo() == null && uri.getPort() == -1
                    && HOSTS.stream().anyMatch(h -> host.equals(h) || host.endsWith("." + h));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
