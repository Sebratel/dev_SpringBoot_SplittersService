      SELECT DISTINCT
        COALESCE(NULLIF(TRIM(base."PONTO DE ACESSO CODE"), ''), TRIM(base."PONTO DE ACESSO")) AS "code",
        COALESCE(NULLIF(TRIM(base."PONTO DE ACESSO"), ''), TRIM(base."PONTO DE ACESSO CODE")) AS "title"
      FROM ({{base}}) base
      WHERE
        base."ID[SPLT.SECUNDARIO]" IS NOT NULL
        AND COALESCE(NULLIF(TRIM(base."PONTO DE ACESSO CODE"), ''), TRIM(base."PONTO DE ACESSO")) IS NOT NULL
      ORDER BY "title" ASC, "code" ASC
