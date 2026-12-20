# Capturas de tela

**Nenhuma captura existe ainda.** O sistema não tem tela, dashboard nem trace para mostrar: o que
está implementado é a fundação do backend. Esta pasta existe para registrar, antes da primeira
imagem, as regras que toda captura precisa cumprir.

> **English summary:** No screenshot exists yet. This folder holds the policy every future
> screenshot must follow: real captures of the running system only, synthetic data only, no secret
> or personal data, and a recorded origin (commit, command, date) for each image.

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

| Arquivo | O que demonstra | Commit | Como foi produzida | Data |
|---|---|---|---|---|
| — | — | — | — | — |
