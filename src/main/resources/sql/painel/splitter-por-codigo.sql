      SELECT DISTINCT ON (base."ID[SPLT.SECUNDARIO]")
          base.*
      FROM ({{base}}) base
      WHERE (
        TRIM(base."CÓDIGO[SPLT.SECUNDARIO]"::text) = TRIM($1::text)
        OR TRIM(base."SPLT.SECUNDARIO"::text) = TRIM($1::text)
      )
      ORDER BY base."ID[SPLT.SECUNDARIO]" ASC
      LIMIT 1
