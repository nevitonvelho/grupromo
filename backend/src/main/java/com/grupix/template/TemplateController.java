package com.grupix.template;

import com.grupix.security.CurrentUser;
import com.grupix.template.TemplateDtos.PreviewRequest;
import com.grupix.template.TemplateDtos.PreviewResponse;
import com.grupix.template.TemplateDtos.TemplateRequest;
import com.grupix.template.TemplateDtos.TemplateResponse;
import com.grupix.template.TemplateDtos.VariableInfo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/templates")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Modelos de mensagem")
public class TemplateController {

    static final List<VariableInfo> VARIABLES = List.of(
            new VariableInfo("titulo", "Título da oferta"),
            new VariableInfo("descricao", "Descrição"),
            new VariableInfo("preco_original", "Preço antes do desconto, para mostrar riscado (vazio se não houver promoção)"),
            new VariableInfo("preco_promocional", "Preço atual (ex.: 1.299,90)"),
            new VariableInfo("desconto", "Percentual de desconto (só o número)"),
            new VariableInfo("cupom", "Cupom de desconto"),
            new VariableInfo("link", "Link do produto"),
            new VariableInfo("marketplace", "Loja (ex.: Amazon)"),
            new VariableInfo("categoria", "Categoria"),
            new VariableInfo("compra_minima", "Compra mínima do cupom (só em cupons)"),
            new VariableInfo("validade", "Validade do cupom, ex.: 31/12 às 23:59 (só em cupons)"));

    private final TemplateService service;

    public TemplateController(TemplateService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lista os modelos (o padrão primeiro)")
    public List<TemplateResponse> list() {
        return service.list(CurrentUser.requireTenantId());
    }

    @GetMapping("/variables")
    @Operation(summary = "Variáveis disponíveis nos modelos")
    public List<VariableInfo> variables() {
        return VARIABLES;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TemplateResponse create(@Valid @RequestBody TemplateRequest request) {
        return service.create(CurrentUser.requireTenantId(), request.name(), request.body());
    }

    @PutMapping("/{id}")
    public TemplateResponse update(@PathVariable UUID id, @Valid @RequestBody TemplateRequest request) {
        return service.update(CurrentUser.requireTenantId(), id, request.name(), request.body());
    }

    @PostMapping("/{id}/default")
    @Operation(summary = "Define o modelo padrão da empresa")
    public TemplateResponse makeDefault(@PathVariable UUID id) {
        return service.makeDefault(CurrentUser.requireTenantId(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.requireTenantId(), id);
    }

    @PostMapping("/preview")
    @Operation(summary = "Pré-visualiza o texto de uma oferta com um modelo")
    public PreviewResponse preview(@Valid @RequestBody PreviewRequest request) {
        return service.preview(CurrentUser.requireTenantId(), request);
    }
}
