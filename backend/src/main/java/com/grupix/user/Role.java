package com.grupix.user;

/** Papéis de acesso. */
public enum Role {
    /** Administrador da plataforma Grupromo (sem tenant). */
    SUPER_ADMIN,
    /** Administrador da conta do cliente: gerencia usuários e configurações. */
    TENANT_ADMIN,
    /** Usuário operacional da conta do cliente. */
    TENANT_USER
}
