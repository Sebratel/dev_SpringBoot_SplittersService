        SELECT bucket, COUNT(*)::int AS count
        FROM (
          SELECT DISTINCT ON (gc.pppoe_username)
            {{onu-situacao}} AS bucket
          FROM gpon_clients gc
          LEFT JOIN onu_statuses os ON os.gpon_client_id = gc.id
          WHERE gc.pppoe_username = ANY($1::text[])
          ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
        ) sub
        GROUP BY bucket
