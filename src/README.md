# Norte Data · Front-end

Interface web do Norte Data em **Vue 3**. Foi desenhada em torno de uma ideia: o usuário precisa
**ver os erros da planilha antes de qualquer gravação**. Ele envia o arquivo, confere o relatório
de validação, corrige o que der e só então libera as linhas boas para o servidor. Depois,
acompanha a carteira em um dashboard de leitura rápida.

| | Endereço |
|---|---|
| Produção (Vercel) | `https://norte-data.vercel.app/` |
| Desenvolvimento | <http://localhost:5173> |

[← Voltar ao README geral](../README.md)

> **Esta camada vive na raiz do repositório.** O projeto Vite (`index.html`, `package.json`,
> `vite.config.js`) está um nível acima; este arquivo documenta o código-fonte de `src/`. Os
> comandos `npm` são executados **na raiz**, não aqui.

---

## Sumário

1. [Stack](#stack)
2. [O que esta camada faz](#o-que-esta-camada-faz)
3. [Por que validar no navegador](#por-que-validar-no-navegador)
4. [Arquitetura](#arquitetura)
5. [Estrutura de `src/`](#estrutura-de-src)
6. [Mapa de arquivos por domínio](#mapa-de-arquivos-por-domínio)
7. [Pinia: as stores](#pinia-as-stores)
8. [Regras de validação da planilha](#regras-de-validação-da-planilha)
9. [Axios: a camada de serviços](#axios-a-camada-de-serviços)
10. [Vue Router](#vue-router)
11. [Dashboard e gráficos](#dashboard-e-gráficos)
12. [Princípios de código](#princípios-de-código)
13. [Configuração, execução e build](#configuração-execução-e-build)

---

## Stack

| Pacote | Versão | Uso no projeto | Documentação |
|---|---|---|---|
| Vue 3 | 3.5 | Framework da interface, Composition API com `<script setup>` | <https://vuejs.org> |
| Vite | 8 | Servidor de desenvolvimento e build de produção | <https://vite.dev> |
| Vue Router | 4 | Navegação e controle de acesso às telas | <https://router.vuejs.org> |
| Pinia | 4 | Estado global: sessão, planilha e preferências de UI | <https://pinia.vuejs.org> |
| Axios | 1 | Cliente HTTP com interceptador de token | <https://axios-http.com> |
| SheetJS (`xlsx`) | 0.18 | Leitura do `.xlsx` no navegador | <https://sheetjs.com> |
| Chart.js + vue-chartjs | 4 / 5 | Gráficos do dashboard | <https://www.chartjs.org> |
| Tailwind CSS | 4 | Estilização por classes utilitárias | <https://tailwindcss.com> |

Tailwind entra pelo plugin oficial do Vite (`@tailwindcss/vite`), sem `tailwind.config.js` nem
PostCSS. O `src/style.css` tem só três linhas úteis: o `@import "tailwindcss"` e os dois `@source`
que dizem onde procurar classes (`src/**/*.vue` e o `index.html` da raiz). Não há tema, variável
de cor nem `@layer` customizado — as cores saem direto da paleta padrão do Tailwind, nas classes.

## O que esta camada faz

| Função | Onde acontece |
|---|---|
| **Cadastro e login** | `Cadastro.vue`, `Login.vue` + store `auth.js`. O cadastro nasce `PENDENTE` e depende de aprovação; o login guarda o token JWT |
| **Leitura e validação do `.xlsx`** | `UploadPlanilha.vue` + store `validacaoPlanilha.js`. A planilha é lida e conferida **dentro do navegador**, sem subir para o servidor |
| **Relatório de validação** | `RelatorioValidacao.vue`. Mostra linhas válidas, bloqueadas e com aviso, erro por erro, com linha e coluna |
| **Envio das linhas válidas** | Botão "Enviar para o Backend" em `RelatorioValidacao.vue` → `services/uploads.js` → `POST /api/uploads/validadas` |
| **Dashboards** | `Dashboard.vue` (indicadores, 5 gráficos, insights) e `Evolucao.vue` (séries temporais com filtro por ano) |
| **Carteira de clientes** | `Relatorios.vue` (tabela com busca e filtros) e `DetalheCliente.vue` |
| **Gestão de contas** | `Usuarios.vue` — aprovar e bloquear usuários, visível apenas para o perfil `ADMIN` |
| **Histórico de envios** | `HistoricoUploads.vue` — todos os lotes, com link direto para o painel daquele lote |

**Esta camada não acessa o banco de dados.** Todo dado chega por HTTP, via API Spring Boot. O
navegador não conhece host, usuário nem senha do PostgreSQL — e não deveria: qualquer credencial
embutida em um bundle JavaScript é pública por definição.

## Por que validar no navegador

A validação do front-end existe por **usabilidade**, não por segurança:

- **Resposta imediata.** O usuário vê todos os problemas da planilha em menos de um segundo, sem
  esperar ida e volta ao servidor — na planilha de teste, 38 linhas conferidas de uma vez.
- **Erro compreensível e localizado.** Cada mensagem diz a linha do Excel, a coluna e o que
  esperar: `Nível "E" fora do padrão (esperado A, B ou C)`.
- **Prevenção de erro.** O botão de envio fica desabilitado quando não há nenhuma linha
  aproveitável; colunas obrigatórias ausentes são apontadas antes de qualquer validação de dado.
- **Economia de tráfego.** Só as linhas aprovadas sobem — uma planilha inteira nunca é enviada.

Mas ela **não substitui a validação do servidor**, por um motivo simples: *a tela não é a única
porta de entrada da API*. Quem tiver um token pode chamar `POST /api/uploads/validadas` pelo
Thunder Client, pelo Postman ou por um script, sem passar por tela nenhuma. Além disso, o código
que roda no navegador é totalmente editável por quem o executa — desabilitar uma validação em
JavaScript é trivial.

Por isso as mesmas regras existem em três lugares, de propósito:

```mermaid
flowchart LR
    A["Navegador<br/>validacaoPlanilha.js"] -->|"linhas válidas"| B["Spring Boot<br/>LinhaUploadRequest + UploadValidacaoService"]
    B -->|"linhas aceitas"| C["Python<br/>limpeza.py"]
    A -.->|"usabilidade"| A
    B -.->|"autoridade: never trust the client"| B
    C -.->|"proteção do banco"| C
```

A camada do meio é a que **decide**. As outras duas ajudam: a primeira melhora a experiência, a
terceira protege o banco de dados contra qualquer coisa que tenha escapado.

> **Atenção à manutenção:** a tabela de segmentos aparece em `src/stores/validacaoPlanilha.js`
> (`SEGMENTOS_PADRAO`), em `UploadValidacaoService.java` (`SEGMENTOS_PADRAO`) e em
> `analytics-python/limpeza.py` (`SEGMENTOS`). As três têm **as mesmas 14 chaves** para os 6
> segmentos oficiais, e precisam continuar assim. Sinônimo que só uma camada conhece não derruba
> a linha — o ETL corrige no fim —, mas desaparece do relatório de validação: o usuário não vê o
> desvio que o sistema corrigiu. Mudou em um, mude nos três.

## Arquitetura

As telas nunca chamam a API diretamente. Toda requisição desce por uma store (Pinia) ou por um
serviço, e todo serviço usa a mesma instância do Axios.

```mermaid
flowchart LR
    V["View<br/>components/*.vue"] --> S["Store<br/>stores/*.js"]
    V --> SV["Service<br/>services/*.js"]
    S --> SV
    SV --> API["api.js<br/>instância do Axios"]
    API -->|"Authorization: Bearer token"| BE["API Spring Boot"]
    R["Vue Router<br/>router/index.js"] -.->|"lê auth.token e auth.usuario.perfil"| S
    L["Layout<br/>components/layout/"] --> V
```

Duas variações conscientes do caminho `View → Store → Service → API`:

- **Fluxo com estado compartilhado** (sessão e planilha) passa pela store: o token precisa
  sobreviver a troca de tela, e o resultado da validação é consumido por duas telas diferentes
  (`UploadPlanilha` e `RelatorioValidacao`).
- **Fluxo de leitura pontual** (dashboard, carteira, histórico) vai direto da view ao service.
  Guardar em store um dado que só uma tela usa e que é recarregado a cada visita acrescentaria
  estado sem benefício.

## Estrutura de `src/`

```
src/
├── main.js                       # cria o app, registra Pinia (com o plugin de persistência) e o Router
├── App.vue                       # só o <router-view />
├── style.css                     # import do Tailwind + os dois @source de varredura
├── router/
│   └── index.js                  # 14 rotas + guarda de navegação
├── stores/
│   ├── auth.js                   # sessão: token e usuário logado
│   ├── validacaoPlanilha.js      # leitura, validação e tratamento da planilha
│   ├── ui.js                     # preferência de sidebar recolhida
│   └── persistenciaSessao.js     # plugin do Pinia: salva a planilha no sessionStorage
├── services/
│   ├── api.js                    # instância única do Axios + interceptador de token
│   ├── uploads.js                # POST /api/uploads/validadas
│   ├── dashboard.js              # GET /api/dashboard e /api/dashboard/lotes
│   ├── dashboard.fixture.js      # dados de exemplo; só carrega com VITE_DASHBOARD_FIXTURE=1
│   ├── clientes.js               # GET /api/clientes, /filtros e /{id}
│   ├── usuarios.js               # GET e PATCH /api/admin/usuarios
│   └── consultores.js            # GET /consultores
├── components/
│   ├── layout/
│   │   ├── AppLayout.vue         # moldura das telas internas: sidebar + conteúdo + rodapé
│   │   ├── Sidebar.vue           # menu recolhível, com itens filtrados por perfil
│   │   └── Footer.vue
│   ├── LandingPage.vue           # apresentação pública
│   ├── Login.vue · Cadastro.vue
│   ├── UploadPlanilha.vue        # envio do arquivo
│   ├── RelatorioValidacao.vue    # relatório + botão de envio ao back-end
│   ├── Dashboard.vue             # indicadores, 5 gráficos e insights
│   ├── Evolucao.vue              # séries por mês, com filtro de ano
│   ├── Relatorios.vue            # tabela da carteira, com busca e filtros
│   ├── DetalheCliente.vue        # cadastro, serviços contratados e lote de origem
│   ├── HistoricoUploads.vue      # lotes enviados
│   ├── Usuarios.vue              # aprovação e bloqueio de contas (ADMIN)
│   ├── Perfil.vue                # dados da conta, preferência de menu e logout
│   ├── Consultores.vue           # listagem do CRUD legado das aulas 08/09
│   └── Erro404.vue               # fora do AppLayout: serve também deslogado
└── assets/                       # logotipo, ícones da sidebar e imagens
```

## Mapa de arquivos por domínio

| Domínio | Telas | Store | Service | Rota da API |
|---|---|---|---|---|
| **Sessão** | `Login.vue`, `Cadastro.vue`, `Perfil.vue` | `auth.js` | `api.js` (direto) | `/api/auth/login`, `/api/auth/register`, `/api/auth/me` |
| **Planilha** | `UploadPlanilha.vue`, `RelatorioValidacao.vue` | `validacaoPlanilha.js` | `uploads.js` | `POST /api/uploads/validadas` |
| **Dashboard** | `Dashboard.vue`, `Evolucao.vue` | — | `dashboard.js` | `/api/dashboard`, `/api/dashboard/lotes` |
| **Carteira** | `Relatorios.vue`, `DetalheCliente.vue` | — | `clientes.js` | `/api/clientes`, `/api/clientes/filtros`, `/api/clientes/{id}` |
| **Administração** | `Usuarios.vue` | `auth.js` (para o perfil) | `usuarios.js` | `/api/admin/usuarios` |
| **Histórico** | `HistoricoUploads.vue` | — | `dashboard.js` | `GET /api/dashboard/lotes` |
| **UI** | `AppLayout.vue`, `Sidebar.vue` | `ui.js` | — | — |

## Pinia: as stores

Cada store tem três partes: **state** (os dados), **getters** (valores derivados, recalculados
sozinhos quando o state muda) e **actions** (funções que alteram o state e falam com a API).

### `stores/auth.js` — sessão

| Parte | Item | Descrição |
|---|---|---|
| State | `token` | Token JWT; inicializado a partir do `localStorage` |
| | `usuario` | Nome, e-mail, perfil e status de quem está logado |
| Actions | `login(email, senha)` | `POST /api/auth/login`; guarda token e usuário no state e no `localStorage` |
| | `cadastrar(nome, email, senha)` | `POST /api/auth/register`; a conta nasce `PENDENTE` |
| | `carregarUsuario()` | `GET /api/auth/me`; relê o usuário, porque perfil e status mudam pelo lado do ADMIN sem o usuário refazer login |
| | `logout()` | Limpa o state e o `localStorage` |

### `stores/validacaoPlanilha.js` — planilha

| Parte | Item | Descrição |
|---|---|---|
| State | `nomeArquivo` | Nome do arquivo escolhido |
| | `linhas` | A planilha bruta, cada linha com `_linha` (o número real no Excel) |
| | `dadosTratados` | A mesma planilha com segmento e nível já padronizados — fica separada da bruta para a tela mostrar "antes × depois" |
| | `erros` | Um objeto por problema: `{ linha, campo, tipo, descricao }` |
| | `status` | `idle` · `processando` · `concluido` · `erro` |
| | `erroTemplate` | Mensagem quando o arquivo não segue o template ou não pôde ser lido |
| Getters | `totalRegistros`, `totalRegistrosComErro` | Contagens gerais |
| | `linhasBloqueadas`, `totalRegistrosBloqueados` | Linhas com erro **que impede o envio** |
| | `totalRegistrosValidos`, `totalRegistrosComAviso` | O que vai para o servidor, e quanto disso tinha um desvio corrigido |
| | `linhasValidas`, `linhasValidasTratadas` | As linhas aprovadas, brutas e já padronizadas |
| | `errosPorTipo`, `clientesPorNivel`, `clientesPorSegmento` | Agregações para os cartões do relatório |
| Actions | `processarArquivo(file)` | Lê o `.xlsx`, confere o cabeçalho, valida e trata |
| | `validarLinhas()` | Aplica todas as regras e preenche `erros` |
| | `tratarLinha(linha)` / `tratarDados()` | Devolve uma **cópia** padronizada; a planilha original nunca é alterada |
| | `resetar()` | Volta ao estado inicial |

#### Erro bloqueante × aviso

A distinção é o coração desta store. Os tipos `padronizacao` e `espaco_branco` são **avisos**:
entram no relatório, mas não barram a linha.

```js
const TIPOS_AVISO = ['padronizacao', 'espaco_branco']
```

O motivo é direto: `segmento = "IND."` é exatamente o desvio que o sistema existe para corrigir.
Tratar isso como erro bloqueante descartaria o segmento Indústria inteiro antes do ETL — foi um
bug real do projeto, que gravava 7 de 38 linhas. Hoje, dessas 38, apenas as 5 com erro real
(faturamento vazio, consultor vazio, código duplicado e dois níveis `E`) ficam de fora.

#### Persistência

O plugin `persistenciaSessao.js` salva **apenas** a store `validacaoPlanilha` no
`sessionStorage`, sob a chave `norte-data:validacaoPlanilha`. Escolha deliberada:

- **`sessionStorage`, não `localStorage`** — a planilha é dado temporário de um envio; deve
  desaparecer ao fechar a aba, não virar persistência permanente no navegador.
- **Reviver de datas** — o `xlsx` lê `data_contratacao` como objeto `Date`; `JSON.stringify` o
  transforma em texto ISO. Sem converter de volta na restauração, a formatação de data na tela
  quebraria.

A sessão do usuário (`auth.js`) usa `localStorage`, porque aí a intenção é o oposto: continuar
logado depois de fechar o navegador.

## Regras de validação da planilha

O arquivo precisa ter, no cabeçalho da primeira aba, as **7 colunas obrigatórias**:
`codigo_cliente`, `nome_cliente`, `consultor`, `segmento`, `nivel_cliente`, `faturamento_anual` e
`data_contratacao`. As opcionais são `servicos_contratados`, `cidade`, `uf` e `email`. A leitura é
**por nome de coluna**, nunca por posição — reordenar colunas não quebra nada; faltar uma
obrigatória interrompe a validação com a mensagem de template inválido.

| Tipo de erro | Regra | Bloqueia? |
|---|---|---|
| `campo_vazio` | Toda coluna obrigatória precisa estar preenchida | **Sim** |
| `duplicado` | Código de cliente não pode repetir (comparação sem acento, sem pontuação e sem caixa) | **Sim** |
| `fora_padrao` | Nível ∈ {A, B, C}; faturamento numérico e não negativo; data válida; UF entre as 27 siglas | **Sim** |
| `email_invalido` | Formato de e-mail, quando a coluna vem preenchida | **Sim** |
| `padronizacao` | Segmento reconhecível mas fora da grafia oficial (`IND.` → `Indústria`) | Não — é aviso |
| `espaco_branco` | Espaço nas bordas ou espaço duplo no meio do texto | Não — é aviso |

Segmentos oficiais (6): Indústria, Comércio, Serviços, Saúde, Educação e Tecnologia.
O faturamento aceita `1850000`, `1.850.000,50` e `R$ 1.850.000,50`.

> **Divergência deliberada:** `servicos_contratados` é **opcional** nesta implementação, nas três
> camadas. Cliente sem serviço entra no lote com `qtd_servicos = 0` e nenhum contrato — apenas
> não aparece nos gráficos de serviço, em vez de ser descartado.

## Axios: a camada de serviços

Toda a comunicação HTTP sai de `services/api.js`, que exporta uma instância única.

```js
const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL ?? 'http://localhost:8080',
  headers: { 'Content-Type': 'application/json' },
})
```

**`VITE_API_URL` é a raiz da API, sem `/api` no fim.** Todos os services escrevem o prefixo
(`api.get('/api/dashboard')`), e `consultores.js` chama `/consultores`, que não tem esse prefixo.
Terminar a variável em `/api` produziria `/api/api/dashboard` → 404.

| Interceptador | O que faz |
|---|---|
| Requisição | Lê o token do `localStorage` e acrescenta `Authorization: Bearer <token>` em toda chamada |

A função `extrairMensagemErro(erro, padrao)` centraliza a leitura do envelope de erro do
back-end (`{ "erro": "...", "campos": {...} }`), para não repetir o mesmo *fallback* em cada tela.

| Service | Função | Requisição |
|---|---|---|
| `uploads.js` | `enviarPlanilhaValidada({ arquivoNome, linhasValidas, descartadas, comAviso })` | `POST /api/uploads/validadas` |
| `dashboard.js` | `obterDashboard(loteId)` | `GET /api/dashboard?loteId=` |
| | `listarLotes()` | `GET /api/dashboard/lotes` |
| | `ehSemPlanilha(erro)`, `estaProcessando(dados)` | Auxiliares de estado da tela |
| | `INTERVALO_POLLING_MS`, `fixtureAtivo()` | Constante do polling (5 000 ms) e aviso da fixture |
| `clientes.js` | `listarClientes({ busca, segmento, nivel, loteId })` | `GET /api/clientes` |
| | `listarFiltrosClientes(loteId)` | `GET /api/clientes/filtros` |
| | `obterCliente(id)` | `GET /api/clientes/{id}` |
| `usuarios.js` | `listarUsuarios(status)` | `GET /api/admin/usuarios?status=` |
| | `atualizarStatusUsuario(id, status)` | `PATCH /api/admin/usuarios/{id}/status` |
| `consultores.js` | `listarConsultores()` | `GET /consultores` |

### Tradução de nomes no envio

A store usa `snake_case` (igual às colunas da planilha) e o DTO do back-end espera `camelCase`.
A conversão fica concentrada em `uploads.js`, em um mapa explícito — nenhuma tela precisa saber
disso:

```js
codigo_cliente  → codigoCliente
nome_cliente    → nomeCliente
nivel_cliente   → nivelCliente
_linha          → numeroLinha
```

O corpo enviado é `{ arquivoNome, descartadas, comAviso, linhas: [...] }`. As duas contagens vêm
dos getters da store e existem porque o Java não tem como recalculá-las: `descartadas` carrega
`totalRegistrosBloqueados` (sem ele o `recebidas` do lote sai errado) e `comAviso` carrega
`totalRegistrosComAviso`, que vira a coluna `upload_lote.linhas_com_aviso`.

## Vue Router

Modo `createWebHistory()` — URLs sem `#`. É por isso que o `vercel.json` da raiz reescreve todas
as rotas para `index.html`: sem isso, abrir `/dashboard` direto no navegador daria 404 na Vercel.

| Rota | Tela | Meta | Acesso |
|---|---|---|---|
| `/` | `LandingPage` | — | Público |
| `/login` | `Login` | — | Público |
| `/cadastro` | `Cadastro` | — | Público |
| `/dashboard` | `Dashboard` | `privado` | Autenticado |
| `/evolucao` | `Evolucao` | `privado` | Autenticado |
| `/upload` | `UploadPlanilha` | `privado` | Autenticado |
| `/relatorio-validacao` | `RelatorioValidacao` | `privado` | Autenticado |
| `/relatorios` | `Relatorios` | `privado` | Autenticado |
| `/clientes/:id` | `DetalheCliente` | `privado` | Autenticado |
| `/historico-uploads` | `HistoricoUploads` | `privado` | Autenticado |
| `/perfil` | `Perfil` | `privado` | Autenticado |
| `/consultores` | `Consultores` | `privado` | Autenticado |
| `/usuarios` | `Usuarios` | `privado`, `admin` | **ADMIN** |
| `/:caminho(.*)*` | `Erro404` | — | Público |

A guarda roda antes de cada troca de tela:

```js
router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.meta.privado && !auth.token) return '/login'
  if (to.meta.admin && auth.usuario?.perfil !== 'ADMIN') return '/'
})
```

A rota catch-all precisa ser a **última** do array, senão engole todas as de cima.

**A guarda controla a navegação, não a segurança.** Quem editar o `localStorage` consegue abrir
`/usuarios`; o que não consegue é obter dado nenhum, porque `GET /api/admin/usuarios` exige um
JWT válido com perfil `ADMIN` e responde 403 sem ele. A tela ficaria vazia.

## Dashboard e gráficos

`Dashboard.vue` consome `GET /api/dashboard`, cujo corpo é `{ lote, geradoEm, estatisticas }` —
e `estatisticas` é o JSON calculado pelo serviço Python.

**Cinco indicadores**, todos vindos de `estatisticas.resumo`: clientes, faturamento total, média,
mediana e desvio padrão.

**Cinco gráficos** (Chart.js via `vue-chartjs`):

| Gráfico | Tipo | Dado |
|---|---|---|
| Clientes por segmento | Barra | `porSegmento` |
| Distribuição por nível | Rosca | `porNivel` |
| Faturamento por consultor | Barra | `porConsultor` |
| Serviços mais contratados | Barra horizontal | `porServico` |
| Contratações por mês | Linha | `porMes` |

Mais os cinco maiores clientes (`topClientes`), as frases de análise (`insights`) e o rodapé de
qualidade da importação (`qualidade`).

A tela aceita `?loteId=N` na URL, o que permite ao histórico de uploads abrir o painel já no lote
certo.

### Quatro estados e o polling

| Estado | Como a tela reage |
|---|---|
| Nenhuma planilha processada (404) | Explica a situação e leva para a tela de envio — não mostra erro |
| Lote `PROCESSANDO` | Mostra "processando" e repete o `GET` a cada 5 segundos |
| Lote `ERRO` | Mostra `lote.mensagem` com o motivo e **não** insiste |
| Lote `PROCESSADO` | Renderiza indicadores, gráficos e insights |

O gatilho do polling é `lote.status === 'PROCESSANDO'`, **não** `estatisticas == null`. Um lote
com `ERRO` também vem sem estatísticas: chavear pelo nulo produziria um loop infinito.

Detalhe do gráfico de linha: `tension: 0`. O spline do Chart.js faz *overshoot* e desenharia
contratação negativa em mês zerado — e mês zerado é garantido, porque o `analise.py` preenche com
zero todos os meses sem contratação.

## Princípios de código

| Princípio | Como aparece aqui |
|---|---|
| **Separação de responsabilidades** | Tela renderiza, store guarda estado e regras, service conhece a rota, `api.js` conhece o transporte. Nenhuma tela importa `axios` |
| **Componentização** | `AppLayout` é a moldura comum das telas internas; `Sidebar` e `Footer` existem uma vez e são reusados em todas elas |
| **Estado centralizado** | Sessão e planilha vivem no Pinia, não em `props` passadas de tela em tela — duas telas consomem o resultado da mesma validação |
| **Fonte única de verdade** | As colunas, os segmentos e os níveis são declarados uma vez, no topo de `validacaoPlanilha.js` |
| **Imutabilidade do dado bruto** | `tratarLinha` devolve cópia; a planilha original nunca é sobrescrita, o que viabiliza o "antes × depois" na tela |
| **Código de desenvolvimento fora do build** | A fixture do dashboard entra por `import()` dinâmico atrás de `import.meta.env.DEV`, então não vai para o bundle de produção. As 14 rotas usam `import` estático — o app é pequeno e o ganho de *lazy loading* não compensaria a complexidade |
| **HTML semântico** | `header`, `nav`, `main`, `section`, `table`, `form`, `ul`/`li`; `<div>` só onde não existe tag equivalente |
| **Tailwind sem CSS próprio** | Classes utilitárias no atributo `class`, na ordem layout → tamanho → cor → borda → efeito. Nenhum arquivo `.css` além do `style.css` de três linhas, e nenhum bloco `<style>` nos componentes |

## Configuração, execução e build

### Configuração

Na **raiz** do repositório, copie `.env.example` para `.env`:

```bash
copy .env.example .env     # Linux/macOS: cp .env.example .env
```

```
VITE_API_URL=http://localhost:8080
```

Variáveis `VITE_` são lidas **no momento do build** e embutidas no JavaScript publicado. Duas
consequências: ao alterar o endereço, reinicie o `npm run dev` ou gere o build novamente; e nunca
coloque segredo aqui — o valor fica visível para qualquer pessoa que abrir o site.

### Execução

```bash
npm install
npm run dev        # http://localhost:5173
```

O back-end precisa estar no ar para login, envio e dashboard. Para o envio funcionar de ponta a
ponta, o serviço Python também.

### Build

```bash
npm run build      # gera dist/
npm run preview    # confere o build localmente
```

Na Vercel: **Root Directory = `.`** (a raiz do repositório, porque é onde está o `package.json`),
*build command* `npm run build`, *output* `dist`, e a variável `VITE_API_URL` apontando para a
URL pública da API. O `vercel.json` da raiz cuida do *rewrite* de SPA.
