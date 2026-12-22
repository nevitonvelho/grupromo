package com.grupix.group;

/** Configuração de um link que pode ser aplicada também aos grupos já criados. */
public enum GroupSetting {
    NAME("nome"), DESCRIPTION("descrição"), PICTURE("foto"), ONLY_ADMINS("só administradores enviam"),
    ONLY_ADMINS_EDIT("só administradores editam os dados"),
    MEMBERS_INVITE("quem adiciona pessoas e compartilha o convite");

    private final String label;

    GroupSetting(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
