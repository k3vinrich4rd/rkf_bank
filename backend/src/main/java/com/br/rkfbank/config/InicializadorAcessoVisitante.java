package com.br.rkfbank.config;

import com.br.rkfbank.services.UsuarioService;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

// Da a senha publica a Ana e ao Bruno na subida, para o hash BCrypt nao ficar escrito no seed (SonarQube S8215).
// So existe no perfil visitante (H2 em memoria): em producao este componente nem e criado.
@Component
@Profile("visitante")
public class InicializadorAcessoVisitante implements ApplicationRunner {

    // Publica de proposito: esta no VISITANTES.md e no exemplo do Swagger.
    private static final String SENHA_PUBLICA = "Visitante@2026";

    // Ids fixos do afterMigrate__dados_visitantes.sql: Ana (Origem) e Bruno (Destino).
    private static final List<UUID> CLIENTES_VISITANTES = List.of(
            UUID.fromString("a0000000-0000-4000-8000-000000000112"),
            UUID.fromString("a0000000-0000-4000-8000-000000000122"));

    private final UsuarioService usuarioService;

    public InicializadorAcessoVisitante(UsuarioService usuarioService) {
        this.usuarioService = usuarioService;
    }

    @Override
    public void run(ApplicationArguments args) {
        CLIENTES_VISITANTES.forEach(id -> usuarioService.garantirAcessoDaEquipe(id, SENHA_PUBLICA));
    }
}
