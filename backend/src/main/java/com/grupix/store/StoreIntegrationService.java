package com.grupix.store;

import com.grupix.audit.AuditService;
import com.grupix.media.MediaService;
import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferService;
import com.grupix.shared.crypto.SecretCipher;
import com.grupix.shared.error.BusinessException;
import com.grupix.shared.ratelimit.RateLimiter;
import com.grupix.store.StoreDtos.ConnectRequest;
import com.grupix.store.StoreDtos.IntegrationResponse;
import com.grupix.store.StoreDtos.OfferDraft;
import com.grupix.store.StoreException.Reason;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Contas de afiliado por empresa e busca de produtos com elas. As chamadas às lojas acontecem fora
 * de transação, para não prender conexões do banco.
 */
@Service
public class StoreIntegrationService {

    private static final Logger log = LoggerFactory.getLogger(StoreIntegrationService.class);
    static final List<Marketplace> STORES = List.of(Marketplace.AMAZON, Marketplace.SHOPEE, Marketplace.MERCADO_LIVRE);
    private static final int MAX_KEY_SECRET = 400;
    private static final int MAX_TITLE = 160;
    private static final Pattern AMAZON_TAG = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]{1,62}$");
    private static final Pattern SHOPEE_APP_ID = Pattern.compile("^\\d{5,20}$");
    private static final Pattern AMAZON_KEY = Pattern.compile("^AMAZON:[A-Z0-9]{10}$");
    private static final Pattern SHOPEE_KEY = Pattern.compile("^SHOPEE:\\d{1,15}:\\d{1,18}$");
    private static final Pattern MELI_KEY = Pattern.compile("^MERCADO_LIVRE:MLB\\d{5,15}$");
    /** Cookies: "nome=valor; nome=valor", sem quebras de linha. */
    private static final Pattern COOKIES = Pattern.compile("^[\\x21-\\x7E]+=[\\x20-\\x7E]*$");
    /** Identificadores e segredos são ASCII visível; vão em cabeçalhos HTTP, então nada de quebras de linha. */
    private static final Pattern VISIBLE_ASCII = Pattern.compile("^[\\x21-\\x7E]+$");

    private final StoreIntegrationRepository repository;
    private final AmazonCreatorsClient amazon;
    private final ShopeeAffiliateClient shopee;
    private final MercadoLivreClient mercadoLivre;
    private final StoreImageDownloader images;
    private final MediaService media;
    private final OfferService offers;
    private final SecretCipher cipher;
    private final RateLimiter limiter;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public StoreIntegrationService(StoreIntegrationRepository repository, AmazonCreatorsClient amazon,
                                   ShopeeAffiliateClient shopee, MercadoLivreClient mercadoLivre,
                                   StoreImageDownloader images, MediaService media,
                                   OfferService offers, SecretCipher cipher, RateLimiter limiter, AuditService audit,
                                   TransactionTemplate tx) {
        this.repository = repository;
        this.amazon = amazon;
        this.shopee = shopee;
        this.mercadoLivre = mercadoLivre;
        this.images = images;
        this.media = media;
        this.offers = offers;
        this.cipher = cipher;
        this.limiter = limiter;
        this.audit = audit;
        this.tx = tx;
    }

    public List<IntegrationResponse> list(UUID tenantId, boolean admin) {
        List<StoreIntegration> saved = repository.findByTenantId(tenantId);
        return STORES.stream().map(store -> saved.stream().filter(i -> i.getMarketplace() == store).findFirst()
                .map(i -> response(i, admin))
                .orElseGet(() -> new IntegrationResponse(store, store.label(), false, null, null, null, null, null)))
                .toList();
    }

    /** Testa as credenciais na loja e só então as salva; se a loja recusar, a conexão anterior continua. */
    public IntegrationResponse connect(UUID tenantId, UUID userId, Marketplace store, ConnectRequest request) {
        requireStore(store);
        String id = request.credentialId().strip();
        String version = null;
        String tag = null;
        if (store == Marketplace.AMAZON) {
            version = request.credentialVersion() == null ? "" : request.credentialVersion().strip();
            if (!AmazonCreatorsClient.TOKEN_ENDPOINTS.containsKey(version)) {
                throw invalid("invalid-credential-version",
                        "Escolha a versão da credencial, como aparece no painel da Creators API.");
            }
            tag = request.partnerTag() == null ? "" : request.partnerTag().strip();
            if (!AMAZON_TAG.matcher(tag).matches()) {
                throw invalid("invalid-partner-tag", "Informe a sua tag de associado (ex.: minhaloja-20).");
            }
        } else if (store == Marketplace.SHOPEE && !SHOPEE_APP_ID.matcher(id).matches()) {
            throw invalid("invalid-credential-id", "O App ID da Shopee tem só números.");
        }
        Optional<StoreIntegration> current = repository.findByTenantIdAndMarketplace(tenantId, store);
        String secret;
        if (request.secret() != null && !request.secret().isBlank()) {
            secret = request.secret().strip();
        } else if (current.isPresent() && current.get().getCredentialId().equals(id)) {
            secret = credentials(current.get()).secret();
        } else {
            throw invalid("secret-required", "Informe a chave secreta.");
        }
        if (!VISIBLE_ASCII.matcher(id).matches() || !validSecret(store, secret)) {
            throw invalid("invalid-credentials-format",
                    "As credenciais têm espaços ou caracteres inválidos. Copie de novo do painel da loja.");
        }

        limiter.check("store-verify", tenantId.toString(), 20, Duration.ofMinutes(10));
        if (store == Marketplace.MERCADO_LIVRE) {
            tag = meliTag(tenantId);
        }
        try {
            verify(tenantId, store, new StoreCredentials(id, secret, version, tag));
        } catch (StoreException ex) {
            throw translate(ex);
        }

        String finalVersion = version;
        String finalTag = tag;
        return tx.execute(status -> {
            StoreIntegration i = repository.findByTenantIdAndMarketplace(tenantId, store)
                    .orElseGet(() -> new StoreIntegration(tenantId, store));
            i.connect(id, cipher.encrypt(secret, context(tenantId, store)), finalVersion, finalTag, Instant.now());
            i = repository.save(i);
            audit.record(tenantId, userId, "STORE_CONNECTED", "store_integration", i.getId(),
                    Map.of("marketplace", store.name()));
            return response(i, true);
        });
    }

    /** Refaz o teste com as credenciais salvas. */
    public IntegrationResponse test(UUID tenantId, Marketplace store) {
        requireStore(store);
        StoreIntegration integration = require(tenantId, store);
        limiter.check("store-verify", tenantId.toString(), 20, Duration.ofMinutes(10));
        use(integration, c -> {
            verify(tenantId, store, c);
            return null;
        });
        return tx.execute(status -> {
            StoreIntegration i = require(tenantId, store);
            i.verified(Instant.now());
            return response(i, true);
        });
    }

    /** As ofertas já cadastradas continuam como estão. */
    public void disconnect(UUID tenantId, UUID userId, Marketplace store) {
        requireStore(store);
        tx.executeWithoutResult(status -> repository.findByTenantIdAndMarketplace(tenantId, store).ifPresent(i -> {
            repository.delete(i);
            audit.record(tenantId, userId, "STORE_DISCONNECTED", "store_integration", i.getId(),
                    Map.of("marketplace", store.name()));
        }));
    }

    /** Busca por palavras ou pelo link completo de um produto. */
    public StorePage search(UUID tenantId, Marketplace store, String query, int page) {
        StoreClient client = client(store);
        String q = query == null ? "" : query.strip();
        if (q.length() < 2 || q.length() > 2048 || (!ProductLinks.isLink(q) && q.length() > 200)) {
            throw invalid("invalid-search", "Digite o nome do produto ou cole o link dele.");
        }
        if (page < 1 || page > AmazonCreatorsClient.MAX_PAGE) {
            throw invalid("invalid-search", "Página inválida.");
        }
        String key = null;
        if (ProductLinks.isLink(q)) {
            key = ProductLinks.key(store, q).orElseThrow(() -> invalid("invalid-product-link",
                    "Não reconheci um produto da " + store.label()
                            + " neste link. Abra o produto e copie o endereço completo (links encurtados não funcionam)."));
        }
        StoreIntegration integration = require(tenantId, store);
        limitChecks(tenantId);
        if (key != null) {
            String productKey = key;
            return new StorePage(use(integration, c -> client.find(c, productKey)).stream().toList(), 1, false);
        }
        return use(integration, c -> client.search(c, q, page));
    }

    /** Consulta o produto de novo na loja, guarda a foto e devolve a oferta pronta para revisão. */
    public OfferDraft importProduct(UUID tenantId, UUID userId, Marketplace store, String key) {
        StoreClient client = client(store);
        if (!isKey(store, key)) {
            throw invalid("invalid-product", "Produto inválido.");
        }
        StoreIntegration integration = require(tenantId, store);
        limitChecks(tenantId);
        StoreProduct p = use(integration, c -> client.find(c, key)).orElseThrow(() -> new BusinessException(
                HttpStatus.NOT_FOUND, "product-not-found", "A " + store.label() + " não encontrou mais este produto."));
        return new OfferDraft(shorten(p.title()), p.price(), p.originalPrice(), p.affiliateUrl(), store,
                saveImage(tenantId, userId, p.imageUrl()), p.key(), p.pageUrl(), p.priceNote(),
                !offers.bySource(tenantId, p.key()).isEmpty());
    }

    /** Sem a foto a oferta continua válida: o usuário pode enviar outra. */
    private UUID saveImage(UUID tenantId, UUID userId, String url) {
        return images.download(url).map(bytes -> {
            try {
                return media.storeImage(tenantId, userId, bytes).getId();
            } catch (BusinessException ex) {
                log.warn("Foto do produto recusada: {}", ex.getCode());
                return null;
            }
        }).orElse(null);
    }

    public boolean isConnected(UUID tenantId, Marketplace store) {
        return repository.findByTenantIdAndMarketplace(tenantId, store).isPresent();
    }

    static boolean isKey(Marketplace store, String key) {
        return switch (store) {
            case AMAZON -> AMAZON_KEY.matcher(key).matches();
            case SHOPEE -> SHOPEE_KEY.matcher(key).matches();
            case MERCADO_LIVRE -> MELI_KEY.matcher(key).matches();
            default -> false;
        };
    }

    /** Consultas pedidas na tela; as do envio já são espaçadas pelos limites dos números. */
    void limitChecks(UUID tenantId) {
        limiter.check("store-search", tenantId.toString(), 60, Duration.ofMinutes(1));
    }

    /** Vazio = a loja respondeu que o produto não existe. */
    Optional<StoreProduct> find(UUID tenantId, Marketplace store, String key) {
        StoreClient client = client(store);
        return use(require(tenantId, store), c -> client.find(c, key));
    }

    /** Link de afiliado da empresa para uma página do Mercado Livre. Depois de uma recusa do site, não insiste. */
    String createMeliLink(UUID tenantId, String pageUrl) {
        StoreIntegration session = require(tenantId, Marketplace.MERCADO_LIVRE);
        if (session.getLastError() != null) {
            throw invalid("store-credentials", session.getLastError());
        }
        limiter.check("meli-create", tenantId.toString(), 60, Duration.ofHours(1));
        return use(session, c -> mercadoLivre.createLink(c, pageUrl));
    }

    /** Página pública do link de afiliado do Mercado Livre: não precisa de conta conectada. */
    StoreProduct findByLink(UUID tenantId, String link, String key) {
        limiter.check("meli-link", tenantId.toString(), 120, Duration.ofHours(1));
        try {
            return mercadoLivre.findByLink(link, key);
        } catch (StoreException ex) {
            throw translate(ex);
        }
    }

    /** O Mercado Livre não tem API: o teste é gerar o link de afiliado de um produto já cadastrado. */
    private void verify(UUID tenantId, Marketplace store, StoreCredentials credentials) {
        if (store != Marketplace.MERCADO_LIVRE) {
            client(store).verify(credentials);
            return;
        }
        mercadoLivre.createLink(credentials, sample(tenantId).getSourceUrl());
    }

    private Offer sample(UUID tenantId) {
        return offers.sample(tenantId, Marketplace.MERCADO_LIVRE)
                .filter(o -> MercadoLivreClient.isShareLink(o.getProductUrl()))
                .orElseThrow(() -> invalid("sample-offer-required", "Crie antes uma oferta do Mercado Livre pela extensão, com o "
                        + "seu link meli.la: usamos ela para testar a conexão e ler a sua etiqueta de afiliado."));
    }

    /** A etiqueta sai do link que a própria empresa já usa. */
    private String meliTag(UUID tenantId) {
        try {
            return mercadoLivre.tagOf(sample(tenantId).getProductUrl()).orElseThrow(() -> invalid("affiliate-tag-not-found",
                    "Não encontrei a sua etiqueta de afiliado no link da oferta do Mercado Livre. Gere o link de novo pela extensão."));
        } catch (StoreException ex) {
            throw translate(ex);
        }
    }

    private static boolean validSecret(Marketplace store, String secret) {
        return store == Marketplace.MERCADO_LIVRE ? COOKIES.matcher(secret).matches()
                : secret.length() <= MAX_KEY_SECRET && VISIBLE_ASCII.matcher(secret).matches();
    }

    private static void requireStore(Marketplace store) {
        if (!STORES.contains(store)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Ainda não há integração com esta loja.");
        }
    }

    private <T> T use(StoreIntegration integration, Function<StoreCredentials, T> action) {
        StoreCredentials credentials = credentials(integration);
        try {
            return action.apply(credentials);
        } catch (StoreException ex) {
            if (ex.reason() == Reason.CREDENTIALS) {
                markFailed(integration, ex.getMessage());
            }
            throw translate(ex);
        }
    }

    private void markFailed(StoreIntegration used, String error) {
        tx.executeWithoutResult(status -> repository.findById(used.getId())
                // Se as credenciais foram trocadas durante a chamada, o erro já não vale.
                .filter(i -> i.getSecretEncrypted().equals(used.getSecretEncrypted()))
                .ifPresent(i -> i.failed(error)));
    }

    private StoreCredentials credentials(StoreIntegration i) {
        try {
            String secret = cipher.decrypt(i.getSecretEncrypted(), context(i.getTenantId(), i.getMarketplace()));
            return new StoreCredentials(i.getCredentialId(), secret, i.getCredentialVersion(), i.getPartnerTag());
        } catch (IllegalStateException ex) {
            log.error("Credencial da loja ilegível (CREDENTIALS_KEY mudou?): integração {}", i.getId());
            throw new BusinessException(HttpStatus.CONFLICT, "store-reconnect",
                    "Não foi possível ler as credenciais salvas. Informe a chave secreta de novo em Configurações → Lojas.");
        }
    }

    private StoreIntegration require(UUID tenantId, Marketplace store) {
        return repository.findByTenantIdAndMarketplace(tenantId, store).orElseThrow(() -> new BusinessException(
                HttpStatus.CONFLICT, "store-not-connected",
                "Conecte a sua conta " + (store == Marketplace.MERCADO_LIVRE ? "do " : "da ") + store.label()
                        + " em Configurações → Lojas."));
    }

    private StoreClient client(Marketplace store) {
        return switch (store) {
            case AMAZON -> amazon;
            case SHOPEE -> shopee;
            default -> throw new BusinessException(HttpStatus.NOT_FOUND, "not-found",
                    "Ainda não há busca de produtos nesta loja.");
        };
    }

    private static IntegrationResponse response(StoreIntegration i, boolean admin) {
        return new IntegrationResponse(i.getMarketplace(), i.getMarketplace().label(), true,
                admin ? i.getCredentialId() : null, i.getCredentialVersion(), i.getPartnerTag(), i.getLastError(),
                i.getVerifiedAt());
    }

    /** 401 fica reservado à sessão do painel; credencial recusada pela loja sai como 422. */
    static BusinessException translate(StoreException ex) {
        return switch (ex.reason()) {
            case CREDENTIALS -> invalid("store-credentials", ex.getMessage());
            case THROTTLED -> new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "store-throttled", ex.getMessage());
            case UNAVAILABLE -> new BusinessException(HttpStatus.BAD_GATEWAY, "store-unavailable", ex.getMessage());
        };
    }

    private static String context(UUID tenantId, Marketplace store) {
        return tenantId + ":" + store.name();
    }

    static String shorten(String title) {
        if (title.length() <= MAX_TITLE) {
            return title;
        }
        int space = title.lastIndexOf(' ', MAX_TITLE - 1);
        String cut = title.substring(0, space > MAX_TITLE / 2 ? space : MAX_TITLE - 1).stripTrailing();
        if (Character.isHighSurrogate(cut.charAt(cut.length() - 1))) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private static BusinessException invalid(String code, String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
