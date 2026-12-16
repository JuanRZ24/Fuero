BEGIN;
-- La prueba gratis deja de depender del despacho: se reserva una sola vez por correo.
CREATE TABLE IF NOT EXISTS pruebas_gratis (
    id bigserial PRIMARY KEY,
    correo varchar(255) NOT NULL,
    despacho_id bigint NOT NULL UNIQUE REFERENCES despachos(id),
    cliente_stripe varchar(255),
    fecha timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_pruebas_gratis_correo ON pruebas_gratis (correo);

-- Los despachos que ya gastaron la prueba quedan ligados al correo de su primer usuario,
-- normalizado igual que en la API: minúsculas, sin la etiqueta posterior a «+»
-- y sin puntos en los dominios que los ignoran.
INSERT INTO pruebas_gratis (correo, despacho_id, cliente_stripe, fecha)
SELECT CASE WHEN partes.dominio IN ('gmail.com', 'googlemail.com')
            THEN replace(partes.cuenta, '.', '') ELSE partes.cuenta END || '@' || partes.dominio,
       partes.despacho_id, partes.cliente_stripe, now()
  FROM (SELECT regexp_replace(substring(gastadas.correo from 1 for gastadas.arroba - 1), '\+.*$', '') AS cuenta,
               substring(gastadas.correo from gastadas.arroba + 1) AS dominio,
               gastadas.despacho_id, gastadas.cliente_stripe
          FROM (SELECT lower(trim(u.email)) AS correo,
                       position('@' in lower(trim(u.email))) AS arroba,
                       s.despacho_id, s.cliente_stripe
                  FROM suscripciones s
                  JOIN usuarios u ON u.id = (SELECT min(id) FROM usuarios WHERE despacho_id = s.despacho_id)
                 WHERE s.prueba_usada
                   AND NOT EXISTS (SELECT 1 FROM pruebas_gratis p WHERE p.despacho_id = s.despacho_id)
               ) AS gastadas
         WHERE gastadas.arroba > 1 AND gastadas.arroba < length(gastadas.correo)
       ) AS partes;
COMMIT;
