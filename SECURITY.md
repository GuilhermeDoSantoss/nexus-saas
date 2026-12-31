# Política de segurança

> **English summary:** Nexus SaaS is a laboratory project with no production environment and no
> real customer data. Report vulnerabilities privately through GitHub Security Advisories for
> this repository; do not open a public issue with exploit details. Only the default branch is
> supported.

## Situação do projeto

O Nexus SaaS é um projeto de laboratório. **Não existe ambiente de produção**, não há dados reais
de clientes e nenhuma cobrança real é realizada. As empresas citadas na documentação são
fictícias. Este documento não declara conformidade com nenhuma norma (PCI DSS, ISO 27001, SOC 2
ou LGPD): ele descreve como relatar um problema e quais controles existem de fato no repositório.

## Como relatar uma vulnerabilidade

1. Use o relato privado de vulnerabilidades do GitHub: aba **Security** do repositório →
   **Report a vulnerability**. Se a opção não estiver disponível, abra uma issue **sem detalhes
   técnicos** pedindo um canal privado.
2. Não publique prova de conceito, payload, token ou dado pessoal em issue, pull request ou
   discussão.
3. Inclua: componente afetado, versão ou commit, passos para reproduzir, impacto esperado e, se
   houver, sugestão de correção.

Não há programa de recompensa nem prazo de resposta contratual. Por ser um projeto mantido por
uma pessoa, a triagem é feita em regime de melhor esforço.

## Versões suportadas

Apenas o estado atual do branch principal recebe correções. Não há releases publicadas.

## Escopo

Em escopo: código da aplicação, migrations, configuração de segurança HTTP, arquivos de
infraestrutura local (`compose.yaml`, `Dockerfile`, `infra/`) e pipelines em `.github/workflows/`.

Fora de escopo: serviços de terceiros (GitHub, Keycloak, PostgreSQL, PagBank) e o ambiente local
de quem executa o projeto. As credenciais geradas por `scripts/generate-local-env.sh` e o realm
importado em `infra/keycloak/realm/` são **exclusivamente para desenvolvimento local**: Keycloak
em modo de desenvolvimento, sem TLS e com banco em memória não é uma configuração implantável.

## Regras para quem contribui

- Nenhum secret, token, cookie de sessão, CVV ou número completo de cartão em código, commit,
  log, teste, fixture, issue ou documentação. O `.env` é local e ignorado pelo Git; o
  `.env.example` contém apenas placeholders.
- Um secret que chegou ao histórico está comprometido mesmo depois de removido: precisa ser
  revogado, não apenas apagado.
- Testes automatizados nunca chamam provedores externos. Homologação em sandbox de pagamento é
  separada, explícita e depende de autorização.
- Dados de teste são sempre sintéticos.

## Controles que existem hoje

Cada item abaixo tem evidência em [`docs/PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md); o que
está planejado e ainda não existe fica em
[`docs/security/SECURITY_STRATEGY.md`](docs/security/SECURITY_STRATEGY.md) e no
[modelo de ameaças](docs/security/threat-model/README.md).

| Controle | Onde |
|---|---|
| HTTP deny-by-default: rota não declarada é negada, e as que dispensam sessão são uma lista fechada (saúde, páginas e assets da interface, login e a notificação do provedor de pagamento, que tem autenticação própria) | `backend/.../bootstrap/security/HttpSecurityConfiguration.java` e seus testes de integração |
| Login pelo provedor de identidade (OIDC com PKCE), com a sessão no servidor e cookie `HttpOnly`; nenhum token chega ao JavaScript; token CSRF nas mutações do navegador | [Sessão do navegador](docs/security/BROWSER_SESSION.md) |
| Isolamento entre organizações com Row-Level Security forçada em toda tabela de organização, e contexto definido por transação | [Garantia de isolamento](docs/architecture/ISOLATION_ASSURANCE.md) |
| Controle de acesso por papel, centralizado no backend e negado por padrão | [Matriz de acesso](docs/product/ACCESS_CONTROL_MATRIX.md), [evidências de autorização](docs/security/AUTHORIZATION_EVIDENCE.md) |
| Limite de requisições por identidade, organização e integração | [Limitação de taxa](docs/security/RATE_LIMITING.md) |
| Trilha de auditoria somente de inserção, sem dado sensível | [Auditoria](docs/architecture/AUDIT.md) |
| Validação de JWT (assinatura, expiração, emissor e audiência) na API de integração | Mesmo arquivo; `HttpSecurityIntegrationTest` |
| Role de banco de runtime sem `SUPERUSER`, sem `BYPASSRLS`, sem propriedade de objetos e sem DDL; role de migrations separada | `infra/postgres/init/`, `DatabaseFoundationIntegrationTest` |
| Dependências travadas (lockfiles em modo estrito), imagens por tag e digest, ações por SHA | `backend/*.lockfile`, `versions.lock`, `InfrastructureImagePinningTest` |
| Varredura de segredos, de dependências, de imagem e análise estática no pipeline | `.github/workflows/ci.yml`, `.github/workflows/codeql.yml` |
| Container da aplicação sem root, com filesystem somente leitura e sem capabilities | `Dockerfile`, `compose.yaml` |

Nenhum pagamento real é possível: existe um provedor simulado, com que a aplicação se recusa a subir quando o
endereço público não é o de um laboratório, e o adaptador do Pix pelo PagBank, que só aceita o endereço do
sandbox ou o de um laboratório na mesma máquina, e ainda não foi usado com o sandbox.
