# Guia de corte: Aiven MySQL → Neon PostgreSQL (produção do RKF Bank)

| | |
|---|---|
| 🎯 **Para que serve** | tirar o RKF Bank do Aiven MySQL Free (desligado e **apagado em 21/12/2026**) e colocá-lo no **Neon** (PostgreSQL 17, plano Free, `aws-us-west-2`, a mesma região do Render/Oregon) |
| 🗄️ **Projeto no Neon** | `rkf-bank` (PostgreSQL 17), banco `rkfbank`, role `rkfbank` (criados pelo Kevin em 21/12) |
| 📎 **Decisão** | [`decisoes.md` → "Migração do MySQL para PostgreSQL"](decisoes.md): baseline novo, V1 a V15 reescritas. O destino mudou de Aiven PostgreSQL para Neon em 11/12 |
| 🔒 | nenhuma senha, URI ou `.env` neste arquivo, no Git, em PR ou em recado |

## Resposta curta: precisa copiar dados do MySQL?

**Não para subir.** O perfil `prod` usa só `classpath:db/migration` (V1 a V15, sem seed): o Flyway cria as 15 tabelas do zero num banco vazio e o `InicializadorAdmin` cria o ADMIN a partir de `ADMIN_CPF` + `ADMIN_SENHA` (idempotente). A imagem do perfil `prod` já é testada em CI contra um PostgreSQL vazio (job *Imagem da API no perfil prod (banco vazio)*). Os dados de demonstração **não** vêm de migração/seed em produção: são cadastros feitos pelo site. O que se perde sem copiar: os clientes/contas/lançamentos de teste que já existem no MySQL (banco simulado, sem cliente real). Copiar só vale se o Kevin quiser manter essas contas: veja a Parte 4 (opcional) e confirme antes que o MySQL do Aiven ainda responde (some hoje).

## O que muda no Render

Nomes lidos de `backend/src/main/resources/application-prod.properties` e `render.yaml`.

| Variável | Muda? | Valor novo (formato, sem segredo) |
|---|:-:|---|
| `DB_HOST` | **sim** | host **direto** do Neon: `ep-<nome>-<id>.us-west-2.aws.neon.tech` (sem `-pooler`; veja nota abaixo) |
| `DB_PORT` | **sim** | `5432` |
| `DB_NAME` | **sim** | `rkfbank` |
| `DB_USER` | **sim** | `rkfbank` |
| `DB_PASSWORD` | **sim** | a senha da role `rkfbank` (só o Kevin vê) |
| `DB_SSL_MODE` | **sim** | `require` (minúsculo; era `REQUIRED` no MySQL) |
| `DB_POOL` | não (opcional) | padrão 5; só mude se precisar |
| `SPRING_PROFILES_ACTIVE` | não | `prod` |
| `JWT_SEGREDO`, `CORS_ORIGENS`, `ADMIN_CPF`, `ADMIN_SENHA`, `SWAGGER_ATIVO` | **não** | iguais |
| Vercel (`API_URL`) | **não** | iguais |

A URL JDBC que o `application-prod.properties` monta sozinha é:
`jdbc:postgresql://${DB_HOST}:${DB_PORT}/${DB_NAME}?sslmode=${DB_SSL_MODE}`. **Não** cole URI pronta do Neon (`postgresql://...`) nem `channel_binding` em `DB_HOST`: cada pedaço vai na sua variável.

**Host direto x pooler:** no Neon, copie o host da opção *Direct connection* (desligue *Connection pooling* no painel de conexão). O pooler (PgBouncer, `-pooler` no host) atrapalha o Flyway (lock consultivo) e o Hibernate; a API já tem pool próprio (Hikari, 5).

**Cold start:** o Neon Free suspende o compute após ~5 min sem uso; a primeira conexão leva 1 a 3 s a mais. Somado ao sono de 15 min do Render, a primeira chamada do dia continua lenta (~1 min). O Hikari reconecta sozinho.

## Contas que dependem de variáveis

| Conta | Variáveis | Como nasce |
|---|---|---|
| **ADMIN** | `ADMIN_CPF`, `ADMIN_SENHA` | `InicializadorAdmin` cria na subida se o banco ainda não tiver (login = CPF). Sem as duas variáveis: log "nenhum admin criado" |
| Contas da equipe (`EQUIPE_SENHA`) | — | **não existem em produção**: `application-prod.properties` zera `rkfbank.equipe.senha` e não carrega o seed `equipe` |
| Contas de visitante (Ana/Bruno) | — | só no perfil `visitante` (H2 local); não vão para produção |
| Clientes de demonstração | — | cadastrados pelo site; vazio no banco novo |

Como o ADMIN é criado pelas variáveis, **mantenha** `ADMIN_CPF`/`ADMIN_SENHA` do Render como estão: no banco novo o mesmo ADMIN nasce com a mesma senha.

## Passo a passo do corte

Quem faz: **Kevin** (Render, Neon, senhas). O Claude só prepara código/guia e confere logs.

| # | Onde | O que fazer | Pronto quando |
|:-:|---|---|---|
| 1 | Render | **Anotar** (print, fora do Git) os valores atuais de `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `DB_SSL_MODE`: é o rollback (enquanto o Aiven MySQL existir) | print salvo |
| 2 | Neon | No projeto `rkf-bank`, *Connect* → desligar *Connection pooling* → anotar host direto, banco `rkfbank`, role `rkfbank`, senha | valores à mão |
| 3 | GitHub | `develop` já com o PR #121 (PostgreSQL) e o PR `develop → main` mergeado **por Kevin/Renan** (ou conforme autorização expressa do Kevin) | `main` com a migração |
| 4 | Render | *Environment*: trocar `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` e `DB_SSL_MODE=require`. Se o deploy da `main` já saiu com MySQL antigo falhando, tudo bem: o próximo é o que vale | variáveis salvas |
| 5 | Render | *Manual Deploy → Deploy latest commit* (ou *Clear build cache & deploy*) | deploy *Live* |
| 6 | Navegador | `https://rkfbank-api-zncu.onrender.com/actuator/health` → `{"status":"UP"}` (espere até ~1 min) | `UP` |
| 7 | Neon | *SQL Editor*: `SELECT version, description FROM flyway_schema_history ORDER BY installed_rank;` → 15 linhas (V1 a V15) e `SELECT login, perfil FROM tb_usuario;` → o ADMIN | 15 migrações + ADMIN |

## Validação em produção

1. `/actuator/health` → `UP`.
2. No site (`https://rkfbank.vercel.app`): cadastrar um cliente novo (ViaCEP) e entrar com ele.
3. Depósito pequeno e transferência entre duas contas suas: saldos e extrato coerentes.
4. Entrar como ADMIN: `GET /admin/conciliacao` vazio.
5. Logs do Render sem `ERROR` (procure `flyway`, `HikariPool`, `SSL`).

## Parte 4 (opcional): copiar os dados antigos do MySQL

Só se o MySQL do Aiven ainda estiver de pé e o Kevin quiser manter as contas existentes. Ensaio e script já existem: `scripts/converter-dump-mysql-para-postgres.mjs`.

1. `mysqldump` só leitura, só dados, das tabelas `tb_endereco tb_cliente tb_usuario tb_conta tb_lancamento` (opções `--no-create-info --complete-insert --skip-extended-insert --hex-blob --skip-add-locks --skip-disable-keys --no-tablespaces --skip-triggers --compact --result-file=...`; use `--result-file`, não `>`, no PowerShell).
2. `node scripts/converter-dump-mysql-para-postgres.mjs dados-mysql.sql > dados-postgres.sql` (para com erro se achar algo desconhecido).
3. Suspender a API no Render; no Neon: `DELETE FROM tb_usuario WHERE cliente_id IS NULL;` (tira o ADMIN que a API criou; o dump traz o mesmo) e `psql "host=<HOST_NEON> dbname=rkfbank user=rkfbank sslmode=require" -v ON_ERROR_STOP=1 -f dados-postgres.sql` (senha digitada no terminal; o arquivo é uma transação só).
4. Conferir nos dois bancos: contagens por tabela, `SUM(saldo)` de `tb_conta`, `SUM(valor)` de `tb_lancamento`, e 0 linhas na consulta saldo x extrato.
5. *Resume Service* no Render.

Não vão na cópia, de propósito: `tb_idempotencia`, `tb_refresh_token`, `tb_tentativa_login`, `tb_shedlock`, `flyway_schema_history`.

## Rollback (enquanto o MySQL do Aiven existir, até 21/12/2026)

Devolver as seis variáveis `DB_*` aos valores do print do passo 1 (`DB_SSL_MODE=REQUIRED`) e fazer *Redeploy* do último deploy anterior ao corte (imagem com MySQL). Depois de 21/12 o rollback para o MySQL não existe: o caminho é consertar o Neon.

## Depois do corte

- Atualizar `backend/README_DEPLOY.md` (e `planing/prompt-renan-aiven-postgresql.md`, que ainda fala em Aiven PostgreSQL: o Renan pode seguir o mesmo caminho com o projeto dele no Neon) com a data real e o nome do projeto Neon.
- `.equipe/` ainda cita `docker exec rkfbank-mysql mysql ...` e `MYSQL_*`: trocar por `docker exec rkfbank-postgres psql -U "$POSTGRES_USER" "$POSTGRES_DB"` e `POSTGRES_*`.
- `.env` local: trocar `MYSQL_*` por `POSTGRES_*` (copie do `.env.example`) e `docker compose down -v && docker compose up -d`.
- CI e Docker local não usam SSL: `DB_SSL_MODE=disable`. Em produção sempre `require`.

## Se der errado

| Sintoma no log do Render | Causa provável | O que fazer |
|---|---|---|
| `password authentication failed` | usuário/senha errados | rever `DB_USER`/`DB_PASSWORD` (sem espaço no fim) |
| `Connection refused` / `timed out` | host/porta errados, ou compute do Neon acordando | tentar de novo; conferir o host direto |
| `SSL error` / `sslmode` inválido | `DB_SSL_MODE` em maiúsculo ou vazio | `require`, minúsculo |
| `Unable to acquire lock`/erro do Flyway com `-pooler` | host do pooler | usar o host direto (sem `-pooler`) |
| `Schema-validation: wrong column type` | imagem antiga contra PostgreSQL | confirmar que o deploy é do commit novo |
| `duplicate key ... uk_usuario_login` na importação | faltou o `DELETE ... cliente_id IS NULL` | rodar o `DELETE` e importar de novo |
