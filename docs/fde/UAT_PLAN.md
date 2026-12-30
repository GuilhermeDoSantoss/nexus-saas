# Plano de UAT (User Acceptance Testing)

> **Summary (EN):** User acceptance test cases for the two simulated organizations
> (`UAT-LUME-NN`, `UAT-VERT-NN`), each with persona, preconditions, steps and expected result.
> No case has been executed: every status is "Não executado".

> **Nota de simulação:** organizações, pessoas e dados são **fictícios**. **Nenhum caso foi
> executado.** Quando executados, os casos serão conduzidos pelo próprio projeto no papel das
> personas; isso é um aceite simulado, não a validação de um cliente real.

## 1. Regras de execução

- Ambiente: homologação, com pagamentos em **sandbox**. Nenhuma cobrança real.
- Cada execução registra data, commit, executor e evidência (captura, trace ou resposta HTTP
  redigida) em `evidence/`.
- Status possíveis: `Não executado`, `Aprovado`, `Aprovado com restrição`, `Reprovado`,
  `Bloqueado`.
- Um caso só é `Aprovado` com evidência anexada. Defeitos seguem a política de severidade de
  [HOMOLOGATION_PLAN.md](HOMOLOGATION_PLAN.md#8-política-de-severidade-de-defeitos).
- Passo em que a persona tenta algo que o papel ou a regra não permite é feito por requisição manual,
  com a sessão dela, quando a tela não oferece o controle: UAT-LUME-03 (passo 4), UAT-LUME-05 (passos
  3 e 4), UAT-LUME-13 (passo 2) e UAT-VERT-03 (passos 1 a 3). A tela não oferecer o controle também faz
  parte do resultado esperado.
- Detalhes de sandbox do provedor (cartões de teste, simulação de pagamento) seguem a
  documentação oficial do PagBank, conferida no
  [ADR-007](../adr/ADR-007-payment-integration-strategy.md); **nada foi executado em sandbox ainda**.

## 2. Quadro de status

### 2.1 Agência Lume Digital

| ID | Título | Persona | Requisitos | Status |
|---|---|---|---|---|
| UAT-LUME-01 | Provisionar a organização e iniciar no FREE | OWNER (Marina) | LUME-FR-01, LUME-NFR-03 | Não executado |
| UAT-LUME-02 | Convidar equipe e freelancers com papéis | ADMIN (Caio) | LUME-FR-02, LUME-FR-14 | Não executado |
| UAT-LUME-03 | Freelancer vê apenas projetos atribuídos | MEMBER (Ícaro) | LUME-FR-03 | Não executado |
| UAT-LUME-04 | Gerente cria projeto e atribui membros | MANAGER (Bianca) | LUME-FR-04 | Não executado |
| UAT-LUME-05 | Ciclo de vida de uma tarefa com responsável | MANAGER e MEMBER | LUME-FR-05 | Não executado |
| UAT-LUME-06 | Revogar freelancer encerra o acesso | ADMIN (Caio) | LUME-FR-06 | Não executado |
| UAT-LUME-07 | Limite FREE bloqueia o sexto projeto | MANAGER (Bianca) | LUME-FR-07, LUME-NFR-05 | Não executado |
| UAT-LUME-08 | Contratar o PRO via Pix e ativar após confirmação | OWNER (Marina) | LUME-FR-08 | Não executado |
| UAT-LUME-09 | Pix pendente ou expirado não ativa o PRO | OWNER (Marina) | LUME-FR-08, LUME-NFR-05 | Não executado |
| UAT-LUME-10 | Recarregar a página e clique duplo não duplicam a cobrança | OWNER (Marina) | LUME-NFR-04 | Não executado |
| UAT-LUME-11 | Arquivar projeto libera quota | MANAGER (Tiago) | LUME-FR-09 | Não executado |
| UAT-LUME-12 | Painel com dados reais e uso pelo celular | MANAGER (Bianca) | LUME-FR-10, LUME-NFR-02 | Não executado |
| UAT-LUME-13 | Contato do cliente em modo leitura | VIEWER (Helena) | LUME-FR-11 | Não executado |
| UAT-LUME-14 | Usuário da Lume não acessa dados da Vértice | MEMBER (Lara) | LUME-NFR-01 | Não executado |

### 2.2 Vértice Serviços Empresariais

| ID | Título | Persona | Requisitos | Status |
|---|---|---|---|---|
| UAT-VERT-01 | Provisionar a organização e definir o OWNER | OWNER (Roberto) | VERT-FR-01 | Não executado |
| UAT-VERT-02 | Distribuir papéis segregados por função | ADMIN (Paulo) | VERT-FR-02 | Não executado |
| UAT-VERT-03 | Bloqueio de escalada de privilégio e do último OWNER | ADMIN e MANAGER | VERT-FR-03 | Não executado |
| UAT-VERT-04 | Consultar a trilha de auditoria | ADMIN (Sônia) | VERT-FR-04, VERT-NFR-02 | Não executado |
| UAT-VERT-05 | Projeto de contrato com equipe atribuída | MANAGER (Denise) | VERT-FR-05 | Não executado |
| UAT-VERT-06 | Atualização concorrente com ETag | MANAGER e MEMBER | VERT-FR-06 | Não executado |
| UAT-VERT-07 | Integração M2M consulta projetos e tarefas | Integrador (Otávio) | VERT-FR-07 (consulta), VERT-NFR-05, VERT-NFR-06 | Não executado |
| UAT-VERT-08 | Integração M2M negada fora do tenant ou sem escopo | Integrador (Otávio) | VERT-FR-08, VERT-NFR-05 | Não executado |
| UAT-VERT-09 | Contratar o PRO com cartão de crédito | OWNER (Roberto) | VERT-FR-09 | Não executado |
| UAT-VERT-10 | Contratar o PRO com débito e autenticação 3DS | OWNER (Roberto) | VERT-FR-09 | Não executado |
| UAT-VERT-11 | Pagamento recusado preserva o plano e aparece no histórico | OWNER (Roberto) | VERT-FR-10 | Não executado |
| UAT-VERT-12 | Notificação financeira duplicada não duplica a ativação | OWNER, com apoio do FDE | VERT-FR-11 | Não executado |
| UAT-VERT-13 | Membership revogada perde o acesso | ADMIN (Paulo) | VERT-FR-12 | Não executado |
| UAT-VERT-14 | Pessoa com duas organizações alterna o contexto | MEMBER (Íris) | VERT-FR-13 | Não executado |
| UAT-VERT-15 | Manipulação de tenant no navegador e na API é negada | MEMBER e Integrador | VERT-NFR-01 | Não executado |

## 3. Casos — Agência Lume Digital

### UAT-LUME-01 — Provisionar a organização e iniciar no FREE
- **Persona:** OWNER (Marina).
- **Pré-condições:** conta de Marina no Keycloak; nenhuma organização com o slug `lume-digital`.
- **Passos:** 1) autenticar; 2) informar nome e slug no onboarding; 3) confirmar; 4) abrir a
  área de planos e a de membros.
- **Resultado esperado:** organização ativa; Marina como OWNER; plano FREE com 0 de 5 projetos;
  evento de provisionamento na auditoria; repetir o envio do formulário não cria segunda
  organização.

### UAT-LUME-02 — Convidar equipe e freelancers com papéis
- **Persona:** ADMIN (Caio).
- **Pré-condições:** UAT-LUME-01 aprovado; Caio já é ADMIN; contas dos convidados no Keycloak, com o
  e-mail convidado verificado (sem isso o aceite responde `403`, `GOV-30`).
- **Passos:** 1) convidar Bianca como MANAGER, Lara como MEMBER e Ícaro como MEMBER; 2) cada
  convidado autentica com o e-mail convidado e aceita; 3) tentar reutilizar um convite aceito;
  4) tentar aceitar um convite autenticado com outro e-mail.
- **Resultado esperado:** memberships criadas com o papel do convite; reutilização rejeitada;
  aceite por identidade diferente da convidada rejeitado; convites e aceites na auditoria.

### UAT-LUME-03 — Freelancer vê apenas projetos atribuídos
- **Persona:** MEMBER (Ícaro).
- **Pré-condições:** dois projetos existentes; Ícaro atribuído a apenas um.
- **Passos:** 1) autenticar como Ícaro; 2) listar projetos; 3) abrir por URL direta o projeto
  não atribuído; 4) tentar criar um projeto.
- **Resultado esperado:** lista com um único projeto; acesso direto ao outro projeto negado sem
  revelar conteúdo; criação de projeto negada.

### UAT-LUME-04 — Gerente cria projeto e atribui membros
- **Persona:** MANAGER (Bianca).
- **Pré-condições:** Bianca, Lara e Ícaro com membership ativa.
- **Passos:** 1) criar o projeto "Cliente Aurora — Campanha de lançamento"; 2) atribuir Lara e
  Ícaro; 3) tentar atribuir uma pessoa sem membership na organização.
- **Resultado esperado:** projeto criado e contado na quota; membros atribuídos enxergam o
  projeto; atribuição de não membro rejeitada.

### UAT-LUME-05 — Ciclo de vida de uma tarefa com responsável
- **Persona:** MANAGER (Bianca) e MEMBER (Lara).
- **Pré-condições:** UAT-LUME-04 aprovado.
- **Passos:** 1) Bianca cria tarefa e define Lara como responsável; 2) Lara move para
  `IN_PROGRESS`, depois `BLOCKED`, de volta a `IN_PROGRESS` e `DONE`; 3) Lara tenta uma
  transição não permitida; 4) Lara tenta alterar tarefa atribuída a outra pessoa.
- **Resultado esperado:** transições válidas aceitas; transição inválida rejeitada com mensagem
  clara; alteração de tarefa alheia negada; alterações relevantes na auditoria.

### UAT-LUME-06 — Revogar freelancer encerra o acesso
- **Persona:** ADMIN (Caio).
- **Pré-condições:** Ícaro autenticado, com a aplicação aberta.
- **Passos:** 1) Caio revoga a membership de Ícaro; 2) Ícaro tenta abrir um projeto e atualizar
  uma tarefa na sessão já aberta.
- **Resultado esperado:** as operações de Ícaro passam a ser negadas imediatamente; a organização
  deixa de aparecer no seletor dele; revogação na auditoria.

### UAT-LUME-07 — Limite FREE bloqueia o sexto projeto
- **Persona:** MANAGER (Bianca).
- **Pré-condições:** plano FREE; cinco projetos ativos.
- **Passos:** 1) abrir a tela de consumo; 2) tentar criar o sexto projeto.
- **Resultado esperado:** consumo exibe 5 de 5; criação rejeitada com explicação do limite e
  indicação da área de planos; nenhum projeto criado.

### UAT-LUME-08 — Contratar o PRO via Pix e ativar após confirmação
- **Persona:** OWNER (Marina).
- **Pré-condições:** UAT-LUME-07 aprovado; sandbox de pagamento disponível.
- **Passos:** 1) abrir planos e comparar FREE e PRO; 2) escolher o PRO e conferir o resumo
  (valor e período definidos pelo servidor); 3) escolher Pix; 4) copiar o código Pix; 5) simular
  o pagamento no sandbox; 6) acompanhar o status; 7) criar o sexto projeto.
- **Resultado esperado:** QR Code, Pix Copia e Cola, valor e validade exibidos; após a
  confirmação verificada no servidor, plano PRO ativo com limite de 50; sexto projeto criado;
  pagamento no histórico de pagamentos, e não na auditoria geral, que não mostra nada financeiro.

### UAT-LUME-09 — Pix pendente ou expirado não ativa o PRO
- **Persona:** OWNER (Marina).
- **Pré-condições:** plano FREE.
- **Passos:** 1) gerar cobrança Pix; 2) não pagar; 3) consultar planos e tentar criar projeto
  acima do limite; 4) aguardar ou simular a expiração; 5) gerar nova cobrança.
- **Resultado esperado:** plano permanece FREE durante a pendência e após a expiração; estado da
  cobrança exibido de forma compreensível; nova cobrança permitida após a expiração.

### UAT-LUME-10 — Recarregar a página e clique duplo não duplicam a cobrança
- **Persona:** OWNER (Marina).
- **Pré-condições:** plano FREE; nenhuma cobrança em aberto.
- **Passos:** 1) clicar duas vezes rapidamente em confirmar pagamento; 2) recarregar a página;
  3) fechar e reabrir o navegador; 4) voltar ao checkout.
- **Resultado esperado:** uma única cobrança existe; a mesma cobrança é reapresentada após
  recarregar ou reabrir; o histórico mostra um único pagamento.

### UAT-LUME-11 — Arquivar projeto libera quota
- **Persona:** MANAGER (Tiago).
- **Pré-condições:** Tiago atribuído a um projeto concluído.
- **Passos:** 1) arquivar o projeto, confirmando a operação; 2) consultar o consumo; 3) tentar
  criar tarefa no projeto arquivado.
- **Resultado esperado:** projeto sai da lista de ativos e continua consultável; consumo reduz em
  um; operação incompatível com o estado arquivado rejeitada; arquivamento na auditoria.

### UAT-LUME-12 — Painel com dados reais e uso pelo celular
- **Persona:** MANAGER (Bianca).
- **Pré-condições:** projetos e tarefas em estados variados.
- **Passos:** 1) abrir o painel em desktop e conferir os números com as listas dos projetos de que
  Bianca participa (é o que o papel dela lê, e a tela diz isso); 2) repetir em
  viewport de celular; 3) atualizar o status de uma tarefa pelo celular.
- **Resultado esperado:** indicadores coincidem com os dados desses projetos; navegação e
  atualização de tarefa utilizáveis no celular; a organização atual está identificada na tela.

### UAT-LUME-13 — Contato do cliente em modo leitura
- **Persona:** VIEWER (Helena).
- **Pré-condições:** Helena convidada como VIEWER e atribuída a um projeto.
- **Passos:** 1) abrir o projeto atribuído; 2) tentar editar uma tarefa; 3) tentar abrir outro
  projeto, a lista de membros e a auditoria.
- **Resultado esperado:** leitura do projeto atribuído; toda tentativa de alteração negada;
  demais áreas inacessíveis. **Restrição conhecida:** Helena vê todas as tarefas do projeto
  (questão Q1 do discovery).

### UAT-LUME-14 — Usuário da Lume não acessa dados da Vértice
- **Persona:** MEMBER (Lara).
- **Pré-condições:** organização `vertice-servicos` com projetos; identificadores de B conhecidos
  pelo executor.
- **Passos:** 1) substituir o identificador da organização na URL pelo de B; 2) abrir por URL
  direta um projeto de B; 3) repetir enviando requisições manuais com a sessão de Lara.
- **Resultado esperado:** todas as tentativas respondem como recurso inexistente; nenhum dado de
  B é exibido ou alterado.

## 4. Casos — Vértice Serviços Empresariais

### UAT-VERT-01 — Provisionar a organização e definir o OWNER
- **Persona:** OWNER (Roberto).
- **Pré-condições:** conta de Roberto no Keycloak; slug `vertice-servicos` livre.
- **Passos:** 1) autenticar e criar a organização; 2) tentar criar outra organização com o mesmo
  slug.
- **Resultado esperado:** organização ativa com Roberto como OWNER e plano FREE; slug duplicado
  rejeitado; nenhum dado da Lume visível.

### UAT-VERT-02 — Distribuir papéis segregados por função
- **Persona:** ADMIN (Paulo).
- **Pré-condições:** Paulo e Sônia como ADMIN.
- **Passos:** 1) convidar Denise (MANAGER), um analista (MEMBER) e Vera (VIEWER); 2) após os
  aceites, conferir a lista de membros; 3) cada perfil confere o que consegue ver e fazer.
- **Resultado esperado:** cada pessoa exerce somente as ações do seu papel, conforme
  [`../product/ACCESS_CONTROL_MATRIX.md`](../product/ACCESS_CONTROL_MATRIX.md).

### UAT-VERT-03 — Bloqueio de escalada de privilégio e do último OWNER
- **Persona:** ADMIN (Paulo) e MANAGER (Denise).
- **Pré-condições:** Roberto é o único OWNER.
- **Passos:** 1) Denise tenta alterar o próprio papel; 2) Paulo tenta promover-se a OWNER;
  3) Paulo tenta remover ou rebaixar Roberto; 4) Roberto tenta sair da organização.
- **Resultado esperado:** todas as tentativas negadas; a organização permanece com ao menos um
  OWNER.

### UAT-VERT-04 — Consultar a trilha de auditoria
- **Persona:** ADMIN (Sônia).
- **Pré-condições:** ações anteriores realizadas (convites, projetos, tarefas, pagamento).
- **Passos:** 1) abrir a auditoria; 2) localizar quem alterou o papel de um membro e quando;
  3) navegar pelas páginas; 4) Vera (VIEWER) tenta abrir a auditoria.
- **Resultado esperado:** eventos com ator, ação, recurso e horário; paginação estável; nenhum
  token, senha ou dado de cartão; o pagamento feito antes não aparece, porque a trilha não mostra
  eventos de pagamento a nenhum papel (o OWNER os vê no histórico de pagamentos), mas a ativação do
  plano aparece; não existe ação de edição ou exclusão; Vera não acessa.

### UAT-VERT-05 — Projeto de contrato com equipe atribuída
- **Persona:** MANAGER (Denise).
- **Pré-condições:** plano PRO ativo; analistas com membership.
- **Passos:** 1) criar o projeto "Contratante Boreal — Back-office administrativo"; 2) atribuir
  a equipe do contrato; 3) analista de outro contrato tenta abrir o projeto.
- **Resultado esperado:** projeto criado; equipe atribuída enxerga; analista não atribuído não
  enxerga.

### UAT-VERT-06 — Atualização concorrente com ETag
- **Persona:** MANAGER (Denise) e MEMBER (analista).
- **Pré-condições:** uma tarefa aberta em duas sessões diferentes.
- **Passos:** 1) as duas sessões carregam a mesma tarefa; 2) a primeira salva uma alteração;
  3) a segunda tenta salvar outra alteração sem recarregar.
- **Resultado esperado:** a segunda gravação é rejeitada por versão desatualizada, com orientação
  para recarregar; a alteração da primeira é preservada.

### UAT-VERT-07 — Integração M2M consulta projetos e tarefas
- **Persona:** Integrador (Otávio), pelo SGC fictício.
- **Pré-condições:** service principal `sgc-vertice` vinculado ao tenant, com os escopos
  `projects:read` e `tasks:read`; projeto de contrato existente, com tarefas em estados diferentes.
- **Passos:** 1) obter token por Client Credentials; 2) listar projetos com paginação por cursor;
  3) ler um projeto; 4) listar as tarefas dele, com e sem o filtro de estado; 5) ler uma tarefa;
  6) tentar criar uma tarefa; 7) exceder o limite de requisições.
- **Resultado esperado:** leituras concluídas, com os mesmos dados que a tela mostra; a tentativa de
  criação responde `403` e nada é gravado; excesso responde `429` com `Retry-After`; todos os erros em
  Problem Details com `correlationId`. As leituras não geram evento de auditoria.
- **Fora deste caso:** criar e atualizar tarefas pelo SGC, a outra metade de VERT-FR-07, não atendida
  no P0 (`GOV-34`; confirmação do responsável pendente em `GOV-45`).

### UAT-VERT-08 — Integração M2M negada fora do tenant ou sem escopo
- **Persona:** Integrador (Otávio).
- **Pré-condições:** identificador do tenant da Lume conhecido pelo executor.
- **Passos:** 1) chamar a API sem token; 2) com token expirado; 3) com token só de
  `projects:read`, tentar listar tarefas; 4) com token válido, apontar para o tenant da Lume.
- **Resultado esperado:** `401` nos dois primeiros; `403` no terceiro; no quarto, resposta que
  não revela a existência de recursos de outro tenant; nenhum dado da Lume lido ou alterado.

### UAT-VERT-09 — Contratar o PRO com cartão de crédito
- **Persona:** OWNER (Roberto), com Sônia presente.
- **Pré-condições:** plano FREE; cartão de teste de crédito publicado pelo PagBank para o sandbox.
- **Passos:** 1) abrir planos e escolher o PRO; 2) conferir o total à vista; 3) informar os
  dados do cartão de teste; 4) confirmar; 5) acompanhar o status; 6) abrir o histórico de
  pagamentos.
- **Resultado esperado:** após a confirmação verificada no servidor, PRO ativo com limite de 50;
  pagamento no histórico com método, valor e data; nenhum dado completo de cartão exibido.

### UAT-VERT-10 — Contratar o PRO com débito e autenticação 3DS
- **Persona:** OWNER (Roberto).
- **Pré-condições:** organização de teste isolada no plano FREE; cartão de teste de débito com
  3DS publicado pelo PagBank para o sandbox.
- **Passos:** 1) escolher débito; 2) informar o cartão de teste; 3) concluir o desafio de
  autenticação; 4) acompanhar o status.
- **Resultado esperado:** autenticação concluída; PRO ativo após a confirmação. Se o sandbox ou o
  emissor de teste não permitirem o fluxo, registrar a limitação real e o impacto; o caso fica
  `Bloqueado`, não `Aprovado`.

### UAT-VERT-11 — Pagamento recusado preserva o plano e aparece no histórico
- **Persona:** OWNER (Roberto).
- **Pré-condições:** plano FREE; cartão de teste que resulta em recusa (a validar).
- **Passos:** 1) tentar contratar com o cartão de recusa; 2) conferir o plano; 3) abrir o
  histórico; 4) escolher outro método e concluir.
- **Resultado esperado:** recusa exibida de forma compreensível; plano permanece FREE; tentativa
  recusada no histórico; nova tentativa com outro método permitida.

### UAT-VERT-12 — Notificação financeira duplicada não duplica a ativação
- **Persona:** OWNER (Roberto), com apoio do FDE para o reenvio.
- **Pré-condições:** pagamento confirmado em sandbox.
- **Passos:** 1) reenviar a mesma notificação do provedor; 2) conferir assinatura, vigência,
  histórico e auditoria.
- **Resultado esperado:** uma única assinatura PRO, com a vigência original; um único evento de
  ativação.

### UAT-VERT-13 — Membership revogada perde o acesso
- **Persona:** ADMIN (Paulo).
- **Pré-condições:** analista autenticado, com tarefa atribuída.
- **Passos:** 1) Paulo revoga a membership; 2) o analista tenta atualizar a tarefa na sessão
  aberta; 3) Paulo confere o responsável das tarefas do analista.
- **Resultado esperado:** operações do analista negadas imediatamente; as tarefas que estavam com ele
  ficam sem responsável, na mesma operação (`GOV-05`); a revogação e cada tarefa que ficou sem
  responsável aparecem na auditoria.

### UAT-VERT-14 — Pessoa com duas organizações alterna o contexto
- **Persona:** MEMBER (Íris), com membership na Lume e na Vértice.
- **Pré-condições:** Íris atribuída a um projeto em cada organização.
- **Passos:** 1) autenticar; 2) selecionar a Lume e listar projetos; 3) alternar para a Vértice e
  listar projetos; 4) com a Vértice selecionada, abrir por URL um projeto da Lume **usando o
  identificador da Vértice na rota**.
- **Resultado esperado:** cada contexto mostra somente os próprios dados; a organização atual
  está sempre identificada; a combinação incoerente do passo 4 responde como inexistente.

### UAT-VERT-15 — Manipulação de tenant no navegador e na API é negada
- **Persona:** MEMBER (analista) e Integrador (Otávio).
- **Pré-condições:** identificadores da Lume conhecidos pelo executor.
- **Passos:** 1) alterar no navegador o identificador da organização em URLs e em requisições;
  2) enviar cabeçalhos e parâmetros adicionais indicando outro tenant; 3) repetir pela API de
  integração.
- **Resultado esperado:** o servidor ignora qualquer indicação de tenant que não seja validada
  contra a membership (ou o vínculo do service principal); nenhuma leitura ou alteração de dados
  da Lume.

## 5. Critério de aceite do UAT

O UAT de uma organização é aceito quando todos os casos estão `Aprovado` ou `Aprovado com
restrição` registrada, sem defeito crítico ou alto em aberto. Casos `Bloqueado` por limitação
real do sandbox exigem registro do impacto e decisão explícita do responsável pelo projeto.

Referências: [HOMOLOGATION_PLAN.md](HOMOLOGATION_PLAN.md),
[REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md),
[`../product/USER_JOURNEYS.md`](../product/USER_JOURNEYS.md).
