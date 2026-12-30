# Personas — Nexus SaaS

> **Summary (EN):** Six proto-personas drive the product: OWNER, ADMIN, MANAGER, MEMBER, VIEWER
> and the Enterprise Integrator. For each one this document lists context, goals, pains, needs,
> jobs-to-be-done and what success looks like. These are assumption-based proto-personas, not the
> result of research with real users.

Status: **proto-personas**. Foram construídas a partir do briefing de iniciação e de suposições
sobre o segmento. **Não houve pesquisa, entrevista ou observação com usuários reais.** Cada
afirmação abaixo é uma hipótese a ser validada (ver
[Hipóteses e métricas](HYPOTHESES_AND_METRICS.md)).

As cinco primeiras personas correspondem aos papéis do produto; as permissões efetivas estão na
[Matriz de controle de acesso](ACCESS_CONTROL_MATRIX.md). Os exemplos citam as organizações
fictícias Agência Lume Digital e Vértice Serviços Empresariais; nomes e dados são sintéticos.

## Visão geral

| Persona | Papel no produto | Pergunta que precisa responder todo dia | Frequência de uso (hipótese) |
|---|---|---|---|
| OWNER | Dono da organização, comprador | "Minha operação está sob controle e cabe no plano?" | Semanal, intensa no onboarding e na contratação |
| ADMIN | Operação administrativa | "As pessoas certas têm o acesso certo?" | Várias vezes por semana |
| MANAGER | Gestão de projetos e tarefas | "O que está atrasado e quem está com o quê?" | Diária |
| MEMBER | Execução | "O que eu preciso fazer agora?" | Diária |
| VIEWER | Acompanhamento | "Em que pé está o projeto?" | Ocasional |
| Integrador empresarial | Integração de sistemas | "Como conecto o sistema da empresa com segurança?" | Concentrada na implantação |

---

## OWNER

**Contexto.** Sócio ou diretor de uma pequena empresa. Criou a organização, responde pelo
orçamento e pela escolha de ferramentas. Exemplo sintético: a sócia-diretora da Agência Lume
Digital, que hoje acompanha projetos de clientes em planilhas compartilhadas.

| Aspecto | Descrição |
|---|---|
| Objetivos | Ter visão única da operação; controlar quem acessa o quê; saber quando o plano gratuito deixa de bastar; contratar sem burocracia |
| Dores | Planilhas divergentes; não saber quem alterou algo; receio de dados da empresa expostos em ferramenta compartilhada; contratação que depende de contato comercial |
| Necessidades | Onboarding em minutos; administração de membros e papéis; visão de consumo e limite; checkout com Pix, débito ou crédito; histórico de pagamentos; garantia de que não ficará sem dono na organização |
| Jobs-to-be-done | "Quando abro a empresa na plataforma, quero colocar minha equipe para trabalhar no mesmo dia." · "Quando atinjo o limite de projetos, quero ampliar a capacidade sem parar a operação." · "Quando alguém sai da empresa, quero cortar o acesso imediatamente." |
| Sucesso | Organização criada, equipe convidada e primeiro projeto no ar na primeira sessão; upgrade concluído sozinho; nenhum acesso indevido |
| Critério de decisão de compra | Confiança no isolamento, preço previsível, simplicidade |
| Riscos percebidos | Ser cobrado duas vezes; perder dados ao voltar para o plano gratuito |

**Implicações para o produto:** somente o OWNER contrata o PRO e vê pagamentos; a organização
nunca pode ficar sem OWNER; expiração do PRO preserva os dados.

---

## ADMIN

**Contexto.** Pessoa de operações ou administrativo que mantém a casa em ordem para o OWNER.
Exemplo sintético: a coordenadora administrativa da Vértice Serviços Empresariais, responsável por
entrada e saída de colaboradores.

| Aspecto | Descrição |
|---|---|
| Objetivos | Manter a lista de membros correta; convidar e remover pessoas rapidamente; responder perguntas de auditoria interna |
| Dores | Acessos esquecidos após desligamentos; convites enviados por canais informais; nenhuma trilha do que foi feito |
| Necessidades | Convidar, revogar convites, ajustar papéis de não-owners, remover membros; consultar auditoria; administrar projetos da organização |
| Jobs-to-be-done | "Quando alguém entra, quero dar o acesso mínimo necessário." · "Quando me perguntam quem fez uma mudança, quero responder com evidência." |
| Sucesso | Nenhum membro com acesso além do necessário; auditoria responde às perguntas sem recorrer ao suporte |
| Limites do papel | Não contrata plano nem faz operações financeiras; não promove ninguém a OWNER; não atua sobre OWNERs. Atua sobre os demais membros, inclusive outros ADMINs (decisão `GOV-16`, 2026-12-20) |

**Implicações para o produto:** o limite do ADMIN (nunca conceder OWNER e nunca atuar sobre um
OWNER) é a principal barreira contra escalada de privilégios e precisa ser testado em todas as
combinações.

---

## MANAGER

**Contexto.** Gerente de projetos ou líder de equipe. Exemplo sintético: o gerente de contas da
Agência Lume Digital, que coordena três projetos de clientes ao mesmo tempo.

| Aspecto | Descrição |
|---|---|
| Objetivos | Criar e estruturar projetos; distribuir tarefas; saber o que está parado |
| Dores | Tarefas sem responsável; status pedido por mensagem; duas pessoas editando a mesma coisa e uma sobrescrevendo a outra |
| Necessidades | Criar projetos; atribuir membros e responsáveis; mover tarefas entre estados válidos; aviso claro ao atingir o limite de projetos; proteção contra edição concorrente |
| Jobs-to-be-done | "Quando um cliente novo chega, quero abrir o projeto e distribuir o trabalho em poucos minutos." · "Quando reviso a semana, quero ver o que está bloqueado." |
| Sucesso | Todo projeto com membros e tarefas atribuídas; nenhuma atualização perdida; ciência antecipada do limite |
| Limites do papel | Atua apenas nos projetos em que está atribuído; não gerencia membros da organização; não vê auditoria nem pagamentos |

**Implicações para o produto:** ao criar um projeto, o MANAGER é atribuído automaticamente a ele;
a mensagem de quota excedida deve dizer quem pode resolver (o OWNER) e como.

---

## MEMBER

**Contexto.** Colaborador que executa o trabalho. Exemplo sintético: uma designer da Agência Lume
Digital alocada em dois projetos.

| Aspecto | Descrição |
|---|---|
| Objetivos | Saber o que precisa fazer; atualizar o andamento sem burocracia |
| Dores | Ser cobrado por tarefa que não sabia ser sua; preencher status em vários lugares |
| Necessidades | Ver os projetos em que está; ver suas tarefas; atualizar estado e progresso das tarefas atribuídas a si |
| Jobs-to-be-done | "Quando começo o dia, quero ver minhas tarefas pendentes." · "Quando termino algo, quero registrar em um clique." |
| Sucesso | Lista pessoal confiável; atualização em poucos segundos |
| Limites do papel | Não cria projetos nem tarefas; não reatribui tarefas; não vê projetos em que não está |

**Implicações para o produto:** a restrição "somente tarefas atribuídas a mim" é uma regra de
autorização por recurso, não apenas de interface.

---

## VIEWER

**Contexto.** Pessoa que acompanha sem executar: cliente interno, diretoria, auditoria. Exemplo
sintético: o analista de qualidade da Vértice Serviços Empresariais, que confere o andamento de
contratos.

| Aspecto | Descrição |
|---|---|
| Objetivos | Consultar o andamento de projetos autorizados |
| Dores | Depender de alguém para receber um relatório; receber acesso amplo demais só para consultar |
| Necessidades | Leitura de projetos e tarefas dos projetos em que foi incluído |
| Jobs-to-be-done | "Quando preciso de um status, quero consultar sozinho sem risco de alterar nada." |
| Sucesso | Consulta autônoma; impossibilidade de alterar qualquer dado |
| Limites do papel | Somente leitura; não vê a lista de membros da organização, auditoria nem pagamentos |

**Implicações para o produto:** nenhuma ação de escrita pode ser alcançada por um VIEWER, nem por
chamada direta à API.

---

## Integrador empresarial

**Contexto.** Desenvolvedor ou analista de sistemas do cliente (ou de um parceiro) que conecta um
sistema externo ao Nexus SaaS. Não usa a interface web no dia a dia. Exemplo sintético: o analista
de sistemas da Vértice Serviços Empresariais, que quer abrir projetos a partir do sistema de
contratos da empresa.

| Aspecto | Descrição |
|---|---|
| Objetivos | Integrar com segurança, com contrato estável e erros previsíveis |
| Dores | APIs sem documentação fiel; erros genéricos; credenciais compartilhadas entre ambientes; receio de afetar dados de outra empresa |
| Necessidades | Credencial de serviço (Client Credentials) vinculada a um tenant; OpenAPI correspondente ao comportamento real; erros padronizados; idempotência em criações; paginação estável |
| Jobs-to-be-done | "Quando integro um sistema, quero saber exatamente o que cada chamada faz e o que cada erro significa." · "Quando uma chamada falha por timeout, quero repetir sem criar duplicata." |
| Sucesso | Integração concluída lendo apenas a documentação; nenhum efeito duplicado em retries; token sem escopo ou vínculo é recusado |
| Limites | O service principal só atua no tenant ao qual foi vinculado e dentro dos scopes concedidos |

**Implicações para o produto:** no P0 a API de integração (`/api/v1`) é somente leitura (`GOV-34`): o
service principal lê projetos e tarefas da organização a que foi vinculado, com os scopes
`projects:read` e `tasks:read` ([PRD](PRD.md), `FR-IAM-08` e `FR-IAM-09`;
[API de integração](../architecture/INTEGRATION_API.md)). O que esta persona quer gravar (abrir
projetos, com idempotência nas criações) **não é atendido no P0**; a confirmação do responsável está
pendente em `GOV-45`.

---

## O que estas personas não cobrem

- Administrador da plataforma (operador do SaaS): tratado em runbooks de operação, não como
  persona de produto no P0.
- Usuário final de clientes dos nossos clientes: fora do escopo.
- Comprador corporativo com exigências de SSO e compliance: considerado apenas no P2.

## Próximo passo de validação

Antes de tratar qualquer persona como validada: realizar ao menos entrevistas com representantes
reais do segmento e revisar dores, necessidades e critérios de decisão. Até lá, usar estas
descrições apenas para orientar requisitos e critérios de aceite.
