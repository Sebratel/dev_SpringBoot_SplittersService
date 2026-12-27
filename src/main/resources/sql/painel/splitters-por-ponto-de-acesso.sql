      SELECT DISTINCT TRIM(base."CÓDIGO[SPLT.SECUNDARIO]"::text) AS "splitterCode"
      FROM ({{base}}) base
      WHERE COALESCE(
        NULLIF(TRIM(base."PONTO DE ACESSO CODE"::text), ''),
        TRIM(base."PONTO DE ACESSO"::text)
      ) = ANY($1::text[])
        AND TRIM(base."CÓDIGO[SPLT.SECUNDARIO]"::text) <> ''
      ORDER BY "splitterCode" ASC
