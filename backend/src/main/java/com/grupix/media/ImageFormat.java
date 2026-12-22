package com.grupix.media;

/** Como a imagem da oferta é enviada. O WhatsApp corta no balão as imagens muito altas ou largas. */
public enum ImageFormat {
    /** Quadrada, com o produto inteiro e fundo branco nas sobras. */
    SQUARE_FIT,
    /** Quadrada, preenchida pelo centro da imagem (corta as bordas). */
    SQUARE_CROP,
    /** Como veio da loja. */
    ORIGINAL
}
