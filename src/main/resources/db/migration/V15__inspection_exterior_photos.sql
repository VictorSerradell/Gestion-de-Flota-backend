-- V15: las cuatro fotos del exterior de la furgoneta en cada parte: frontal, lateral izquierdo, lateral derecho y
-- trasera. Sirven para saber, con el parte delante, si el vehiculo tenia danos al salir.
--
-- Los partes anteriores tienen una sola foto exterior (exterior_photos_path) y las conservan: las cuatro columnas
-- nuevas quedan en null para ellos. Los partes nuevos las llevan siempre y dejan exterior_photos_path en null.
alter table vehicle_inspections add column exterior_front_photo_path varchar(255);
alter table vehicle_inspections add column exterior_left_photo_path varchar(255);
alter table vehicle_inspections add column exterior_right_photo_path varchar(255);
alter table vehicle_inspections add column exterior_rear_photo_path varchar(255);
