      SELECT DISTINCT ON (as4.id)
        as4.code AS "code",
        as4.title AS "title",

    COALESCE(
      NULLIF(TRIM(as4.street::text), ''),
      NULLIF(TRIM(nba.street::text), '')
    )
   AS "street",
        as4.out_ports AS "outPorts",
        (
          SELECT COUNT(*)
          FROM authentication_splitter_ports asp_sub
          WHERE asp_sub.authentication_splitter_id = as4.id
            AND asp_sub.busy IS TRUE
            AND asp_sub.deleted IS FALSE
        ) AS "busyCount",
        NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS "lat",
        NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.longitude, as4.lng)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS "lng",
        (
          6371000 * ACOS(
            LEAST(
              1,
              GREATEST(
                -1,
                COS(RADIANS($1::double precision))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.longitude, as4.lng)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision) - RADIANS($2::double precision))
                + SIN(RADIANS($1::double precision))
                * SIN(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
              )
            )
          )
        ) AS "distanceMeters"
      FROM authentication_splitters AS as2
      JOIN authentication_splitter_ports asp
        ON asp.authentication_splitter_id = as2.id
        AND asp.deleted IS FALSE
      JOIN authentication_splitters as4
        ON as4.id = asp.children_authentication_splitter_id

      LEFT JOIN network_boxes nb ON nb.id = as4.network_box_id
      LEFT JOIN network_box_addresses nba ON nba.id = nb.network_box_address_id

      WHERE
        as2.active IS TRUE
        AND as2.deleted IS FALSE
        AND as2."type" = 2
        AND as4.id <> $4::bigint
        AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL
        AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.longitude, as4.lng)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL
        AND (
          6371000 * ACOS(
            LEAST(
              1,
              GREATEST(
                -1,
                COS(RADIANS($1::double precision))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.longitude, as4.lng)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision) - RADIANS($2::double precision))
                + SIN(RADIANS($1::double precision))
                * SIN(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
              )
            )
          )
        ) <= $3::double precision
      ORDER BY as4.id ASC, "distanceMeters" ASC
