package com.grupix.media;

import com.grupix.media.ImageProcessor.ProcessedImage;
import com.grupix.shared.error.BusinessException;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

@Service
public class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);
    /** Uploads não usados por nenhuma oferta após este prazo são apagados. */
    static final Duration ORPHAN_TTL = Duration.ofHours(24);

    private final MediaFileRepository repository;
    private final MediaStorage storage;
    private final ImageProcessor images;
    private final long maxBytes;

    public MediaService(MediaFileRepository repository, MediaStorage storage, ImageProcessor images,
                        @Value("${grupix.media.max-image-size:5MB}") DataSize maxImageSize) {
        this.repository = repository;
        this.storage = storage;
        this.images = images;
        this.maxBytes = maxImageSize.toBytes();
    }

    public record StoredMedia(MediaFile file, byte[] content) {
    }

    @Transactional
    public MediaFile uploadImage(UUID tenantId, UUID userId, MultipartFile upload) {
        if (upload == null || upload.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-image", "Selecione uma imagem.");
        }
        if (upload.getSize() > maxBytes) {
            throw tooLarge();
        }
        byte[] input;
        try {
            input = upload.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "invalid-image", "Falha ao receber a imagem.");
        }
        return storeImage(tenantId, userId, input);
    }

    /** Valida, recodifica e guarda uma imagem já em memória (upload ou foto vinda de uma loja). */
    @Transactional
    public MediaFile storeImage(UUID tenantId, UUID userId, byte[] input) {
        ProcessedImage image = images.process(input);
        MediaFile file = repository.save(new MediaFile(tenantId, image.extension(), image.contentType(),
                image.bytes().length, image.width(), image.height(), userId));
        // Grava o conteúdo por último: se falhar, a transação desfaz o registro.
        storage.write(file.getStorageKey(), image.bytes());
        return file;
    }

    @Transactional(readOnly = true)
    public StoredMedia load(UUID tenantId, UUID id) {
        MediaFile file = require(tenantId, id);
        return new StoredMedia(file, storage.read(file.getStorageKey()));
    }

    /** Garante que a imagem existe e pertence à empresa (usado ao associar a uma oferta). */
    @Transactional(readOnly = true)
    public MediaFile require(UUID tenantId, UUID id) {
        return repository.findByIdAndTenantId(id, tenantId).orElseThrow(() ->
                new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Imagem não encontrada."));
    }

    /** Remove, de hora em hora, imagens que nenhuma oferta usa há mais de 24 h. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    @Transactional
    public int deleteOrphans() {
        int removed = 0;
        for (MediaFile file : repository.findUnreferencedBefore(Instant.now().minus(ORPHAN_TTL), Limit.of(500))) {
            try {
                storage.delete(file.getStorageKey());
                repository.delete(file);
                removed++;
            } catch (RuntimeException ex) {
                log.warn("Falha ao remover imagem órfã {}: {}", file.getId(), ex.getClass().getSimpleName());
            }
        }
        if (removed > 0) {
            log.info("{} imagens sem uso removidas", removed);
        }
        return removed;
    }

    private BusinessException tooLarge() {
        return new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "image-too-large",
                "A imagem pode ter no máximo " + DataSize.ofBytes(maxBytes).toMegabytes() + " MB.");
    }
}
