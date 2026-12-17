BEGIN;
CREATE TABLE IF NOT EXISTS suscripciones (
    despacho_id bigint PRIMARY KEY REFERENCES despachos(id),
    cliente_stripe varchar(255) UNIQUE,
    suscripcion_stripe varchar(255),
    estado varchar(255) NOT NULL DEFAULT 'sin_suscripcion',
    plan varchar(255) NOT NULL DEFAULT 'GRATIS',
    extras integer NOT NULL DEFAULT 0 CHECK (extras >= 0),
    fin_periodo timestamptz,
    cancela_al_final boolean NOT NULL DEFAULT false,
    prueba_usada boolean NOT NULL DEFAULT false,
    correo_firma varchar(255),
    usuarios_firma integer CHECK (usuarios_firma >= 15),
    mensaje_firma varchar(1500),
    fecha_solicitud timestamptz
);
COMMIT;
