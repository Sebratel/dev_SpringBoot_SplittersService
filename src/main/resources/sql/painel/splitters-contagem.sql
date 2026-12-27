      SELECT COUNT(*) AS total
      FROM (
        SELECT DISTINCT ON (base."ID[SPLT.SECUNDARIO]")
            base.*
        FROM ({{base}}) base
        {{:filtro}}
        ORDER BY base."ID[SPLT.SECUNDARIO]" ASC
      ) detailed
      {{:situacao}}
