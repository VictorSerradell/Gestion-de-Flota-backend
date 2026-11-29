package com.company.nopar.service;

import com.company.nopar.exception.InvalidFileException;
import com.company.nopar.exception.ResourceNotFoundException;
import com.company.nopar.support.TestImages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileStorageServiceTest {

    private static final byte[] JPEG = TestImages.jpeg();
    private static final byte[] PNG = TestImages.png();
    /** Solo la cabecera de un JPEG: tiene la firma pero no hay imagen detrás. */
    private static final byte[] JPEG_HEADER_ONLY = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46};
    private static final byte[] HTML = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path tempDir;

    private Path storageDir;
    private FileStorageService service;

    @BeforeEach
    void setUp() {
        storageDir = tempDir.resolve("uploads");
        service = new FileStorageService(storageDir.toString());
    }

    @Test
    void givenJpeg_whenStoreFile_thenSavedWithGeneratedNameAndJpgExtension() throws IOException {
        String name = service.storeFile(new MockMultipartFile("odometerPhoto", "foto.jpeg", "image/jpeg", JPEG));

        assertThat(name).endsWith(".jpg").doesNotContain("/").doesNotContain("\\");
        // se guarda lo que sale del codificador: sigue siendo un JPEG del mismo tamaño, no los mismos bytes
        byte[] stored = Files.readAllBytes(storageDir.resolve(name));
        assertThat(stored).startsWith((byte) 0xFF, (byte) 0xD8, (byte) 0xFF);
        assertThat(TestImages.sizeOf(stored)).isEqualTo(TestImages.sizeOf(JPEG));
    }

    @Test
    void givenPng_whenStoreFile_thenSavedWithPngExtension() throws IOException {
        String name = service.storeFile(new MockMultipartFile("beaconPhoto", "foto.png", "image/png", PNG));

        assertThat(name).endsWith(".png");
        byte[] stored = Files.readAllBytes(storageDir.resolve(name));
        assertThat(stored).startsWith((byte) 0x89, (byte) 0x50, (byte) 0x4E, (byte) 0x47);
        assertThat(TestImages.sizeOf(stored)).isEqualTo(TestImages.sizeOf(PNG));
    }

    @Test
    void givenClientControlledFilenameAndContentType_whenStoreFile_thenOnlyTheRealContentCounts() {
        // el nombre y el Content-Type los pone el cliente: ni la extension ni la ruta se toman de ahi
        String name = service.storeFile(new MockMultipartFile("f", "../../evil.jsp", "text/plain", JPEG));

        assertThat(name).endsWith(".jpg").doesNotContain("evil").doesNotContain("..");
        assertThat(storageDir.resolve(name)).exists();
    }

    @Test
    void givenNonImageContentDeclaredAsJpeg_whenStoreFile_thenInvalidFileAndNothingIsWritten() {
        MockMultipartFile fake = new MockMultipartFile("f", "foto.jpg", "image/jpeg", HTML);

        assertThatThrownBy(() -> service.storeFile(fake)).isInstanceOf(InvalidFileException.class);
        assertThat(storageDir).doesNotExist();
    }

    @Test
    void givenJpegSignatureWithoutAnImageBehindIt_whenStoreFile_thenInvalidFileAndNothingIsWritten() {
        // la firma sola no basta: el fichero tiene que decodificarse como imagen
        MockMultipartFile fake = new MockMultipartFile("f", "foto.jpg", "image/jpeg", JPEG_HEADER_ONLY);

        assertThatThrownBy(() -> service.storeFile(fake))
                .isInstanceOf(InvalidFileException.class)
                .hasMessageContaining("no es una imagen válida");
        assertThat(storageDir).doesNotExist();
    }

    @Test
    void givenJpegSignatureFollowedByAHtmlPage_whenStoreFile_thenInvalidFile() {
        byte[] polyglot = new byte[JPEG_HEADER_ONLY.length + HTML.length];
        System.arraycopy(JPEG_HEADER_ONLY, 0, polyglot, 0, JPEG_HEADER_ONLY.length);
        System.arraycopy(HTML, 0, polyglot, JPEG_HEADER_ONLY.length, HTML.length);

        assertThatThrownBy(() -> service.storeFile(new MockMultipartFile("f", "foto.jpg", "image/jpeg", polyglot)))
                .isInstanceOf(InvalidFileException.class);
    }

    @Test
    void givenJpegWithACommentAndDataAppended_whenStoreFile_thenNeitherIsKept() throws IOException {
        // un comentario dentro del JPEG (donde irían los metadatos) y una página HTML pegada al final
        byte[] comment = "ubicacion-secreta".getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream dirty = new ByteArrayOutputStream();
        dirty.write(JPEG, 0, 2); // SOI
        dirty.write(new byte[]{(byte) 0xFF, (byte) 0xFE, 0, (byte) (comment.length + 2)});
        dirty.write(comment);
        dirty.write(JPEG, 2, JPEG.length - 2);
        dirty.write(HTML);
        assertThat(new String(dirty.toByteArray(), StandardCharsets.ISO_8859_1)).contains("ubicacion-secreta", "<script>");

        String name = service.storeFile(new MockMultipartFile("f", "foto.jpg", "image/jpeg", dirty.toByteArray()));

        byte[] stored = Files.readAllBytes(storageDir.resolve(name));
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("ubicacion-secreta").doesNotContain("<script>");
        assertThat(TestImages.sizeOf(stored)).isEqualTo(TestImages.sizeOf(JPEG));
    }

    @Test
    void givenImageWithTooManyPixels_whenStoreFile_thenInvalidFileAndNothingIsWritten() {
        // pesa poco en disco (una imagen lisa se comprime muchísimo) pero ocuparía cientos de MB al decodificarla
        byte[] huge = TestImages.grayPng(31_000, 1_000);

        assertThatThrownBy(() -> service.storeFile(new MockMultipartFile("f", "enorme.png", "image/png", huge)))
                .isInstanceOf(InvalidFileException.class)
                .hasMessageContaining("demasiado grande");
        assertThat(storageDir).doesNotExist();
    }

    @Test
    void givenFileShorterThanAnyImageSignature_whenStoreFile_thenInvalidFile() {
        MockMultipartFile tiny = new MockMultipartFile("f", "foto.jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8});

        assertThatThrownBy(() -> service.storeFile(tiny)).isInstanceOf(InvalidFileException.class);
    }

    @Test
    void givenNullOrEmptyFile_whenStoreFile_thenReturnsNull() {
        assertThat(service.storeFile(null)).isNull();
        assertThat(service.storeFile(new MockMultipartFile("f", "foto.jpg", "image/jpeg", new byte[0]))).isNull();
    }

    @Test
    void givenStoredFile_whenDelete_thenItIsRemoved() {
        String name = service.storeFile(new MockMultipartFile("f", "foto.jpg", "image/jpeg", JPEG));
        assertThat(storageDir.resolve(name)).exists();

        service.delete(name);

        assertThat(storageDir.resolve(name)).doesNotExist();
    }

    @Test
    void givenNameOutsideStorage_whenDelete_thenFileIsLeftAlone() throws IOException {
        Path outside = Files.writeString(tempDir.resolve("secret.txt"), "no se toca");

        service.delete("../secret.txt");
        service.delete(null);

        assertThat(outside).exists();
    }

    // ------------------------------------------------------------ lectura

    @Test
    void givenStoredJpeg_whenLoad_thenReturnsItsBytesAndImageJpeg() throws IOException {
        String name = service.storeFile(new MockMultipartFile("f", "foto.jpg", "image/jpeg", JPEG));

        FileStorageService.StoredFile stored = service.load(name);

        assertThat(stored.mediaType()).isEqualTo(MediaType.IMAGE_JPEG);
        assertThat(TestImages.sizeOf(stored.resource().getContentAsByteArray())).isEqualTo(TestImages.sizeOf(JPEG));
    }

    @Test
    void givenStoredPng_whenLoad_thenReturnsImagePng() {
        String name = service.storeFile(new MockMultipartFile("f", "foto.png", "image/png", PNG));

        assertThat(service.load(name).mediaType()).isEqualTo(MediaType.IMAGE_PNG);
    }

    @Test
    void givenFileWithAnotherExtension_whenLoad_thenOctetStream() throws IOException {
        Files.createDirectories(storageDir);
        Files.write(storageDir.resolve("raro.bin"), JPEG);

        assertThat(service.load("raro.bin").mediaType()).isEqualTo(MediaType.APPLICATION_OCTET_STREAM);
    }

    @Test
    void givenUnknownFile_whenLoad_thenNotFound() {
        assertThatThrownBy(() -> service.load("no-existe.jpg")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void givenNameOutsideStorage_whenLoad_thenNotFoundEvenIfTheFileExists() throws IOException {
        Files.write(tempDir.resolve("secret.jpg"), JPEG);

        assertThatThrownBy(() -> service.load("../secret.jpg")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.load(tempDir.resolve("secret.jpg").toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void givenNullEmptyOrFolderName_whenLoad_thenNotFound() throws IOException {
        Files.createDirectories(storageDir);

        assertThatThrownBy(() -> service.load(null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.load("")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.load(".")).isInstanceOf(ResourceNotFoundException.class);
    }
}
