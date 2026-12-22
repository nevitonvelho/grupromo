package com.grupix.grouplink;

import io.swagger.v3.oas.annotations.Hidden;
import java.net.URI;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Link público para landing pages: {@code GET /g/{slug}} redireciona para o convite do grupo
 * atual da sequência. Sem cache, para que a troca de grupo valha imediatamente.
 */
@RestController
@Hidden
public class PublicLinkController {

    private static final String UNAVAILABLE = """
            <!doctype html><html lang="pt-BR"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"><title>Grupo indisponível</title>
            <style>body{font-family:system-ui,sans-serif;display:flex;min-height:100vh;align-items:center;
            justify-content:center;margin:0;background:#f8fafc;color:#0f172a}div{text-align:center;padding:24px}
            p{color:#475569}</style></head><body><div><h1>Grupo indisponível no momento</h1>
            <p>Este link de convite não está ativo. Tente novamente mais tarde.</p></div></body></html>""";

    private final GroupLinkService service;

    public PublicLinkController(GroupLinkService service) {
        this.service = service;
    }

    @GetMapping("/g/{slug}")
    public ResponseEntity<String> redirect(@PathVariable String slug) {
        if (slug.length() > 60) {
            return unavailable();
        }
        return service.resolve(slug)
                .map(url -> ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url))
                        .cacheControl(CacheControl.noStore()).<String>build())
                .orElseGet(PublicLinkController::unavailable);
    }

    private static ResponseEntity<String> unavailable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore()).body(UNAVAILABLE);
    }
}
