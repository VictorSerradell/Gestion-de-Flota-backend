package com.company.nopar.service;

import com.company.nopar.exception.InvalidFileException;

import javax.imageio.IIOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.plugins.jpeg.JPEGImageWriteParam;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Iterator;

/**
 * Decodifica una imagen y la vuelve a codificar en el mismo formato.
 *
 * Lo que se guarda es lo que sale del codificador, no lo que mandó el cliente: un fichero que solo empieza como una
 * imagen (con otra cosa detrás) o que está roto no se decodifica y se rechaza, y todo lo que no son píxeles
 * (metadatos EXIF con la ubicación, comentarios, datos añadidos al final) desaparece. La orientación no se pierde
 * porque la app ya gira la foto antes de subirla.
 */
final class ImageReencoder {

    /** Más píxeles que esto no se decodifican: una imagen pequeña en disco puede ocupar cientos de MB en memoria. */
    static final long MAX_PIXELS = 30_000_000L;

    /** Igual que la compresión con la que la app reduce las fotos, para que volver a comprimir apenas se note. */
    private static final float JPEG_QUALITY = 0.85f;

    static {
        // Las imágenes pesan como mucho unos MB: en memoria, sin crear ficheros temporales
        ImageIO.setUseCache(false);
    }

    private ImageReencoder() {
    }

    /**
     * @param format "jpeg" o "png", el que ya se detectó por la cabecera del fichero
     * @throws InvalidFileException si el contenido no se puede decodificar como una imagen de ese formato, o tiene
     *                              demasiados píxeles
     */
    static byte[] reencode(InputStream in, String format) throws IOException {
        return encode(decode(in, format), format);
    }

    private static BufferedImage decode(InputStream in, String format) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(in)) {
            Iterator<ImageReader> readers = input == null
                    ? Collections.<ImageReader>emptyIterator()
                    : ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw notAnImage();
            }
            ImageReader reader = readers.next();
            try {
                if (!format.equalsIgnoreCase(reader.getFormatName())) {
                    throw notAnImage();
                }
                reader.setInput(input, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > MAX_PIXELS) {
                    throw new InvalidFileException(
                            "La imagen es demasiado grande (más de " + MAX_PIXELS / 1_000_000 + " megapíxeles)");
                }
                return reader.read(0);
            } catch (InvalidFileException ex) {
                throw ex;
            } catch (IIOException | RuntimeException ex) {
                // Datos corruptos o truncados, un tipo de imagen que el decodificador no soporta...
                throw notAnImage();
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        boolean jpeg = "jpeg".equals(format);
        BufferedImage toWrite = jpeg ? withoutAlpha(image) : image;

        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(format);
        if (!writers.hasNext()) {
            throw new IllegalStateException("Esta JVM no puede codificar imágenes " + format);
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (jpeg) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
                ((JPEGImageWriteParam) param).setOptimizeHuffmanTables(true);
            }
            // Sin metadatos: no se copia nada del fichero original
            writer.write(null, new IIOImage(toWrite, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** El codificador de JPEG no admite canal alfa ni espacios de color raros: se pasa a RGB normal. */
    private static BufferedImage withoutAlpha(BufferedImage image) {
        int type = image.getType();
        boolean plain = type == BufferedImage.TYPE_3BYTE_BGR
                || type == BufferedImage.TYPE_BYTE_GRAY
                || type == BufferedImage.TYPE_INT_RGB;
        if (plain && !image.getColorModel().hasAlpha()) {
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        return rgb;
    }

    private static InvalidFileException notAnImage() {
        return new InvalidFileException("El archivo no es una imagen válida. Solo se aceptan imágenes JPEG y PNG.");
    }
}
