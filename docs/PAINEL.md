# Painel: leituras e integrações das telas do Splitters

Prefixo `/api/v1/splitters/painel`. São as rotas que o React chamava no servidor Node (`/api/...` do
`dev_ReactJS_Splitters`), com a mesma query, o mesmo corpo e o mesmo JSON de resposta: `/api/olts` virou
`/api/v1/splitters/painel/olts`, e assim por diante. Duas são novas, porque a lógica estava no navegador:
`/autoisp/eventos` e `/geocode/reverso`.

As gravações que também vão para a Voalle ficam em `/api/v1/splitters/massivas` ([MASSIVAS.md](MASSIVAS.md)).

## Erros

`{"success": false, "code": "...", "message": "...", "error": "..."}`

| HTTP | `code` | Quando |
|---|---|---|
| 400 | `PARAMETRO_INVALIDO` | falta parâmetro ou ele é inválido |
| 404 | `NAO_ENCONTRADO` | cliente ou massiva não existe |
| 409 | `ESTADO_INVALIDO`, `splitter_conflict`, `splitter_locked` | massiva ainda aberta; splitter já em outro evento; outra abertura em andamento |
| 424 | `NAO_CONFIGURADO`, `INTEGRACAO_INDISPONIVEL` | falta variável de ambiente; ONU, GeoGrid, AutoISP, OSRM ou HSM fora do ar |
| 500 | `BANCO_INDISPONIVEL` | falha no ERP ou no MariaDB (o detalhe fica só no log) |

Nunca 502, 503 ou 504: o circuit breaker do gateway trocaria a resposta. O React converte 424 em 503 antes de
entregar às telas, que já tratavam 503.

## Quem pode

O serviço confia em quem o gateway autenticou. A permissão por usuário é conferida antes, no nginx do Splitters
(`auth_request` para `/api/auth/gateway-check`), que sobrescreve `X-Splitters-User` e `X-Splitters-Admin`.
**`X-Splitters-Admin: true` libera a trava de splitter**: outro consumidor do gateway com acesso a
`/massiva/splitter-guard/reserve` conseguiria mandar esse cabeçalho. Restrinja a rota em `allowed-routes`.

Desde 29/12/2026, o conflito com massiva aberta também é liberado sem ser administrador, com `override` e um relato
de pelo menos 10 caracteres. O cabeçalho de administrador continua exigido quando há GMUD em execução no site.

`POST /massivas/hsm` dispara WhatsApp real. Não use para testar.

## Datas

As colunas do MariaDB guardam horário de Brasília sem fuso. `history/list` e `affected-verifications` respondem com
`-03:00`; as demais, em UTC (`Z`).

## Consultas

O SQL fica em `src/main/resources/sql/painel`, um arquivo por consulta, com parâmetros `$1, $2...`. Os do banco de ONU
exigem `ONU_DB_*`.

## Continua no servidor Node

GMUD, alívio de rede, chat do planejamento, login e configurações da plataforma, captura diária de indicadores
(`dashboard_kpi_daily`, `splitter_snapshots`) e a conferência com a Voalle.

## Rotas (58)

| Método | Rota |
|---|---|
| `GET` | `/autoisp/eventos` |
| `GET` | `/cancellations/active-base` |
| `GET` | `/cancellations/by-splitter` |
| `GET` | `/cancellations/massiva-impact` |
| `GET` | `/cancellations/summary` |
| `GET` | `/clientes/{cliente}/patrimonios` |
| `GET` | `/clientes/{conexao}` |
| `GET` | `/equipamentos/overview` |
| `GET` | `/eventos/massiva/{protocolo}/clientes-excluidos` |
| `GET` | `/geocode/reverso` |
| `GET` | `/geogrid/clientes/{cliente}` |
| `GET` | `/geogrid/clientesAtendimentos` |
| `GET` | `/geogrid/equipamentos/{equipamento}/portas` |
| `GET` | `/intelligence/maintenance-by-splitter` |
| `POST` | `/massiva/clientes-em-evento` |
| `POST` | `/massiva/clientes-excluidos` |
| `GET` | `/massiva/connections` |
| `POST` | `/massiva/connections/batch` |
| `POST` | `/massiva/connections/batch-summary` |
| `POST` | `/massiva/history/affected-clients-signal` |
| `POST` | `/massiva/history/affected-signal-progress` |
| `GET` | `/massiva/history/affected-verifications` |
| `POST` | `/massiva/history/day-shift-recurrence` |
| `GET` | `/massiva/history/list` |
| `GET` | `/massiva/history/mttd-mttr-kpis` |
| `GET` | `/massiva/history/open-filter-splitter-codes` |
| `GET` | `/massiva/history/open-splitter-codes` |
| `POST` | `/massiva/history/period-links` |
| `POST` | `/massiva/history/period-rollup` |
| `GET` | `/massiva/history/splitter-stats` |
| `POST` | `/massiva/history/update-classification` |
| `POST` | `/massiva/history/verify-affected-clients` |
| `GET` | `/massiva/routes` |
| `POST` | `/massiva/splitter-guard/check` |
| `POST` | `/massiva/splitter-guard/release` |
| `POST` | `/massiva/splitter-guard/reserve` |
| `POST` | `/massivas/hsm` |
| `GET` | `/olts` |
| `POST` | `/onu-diagnostics/batch` |
| `GET` | `/onu-diagnostics/by-model` |
| `GET` | `/onu-diagnostics/by-username/{username}` |
| `GET` | `/onu-diagnostics/recent-changes` |
| `GET` | `/onu-diagnostics/summary` |
| `GET` | `/onu-diagnostics/summary-by-splitter` |
| `GET` | `/splitters` |
| `GET` | `/splitters-by-code` |
| `GET` | `/splitters/access-points` |
| `GET` | `/splitters/condo-redistribution` |
| `GET` | `/splitters/connections` |
| `GET` | `/splitters/filter-options` |
| `GET` | `/splitters/intelligence-batch` |
| `GET` | `/splitters/neighbors` |
| `GET` | `/splitters/neighbors-routed` |
| `GET` | `/splitters/operational-priority` |
| `GET` | `/splitters/primarios` |
| `POST` | `/splitters/rotas-por-pppoe` |
| `GET` | `/splitters/trends` |
| `GET` | `/stats` |
