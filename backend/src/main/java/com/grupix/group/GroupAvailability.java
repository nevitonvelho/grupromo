package com.grupix.group;

/** Se o Grupromo consegue publicar no grupo, considerando os números que participam dele. */
public enum GroupAvailability {
    /** Pelo menos um número participa do grupo e tem permissão para enviar mensagens. */
    AVAILABLE,
    /** O grupo só aceita mensagens de administradores e nenhum número da conta é administrador. */
    ADMINS_ONLY,
    /** Nenhum número da conta participa mais do grupo. */
    UNAVAILABLE
}
