package com.company.flota.service;

import org.springframework.web.multipart.MultipartFile;

/**
 * Las cuatro fotos del exterior de la furgoneta que lleva cada parte: frontal, lateral izquierdo, lateral derecho y
 * trasera. Con ellas se ve si el vehículo tenía daños al salir. Las cuatro son obligatorias.
 */
public record ExteriorPhotos(MultipartFile front, MultipartFile left, MultipartFile right, MultipartFile rear) {
}
