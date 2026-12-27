      SELECT
        base."CÓDIGO[SPLT.SECUNDARIO]"        AS splitter_code,
        base."SPLT.SECUNDARIO"                AS splitter_title,
        base."CAPACIDADE[SPLT.SECUNDARIO]"    AS out_ports,
        base."BUSY_COUNT"                     AS busy_count,
        base."NOME CONDOMÍNIO"                AS condo_name,
        base."TIPO LOCAL"                     AS tipo_local,
        base."NOME CLIENTE"                   AS client_name,
        base."USUÁRIO[CLIENTE]"               AS pppoe_user,
        base."ENDERECO COMPLE."               AS complement,
        base."RUA"                            AS client_street,
        base."NUMERO"                         AS client_number,
        base."CELULAR"                        AS client_phone,
        base."ID CONEXAO[CLIENTE]"            AS connection_id,
        base."SITE"                           AS site,
        base."CIDADE[SITE]"                   AS city
      FROM ({{base}}) base
      WHERE base."TIPO LOCAL" = 'CONDOMÍNIO'
        AND base."CAPACIDADE[SPLT.SECUNDARIO]" IS NOT NULL
      ORDER BY base."NOME CONDOMÍNIO", base."CÓDIGO[SPLT.SECUNDARIO]"
