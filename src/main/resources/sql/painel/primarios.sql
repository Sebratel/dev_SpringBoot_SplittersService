      SELECT DISTINCT
        TRIM(base."SPLT.PRIMARIO") AS "title"
      FROM ({{base}}) base
      WHERE
        base."SPLT.PRIMARIO" IS NOT NULL
        AND TRIM(base."SPLT.PRIMARIO") <> ''
      ORDER BY "title" ASC
