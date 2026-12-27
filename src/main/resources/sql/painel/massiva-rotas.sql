      SELECT DISTINCT
        COALESCE(NULLIF(base."PONTO DE ACESSO CODE", ''), base."PONTO DE ACESSO") AS "apCode",
        base."PONTO DE ACESSO" AS "apTitle",
        base."SITE" AS "siteTitle",
        base."CONCENTRADOR" AS "oltTitle",
        base."CONCENTRADOR_CODE" AS "oltCode",
        COALESCE(base."SLOT[SPLT.SECUNDARIO]", 0) AS "slot",
        COALESCE(base."PORTA EXTRAÍDA[SPLT.SECUNDARIO]", base."PORTA[SPLT.PRIMARIO]", 0) AS "port",
        base."CÓDIGO[SPLT.SECUNDARIO]" AS "splitterCode",
        base."SPLT.SECUNDARIO" AS "splitterTitle"
      FROM ({{base}}) base
      WHERE
        base."ID[SPLT.SECUNDARIO]" IS NOT NULL
        AND base."CÓDIGO[SPLT.SECUNDARIO]" IS NOT NULL
        AND TRIM(base."CÓDIGO[SPLT.SECUNDARIO]") <> ''
      ORDER BY
        "apCode" ASC,
        "slot" ASC,
        "port" ASC,
        "splitterCode" ASC
