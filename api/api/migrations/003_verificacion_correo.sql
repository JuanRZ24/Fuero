BEGIN;
-- La prueba gratis se apoya en la propiedad del buzón, así que el correo pasa a confirmarse.
-- Se guarda la huella SHA-256 del enlace, nunca el enlace: leer la tabla no confirma cuentas.
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS correo_verificado boolean NOT NULL DEFAULT false;
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS token_verificacion varchar(255);
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS token_verificacion_expira timestamptz;

-- El enlace es de un solo uso y de una sola cuenta.
CREATE UNIQUE INDEX IF NOT EXISTS uq_usuarios_token_verificacion
    ON usuarios (token_verificacion) WHERE token_verificacion IS NOT NULL;

-- Las cuentas que ya existen quedan SIN confirmar a propósito: dar por buenas las direcciones
-- anteriores conservaría la vía de pruebas gratis encadenadas que este cambio cierra. Quien
-- necesite la prueba pide el enlace en POST /api/auth/verificacion. Las suscripciones ya
-- contratadas no se tocan: la confirmación solo decide si se concede una prueba nueva.
COMMIT;
