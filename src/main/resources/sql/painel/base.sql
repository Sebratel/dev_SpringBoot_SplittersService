WITH primary_splitters AS (
    SELECT
        ps.id,
        ps.created::date AS created_date,
        ps.title,
        ps.authentication_access_point_id
    FROM authentication_splitters ps
    WHERE
        ps.active = TRUE
        AND ps.deleted = FALSE
        AND ps.type = 2
),
secondary_splitters AS (
    SELECT
        ss.id,
        ss.active,
        ss.code,
        ss.title,
        ss.created,
        ss.out_ports,
        ss.street,
        ss."number",
        ss.neighborhood,
        ss.city,
        ss.lat,
        ss.lng,
        ss.type,
        ss.network_box_id,
        parts.parts,
        parts.parts_count,
        CASE
            WHEN parts.parts_count >= 3
                 AND parts.parts[parts.parts_count - 2] ~ '^\d+$'
            THEN parts.parts[parts.parts_count - 2]::int
            ELSE NULL
        END AS slot,
        CASE
            WHEN parts.parts_count >= 2
                 AND parts.parts[parts.parts_count - 1] ~ '^\d+$'
            THEN parts.parts[parts.parts_count - 1]::int
            ELSE NULL
        END AS porta_extraida,
        CASE
            WHEN ss.title ~* '\m(RES|COND|ED)\.' THEN 'CONDOMÍNIO'
            ELSE 'UNIDADE'
        END AS tipo_local,
        CASE
            WHEN ss.title ~* '\mRES\.'  THEN TRIM(REGEXP_REPLACE(ss.title, '.*RES\. ?', '', 'i'))
            WHEN ss.title ~* '\mCOND\.' THEN TRIM(REGEXP_REPLACE(ss.title, '.*COND\. ?', '', 'i'))
            WHEN ss.title ~* '\mED\.'   THEN TRIM(REGEXP_REPLACE(ss.title, '.*ED\. ?', '', 'i'))
            ELSE NULL
        END AS nome_condominio
    FROM authentication_splitters ss
    CROSS JOIN LATERAL (
        SELECT
            string_to_array(ss.title, '-') AS parts,
            array_length(string_to_array(ss.title, '-'), 1) AS parts_count
    ) parts
),
splitter_corporate AS (
    SELECT
        ssp_elem.authentication_splitter_id AS splitter_id,
        BOOL_OR(
            LOWER(TRIM(COALESCE(ins_c.title, ''))) IN (
                'contrato corporativo',
                'contrato corporativo pme'
            )
        ) AS has_corporate
    FROM authentication_splitter_ports ssp_elem
    INNER JOIN authentication_contracts auth_cc ON auth_cc.id = ssp_elem.authentication_contract_id
    INNER JOIN contracts ctr_c ON ctr_c.id = auth_cc.contract_id
    INNER JOIN people cl_c ON cl_c.id = ctr_c.client_id
    LEFT JOIN insignias ins_c ON ins_c.id = cl_c.insignia_id
    WHERE ssp_elem.deleted IS FALSE
    GROUP BY ssp_elem.authentication_splitter_id
),
splitter_busy AS (
    SELECT
        authentication_splitter_id AS splitter_id,
        COUNT(*)::int AS busy_count
    FROM authentication_splitter_ports
    WHERE deleted IS FALSE
      AND busy IS TRUE
    GROUP BY authentication_splitter_id
)
SELECT
    ps.id                             AS "ID[SPLT.PRIMARIO]",
    ps.created_date                   AS "CRIADO EM:[SPLITTER PRIMARIO]",
    ps.title                          AS "SPLT.PRIMARIO",
    psp.port                          AS "PORTA[SPLT.PRIMARIO]",
    ss.active                         AS "ATIVO[SPLT.SECUNDARIO]",
    ss.id                             AS "ID[SPLT.SECUNDARIO]",
    ss.code                           AS "CÓDIGO[SPLT.SECUNDARIO]",
    ss.title                          AS "SPLT.SECUNDARIO",
    ss.created                        AS "CRIADO EM[SPLT.SECUNDARIO]",
    ssp.port                          AS "PORTA SPLITTER[SPLT.SECUNDARIO]",
    ssp."blocked"                     AS "BLOQUEIO",
    ssp.blocked_description           AS "DESCRICAO_PORTA",
    ss.slot                           AS "SLOT[SPLT.SECUNDARIO]",
    ss.porta_extraida                 AS "PORTA EXTRAÍDA[SPLT.SECUNDARIO]",
    concentrator.title                AS "CONCENTRADOR",
    concentrator.code                 AS "CONCENTRADOR_CODE",
    access_point.code                 AS "PONTO DE ACESSO CODE",
    access_point.title                AS "PONTO DE ACESSO",
    site.title                        AS "SITE",
    contract.id                       AS "CONTRATO ID[CLIENTE]",
    contract.v_stage                  AS "ESTAGIO_CONTRATO",
    contract.v_stage                  AS "ETAPA[CONTRATO]",
    contract.v_status                 AS "STATUS_CONTRATO",
    contract.v_status                 AS "STATUS[CONTRATO]",
    auth_contract.id                  AS "ID CONEXAO[CLIENTE]",
    auth_contract.integration_code    AS "CODIGO_INTEGRACAO",
    insig.title                       AS "INSIGNIA_CLIENTE",
    client.id                         AS "ID[CLIENTE]",
    client.id                         AS "ID CLIENTE",
    client.name                       AS "NOME CLIENTE",
    auth_contract.lat                 AS "LATITUDE_CLIENTE",
    auth_contract.lng                 AS "LONGITUDE_CLIENTE",
    auth_contract.user                AS "USUÁRIO[CLIENTE]",
    client.neighborhood               AS "BAIRRO",
    client.street                     AS "RUA",
    client."number"                   AS "NUMERO",
    client.address_complement         AS "ENDERECO COMPLE.",
    client.cell_phone_1               AS "CELULAR",
    client.city                       AS "CIDADE CLIENTE",
    client.state                      AS "UF",
    client.email                      AS "EMAIL",
    (
      LOWER(TRIM(COALESCE(insig.title, ''))) IN (
        'contrato corporativo',
        'contrato corporativo pme'
      )
    ) AS "CORPORATIVO",
    ss.out_ports                      AS "CAPACIDADE[SPLT.SECUNDARIO]",
    COALESCE(
      NULLIF(TRIM(ss.street::text), ''),
      NULLIF(TRIM(nba.street::text), '')
    )                                 AS "RUA[SPLT.SECUNDARIO]",
    ss."number"                       AS "NÚMERO[SPLT.SECUNDARIO]",
    ss.neighborhood                   AS "BAIRRO[SPLT.SECUNDARIO]",
    ss.city                           AS "CIDADE[SPLT.SECUNDARIO]",
    site.city                         AS "CIDADE[SITE]",
    COALESCE(nba.latitude, ss.lat)    AS "LATITUDE[SPLT.SECUNDARIO]",
    COALESCE(nba.longitude, ss.lng)   AS "LONGITUDE[SPLT.SECUNDARIO]",
    nba.latitude                      AS "LATITUDE_CAIXADEREDE",
    nba.longitude                     AS "LONGITUDE_CAIXADEREDE",
    ss.type                           AS "TIPO EQUIPAMENTO[SPLT.SECUNDARIO]",
    ssp.busy                          AS "OCUPADO:[SPLT.SECUNDARIO]",
    nb.title                          AS "CAIXA_DE_REDE",
    ss.tipo_local                     AS "TIPO LOCAL",
    ss.nome_condominio                AS "NOME CONDOMÍNIO",
    COALESCE(scorp.has_corporate, FALSE) AS "TEM_CORPORATIVO_SPLITTER",
    COALESCE(sbusy.busy_count, 0) AS "BUSY_COUNT"
FROM primary_splitters ps
LEFT JOIN authentication_splitter_ports psp
    ON psp.authentication_splitter_id = ps.id
   AND psp.deleted = FALSE
LEFT JOIN secondary_splitters ss
    ON ss.id = psp.children_authentication_splitter_id
LEFT JOIN splitter_corporate scorp
    ON scorp.splitter_id = ss.id
LEFT JOIN splitter_busy sbusy
    ON sbusy.splitter_id = ss.id
LEFT JOIN authentication_splitter_ports ssp
    ON ssp.authentication_splitter_id = ss.id
LEFT JOIN authentication_contracts auth_contract
    ON auth_contract.id = ssp.authentication_contract_id
LEFT JOIN contracts contract
    ON contract.id = auth_contract.contract_id
LEFT JOIN people client
    ON client.id = contract.client_id
LEFT JOIN insignias insig
    ON insig.id = client.insignia_id
LEFT JOIN authentication_access_points access_point
    ON access_point.id = ps.authentication_access_point_id
LEFT JOIN authentication_concentrators concentrator
    ON concentrator.id = access_point.authentication_concentrator_id
LEFT JOIN authentication_sites site
    ON site.id = access_point.authentication_site_id
LEFT JOIN network_boxes nb
    ON nb.id = ss.network_box_id
LEFT JOIN network_box_addresses nba
    ON nba.id = nb.network_box_address_id
