# Norte Data · Ciência de dados

Serviço em **Python** responsável pelo ETL do Norte Data. Recebe do back-end as linhas já
validadas, padroniza os dados, calcula os indicadores estatísticos da carteira, escreve as frases
de análise e **grava tudo no PostgreSQL**. O dashboard do front-end exibe exatamente o que este
serviço gravou.

| | Produção | Local |
|---|---|---|
| Health check | `https://nortedata-python.onrender.com/saude` | <http://localhost:8000/saude> |
| Swagger UI (testar as rotas) | `https://nortedata-python.onrender.com/docs` | <http://localhost:8000/docs> |
| ReDoc (especificação) | `https://nortedata-python.onrender.com/redoc` | <http://localhost:8000/redoc> |

[← Voltar ao README geral](../README.md)

---

## Sumário

1. [Stack](#stack)
2. [Papel desta camada](#papel-desta-camada)
3. [Estrutura](#estrutura)
4. [Pipeline do lote](#pipeline-do-lote)
5. [API](#api)
6. [Limpeza e padronização](#limpeza-e-padronização)
7. [Regras de descarte](#regras-de-descarte)
8. [Estatísticas](#estatísticas)
9. [Análises em texto](#análises-em-texto)
10. [Gravação no banco](#gravação-no-banco)
11. [Configuração](#configuração)
12. [Como rodar](#como-rodar)
13. [Testes](#testes)
14. [Deploy](#deploy)

---

## Stack

| Pacote | Versão mínima | Uso no projeto |
|---|---|---|
| **FastAPI** | 0.115 | Cria a API: rotas `/saude`, `/etl` e `/testar` (`api.py`) |
| **Uvicorn** | 0.30 | Servidor ASGI que mantém a API no ar |
| **Pydantic** | via FastAPI | Valida o corpo do `POST /etl` (classe `Pedido`) |
| **pandas** | 2.2 | Tabelas de dados (`DataFrame`): limpeza, agrupamento e séries temporais |
| **NumPy** | 1.26 | Base numérica do pandas e do SciPy |
| **SciPy** | 1.13 | Correlação de Pearson e de Spearman (`analise.py`) |
| **SQLAlchemy** | 2.0 | Abre a conexão e executa o SQL de gravação (`banco.py`) |
| **psycopg** (binary) | 3.2 | Driver que conversa com o PostgreSQL por baixo do SQLAlchemy |
| **python-dotenv** | 1.0 | Lê o `.env` com as credenciais do banco (`config.py`) |

> FastAPI, Uvicorn e Pydantic **não** são conteúdo de Ciência de Dados. Estão aqui por um motivo
> só: permitir que o back-end Java converse com o Python pela rede. O trabalho analítico de fato
> acontece em `limpeza.py`, `analise.py` e `insights.py`.

## Papel desta camada

| Faz | Não faz |
|---|---|
| Padroniza grafias, converte tipos e descarta linha inconsistente | Autenticar usuário (é o Java quem faz) |
| Calcula as medidas estatísticas da carteira | Decidir o que o usuário pode ver |
| Gera as frases de análise em português | Devolver os dados calculados ao Java |
| Grava lote, clientes, consultores, serviços, contratos e estatísticas | Gravar ou ler a tabela `usuarios` |

**É a única camada que grava dado analítico.** O Java valida e encaminha; o Python grava e responde
apenas `{"ok": true}`. O dashboard não recebe nada deste serviço de volta — ele lê do banco,
através do Java.

## Estrutura

| Arquivo | Responsabilidade |
|---|---|
| `api.py` | Rotas da API, verificação da chave `X-ETL-Key` e formato do corpo |
| `main.py` | Coordena um lote: cria, trata, calcula, grava e fecha |
| `limpeza.py` | **Transformação:** limpeza, padronização e conversão de tipos |
| `analise.py` | **Análise:** as medidas estatísticas e os blocos do dashboard |
| `insights.py` | Transforma os números em frases em português |
| `banco.py` | **Carga:** único arquivo que acessa o banco |
| `config.py` | Lê o `.env` e monta a URL de conexão |
| `testar_conexao.py` | Diagnóstico: testa as credenciais contra o PostgreSQL |
| `amostras/clientes.json` | Linhas de exemplo para a rota `/testar` |
| `requirements.txt` | Dependências |

Separação deliberada: **só o `banco.py` conhece SQL**. `limpeza.py`, `analise.py` e `insights.py`
recebem e devolvem estruturas de dados, o que permite rodá-los sem banco nenhum — é exatamente o
que a rota `/testar` faz.

## Pipeline do lote

```mermaid
flowchart TD
    J["Back-end Spring<br/>POST /etl + X-ETL-Key"] --> A["api.py<br/>confere a chave e o corpo"]
    A --> M["main.py<br/>processar_lote()"]
    M --> L1["banco.py · criar_lote()<br/>status PROCESSANDO"]
    L1 --> T["limpeza.py · tratar()<br/>padroniza e converte tipos"]
    T --> C["analise.py · calcular()<br/>medidas e agrupamentos"]
    C --> I["insights.py · gerar_insights()<br/>frases em português"]
    I --> G["banco.py · gravar_resultado()<br/>clientes, contratos e estatísticas"]
    G --> P["status PROCESSADO"]
    G --> DB[("PostgreSQL")]
    P --> R["200 {ok: true}"]
    T -. "qualquer falha" .-> E["banco.py · marcar_erro()<br/>status ERRO + motivo"]
    C -. "qualquer falha" .-> E
    G -. "qualquer falha" .-> E
    E --> R5["500 com a mensagem"]
```

1. O back-end envia as linhas válidas para `POST /etl`, com a chave no header `X-ETL-Key`.
2. **O Python cria o registro do lote**, com status `PROCESSANDO`. É esse status que o dashboard
   exibe enquanto o processamento acontece, e é o gatilho do *polling* da tela.
3. Os dados são padronizados, os indicadores calculados e as frases geradas.
4. Clientes, consultores, serviços, contratos e o JSON de estatísticas são gravados **em uma única
   transação**, e o lote passa a `PROCESSADO`.
5. Se qualquer etapa falhar, o lote é marcado como `ERRO` com o motivo — que aparece no dashboard
   — e a API responde `500`.

### Status do lote

| Status | Quando | O que o front faz |
|---|---|---|
| `PROCESSANDO` | Lote criado, ETL em andamento | Mostra "processando" e repete o `GET` a cada 5 s |
| `PROCESSADO` | Gravação concluída | Renderiza indicadores, gráficos e insights |
| `ERRO` | Alguma etapa falhou; `mensagem` traz o motivo | Mostra o motivo e **não** insiste |

A ordem — criar o lote **antes** de processar — existe para que a falha fique registrada. Se o
lote só fosse criado no fim, um erro no meio do caminho não deixaria rastro nenhum no banco e a
tela não teria o que explicar.

## API

O FastAPI gera duas documentações automaticamente, a partir das anotações de tipo e das classes
Pydantic do `api.py`:

| Documentação | Para que serve |
|---|---|
| **Swagger UI** (`/docs`) | Consultar as rotas e **testá-las pelo navegador** |
| **ReDoc** (`/redoc`) | Ler a especificação, com os modelos de dados de cada rota |

| Método | Rota | Função |
|---|---|---|
| `GET` | `/saude` | Diagnóstico: `{"status": "ok"}` |
| `POST` | `/etl` | Processa e **grava** um lote. Chamado só pelo back-end |
| `POST` | `/testar` | Processa uma lista de linhas e devolve os indicadores, **sem gravar** |

### `GET /saude`

Responde `{"status": "ok"}`. É o health check da plataforma de deploy e a forma mais rápida de
saber se o serviço está no ar.

### `POST /etl`

**Header:** `X-ETL-Key`, com o mesmo valor de `ETL_API_KEY`.

> Se `ETL_API_KEY` estiver **vazia**, a chave não é exigida — aceitável na máquina local,
> perigoso em produção: com a variável vazia a rota que grava no banco fica aberta.

**Corpo** (classe `Pedido`, validada pelo Pydantic):

| Campo | Tipo | Descrição |
|---|---|---|
| `arquivoNome` | texto | Nome da planilha enviada. Padrão: `"planilha"` |
| `recebidas` | número | Total de linhas da planilha, boas e ruins |
| `invalidas` | número | Linhas descartadas pelo front e rejeitadas pelo back-end. Padrão: `0` |
| `comAviso` | número | Linhas válidas que carregavam algum aviso (ex.: segmento `IND.` corrigido). Vira a coluna `upload_lote.linhas_com_aviso`. Padrão: `0` |
| `linhas` | lista | As linhas válidas, uma por cliente |

As linhas chegam em **camelCase** (`codigoCliente`), porque é como o Java monta o JSON. A primeira
coisa que o `tratar()` faz é converter os nomes para `snake_case` — não há tradução no meio.

**Respostas:**

| Código | Situação |
|---|---|
| `200` | Lote processado e gravado: `{"ok": true}` |
| `401` | `X-ETL-Key` ausente ou diferente de `ETL_API_KEY` |
| `422` | A lista `linhas` veio vazia |
| `500` | Falha no processamento; o lote fica com status `ERRO` e o motivo |

### `POST /testar`

Recebe uma lista de linhas direto no corpo, executa a limpeza e os cálculos e devolve o JSON de
indicadores. **Não abre conexão com o banco.** É a forma mais rápida de conferir uma mudança na
limpeza ou nas contas:

```bash
curl -X POST http://localhost:8000/testar \
  -H "Content-Type: application/json" \
  -d @amostras/clientes.json
```

## Limpeza e padronização

Etapa de **transformação** (`limpeza.py`). Entra um `DataFrame` com os valores como vieram da
planilha; sai um `DataFrame` tratado, mais a lista das linhas recusadas e um relatório de quantas
correções foram feitas.

### Textos

Todo campo de texto perde espaço nas bordas e espaço duplicado no meio; vazio vira `None`.

| Antes | Depois |
|---|---|
| `"  Metalúrgica   Bragança "` | `"Metalúrgica Bragança"` |
| `"   "` | `None` |

```python
t = re.sub(r"\s+", " ", str(v)).strip()
```

### Nomes próprios e preposições

O consultor é convertido para formato de título, **mantendo as preposições em minúsculo**. Um
`str.title()` comum devolveria `"Maria Da Silva"`, que está errado em português.

| Antes | Depois |
|---|---|
| `"ANA SOUZA"` | `"Ana Souza"` |
| `"ana souza"` | `"Ana Souza"` |
| `"MARIA DA SILVA"` | `"Maria da Silva"` |
| `"joão dos santos"` | `"João dos Santos"` |

Preposições tratadas: `de`, `da`, `do`, `das`, `dos`, `e` — e só quando **não** são a primeira
palavra.

Esse detalhe tem efeito direto no banco: `ANA SOUZA` e `Ana Souza` em linhas diferentes viram
**um único consultor**, em vez de dois registros que dividiriam a mesma carteira no gráfico de
faturamento por consultor.

### Sinônimos de segmento

A chave de busca é o texto **sem acento, minúsculo e sem pontuação** (função `_simples`), o que
faz `IND.`, `Indústria` e `industria` caírem na mesma entrada.

| Antes | Depois |
|---|---|
| `"IND."`, `"industria"`, `"Industrial"`, `"INDÚSTRIA"` | `Indústria` |
| `"COM."`, `"comercio"`, `"Comércio"` | `Comércio` |
| `"serv"`, `"servico"`, `"serviços"` | `Serviços` |
| `"saude"`, `"Saúde"` | `Saúde` |
| `"edu"`, `"educacao"` | `Educação` |
| `"TI"`, `"tec"`, `"tecnologia"` | `Tecnologia` |

São os **6 segmentos oficiais**. Segmento que não está no dicionário é convertido para formato de
título e **marcado como não reconhecido** — a linha é descartada (ver [regras de
descarte](#regras-de-descarte)).

> Esta tabela existe em três lugares: aqui (`SEGMENTOS`), em `UploadValidacaoService.java`
> (`SEGMENTOS_PADRAO`) e em `src/stores/validacaoPlanilha.js` (`SEGMENTOS_PADRAO`), com **as
> mesmas 14 chaves** nos três. Mudou em um, mude nos três: sinônimo conhecido só aqui ainda é
> corrigido no ETL, mas não aparece como desvio no relatório de validação da tela.

### Serviços

A coluna `servicos_contratados` é uma lista separada por `;`. O tratamento separa, limpa, remove
repetição e padroniza cada nome:

| Antes | Depois |
|---|---|
| `"internet dedicada; FIREWALL ;backup"` | `["Internet Dedicada", "Firewall", "Backup"]` |
| `"backup;Backup; backup "` | `["Backup"]` |
| `"MPLS;;cloud"` | `["MPLS", "Cloud"]` |
| `None` | `[]` |

Nomes oficiais: `Internet Dedicada`, `Link Empresarial`, `Firewall`, `Backup`, `MPLS` e `Cloud`.
Serviço desconhecido **não** descarta a linha: entra em formato de título, porque a lista de
serviços do provedor pode crescer.

A quantidade de serviços alimenta a coluna derivada `qtd_servicos`, usada na correlação.

### Valores monetários

Planilha brasileira escreve `1.850.000,50`; planilha americana, `1,850,000.50`; e alguém sempre
digita `R$`. A função `parse_numero` resolve os três:

| Antes | Depois | Como decide |
|---|---|---|
| `1850000` (número) | `1850000.0` | Já é número |
| `"1850000.50"` | `1850000.5` | Só ponto, não é formato de milhar |
| `"1.850.000,50"` | `1850000.5` | Tem os dois símbolos; a vírgula vem depois → é o decimal |
| `"1,850,000.50"` | `1850000.5` | Tem os dois; o ponto vem depois → vírgulas são milhar |
| `"R$ 1.850.000,50"` | `1850000.5` | Remove `R$` e espaços antes de converter |
| `"1.850.000"` | `1850000.0` | Só ponto, em grupos de 3 → milhar |
| `"abc"`, `"12x"` | `None` | Sobrou letra |

A regra geral: **o último símbolo é o separador decimal**.

### Datas

| Antes | Depois |
|---|---|
| `"2025-01-15"` | `date(2025, 1, 15)` |
| `"2026-07-08T00:00:00.000Z"` | `date(2026, 7, 8)` |
| `"15/01/2025"` | `date(2025, 1, 15)` |
| `datetime` ou `Timestamp` | a parte de data |
| `"31/02/2025"` | `None` — data inexistente |
| `"15-01-2025"` | `None` — formato não previsto |

O formato com `T` e hora importa no fluxo real: o SheetJS lê a célula com `cellDates: true`, o
valor vira `Date` no navegador e o JSON o serializa em ISO com hora.

### Normalizações restantes

| Campo | Regra | Exemplo |
|---|---|---|
| `codigo_cliente` | Maiúsculas | `"cli-001"` → `"CLI-001"` |
| `nivel_cliente` | Maiúsculas | `"a"` → `"A"` |
| `uf` | Maiúsculas se tiver 2 letras; caso contrário `None` | `"sp"` → `"SP"`; `"São Paulo"` → `None` |

UF inválida **não** descarta a linha: a coluna é opcional e perder um cliente por causa dela seria
desproporcional.

### Colunas derivadas

| Coluna | Origem |
|---|---|
| `segmento_original` | O segmento como estava escrito, para o relatório de qualidade |
| `servicos` | A lista padronizada |
| `qtd_servicos` | `len(servicos)` |
| `mes` | `data_contratacao` no formato `aaaa-mm`, para a série temporal |

## Regras de descarte

Depois de padronizar, o `limpeza.py` faz uma **validação defensiva**. O back-end já validou — esta
camada protege o banco contra o que tenha escapado, e contra chamadas que nunca passaram pela tela.

| Motivo | Regra | Mensagem registrada |
|---|---|---|
| Campo obrigatório vazio | As 7 colunas obrigatórias precisam ter valor **depois** da conversão | `codigo_cliente: vazio ou inválido` |
| Segmento não reconhecido | Não está no dicionário `SEGMENTOS` | `segmento: 'Agro' não reconhecido` |
| Nível fora do padrão | Diferente de A, B ou C | `nivel_cliente: 'E' fora de A/B/C` |
| Faturamento negativo | Menor que zero | `faturamento_anual: negativo` |
| Código duplicado | Código repetido no mesmo lote — **a primeira ocorrência fica** | `codigo_cliente: duplicado` |

Colunas obrigatórias: `codigo_cliente`, `nome_cliente`, `consultor`, `segmento`, `nivel_cliente`,
`faturamento_anual` e `data_contratacao`.

> **`servicos_contratados` é opcional**, por decisão do projeto. Cliente sem serviço entra com
> `qtd_servicos = 0` e nenhum contrato; apenas não aparece nos gráficos de serviço. A lista
> `OBRIGATORIAS` é escrita de forma explícita, e não como uma fatia de `COLUNAS`, porque
> `servicos_contratados` está no **meio** da ordem da planilha (índice 6): `COLUNAS[:7]` a manteria
> e ainda derrubaria `data_contratacao`.

Uma linha descartada não interrompe o lote. Ela entra no `DataFrame` `rejeitadas` do
`ResultadoTransformacao`, com a linha original, o código, o nome e o motivo — **estrutura em
memória, não tabela do banco**. Só a *contagem* sobrevive ao fim do processo: o `main.py` passa
`len(res.rejeitadas)` ao `gravar_resultado`, e ela aparece na mensagem final do lote, que é o que
o dashboard exibe — *"ETL concluído: 33 clientes tratados, 2 linhas recusadas na limpeza."*

O motivo individual, portanto, fica só no log do serviço. É uma limitação conhecida: o relatório
detalhado que o usuário lê é o do front (`RelatorioValidacao.vue`), gerado antes do envio; esta
camada é a rede de segurança, e o que ela recusa já deveria ter sido barrado antes.

### Relatório de qualidade

O `limpeza.py` também conta **quantos valores a padronização mudou**, por coluna (`segmento`,
`consultor`, `nivel_cliente`), e monta a lista "como estava escrito → como ficou" com o número de
ocorrências. É o que alimenta o rodapé do dashboard: dá para ver que 23 grafias diferentes de
segmento viraram os 6 oficiais.

## Estatísticas

Etapa de **análise** (`analise.py`). Tudo é devolvido em camelCase e 100% serializável em JSON —
`NaN` e infinito viram `null`, porque JSON não os representa.

### Medidas resumo do faturamento anual

| Medida | Como é calculada | Por que está aqui |
|---|---|---|
| **Total de clientes** | `len` | Tamanho da carteira |
| **Faturamento total** | `sum` | Volume da carteira |
| **Média** | `mean` | Valor médio por cliente |
| **Mediana** | `median` | O cliente do meio; não se desloca por causa de um cliente gigante |
| **Desvio padrão** | `std(ddof=1)` — divisor `n-1`, desvio **amostral** | Quanto os clientes se espalham em torno da média |
| **Mínimo** e **máximo** | `min`, `max` | Os extremos da carteira; a **amplitude** é a diferença entre os dois |
| **1º quartil (Q1)** | `quantile(0.25)` | 25% dos clientes faturam menos que isso |
| **3º quartil (Q3)** | `quantile(0.75)` | 75% faturam menos que isso; com Q1 delimita a metade central |
| **Coeficiente de variação** | `desvio padrão ÷ média` | Dispersão **relativa**: permite comparar carteiras de tamanhos diferentes |

O desvio padrão é `None` quando há um só cliente — com um único valor ele não existe. O
coeficiente de variação é `None` quando a média é zero, para não dividir por zero.

**Média × mediana** é a comparação mais informativa do painel. Média muito acima da mediana
significa carteira concentrada: poucos clientes grandes puxando o valor médio para cima. Nesse
caso, a mediana descreve melhor o cliente típico — e o `insights.py` escreve exatamente essa
frase quando detecta a diferença.

### Mais frequentes (moda)

| Indicador | Cálculo |
|---|---|
| `segmentoMaisFrequente` | Moda da coluna `segmento` |
| `nivelMaisFrequente` | Moda da coluna `nivel_cliente` |
| `servicoMaisContratado` | Moda da lista de serviços, depois de `explode()` |
| `mediaServicosPorCliente` | Média de `qtd_servicos` |
| `consultores` | Contagem de consultores distintos |

### Blocos do dashboard

| Bloco | Conteúdo | Ordenação |
|---|---|---|
| `porSegmento` | Clientes, % de clientes, faturamento total, % do faturamento, média, mediana, desvio padrão, mínimo e máximo | Mais clientes primeiro |
| `porNivel` | As mesmas medidas, por nível | A → B → C |
| `porConsultor` | As mesmas medidas, por consultor | Mais clientes primeiro |
| `porServico` | Clientes que contrataram, percentual e faturamento médio de quem contratou | Mais contratado primeiro |
| `porMes` | Contratações, faturamento e total acumulado | Cronológica |
| `correlacao` | Pearson, Spearman, os valores-p, `n` e a interpretação | — |
| `topClientes` | Os 5 clientes de maior faturamento | Decrescente |
| `qualidade` | Linhas recebidas, válidas e inválidas, correções por coluna e os segmentos corrigidos | — |

**`porMes` preenche os meses vazios.** A série é reconstruída de ponta a ponta com
`period_range` + `reindex(meses, fill_value=0)`: um mês sem contratação aparece com zero, em vez
de desaparecer. Sem isso o gráfico de linha ligaria março a maio como se abril não existisse.

### Correlação

Entre **quantidade de serviços** e **faturamento anual**:

| Medida | O que mede |
|---|---|
| **Pearson** (`r`) | Relação **linear**: cada serviço a mais soma aproximadamente o mesmo valor |
| **Spearman** (`ρ`) | Relação **monotônica**, por ordem (*ranking*): resiste a outlier e a relação em curva |
| **valor-p** | Probabilidade de observar essa relação por acaso |

Interpretação da força, por `|r|`:

| Faixa | Leitura |
|---|---|
| ≥ 0,7 | forte |
| 0,4 a 0,7 | moderada |
| < 0,4 | fraca |

Com menos de 3 clientes, ou sem variação em um dos eixos, a correlação devolve `null` em todos os
campos — não existe correlação a calcular, e inventar um número seria pior do que não ter.

## Análises em texto

`insights.py` transforma os números em frases em português, prontas para a tela. São sete
possíveis:

1. **Segmento com a maior carteira** — nome, número de clientes e percentual.
2. **Média × mediana** — se a média passar a mediana em mais de 10%, explica a concentração;
   se forem próximas, informa que a carteira é equilibrada.
3. **Clientes nível A** — quanto por cento do faturamento concentram, com quanto por cento dos
   clientes.
4. **Consultor com maior faturamento** sob gestão, com o valor e o número de clientes.
5. **Serviço mais contratado**, com presença e percentual.
6. **Pico de contratações** — mês ou meses de pico; se o pico se repetir em mais de três meses, a
   frase muda para "contratações distribuídas ao longo do tempo".
7. **Correlação** — a interpretação, com o `r` de Pearson.

Os valores são formatados em padrão brasileiro: `R$ 1.850.000,50` e `25,0%`.

## Gravação no banco

Etapa de **carga** (`banco.py`) — o único arquivo que acessa o banco.

| Função | O que faz |
|---|---|
| `criar_engine()` | Abre a conexão, com `pool_pre_ping=True` (testa se a conexão está viva antes de usar) |
| `criar_lote()` | `INSERT` em `upload_lote` com status `PROCESSANDO`; devolve o `id_lote` |
| `marcar_erro()` | `UPDATE` para `ERRO` com o motivo, limitado a 480 caracteres |
| `gravar_resultado()` | Grava clientes, contratos e estatísticas e fecha o lote como `PROCESSADO` |

### Tudo em uma transação

`gravar_resultado` abre um único `engine.begin()`: ou o lote inteiro é gravado, ou nada muda. Um
erro na linha 30 de 33 não deixa 29 clientes órfãos no banco.

A ordem dentro da transação:

1. **Limpeza prévia** — apaga contratos, clientes e estatística **daquele lote**, para que
   reprocessar o mesmo lote substitua o resultado em vez de duplicar. Os contratos saem **antes**
   dos clientes: a FK `contrato → cliente` não tem `ON DELETE CASCADE` neste schema. O filtro por
   `id_lote` protege os clientes cadastrados à mão pelo CRUD, que têm `id_lote` nulo.
2. **Clientes**, um por um, com `RETURNING id_cliente`.
3. **Contratos** — um por serviço do cliente.
4. **Estatísticas** — o JSON completo em `estatistica_lote`.
5. **Fechamento** — `UPDATE upload_lote SET status = 'PROCESSADO'` com a mensagem de resumo.

Consultores e serviços são **reaproveitados** quando já existem, via
`INSERT ... ON CONFLICT (coluna) DO NOTHING` seguido de `SELECT`, com um cache em memória por lote
para não repetir consulta. É o que faz `ANA SOUZA` e `Ana Souza` virarem um consultor só.

Valores de texto são cortados na largura real da coluna (`codigo_cliente` 50, `nome_empresa` 180,
`segmento` 100, `cidade` 100, `consultor.nome` 150, `servico.descricao` 150). Sem o corte, um
valor longo da planilha estouraria a coluna e derrubaria o lote inteiro no meio da transação.

> ### Adaptado para o schema do Norte Data
>
> Esta pasta veio do material de referência da disciplina, e **só o `banco.py` foi modificado** —
> os outros `.py` seguem o original. O schema do Norte Data usa outros nomes:
>
> | Referência | Norte Data |
> |---|---|
> | `upload_lote.id` | `upload_lote.id_lote` |
> | `cliente.id` / `.lote_id` | `cliente.id_cliente` / `.id_lote` |
> | `cliente.codigo_cti` | `cliente.codigo_cliente` |
> | `cliente.nome` | `cliente.nome_empresa` |
> | `cliente.consultor_id` | `cliente.id_consultor` |
> | `cliente.segmento_id` → tabela `segmento` | `cliente.segmento` é **texto** |
> | (não existe) | `cliente.status` é `NOT NULL` → gravamos `'ATIVO'` |
> | `consultor.id` | `consultor.id_consultor` |
> | `servico.nome` | `servico.descricao` + `servico.valor` `NOT NULL` |
> | `contrato.cliente_id` / `.servico_id` | `contrato.id_cliente` / `.id_servico` |
> | `estatistica_lote.lote_id` | `estatistica_lote.id_lote` |
>
> `servico.valor` é `NOT NULL` e a planilha não traz preço: entra `0`. Quem cadastrar o serviço
> pelo CRUD depois é que define o valor real.
>
> **Pré-requisito de schema:** rode `Backend/sql/003_consultor_etl_estatistica.sql` e
> `Backend/sql/005_servico_descricao_unica.sql` antes do primeiro ETL. Sem os índices únicos de
> `consultor(nome)` e `servico(descricao)`, os `ON CONFLICT` falham com *"there is no unique or
> exclusion constraint matching the ON CONFLICT specification"*.

### Data e hora

`agora_utc()` devolve o horário em UTC **sem fuso** (`tzinfo=None`), porque é assim que o Spring
Boot grava `TIMESTAMP` neste projeto. Misturar os dois formatos na mesma coluna produziria lotes
ordenados de forma errada.

## Configuração

Copie `.env.example` para `.env` e preencha:

| Variável | Descrição |
|---|---|
| `DB_HOST` | Servidor do banco (`nortedata.postgres.database.azure.com`) |
| `DB_PORT` | Porta; normalmente `5432` |
| `DB_NAME` | Nome do banco |
| `DB_USER`, `DB_PASSWORD` | **As mesmas credenciais** que o back-end Java usa |
| `DB_SSLMODE` | `require` no Azure e no Neon |
| `ETL_API_KEY` | Chave exigida no header `X-ETL-Key`; precisa ser igual ao `ETL_KEY` do back-end |

`config.py` monta a URL `postgresql+psycopg://...` com `sqlalchemy.engine.URL.create`, que escapa
caracteres especiais da senha — concatenar a URL à mão quebraria com uma senha contendo `@` ou `/`.

O `.env` é ignorado pelo Git (padrão `*.env` do `.gitignore` da raiz). O `.env.example` **não** é
pego por esse padrão, porque termina em `.example`: senha escrita nele é senha publicada, então
ele precisa continuar com `DB_USER=` e `DB_PASSWORD=` vazios.

## Como rodar

```bash
cd analytics-python
python -m venv .venv
.venv\Scripts\activate                 # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
copy .env.example .env                 # Linux/macOS: cp .env.example .env
#   preencha DB_USER e DB_PASSWORD
uvicorn api:app --port 8000
```

O serviço fica em <http://localhost:8000>, com o Swagger em <http://localhost:8000/docs>. No
back-end, `ETL_URL` deve apontar para `http://localhost:8000/etl`.

> Rode **sem** `--reload`: alteração em `.py` só passa a valer depois de reiniciar o processo.

## Testes

### 1. Conexão com o banco

```bash
python testar_conexao.py
```

Mostra a versão do PostgreSQL e quantos lotes já existem; se as tabelas ainda não foram criadas,
avisa. Falhando, aponta os dois suspeitos de sempre: o `.env` e a liberação do IP no firewall do
Azure.

### 2. Processamento sem gravar

Com o serviço no ar, abra o Swagger (<http://localhost:8000/docs>), escolha `POST /testar` e envie
o conteúdo de `amostras/clientes.json`. A resposta traz os indicadores calculados e **nada é
gravado**. Com essa amostra, média e mediana devem sair iguais a **1.135.000**.

### 3. Fluxo completo

Com os três serviços no ar, envie uma planilha pela tela e confira no banco:

```sql
SELECT l.id_lote, l.arquivo_nome, l.status, l.total_linhas, l.linhas_validas,
       (SELECT count(*) FROM cliente  c WHERE c.id_lote = l.id_lote) AS clientes,
       (SELECT count(*) FROM contrato ct
          JOIN cliente c2 ON c2.id_cliente = ct.id_cliente
         WHERE c2.id_lote = l.id_lote)                               AS contratos,
       length(e.resultado) AS bytes_json
  FROM upload_lote l
  LEFT JOIN estatistica_lote e ON e.id_lote = l.id_lote
 ORDER BY l.id_lote DESC;
```

O lote deve estar `PROCESSADO`, com `clientes` igual a `linhas_validas` menos o que a limpeza
recusou, e `bytes_json` preenchido.

## Deploy

```
uvicorn api:app --host 0.0.0.0 --port $PORT
```

Executado com a pasta `analytics-python` como **Root Directory**; `$PORT` é injetada pela
plataforma.

| Ponto | Observação |
|---|---|
| Health check | `/saude` |
| Variáveis | `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `DB_SSLMODE=require`, `ETL_API_KEY` |
| **Fixe a versão do Python** | Sem isso a plataforma usa a mais recente, e `numpy`/`scipy`/`pandas` podem não ter *wheel* pronta para ela — o `pip` tenta compilar do zero e o build estoura o tempo. Python 3.12 é uma escolha segura |
| **`ETL_API_KEY` é obrigatória** | Vazia, a rota que grava no banco fica aberta |
| Ordem de publicação | Este serviço **primeiro**: o `ETL_URL` do back-end depende da URL dele, com `/etl` no fim |

Depois do deploy, confira `/saude` e `/docs` e só então aponte o `ETL_URL` do back-end para o
endereço `/etl` deste serviço.
