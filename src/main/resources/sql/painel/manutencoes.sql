      WITH maintenance_raw AS (
        SELECT
          ai.protocol::bigint AS protocol,
          a.id::bigint AS assignment_id,
          a.title::text AS solicitation_title,
          a.created AS created_at,
          ai.client_id::bigint AS client_id,
          p.name::text AS client_name,
          cs.title::text AS catalog_title,
          ss.title::text AS solution_title,
          t.title::text AS incident_status
        FROM assignments a
        INNER JOIN assignment_incidents ai
          ON ai.assignment_id = a.id
        INNER JOIN catalog_services cs
          ON cs.id = ai.catalog_service_id
        LEFT JOIN people p
          ON p.id = ai.client_id
        LEFT JOIN solicitation_solutions ss
          ON ss.id = ai.solicitation_solution_id
        LEFT JOIN incident_status t
          ON t.id = ai.incident_status_id
        WHERE
          a.created >= $1
          AND a.created <= $2
          AND cs.title = ANY($3::text[])
      ),
      splitter_client_map AS (
        SELECT DISTINCT ON (base."ID[CLIENTE]")
          base."ID[CLIENTE]"::bigint AS client_id,
          TRIM(base."CÓDIGO[SPLT.SECUNDARIO]") AS splitter_code,
          COALESCE(
            NULLIF(TRIM(base."SPLT.SECUNDARIO"), ''),
            TRIM(base."CÓDIGO[SPLT.SECUNDARIO]")
          ) AS splitter_title,
          COALESCE(
            NULLIF(TRIM(base."PONTO DE ACESSO CODE"), ''),
            NULLIF(TRIM(base."PONTO DE ACESSO"), ''),
            ''
          ) AS access_point_code
        FROM ({{base}}) base
        WHERE
          base."ID[CLIENTE]" IS NOT NULL
          AND base."CÓDIGO[SPLT.SECUNDARIO]" IS NOT NULL
          AND TRIM(base."CÓDIGO[SPLT.SECUNDARIO]") <> ''
        ORDER BY
          base."ID[CLIENTE]",
          base."ATIVO[SPLT.SECUNDARIO]" DESC,
          base."ID CONEXAO[CLIENTE]" DESC
      ),
      enriched AS (
        SELECT
          m.protocol,
          m.assignment_id,
          m.created_at,
          m.client_id,
          m.catalog_title,
          m.solution_title,
          m.incident_status,
          map.splitter_code,
          map.splitter_title,
          map.access_point_code
        FROM maintenance_raw m
        LEFT JOIN splitter_client_map map
          ON map.client_id = m.client_id
      )
      SELECT
        COALESCE(splitter_code, 'SEM_MAPEAMENTO') AS "splitterCode",
        COALESCE(splitter_title, 'Sem splitter mapeado') AS "splitterTitle",
        COALESCE(access_point_code, '') AS "accessPointCode",
        COUNT(*)::int AS "totalMaintenances",
        COUNT(DISTINCT protocol)::int AS "uniqueProtocols",
        COUNT(DISTINCT client_id)::int AS "uniqueClients",
        COUNT(*) FILTER (
          WHERE lower(COALESCE(incident_status, '')) LIKE '%abert%'
        )::int AS "openMaintenances",
        COUNT(*) FILTER (
          WHERE lower(COALESCE(solution_title, '')) LIKE '%romp%'
        )::int AS "rompimentoCount",
        COUNT(*) FILTER (
          WHERE lower(COALESCE(solution_title, '')) LIKE '%flat%'
        )::int AS "trocaFlatCount",
        MAX(created_at) AS "latestCreatedAt"
      FROM enriched
      {{:filtro}}
      GROUP BY
        COALESCE(splitter_code, 'SEM_MAPEAMENTO'),
        COALESCE(splitter_title, 'Sem splitter mapeado'),
        COALESCE(access_point_code, '')
      ORDER BY "totalMaintenances" DESC, "splitterCode" ASC
      LIMIT {{:limite}}
