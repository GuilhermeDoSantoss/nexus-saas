# Capturas de tela

Capturas reais do sistema em execução. Esta pasta guarda as imagens, as regras que toda captura
precisa cumprir e a origem de cada uma. As primeiras são da interface web: a landing page, a página
de início, a referência do Design System e os estados dos componentes que conversam com a API. As
telas do produto entram conforme forem entregues.

As capturas da landing page são da página real. As duas figuras do produto que aparecem dentro dela
são ilustrações desenhadas em HTML e CSS, rotuladas como tal na própria página (regra 1: a captura
mostra o sistema como ele é, e o sistema, hoje, mostra uma ilustração rotulada).

> **English summary:** Real captures of the running system, with the policy each one must follow:
> synthetic data only, no secret or personal data, and a recorded origin (commit, how it was
> produced, date) for each image. The first ones show the web interface foundation.

## Regras

1. **Só captura real.** A imagem mostra o sistema em execução, no commit registrado. Não se usa
   maquete, montagem, imagem gerada por modelo de IA nem captura de outro produto.
2. **Só dados sintéticos.** As organizações são as fictícias do projeto (Agência Lume Digital e
   Vértice Serviços Empresariais) ou dados gerados para a demonstração.
3. **Nada sensível na imagem.** Antes de versionar, confira que não aparecem token, cookie,
   senha, chave, valor do `.env`, e-mail real, nome de pessoa real, endereço interno ou dado de
   pagamento. Na dúvida, refaça a captura; não se borra uma imagem para aproveitá-la.
4. **Origem registrada.** Cada captura entra na tabela abaixo com o commit, o comando ou a
   jornada que a produziu e a data. Resultado de teste ou de pipeline só é capturado de uma
   execução real, com o identificador da execução.
5. **Tema claro e escuro quando a tela tiver os dois.** Nome do arquivo:
   `<capacidade>-<o-que-mostra>.<light|dark>.png`, em minúsculas e com hífen.
6. **Texto alternativo obrigatório** onde a imagem for usada, descrevendo o que ela demonstra.
7. **Captura desatualizada é defeito de documentação.** Mudou a tela, refaz a captura na mesma
   entrega.

## Capturas previstas

Cada linha passa a existir quando a capacidade correspondente estiver executável. Os
identificadores são os do [checklist](../../PROJECT_CHECKLIST.md).

| Captura | Depende de |
|---|---|
| Dashboard da aplicação | `WEB-05` |
| Gestão de membros e convites | `WEB-06` |
| Gestão de projetos e tarefas | `WEB-07` |
| Planos, consumo e limites | `WEB-08` |
| Checkout e acompanhamento do pagamento | `WEB-09`, `PAY-11` |
| Dashboards do Grafana | `OBS-04` |
| Traces de uma requisição | `OBS-03` |
| Execução do pipeline no GitHub Actions | `FND-08` (pode ser capturada desde já; ainda não foi) |
| Teste de concorrência de quota | `ENT-03` |
| Evidência de isolamento entre organizações | `ISO-05` |

## Capturas existentes

Todas em densidade 2 (`deviceScaleFactor: 2`), Chromium do Playwright 1.63.0, idioma `pt-BR`.
"Commit" é o commit do código que estava em execução; as imagens foram versionadas no commit
seguinte, de documentação.

| Arquivo | O que demonstra | Commit | Como foi produzida | Data |
|---|---|---|---|---|
| `web-entry-page.light.png` | Landing page (`/`) em 1440 px, primeira tela: cabeçalho, aviso "Em construção", apresentação e a ilustração rotulada do projeto | `9eeddf5` | Ambiente do Compose (`docker compose up --detach --no-build --wait`, imagem construída com o build da interface desse commit; o documento servido foi comparado byte a byte com o `dist/`), `page.goto('/')` e captura da área visível, viewport de 1440 × 900 | 2026-12-27 |
| `web-entry-page-mobile.light.png` | A mesma primeira tela em 390 px de largura | `9eeddf5` | Idem, com viewport de 390 × 844 | 2026-12-27 |
| `web-landing-page-full.light.png` | A landing page inteira em 1440 px, do cabeçalho ao rodapé. Alta demais para ser incorporada a um documento: é referenciada por link | `9eeddf5` | Idem, viewport de 1440 × 900 e captura da página inteira | 2026-12-27 |
| `web-landing-collaboration.light.png` | Seção Colaboração da landing page: os três passos, a ilustração rotulada da lista de membros e o que cada papel pode fazer | `9eeddf5` | Idem. A seção é recortada da captura da página inteira: a captura do elemento desenharia o cabeçalho fixo por cima dela | 2026-12-27 |
| `web-landing-plans.light.png` | Seção Planos da landing page: FREE e PRO lado a lado, o selo "Contratação ainda não disponível" e a nota de que o valor é o da homologação | `9eeddf5` | Idem | 2026-12-27 |
| `web-start-page.light.png` | Página de início (`/home`) depois do login | `2dc6087` | Ambiente do Compose; login no Keycloak com a pessoa sintética do realm local (`ana.synthetic`), viewport de 1440 × 900. A captura é do segundo login: no primeiro, a página mostra a mensagem de primeiro acesso. O identificador mostrado é o da identidade sintética no banco local | 2026-12-27 |
| `web-design-system-tokens.light.png` | Referência do Design System: marca, cores e tipografia | `2dc6087` | Servidor de desenvolvimento (`npm run dev`), `styleguide.html`, captura da seção de fundamentos | 2026-12-27 |
| `web-design-system-components.light.png` | Referência do Design System: botões, formulários, badges, avatares, alertas e tabela | `2dc6087` | Servidor de desenvolvimento, `styleguide.html`, captura das seções de componentes. Os nomes e tarefas mostrados são fictícios e existem só nessa página | 2026-12-27 |
| `web-form-unknown-outcome.light.png` | Formulário depois de uma alteração que terminou sem confirmação: a mensagem manda conferir antes de repetir e o conteúdo digitado continua no campo | `30b224d` | Servidor de desenvolvimento, `styleguide.html`, seção do formulário com envio, em 1440 px. A resposta é simulada pela própria página ("Sem resposta: resultado desconhecido"); nenhum servidor foi chamado | 2026-12-27 |
| `web-session-ended.light.png` | Aviso de sessão encerrada como diálogo, com a entrada em outra aba e a ida para a página de entrada | `30b224d` | Servidor de desenvolvimento, `styleguide.html`, botão "Simular sessão encerrada", viewport de 1440 × 900. A perda de sessão é simulada pela página | 2026-12-27 |
| `web-session-ended-inside-dialog-mobile.light.png` | O mesmo aviso desenhado dentro de um diálogo da página que já estava aberto, entre o título e o corpo, com o campo ainda preenchido | `30b224d` | Idem, com o diálogo "Novo projeto" aberto e viewport de 390 × 844. O nome digitado é fictício | 2026-12-27 |

A interface tem só o tema claro; por isso não há variante `.dark` dessas capturas (regra 5).
