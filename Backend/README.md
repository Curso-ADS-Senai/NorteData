# Norte Data · Back-end

API REST do Norte Data em **Spring Boot**. É a camada de **segurança e de regras de negócio**:
identifica quem está chamando, decide o que cada perfil pode fazer, revalida no servidor tudo o
que chega do navegador e entrega as linhas aprovadas ao serviço de análise em Python.

| | Endereço |
|---|---|
| Produção | `TODO-URL-API/api` |
| Health check | `TODO-URL-API/api/health` |
| Desenvolvimento | <http://localhost:8080/api> |

[← Voltar ao README geral](../README.md)

---

## Sumário

1. [Stack](#stack)
2. [Funções da camada e a regra de ouro](#funções-da-camada-e-a-regra-de-ouro)
3. [Arquitetura em camadas](#arquitetura-em-camadas)
4. [Mapa de classes](#mapa-de-classes)
5. [Endpoints](#endpoints)
6. [Autenticação e autorização](#autenticação-e-autorização)
7. [Validação no servidor](#validação-no-servidor)
8. [Integração com o Python](#integração-com-o-python)
9. [Leitura do dashboard e da carteira](#leitura-do-dashboard-e-da-carteira)
10. [Tratamento centralizado de erros](#tratamento-centralizado-de-erros)
11. [Configuração](#configuração)
12. [Banco de dados](#banco-de-dados)
13. [Como rodar](#como-rodar)
14. [Deploy](#deploy)
15. [Testando com curl](#testando-com-curl)

---

## Stack

| Tecnologia | Versão | Uso no projeto |
|---|---|---|
| Java | **21** (`<java.version>` do `pom.xml`) | Linguagem |
| Spring Boot | **4.1.1** | Base da aplicação, autoconfiguração e Tomcat embutido |
| Spring Web MVC (`spring-boot-starter-webmvc`) | via Boot 4.1 | Controllers REST e serialização JSON |
| Spring Security | via Boot 4.1 | Filtro JWT, regras por rota e perfil, BCrypt |
| Spring Data JPA + Hibernate | via Boot 4.1 | Entidades e repositórios |
| Bean Validation (Jakarta) | via `spring-boot-starter-validation` | `@NotBlank`, `@Email`, `@Pattern`, `@Positive` nos DTOs |
| **JJWT** (`io.jsonwebtoken`) | 0.12.6 | Gera e valida o token JWT com HMAC-SHA256 |
| Driver JDBC PostgreSQL | via Boot 4.1 | Conexão com o Azure Database for PostgreSQL |
| Maven Wrapper (`mvnw`) | Maven 3.9 | Build sem instalar o Maven |

> **Jackson 3.** Spring Boot 4 traz o Jackson 3: o pacote é `tools.jackson.*`, **não**
> `com.fasterxml.jackson.*`, e `JacksonException` (unchecked) substitui o
> `JsonProcessingException`. Copiar `import` de material escrito para Boot 3 não compila.

O artefato gerado é `target/aula08-0.0.1-SNAPSHOT.jar` (`artifactId` + `version` do `pom.xml`) —
o `Dockerfile` copia por *glob* (`/app/target/*.jar`) justamente para não depender desse nome.

## Funções da camada e a regra de ouro

### O que o back-end faz

| Função | Classes |
|---|---|
| **Cadastro e login** com emissão de JWT | `AuthController`, `AuthService`, `JwtService` |
| **Autorização por perfil e por rota** | `SecurityConfig`, `JwtAuthenticationFilter` |
| **Aprovação e bloqueio de contas** | `AdminUsuarioController`, `AdminUsuarioService` |
| **Revalidação das linhas da planilha** | `LinhaUploadRequest` (Bean Validation), `UploadValidacaoService` |
| **Chamada ao ETL em Python** | `PythonEtlService` |
| **Leitura do dashboard** | `DashboardController`, `DashboardService` |
| **Leitura da carteira de clientes** | `ClienteController`, `ClienteConsultaService` |
| **Diagnóstico de deploy** | `HealthController` |
| **Semeadura do primeiro administrador** | `AdminInicial` |

### Regra de ouro: *never trust the client*

Tudo o que chega pela rede é tratado como **não confiável**, mesmo tendo passado pela validação
da tela. O motivo é concreto, não teórico:

- a API aceita chamadas que **nunca passaram pela tela** (Thunder Client, Postman, `curl`, outro
  sistema);
- o JavaScript do navegador é totalmente editável por quem o executa — desabilitar uma validação
  no front é trivial;
- o front pode ter uma versão antiga em cache, com regras desatualizadas.

Consequências práticas no código:

| Decisão | Onde | Por quê |
|---|---|---|
| Todas as regras da planilha são aplicadas **de novo** | `LinhaUploadRequest` + `UploadValidacaoService` | A validação do front existe por usabilidade; a autoridade é aqui |
| Entrada e saída usam **DTO**, nunca a entidade | pacote `dto` | Receber `Usuario` direto permitiria enviar `perfil: "ADMIN"` no JSON do cadastro |
| O cadastro público **nunca** define perfil nem status | `AuthService.cadastrar` | `Perfil.USER` e `StatusUsuario.PENDENTE` são fixados no servidor |
| A resposta nunca inclui senha nem hash | `UsuarioResponse` | O hash não tem razão para sair da aplicação |
| Login erra com a **mesma** mensagem para e-mail inexistente e senha errada | `AuthService.entrar` | Mensagens diferentes entregariam a lista de quem tem conta |
| Autorização é verificada no servidor, por rota | `SecurityConfig`, `@PreAuthorize` | A guarda do Vue Router esconde o menu; ela não protege o dado |

### O que o back-end grava

**Só a tabela `usuarios`.** Todo o dado analítico — lote, clientes, consultores, serviços,
contratos e estatísticas — é gravado pelo serviço Python.

```mermaid
flowchart LR
    subgraph java["Back-end Java"]
        esc["ESCREVE<br/>usuarios"]
        le["LÊ<br/>upload_lote · estatistica_lote<br/>cliente · contrato · servico"]
    end
    subgraph python["Serviço Python"]
        pesc["ESCREVE<br/>upload_lote · cliente · consultor<br/>servico · contrato · estatistica_lote"]
    end
    db[("PostgreSQL")]
    esc --> db
    db --> le
    pesc --> db
```

Por isso `UploadValidacaoService` é **100% em memória**: ele valida, padroniza e encaminha, sem
tocar em repositório nenhum. E por isso `DashboardService` e `ClienteConsultaService` usam
`JdbcTemplate` em vez de JPA — não há entidade mapeada para `estatistica_lote`, e o conteúdo de
`resultado` é um JSON opaco calculado pelo pandas.

> `UploadLoteRepository`, `ContratoRepository` e `ServicoRepository` existem e não são usados por
> ninguém. É consequência direta desta arquitetura: quem grava essas tabelas é o Python.
> `ClienteService` e `ConsultorService` são o CRUD JPA das aulas 08/09, preservado como histórico
> do projeto.

## Arquitetura em camadas

```
controller  →  service  →  repository  →  banco
     ↑            ↓
    dto      PythonEtlService  →  FastAPI
```

| Pacote | Responsabilidade | Nunca faz |
|---|---|---|
| `controller` | Recebe a requisição, aplica `@Valid`, delega e devolve o DTO | Regra de negócio, SQL |
| `service` | Regras de negócio, orquestração, padronização | Conhecer HTTP (status, header, path) |
| `repository` | Acesso ao banco via Spring Data JPA | Regra de negócio |
| `model` | Entidades JPA e enums do domínio | Aparecer em JSON de entrada ou saída |
| `dto` | Contrato de entrada e saída, em `record` | Carregar dado sensível |
| `security` | `SecurityConfig`, filtro JWT e `JwtService` | — |
| `config` | `AdminInicial` (semeadura do primeiro admin) | — |
| `exception` | `GlobalExceptionHandler` | — |

### Fluxo de uma requisição autenticada

```mermaid
sequenceDiagram
    participant F as Front-end
    participant Fi as JwtAuthenticationFilter
    participant S as SecurityConfig
    participant C as Controller
    participant Sv as Service
    participant R as Repository
    participant DB as PostgreSQL

    F->>Fi: POST /api/uploads/validadas<br/>Authorization: Bearer ...
    Fi->>Fi: valida assinatura e expiração
    Fi->>R: findByEmailIgnoreCase(email do token)
    R->>DB: SELECT ... FROM usuarios
    DB-->>Fi: usuário
    Fi->>Fi: autentica com ROLE_USER ou ROLE_ADMIN
    Fi->>S: segue a cadeia
    S->>S: a rota exige autenticação? o perfil basta?
    S->>C: entrega a requisição
    C->>C: @Valid no corpo
    C->>Sv: delega
    Sv-->>C: resultado
    C-->>F: 200 + DTO
```

O filtro **nunca bloqueia**: ele só diz "esta pessoa é fulano", ou não diz nada. Quem bloqueia é
o `SecurityConfig`, olhando depois se a rota exigia login — por isso um token inválido limpa o
contexto em silêncio e a requisição segue, para receber 401 ou 403 na regra da rota.

### Injeção por construtor

Toda dependência entra **por construtor**, nunca por `@Autowired` em campo:

```java
@RestController
@RequestMapping("/api/uploads")
public class UploadsController {
    private final UploadValidacaoService service;

    public UploadsController(UploadValidacaoService service) {
        this.service = service;
    }
}
```

Três ganhos: o campo pode ser `final` (ninguém troca a dependência depois), a classe é
instanciável em teste sem contexto do Spring, e uma dependência obrigatória que falte quebra na
subida da aplicação, não no meio de uma requisição.

### DTOs com `record`

Todos os DTOs são `record` do Java. O `record` é imutável e já traz construtor, *getters*,
`equals`, `hashCode` e `toString` — o que seria uma classe de 40 linhas vira uma:

```java
public record LoginRequest(@NotBlank String email, @NotBlank String senha) {}
```

Separar DTO de entidade não é formalidade: `CadastroRequest` tem três campos (`nome`, `email`,
`senha`), enquanto `Usuario` tem `perfil`, `status` e `senhaHash`. Se o controller recebesse a
entidade, qualquer pessoa poderia se cadastrar como `ADMIN` já `ATIVO`.

## Mapa de classes

### Autenticação e usuários

| Classe | Papel |
|---|---|
| `AuthController` | `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me` |
| `AuthService` | Normaliza o e-mail, barra duplicidade (409), gera o hash BCrypt, verifica status e emite o token |
| `JwtService` | Assina (HS256) e valida o token; aceita segredo em Base64 ou texto puro |
| `JwtAuthenticationFilter` | Lê o header `Authorization`, valida o token e popula o `SecurityContext` |
| `SecurityConfig` | CORS, CSRF desligado, sessão `STATELESS`, matriz de rotas, `BCryptPasswordEncoder` |
| `AdminInicial` | `ApplicationRunner` que cria o primeiro `ADMIN` a partir de `ADMIN_EMAIL`/`ADMIN_PASSWORD` |
| `AdminUsuarioController` / `AdminUsuarioService` | Lista contas (com filtro por status) e altera o status |
| `Usuario` | Entidade da tabela `usuarios` |
| `Perfil` | `USER`, `ADMIN` |
| `StatusUsuario` | `PENDENTE`, `ATIVO`, `BLOQUEADO` |
| `UsuarioRepository` | `findByEmailIgnoreCase`, `existsByEmailIgnoreCase`, `findByStatus` |

### Planilha e integração com o Python

| Classe | Papel |
|---|---|
| `UploadsController` | `POST /api/uploads/validadas` |
| `UploadValidacaoService` | Revalida, rejeita código duplicado, padroniza segmento e nível e chama o ETL. Não grava nada |
| `PythonEtlService` | Cliente HTTP do `POST /etl`; monta o JSON, envia `X-ETL-Key` e traduz a falha em 502 ou 503 |
| `UploadValidadoRequest` | Corpo recebido: `arquivoNome`, `descartadas`, `linhas` |
| `LinhaUploadRequest` | Uma linha da planilha, com todas as anotações de validação |
| `LinhaValidadaResponse` | A mesma linha já padronizada |
| `UploadValidadoResponse` | `status`, `totalLinhas`, `linhasValidas`, `rejeitadas`, `linhas` |

### Dashboard e carteira

| Classe | Papel |
|---|---|
| `DashboardController` | `GET /api/dashboard?loteId=`, `GET /api/dashboard/lotes` |
| `DashboardService` | Lê `upload_lote` e `estatistica_lote` com `JdbcTemplate`; converte o JSON do Python em `JsonNode` |
| `ClienteController` | `GET /api/clientes`, `/filtros`, `/{id}` |
| `ClienteConsultaService` | Consultas com junção, contagem de contratos e filtros opcionais |
| `UploadLote`, `Cliente`, `Consultor`, `Servico`, `Contrato` | Entidades JPA do domínio analítico |
| `StatusLote` | `PROCESSANDO`, `PROCESSADO`, `ERRO` |
| `NivelCliente` | `A`, `B`, `C` |
| `StatusCliente` | `ATIVO`, `INATIVO` |

### Erros e apoio

| Classe | Papel |
|---|---|
| `GlobalExceptionHandler` | Transforma exceção em `{ "erro": ... }` ou `{ "erro": ..., "campos": {...} }` |
| `HealthController` | `GET /api/health` → `{"status":"ok","servico":"norte-data-api"}` |
| `Aula09Application` | Classe `@SpringBootApplication` |

## Endpoints

| Método | Rota | Acesso | Corpo / parâmetros | Resposta |
|---|---|---|---|---|
| `GET` | `/api/health` | Público | — | `200` `{status, servico}` |
| `POST` | `/api/auth/register` | Público | `{nome, email, senha}` | `201` `UsuarioResponse` · `409` e-mail já cadastrado |
| `POST` | `/api/auth/login` | Público | `{email, senha}` | `200` `{token, tipo, usuario}` · `401` credencial inválida · `403` pendente ou bloqueado |
| `GET` | `/api/auth/me` | Autenticado | — | `200` `UsuarioResponse` |
| `GET` | `/api/admin/usuarios` | **ADMIN** | `?status=PENDENTE` (opcional) | `200` lista de `UsuarioResponse` |
| `PATCH` | `/api/admin/usuarios/{id}/status` | **ADMIN** | `{status}` | `200` `UsuarioResponse` · `404` não encontrado |
| `POST` | `/api/uploads/validadas` | Autenticado | `{arquivoNome, descartadas, linhas[]}` | `200` `UploadValidadoResponse` · `400` validação · `502`/`503` falha no Python |
| `GET` | `/api/dashboard` | Autenticado | `?loteId=` (opcional) | `200` `{lote, geradoEm, estatisticas}` · `404` sem lote |
| `GET` | `/api/dashboard/lotes` | Autenticado | — | `200` os 20 lotes mais recentes |
| `GET` | `/api/clientes` | Autenticado | `?busca=&segmento=&nivel=&loteId=` | `200` `{loteId, clientes, total}` |
| `GET` | `/api/clientes/filtros` | Autenticado | `?loteId=` | `200` `{segmentos, niveis}` |
| `GET` | `/api/clientes/{id}` | Autenticado | — | `200` cliente + `contratos` + `lote` · `404` |
| `DELETE` | `/api/clientes/**` | **ADMIN** | — | — |
| `GET`/`POST`/`PUT`/`DELETE` | `/consultores` | Autenticado | — | CRUD das aulas 08/09 |
| `GET` | `/api/publico` | Público | — | Rota didática |
| `GET` | `/api/privado` | Autenticado | — | Rota didática |

Rotas autenticadas exigem `Authorization: Bearer <token>`.

### `GET /api/dashboard` — contrato

```json
{
  "lote": {
    "id": 5,
    "arquivoNome": "dados.xlsx",
    "enviadoEm": "2026-11-16T19:40:00",
    "status": "PROCESSADO",
    "totalLinhas": 38,
    "linhasValidas": 33,
    "linhasInvalidas": 5,
    "linhasComAviso": 0,
    "mensagem": "ETL concluído: 33 clientes tratados."
  },
  "geradoEm": "2026-11-16T19:40:12",
  "estatisticas": { "resumo": {}, "porSegmento": [], "porNivel": [], "porConsultor": [],
                    "porServico": [], "porMes": [], "correlacao": {}, "topClientes": [],
                    "qualidade": {}, "insights": [] }
}
```

Três comportamentos que o front-end depende:

- **sem `loteId`** → o último lote `PROCESSADO`; se não houver nenhum, o último enviado (que pode
  estar `PROCESSANDO` ou em `ERRO`);
- **nenhum lote no banco** → `404` com mensagem pronta para a tela: *"Nenhuma planilha foi
  processada ainda..."*;
- **`estatisticas: null`** → o Python ainda não terminou (ou o lote falhou). A tela decide pelo
  `lote.status`, não pelo nulo.

A PK da tabela é `id_lote`, mas o contrato expõe `id`: o `SELECT` do `DashboardService` faz
`id_lote AS id`. Sem esse alias, o cabeçalho e o seletor de lote da tela quebram.

## Autenticação e autorização

### Fluxo do cadastro e do login

```mermaid
sequenceDiagram
    participant F as Front-end
    participant C as AuthController
    participant S as AuthService
    participant R as UsuarioRepository
    participant J as JwtService

    F->>C: POST /api/auth/register {nome, email, senha}
    C->>S: cadastrar(dto)
    S->>R: existsByEmailIgnoreCase
    S->>S: BCrypt.encode(senha)
    S->>R: save(perfil=USER, status=PENDENTE)
    C-->>F: 201 UsuarioResponse

    Note over F,R: um ADMIN precisa aprovar<br/>PATCH /api/admin/usuarios/{id}/status

    F->>C: POST /api/auth/login {email, senha}
    C->>S: entrar(dto)
    S->>R: findByEmailIgnoreCase
    S->>S: encoder.matches(senha, senhaHash)
    S->>S: status PENDENTE ou BLOQUEADO? → 403
    S->>J: gerar(usuario)
    C-->>F: 200 {token, "Bearer", usuario}
```

O fluxo de aprovação é intencional: **quem se cadastra não entra sozinho**. A conta nasce
`PENDENTE` e recebe 403 com mensagem explicativa até um administrador ativá-la.

### O token

| Item | Valor |
|---|---|
| Algoritmo | HS256 (HMAC-SHA256) |
| `subject` | E-mail do usuário |
| Validade | `JWT_EXPIRATION_MINUTES`, padrão 60 minutos |
| Segredo | `JWT_SECRET`; **mínimo 32 bytes** — exigência do HS256 |

`JwtService.bytesDoSegredo` aceita as duas formas de segredo em uso no projeto: Base64 (quando
decodifica para 32 bytes ou mais) e texto puro (*fallback*). Isso cobre chaves geradas com
`token_urlsafe`, que usam `-` e `_` e não são Base64 padrão.

O filtro busca o usuário **no banco** a cada requisição, em vez de confiar apenas no conteúdo do
token: assim uma conta bloqueada ou um perfil rebaixado param de valer na hora, sem esperar o
token expirar.

### Senhas

`BCryptPasswordEncoder` — hash com *salt*, nunca criptografia reversível. O `AuthService` recusa
senha com mais de 72 **bytes** em UTF-8, porque é o limite que o BCrypt considera; aceitar mais
daria falsa sensação de segurança. A política está no `@Pattern` do `CadastroRequest`: 8 a 72
caracteres, com letras e números.

### Matriz de acesso (`SecurityConfig`)

```java
.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
.requestMatchers(HttpMethod.GET,  "/api/publico", "/api/health").permitAll()
.requestMatchers(HttpMethod.DELETE, "/api/clientes/**").hasRole("ADMIN")
.anyRequest().authenticated()
```

A cadeia termina em `anyRequest().authenticated()`: **rota nova nasce protegida**. Esquecer de
liberar algo dá 401, que é visível; o contrário — esquecer de proteger — seria silencioso.

| Configuração | Valor | Por quê |
|---|---|---|
| Sessão | `STATELESS` | A identidade viaja no token; o servidor não guarda nada entre requisições |
| CSRF | Desligado | Sem cookie de sessão não há o que falsificar |
| `formLogin`, `httpBasic` | Desligados | A API é consumida por JavaScript, não por formulário do Spring |
| Sem token em rota privada | **401** | `authenticationEntryPoint`; é o 401 que o front usa para encerrar a sessão |
| Token válido, perfil insuficiente | **403** | `accessDeniedHandler` |
| CORS | `CORS_ORIGINS`, padrão `localhost:5173` | O Vite roda em outra origem; sem CORS o navegador bloqueia antes da cadeia de filtros |

`@EnableMethodSecurity` habilita o `@PreAuthorize("hasRole('ADMIN')")` da classe
`AdminUsuarioController` — a proteção fica declarada no próprio controller, além da matriz de
rotas.

## Validação no servidor

Duas etapas, com responsabilidades distintas.

### 1. Bean Validation, linha a linha

`LinhaUploadRequest` declara as regras que valem para **uma** linha isolada:

| Campo | Regra |
|---|---|
| `numeroLinha` | `@NotNull @Positive` |
| `codigoCliente` | `@NotBlank @Size(max = 50)` |
| `nomeCliente` | `@NotBlank @Size(max = 180)` |
| `consultor` | `@NotBlank @Size(max = 150)` |
| `segmento` | `@NotBlank @Size(max = 100)` |
| `nivelCliente` | `@NotBlank @Pattern(regexp = "A\|B\|C")` |
| `faturamentoAnual` | `@NotNull @PositiveOrZero` (`BigDecimal`) |
| `servicosContratados` | `@Size(max = 255)` — opcional |
| `dataContratacao` | `@NotBlank` |
| `cidade` | `@Size(max = 100)` — opcional |
| `uf` | `@Pattern(regexp = "^$\|[A-Z]{2}$")` — opcional |

Os `@Size` espelham a largura real das colunas no banco. Não é capricho: um valor longo demais
estouraria a coluna no meio da transação e derrubaria o lote inteiro.

O `@Valid` em `UploadValidadoRequest.linhas` propaga a validação para cada item da lista. Erro
aqui nunca chega ao service: o `GlobalExceptionHandler` devolve 400 com o mapa de campos.

### 2. Regras do lote inteiro

`UploadValidacaoService` vê o que um DTO isolado não enxerga:

| Regra | Comportamento |
|---|---|
| **Código duplicado** | Compara por chave normalizada (sem acento, sem pontuação, minúscula). A primeira ocorrência passa; a segunda entra em `rejeitadas` com a linha onde o código já apareceu |
| **Padronização de segmento** | `IND.`, `industria`, `INDÚSTRIA` → `Indústria`. Segmento desconhecido é mantido como veio, apenas com `trim()` |
| **Normalização de nível** | `a` → `A` |

A normalização usa exatamente o mesmo algoritmo do `normalizarChave()` do front e do `_simples()`
do Python: `Normalizer.NFD`, remove marcas de acento, minúscula, mantém só `[a-z0-9]`.

A resposta distingue dois desfechos: `status: "OK"` quando nada foi rejeitado, `status: "PARCIAL"`
quando alguma linha ficou de fora — e nesse caso `rejeitadas` traz as mensagens prontas para a
tela.

## Integração com o Python

### O contrato

```
POST {ETL_URL}
Content-Type: application/json; charset=utf-8
X-ETL-Key: {ETL_KEY}

{ "arquivoNome": "dados.xlsx",
  "recebidas": 38, "invalidas": 5, "comAviso": 0,
  "linhas": [ { "numeroLinha": 2, "codigoCliente": "CLI-001", ... } ] }
```

As linhas vão em **camelCase**: a primeira coisa que o `tratar()` do `limpeza.py` faz é converter
os nomes para `snake_case`, então não há tradução a fazer no Java.

| Contador | Significado |
|---|---|
| `recebidas` | Tudo o que a planilha tinha: `descartadas` (bloqueadas no front) + linhas enviadas |
| `invalidas` | `descartadas` + rejeitadas aqui (duplicadas) |
| `comAviso` | Linhas válidas que carregavam um desvio corrigido |

### Por que síncrono

`PythonEtlService.enviar` usa o `HttpClient` do próprio Java e **espera a resposta**:

```java
private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10)).build();
// ...
.timeout(Duration.ofMinutes(5))
```

Conectar é rápido; processar a planilha não — daí os dois tempos serem diferentes. A chamada é
síncrona de propósito: se o Python falhar, o usuário vê o erro na resposta do próprio upload, em
vez de ficar com um lote preso em `PROCESSANDO` sem saber o motivo.

| Situação | Resposta do back-end |
|---|---|
| Python respondeu `200` | `200` com `UploadValidadoResponse` |
| Python respondeu outro código | **502** com o status e o corpo que ele devolveu |
| Não foi possível conectar (`IOException`) | **503** com instrução de como ligar o serviço |
| Chamada interrompida | **503** |

Se nenhuma linha sobrou depois da validação, o Python **não é chamado** — ele responderia 422 e
isso viraria um erro de servidor à toa.

### Divisão de trabalho

```mermaid
flowchart TD
    A["POST /api/uploads/validadas"] --> B["LinhaUploadRequest<br/>Bean Validation"]
    B -->|"400 com os campos"| X["GlobalExceptionHandler"]
    B --> C["UploadValidacaoService<br/>duplicados + padronização"]
    C --> D{"sobrou alguma linha?"}
    D -->|"não"| E["200 PARCIAL<br/>sem chamar o Python"]
    D -->|"sim"| F["PythonEtlService<br/>POST /etl + X-ETL-Key"]
    F -->|"200"| G["200 OK ou PARCIAL"]
    F -->|"erro HTTP"| H["502"]
    F -->|"sem conexão"| I["503"]
```

## Leitura do dashboard e da carteira

`DashboardService` e `ClienteConsultaService` usam **`JdbcTemplate`**, não JPA, e devolvem
`Map<String, Object>` em camelCase. Três razões:

1. não existe entidade para `estatistica_lote`, e `resultado` é um JSON opaco;
2. são consultas com junção e subconsulta de contagem, onde SQL direto é mais claro;
3. os *getters* das entidades não produzem o JSON que o front espera — `Cliente.getIdCliente()`
   serializaria como `idCliente`, e o contrato pede `id`.

### Por que a carteira filtra sempre por lote

Cada upload regrava a carteira inteira em um lote novo. Sem o recorte por lote, a tabela mostraria
o mesmo cliente repetido uma vez por planilha já enviada. Por isso:

- sem `loteId`, o service usa o **último lote `PROCESSADO`**;
- a listagem tem `LIMIT 500` defensivo — a tela é uma tabela com busca, não um exportador;
- os filtros disponíveis (`/api/clientes/filtros`) são apenas os segmentos e níveis **presentes
  naquele lote**, em vez de uma lista fixa que ofereceria filtro vazio.

## Tratamento centralizado de erros

`GlobalExceptionHandler` é um `@RestControllerAdvice`: um único lugar converte exceção em resposta
HTTP. Sem ele, cada controller repetiria `try/catch` e o front receberia formatos diferentes a
cada rota.

| Exceção | Status | Corpo |
|---|---|---|
| `MethodArgumentNotValidException` (`@Valid` reprovou) | **400** | `{"erro": "Dados inválidos.", "campos": {"nivelCliente": "Nível deve ser A, B ou C"}}` |
| `ResponseStatusException` | o status escolhido no service | `{"erro": "<motivo>"}` |

O envelope é **sempre** a chave `erro`, com `campos` acrescentado nos erros de validação. É
exatamente o que `extrairMensagemErro()` do front espera:

```js
return erro.response?.data?.erro ?? mensagemPadrao
```

Os serviços lançam `ResponseStatusException` com o status já decidido — `409` para e-mail
repetido, `401` para credencial inválida, `403` para conta pendente ou bloqueada, `404` para lote
ou usuário inexistente, `502`/`503` para falha no Python.

## Configuração

Todos os valores de `application.properties` vêm de variáveis de ambiente, com padrão depois do
`:`. Nenhum segredo está versionado.

| Propriedade | Variável | Padrão |
|---|---|---|
| `server.port` | `PORT` | `8080` |
| `spring.datasource.url` | `DB_URL` | o servidor Azure do projeto, com `sslmode=require` |
| `spring.datasource.username` | `DB_USER` → `DB_USERNAME` | — |
| `spring.datasource.password` | `DB_PASSWORD` | — |
| `spring.jpa.hibernate.ddl-auto` | — | **`validate`** |
| `app.jwt.secret` | `JWT_SECRET` → `JWT_SECRET_BASE64` | — |
| `app.jwt.expiration-minutes` | `JWT_EXPIRATION_MINUTES` | `60` |
| `app.cors.origins` | `CORS_ORIGINS` | `http://localhost:5173` |
| `app.admin.email` / `app.admin.password` | `ADMIN_EMAIL` / `ADMIN_PASSWORD` | vazios |
| `app.etl.url` | `ETL_URL` | `http://localhost:8000/etl` |
| `app.etl.key` | `ETL_KEY` | vazio |

Dois pontos que custam tempo quando passam batido:

- **`PORT`.** A plataforma de deploy injeta a porta (no Render o Tomcat sobe na 10000). Sem
  `server.port=${PORT:8080}`, o deploy é marcado como *"no open ports"*.
- **`DB_USER` com `DB_USERNAME` como *fallback*.** São o mesmo valor com dois nomes: o roteiro de
  deploy usa `DB_USER`, e o nome antigo continua valendo para não quebrar shells locais já
  configurados.

## Banco de dados

**`ddl-auto=validate`**: o Hibernate não cria nem altera nada — ele apenas **confere** se o banco
corresponde às entidades e **recusa subir** se houver divergência. É uma escolha de segurança
(nenhuma migração acidental em produção) com um custo: as tabelas precisam existir antes da
primeira execução, e toda mudança de schema é um script manual.

Antes do primeiro ETL em um banco já criado, rode em ordem, de `Backend/sql/`:

| Script | O que faz |
|---|---|
| `003_consultor_etl_estatistica.sql` | **(A)** remove o `UNIQUE` de `consultor.senha`, torna `email` e `senha` nulos e cria o índice único `consultor(nome)`. **(B)** cria a tabela `estatistica_lote` |
| `005_servico_descricao_unica.sql` | Cria o índice único `servico(descricao)` |

Os dois índices únicos são o que faz os `INSERT ... ON CONFLICT` do `banco.py` funcionarem. Os
scripts são idempotentes; no DBeaver, use **Execute SQL Script (Alt+X)**, não *Execute SQL
Statement*, porque a ordem dos comandos importa.

A parte (A) do `003` precisa ser aplicada **junto** com o estado atual de `Consultor.java`
(`email`/`senha` nulos, `senha` sem `unique`). Com `validate`, afrouxar só um dos lados impede a
aplicação de subir.

> `Consultor` não é entidade de autenticação — o login roda em `Usuario`/`senhaHash`. `email` e
> `senha` ali são resquício das aulas 08/09 e ficaram nulos justamente para o ETL poder criar um
> consultor só com o nome que vem na planilha. O endpoint `POST /consultores/login` foi removido:
> comparava senha em texto puro e, com `senha` nula, viraria `NullPointerException`.

## Como rodar

**Pré-requisitos:** Java 21 e acesso a um PostgreSQL com as tabelas criadas.

```bash
cd Backend

# PowerShell — as variáveis valem para este shell
$env:DB_USER = "usuario"
$env:DB_PASSWORD = "senha"
$env:JWT_SECRET = "<32+ bytes>"

.\mvnw.cmd spring-boot:run        # Linux/macOS: ./mvnw spring-boot:run
```

```bash
curl http://localhost:8080/api/health
# {"status":"ok","servico":"norte-data-api"}
```

Para destravar um banco novo, acrescente `ADMIN_EMAIL` e `ADMIN_PASSWORD` antes de subir: o
`AdminInicial` cria o primeiro `ADMIN` já `ATIVO`. Sem as duas variáveis, o seed simplesmente não
roda — e ninguém consegue entrar, porque todo cadastro nasce `PENDENTE`.

Para o upload funcionar de ponta a ponta, o serviço Python precisa estar no ar na porta 8000.

### Build

```bash
.\mvnw.cmd clean package          # gera target/aula08-0.0.1-SNAPSHOT.jar
java -jar target/aula08-0.0.1-SNAPSHOT.jar
```

## Deploy

O `Dockerfile` desta pasta faz build em duas etapas: Maven + JDK 21 para compilar, imagem
`temurin:21-jre` para rodar — o que deixa a imagem final com apenas o necessário.

```dockerfile
FROM maven:3.9-eclipse-temurin-21 AS build
...
FROM eclipse-temurin:21-jre
COPY --from=build /app/target/*.jar app.jar
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
```

| Ponto | Observação |
|---|---|
| **Root Directory** | `Backend`, com **B maiúsculo** — o build roda em Linux, onde `backend` e `Backend` são pastas diferentes |
| **Health check** | `/api/health`, liberado sem token no `SecurityConfig` |
| **`MaxRAMPercentage=75`** | Em container, o padrão da JVM é 25% da memória. Em um plano de 512 MB isso dá ~128 MB de heap — aperto real para Spring Boot + Hibernate + Security, com risco de `OutOfMemoryError` no boot ou no primeiro ETL |
| **Variáveis** | `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `CORS_ORIGINS`, `ETL_URL`, `ETL_KEY`, `ADMIN_EMAIL`, `ADMIN_PASSWORD` |
| **`ETL_URL`** | Precisa terminar em **`/etl`**; só o host não resolve |
| **`CORS_ORIGINS`** | A URL da Vercel, **sem** `/` no fim |
| **Ordem** | Publique o Python primeiro: o `ETL_URL` desta API depende da URL dele |

## Testando com curl

```bash
# Health check, sem token
curl http://localhost:8080/api/health

# Cadastro (nasce PENDENTE)
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"nome":"Ana","email":"ana@teste.com","senha":"senha123"}'

# Login (um ADMIN precisa ter aprovado a conta antes)
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"ana@teste.com","senha":"senha123"}'

# Sem token: 401
curl -i http://localhost:8080/api/dashboard

# Com token
curl http://localhost:8080/api/dashboard \
  -H "Authorization: Bearer <token>"

# Validação reprovando: nível "E" volta 400 com o campo
curl -i -X POST http://localhost:8080/api/uploads/validadas \
  -H "Authorization: Bearer <token>" -H "Content-Type: application/json" \
  -d '{"arquivoNome":"teste.xlsx","descartadas":0,"linhas":[
        {"numeroLinha":2,"codigoCliente":"CLI-001","nomeCliente":"Empresa X",
         "consultor":"Ana Souza","segmento":"IND.","nivelCliente":"E",
         "faturamentoAnual":1000,"dataContratacao":"2025-01-15"}]}'
```
