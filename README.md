# Norte Data

Aplicação web para **validação, padronização e análise das planilhas comerciais** de um provedor
de telecomunicações. O usuário envia a planilha de clientes, vê os erros antes de qualquer
gravação, libera apenas as linhas boas e acompanha os indicadores da carteira em um dashboard.

Projeto Integrador do 2º semestre de **Análise e Desenvolvimento de Sistemas** — SENAI Roberto
Mange. Integra as unidades curriculares de Frameworks Front-end, Desenvolvimento Back-end,
Ciência de Dados e Computação em Nuvem.

| Serviço | Endereço de produção |
|---|---|
| Aplicação (front-end, Vercel) | `https://norte-data.vercel.app/` |
| API (back-end Java) | `https://nortedata-api.onrender.com/api/health` |
| Serviço de dados (Python) | `https://nortedata-python.onrender.com/saude` |

---

## Sumário

1. [O problema](#o-problema)
2. [As três camadas](#as-três-camadas)
3. [Arquitetura](#arquitetura)
4. [Banco de dados](#banco-de-dados)
5. [Estrutura do repositório](#estrutura-do-repositório)
6. [Como executar localmente](#como-executar-localmente)
7. [Variáveis de ambiente](#variáveis-de-ambiente)
8. [Endpoints](#endpoints)
9. [Documentação por camada](#documentação-por-camada)

---

## O problema

A base de clientes é mantida em planilhas Excel preenchidas à mão. Isso produz três efeitos:

- **erros de digitação** — campo obrigatório vazio, nível `E` onde só existe A, B ou C,
  faturamento com texto no meio;
- **inconsistências de grafia** — `IND.`, `industria` e `Indústria` são o mesmo segmento, mas
  qualquer contagem os trata como três;
- **nenhuma análise automática** — perguntas como *"qual segmento traz mais retorno?"* exigem
  trabalho manual a cada vez.

O Norte Data resolve os três: valida a planilha **antes** de gravar, unifica as grafias no
caminho e calcula os indicadores sozinho a cada envio.

## As três camadas

| Pasta | Camada | O que faz |
|---|---|---|
| **raiz** (`src/`, `index.html`, `package.json`) | Front-end — Vue 3 + Vite | Telas, leitura do `.xlsx` no navegador, relatório de validação, dashboards e gráficos. Não fala com o banco |
| **`Backend/`** | Back-end — Java 21 + Spring Boot | Autenticação JWT, autorização por perfil, revalidação das linhas no servidor, leitura do dashboard e da carteira. Grava **apenas** a tabela de usuários |
| **`analytics-python/`** | Ciência de dados — Python + FastAPI | ETL: limpa e padroniza as linhas, calcula as estatísticas, escreve as frases de análise e **grava os dados analíticos** no PostgreSQL |

> **O front-end fica na raiz do repositório**, não em uma pasta `frontend/`: o projeto Vite nasceu
> na raiz e o back-end foi acrescentado depois, em `Backend/`. A documentação da camada
> front-end está em [`src/README.md`](src/README.md).

Cada camada tem seu próprio ciclo de vida: três processos em desenvolvimento (portas 5173, 8080 e
8000) e três serviços em produção, compartilhando um único banco PostgreSQL.

## Arquitetura

```mermaid
flowchart TD
    usuario(("Usuário"))

    subgraph front["Front-end · Vue 3 · porta 5173"]
        telas["Telas<br/>src/components/"]
        stores["Pinia<br/>src/stores/"]
        servicos["Axios<br/>src/services/"]
    end

    subgraph back["Back-end · Spring Boot · porta 8080"]
        ctrl["Controllers<br/>/api/**"]
        seg["Spring Security + JWT<br/>security/"]
        srv["Services<br/>service/"]
        etl["Ponte com o Python<br/>PythonEtlService"]
    end

    subgraph py["Ciência de dados · FastAPI · porta 8000"]
        api["api.py<br/>POST /etl"]
        pipeline["limpeza → analise → insights"]
        banco["banco.py"]
    end

    db[("PostgreSQL<br/>Azure Database for PostgreSQL")]

    usuario -->|"envia a planilha .xlsx"| telas
    telas --> stores
    stores -->|"somente linhas válidas"| servicos
    servicos -->|"Authorization: Bearer token"| ctrl
    ctrl --> seg
    seg --> srv
    srv --> etl
    etl -->|"POST /etl + X-ETL-Key"| api
    api --> pipeline
    pipeline --> banco
    banco -->|"grava lote, clientes, contratos e estatísticas"| db
    srv -->|"grava usuários · JPA"| db
    srv -->|"lê dashboard e carteira · JdbcTemplate"| db
    servicos -->|"GET /api/dashboard"| ctrl
    telas -->|"gráficos e indicadores"| usuario
```

### O caminho de um upload, passo a passo

1. **Navegador.** `UploadPlanilha.vue` recebe o arquivo; a store `validacaoPlanilha.js` lê a
   planilha com a biblioteca `xlsx`, confere o cabeçalho e valida linha por linha. Nada sai do
   navegador nesta etapa.
2. **Relatório.** `RelatorioValidacao.vue` mostra o que passou, o que foi bloqueado e o que só
   precisa de padronização. O envio depende de um segundo clique: **"Enviar para o Backend"**.
3. **Spring Boot.** `POST /api/uploads/validadas` revalida cada linha com Bean Validation,
   rejeita código duplicado e padroniza segmento e nível. O Java **não grava** essas linhas.
4. **Python.** `PythonEtlService` faz um `POST /etl` síncrono para o serviço FastAPI, que cria o
   lote com status `PROCESSANDO`, limpa, calcula, gera as frases e grava tudo em uma única
   transação, fechando o lote como `PROCESSADO` — ou `ERRO`, com o motivo.
5. **Dashboard.** `GET /api/dashboard` lê o último lote `PROCESSADO` e devolve o JSON de
   estatísticas calculado pelo Python. Enquanto o status é `PROCESSANDO`, a tela refaz a
   consulta a cada 5 segundos.

A chamada ao Python é **síncrona de propósito**: se o ETL falhar, o erro aparece na resposta do
próprio upload, em vez de deixar um lote preso em `PROCESSANDO`.

### Quem grava o quê

| Tabela | Gravada por | Lida por |
|---|---|---|
| `usuarios` | Back-end Java (JPA) | Back-end Java |
| `upload_lote`, `cliente`, `consultor`, `servico`, `contrato`, `estatistica_lote` | **Serviço Python** (SQLAlchemy) | Back-end Java (JdbcTemplate) → front-end |

O front-end nunca acessa o banco. O Java não grava dado analítico. O Python não devolve dados ao
Java: ele grava e responde apenas `{"ok": true}`.

## Banco de dados

**Azure Database for PostgreSQL Flexible Server**, com `sslmode=require`.

```mermaid
erDiagram
    UPLOAD_LOTE ||--o{ CLIENTE : "origina"
    UPLOAD_LOTE ||--o| ESTATISTICA_LOTE : "gera"
    CONSULTOR ||--o{ CLIENTE : "atende"
    CLIENTE ||--o{ CONTRATO : "possui"
    SERVICO ||--o{ CONTRATO : "compõe"

    USUARIOS {
        bigint id PK
        varchar nome
        varchar email UK
        varchar senha_hash
        varchar perfil "USER ou ADMIN"
        varchar status "PENDENTE, ATIVO ou BLOQUEADO"
    }
    UPLOAD_LOTE {
        bigint id_lote PK
        varchar arquivo_nome
        timestamp enviado_em
        varchar status "PROCESSANDO, PROCESSADO ou ERRO"
        int total_linhas
        int linhas_validas
        int linhas_invalidas
        int linhas_com_aviso
        varchar mensagem
    }
    CLIENTE {
        bigint id_cliente PK
        bigint id_lote FK "nulo quando vem do CRUD"
        varchar codigo_cliente
        varchar nome_empresa
        bigint id_consultor FK
        varchar segmento "texto, não FK"
        char nivel "A, B ou C"
        varchar status "ATIVO ou INATIVO"
        numeric faturamento_anual
        varchar cidade
        char uf
    }
    CONSULTOR {
        bigint id_consultor PK
        varchar nome UK
        varchar email UK "nulo: quem vem do ETL não tem"
        varchar senha "nulo: consultor não autentica"
        varchar telefone
    }
    SERVICO {
        bigint id_servico PK
        varchar descricao UK
        numeric valor
    }
    CONTRATO {
        bigint id_contrato PK
        bigint id_cliente FK
        bigint id_servico FK
        date data_contratacao
    }
    ESTATISTICA_LOTE {
        bigint id_estatistica PK
        bigint id_lote FK "único: um resultado por lote"
        timestamp gerado_em
        text resultado "JSON completo dos indicadores"
    }
```

Quatro detalhes do schema que explicam decisões do código:

- **`segmento` é texto, não chave estrangeira.** Não existe tabela `segmento`: a padronização
  acontece no caminho (`IND.` → `Indústria`), e guardar o texto final basta para agrupar.
- **`cliente.id_lote` aceita nulo.** Cliente cadastrado à mão pelo CRUD não pertence a lote
  nenhum; só quem veio de planilha tem lote. É por isso que as consultas do dashboard e da
  carteira filtram sempre por um lote.
- **`estatistica_lote.resultado` é `TEXT`, não `jsonb`.** O Python insere uma string pronta e o
  Java lê com `rs.getString()` e desserializa com Jackson — `jsonb` exigiria *cast* dos dois
  lados sem ganho nenhum.
- **`usuarios.email` não tem `UNIQUE` declarado na entidade.** Quem garante que não entram dois
  iguais é o cadastro (`existsByEmailIgnoreCase` no `AuthService`), e o e-mail é gravado sempre em
  minúsculo. Como `ddl-auto=validate` não confere restrição de unicidade, o índice no banco é
  responsabilidade de quem criou a tabela — vale conferir antes de abrir o cadastro para fora.

### Migrações obrigatórias

O back-end roda com `spring.jpa.hibernate.ddl-auto=validate`: **o Hibernate não cria nem altera
tabela nenhuma**, ele apenas confere se o banco corresponde às entidades. Em um banco já criado,
rode os scripts de `Backend/sql/` antes do primeiro ETL:

| Script | Para que serve |
|---|---|
| `003_consultor_etl_estatistica.sql` | Afrouxa `consultor` (e-mail e senha passam a aceitar nulo, `senha` perde o `UNIQUE`), cria o índice único `consultor(nome)` e cria a tabela `estatistica_lote` |
| `005_servico_descricao_unica.sql` | Cria o índice único `servico(descricao)` |
| `004_lote_exemplo_dashboard.sql` | **Opcional, só para teste.** Insere um lote fictício para validar a leitura do dashboard sem rodar o ETL |

Os índices únicos de `003` e `005` não são detalhe: os comandos `INSERT ... ON CONFLICT` do
`banco.py` falham sem eles, com a mensagem *"there is no unique or exclusion constraint matching
the ON CONFLICT specification"*.

## Estrutura do repositório

```
Norte_Data/
├── index.html                # página que carrega o Vue
├── package.json              # dependências do front-end
├── vite.config.js            # Vite + plugin do Vue + Tailwind
├── vercel.json               # reescreve todas as rotas para index.html (SPA)
├── src/                      # ── CAMADA FRONT-END ──  (src/README.md)
│   ├── components/           #    telas e layout
│   ├── stores/               #    Pinia: sessão, validação da planilha, UI
│   ├── services/             #    Axios: um arquivo por recurso da API
│   ├── router/               #    rotas e guarda de navegação
│   └── assets/               #    logotipo e imagens
├── Backend/                  # ── CAMADA BACK-END ──  (Backend/README.md)
│   ├── pom.xml               #    projeto Maven próprio, independente do front
│   ├── Dockerfile            #    build em duas etapas para o deploy
│   ├── sql/                  #    migrações manuais
│   └── src/main/java/com/senai/aula08/
└── analytics-python/         # ── CAMADA CIÊNCIA DE DADOS ──  (analytics-python/README.md)
    ├── requirements.txt
    ├── api.py                #    rotas FastAPI
    └── amostras/clientes.json
```

Repositório **monorepo**, com três builds independentes: `npm` na raiz, Maven em `Backend/` e
`pip` em `analytics-python/`.

## Como executar localmente

**Pré-requisitos:** Node.js 20+, Java 21, Python 3.10+ e acesso a um PostgreSQL com as tabelas já
criadas.

A ordem importa: o back-end chama o Python no momento do upload, e o front-end não faz nada sem
o back-end.

### 1. Serviço Python — porta 8000

```bash
cd analytics-python
python -m venv .venv
.venv\Scripts\activate                 # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
copy .env.example .env                 # Linux/macOS: cp .env.example .env
#   preencha DB_USER e DB_PASSWORD
uvicorn api:app --port 8000
```

Confira em <http://localhost:8000/saude> — deve responder `{"status":"ok"}`. A documentação
interativa fica em <http://localhost:8000/docs>.

> Sem `--reload`: alteração em `.py` só vale depois de reiniciar o processo.

### 2. Back-end — porta 8080

```bash
cd Backend
./mvnw spring-boot:run                 # Windows: .\mvnw.cmd spring-boot:run
```

As variáveis `DB_USER`, `DB_PASSWORD` e `JWT_SECRET` precisam estar no ambiente do mesmo shell
(os nomes antigos `DB_USERNAME` e `JWT_SECRET_BASE64` continuam valendo como *fallback*, para não
quebrar quem já tem o shell configurado). Confira em <http://localhost:8080/api/health>.

### 3. Front-end — porta 5173

```bash
npm install
copy .env.example .env                 # Linux/macOS: cp .env.example .env
npm run dev
```

Abra <http://localhost:5173>. O `.env` da raiz deve ter `VITE_API_URL=http://localhost:8080`.

### Primeiro acesso

Quem se cadastra nasce com status `PENDENTE` e **não consegue entrar** até ser aprovado por um
administrador. Para destravar um banco novo, suba o back-end uma vez com `ADMIN_EMAIL` e
`ADMIN_PASSWORD` no ambiente: o `AdminInicial` cria o primeiro usuário `ADMIN` já ativo. O seed é
idempotente — não sobrescreve a senha de um admin existente.

## Variáveis de ambiente

| Camada | Variável | Para que serve |
|---|---|---|
| Front-end (`.env` na raiz) | `VITE_API_URL` | Raiz da API, **sem** `/api` no fim — os services já escrevem o prefixo |
| Back-end | `DB_URL` | URL JDBC completa. Padrão: o servidor Azure do projeto |
| | `DB_USER`, `DB_PASSWORD` | Credenciais do PostgreSQL. `DB_USER` tem `DB_USERNAME` como *fallback* |
| | `JWT_SECRET` | Segredo que assina o token (mínimo 32 bytes). Aceita Base64 ou texto puro; tem `JWT_SECRET_BASE64` como *fallback* |
| | `JWT_EXPIRATION_MINUTES` | Validade do token. Padrão: 60 |
| | `CORS_ORIGINS` | Origens liberadas, separadas por vírgula. Padrão: `http://localhost:5173` |
| | `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Criam o primeiro administrador. Vazias = seed não roda |
| | `ETL_URL` | Endereço do `POST /etl`. Padrão: `http://localhost:8000/etl` |
| | `ETL_KEY` | Chave enviada no header `X-ETL-Key` |
| | `PORT` | Injetada pela plataforma de deploy; local vale 8080 |
| Python (`analytics-python/.env`) | `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | Mesmo banco do back-end |
| | `DB_SSLMODE` | `require` no Azure e no Neon |
| | `ETL_API_KEY` | Chave exigida no header `X-ETL-Key` |

**`ETL_KEY` (Java) e `ETL_API_KEY` (Python) precisam ter o mesmo valor.** Vazias nos dois lados
significa "sem autenticação" — aceitável na máquina local, nunca em produção: com a chave vazia,
o `POST /etl` que grava no banco fica aberto.

Nenhum arquivo `.env` vai para o Git (`.gitignore`, padrão `*.env`). Os `.env.example` vão, e por
isso ficam sempre com os campos de senha vazios.

## Endpoints

### Back-end Java

| Método | Rota | Acesso |
|---|---|---|
| `GET` | `/api/health` | Público |
| `POST` | `/api/auth/register` | Público |
| `POST` | `/api/auth/login` | Público |
| `GET` | `/api/auth/me` | Autenticado |
| `GET` | `/api/publico` | Público (rota de teste das aulas 10/11) |
| `GET` | `/api/privado` | Autenticado (rota de teste: confirma que o JWT chegou) |
| `GET` | `/api/admin/usuarios?status=` | **ADMIN** |
| `PATCH` | `/api/admin/usuarios/{id}/status` | **ADMIN** |
| `POST` | `/api/uploads/validadas` | Autenticado |
| `GET` | `/api/dashboard?loteId=` | Autenticado |
| `GET` | `/api/dashboard/lotes` | Autenticado |
| `GET` | `/api/clientes?busca=&segmento=&nivel=&loteId=` | Autenticado |
| `GET` | `/api/clientes/filtros?loteId=` | Autenticado |
| `GET` | `/api/clientes/{id}` | Autenticado |
| `GET`/`POST`/`PUT`/`DELETE` | `/consultores` | Autenticado (CRUD das aulas 08/09) |

Rotas autenticadas exigem `Authorization: Bearer <token>`. Erros saem sempre no formato
`{"erro": "mensagem"}`, com `{"campos": {...}}` acrescentado nos erros de validação.

### Serviço Python

| Método | Rota | Função |
|---|---|---|
| `GET` | `/saude` | Diagnóstico: `{"status": "ok"}` |
| `POST` | `/etl` | Processa e **grava** um lote. Chamado só pelo back-end |
| `POST` | `/testar` | Processa uma lista de linhas e devolve os indicadores, **sem gravar** |

## Documentação por camada

- [**Front-end**](src/README.md) — Vue 3, Pinia, Axios, Vue Router, Chart.js e as regras de
  validação da planilha no navegador
- [**Back-end**](Backend/README.md) — Spring Boot, JWT, Bean Validation, pacotes e fluxo das
  requisições
- [**Ciência de dados**](analytics-python/README.md) — pipeline do ETL, limpeza, estatísticas e
  gravação no banco
