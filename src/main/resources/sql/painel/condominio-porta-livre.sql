    WITH target AS (
      SELECT (CASE
    WHEN t.title ~* '\mCOND\.' THEN lower(trim(regexp_replace(regexp_replace(t.title, '.*\mCOND\.\s*', '', 'gi'), '\s+', ' ', 'g')))
    WHEN t.title ~* '\mRES\.' THEN lower(trim(regexp_replace(regexp_replace(t.title, '.*\mRES\.\s*', '', 'gi'), '\s+', ' ', 'g')))
    WHEN t.title ~* '\mED\.' THEN lower(trim(regexp_replace(regexp_replace(t.title, '.*\mED\.\s*', '', 'gi'), '\s+', ' ', 'g')))
    ELSE NULL
  END) AS condo_key, trim(t.code::text) AS code
      FROM authentication_splitters t
      WHERE (
    TRIM(t.code::text) = TRIM($1::text)
    OR TRIM(t.title::text) = TRIM($1::text)
  )
        AND t.active IS TRUE
        AND t.deleted IS FALSE
      LIMIT 1
    )
    SELECT EXISTS (
      SELECT 1
      FROM authentication_splitters s
      CROSS JOIN target tg
      WHERE tg.condo_key IS NOT NULL
        AND (CASE
    WHEN s.title ~* '\mCOND\.' THEN lower(trim(regexp_replace(regexp_replace(s.title, '.*\mCOND\.\s*', '', 'gi'), '\s+', ' ', 'g')))
    WHEN s.title ~* '\mRES\.' THEN lower(trim(regexp_replace(regexp_replace(s.title, '.*\mRES\.\s*', '', 'gi'), '\s+', ' ', 'g')))
    WHEN s.title ~* '\mED\.' THEN lower(trim(regexp_replace(regexp_replace(s.title, '.*\mED\.\s*', '', 'gi'), '\s+', ' ', 'g')))
    ELSE NULL
  END) = tg.condo_key
        AND trim(s.code::text) <> tg.code
        AND s.active IS TRUE
        AND s.deleted IS FALSE
        AND EXISTS (
          SELECT 1
          FROM authentication_splitter_ports asp_parent
          INNER JOIN authentication_splitters primary_row
            ON primary_row.id = asp_parent.authentication_splitter_id
          WHERE asp_parent.children_authentication_splitter_id = s.id
            AND asp_parent.deleted IS FALSE
            AND primary_row.active IS TRUE
            AND primary_row.deleted IS FALSE
            AND primary_row."type" = 2
        )
        AND COALESCE(s.out_ports::int, 0) > 0
        AND (
          SELECT COUNT(*)::int
          FROM authentication_splitter_ports asp
          WHERE asp.authentication_splitter_id = s.id
            AND asp.busy IS TRUE
            AND asp.deleted IS FALSE
        ) < COALESCE(s.out_ports::int, 0)
    ) AS ok
