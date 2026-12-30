package com.grupix.campaign.worker;

import com.grupix.offer.OfferService;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Tira das campanhas os cupons que passaram da validade. */
@Component
@WorkerRole
public class CouponExpirer {

    private static final Logger log = LoggerFactory.getLogger(CouponExpirer.class);

    private final OfferService offers;

    public CouponExpirer(OfferService offers) {
        this.offers = offers;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT15S")
    public void tick() {
        int expired = offers.expireCoupons(Instant.now());
        if (expired > 0) {
            log.info("{} cupons vencidos saíram das campanhas", expired);
        }
    }
}
