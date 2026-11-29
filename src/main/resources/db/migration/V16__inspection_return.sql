-- V16: la vuelta a base cierra el parte: cuando el conductor devuelve la furgoneta se anotan en el parte que cierra
-- (el ultimo del vehiculo) la hora, los kilometros finales y la foto del cuentakilometros. Asi quien revisa el parte
-- ve en la misma pantalla los kilometros de la manana y los de la vuelta, con su foto.
--
-- Los partes anteriores, y los que aun no se han devuelto, dejan las tres columnas en null.
alter table vehicle_inspections add column returned_at timestamp(6);
alter table vehicle_inspections add column return_kilometers integer;
alter table vehicle_inspections add column return_odometer_photo_path varchar(255);
