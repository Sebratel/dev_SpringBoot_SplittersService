      WITH current_splitter AS (
        SELECT
          as4.id,
          as4.code,
          NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS lat,
          NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS lng
        FROM authentication_splitters AS as2
        LEFT JOIN authentication_splitter_ports asp
          ON asp.authentication_splitter_id = as2.id
        LEFT JOIN authentication_splitters as4
          ON as4.id = asp.children_authentication_splitter_id
        WHERE
          (
    TRIM(as4.code::text) = TRIM($1::text)
    OR TRIM(as4.title::text) = TRIM($1::text)
  )
          AND as2.active IS TRUE
          AND as2.deleted IS FALSE
          AND asp.deleted IS FALSE
          AND as2."type" = 2
          AND as4.lat IS NOT NULL
          AND as4.lng IS NOT NULL
          AND TRIM(as4.lat::text) <> ''
          AND TRIM(as4.lng::text) <> ''
        ORDER BY as4.id ASC
        LIMIT 1
      )
      SELECT DISTINCT ON (as4.id)
        as4.code AS "code",
        as4.title AS "title",
        as4.out_ports AS "outPorts",
        (
          SELECT COUNT(*)
          FROM authentication_splitter_ports asp_sub
          WHERE asp_sub.authentication_splitter_id = as4.id
            AND asp_sub.busy IS TRUE
            AND asp_sub.deleted IS FALSE
        ) AS "busyCount",
        NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS "lat",
        NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS "lng",
        (
          6371000 * ACOS(
            LEAST(
              1,
              GREATEST(
                -1,
                COS(RADIANS(cs.lat))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision) - RADIANS(cs.lng))
                + SIN(RADIANS(cs.lat))
                * SIN(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
              )
            )
          )
        ) AS "distanceMeters"
      FROM current_splitter cs
      JOIN authentication_splitters AS as2
        ON as2.active IS TRUE
        AND as2.deleted IS FALSE
        AND as2."type" = 2
      JOIN authentication_splitter_ports asp
        ON asp.authentication_splitter_id = as2.id
        AND asp.deleted IS FALSE
      JOIN authentication_splitters as4
        ON as4.id = asp.children_authentication_splitter_id
      WHERE
        as4.id <> cs.id
        AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL
        AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL
        AND (
          6371000 * ACOS(
            LEAST(
              1,
              GREATEST(
                -1,
                COS(RADIANS(cs.lat))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
                * COS(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision) - RADIANS(cs.lng))
                + SIN(RADIANS(cs.lat))
                * SIN(RADIANS(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as4.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision))
              )
            )
          )
        ) <= $2
      ORDER BY as4.id ASC, "distanceMeters" ASC
