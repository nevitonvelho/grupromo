package com.grupix.media;

import com.grupix.shared.error.BusinessException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Valida e recodifica imagens enviadas.
 *
 * <p>O tipo é identificado pelo conteúdo (assinatura do arquivo), não pelo nome nem pelo
 * Content-Type informado. As dimensões são lidas do cabeçalho antes de decodificar, para recusar
 * "bombas de descompressão". A imagem é então decodificada e gravada de novo: isso descarta
 * metadados (ex.: localização GPS de fotos) e qualquer conteúdo extra anexado ao arquivo.
 */
@Component
public class ImageProcessor {

    static final int MAX_SIDE = 4096;
    static final long MAX_PIXELS = 16_000_000L;
    private static final float JPEG_QUALITY = 0.9f;

    public record ProcessedImage(byte[] bytes, String contentType, String extension, int width, int height) {
    }

    public ProcessedImage process(byte[] input) {
        Format format = Format.detect(input);
        if (format == null) {
            throw invalid("Envie uma imagem JPG ou PNG.");
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.imageIoName);
            if (!readers.hasNext()) {
                throw invalid("Formato de imagem não suportado.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE
                        || (long) width * height > MAX_PIXELS) {
                    throw invalid("A imagem pode ter no máximo " + MAX_SIDE + " × " + MAX_SIDE + " pixels.");
                }
                BufferedImage image = reader.read(0);
                byte[] output = format == Format.JPEG ? writeJpeg(toRgb(image)) : writePng(image);
                return new ProcessedImage(output, format.contentType, format.extension, width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof BusinessException be) {
                throw be;
            }
            // Ex.: JPEG em CMYK, arquivo corrompido ou truncado.
            throw invalid("Não foi possível ler esta imagem. Salve-a como JPG ou PNG comum e tente de novo.");
        }
    }

    private static BufferedImage toRgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_RGB || image.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = rgb.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return rgb;
    }

    private static byte[] writeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static byte[] writePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) {
            throw new IOException("Sem codificador PNG");
        }
        return out.toByteArray();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-image", message);
    }

    enum Format {
        JPEG("jpeg", "image/jpeg", "jpg"),
        PNG("png", "image/png", "png");

        final String imageIoName;
        final String contentType;
        final String extension;

        Format(String imageIoName, String contentType, String extension) {
            this.imageIoName = imageIoName;
            this.contentType = contentType;
            this.extension = extension;
        }

        static Format detect(byte[] b) {
            if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
                return JPEG;
            }
            if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                    && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
                return PNG;
            }
            return null;
        }
    }
}
