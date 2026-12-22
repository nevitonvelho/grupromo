package com.grupix.campaign.worker;

import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Escolhe ofertas "sortidas": evita produtos parecidos perto um do outro e distribui as lojas na proporção em
 * que aparecem na fila. Em empate, vale a ordem recebida. O resultado é sempre o mesmo para a mesma entrada.
 */
final class OfferMixer {

    /** Quantas ofertas anteriores influenciam a próxima escolha. */
    static final int MEMORY = 4;
    /** Só as primeiras da fila são comparadas entre si (o custo cresce com o quadrado). */
    private static final int MAX_POOL = 300;

    private static final Set<String> IGNORED = Set.of("de", "da", "do", "das", "dos", "para", "com", "sem", "por", "em",
            "no", "na", "nos", "nas", "e", "a", "o", "as", "os", "un", "kit", "novo", "nova", "original", "oferta",
            "promocao", "smart", "aparelho", "maquina", "conjunto", "cor", "preto", "preta", "branco", "branca",
            "litro", "ml", "kg", "cm", "mm", "cc", "hp", "metro", "volt", "bivolt", "profissional", "rural");
    private static final Map<String, String> SYNONYMS = Map.of("refrigerador", "geladeira", "lavadora", "lavar",
            "televisao", "tv", "televisor", "tv", "celular", "smartphone", "tenis", "sapato", "bota", "botina",
            "airfryer", "fritadeira", "fone", "headphone", "headset", "headphone");

    private record Item(Offer offer, String head, Set<String> words) {

        static Item of(Offer offer) {
            Set<String> words = keywords(offer.getTitle());
            return new Item(offer, words.isEmpty() ? "" : words.iterator().next(), words);
        }
    }

    private OfferMixer() {
    }

    /** Até {@code limit} ofertas de {@code pool}, considerando as já publicadas ({@code recent}, da mais antiga à mais nova). */
    static List<Offer> pick(List<Offer> pool, List<Offer> recent, int limit) {
        List<Item> left = new ArrayList<>(pool.stream().limit(Math.max(MAX_POOL, limit)).map(Item::of).toList());
        List<Item> previous = new ArrayList<>(recent.stream().map(Item::of).toList());
        int total = left.size();
        Map<Marketplace, Integer> count = new EnumMap<>(Marketplace.class);
        Map<Marketplace, Integer> picked = new EnumMap<>(Marketplace.class);
        left.forEach(i -> count.merge(i.offer().getMarketplace(), 1, Integer::sum));
        // Quantos parecidos ainda restam: os grupos maiores saem antes, para não sobrarem juntos no fim.
        int[][] similar = new int[total][total];
        List<Integer> index = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            index.add(i);
            for (int j = 0; j < i; j++) {
                similar[i][j] = similar[j][i] = similarity(left.get(i), left.get(j)) == 2 ? 1 : 0;
            }
        }
        List<Offer> result = new ArrayList<>();
        while (!left.isEmpty() && result.size() < limit) {
            int best = 0;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < left.size(); i++) {
                Item item = left.get(i);
                Marketplace store = item.offer().getMarketplace();
                double score = 0;
                for (int d = 1; d <= MEMORY && d <= previous.size(); d++) {
                    score -= new int[] {0, 4, 16}[similarity(item, previous.get(previous.size() - d))] * (MEMORY + 1 - d);
                }
                // Atraso da loja em relação à proporção dela na fila.
                score += 4 * ((double) count.get(store) / total * (result.size() + 1) - picked.getOrDefault(store, 0));
                if (!previous.isEmpty() && previous.getLast().offer().getMarketplace() == store) {
                    score -= 1;
                }
                int row = index.get(i);
                score += 0.5 * index.stream().mapToInt(k -> similar[row][k]).sum();
                if (score > bestScore + 1e-9) {
                    bestScore = score;
                    best = i;
                }
            }
            Item chosen = left.remove(best);
            index.remove(best);
            previous.add(chosen);
            picked.merge(chosen.offer().getMarketplace(), 1, Integer::sum);
            result.add(chosen.offer());
        }
        return result;
    }

    /** 0 = diferentes; 1 = algo em comum (ex.: mesma marca e cor); 2 = mesmo tipo de produto. */
    static int similarity(String a, String b) {
        Set<String> wa = keywords(a);
        Set<String> wb = keywords(b);
        return similarity(wa, wb, wa.isEmpty() ? "" : wa.iterator().next(), wb.isEmpty() ? "" : wb.iterator().next());
    }

    private static int similarity(Item a, Item b) {
        return similarity(a.words(), b.words(), a.head(), b.head());
    }

    private static int similarity(Set<String> a, Set<String> b, String headA, String headB) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        long common = a.stream().filter(b::contains).count();
        if (b.contains(headA) && a.contains(headB) || common >= 3 || common >= 2 && common * 2 >= Math.min(a.size(), b.size())) {
            return 2;
        }
        return common >= 2 ? 1 : 0;
    }

    /** Palavras do título que dizem o que é o produto, sem acentos, números, medidas e plurais. */
    private static Set<String> keywords(String title) {
        String plain = Normalizer.normalize(title, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        Set<String> result = new LinkedHashSet<>();
        for (String w : plain.split("[^a-z0-9]+")) {
            String word = w.length() > 4 && w.endsWith("s") ? w.substring(0, w.length() - 1) : w;
            word = SYNONYMS.getOrDefault(word, word);
            if (word.length() >= 2 && !word.matches(".*\\d.*") && !IGNORED.contains(word)) {
                result.add(word);
            }
        }
        return result;
    }
}
