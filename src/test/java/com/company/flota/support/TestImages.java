package com.company.flota.support;

import org.springframework.test.web.servlet.ResultMatcher;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Imágenes de verdad para los tests. El servidor decodifica y vuelve a codificar lo que recibe, así que ya no sirve
 * una cabecera suelta como «foto», y lo que se descarga ya no es byte a byte lo que se subió: se compara el tamaño.
 */
public final class TestImages {

    private TestImages() {
    }

    public static byte[] jpeg() {
        return jpeg(16, 16);
    }

    public static byte[] jpeg(int width, int height) {
        return encode(picture(width, height, BufferedImage.TYPE_INT_RGB), "jpeg");
    }

    public static byte[] png() {
        return encode(picture(16, 16, BufferedImage.TYPE_INT_ARGB), "png");
    }

    /** Una imagen en grises, sin dibujar: pesa poco en disco aunque tenga muchos píxeles. */
    public static byte[] grayPng(int width, int height) {
        return encode(new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY), "png");
    }

    /** Ancho y alto de una imagen ya codificada; falla si los bytes no son una imagen. */
    public static Dimension sizeOf(byte[] image) {
        try {
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image));
            assertThat(decoded).as("los bytes no son una imagen").isNotNull();
            return new Dimension(decoded.getWidth(), decoded.getHeight());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** La respuesta es una imagen del mismo tamaño que {@code original} (el servidor la recodificó al guardarla). */
    public static ResultMatcher isTheSameImageAs(byte[] original) {
        return result -> assertThat(sizeOf(result.getResponse().getContentAsByteArray())).isEqualTo(sizeOf(original));
    }

    private static BufferedImage picture(int width, int height, int type) {
        BufferedImage image = new BufferedImage(width, height, type);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(200, 30, 30));
            graphics.fillRect(0, 0, width, height);
            graphics.setColor(new Color(20, 40, 220));
            graphics.fillRect(width / 4, height / 4, Math.max(1, width / 2), Math.max(1, height / 2));
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static byte[] encode(BufferedImage image, String format) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, format, out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
