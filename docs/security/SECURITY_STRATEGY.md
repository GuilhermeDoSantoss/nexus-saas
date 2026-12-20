# Estratégia de segurança

> **Summary (EN):** Security strategy for a multi-tenant SaaS: layered tenant isolation
> (membership validation + PostgreSQL RLS), server-side sessions for browsers, validated JWTs for
> integrations, deny-by-default contextual RBAC, payment activation only on authenticated
> provider confirmation, and a DevSecOps pipeline. Controls are designed, not yet implemented.

Status: **estratégia definida; nenhum controle implementado ou testado.**
Regras operacionais: [`.junie/guidelines_security.md`](../../.junie/guidelines_security.md).
Modelo de ameaças: [`threat-model/`](threat-model/README.md).

## 1. Objetivos de segurança, em ordem de prioridade

1. Nenhum tenant lê ou altera dados de outro.
2. Nenhuma identidade executa ação além do seu papel no tenant.
3. Nenhum plano é ativado sem confirmação financeira verificada pelo backend.
4. Nenhuma credencial, token ou dado de cartão é exposto, persistido ou registrado.
5. O abuso de um tenant não degrada os demais.

## 2. Defesa em profundidade

| Camada | Controle | Decisão |
|---|---|---|
| Borda | TLS (proxy), headers de segurança, CSP, limite de corpo, rate limiting | ADR-010, ADR-011 |
| Autenticação | OIDC no Keycloak; sessão `HttpOnly` no BFF; JWT validado na API | ADR-004 |
| Sessão | Rotação do id no login, `SameSite=Lax`, CSRF em mutações, logout no provedor | ADR-004 |
| Contexto de tenant | Tenant da rota validado contra membership ativa; `404` para o que não é do principal | ADR-005 |
| Autorização | Matriz de permissões deny-by-default + política por recurso, na aplicação | ADR-005 |
| Persistência | RLS forçado, roles segregadas, foreign keys compostas, SQL parametrizado | ADR-002, ADR-003 |
| Consistência | Locks, versão otimista, idempotência persistida | ADR-006 |
| Financeiro | Valor definido no backend, confirmação por consulta autenticada, estados que não regridem | ADR-007 |
| Rastreabilidade | Auditoria append-only; logs com correlação e redação | ADR-011 |
| Cadeia de suprimentos | Dependency locking, SBOM, scanners, imagens por digest | ADR-000 |

## 3. Gestão de segredos

- Nenhum segredo no repositório. `.env.example` contém apenas nomes e valores fictícios.
- Segredos chegam por variável de ambiente: credenciais das roles do banco, segredo do client do
  BFF, token do provedor de pagamento.
- Segredos de desenvolvimento do realm do Keycloak são gerados localmente ou claramente
  marcados como exclusivos de desenvolvimento, nunca reutilizados.
- Gitleaks em pre-commit (opcional) e no CI (obrigatório). Segredo vazado é tratado como
  comprometido: rotação, não apenas remoção do histórico.

## 4. Dados sensíveis

| Dado | Tratamento |
|---|---|
| Senhas | Nunca chegam ao Nexus (ficam no Keycloak) |
| Tokens OIDC | Somente no servidor, na sessão; nunca em log, auditoria ou resposta |
| Token de convite | Gerado com CSPRNG; apenas o hash é persistido; nunca em log |
| Dados de cartão | Protegidos no navegador pelo mecanismo do provedor; não persistidos; não registrados |
| E-mail e nome | Mínimo necessário; fora de labels de métricas; fora de metadados de auditoria quando dispensável |
| Identificadores de tenant | Permitidos em logs e traces; proibidos como label de métrica |

Não se alega conformidade com PCI DSS, LGPD ou qualquer certificação. O que existe é um conjunto
de controles técnicos documentados e suas limitações.

## 5. DevSecOps

| Controle | Ferramenta | Gate |
|---|---|---|
| Análise estática | CodeQL (Java e JavaScript) | Bloqueia em severidade alta ou crítica |
| Segredos | Gitleaks | Bloqueia em qualquer achado |
| Vulnerabilidades em dependências e imagens | Trivy | Bloqueia em alta ou crítica com correção disponível |
| Inventário | CycloneDX SBOM | Publicado como artefato |
| Deriva de dependências | Gradle Dependency Locking, `package-lock.json` | Diferença visível no PR |
| Configuração | Revisão de Dockerfile, Compose e headers | Checklist de review |

Exceções a um gate são registradas com justificativa, responsável e prazo. Nunca silenciosas.

## 6. Testes adversariais

Executados somente em ambientes próprios e autorizados (local e CI). Cobrem os cenários da
[estratégia de testes](../testing/TEST_STRATEGY.md#4-suítes-obrigatórias-por-capacidade), com
ênfase em: acesso cruzado entre tenants, IDOR dentro do tenant, escalada de papel, CSRF, JWT
adulterado, notificação financeira forjada, manipulação de valor, reutilização de chave de
idempotência e abuso de quota por concorrência.

## 7. Classificação e resposta

| Severidade | Critério | Ação |
|---|---|---|
| BLOCKER | Vazamento cross-tenant, ativação sem pagamento, bypass de autenticação | Interrompe a entrega até a correção |
| CRITICAL | Escalada de privilégio, IDOR, exposição de segredo | Corrigido antes da aprovação |
| HIGH | Controle ausente com exploração plausível | Corrigido na mesma capacidade |
| MEDIUM | Enfraquecimento de defesa em profundidade | Planejado com prazo |
| LOW | Higiene | Backlog |

Cada vulnerabilidade registra: descrição, causa, impacto, correção, evidência de validação e
risco residual.

## 8. Riscos residuais conhecidos nesta data

| Risco | Situação |
|---|---|
| Integração com o provedor de pagamento não verificada na documentação oficial | Aberto — bloqueia a implementação do adapter |
| Estorno e chargeback sem tratamento automatizado | Aceito para o P0; impede declarar prontidão financeira para produção |
| Sessão em memória | Aceito para o P0 com instância única |
| Funções `SECURITY DEFINER` como superfície sensível | Mitigado por escopo mínimo, revisão dedicada e testes |
| Licença FSL do Liquibase 5 | Registrado; sem impacto identificado para uso interno |
| Dependência de majors recentes (JUnit 6, Testcontainers 2, Jackson 3) | A validar no primeiro build |
