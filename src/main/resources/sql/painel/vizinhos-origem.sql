      SELECT
        as4.id AS id,
        as4.title AS title,

    COALESCE(
      NULLIF(TRIM(as4.street::text), ''),
      NULLIF(TRIM(nba.street::text), '')
    )
   AS street,
        NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS lat,
        NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.longitude, as4.lng)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision AS lng
      FROM authentication_splitters AS as2
      LEFT JOIN authentication_splitter_ports asp
        ON asp.authentication_splitter_id = as2.id
      LEFT JOIN authentication_splitters as4
        ON as4.id = asp.children_authentication_splitter_id

      LEFT JOIN network_boxes nb ON nb.id = as4.network_box_id
      LEFT JOIN network_box_addresses nba ON nba.id = nb.network_box_address_id

      WHERE
        (
    TRIM(as4.code::text) = TRIM($1::text)
    OR TRIM(as4.title::text) = TRIM($1::text)
  )
        AND as2.active IS TRUE
        AND as2.deleted IS FALSE
        AND asp.deleted IS FALSE
        AND as2."type" = 2
        AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.latitude, as4.lat)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL
        AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(COALESCE(nba.longitude, as4.lng)::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL
      ORDER BY as4.id ASC
      LIMIT 1
