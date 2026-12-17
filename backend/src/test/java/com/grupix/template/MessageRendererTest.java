package com.grupix.template;

import static org.assertj.core.api.Assertions.assertThat;

import com.grupix.template.MessageRenderer.OfferData;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MessageRendererTest {

    static final String TEMPLATE = """
            🔥 *OFERTA*

            *{titulo}*

            De ~R$ {preco_original}~
            Por *R$ {preco_promocional}*
            📉 {desconto}% de desconto

            🎟️ Cupom: *{cupom}*

            🛒 {link}""";

    @Test
    void replacesVariablesWithBrazilianPriceFormat() {
        String text = MessageRenderer.render(TEMPLATE, new OfferData("Notebook", null, new BigDecimal("4599.9"),
                new BigDecimal("3299"), 28, "NOTE10", "https://loja.com/n", "Amazon", null));
        assertThat(text).isEqualTo("""
                🔥 *OFERTA*

                *Notebook*

                De ~R$ 4.599,90~
                Por *R$ 3.299,00*
                📉 28% de desconto

                🎟️ Cupom: *NOTE10*

                🛒 https://loja.com/n""");
    }

    @Test
    void omitsLinesWhoseVariablesHaveNoValueAndCollapsesBlankLines() {
        String text = MessageRenderer.render(TEMPLATE, new OfferData("Caneca", null, null, new BigDecimal("19.9"),
                null, " ", "https://loja.com/c", null, null));
        assertThat(text).isEqualTo("""
                🔥 *OFERTA*

                *Caneca*

                Por *R$ 19,90*

                🛒 https://loja.com/c""");
    }

    @Test
    void keepsUnknownVariablesAndReportsThem() {
        assertThat(MessageRenderer.render("Oi {nome} {titulo}", new OfferData("X", null, null, BigDecimal.ONE,
                null, null, "https://a.b", null, null))).isEqualTo("Oi {nome} X");
        assertThat(MessageRenderer.unknownVariables("{titulo} {nome} {preco} {link}")).containsExactly("nome", "preco");
    }

    @Test
    void valuesContainingSpecialCharactersAreInsertedLiterally() {
        assertThat(MessageRenderer.render("{titulo}", new OfferData("Promo $1 \\ {link}", null, null, BigDecimal.ONE,
                null, null, "https://a.b", null, null))).isEqualTo("Promo $1 \\ {link}");
    }
}
