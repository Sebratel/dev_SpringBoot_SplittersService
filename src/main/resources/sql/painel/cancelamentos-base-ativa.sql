SELECT
  s.tipo_local           AS tipo_local,
  s.nome_condominio      AS nome_condominio,
  COUNT(*)::int          AS splitters,
  SUM(s.busy_count)::int AS active_clients
FROM (
  SELECT DISTINCT ON (base."ID[SPLT.SECUNDARIO]")
    base."ID[SPLT.SECUNDARIO]"           AS id,
    NULLIF(TRIM(base."TIPO LOCAL"), '')  AS tipo_local,
    NULLIF(TRIM(base."NOME CONDOMÍNIO"), '') AS nome_condominio,
    COALESCE(base."BUSY_COUNT", 0)::int  AS busy_count
  FROM ({{base}}) base
  WHERE base."ID[SPLT.SECUNDARIO]" IS NOT NULL
  ORDER BY base."ID[SPLT.SECUNDARIO]" ASC
) s
GROUP BY s.tipo_local, s.nome_condominio
