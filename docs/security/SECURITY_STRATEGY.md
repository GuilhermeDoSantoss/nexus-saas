# Estratégia de segurança

> **Summary (EN):** Security strategy for a multi-tenant SaaS: layered tenant isolation
> (membership validation + PostgreSQL RLS), server-side sessions for browsers, validated JWTs for
> integrations, deny-by-default contextual RBAC, payment activation only on authenticated
> provider confirmation, and a DevSecOps pipeline. The controls of the current backend and of the web
> pages are implemented and tested, the checkout page and its dedicated policy included; the financial
> ones are proven with a simulated provider and with a local server that answers as the documentation of
> PagBank says. Nothing has been proven in the sandbox of the provider yet.

Status: **controles do backend atual implementados e testados** (prova de cada um no modelo de
ameaças), inclusive a política de conteúdo das páginas (`WEB-01`) e os controles financeiros, estes
**sem nenhum provedor homologado**: o simulado e o adaptador do PagBank, que só aceita o sandbox
([pagamentos](../architecture/PAYMENTS.md), seções 2.7 a 2.9). A página de contratação e a política dedicada dela existem
(`WEB-09`). **Ainda não existe:** o desafio 3DS do débito na página; no backend, o débito vem desligado (`PAY-09`).
Regras operacionais: [`.junie/guidelines_security.md`](../../.junie/guidelines_security.md).
Modelo de ameaças: [`threat-model/`](threat-model/README.md).

## 1. Objetivos de segurança, em ordem de prioridade

1. Nenhum tenant lê ou altera dados de outro.
2. Nenhuma identidade executa ação além do seu papel no tenant.
3. Nenhum plano é ativado sem confirmação financeira verificada pelo backend.
4. Nenhuma credencial, token, dado de cartão ou dado pessoal do pagador informado no checkout é
   exposto, persistido ou registrado.
5. O abuso de um tenant não degrada os demais.

## 2. Defesa em profundidade

| Camada | Controle | Decisão |
|---|---|---|
| Borda | TLS (proxy), headers de segurança, CSP estrita em todas as rotas e política dedicada e mínima somente na rota de checkout (`GOV-20`), limite de corpo, rate limiting | ADR-010, ADR-007, ADR-011 |
| Autenticação | OIDC no Keycloak; sessão `HttpOnly` no BFF; JWT validado na API | ADR-004 |
| Sessão | Rotação do id no login, `SameSite=Lax`, CSRF em mutações, logout no provedor | ADR-004 |
| Contexto de tenant | Tenant da rota validado contra membership ativa; `404` para o que não é do principal; organização `SUSPENDED` nega toda operação de negócio, leitura ou mutação, com `403` e `code` específico (`GOV-15`) | ADR-005 |
| Autorização | Matriz de permissões deny-by-default + política por recurso, na aplicação | ADR-005 |
| Persistência | RLS forçado, roles segregadas, foreign keys compostas, SQL parametrizado | ADR-002, ADR-003 |
| Consistência | Locks, versão otimista, idempotência persistida | ADR-006 |
| Financeiro | Valor definido no backend, confirmação por consulta autenticada, estados que não regridem | ADR-007 |
| Rastreabilidade | Auditoria append-only; logs com correlação e redação | ADR-011 |
| Cadeia de suprimentos | Dependency locking, SBOM, scanners, imagens por digest | ADR-000 |

**Política de conteúdo do checkout (decisão `GOV-20`, 2026-12-20).** A política restritiva é
preservada. Somente a rota de checkout recebe uma política dedicada e mínima; as demais rotas
mantêm `default-src 'self'` (as páginas entregues depois usam uma mais estrita, `default-src 'none'` com
cada origem liberada por diretiva; [limitação de taxa e headers](RATE_LIMITING.md), seção 7). Não se usa
fonte curinga (`*` ou esquema isolado), `'unsafe-inline'`
nem `'unsafe-eval'` como solução genérica para integrar o checkout. Cada origem do provedor é
listada explicitamente, por diretiva (`script-src`, `connect-src`, `frame-src`, `form-action`),
e somente a partir do que a documentação oficial afirma. Hoje ela confirma uma origem
(`https://assets.pagseguro.com.br`, script do SDK); as origens de conexão, de quadros e de
formulário do desafio 3DS não estão documentadas e serão observadas em sandbox, com a política
em modo somente-relatório, antes de serem impostas. Para o Pix e o cartão de crédito a política
**está implementada** (`WEB-09`): libera o arquivo da biblioteca, e não o host, só em `/checkout` e
só quando o provedor em uso precisa dela. Com o débito ligado (`PAY-09`, desligado por padrão e só contra
o ambiente de testes), ela vai em modo somente-relatório, para mostrar as origens do desafio; seguem
impostos `object-src`, `frame-ancestors` e `base-uri`, todos `'none'`. O
detalhe, as referências e o conflito com a orientação do provedor estão no
[ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 11, e no
[ADR-010](../adr/ADR-010-framework-free-frontend.md).

## 3. Gestão de segredos

- Nenhum segredo no repositório. `.env.example` contém apenas nomes e valores fictícios.
- Segredos chegam por variável de ambiente: credenciais das roles do banco, segredo do client do
  BFF, token do provedor de pagamento.
- Segredos de desenvolvimento do realm do Keycloak são gerados localmente ou claramente
  marcados como exclusivos de desenvolvimento, nunca reutilizados.
- Gitleaks no gate pré-push e no CI. Segredo vazado é tratado como
  comprometido: rotação, não apenas remoção do histórico.

## 4. Dados sensíveis

| Dado | Tratamento |
|---|---|
| Senhas | Nunca chegam ao Nexus (ficam no Keycloak) |
| Tokens OIDC | Somente no servidor, na sessão; nunca em log, auditoria ou resposta |
| Token de convite | Gerado com CSPRNG; apenas o hash é persistido; nunca em log |
| Dados de cartão | Protegidos no navegador pelo mecanismo do provedor; não persistidos; não registrados |
| Dados do pagador informados no checkout (documento, nome, e-mail, telefone, endereço de cobrança) | Minimização (`GOV-19`): coletados somente quando o contrato do provedor exige para o meio de pagamento escolhido; repassados ao provedor; **não persistidos**; nunca em log, auditoria, métrica, trace, Problem Details ou mensagem de erro; se reapresentados, somente mascarados. O payload bruto do provedor, que devolve esses dados, não é persistido nem registrado. Detalhe por campo no [ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 10 |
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
Para imagens de terceiros, a exceção é uma declaração OpenVEX por vulnerabilidade, presa ao digest
fixado, com a evidência no próprio texto (`infra/security/vex/`): o responsável é quem mantém a
triagem (`SEC-04`), e o prazo é a próxima mudança de digest ou 30 dias, o que vier primeiro, quando
a declaração é refeita ou removida ([triagem](../architecture/STACK.md), seção 7.6).

## 6. Testes adversariais

Executados somente em ambientes próprios e autorizados (local e CI). Cobrem os cenários da
[estratégia de testes](../testing/TEST_STRATEGY.md#4-suítes-obrigatórias-por-capacidade), com
ênfase em: acesso cruzado entre tenants, IDOR dentro do tenant, escalada de papel, CSRF, JWT
adulterado, notificação financeira forjada, manipulação de valor, reutilização de chave de
idempotência e abuso de quota por concorrência.

Além das suítes, a [campanha adversarial](ADVERSARIAL_CAMPAIGN.md) ataca a aplicação montada, com o
provedor de identidade real (`scripts/adversarial-campaign.sh`). Achados viram correção com teste
na mesma entrega.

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
| Integração com o provedor de pagamento verificada só na documentação, não em sandbox | Aberto — depende de conta e token de sandbox (`EXT-03`) |
| Estorno e chargeback sem tratamento automatizado | Aceito para o P0; impede declarar prontidão financeira para produção |
| Lista de origens da política de conteúdo do checkout incompleta: a documentação do provedor só confirma a origem do script do SDK e orienta não restringir domínios no desafio 3DS, o que colide com a política decidida (`GOV-20`) | Aberto — observar em sandbox com a política em modo somente-relatório; se as origens dos emissores não forem enumeráveis, o débito com 3DS exige nova decisão do responsável (ADR-007, seção 11) |
| Script do SDK do provedor sem versão fixa nem hash de integridade publicados | Aberto — risco de cadeia de suprimentos. A política dedicada o restringe a um arquivo, na rota de checkout, e a página só o pede de quem escolhe o cartão |
| Prazo de retenção do registro de pagamento (sem dado do pagador) não definido | Aberto — nada é apagado durante a homologação; definir antes de produção (`GOV-39`) |
| Sessão e contadores de limite de taxa em memória | Aceito para o P0 com instância única; revisão obrigatória antes de escalar (ADR-019) |
| Alertas sem canal de notificação | Aberto — escolher o canal é decisão do responsável |
| Funções `SECURITY DEFINER` como superfície sensível | Mitigado por escopo mínimo, revisão dedicada e testes |
| Licença FSL do Liquibase 5 | Registrado; sem impacto identificado para uso interno |
| Dependência de majors recentes (JUnit 6, Testcontainers 2, Jackson 3) | Validada: gate completo verde em toda entrega |
