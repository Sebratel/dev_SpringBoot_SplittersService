      SELECT DISTINCT
        NULLIF(TRIM(base."RUA[SPLT.SECUNDARIO]"), '') AS "street",
        NULLIF(TRIM(base."CIDADE[SITE]"), '') AS "city",
        NULLIF(TRIM(base."NOME CONDOMÍNIO"), '') AS "condominium",
        -- Bloco extraído do título do splitter (ex.: "BL A" → "A"); espelha extractBlockFromTitle.
        NULLIF(UPPER((regexp_match(base."SPLT.SECUNDARIO", '\yBL(?:OCO)?\s+([A-Z0-9]+)', 'i'))[1]), '') AS "block"
      FROM ({{base}}) base
      WHERE base."ID[SPLT.SECUNDARIO]" IS NOT NULL
