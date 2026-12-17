package com.grupix.media;

import com.grupix.media.MediaService.StoredMedia;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/media")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Imagens", description = "Upload e leitura de imagens das ofertas")
public class MediaController {

    public record MediaResponse(UUID id, String contentType, int sizeBytes, int width, int height) {

        static MediaResponse of(MediaFile f) {
            return new MediaResponse(f.getId(), f.getContentType(), f.getSizeBytes(), f.getWidth(), f.getHeight());
        }
    }

    private final MediaService service;

    public MediaController(MediaService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Envia uma imagem (JPG ou PNG, até 5 MB)")
    public MediaResponse upload(@RequestParam("file") MultipartFile file) {
        return MediaResponse.of(service.uploadImage(CurrentUser.requireTenantId(), CurrentUser.get().userId(), file));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Conteúdo da imagem (somente da própria empresa)")
    public ResponseEntity<byte[]> get(@PathVariable UUID id) {
        StoredMedia media = service.load(CurrentUser.requireTenantId(), id);
        // O conteúdo de um id nunca muda: pode ficar no cache do navegador (privado).
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(media.file().getContentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate().immutable())
                .header("Content-Disposition", "inline")
                .body(media.content());
    }
}
