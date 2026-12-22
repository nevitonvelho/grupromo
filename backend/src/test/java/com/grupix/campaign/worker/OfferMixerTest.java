package com.grupix.campaign.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferStatus;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class OfferMixerTest {

    private static Offer offer(Marketplace store, String title) {
        Offer o = new Offer(UUID.randomUUID(), null);
        o.update(title, null, null, BigDecimal.TEN, null, "https://x.com", store, null, null, OfferStatus.ACTIVE);
        return o;
    }

    @Test
    void recognizesTheSameKindOfProduct() {
        assertThat(OfferMixer.similarity("Motosserra a Gasolina Vulcan VSL550 55cc de 3 HP com Sabre de 18\"",
                "Motosserra Gasolina Husqvarna 450-ii 50,2cc Sabre 18 36 Den Laranja")).isEqualTo(2);
        assertThat(OfferMixer.similarity("Aparelho Eletrificador Forte Cerca Rural St 300km Animais Grandes Sentinela",
                "Eletrificador Solar Cerca Elétrica Rural 50km Com Bateria")).isEqualTo(2);
        assertThat(OfferMixer.similarity("Refrigerador Panasonic 407l Titanio", "Geladeira Electrolux Cycle Defrost 260L"))
                .isEqualTo(2);
        assertThat(OfferMixer.similarity("Máquina de Lavar Electrolux 13kg Cesto Inox LDA13 Branco",
                "Lavadora De Roupas Midea Wave Agitator 13kg Branca 127v")).isEqualTo(2);
        assertThat(OfferMixer.similarity("Canivete Inox Pica Fumo", "Sal Mineral Fosbovi - Pronto Uso 30kg")).isZero();
    }

    @Test
    void spreadsSimilarProductsAndStores() {
        // Como o cliente cadastra: várias do mesmo produto numa loja, depois as mesmas em outra
        List<Offer> queue = new ArrayList<>();
        for (Marketplace store : List.of(Marketplace.SHOPEE, Marketplace.MERCADO_LIVRE)) {
            for (String product : List.of("Eletrificador de Cerca", "Motosserra a Gasolina", "Botina Masculina")) {
                for (String brand : List.of("Vulcan", "Zebu", "Titan")) {
                    queue.add(offer(store, product + " " + brand));
                }
            }
        }
        List<Offer> mixed = OfferMixer.pick(queue, List.of(), 100);
        assertThat(mixed).containsExactlyInAnyOrderElementsOf(queue);
        assertNoNeighbors(mixed);
        int sameStore = 0;
        for (int i = 1; i < mixed.size(); i++) {
            sameStore += mixed.get(i).getMarketplace() == mixed.get(i - 1).getMarketplace() ? 1 : 0;
        }
        assertThat(sameStore).isLessThanOrEqualTo(4);

        // Continua sortido entre uma rodada e outra
        List<Offer> first = OfferMixer.pick(queue, List.of(), 5);
        List<Offer> rest = queue.stream().filter(o -> !first.contains(o)).toList();
        assertNoNeighbors(Stream.concat(first.stream(), OfferMixer.pick(rest, first, 5).stream()).toList());
    }

    @Test
    void keepsOrderWhenThereIsNothingToSpread() {
        List<Offer> queue = List.of(offer(Marketplace.AMAZON, "Canivete"), offer(Marketplace.AMAZON, "Chapéu"),
                offer(Marketplace.AMAZON, "Teteira"));
        assertThat(OfferMixer.pick(queue, List.of(), 2)).containsExactlyElementsOf(queue.subList(0, 2));
    }

    private static void assertNoNeighbors(List<Offer> list) {
        for (int i = 1; i < list.size(); i++) {
            assertThat(OfferMixer.similarity(list.get(i - 1).getTitle(), list.get(i).getTitle()))
                    .as(list.get(i - 1).getTitle() + " / " + list.get(i).getTitle()).isLessThan(2);
        }
    }
}
