-- Combustible y sacas del parte, sacas de la devolución y recordatorios enviados.
--
-- fuel_level: nivel de combustible que declara el conductor al coger la furgoneta (FULL, THREE_QUARTERS, HALF,
--   QUARTER o RESERVE). Nulo en los partes anteriores a esta migración.
-- sacks_inside: true si al coger la furgoneta había sacas dentro. Nulo en los partes antiguos.
-- sacks_returned: lo declara el conductor al finalizar la jornada (true = entregó las sacas en la base). Se guarda
--   en la misma fila que returned_at. Nulo mientras no se devuelva y en los partes antiguos.
-- previous_inspection_id: el parte anterior de la misma furgoneta; solo se rellena cuando sacks_inside es true,
--   para que un encargado vea quién la tuvo antes. Columna plana, sin clave ajena, como shift_id.
ALTER TABLE vehicle_inspections
    ADD COLUMN fuel_level VARCHAR(20),
    ADD COLUMN sacks_inside BOOLEAN,
    ADD COLUMN sacks_returned BOOLEAN,
    ADD COLUMN previous_inspection_id BIGINT;

-- Un recordatorio por (tipo, turno o parte, día de trabajo): la restricción única evita repetir el push aunque el
-- job corra dos veces seguidas, tras un reinicio o en dos instancias.
CREATE TABLE reminders_sent (
    id BIGSERIAL PRIMARY KEY,
    kind VARCHAR(30) NOT NULL,
    ref_id BIGINT NOT NULL,
    work_date DATE NOT NULL,
    sent_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_reminders_sent UNIQUE (kind, ref_id, work_date)
);
