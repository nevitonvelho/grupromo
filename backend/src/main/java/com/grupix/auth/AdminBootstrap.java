package com.grupix.auth;

import com.grupix.user.Role;
import com.grupix.user.User;
import com.grupix.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cria o primeiro SUPER_ADMIN a partir de GRUPIX_ADMIN_EMAIL / GRUPIX_ADMIN_PASSWORD,
 * apenas se ainda não existir nenhum. Sem as variáveis, nada é criado.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder,
                          @Value("${grupix.bootstrap.admin-email:}") String email,
                          @Value("${grupix.bootstrap.admin-password:}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.email = email;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank() || users.existsByRole(Role.SUPER_ADMIN)) {
            return;
        }
        if (password.length() < 12) {
            log.warn("GRUPIX_ADMIN_PASSWORD precisa de ao menos 12 caracteres; SUPER_ADMIN não foi criado");
            return;
        }
        if (users.existsByEmail(User.normalizeEmail(email))) {
            log.warn("GRUPIX_ADMIN_EMAIL já pertence a um usuário de cliente; SUPER_ADMIN não foi criado");
            return;
        }
        users.save(new User(null, "Administrador Grupromo", email, passwordEncoder.encode(password), Role.SUPER_ADMIN));
        log.info("SUPER_ADMIN inicial criado");
    }
}
