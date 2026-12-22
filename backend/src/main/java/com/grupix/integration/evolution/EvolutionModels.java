package com.grupix.integration.evolution;

/** Modelos de resposta da Evolution API já traduzidos para o vocabulário do Grupromo. */
public final class EvolutionModels {

    private EvolutionModels() {
    }

    /** Estado de conexão reportado pela Evolution ("open", "connecting", "close"). */
    public enum ConnectionState {
        OPEN, CONNECTING, CLOSE, UNKNOWN;

        public static ConnectionState parse(String value) {
            if (value == null) {
                return UNKNOWN;
            }
            return switch (value.toLowerCase()) {
                case "open" -> OPEN;
                case "connecting" -> CONNECTING;
                case "close", "closed" -> CLOSE;
                default -> UNKNOWN;
            };
        }
    }

    /**
     * Resultado de uma solicitação de conexão: um QR Code (imagem PNG em data URI) e/ou código
     * de pareamento, ou a indicação de que a instância já está conectada.
     */
    public record ConnectResult(String qrCodeDataUri, String pairingCode, ConnectionState state) {

        public boolean alreadyConnected() {
            return state == ConnectionState.OPEN;
        }
    }

    /** Dados da instância na Evolution. {@code ownerJid} é o número conectado (ex.: 5511...@s.whatsapp.net). */
    public record InstanceInfo(ConnectionState state, String ownerJid, String profileName,
                               Integer disconnectionReasonCode) {
    }

    /** Papel de um participante no grupo. */
    public enum GroupRole {
        MEMBER, ADMIN, SUPERADMIN;

        public static GroupRole parse(String value) {
            if (value == null) {
                return MEMBER;
            }
            return switch (value.toLowerCase()) {
                case "admin" -> ADMIN;
                case "superadmin" -> SUPERADMIN;
                default -> MEMBER;
            };
        }
    }

    /**
     * Grupo do WhatsApp. Campos ausentes no evento de origem vêm {@code null} (webhooks de
     * atualização trazem só o que mudou).
     *
     * @param adminsByPhone telefone → papel dos administradores; {@code null} se os participantes
     *                      não foram consultados
     */
    public record GroupInfo(String jid, String subject, Integer size, Boolean announce,
                            java.util.Map<String, GroupRole> adminsByPhone) {

        /** Papel de um número no grupo, se os participantes forem conhecidos. */
        public GroupRole roleOf(String phone) {
            if (adminsByPhone == null || phone == null) {
                return GroupRole.MEMBER;
            }
            return adminsByPhone.getOrDefault(phone, GroupRole.MEMBER);
        }
    }

    /**
     * Participantes de um grupo no momento da consulta.
     *
     * @param complete falso se algum participante veio sem telefone (só LID): quem não aparece pode estar no grupo
     */
    public record GroupMembers(java.util.Map<String, GroupRole> rolesByPhone, boolean complete, int size) {
    }

    /** Extrai o número de telefone de um JID do WhatsApp. */
    public static String phoneFromJid(String jid) {
        if (jid == null || jid.isBlank()) {
            return null;
        }
        String user = jid.contains("@") ? jid.substring(0, jid.indexOf('@')) : jid;
        if (user.contains(":")) {
            user = user.substring(0, user.indexOf(':'));
        }
        return user.isBlank() ? null : user;
    }
}
