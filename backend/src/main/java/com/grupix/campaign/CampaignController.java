package com.grupix.campaign;

import com.grupix.campaign.dto.CampaignDtos.AddOfferRequest;
import com.grupix.campaign.dto.CampaignDtos.CampaignDetail;
import com.grupix.campaign.dto.CampaignDtos.CampaignPage;
import com.grupix.campaign.dto.CampaignDtos.CampaignRequest;
import com.grupix.campaign.dto.CampaignDtos.PublicationPage;
import com.grupix.campaign.dto.CampaignDtos.PublicationResponse;
import com.grupix.campaign.dto.CampaignDtos.PublishingLimits;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Campanhas e publicações")
public class CampaignController {

    private final CampaignService campaigns;
    private final PublicationService publications;

    public CampaignController(CampaignService campaigns, PublicationService publications) {
        this.campaigns = campaigns;
        this.publications = publications;
    }

    @GetMapping("/campaigns")
    @Operation(summary = "Lista campanhas (view=SCHEDULED: próximas execuções)")
    public CampaignPage list(@RequestParam(defaultValue = "ALL") CampaignService.View view,
                             @RequestParam(required = false) CampaignStatus status,
                             @RequestParam(required = false) String search,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "20") int size) {
        return campaigns.list(CurrentUser.requireTenantId(), view, status, search, page, size);
    }

    @GetMapping("/campaigns/limits")
    @Operation(summary = "Limites anti-spam vigentes")
    public PublishingLimits limits() {
        CurrentUser.requireTenantId();
        return campaigns.limits();
    }

    @GetMapping("/campaigns/{id}")
    public CampaignDetail get(@PathVariable UUID id) {
        return campaigns.get(CurrentUser.requireTenantId(), id);
    }

    @PostMapping("/campaigns")
    @ResponseStatus(HttpStatus.CREATED)
    public CampaignDetail create(@Valid @RequestBody CampaignRequest request) {
        return campaigns.create(CurrentUser.requireTenantId(), CurrentUser.get().userId(), request);
    }

    @PutMapping("/campaigns/{id}")
    @Operation(summary = "Edita uma campanha que ainda vai executar (vale a partir da próxima execução)")
    public CampaignDetail update(@PathVariable UUID id, @Valid @RequestBody CampaignRequest request) {
        return campaigns.update(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request);
    }

    @DeleteMapping("/campaigns/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Exclui um rascunho")
    public void deleteDraft(@PathVariable UUID id) {
        campaigns.deleteDraft(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }

    @PostMapping("/campaigns/{id}/offers")
    @Operation(summary = "Inclui uma oferta numa campanha ativa ou pausada (vale a partir da próxima execução)")
    public CampaignDetail addOffer(@PathVariable UUID id, @Valid @RequestBody AddOfferRequest request) {
        return campaigns.addOffer(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request.offerId());
    }

    @PostMapping("/campaigns/{id}/pause")
    public CampaignDetail pause(@PathVariable UUID id) {
        return campaigns.pause(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }

    @PostMapping("/campaigns/{id}/resume")
    public CampaignDetail resume(@PathVariable UUID id) {
        return campaigns.resume(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }

    @PostMapping("/campaigns/{id}/cancel")
    @Operation(summary = "Cancela a campanha e as publicações ainda não enviadas")
    public CampaignDetail cancel(@PathVariable UUID id) {
        return campaigns.cancel(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }

    @GetMapping("/publications")
    @Operation(summary = "Histórico de publicações")
    public PublicationPage publications(@RequestParam(required = false) UUID campaignId,
                                        @RequestParam(required = false) PublicationStatus status,
                                        @RequestParam(required = false) UUID instanceId,
                                        @RequestParam(required = false) UUID groupId,
                                        @RequestParam(required = false) String search,
                                        @RequestParam(required = false) Instant from,
                                        @RequestParam(required = false) Instant to,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return publications.list(CurrentUser.requireTenantId(),
                new PublicationService.Filter(campaignId, status, instanceId, groupId, search, from, to), page, size);
    }

    @PostMapping("/publications/{id}/cancel")
    @Operation(summary = "Cancela uma publicação ainda não enviada")
    public PublicationResponse cancelPublication(@PathVariable UUID id) {
        return publications.cancel(CurrentUser.requireTenantId(), id);
    }
}
