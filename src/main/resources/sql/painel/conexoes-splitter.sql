      SELECT base.*
      FROM ({{base}}) base
      WHERE (
        TRIM(base."CÓDIGO[SPLT.SECUNDARIO]"::text) = TRIM($1::text)
        OR TRIM(base."SPLT.SECUNDARIO"::text) = TRIM($1::text)
      )
      ORDER BY base."PORTA SPLITTER[SPLT.SECUNDARIO]" ASC
