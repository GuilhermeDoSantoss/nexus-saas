# Diagramas C4

> **Summary (EN):** C4 views of Nexus SaaS — System Context, Container, Component and
> Deployment. They are drawn with Mermaid `flowchart` (not the experimental Mermaid C4 syntax)
> so that they render reliably on GitHub.

Status: a aplicação descrita aqui existe, com os módulos P0. A integração com o
PagBank tem o adaptador do Pix e dos cartões e a tela de contratação, ainda sem nenhuma chamada ao
sandbox; o débito com 3DS vem desligado. Ainda não existem o boleto, os componentes P1 e a produção. O estado de cada parte está no [checklist](../../PROJECT_CHECKLIST.md).

| Nível | Arquivo | Pergunta que responde |
|---|---|---|
| 1 — System Context | [01-context.md](01-context.md) | Quem usa o Nexus SaaS e de quais sistemas externos ele depende? |
| 2 — Container | [02-container.md](02-container.md) | Quais unidades executáveis e de dados compõem a plataforma? |
| 3 — Component | [03-component.md](03-component.md) | Como a aplicação é dividida em módulos e camadas? |
| Deployment | [04-deployment.md](04-deployment.md) | Onde cada container executa em desenvolvimento, CI e produção de referência? |

## Convenções

- **Notação:** `flowchart` com `subgraph` para fronteiras. O suporte nativo a C4 no Mermaid
  ainda é experimental; a escolha por `flowchart` privilegia renderização estável no GitHub.
- **Linha tracejada / rótulo `P1`:** componente previsto como evolução operacional, fora do
  escopo essencial `P0`.
- **Rótulo "não provisionada":** topologia de referência, sem recursos criados.
- Nomes de módulos, superfícies HTTP e tabelas seguem
  [`ARCHITECTURE.md`](../ARCHITECTURE.md). Em caso de divergência, o `ARCHITECTURE.md` e os
  ADRs aceitos prevalecem e o diagrama deve ser corrigido.

## Documentos relacionados

- Fluxos dinâmicos: [`../sequence/`](../sequence/README.md)
- Modelo de dados e máquinas de estado: [`../data/`](../data/README.md)
- Decisões: [`../../adr/`](../../adr/README.md)
- Visões renderizadas como imagem, com o estado de cada elemento (implementado, planejado, em
  validação, futuro): [`../diagrams/`](../diagrams/README.md), visões 02, 03, 04 e 28
