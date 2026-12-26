-- V18: cambio obligatorio de contrasena.
--
-- must_change_password: la contrasena de la cuenta la puso un administrador (alta o restablecimiento) y su dueno todavia
-- no la ha cambiado por una suya. La app y el panel web piden cambiarla nada mas entrar; se apaga al cambiarla.
--
-- Las cuentas que ya existen no se tocan: a nadie se le pide cambiarla hasta que un administrador le ponga otra.

alter table users add column must_change_password boolean not null default false;
