      SELECT base.*
      FROM ({{base}}) base
      WHERE base."ID CONEXAO[CLIENTE]" = $1
      ORDER BY base."PORTA SPLITTER[SPLT.SECUNDARIO]" ASC
      LIMIT 1
