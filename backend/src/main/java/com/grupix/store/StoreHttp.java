package com.grupix.store;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;

/**
 * Cliente HTTP das lojas (o painel espera até 20 s). Usa o HttpClient do JDK porque o
 * HttpURLConnection não consegue ler respostas 401 a um POST, e é assim que a Amazon recusa credenciais.
 */
final class StoreHttp {

    private StoreHttp() {
    }

    static ClientHttpRequestFactory requestFactory() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(8));
        return new BufferingClientHttpRequestFactory(factory);
    }
}
