BEGIN;
-- M-2: googlemail.com entrega al mismo buzón que gmail.com, así que se guarda canonicalizado.
UPDATE pruebas_gratis SET correo = regexp_replace(correo, '@googlemail\.com$', '@gmail.com')
 WHERE correo LIKE '%@googlemail.com';

-- M-1: dos despachos que reservaban a la vez bloqueaban filas distintas, así que la
-- comprobación previa no los serializaba. La restricción única es la que lo impide.
-- Si el paso anterior dejó duplicados, se conserva la reserva más antigua de cada buzón;
-- los demás despachos quedan sin prueba propia, que es el lado seguro.
DELETE FROM pruebas_gratis p USING pruebas_gratis q
 WHERE p.correo = q.correo AND p.id > q.id;

ALTER TABLE pruebas_gratis DROP CONSTRAINT IF EXISTS uq_pruebas_gratis_correo;
ALTER TABLE pruebas_gratis ADD CONSTRAINT uq_pruebas_gratis_correo UNIQUE (correo);

-- El índice único ya cubre las búsquedas por correo.
DROP INDEX IF EXISTS idx_pruebas_gratis_correo;
COMMIT;
