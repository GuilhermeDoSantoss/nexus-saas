<p align="center">
  <img src="docs/assets/brand/nexus-saas-banner.svg" width="880" alt="Nexus SaaS: organizações, equipes, projetos e tarefas em um só lugar, com os dados de cada empresa isolados no banco. Java 21, Spring Boot 4.1, PostgreSQL 17, Keycloak 26 e OIDC.">
</p>

<p align="center">
  <a href="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/ci.yml"><img src="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/ci.yml/badge.svg?branch=main" alt="Resultado do workflow CI na branch main"></a>
  <a href="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/codeql.yml"><img src="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/codeql.yml/badge.svg?branch=main" alt="Resultado do workflow CodeQL na branch main"></a>
</p>

<p align="center">
  <a href="#demonstração">Demonstração</a> ·
  <a href="#funcionalidades">Funcionalidades</a> ·
  <a href="#arquitetura">Arquitetura</a> ·
  <a href="#isolamento-entre-organizações">Isolamento</a> ·
  <a href="#segurança-e-acesso">Segurança</a> ·
  <a href="#pagamentos">Pagamentos</a> ·
  <a href="#testes-e-resultados">Testes</a> ·
  <a href="#executar-localmente">Executar</a> ·
  <a href="#documentação">Documentação</a>
</p>

O Nexus é uma plataforma B2B para empresas organizarem equipes, projetos e tarefas. Cada organização
tem o próprio espaço, cada pessoa faz o que o seu papel permite, e o plano contratado define os
limites. Várias empresas usam o mesmo sistema e o mesmo banco sem que uma veja os dados da outra.

<p align="center">
  <a href="docs/assets/screenshots/demo-dashboard.webp"><img src="docs/assets/screenshots/demo-dashboard.webp" width="960" alt="Visão geral da Aurora Digital em 1440 px, vista pela proprietária Helena Prado. Ao alto, o nome da organização com os botões 'Convidar pessoa' e 'Novo projeto'. Abaixo, quatro números: 7 projetos ativos, 13 tarefas pendentes, 2 atrasadas, com um sinal de atenção, e 6 membros. Uma barra mostra o andamento: 7 de 20 tarefas concluídas, 2 bloqueadas, 5 em andamento e 6 a fazer. Ao lado, o plano PRO com 7 de 50 projetos ativos e o papel da pessoa."></a>
  <br><sub>Ambiente de demonstração com dados sintéticos.</sub>
</p>

> **English summary:** Nexus is a B2B multi-tenant platform where companies organize teams, projects
> and tasks. It is a modular monolith in Java 21 and Spring Boot, with PostgreSQL Row-Level Security
> isolating every organization, Keycloak for identity, a framework-free HTML/CSS/JavaScript interface
> served under a strict content security policy, FREE and PRO plans with a quota that holds under
> concurrency, and an append-only audit trail. Payments run on a simulated provider that moves no
> money; the adapter for the PagBank sandbox is ready and has not been homologated against the provider.
> The [capability list](docs/product/CAPABILITIES.md) states the real status of every item.

## Demonstração

<p align="center">
  <img src="docs/assets/screenshots/demo-tour.gif" width="880" alt="Demonstração animada de 23 segundos, com onze telas da aplicação em execução: landing page, login, lista de organizações, visão geral da Aurora Digital, projetos, quadro de tarefas, uma tarefa iniciada e depois concluída, membros, plano PRO e auditoria.">
  <br><sub>Da landing page à auditoria: entrar, escolher a organização, iniciar e concluir uma tarefa.</sub>
</p>

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/demo-projects.webp"><img src="docs/assets/screenshots/demo-projects.webp" alt="Projetos da Aurora Digital em 1440 px: cartões com nome, descrição, situação Ativo e data de criação, entre eles Painel de indicadores, Central de atendimento, Site institucional, Campanha de lançamento, Migração do faturamento e Aplicativo de campo. Ao lado, o uso do plano PRO: 7 de 50 projetos ativos."></a>
      <br><b>Projetos</b><br><sub>O que a equipe conduz e quanto do plano está em uso.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/demo-board.webp"><img src="docs/assets/screenshots/demo-board.webp" alt="Quadro de tarefas do projeto Portal do cliente em 1440 px, com cinco colunas: A fazer, Em andamento, Bloqueadas, Concluídas e Canceladas. Cada cartão traz título, prazo, responsável e o botão do próximo passo, como Iniciar, Concluir, Retomar ou Reabrir; uma tarefa em andamento está marcada como Atrasada. Abaixo começa a lista de participantes."></a>
      <br><b>Tarefas</b><br><sub>Quadro ou lista, com prazo, responsável e o próximo passo no cartão.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/demo-members.webp"><img src="docs/assets/screenshots/demo-members.webp" alt="Membros da Aurora Digital em 1440 px: seis pessoas com nome, data de entrada, papel e os botões de alterar papel e remover. Abaixo começa a lista de convites."></a>
      <br><b>Equipe</b><br><sub>Cinco papéis e convites por link.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/demo-audit.webp"><img src="docs/assets/screenshots/demo-audit.webp" alt="Auditoria da Aurora Digital em 1440 px: filtros por recurso, ação e período e, abaixo, os eventos em frases, com autor, data e o final do identificador da tarefa, cada um com o link do histórico daquele item."></a>
      <br><b>Auditoria</b><br><sub>Quem fez o quê, em qual item e quando.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-checkout-pix.light.png"><img src="docs/assets/screenshots/web-checkout-pix.light.png" alt="A mesma página depois de gerar o Pix, em 1440 px: o cartão 'Aguardando o pagamento' diz que, neste ambiente, o resultado é definido pelo provedor de testes e que a página se atualiza sozinha. O QR Code tem a legenda 'Demonstração: não pode ser pago.'; ao lado, 'Pix Copia e Cola' com um código que começa por 'PIX SIMULADO - SEM VALOR', o botão 'Copiar código' e o prazo, com a hora e a contagem de 30 minutos. Abaixo, plano, valor, meio, data e código da cobrança, os botões 'Verificar agora' e 'Voltar a Plano e consumo', e o quadro 'Quer pagar de outra forma?', que explica por que outro meio só é liberado depois de cerca de 32 minutos."></a>
      <br><b>Contratação do PRO</b><br><sub>Pix de testes: o código é simulado e não paga nada.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/demo-plan.webp"><img src="docs/assets/screenshots/demo-plan.webp" alt="Plano e consumo da Aurora Digital em 1440 px: limite de 50 projetos, 7 em uso e 43 vagas. Um cartão violeta mostra o plano PRO em vigor, com início e fim e a frase de que não há renovação automática. Abaixo, a comparação entre FREE e PRO."></a>
      <br><b>Plano em vigor</b><br><sub>O PRO começa quando o provedor confirma o pagamento, nunca antes.</sub>
    </td>
  </tr>
</table>

<details>
<summary><b>Chegada, login e primeiro acesso</b></summary>
<br>

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-entry-page.light.png"><img src="docs/assets/screenshots/web-entry-page.light.png" alt="Primeira tela da landing page do Nexus em 1440 px, servida pela aplicação: cabeçalho com a marca, os links Recursos, Colaboração, Segurança, Planos e Perguntas e o botão Entrar; logo abaixo, a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro real é cobrado nesta versão, que a contratação do PRO usa um provedor de pagamento de testes e que os dados devem ser fictícios; título 'Projetos e tarefas da sua empresa em um só lugar', botões Entrar e Conhecer os recursos e a nota de que toda organização começa no plano FREE, com até 5 projetos ativos. Abaixo, o dashboard de uma organização de exemplo no computador e a lista de projetos dela no telefone."></a>
      <br><b>Landing page</b><br><sub>O que o visitante vê ao chegar.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-sign-in.light.png"><img src="docs/assets/screenshots/web-sign-in.light.png" alt="Tela de login em português, com a marca do Nexus, os campos de e-mail ou usuário e de senha, vazios, e o botão Entrar."></a>
      <br><b>Login</b><br><sub>Feito no Keycloak; a senha nunca passa pela aplicação.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-organization-creation.light.png"><img src="docs/assets/screenshots/web-organization-creation.light.png" alt="Formulário de primeiro acesso em 1440 px, depois do login pelo Keycloak: cabeçalho com a marca, o seletor 'Organizações' e o menu da conta com o nome da pessoa sintética; título 'Crie sua organização' com as boas-vindas; campo 'Nome da organização' preenchido com Agência Lume Digital; campo 'Identificador' com agencia-lume-digital, derivado do nome, e a ajuda de que ele é único na plataforma e não pode ser alterado depois; botão 'Criar organização'; quadro 'O que acontece ao criar': a pessoa passa a ser a proprietária, a organização começa no plano FREE com até 5 projetos ativos, e a criação fica na trilha de auditoria; por fim, a orientação de que quem recebeu um convite não precisa criar outra organização e deve voltar à aba do convite."></a>
      <br><b>Primeiro acesso</b><br><sub>Quem chega cria a própria organização em um passo.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/demo-projects-free-limit.webp"><img src="docs/assets/screenshots/demo-projects-free-limit.webp" alt="Projetos da Horizonte Tecnologia, no plano FREE, com 5 de 5 projetos ativos: o medidor está cheio e um aviso diz que o limite foi atingido, que arquivar um projeto libera uma vaga e que o PRO permite até 50."></a>
      <br><b>Limite do plano</b><br><sub>No FREE cheio, a tela diz como liberar uma vaga.</sub>
    </td>
  </tr>
</table>

</details>

<details>
<summary><b>No telefone</b></summary>
<br>

<table>
  <tr>
    <td width="25%" valign="top">
      <a href="docs/assets/screenshots/demo-dashboard-phone.webp"><img src="docs/assets/screenshots/demo-dashboard-phone.webp" alt="Visão geral da Aurora Digital em 390 px: cabeçalho com a marca e o seletor de organização, a fileira de seções e o cartão da organização, seguido pelos números."></a>
      <br><b>Visão geral</b><br><sub>Os números primeiro.</sub>
    </td>
    <td width="25%" valign="top">
      <a href="docs/assets/screenshots/demo-projects-phone.webp"><img src="docs/assets/screenshots/demo-projects-phone.webp" alt="Projetos da Aurora Digital em 390 px: título, botão Novo projeto e o uso do plano PRO, 7 de 50 projetos ativos."></a>
      <br><b>Projetos</b><br><sub>Com o uso do plano.</sub>
    </td>
    <td width="25%" valign="top">
      <a href="docs/assets/screenshots/demo-board-phone.webp"><img src="docs/assets/screenshots/demo-board-phone.webp" alt="Tarefas do projeto Portal do cliente em 390 px: botão Nova tarefa, filtros por responsável e situação, a escolha entre quadro e lista, e as tarefas em lista, com prazo, responsável e situação."></a>
      <br><b>Tarefas</b><br><sub>Abre em lista.</sub>
    </td>
    <td width="25%" valign="top">
      <a href="docs/assets/screenshots/demo-plan-phone.webp"><img src="docs/assets/screenshots/demo-plan-phone.webp" alt="Plano e consumo em 390 px: o cartão violeta do plano PRO em vigor, com início e fim, e a frase de que não há renovação automática."></a>
      <br><b>Plano</b><br><sub>Início e fim do PRO.</sub>
    </td>
  </tr>
</table>

</details>

**[Ver todas as telas, por jornada →](docs/product/VISUAL_TOUR.md)**

## O problema que o Nexus resolve

Uma empresa de serviços que atende vários clientes precisa de três garantias antes de colocar o
trabalho de todos eles no mesmo sistema:

1. **Os dados de uma organização nunca aparecem para outra**, mesmo que o código da aplicação
   tenha um defeito. A separação é imposta pelo banco de dados, não só por filtros no código.
2. **Cada pessoa faz apenas o que o seu papel permite** (OWNER, ADMIN, MANAGER, MEMBER, VIEWER), e
   o que foi feito fica registrado.
3. **O plano contratado define os limites**, e a contratação é confirmada pelo provedor de
   pagamento, nunca pelo navegador.

## Funcionalidades

| | O que a pessoa faz |
|---|---|
| **Organizações** | Cria a empresa em um passo, participa de várias e tem um papel diferente em cada uma |
| **Equipe** | Convida por um link que vale 7 dias e serve uma vez, troca papéis e remove pessoas; a organização nunca fica sem proprietário |
| **Projetos** | Cria, edita, escolhe participantes, consulta o histórico e arquiva; duas pessoas editando ao mesmo tempo não se sobrescrevem |
| **Tarefas** | Trabalha em quadro ou lista, com responsável, prazo, marca de atraso e um ciclo de vida de cinco situações |
| **Visão geral** | Acompanha projetos, tarefas, atrasos e atividades recentes, conforme o que pode ver |
| **Planos** | Usa o FREE com até 5 projetos ativos ou o PRO com até 50; arquivar um projeto devolve a vaga |
| **Contratação** | O proprietário contrata o PRO por 30 dias, por Pix ou cartão, sem renovação automática, em ambiente de testes |
| **Auditoria** | Consulta quem fez o quê, em qual item e quando, com filtros; nenhum registro pode ser alterado |
| **Integração** | Outro sistema lê projetos e tarefas pela API, preso a uma única organização e a permissões mínimas |

A situação de cada capacidade, com o documento que a comprova, está em
[capacidades e situação](docs/product/CAPABILITIES.md).

## Arquitetura

Um monólito modular: uma aplicação implantável, um PostgreSQL e módulos com fronteiras verificadas a
cada build. As dependências apontam para o domínio, que é Java puro. Um módulo só conversa com outro
pelos casos de uso dele, e nenhum lê tabelas de outro; o ArchUnit quebra o build de quem tentar.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/05-modular-monolith-modules.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/05-modular-monolith-modules.dark.svg">
      <img src="docs/architecture/diagrams/rendered/05-modular-monolith-modules.light.svg" width="660" alt="Módulos do monólito modular. Implementados: bootstrap, que compõe a aplicação e contém segurança HTTP, erros HTTP, observabilidade e as páginas da interface web; shared, com contratos de use case, erros de domínio, contexto de tenant por transação e contrato de autorização; e os módulos access, organizations, projects, entitlements e audit, ligados por setas contínuas onde a dependência já existe no código. Em validação: payments, que cria, confirma, reconcilia e lista cobranças com um provedor simulado ou, por Pix e cartão, no sandbox do PagBank. Futuro: integrations. Um bloco lista as regras verificadas pelo ArchUnit.">
    </picture>
  </a>
</p>

<details>
<summary><b>O produto em um diagrama</b></summary>
<br>

<p align="center">
  <a href="docs/architecture/diagrams/rendered/01-product-overview.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/01-product-overview.dark.svg">
      <img src="docs/architecture/diagrams/rendered/01-product-overview.light.svg" width="800" alt="Visão geral do produto. Cinco papéis de pessoas e um integrador usam, pelas telas e pela API, as capacidades de organizações, projetos e tarefas, planos e quotas, auditoria e contratação do PRO por Pix, cartão de crédito e cartão de débito, marcadas como implementadas; o boleto aparece como planejado. Elas operam sempre sob duas garantias, isolamento entre organizações e controle de acesso, também implementadas, construídas sobre a fundação executável: build, segurança HTTP, erros RFC 9457, contexto de tenant por transação, roles do banco, CI e a interface web. O PagBank aparece como integração em validação.">
    </picture>
  </a>
</p>

</details>

<details>
<summary><b>Os containers</b></summary>
<br>

<p align="center">
  <a href="docs/architecture/diagrams/rendered/03-c4-container.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/03-c4-container.dark.svg">
      <img src="docs/architecture/diagrams/rendered/03-c4-container.light.svg" width="700" alt="Diagrama C4 de containers. Implementados: a interface web, servida pela aplicação; a aplicação Spring Boot, com a API do navegador, a API de integração e as probes; o job de migração; o PostgreSQL acessado por roles separadas de migrations e de runtime, com Row-Level Security forçada; a validação de JWT contra o Keycloak; e a observabilidade, como profile opcional. Em validação: a cobrança pelo PagBank, com o adaptador pronto e nenhuma chamada ao sandbox. Futuros: worker, RabbitMQ e Redis.">
    </picture>
  </a>
</p>

</details>

O [guia visual da arquitetura](docs/architecture/VISUAL_GUIDE.md) explica cada diagrama, do produto ao
pipeline de CI.

### Tecnologias

| Camada | Escolha | Por quê |
|---|---|---|
| Linguagem e framework | Java 21, Spring Boot 4.1 (MVC, Tomcat, Security) | LTS, ecossistema maduro para segurança e transações |
| Persistência | PostgreSQL 17, Spring JDBC com `JdbcClient`, Liquibase, HikariCP | SQL explícito e controle da conexão, de que o isolamento por tenant depende ([ADR-003](docs/adr/ADR-003-spring-jdbc-over-jpa.md)) |
| Identidade | Keycloak 26 (OIDC, OAuth2) | Autenticação fora da aplicação; autorização continua no backend ([ADR-004](docs/adr/ADR-004-oidc-bff-and-resource-server.md)) |
| Build | Gradle Wrapper com Kotlin DSL, catálogo de versões, dependency locking, Spotless | Build igual na máquina e no CI |
| Testes | JUnit, Testcontainers, ArchUnit; Vitest e Playwright na interface | Banco real nos testes de integração; arquitetura como teste; telas exercitadas em navegador |
| Entrega | Docker, Compose, GitHub Actions, CodeQL, Gitleaks, Trivy | Imagens fixadas por digest; segredos e vulnerabilidades como gate |
| Frontend | HTML, CSS e JavaScript (ES Modules) com Vite 7 e Bootstrap 5.3 | Uma página HTML por tela, sem framework de SPA, servida pela aplicação na mesma origem da API ([ADR-010](docs/adr/ADR-010-framework-free-frontend.md)) |

As versões exatas, os digests das imagens e as evidências de compatibilidade estão em
[`STACK.md`](docs/architecture/STACK.md).

## Isolamento entre organizações

Duas empresas usam o mesmo banco sem compartilhar dados. Quem decide quais linhas cada pedido alcança
é o próprio PostgreSQL, por Row-Level Security: mesmo uma consulta sem filtro devolve só as linhas da
empresa de quem pede.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/35-shared-platform-separate-data.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/35-shared-platform-separate-data.dark.svg">
      <img src="docs/architecture/diagrams/rendered/35-shared-platform-separate-data.light.svg" width="560" alt="Duas empresas, uma plataforma, dados separados. A Empresa A e a Empresa B usam o Nexus SaaS e um único banco de dados. A regra no próprio banco, implementada, faz cada pedido alcançar só as linhas da própria empresa; vale para projetos, tarefas, membros, planos e pagamentos.">
    </picture>
  </a>
</p>

- **Falha fechada.** Sem uma organização válida na transação, nenhuma consulta é executada.
- **Sem resíduo entre pedidos.** O contexto vale só dentro da transação; uma conexão devolvida ao pool
  não carrega a organização anterior.
- **A organização da rota é só um pedido.** Ela vale depois de o banco confirmar que a pessoa participa
  dela agora. Quem não participa recebe a mesma resposta de uma organização que não existe.
- **A aplicação não contorna a regra.** A role dela no banco não é dona das tabelas e não tem
  `BYPASSRLS`; as migrations rodam em um job separado, com outra credencial.

Aprofundar: [como o isolamento é garantido e provado](docs/architecture/ISOLATION_ASSURANCE.md) ·
[contexto por transação](docs/architecture/TENANT_TRANSACTION_CONTEXT.md)

## Segurança e acesso

- **Login** pelo Keycloak, com OIDC e PKCE. O token fica no servidor; o navegador recebe só um cookie
  de sessão, que expira em 30 minutos sem uso ou 8 horas depois do login.
- **Autorização** no backend, negada por padrão: uma matriz única de papel × ação, relida a cada
  requisição. Revogar um acesso vale já no pedido seguinte.
- **Interface** sob uma política de conteúdo sem script inline e, fora da contratação por cartão, sem
  origem de terceiros.
- **Entrega** com Gitleaks, Trivy e CodeQL em todo pull request, imagens fixadas por digest e uma
  [campanha de 49 ataques reproduzíveis](docs/security/ADVERSARIAL_CAMPAIGN.md) contra a pilha real.

| Papel | O que faz |
|---|---|
| Proprietário | Tudo, inclusive contratar o plano e alterar a organização |
| Administrador | Administra a equipe, os projetos e as tarefas e lê a auditoria; nada financeiro |
| Gestor | Cria projetos e conduz aqueles de que participa |
| Membro | Atualiza a situação das tarefas pelas quais responde |
| Leitor | Só consulta os projetos de que participa |

Aprofundar: [matriz de permissões](docs/architecture/AUTHORIZATION.md) ·
[estratégia de segurança](docs/security/SECURITY_STRATEGY.md) · [`SECURITY.md`](SECURITY.md)

## Projetos, tarefas e planos

O limite do plano vale mesmo com várias pessoas criando ao mesmo tempo: a transação trava a linha de
consumo da organização antes de decidir, e vinte pedidos simultâneos para cinco vagas criam exatamente
cinco projetos. Quem edita parte da versão que leu; se alguém mudou antes, a edição é recusada e a tela
mostra a versão atual sem perder o que foi digitado. As tarefas só oferecem as mudanças que o ciclo de
vida permite, e cada mudança entra na auditoria na mesma transação.

Aprofundar: [projetos](docs/architecture/PROJECTS.md) · [tarefas](docs/architecture/TASKS.md) ·
[planos](docs/architecture/ENTITLEMENTS.md)

## Pagamentos

Nenhum dinheiro se move. O ambiente local usa um provedor simulado, que a aplicação se recusa a
executar em um endereço público.

- **O plano só ativa com a confirmação do provedor**, conferida em valor e moeda. A resposta do
  navegador nunca ativa nada.
- **A mesma tentativa não cobra duas vezes**, e uma confirmação repetida não gera um segundo período.
- **Resposta perdida não vira cobrança nova**: uma rotina pergunta ao provedor até saber o desfecho.
- **O número do cartão não chega ao backend**: ele é cifrado no navegador pela biblioteca do provedor.

O adaptador para o ambiente de testes do PagBank cobre Pix e cartão de crédito. O débito, que exige a
autenticação do banco emissor, está pronto e vem desligado até ser provado no sandbox. Tudo isso foi
testado contra um servidor local que responde como a documentação oficial. **O adaptador ainda não
chamou o PagBank**: a homologação depende de uma conta de sandbox
([passo a passo](docs/operations/PAGBANK_SANDBOX.md)).

Aprofundar: [pagamentos](docs/architecture/PAYMENTS.md) ·
[ADR-007](docs/adr/ADR-007-payment-integration-strategy.md)

## Observabilidade

Métricas, traces e logs saem por OpenTelemetry para Prometheus, Tempo e Loki. Cinco dashboards no
Grafana e dezessete alertas são código, e cada alerta aponta para o runbook que diz o que fazer.

<p align="center">
  <a href="docs/assets/screenshots/demo-observability.webp"><img src="docs/assets/screenshots/demo-observability.webp" width="800" alt="Painel 'Saúde e RED por rota' no Grafana, com a aplicação sob carga sintética: 21 requisições por segundo, 0% de erros 5xx, p95 das leituras em 2,84 ms e 10,5 minutos no ar; abaixo, a taxa por rota estabilizada, os erros por rota e status, a latência por rota caindo depois do aquecimento, a pilha de observabilidade no ar e nenhuma telemetria perdida."></a>
  <br><sub>Saúde da aplicação, com 20 requisições por segundo geradas pelo k6. Ambiente de demonstração com dados sintéticos.</sub>
</p>

Aprofundar: [observabilidade](docs/operations/OBSERVABILITY.md) ·
[runbooks](docs/operations/runbooks/README.md)

## Testes e resultados

Medidos em laboratório, na máquina de desenvolvimento. São evidência do que foi executado, e não um
SLA de produção.

| O que foi verificado | Resultado |
|---|---|
| Backend: unitários, arquitetura e integração com PostgreSQL real | 4.889 testes, 2.164 deles de integração |
| Interface: módulos e navegador (computador e telefone) | 2.358 testes de módulos e 1.687 de navegador |
| Aplicação em execução com Keycloak real | 67 verificações de fumaça e 57 jornadas de navegador |
| Carga de 50 requisições por segundo por 10 minutos | p95 de leitura de 3,5 a 3,8 ms, nenhuma falha ([condições](docs/testing/PERFORMANCE.md)) |
| Recuperação do banco a partir do backup | Dados, privilégios e isolamento conferidos depois da restauração ([runbook](docs/operations/runbooks/database-recovery.md)) |

| Verificação | Comando | Precisa de Docker |
|---|---|---|
| Gate completo, o mesmo do CI, sem reaproveitar resultado em cache: formatação, unitários, arquitetura, integração, SBOM | `./gradlew clean check --no-build-cache` | Sim |
| Ciclo rápido: unitários e regras de arquitetura | `./gradlew :backend:test` | Não |
| Integração com PostgreSQL real (Testcontainers) | `./gradlew :backend:integrationTest` | Sim |
| Interface: lint (JavaScript, CSS, HTML), testes de módulos e build, em `frontend/` (Node.js 22) | `npm ci && npm run lint && npm test && npm run build` | Não |
| Interface em navegador (Chromium), com o backend simulado, em `frontend/` | `npm run e2e` | Não |
| Nomenclatura | `scripts/check-naming.sh` | Não |
| Gate pré-push: instalar uma vez por clone ([como funciona](docs/operations/PRE_PUSH_GATE.md)) | `scripts/install-git-hooks.sh` | Sim |
| Diagramas em dia com as fontes (precisa de Node 22 e de um Chrome ou Chromium) | `scripts/render-diagrams.sh --check` | Não |

Princípios que valem para qualquer entrega:

- **Isolamento, concorrência e constraints são provados em PostgreSQL real.** Banco em memória não
  é evidência.
- **Nenhuma suíte normal chama provedor externo.** Homologação em sandbox é separada e explícita.
- **Resultado só é afirmado depois de executado.** Os comandos e as saídas reais ficam registrados
  no [checklist](docs/PROJECT_CHECKLIST.md); o que não foi executado aparece lá como pendente.

Os workflows `CI` e `CodeQL` rodam em todo pull request e em push na `main`. A `main` é
protegida: só recebe mudança por pull request, com os oito checks verdes
([regras](docs/operations/CI_CD_STRATEGY.md)). O check do frontend e a análise de JavaScript do
CodeQL rodam em todo pull request e ainda não fazem parte dos obrigatórios.

## Executar localmente

Pré-requisitos: Docker com Compose v2 e um shell POSIX (no Windows, Git Bash ou WSL) para os
scripts; JDK 21 apenas para rodar o Gradle fora do container. O Gradle é baixado pelo wrapper.

```bash
scripts/generate-local-env.sh
```

```bash
docker compose up --detach --build --wait
```

```bash
scripts/smoke-test.sh
```

O primeiro comando cria um `.env` local com credenciais aleatórias (nunca versionado). O segundo
sobe PostgreSQL 17 e Keycloak 26, roda o job de migrations e só então inicia a aplicação, com
limites de memória pensados para uma máquina de 4 GB. O terceiro confere as probes de saúde, a negação por padrão, o contrato de erros, as
páginas da interface com sua política de conteúdo, o fluxo
de token contra o Keycloak e o login pelo navegador com a pessoa sintética do realm local (`ana.synthetic`,
senha gerada no `.env`): sessão, CSRF e logout. Para encerrar e apagar os dados locais:

```bash
docker compose down --volumes
```

Para ver o produto com conteúdo, carregue a massa de demonstração: três empresas fictícias, com equipe,
projetos, tarefas e um pagamento de testes, criadas pela própria API em poucos segundos. O script
imprime com quem entrar:

```bash
scripts/demo-data.sh
```

Com o ambiente no ar, abra `http://localhost:8080/`: a página de entrada leva ao login no Keycloak
(pessoa sintética `ana.synthetic`, senha gerada no `.env`) e, depois dele, ao formulário que cria a
primeira organização. A partir daí a interface alterna entre organizações, convida pessoas,
administra os membros (`/members`), aceita um convite recebido por link, conduz projetos
(`/projects`) com as suas tarefas, mostra o plano e o consumo (`/plan`) e, para quem administra, o
histórico de auditoria (`/audit`) e as configurações (`/settings`).
`GET /actuator/health` responde, a API do navegador (`/app/api/v1`) exige a sessão do login, e a
API de integração (`/api/v1`) exige um token do Keycloak com o scope da rota e um client vinculado
à organização. Os laboratórios em `scripts/` exercitam os mesmos fluxos de ponta a ponta, pela API.
Se algo não subir, comece pelo runbook de
[inicialização do ambiente](docs/operations/runbooks/environment-startup.md).

## Decisões arquiteturais

| Decisão | Por quê |
|---|---|
| [Monólito modular](docs/adr/ADR-001-modular-monolith.md) | Uma transação por operação de negócio e uma implantação, sem abrir mão de fronteiras |
| [Um banco, com Row-Level Security](docs/adr/ADR-002-shared-database-row-level-security.md) | O isolamento continua valendo quando uma consulta é escrita errado |
| [JDBC em vez de JPA](docs/adr/ADR-003-spring-jdbc-over-jpa.md) | O isolamento depende de saber qual conexão executa cada SQL |
| [Sessão no servidor (BFF)](docs/adr/ADR-004-oidc-bff-and-resource-server.md) | Nenhum token ao alcance do JavaScript |
| [Interface sem framework](docs/adr/ADR-010-framework-free-frontend.md) | Uma página por tela, na mesma origem da API, sob uma política de conteúdo estrita |

O [índice dos ADRs](docs/adr/README.md) traz as demais, com alternativas, trade-offs e a situação de
cada uma.

## Documentação

| Quero entender | Leia |
|---|---|
| O produto e para quem ele é | [`PRODUCT_VISION.md`](docs/product/PRODUCT_VISION.md), [`PRD.md`](docs/product/PRD.md), [personas](docs/product/PERSONAS.md), [jornadas](docs/product/USER_JOURNEYS.md) |
| Quem pode fazer o quê | [matriz de controle de acesso](docs/product/ACCESS_CONTROL_MATRIX.md), [regras de domínio](docs/product/DOMAIN_RULES.md) |
| Como dois clientes fictícios seriam atendidos | [`docs/fde/`](docs/fde/README.md) |
| A arquitetura | [guia visual](docs/architecture/VISUAL_GUIDE.md), [`ARCHITECTURE.md`](docs/architecture/ARCHITECTURE.md), [diagramas](docs/architecture/diagrams/README.md), [C4](docs/architecture/C4/README.md), [fluxos de sequência](docs/architecture/sequence/README.md) |
| A situação de cada capacidade | [capacidades e situação](docs/product/CAPABILITIES.md) |
| Todas as telas | [o Nexus em telas](docs/product/VISUAL_TOUR.md) |
| A interface web: arquitetura, Design System, entrega pela aplicação e testes | [interface web](docs/architecture/WEB_FRONTEND.md), [ADR-010](docs/adr/ADR-010-framework-free-frontend.md) |
| As decisões e seus trade-offs | [índice dos ADRs](docs/adr/README.md) |
| Como o isolamento entre organizações funciona | [garantia de isolamento: inventário, cenários e planos](docs/architecture/ISOLATION_ASSURANCE.md), [isolamento com RLS](docs/architecture/TENANT_ROW_LEVEL_SECURITY.md), [contexto de tenant por transação](docs/architecture/TENANT_TRANSACTION_CONTEXT.md), [lookup restrito de memberships](docs/architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md), [identidade global](docs/architecture/GLOBAL_IDENTITY.md), [organização](docs/architecture/ORGANIZATION.md), [ADR-002](docs/adr/ADR-002-shared-database-row-level-security.md), [ADR-013](docs/adr/ADR-013-lookup-function-ownership.md), [fluxo de isolamento](docs/architecture/sequence/tenant-isolation-flow.md), [resolução do tenant](docs/architecture/TENANT_ACCESS_RESOLUTION.md), [autorização por papel](docs/architecture/AUTHORIZATION.md) |
| O contrato de erros da API | [catálogo de erros](docs/api/ERROR_CATALOG.md) |
| Segurança | [`SECURITY.md`](SECURITY.md), [estratégia](docs/security/SECURITY_STRATEGY.md), [cadeias HTTP e CSRF](docs/security/HTTP_SECURITY_CHAINS.md), [modelo de ameaças](docs/security/threat-model/README.md), [campanha adversarial](docs/security/ADVERSARIAL_CAMPAIGN.md), [endurecimento do provedor de identidade](docs/security/IDENTITY_PROVIDER_HARDENING.md), [investigação das funções de lookup](docs/security/investigations/lookup-function-ownership/README.md) |
| Como a qualidade é comprovada | [`TEST_STRATEGY.md`](docs/testing/TEST_STRATEGY.md), [`CI_CD_STRATEGY.md`](docs/operations/CI_CD_STRATEGY.md) |
| O que fazer quando algo falha | [runbooks](docs/operations/runbooks/README.md) |
| Como preparar a conta de testes do PagBank | [passo a passo do sandbox](docs/operations/PAGBANK_SANDBOX.md) |
| Versões, compatibilidade e evidências de build | [`STACK.md`](docs/architecture/STACK.md), [`versions.lock`](versions.lock) |
| Cada requisito e onde ele está coberto | [`BLUEPRINT_TRACEABILITY.md`](docs/BLUEPRINT_TRACEABILITY.md) |
| A auditoria do backend, com achados e correções | [`BACKEND_AUDIT.md`](docs/BACKEND_AUDIT.md) |
| As entregas, com testes e evidências | [`DELIVERY_PLAN.md`](docs/DELIVERY_PLAN.md), [`PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md) |
| As regras de engenharia do projeto | [`CLAUDE.md`](CLAUDE.md), [`.junie/`](.junie/) |

## Avisos

- As empresas citadas na documentação e nas imagens (Agência Lume Digital, Vértice Serviços
  Empresariais, Aurora Digital, Horizonte Tecnologia e Atlas Engenharia) são **fictícias**, e todos os
  dados são sintéticos.
- Metas de performance, métricas de produto e projeções financeiras presentes na documentação são
  **hipóteses**, não resultados.
- Nenhuma cobrança real é realizada: o provedor padrão do ambiente local é simulado, e a integração
  com o PagBank só aceita o ambiente de testes dele.
- O projeto não declara conformidade com PCI DSS, LGPD ou qualquer outra norma.
