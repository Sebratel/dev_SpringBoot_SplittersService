      SELECT DISTINCT ON (ac2.code)
        ac2.id AS "id",
        ac2.code AS "code",
        ac2.title AS "title",
        ac2.server_ip AS "ip",
        ac2.active AS "active",
        COALESCE(aap.slots_number, 0) AS "slotsNumber",
        COALESCE(aap.ports_number, 0) AS "portsNumber",
        COALESCE(aap.ports_first_number, 0) AS "portsFirstNumber",
        COALESCE(aap.integration_code_map, ac2.integration_code) AS "integrationCodeMap",
        COALESCE(aap.postal_code, as3.postal_code) AS "postalCode",
        COALESCE(aap.street, as3.street) AS "street",
        COALESCE(aap.street_number, as3.number) AS "streetNumber",
        COALESCE(aap.neighborhood, as3.neighborhood) AS "neighborhood",
        COALESCE(aap.city, as3.city) AS "city",
        COALESCE(aap.uf, as3.state) AS "uf",
        COALESCE(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(aap.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision, NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as3.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision) AS "lat",
        COALESCE(NULLIF(REPLACE(REGEXP_REPLACE(TRIM(aap.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision, NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as3.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision) AS "lng"
      FROM authentication_concentrators ac2
      LEFT JOIN authentication_access_points aap
        ON aap.authentication_concentrator_id = ac2.id
        AND aap.deleted IS FALSE
      LEFT JOIN authentication_sites as3
        ON as3.id = COALESCE(aap.authentication_site_id, ac2.authentication_site_id)
        AND as3.deleted IS FALSE
      WHERE
        ac2.deleted IS FALSE
        AND ac2.active IS TRUE
        AND ac2.code IS NOT NULL
        AND TRIM(ac2.code) <> ''
      ORDER BY
        ac2.code ASC,
        CASE
          WHEN NULLIF(REPLACE(REGEXP_REPLACE(TRIM(aap.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(aap.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL THEN 0
          WHEN NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as3.lat::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL AND NULLIF(REPLACE(REGEXP_REPLACE(TRIM(as3.lng::text), '[^0-9,.-]', '', 'g'), ',', '.'), '')::double precision IS NOT NULL THEN 1
          ELSE 2
        END ASC,
        aap.id ASC NULLS LAST
