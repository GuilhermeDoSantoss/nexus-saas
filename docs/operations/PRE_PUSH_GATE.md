# Gate pré-push (`INC-02`)

> **English summary.** `scripts/git-hooks/pre-push` refuses a push unless the mandatory gates pass:
> Gitleaks (the image pinned in CI) over exactly the commits being published, the naming gate and
> the full build gate. It decides by exit codes only and fails closed. Install once per clone with
> `scripts/install-git-hooks.sh`. A CI job runs its self-test on every pull request. Git itself can
> skip hooks (`--no-verify`), so CI remains the authority.

## 1. Por que existe

Duas vezes um valor sintético que o Gitleaks classifica como credencial chegou a uma branch
publicada (`INC-01`, `INC-02`). Na segunda, a varredura rodou antes do push, mas o comando
encadeado leu a última linha do scanner em vez do código de saída e publicou mesmo assim. Como o CI
varre todas as branches, uma branch dessas deixa vermelho todo run do repositório, inclusive o da
`main`. Uma regra escrita não bastou; o hook transforma a regra em bloqueio.

## 2. Instalação

```bash
scripts/install-git-hooks.sh
```

O instalador aponta `core.hooksPath` para `scripts/git-hooks`, versionado: o hook muda junto com o
repositório e é revisado como código. Uma cópia em `.git/hooks` ficaria desatualizada sem aviso.
Precisa de `git`, Docker em execução e o ambiente do build (o mesmo do `./gradlew check`).

## 3. Funcionamento

Em cada `git push`, o hook recebe do git as refs publicadas e executa, nesta ordem:

| Gate | O que roda | Escopo |
|---|---|---|
| `secrets` | Gitleaks, a imagem fixada em `GITLEAKS_IMAGE` do `.github/workflows/ci.yml`, modo `git`, `--redact`, `--exit-code 1` | Exatamente os commits do push: `remoto..local` numa branch existente; numa branch ou tag nova, todo commit que nenhuma branch do remoto tem |
| `naming` | `scripts/check-naming.sh` | O repositório |
| `build` | `./gradlew clean check --no-build-cache` | O gate completo do CI |

Regras de decisão:

- Só o código de saída 0 passa. No Gitleaks, `1` é um achado e qualquer outro código é falha do
  scanner; os dois bloqueiam.
- Código 0 sem commit lido também bloqueia: se o push carrega commits (`git rev-list --no-merges
  --count`) e o Gitleaks informa `0 commits scanned` (ou nenhuma contagem), a varredura não valeu.
  Essa leitura da saída só acrescenta motivo de bloqueio; passar continua exigindo código 0.
- Falha fechada: Docker ausente ou parado, `GITLEAKS_IMAGE` ilegível ou gate com erro bloqueiam o
  push como um achado.
- Exclusão de branch não publica commit e não é varrida.
- Bloqueado, nada é enviado: o remoto não muda.

## 4. Evidências

`scripts/git-hooks/test-pre-push.sh` cria um repositório e um remoto descartáveis, gera uma
credencial sintética em tempo de execução (nenhum valor desses existe no repositório) e usa a imagem
real do Gitleaks. O job `Pre-push gate self-test` do CI roda o mesmo script em todo PR.

| Cenário | Esperado |
|---|---|
| Push limpo | Publicado |
| Commit com credencial | Recusado; remoto inalterado |
| Credencial apagada num commit posterior | Recusado: o histórico enviado ainda a contém |
| O mesmo histórico como branch nova | Recusado; a branch não é criada |
| Scanner falha (código 2) | Recusado |
| Scanner sai com 0 sem ler commit | Recusado |
| Commit descartado localmente, push limpo | Publicado |

Mutações do hook, cada uma revertida: ignorar o achado (código 1), ignorar a falha do scanner
(outros códigos) e ignorar a varredura vazia. As três foram reprovadas pelo autoteste.

**Por que a regra da varredura vazia existe.** Numa das cerca de 30 execuções do autoteste durante o
desenvolvimento, um commit com a credencial sintética foi publicado no remoto descartável: o hook
recebeu código 0 do Gitleaks. A falha não se repetiu em mais 36 execuções, e a chave sintética foi
detectada em 46 de 46 varreduras diretas, então a causa mais provável é uma leitura vazia do
repositório dentro do container, que o Gitleaks registra sem mudar o código de saída. Sem
reprodução, a correção fecha a classe inteira: código 0 sem commit lido bloqueia. Depois dela, 13 de
13 execuções do autoteste passaram.

## 5. Limitações

- O git permite pular hooks (`git push --no-verify`, ou outro `core.hooksPath`). O hook protege
  quem o instalou; o CI continua sendo a autoridade e não foi alterado.
- `NEXUS_PRE_PUSH_GATES` restringe os gates de propósito (o autoteste usa só `secrets`, porque o
  repositório descartável não tem o projeto). O hook avisa em destaque quando a lista é reduzida.
- O gate `build` roda sobre a árvore de trabalho, não sobre o commit enviado: alterações não
  commitadas entram no resultado. Faça o push com a árvore limpa.
- Um commit do remoto que não existe localmente (force push sobre trabalho nunca buscado) não pode
  ser delimitado; o push bloqueia até o `git fetch`.
- O gate `build` leva alguns minutos e precisa de Docker (Testcontainers). Na máquina de referência
  de 4 GB ele é o mesmo custo do gate completo que a regra do projeto já exige antes do push.
- A contagem de commits lidos vem do log do Gitleaks (`N commits scanned`). Se o formato mudar numa
  versão futura, a contagem some e o push bloqueia (falha fechada) até o hook ser ajustado.
- Um commit sem diff (`git commit --allow-empty`) sozinho num push pode não ser contado pelo
  Gitleaks; nesse caso raro o push bloqueia.
- O Gitleaks só reconhece o que suas regras descrevem. Um exemplo de documentação deve ser
  visivelmente sintético; `OpenApiExamplesConformanceTest` cobra isso no contrato OpenAPI.
